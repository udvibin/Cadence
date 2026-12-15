package com.cadence.app.service

import android.accessibilityservice.AccessibilityService
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import com.cadence.app.CadenceApp
import com.cadence.app.domain.AppLockStatus
import com.cadence.app.ui.BlockActivity
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Ultra-lightweight AccessibilityService:
 * - Subscribes ONLY to TYPE_WINDOW_STATE_CHANGED (no view-hierarchy reads).
 * - Filters out SystemUI, IME, Cadence itself, and transient dialogs.
 * - Immediately delegates foreground package changes to SessionEngine (O(1) ignore for untracked apps).
 */
class CadenceAccessibilityService : AccessibilityService() {

    private var screenReceiver: BroadcastReceiver? = null
    private var lastHandledPackage: String? = null
    @Volatile
    private var ignoredImePackages: Set<String> = emptySet()

    private val ignoredPackages = setOf(
        "com.android.systemui",
        "android",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.samsung.android.app.cocktailbarservice", // Samsung Edge Panel overlay
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        refreshIgnoredImePackages()
        registerScreenReceiver()
        (application as? CadenceApp)?.container?.ensureEngineHydrated()
    }

    private fun refreshIgnoredImePackages() {
        runCatching {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ignoredImePackages = imm?.enabledInputMethodList
                ?.mapNotNull { it.packageName }
                ?.toSet()
                .orEmpty()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg.isBlank() || pkg in ignoredPackages || pkg in ignoredImePackages) return

        // Ignore transient non-activity dialogs/toasts from system overlays
        val className = event.className?.toString() ?: ""
        if (className.startsWith("android.widget.") || className.startsWith("android.inputmethodservice.")) {
            return
        }

        if (pkg == lastHandledPackage) return
        lastHandledPackage = pkg

        // Forward even when switching into Cadence itself so any active paced app
        // pauses immediately and dismisses its pre-expiry reminder notification.
        val container = (application as? CadenceApp)?.container ?: return
        if (container.isHydrated) {
            container.sessionEngine.onForegroundAppChanged(pkg)
        } else {
            // Cold-process race guard: finish hydrating rules from Room before evaluating
            container.scope.launch {
                container.awaitInitialHydration()
                if (lastHandledPackage == pkg) {
                    container.sessionEngine.onForegroundAppChanged(pkg)
                }
            }
        }
    }

    override fun onInterrupt() {
        // No-op: strictly event-driven
    }

    override fun onDestroy() {
        unregisterScreenReceiver()
        (application as? CadenceApp)?.container?.let { container ->
            container.sessionEngine.onScreenOff()
            container.reminderManager.clearAllReminders()
        }
        instanceRef = null
        super.onDestroy()
    }

    fun launchBlockScreen(targetPackage: String, status: AppLockStatus) {
        // Reset lastHandledPackage so re-opening the blocked app triggers again
        lastHandledPackage = null
        val intent = BlockActivity.createIntent(
            context = this,
            packageName = targetPackage,
            status = status
        )
        launchOverlayActivity(intent, BLOCK_PI_REQ_CODE)
    }

    fun launchMindfulPauseScreen(
        targetPackage: String,
        openCountToday: Int,
        pauseDurationSec: Int
    ) {
        // Keep lastHandledPackage = targetPackage until BlockActivity (com.cadence.app) draws,
        // preventing splash->main duplicate window events from re-triggering Mindful Pause.
        val intent = BlockActivity.createMindfulPauseIntent(
            context = this,
            packageName = targetPackage,
            openCountToday = openCountToday,
            pauseDurationSec = pauseDurationSec
        )
        launchOverlayActivity(intent, PAUSE_PI_REQ_CODE)
    }

    private fun launchOverlayActivity(intent: Intent, reqCode: Int) {
        // Android 14+ BAL-compliant background activity launch using AccessibilityService privilege
        // without requiring the SYSTEM_ALERT_WINDOW overlay permission.
        val launched = runCatching {
            val pi = PendingIntent.getActivity(
                this,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                    .toBundle()
                pi.send(this, 0, null, null, null, null, opts)
            } else {
                pi.send()
            }
            true
        }.getOrDefault(false)

        if (!launched) {
            runCatching { startActivity(intent) }.onFailure {
                // Ultimate fallback: drop user cleanly to Home if OEM blocks activity start
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        }
    }

    fun goHome() {
        lastHandledPackage = null
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    fun resetLastHandledPackage() {
        lastHandledPackage = null
    }

    fun pauseForBanking() {
        lastHandledPackage = null
        disableSelf()
    }

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_BACKGROUND -> {
                        lastHandledPackage = null
                        (application as? CadenceApp)?.container?.let { container ->
                            container.sessionEngine.onScreenOff()
                            container.reminderManager.clearAllReminders()
                        }
                    }
                    Intent.ACTION_USER_PRESENT,
                    Intent.ACTION_DATE_CHANGED,
                    Intent.ACTION_TIME_CHANGED -> {
                        lastHandledPackage = null
                        (application as? CadenceApp)?.container?.onDateOrClockChangedAsync()
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        screenReceiver = receiver
    }

    private fun unregisterScreenReceiver() {
        screenReceiver?.let {
            runCatching { unregisterReceiver(it) }
        }
        screenReceiver = null
    }

    companion object {
        private const val BLOCK_PI_REQ_CODE = 7101
        private const val PAUSE_PI_REQ_CODE = 7102

        @Volatile
        private var instanceRef: WeakReference<CadenceAccessibilityService>? = null

        fun current(): CadenceAccessibilityService? = instanceRef?.get()
    }
}
