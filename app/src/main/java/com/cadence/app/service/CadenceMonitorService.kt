package com.cadence.app.service

import android.app.KeyguardManager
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
 * Accessibility-free enforcement monitor for Banking-Safe Mode:
 * - Zero AccessibilityService binding -> compatible with banking apps (e.g. HSBC India) that
 *   restrict access when any Accessibility Service is enabled.
 * - Uses UsageStatsManager.queryEvents() ONLY while the screen is interactive, and stops its loop
 *   completely on ACTION_SCREEN_OFF for minimal battery usage.
 */
class CadenceMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var usageStatsManager: UsageStatsManager? = null
    private var lastForegroundPkg: String? = null
    private var lastQueriedMs: Long = 0L
    private var lastFallbackPkg: String? = null
    private var lastFallbackElapsedMs: Long = 0L
    private var imePackages: Set<String> = emptySet()

    private val ignoredPackages = setOf(
        "com.android.systemui",
        "android",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller"
    )

    override fun onCreate() {
        super.onCreate()
        instanceRef = WeakReference(this)
        usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        refreshImePackages()
        startForegroundQuietly()
        registerScreenReceiver()
        if (isUnlockedAndInteractive()) {
            startPollingIfNeeded()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundQuietly()
        refreshImePackages()
        if (isUnlockedAndInteractive()) {
            startPollingIfNeeded()
        }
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

    private fun isUnlockedAndInteractive(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return pm?.isInteractive != false && km?.isKeyguardLocked != true
    }

    private fun refreshImePackages() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imePackages = imm?.enabledInputMethodList?.mapNotNull { it.packageName }?.toSet().orEmpty()
    }

    fun resetLastForegroundPackage() {
        lastForegroundPkg = null
        lastFallbackPkg = null
    }

    fun launchBlockScreen(targetPackage: String, status: AppLockStatus) {
        val intent = BlockActivity.createIntent(this, targetPackage, status)
        if (Settings.canDrawOverlays(this)) {
            lastForegroundPkg = null
            runCatching { startActivity(intent) }.onFailure {
                showBlockFallbackAlert(targetPackage, intent)
            }
        } else {
            // Keep lastForegroundPkg set so the 1.5s lookback doesn't spam alerts on every poll tick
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
            runCatching { startActivity(intent) }.onFailure {
                resumeAfterMindfulPauseFallback(targetPackage)
            }
        } else {
            // Without overlay permission, don't trap or drop session tracking: mark pause approved & track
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
        if (targetPackage == lastFallbackPkg && nowElapsed - lastFallbackElapsedMs < 12_000L) {
            return
        }
        lastFallbackPkg = targetPackage
        lastFallbackElapsedMs = nowElapsed
        val container = (application as? CadenceApp)?.container ?: return
        val label = container.installedApps.getAppLabel(targetPackage)
        container.reminderManager.triggerBlockFallbackNotification(label, intent)
    }

    private fun startForegroundQuietly() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_BANKING_SAFE,
                "Banking-Safe Monitor",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Runs Cadence app timers and Focus without Accessibility permissions."
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
        )
        val openPi = PendingIntent.getActivity(
            this,
            NOTIF_ID,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_BANKING_SAFE)
            .setSmallIcon(R.drawable.ic_cadence_timer)
            .setContentTitle("Cadence Banking-Safe active")
            .setContentText("Monitoring timers without Accessibility")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openPi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun startPollingIfNeeded() {
        if (pollJob?.isActive == true) return
        pollJob = serviceScope.launch {
            val container = (application as? CadenceApp)?.container ?: return@launch
            container.awaitInitialHydration()
            lastQueriedMs = System.currentTimeMillis() - 5_000L
            while (isActive) {
                runCatching {
                    val pkg = queryLatestForegroundPackage()
                    if (pkg != null && pkg !in ignoredPackages && pkg !in imePackages && pkg != lastForegroundPkg) {
                        lastForegroundPkg = pkg
                        container.sessionEngine.onForegroundAppChanged(pkg)
                    }
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun queryLatestForegroundPackage(): String? {
        val usm = usageStatsManager ?: return null
        val now = System.currentTimeMillis()
        val begin = maxOf(lastQueriedMs - 1_500L, now - 6_000L)
        val events = runCatching { usm.queryEvents(begin, now) }.getOrNull() ?: return null
        val ev = UsageEvents.Event()
        var latestPkg: String? = null
        var latestTs = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(ev)
            val isResume = ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                @Suppress("DEPRECATION") (ev.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND)
            if (isResume && ev.timeStamp >= latestTs) {
                val p = ev.packageName
                if (!p.isNullOrBlank() && p !in ignoredPackages && p !in imePackages) {
                    latestTs = ev.timeStamp
                    latestPkg = p
                }
            }
        }
        lastQueriedMs = now
        return latestPkg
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
                        if (isUnlockedAndInteractive()) {
                            startPollingIfNeeded()
                        }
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
        private const val CHANNEL_BANKING_SAFE = "cadence_banking_safe"
        private const val NOTIF_ID = 8902
        private const val POLL_INTERVAL_MS = 1_100L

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
