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
 * The single foreground-app monitor that powers every timer, schedule and Focus lock.
 *
 * - Zero Accessibility: foreground detection uses UsageStatsManager events only (banking/UPI safe).
 * - Adaptive speed: polls every 100ms while a lock is armed and the user is on the launcher
 *   (so a tapped locked app is caught within the launch animation), 250ms inside other apps,
 *   400ms when only non-locked timers exist, and 0ms (loop fully stopped) while the screen is off/locked.
 * - Zero allocations per poll (one reused UsageEvents.Event).
 * - Exactly ONE notification: the live Focus countdown while Focus runs, otherwise a silent
 *   minimized (no status-bar icon) one that can be hidden from Settings.
 */
class CadenceMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var usageStatsManager: UsageStatsManager? = null
    private val reusableEvent = UsageEvents.Event()

    @Volatile private var lastForegroundPkg: String? = null
    @Volatile private var forceLockRecheck = false
    private var lastEventTs = 0L
    private var lastHandledResumeTs = 0L
    private var lastFallbackPkg: String? = null
    private var lastFallbackElapsedMs = 0L

    @Volatile private var imePackages: Set<String> = emptySet()
    @Volatile private var launcherPackages: Set<String> = emptySet()

    override fun onCreate() {
        super.onCreate()
        instanceRef = WeakReference(this)
        usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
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
    // Single foreground notification (Focus countdown OR silent minimized monitor)
    // ---------------------------------------------------------------------------------------

    /** Re-posts the one foreground notification; called when Focus starts/stops/updates. */
    fun refreshForeground() {
        val container = (application as? CadenceApp)?.container
        val notification = container?.currentFocusNotification ?: buildMonitorNotification()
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
        forceLockRecheck = true
    }

    fun launchBlockScreen(targetPackage: String, status: AppLockStatus) {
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
            // Without overlay permission, don't trap or drop session tracking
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
    // Adaptive zero-allocation foreground polling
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
    }

    private fun startPollingIfNeeded() {
        if (pollJob?.isActive == true) return
        pollJob = serviceScope.launch {
            val container = (application as? CadenceApp)?.container ?: return@launch
            container.awaitInitialHydration()
            lastEventTs = 0L
            var lockOrFocus = false
            var nextLockCheckMs = 0L
            while (isActive) {
                val now = System.currentTimeMillis()
                if (forceLockRecheck || now >= nextLockCheckMs) {
                    forceLockRecheck = false
                    lockOrFocus = container.sessionEngine.hasActiveLockOrFocus()
                    nextLockCheckMs = now + 1_000L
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
        val begin = if (lastEventTs > 0L) maxOf(lastEventTs - 150L, now - 3_000L) else now - 3_000L
        val events = usm.queryEvents(begin, now) ?: return
        val ev = reusableEvent
        var latestPkg: String? = null
        var latestTs = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(ev)
            val type = ev.eventType
            val isResume = type == UsageEvents.Event.ACTIVITY_RESUMED ||
                @Suppress("DEPRECATION") (type == UsageEvents.Event.MOVE_TO_FOREGROUND)
            if (isResume && ev.timeStamp >= latestTs) {
                val p = ev.packageName
                if (!p.isNullOrEmpty() && p !in IGNORED_PACKAGES && p !in imePackages) {
                    latestTs = ev.timeStamp
                    latestPkg = p
                }
            }
        }
        val pkg = latestPkg ?: return
        if (latestTs > lastEventTs) lastEventTs = latestTs

        if (pkg != lastForegroundPkg) {
            lastForegroundPkg = pkg
            lastHandledResumeTs = latestTs
            container.sessionEngine.onForegroundAppChanged(pkg)
        } else if (latestTs > lastHandledResumeTs) {
            // Same app resumed again (e.g. re-launched from Recents): re-enforce if it is locked
            lastHandledResumeTs = latestTs
            if (container.sessionEngine.evaluateLockStatus(pkg).isLocked) {
                container.sessionEngine.onForegroundAppChanged(pkg)
            }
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
                        (application as? CadenceApp)?.container?.let {
                            it.sessionEngine.onScreenOff()
                            it.reminderManager.clearAllReminders()
                        }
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
            "com.google.android.inputmethod.latin"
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
