package com.cadence.app.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.cadence.app.CadenceApp
import com.cadence.app.CadenceContainer
import com.cadence.app.R
import com.cadence.app.domain.AppLockStatus
import com.cadence.app.domain.ForegroundTracker
import com.cadence.app.domain.UsageEventKind
import com.cadence.app.domain.UsageEventSample
import com.cadence.app.ui.BlockActivity
import com.cadence.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * The single foreground-app monitor that powers every timer, schedule, Focus lock,
 * live active-timer notification, and remaining-time pill.
 *
 * Reliability invariants:
 * - Zero Accessibility: uses UsageStatsManager events only (banking/UPI safe).
 * - Uses pure-Kotlin [ForegroundTracker] for multi-activity RESUMED/PAUSED/guarded-STOPPED
 *   tracking and exact overlap deduplication across poll windows.
 * - Unconditionally starts polling on ACTION_USER_PRESENT and waits smoothly if keyguard
 *   is still finishing dismiss (eliminates missed unlock sessions).
 * - 4-hour initial lookback + queryUsageStats fallback so unlocking straight back into an
 *   already-open timed app immediately starts its countdown.
 * - 1-second watchdog ticks `sessionEngine.tickActiveSessionIfDue()` and 5-minute
 *   UsageStatsManager reconciliation corrects any drift.
 */
class CadenceMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var packageReceiver: BroadcastReceiver? = null
    private var usageStatsManager: UsageStatsManager? = null
    private var powerManager: PowerManager? = null
    private var keyguardManager: KeyguardManager? = null
    private var timerBanner: TimerBannerOverlay? = null
    private val reusableEvent = UsageEvents.Event()
    private val sampleBuffer = ArrayList<UsageEventSample>(16)
    private val tracker = ForegroundTracker()

    @Volatile private var forceLockRecheck = false
    @Volatile private var initialReconstructed = false
    private var lastPollWallMs = 0L
    private var lastScreenOffElapsedMs = 0L
    private var nextReconcileElapsedMs = 0L
    private var loggedWaitingForKeyguard = false

    private var lastBlockLaunchPkg: String? = null
    private var lastBlockLaunchElapsedMs = 0L
    private var lastFallbackPkg: String? = null
    private var lastFallbackElapsedMs = 0L
    private var lastBannerPkg: String? = null
    private var recentsPillPkg: String? = null
    private var recentsPillShownAtElapsedMs = 0L

    @Volatile private var imePackages: Set<String> = emptySet()
    @Volatile private var launcherPackages: Set<String> = emptySet()
    @Volatile private var launchablePackages: Set<String> = emptySet()

    override fun onCreate() {
        super.onCreate()
        instanceRef = WeakReference(this)
        usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        timerBanner = TimerBannerOverlay(applicationContext)
        refreshPackageSets(forceRefresh = false)
        refreshForeground()
        registerScreenReceiver()
        registerPackageReceiver()
        (application as? CadenceApp)?.container?.diagnosticLogger?.log("SVC_START") {
            "interactive=${isInteractive()} keyguardLocked=${isKeyguardLocked()}"
        }
        if (isInteractive()) startPollingIfNeeded()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        refreshForeground()
        refreshPackageSets(forceRefresh = false)
        if (isInteractive()) startPollingIfNeeded()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        pollJob?.cancel()
        timerBanner?.hide()
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
        packageReceiver?.let { runCatching { unregisterReceiver(it) } }
        packageReceiver = null
        (application as? CadenceApp)?.container?.let {
            it.diagnosticLogger.log("SVC_DESTROY")
            it.sessionEngine.onScreenOff()
            it.reminderManager.clearAllReminders()
        }
        serviceScope.cancel()
        instanceRef = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------
    // Unified single foreground notification (Active Timer > Focus countdown > Silent monitor)
    // ---------------------------------------------------------------------------------------

    fun refreshForeground() {
        val container = (application as? CadenceApp)?.container
        val activeTimerNotif = container?.let { buildActiveTimerNotifIfOpen(it) }
        val notification = activeTimerNotif
            ?: container?.currentFocusNotification
            ?: buildMonitorNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                ReminderManager.FOCUS_SESSION_NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(ReminderManager.FOCUS_SESSION_NOTIF_ID, notification)
        }
    }

    private fun buildActiveTimerNotifIfOpen(container: CadenceContainer): Notification? {
        val snap = container.sessionEngine.getActiveSessionSnapshot() ?: return null
        val info = container.sessionEngine.getRemainingBannerInfo(snap.packageName) ?: return null
        if (info.emergencyRemainingSec == null &&
            info.blockRemainingSec == null &&
            info.dailyRemainingSec == null
        ) {
            return null
        }
        val label = container.installedApps.getAppLabel(snap.packageName)
        return container.reminderManager.buildActiveTimerNotification(
            appLabel = label,
            blockRemainingSec = info.blockRemainingSec,
            dailyRemainingSec = info.dailyRemainingSec,
            emergencyRemainingSec = info.emergencyRemainingSec
        )
    }

    private fun buildMonitorNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MONITOR,
                "Background monitor",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Silent. Lets Cadence enforce app timers and Focus. Safe to hide."
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
        )
        val openPi = PendingIntent.getActivity(
            this,
            ReminderManager.FOCUS_SESSION_NOTIF_ID,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_cadence_timer)
            .setContentTitle("Cadence is guarding your timers")
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setContentIntent(openPi)
            .build()
    }

    // ---------------------------------------------------------------------------------------
    // Block / pause launching
    // ---------------------------------------------------------------------------------------

    fun resetLastForegroundPackage() {
        tracker.resetLastForegroundPackage()
        lastBannerPkg = null
        recentsPillPkg = null
        recentsPillShownAtElapsedMs = 0L
        lastBlockLaunchPkg = null
        lastBlockLaunchElapsedMs = 0L
        forceLockRecheck = true
    }

    fun launchBlockScreen(targetPackage: String, status: AppLockStatus) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (targetPackage == lastBlockLaunchPkg && (nowElapsed - lastBlockLaunchElapsedMs) < 700L) {
            return
        }
        lastBlockLaunchPkg = targetPackage
        lastBlockLaunchElapsedMs = nowElapsed
        timerBanner?.hide()
        lastBannerPkg = null
        recentsPillPkg = null
        val intent = BlockActivity.createIntent(this, targetPackage, status)
        if (Settings.canDrawOverlays(this)) {
            runCatching { startActivity(intent) }.onFailure {
                showBlockFallbackAlert(targetPackage, intent)
            }
        } else {
            showBlockFallbackAlert(targetPackage, intent)
        }
    }

    fun launchMindfulPauseScreen(
        targetPackage: String,
        openCountToday: Int,
        pauseDurationSec: Int
    ) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (targetPackage == lastBlockLaunchPkg && (nowElapsed - lastBlockLaunchElapsedMs) < 700L) {
            return
        }
        lastBlockLaunchPkg = targetPackage
        lastBlockLaunchElapsedMs = nowElapsed
        timerBanner?.hide()
        lastBannerPkg = null
        recentsPillPkg = null
        val intent = BlockActivity.createMindfulPauseIntent(
            context = this,
            packageName = targetPackage,
            openCountToday = openCountToday,
            pauseDurationSec = pauseDurationSec
        )
        if (Settings.canDrawOverlays(this)) {
            runCatching { startActivity(intent) }.onFailure {
                resumeAfterMindfulPauseFallback(targetPackage)
            }
        } else {
            resumeAfterMindfulPauseFallback(targetPackage)
        }
    }

    private fun resumeAfterMindfulPauseFallback(targetPackage: String) {
        val container = (application as? CadenceApp)?.container ?: return
        container.sessionEngine.approveMindfulPause(targetPackage)
        tracker.resetLastForegroundPackage()
        container.sessionEngine.onForegroundAppChanged(targetPackage)
    }

    private fun showBlockFallbackAlert(targetPackage: String, intent: Intent) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (targetPackage == lastFallbackPkg && nowElapsed - lastFallbackElapsedMs < 12_000L) return
        lastFallbackPkg = targetPackage
        lastFallbackElapsedMs = nowElapsed
        val container = (application as? CadenceApp)?.container ?: return
        container.diagnosticLogger.log("LOCK_FALLBACK") { "pkg=$targetPackage" }
        val label = container.installedApps.getAppLabel(targetPackage)
        container.reminderManager.triggerBlockFallbackNotification(label, intent)
    }

    // ---------------------------------------------------------------------------------------
    // Adaptive foreground polling + deadline watchdog + periodic reconciliation
    // ---------------------------------------------------------------------------------------

    private fun isInteractive(): Boolean = powerManager?.isInteractive != false

    private fun isKeyguardLocked(): Boolean = keyguardManager?.isKeyguardLocked == true

    private fun isUnlockedAndInteractive(): Boolean = isInteractive() && !isKeyguardLocked()

    private fun refreshPackageSets(forceRefresh: Boolean) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imePackages = imm?.enabledInputMethodList?.mapNotNull { it.packageName }?.toSet().orEmpty()
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        launcherPackages = runCatching {
            packageManager.queryIntentActivities(home, 0).mapNotNull { it.activityInfo?.packageName }.toSet()
        }.getOrDefault(emptySet())
        val container = (application as? CadenceApp)?.container
        if (container != null) {
            serviceScope.launch {
                val refreshed = runCatching {
                    if (forceRefresh) container.refreshDevicePackages()
                    else container.installedApps.getLaunchablePackageSet()
                }.getOrNull()
                if (!refreshed.isNullOrEmpty()) {
                    launchablePackages = refreshed
                }
            }
        }
    }

    private fun isSignificantPackage(pkg: String, container: CadenceContainer): Boolean {
        if (pkg in IGNORED_PACKAGES || pkg in imePackages) return false
        if (pkg == packageName || pkg in launcherPackages) return true
        val launchable = launchablePackages
        if (launchable.isEmpty()) return true
        if (pkg in launchable) return true
        return pkg in container.sessionEngine.getExplicitlyManagedPackages()
    }

    private fun startPollingIfNeeded() {
        if (pollJob?.isActive == true) return
        pollJob = serviceScope.launch {
            val container = (application as? CadenceApp)?.container ?: return@launch
            container.awaitInitialHydration()
            if (launchablePackages.isEmpty()) {
                launchablePackages = runCatching { container.installedApps.getLaunchablePackageSet() }
                    .getOrDefault(emptySet())
            }
            initialReconstructed = false
            lastPollWallMs = 0L
            loggedWaitingForKeyguard = false
            val nowElapsedStart = SystemClock.elapsedRealtime()
            val sleptLong = lastScreenOffElapsedMs > 0L && (nowElapsedStart - lastScreenOffElapsedMs) > 2 * 60_000L
            nextReconcileElapsedMs = if (sleptLong) nowElapsedStart else nowElapsedStart + RECONCILE_INTERVAL_MS

            container.diagnosticLogger.log("POLL_START") {
                "interactive=${isInteractive()} keyguardLocked=${isKeyguardLocked()} sleptLong=$sleptLong"
            }

            var lockOrFocus = false
            var nextPeriodicCheckMs = 0L
            while (isActive) {
                if (!isUnlockedAndInteractive()) {
                    if (!loggedWaitingForKeyguard) {
                        loggedWaitingForKeyguard = true
                        container.diagnosticLogger.log("POLL_WAIT_UNLOCK") {
                            "interactive=${isInteractive()} keyguardLocked=${isKeyguardLocked()}"
                        }
                    }
                    delay(250L)
                    continue
                }
                loggedWaitingForKeyguard = false

                val now = System.currentTimeMillis()
                val nowElapsed = SystemClock.elapsedRealtime()

                if (lastPollWallMs > 0L) {
                    val gapMs = now - lastPollWallMs
                    if (gapMs > POLL_STALL_WARN_MS) {
                        container.diagnosticLogger.log("POLL_STALL") { "gapMs=$gapMs" }
                    }
                }

                if (forceLockRecheck || now >= nextPeriodicCheckMs) {
                    forceLockRecheck = false
                    runCatching { container.sessionEngine.tickActiveSessionIfDue() }
                    lockOrFocus = container.sessionEngine.hasActiveLockOrFocus()
                    nextPeriodicCheckMs = now + 1_000L
                }

                if (nowElapsed >= nextReconcileElapsedMs) {
                    nextReconcileElapsedMs = nowElapsed + RECONCILE_INTERVAL_MS
                    runCatching { reconcileDailyUsageFromSystem(container) }
                }

                runCatching { pollOnce(container, now) }
                lastPollWallMs = now

                val pkg = tracker.currentForegroundPkg
                val onLaunchpad = pkg == null || pkg in launcherPackages || pkg == packageName
                delay(
                    when {
                        lockOrFocus && onLaunchpad -> POLL_TURBO_MS
                        lockOrFocus -> POLL_ARMED_MS
                        else -> POLL_CALM_MS
                    }
                )
            }
            container.diagnosticLogger.log("POLL_STOP")
        }
    }

    private fun pollOnce(container: CadenceContainer, now: Long) {
        val usm = usageStatsManager ?: return

        if (!initialReconstructed) {
            initialReconstructed = true
            val initialSamples = readSamples(usm, now - INITIAL_LOOKBACK_MS, now)
            var initial = tracker.reconstructInitial(
                events = initialSamples,
                isSignificant = { isSignificantPackage(it, container) },
                isLauncher = { it in launcherPackages }
            )
            if (initial == null) {
                initial = fallbackLatestUsageStats(usm, container, now)
                if (initial != null) {
                    tracker.seedInitialForeground(
                        pkg = initial.first,
                        timestampMs = initial.second,
                        isLauncher = initial.first in launcherPackages
                    )
                }
            }
            if (initial != null) {
                container.diagnosticLogger.log("FG_INIT") { "pkg=${initial.first} ts=${initial.second}" }
                handleForegroundChanged(container, initial.first, prevPkg = null)
            } else {
                container.diagnosticLogger.log("FG_INIT") { "pkg=none" }
            }
            return
        }

        val begin = if (lastPollWallMs > 0L) {
            maxOf(lastPollWallMs - 1_000L, now - MAX_POLL_WINDOW_MS)
        } else {
            now - MAX_POLL_WINDOW_MS
        }
        val samples = readSamples(usm, begin, now)
        if (samples.isNotEmpty()) {
            val emitted = tracker.processEvents(
                events = samples,
                isSignificant = { isSignificantPackage(it, container) },
                isLauncher = { it in launcherPackages }
            )
            for (i in emitted.indices) {
                val ev = emitted[i]
                when (ev) {
                    is ForegroundTracker.TrackerEvent.ScreenLocked -> {
                        container.diagnosticLogger.log("SCREEN_LOCK_EV") { "ts=${ev.eventTs}" }
                        timerBanner?.hide()
                        container.sessionEngine.onScreenOff()
                        refreshForeground()
                    }
                    is ForegroundTracker.TrackerEvent.ForegroundChanged -> {
                        container.diagnosticLogger.log("FG_CHANGE") {
                            "pkg=${ev.newPkg} prev=${ev.prevPkg ?: "none"} ts=${ev.eventTs}"
                        }
                        handleForegroundChanged(container, ev.newPkg, ev.prevPkg)
                    }
                    is ForegroundTracker.TrackerEvent.SamePackageResumed -> {
                        container.diagnosticLogger.log("FG_SAME_RESUME") {
                            "pkg=${ev.pkg} ts=${ev.eventTs}"
                        }
                        handleSamePackageResumed(container, ev.pkg)
                    }
                    is ForegroundTracker.TrackerEvent.ActiveAppPaused -> {
                        // Skip internal activity transitions or immediate launches of Cadence/BlockActivity
                        var superseded = false
                        for (j in (i + 1) until emitted.size) {
                            val later = emitted[j]
                            if ((later is ForegroundTracker.TrackerEvent.SamePackageResumed && later.pkg == ev.pkg) ||
                                (later is ForegroundTracker.TrackerEvent.ForegroundChanged &&
                                    (later.newPkg == ev.pkg || later.newPkg == packageName))
                            ) {
                                superseded = true
                                break
                            }
                        }
                        if (!superseded) {
                            handleActiveAppPaused(container, ev.pkg)
                        }
                    }
                    is ForegroundTracker.TrackerEvent.ActiveAppBackgrounded -> Unit
                }
            }
        }

        // Handle launcher pause returning to a live-tile app OR normal app idle background transition
        when (val idle = tracker.checkPausedIdle(now, ForegroundTracker.DEFAULT_IDLE_THRESHOLD_MS)) {
            is ForegroundTracker.TrackerEvent.ForegroundChanged -> {
                container.diagnosticLogger.log("FG_RECENTS_RETURN") {
                    "pkg=${idle.newPkg} prev=${idle.prevPkg ?: "none"} ts=${idle.eventTs}"
                }
                handleForegroundChanged(container, idle.newPkg, idle.prevPkg)
            }
            is ForegroundTracker.TrackerEvent.ActiveAppBackgrounded -> {
                container.diagnosticLogger.log("FG_BG_IDLE") {
                    "pkg=${idle.pkg} pausedAt=${idle.pausedAtTs}"
                }
                container.sessionEngine.onActiveAppBackgrounded(idle.pkg)
                refreshForeground()
            }
            else -> Unit
        }
    }

    private fun readSamples(usm: UsageStatsManager, startMs: Long, endMs: Long): List<UsageEventSample> {
        sampleBuffer.clear()
        if (endMs <= startMs) return sampleBuffer
        val events = runCatching { usm.queryEvents(startMs, endMs) }.getOrNull() ?: return sampleBuffer
        val ev = reusableEvent
        while (events.hasNextEvent()) {
            events.getNextEvent(ev)
            val kind = mapEventKind(ev.eventType) ?: continue
            sampleBuffer.add(
                UsageEventSample(
                    packageName = ev.packageName,
                    activityKey = ev.className ?: "",
                    timestampMs = ev.timeStamp,
                    kind = kind
                )
            )
        }
        return sampleBuffer
    }

    @Suppress("DEPRECATION")
    private fun mapEventKind(eventType: Int): UsageEventKind? = when {
        eventType == UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
            eventType == UsageEvents.Event.KEYGUARD_SHOWN ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && eventType == UsageEvents.Event.DEVICE_SHUTDOWN) ->
            UsageEventKind.SCREEN_OFF

        eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && eventType == UsageEvents.Event.ACTIVITY_RESUMED) ->
            UsageEventKind.ACTIVITY_RESUMED

        eventType == UsageEvents.Event.MOVE_TO_BACKGROUND ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && eventType == UsageEvents.Event.ACTIVITY_PAUSED) ->
            UsageEventKind.ACTIVITY_PAUSED

        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && eventType == UsageEvents.Event.ACTIVITY_STOPPED ->
            UsageEventKind.ACTIVITY_STOPPED

        else -> null
    }

    private fun fallbackLatestUsageStats(
        usm: UsageStatsManager,
        container: CadenceContainer,
        now: Long
    ): Pair<String, Long>? {
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 60_000L, now)
        }.getOrNull().orEmpty()
        val minTs = now - 3 * 60_000L
        val latest = stats
            .filter { !it.packageName.isNullOrEmpty() && it.lastTimeUsed >= minTs && isSignificantPackage(it.packageName, container) }
            .maxByOrNull { it.lastTimeUsed }
            ?: return null
        return latest.packageName to latest.lastTimeUsed
    }

    private fun handleActiveAppPaused(container: CadenceContainer, pkg: String) {
        if (!container.currentSettingsSnapshot.showTimerBanner) return
        if (pkg in launcherPackages || pkg == packageName) return
        if (container.sessionEngine.isMindfulPausePendingFor(pkg)) return
        if (pkg == lastBlockLaunchPkg && (SystemClock.elapsedRealtime() - lastBlockLaunchElapsedMs) < 1_500L) {
            return
        }
        val lockStatus = container.sessionEngine.evaluateLockStatus(pkg)
        if (lockStatus.isLocked) return
        val info = container.sessionEngine.getRemainingBannerInfo(pkg) ?: return
        val label = container.installedApps.getAppLabel(pkg)
        recentsPillPkg = pkg
        recentsPillShownAtElapsedMs = SystemClock.elapsedRealtime()
        container.diagnosticLogger.log("PILL_SHOW") {
            "mode=recents pkg=$pkg dailyRem=${info.dailyRemainingSec} blockRem=${info.blockRemainingSec} emergRem=${info.emergencyRemainingSec}"
        }
        timerBanner?.show(label, info, liveTick = false, prominent = true, durationMs = 6_500L)
    }

    private fun handleSamePackageResumed(container: CadenceContainer, pkg: String) {
        if (pkg in launcherPackages || pkg == packageName) return
        val engine = container.sessionEngine
        val isLocked = engine.evaluateLockStatus(pkg).isLocked
        val needsRestart = engine.isPackageManaged(pkg) &&
            engine.getActiveSessionSnapshot()?.packageName != pkg &&
            !engine.isMindfulPausePendingFor(pkg)
        if (isLocked || needsRestart) {
            engine.onForegroundAppChanged(pkg)
            refreshForeground()
        } else {
            timerBanner?.hide()
            recentsPillPkg = null
        }
    }

    private fun handleForegroundChanged(
        container: CadenceContainer,
        pkg: String,
        prevPkg: String?
    ) {
        container.sessionEngine.onForegroundAppChanged(pkg)
        val activeSnap = container.sessionEngine.getActiveSessionSnapshot()
        if (activeSnap != null && activeSnap.packageName == pkg) {
            container.diagnosticLogger.log("SESSION_START") {
                "pkg=$pkg blockLimit=${activeSnap.effectiveBlockLimitSec} dailyUsed=${activeSnap.dailyUsedSec} dailyLimit=${activeSnap.dailyLimitSec}"
            }
        }
        refreshForeground()

        val showBanner = container.currentSettingsSnapshot.showTimerBanner
        if (!showBanner) {
            timerBanner?.hide()
            return
        }

        if (pkg in launcherPackages) {
            lastBannerPkg = null
            val nowElapsed = SystemClock.elapsedRealtime()
            val justShowedRecents = recentsPillPkg != null &&
                (nowElapsed - recentsPillShownAtElapsedMs) <= 1_500L &&
                (prevPkg == null || recentsPillPkg == prevPkg)
            if (justShowedRecents) {
                // Keep the Recents pill briefly instead of re-spawning a fresh 8s banner on Home
                timerBanner?.shortenTimeout(3_500L)
                return
            }
            val recent = if (prevPkg != null && prevPkg !in launcherPackages && prevPkg != packageName) {
                container.sessionEngine.getRemainingBannerInfo(prevPkg)
                    ?.takeIf { !container.sessionEngine.evaluateLockStatus(prevPkg).isLocked }
            } else {
                container.sessionEngine.getRecentTimedAppForRecentsBanner()
            }
            if (recent != null) {
                val label = container.installedApps.getAppLabel(recent.packageName)
                recentsPillPkg = recent.packageName
                recentsPillShownAtElapsedMs = nowElapsed
                container.diagnosticLogger.log("PILL_SHOW") {
                    "mode=launcher pkg=${recent.packageName} dailyRem=${recent.dailyRemainingSec} blockRem=${recent.blockRemainingSec} emergRem=${recent.emergencyRemainingSec}"
                }
                timerBanner?.show(label, recent, liveTick = false, prominent = true, durationMs = 5_000L)
            } else {
                recentsPillPkg = null
                timerBanner?.hide()
            }
            return
        }

        if (activeSnap != null && activeSnap.packageName == pkg) {
            val info = container.sessionEngine.getRemainingBannerInfo(pkg)
            if (info != null && pkg != lastBannerPkg) {
                lastBannerPkg = pkg
                recentsPillPkg = null
                val label = container.installedApps.getAppLabel(pkg)
                container.diagnosticLogger.log("PILL_SHOW") {
                    "mode=inapp pkg=$pkg dailyRem=${info.dailyRemainingSec} blockRem=${info.blockRemainingSec} emergRem=${info.emergencyRemainingSec}"
                }
                timerBanner?.show(label, info, liveTick = true, prominent = false, durationMs = 3_500L)
            }
        } else {
            lastBannerPkg = null
            recentsPillPkg = null
            timerBanner?.hide()
        }
    }

    private suspend fun reconcileDailyUsageFromSystem(container: CadenceContainer) {
        val settings = container.currentSettingsSnapshot
        val summary = container.screenTime.getTodaySummary(
            dailyResetMinute = settings.dailyResetMinute,
            excludedPackages = settings.excludedScreenTimePackages,
            forceRefresh = true
        )
        val managed = container.sessionEngine.getExplicitlyManagedPackages()
        for (stat in summary.appStats) {
            if (stat.packageName !in managed) continue
            val trackedSec = container.sessionEngine.getDailyUsage(stat.packageName).totalForegroundSec
            val driftSec = abs(stat.totalForegroundSec - trackedSec)
            if (driftSec > 15) {
                container.diagnosticLogger.log("USAGE_RECONCILE") {
                    "pkg=${stat.packageName} sysSec=${stat.totalForegroundSec} engineSec=$trackedSec driftSec=$driftSec"
                }
            }
        }
        container.sessionEngine.seedDailyUsageFromSystem(
            statsByPkg = summary.appStats.associate { it.packageName to it.totalForegroundSec },
            opensByPkg = summary.appStats.associate { it.packageName to it.launchCount }
        )
    }

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val container = (application as? CadenceApp)?.container
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        container?.diagnosticLogger?.log("SCREEN_OFF")
                        lastScreenOffElapsedMs = SystemClock.elapsedRealtime()
                        pollJob?.cancel()
                        pollJob = null
                        tracker.reset()
                        initialReconstructed = false
                        lastPollWallMs = 0L
                        lastBannerPkg = null
                        recentsPillPkg = null
                        recentsPillShownAtElapsedMs = 0L
                        timerBanner?.hide()
                        container?.let {
                            it.sessionEngine.onScreenOff()
                            it.reminderManager.clearAllReminders()
                        }
                        refreshForeground()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        container?.diagnosticLogger?.log("SCREEN_ON") {
                            "interactive=${isInteractive()} keyguardLocked=${isKeyguardLocked()}"
                        }
                        if (isInteractive()) {
                            container?.onDateOrClockChangedAsync()
                            startPollingIfNeeded()
                        }
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        container?.diagnosticLogger?.log("USER_PRESENT") {
                            "interactive=${isInteractive()} keyguardLocked=${isKeyguardLocked()}"
                        }
                        container?.onDateOrClockChangedAsync()
                        // Unconditionally start polling on USER_PRESENT; loop waits if keyguard is still dismissing.
                        startPollingIfNeeded()
                    }
                    Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED -> {
                        container?.onDateOrClockChangedAsync()
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        screenReceiver = receiver
    }

    private fun registerPackageReceiver() {
        if (packageReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                refreshPackageSets(forceRefresh = true)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        packageReceiver = receiver
    }

    companion object {
        const val CHANNEL_MONITOR = "cadence_app_monitor"
        private const val INITIAL_LOOKBACK_MS = 4L * 60 * 60_000L
        private const val MAX_POLL_WINDOW_MS = 60_000L
        private const val POLL_STALL_WARN_MS = 2_000L
        private const val RECONCILE_INTERVAL_MS = 5 * 60_000L
        private const val POLL_TURBO_MS = 100L
        private const val POLL_ARMED_MS = 250L
        private const val POLL_CALM_MS = 400L

        private val IGNORED_PACKAGES = hashSetOf(
            "com.android.systemui",
            "android",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller",
            "com.samsung.android.app.cocktailbarservice",
            "com.samsung.android.honeyboard",
            "com.google.android.inputmethod.latin",
            "com.samsung.android.samsungpassautofill",
            "com.samsung.android.app.smartcapture",
            "com.samsung.android.biometrics.app.setting",
            "com.google.android.gms"
        )

        @Volatile
        private var instanceRef: WeakReference<CadenceMonitorService>? = null

        fun current(): CadenceMonitorService? = instanceRef?.get()

        fun start(context: Context) {
            val intent = Intent(context, CadenceMonitorService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CadenceMonitorService::class.java))
        }
    }
}
