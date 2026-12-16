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

/**
 * The single foreground-app monitor that powers every timer, schedule, Focus lock,
 * live active-timer notification, and remaining-time pill.
 *
 * Reliability invariants:
 * - Zero Accessibility: uses UsageStatsManager events only (banking/UPI safe).
 * - Wide initial foreground reconstruction (30m lookback) on start / unlock so unlocking
 *   straight back into an already-open timed app immediately starts its block countdown.
 * - Strictly ignores non-launchable system/autofill/overlay popups (Samsung Pass, GMS,
 *   IME, Edge Panel, etc.) so transient overlays NEVER silently cancel an active block timer.
 * - 1-second watchdog ticks `sessionEngine.tickActiveSessionIfDue()` so OEM Handler throttling
 *   can never stop a 5-minute block from closing the app on time.
 * - Adaptive speed: 100ms on launcher when a lock is armed, 250ms in apps when armed,
 *   400ms for calm timers, 0ms (loop cancelled) while screen is off/locked.
 */
class CadenceMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var usageStatsManager: UsageStatsManager? = null
    private var timerBanner: TimerBannerOverlay? = null
    private val reusableEvent = UsageEvents.Event()

    @Volatile private var lastForegroundPkg: String? = null
    @Volatile private var forceLockRecheck = false
    private var lastEventTs = 0L
    private var lastHandledResumeTs = 0L
    private var lastFallbackPkg: String? = null
    private var lastFallbackElapsedMs = 0L
    private var lastBannerPkg: String? = null
    private var lastPausedBannerTs = 0L

    @Volatile private var imePackages: Set<String> = emptySet()
    @Volatile private var launcherPackages: Set<String> = emptySet()
    @Volatile private var launchablePackages: Set<String> = emptySet()

    override fun onCreate() {
        super.onCreate()
        instanceRef = WeakReference(this)
        usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        timerBanner = TimerBannerOverlay(applicationContext)
        refreshPackageSets()
        refreshForeground()
        registerScreenReceiver()
        if (isUnlockedAndInteractive()) startPollingIfNeeded()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        refreshForeground()
        refreshPackageSets()
        if (isUnlockedAndInteractive()) startPollingIfNeeded()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        pollJob?.cancel()
        timerBanner?.hide()
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
        (application as? CadenceApp)?.container?.let {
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

    /** Re-posts the single foreground notification whenever Focus or an active timed session changes. */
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
        if (info.blockRemainingSec == null && info.dailyRemainingSec == null) return null
        val label = container.installedApps.getAppLabel(snap.packageName)
        return container.reminderManager.buildActiveTimerNotification(
            appLabel = label,
            blockRemainingSec = info.blockRemainingSec,
            dailyRemainingSec = info.dailyRemainingSec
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
        lastForegroundPkg = null
        lastHandledResumeTs = 0L
        lastFallbackPkg = null
        lastBannerPkg = null
        lastPausedBannerTs = 0L
        forceLockRecheck = true
    }

    fun launchBlockScreen(targetPackage: String, status: AppLockStatus) {
        timerBanner?.hide()
        lastBannerPkg = null
        val intent = BlockActivity.createIntent(this, targetPackage, status)
        if (Settings.canDrawOverlays(this)) {
            lastForegroundPkg = targetPackage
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
        timerBanner?.hide()
        val intent = BlockActivity.createMindfulPauseIntent(
            context = this,
            packageName = targetPackage,
            openCountToday = openCountToday,
            pauseDurationSec = pauseDurationSec
        )
        if (Settings.canDrawOverlays(this)) {
            lastForegroundPkg = targetPackage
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
        lastForegroundPkg = null
        container.sessionEngine.onForegroundAppChanged(targetPackage)
    }

    private fun showBlockFallbackAlert(targetPackage: String, intent: Intent) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (targetPackage == lastFallbackPkg && nowElapsed - lastFallbackElapsedMs < 12_000L) return
        lastFallbackPkg = targetPackage
        lastFallbackElapsedMs = nowElapsed
        val container = (application as? CadenceApp)?.container ?: return
        val label = container.installedApps.getAppLabel(targetPackage)
        container.reminderManager.triggerBlockFallbackNotification(label, intent)
    }

    // ---------------------------------------------------------------------------------------
    // Adaptive zero-allocation foreground polling + deadline watchdog
    // ---------------------------------------------------------------------------------------

    private fun isUnlockedAndInteractive(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return pm?.isInteractive != false && km?.isKeyguardLocked != true
    }

    private fun refreshPackageSets() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imePackages = imm?.enabledInputMethodList?.mapNotNull { it.packageName }?.toSet().orEmpty()
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        launcherPackages = runCatching {
            packageManager.queryIntentActivities(home, 0).mapNotNull { it.activityInfo?.packageName }.toSet()
        }.getOrDefault(emptySet())
        val container = (application as? CadenceApp)?.container
        if (container != null) {
            serviceScope.launch {
                launchablePackages = runCatching { container.installedApps.getLaunchablePackageSet() }
                    .getOrDefault(launchablePackages)
            }
        }
    }

    private fun isSignificantPackage(pkg: String, container: CadenceContainer): Boolean {
        if (pkg in IGNORED_PACKAGES || pkg in imePackages) return false
        if (pkg == packageName || pkg in launcherPackages) return true
        val launchable = launchablePackages
        if (launchable.isEmpty()) return true
        if (pkg in launchable) return true
        // Also allow explicitly paced/managed non-launcher packages (e.g. Settings)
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
            lastEventTs = 0L
            var lockOrFocus = false
            var nextPeriodicCheckMs = 0L
            while (isActive) {
                val now = System.currentTimeMillis()
                if (forceLockRecheck || now >= nextPeriodicCheckMs) {
                    forceLockRecheck = false
                    // Watchdog: guarantees active session blocks & daily limits fire even if Handler is throttled
                    runCatching { container.sessionEngine.tickActiveSessionIfDue() }
                    lockOrFocus = container.sessionEngine.hasActiveLockOrFocus()
                    nextPeriodicCheckMs = now + 1_000L
                }
                runCatching { pollOnce(container, now) }
                val pkg = lastForegroundPkg
                val onLaunchpad = pkg == null || pkg in launcherPackages || pkg == packageName
                delay(
                    when {
                        lockOrFocus && onLaunchpad -> POLL_TURBO_MS
                        lockOrFocus -> POLL_ARMED_MS
                        else -> POLL_CALM_MS
                    }
                )
            }
        }
    }

    private fun pollOnce(container: CadenceContainer, now: Long) {
        val usm = usageStatsManager ?: return

        // On first tick after start/unlock, scan a wide 30m window to reconstruct the TRUE open app
        // even if the user unlocked directly into an app that resumed minutes ago!
        if (lastForegroundPkg == null && lastEventTs == 0L) {
            val initial = detectInitialForegroundApp(usm, container, now)
            lastEventTs = now
            if (initial != null) {
                handleForegroundDetected(container, initial.first, initial.second, isNewPackage = true)
            }
            return
        }

        val begin = if (lastEventTs > 0L) maxOf(lastEventTs - 200L, now - 4_000L) else now - 4_000L
        val events = usm.queryEvents(begin, now) ?: return
        val ev = reusableEvent
        var latestPkg: String? = null
        var latestTs = 0L
        var pausedActivePkgTs = 0L
        val currentFg = lastForegroundPkg
        while (events.hasNextEvent()) {
            events.getNextEvent(ev)
            val type = ev.eventType
            val isResume = type == UsageEvents.Event.ACTIVITY_RESUMED ||
                @Suppress("DEPRECATION") (type == UsageEvents.Event.MOVE_TO_FOREGROUND)
            if (isResume && ev.timeStamp >= latestTs) {
                val p = ev.packageName
                if (!p.isNullOrEmpty() && isSignificantPackage(p, container)) {
                    latestTs = ev.timeStamp
                    latestPkg = p
                }
            } else if (
                currentFg != null &&
                ev.packageName == currentFg &&
                (type == UsageEvents.Event.ACTIVITY_PAUSED ||
                    @Suppress("DEPRECATION") (type == UsageEvents.Event.MOVE_TO_BACKGROUND)) &&
                ev.timeStamp > pausedActivePkgTs
            ) {
                pausedActivePkgTs = ev.timeStamp
            }
        }

        // Detect swipe-up-and-hold into Recents/App Switcher IMMEDIATELY on ACTIVITY_PAUSED
        // even before the system launcher emits ACTIVITY_RESUMED (e.g., Samsung One UI Recents)!
        if (currentFg != null &&
            pausedActivePkgTs > lastHandledResumeTs &&
            pausedActivePkgTs > lastPausedBannerTs &&
            (latestPkg == null || latestPkg == currentFg || latestTs < pausedActivePkgTs)
        ) {
            lastPausedBannerTs = pausedActivePkgTs
            if (container.currentSettingsSnapshot.showTimerBanner &&
                currentFg !in launcherPackages &&
                currentFg != packageName
            ) {
                val info = container.sessionEngine.getRemainingBannerInfo(currentFg)
                    ?.takeIf { !container.sessionEngine.evaluateLockStatus(currentFg).isLocked }
                if (info != null) {
                    val label = container.installedApps.getAppLabel(currentFg)
                    timerBanner?.show(label, info, liveTick = false, prominent = true, durationMs = 8_000L)
                }
            }
        }

        val pkg = latestPkg ?: return
        if (latestTs > lastEventTs) lastEventTs = latestTs

        if (pkg != lastForegroundPkg) {
            handleForegroundDetected(container, pkg, latestTs, isNewPackage = true)
        } else if (latestTs > lastHandledResumeTs) {
            // Same app resumed again (e.g. returned from Recents or re-launched):
            // re-enforce if locked, otherwise dismiss Recents pill cleanly.
            lastHandledResumeTs = latestTs
            if (container.sessionEngine.evaluateLockStatus(pkg).isLocked) {
                container.sessionEngine.onForegroundAppChanged(pkg)
            } else if (lastPausedBannerTs > 0L && latestTs > lastPausedBannerTs) {
                timerBanner?.hide()
            }
        }
    }

    /**
     * Reconstructs the currently open foreground app across up to 30 minutes of UsageEvents
     * by tracking RESUMED vs PAUSED/STOPPED pairs, falling back to the most recent RESUMED app.
     */
    private fun detectInitialForegroundApp(
        usm: UsageStatsManager,
        container: CadenceContainer,
        now: Long
    ): Pair<String, Long>? {
        val events = usm.queryEvents(now - INITIAL_LOOKBACK_MS, now) ?: return null
        val ev = reusableEvent
        val openByPkg = HashMap<String, Long>(8)
        var lastResumedPkg: String? = null
        var lastResumedTs = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(ev)
            val p = ev.packageName ?: continue
            if (p.isEmpty() || !isSignificantPackage(p, container)) continue
            when (ev.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED,
                @Suppress("DEPRECATION") UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    openByPkg[p] = ev.timeStamp
                    if (ev.timeStamp >= lastResumedTs) {
                        lastResumedTs = ev.timeStamp
                        lastResumedPkg = p
                    }
                }
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED,
                @Suppress("DEPRECATION") UsageEvents.Event.MOVE_TO_BACKGROUND -> {
                    openByPkg.remove(p)
                }
            }
        }
        val activeEntry = openByPkg.entries.maxByOrNull { it.value }
        return when {
            activeEntry != null -> activeEntry.key to activeEntry.value
            lastResumedPkg != null -> lastResumedPkg to lastResumedTs
            else -> null
        }
    }

    private fun handleForegroundDetected(
        container: CadenceContainer,
        pkg: String,
        eventTs: Long,
        isNewPackage: Boolean
    ) {
        val prevPkg = lastForegroundPkg
        lastForegroundPkg = pkg
        lastHandledResumeTs = eventTs

        if (isNewPackage) {
            container.sessionEngine.onForegroundAppChanged(pkg)
        }

        // Update unified live notification (shows active block/daily countdown if timed app is open)
        refreshForeground()

        // Update sleek bottom remaining-time pill (ONLY on timed apps or Launcher/Recents after timed app)
        val showBanner = container.currentSettingsSnapshot.showTimerBanner
        if (!showBanner) {
            timerBanner?.hide()
            return
        }

        if (pkg in launcherPackages) {
            // User minimized to Recents / Home right after a timed app -> ALWAYS show prominent Indigo pill
            lastBannerPkg = null
            val recent = if (prevPkg != null && prevPkg !in launcherPackages && prevPkg != packageName) {
                container.sessionEngine.getRemainingBannerInfo(prevPkg)
                    ?.takeIf { !container.sessionEngine.evaluateLockStatus(prevPkg).isLocked }
            } else {
                container.sessionEngine.getRecentTimedAppForRecentsBanner()
            }
            if (recent != null) {
                val label = container.installedApps.getAppLabel(recent.packageName)
                timerBanner?.show(label, recent, liveTick = false, prominent = true, durationMs = 8_000L)
            } else {
                timerBanner?.hide()
            }
            return
        }

        val snap = container.sessionEngine.getActiveSessionSnapshot()
        if (snap != null && snap.packageName == pkg) {
            val info = container.sessionEngine.getRemainingBannerInfo(pkg)
            if (info != null && pkg != lastBannerPkg) {
                lastBannerPkg = pkg
                val label = container.installedApps.getAppLabel(pkg)
                timerBanner?.show(label, info, liveTick = true, prominent = false, durationMs = 4_500L)
            }
        } else {
            // Untimed app (banking, UPI, system, Cadence, etc.) -> NEVER show banner!
            lastBannerPkg = null
            timerBanner?.hide()
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        pollJob?.cancel()
                        pollJob = null
                        lastForegroundPkg = null
                        lastEventTs = 0L
                        lastBannerPkg = null
                        lastPausedBannerTs = 0L
                        timerBanner?.hide()
                        (application as? CadenceApp)?.container?.let {
                            it.sessionEngine.onScreenOff()
                            it.reminderManager.clearAllReminders()
                        }
                        refreshForeground()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        if (isUnlockedAndInteractive()) {
                            (application as? CadenceApp)?.container?.onDateOrClockChangedAsync()
                            startPollingIfNeeded()
                        }
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        (application as? CadenceApp)?.container?.onDateOrClockChangedAsync()
                        if (isUnlockedAndInteractive()) startPollingIfNeeded()
                    }
                    Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED -> {
                        (application as? CadenceApp)?.container?.onDateOrClockChangedAsync()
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

    companion object {
        const val CHANNEL_MONITOR = "cadence_app_monitor"
        private const val INITIAL_LOOKBACK_MS = 30 * 60_000L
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
