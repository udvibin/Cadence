package com.cadence.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.cadence.app.R
import com.cadence.app.domain.ReminderMode
import com.cadence.app.domain.WeeklyScreenTimeReport
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.MainActivity
import com.cadence.app.util.PermissionChecker
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Collections

class ReminderManager(private val context: Context) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val activeReminderIds = Collections.synchronizedSet(HashSet<Int>())

    fun ensureChannels() {
        val reminderChannel = NotificationChannel(
            CHANNEL_REMINDERS,
            "Session Reminders",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Heads-up warnings before an app block or daily limit ends."
            enableVibration(false) // Handled with custom distinct haptic patterns below
            setShowBadge(false)
        }

        val weeklyChannel = NotificationChannel(
            CHANNEL_WEEKLY_SUMMARY,
            "Weekly Screen Time Summary",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Weekly digest of your total screen time and top apps."
        }

        val focusChannel = NotificationChannel(
            CHANNEL_FOCUS_SESSION,
            "Focus Mode Timer",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent live countdown shown while Focus mode is active."
            enableVibration(false)
            setSound(null, null)
            setShowBadge(false)
        }

        notificationManager.createNotificationChannel(reminderChannel)
        notificationManager.createNotificationChannel(weeklyChannel)
        notificationManager.createNotificationChannel(focusChannel)
    }

    fun triggerPreExpiryReminder(
        packageName: String,
        appLabel: String,
        remainingSec: Int,
        isDailyLimit: Boolean,
        @Suppress("UNUSED_PARAMETER") mode: ReminderMode,
        isFinalWarning: Boolean
    ) {
        // Always deliver both gentle haptics and a heads-up notification that clears on app close
        if (isFinalWarning) {
            vibrateDoublePulse()
        } else {
            vibrateGentlePulse()
        }

        if (PermissionChecker.hasNotificationPermission(context)) {
            val scopeLabel = if (isDailyLimit) "daily limit" else "session block"
            val title = "$appLabel — ${formatDurationShort(remainingSec)} left"
            val body = "Wrapping up your $scopeLabel soon."

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                packageName.hashCode(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
                .setSmallIcon(R.drawable.ic_cadence_timer)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setOngoing(false)
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setTimeoutAfter((remainingSec + 1).coerceAtLeast(3) * 1000L)
                .setContentIntent(pi)
                .build()

            val notifId = reminderNotifId(packageName)
            activeReminderIds.add(notifId)
            notificationManager.notify(notifId, notification)
        }
    }

    fun clearReminder(packageName: String) {
        val notifId = reminderNotifId(packageName)
        activeReminderIds.remove(notifId)
        notificationManager.cancel(notifId)
    }

    /** Builds the live Focus countdown notification (null when notifications are not permitted). */
    fun buildFocusSessionNotification(
        untilEpochMs: Long?,
        startedAtEpochMs: Long,
        scopeSummary: String,
        canStopEarly: Boolean
    ): Notification? {
        if (!PermissionChecker.hasNotificationPermission(context)) return null
        ensureChannels()

        val nowMs = System.currentTimeMillis()
        val elapsedNow = SystemClock.elapsedRealtime()
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            FOCUS_SESSION_NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val customRv = RemoteViews(context.packageName, R.layout.notif_focus_active)
        applyNotificationTextColors(customRv)
        val fallbackSub: String
        if (untilEpochMs != null && untilEpochMs > nowMs) {
            val remMs = (untilEpochMs - nowMs).coerceAtLeast(1_000L)
            val endClock = Instant.ofEpochMilli(untilEpochMs)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("h:mm a"))
            val chronoBase = elapsedNow + remMs
            customRv.setChronometerCountDown(R.id.notif_chronometer, true)
            customRv.setChronometer(R.id.notif_chronometer, chronoBase, null, true)
            customRv.setTextViewText(R.id.notif_countdown_suffix, "left")
            fallbackSub = "Ends $endClock · $scopeSummary"
            customRv.setTextViewText(R.id.notif_subtitle, fallbackSub)
        } else {
            val elapsedSinceStartMs = (nowMs - startedAtEpochMs).coerceAtLeast(0L)
            val chronoBase = elapsedNow - elapsedSinceStartMs
            customRv.setChronometerCountDown(R.id.notif_chronometer, false)
            customRv.setChronometer(R.id.notif_chronometer, chronoBase, null, true)
            customRv.setTextViewText(R.id.notif_countdown_suffix, "in Focus")
            fallbackSub = "Until turned off · $scopeSummary"
            customRv.setTextViewText(R.id.notif_subtitle, fallbackSub)
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_FOCUS_SESSION)
            .setSmallIcon(R.drawable.ic_cadence_lock)
            .setContentTitle("Focus active")
            .setContentText(fallbackSub)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(customRv)
            .setCustomBigContentView(customRv)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setColor(0xFF3B38C9.toInt())
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setContentIntent(openPi)

        if (untilEpochMs != null && untilEpochMs > nowMs) {
            builder.setTimeoutAfter((untilEpochMs - nowMs).coerceAtLeast(1_000L))
        }

        if (canStopEarly) {
            val stopIntent = Intent(context, CadenceAlarmReceiver::class.java)
                .setAction(AlarmScheduler.ACTION_STOP_FOCUS)
            val stopPi = PendingIntent.getBroadcast(
                context,
                FOCUS_SESSION_NOTIF_ID + 1,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "End Focus", stopPi)
        }

        return builder.build()
    }

    fun postFocusNotification(notification: Notification) {
        notificationManager.notify(FOCUS_SESSION_NOTIF_ID, notification)
    }

    /**
     * Live ticking notification shown on the unified foreground slot while inside a timed app,
     * displaying both remaining block time and remaining daily budget with zero duplicate alerts.
     */
    fun buildActiveTimerNotification(
        appLabel: String,
        blockRemainingSec: Int?,
        dailyRemainingSec: Int?,
        emergencyRemainingSec: Int? = null
    ): Notification? {
        if (!PermissionChecker.hasNotificationPermission(context)) return null
        ensureChannels()

        val primarySec: Int
        val suffix: String
        val subtitle: String
        val titleText: String

        when {
            emergencyRemainingSec != null -> {
                primarySec = emergencyRemainingSec.coerceAtLeast(1)
                suffix = "left · Emergency pass"
                subtitle = "$appLabel · Emergency override active"
                titleText = "$appLabel · ${formatDurationShort(primarySec)} $suffix"
            }
            dailyRemainingSec != null -> {
                primarySec = dailyRemainingSec.coerceAtLeast(1)
                suffix = "left today"
                subtitle = if (blockRemainingSec != null && blockRemainingSec < dailyRemainingSec) {
                    "$appLabel · ${formatDurationShort(blockRemainingSec)} left in block"
                } else {
                    "$appLabel · Cadence timer active"
                }
                titleText = "$appLabel · ${formatDurationShort(primarySec)} left today"
            }
            blockRemainingSec != null -> {
                primarySec = blockRemainingSec.coerceAtLeast(1)
                suffix = "left in block"
                subtitle = "$appLabel · Cadence timer active"
                titleText = "$appLabel · ${formatDurationShort(primarySec)} left in block"
            }
            else -> return null
        }

        val elapsedNow = SystemClock.elapsedRealtime()
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            FOCUS_SESSION_NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val customRv = RemoteViews(context.packageName, R.layout.notif_focus_active)
        applyNotificationTextColors(customRv)
        customRv.setChronometerCountDown(R.id.notif_chronometer, true)
        customRv.setChronometer(R.id.notif_chronometer, elapsedNow + primarySec * 1000L, null, true)
        customRv.setTextViewText(R.id.notif_countdown_suffix, suffix)
        customRv.setTextViewText(R.id.notif_subtitle, subtitle)

        return NotificationCompat.Builder(context, CHANNEL_FOCUS_SESSION)
            .setSmallIcon(R.drawable.ic_cadence_timer)
            .setContentTitle(titleText)
            .setContentText(subtitle)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(customRv)
            .setCustomBigContentView(customRv)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setTimeoutAfter((primarySec + 1L) * 1000L)
            .setColor(0xFF3B38C9.toInt())
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setContentIntent(openPi)
            .build()
    }

    fun cancelFocusSessionNotification() {
        notificationManager.cancel(FOCUS_SESSION_NOTIF_ID)
    }

    private fun applyNotificationTextColors(rv: RemoteViews) {
        val primary = context.getColor(R.color.notif_text_primary)
        val secondary = context.getColor(R.color.notif_text_secondary)
        rv.setTextColor(R.id.notif_chronometer, primary)
        rv.setTextColor(R.id.notif_countdown_suffix, primary)
        rv.setTextColor(R.id.notif_subtitle, secondary)
    }

    fun triggerBlockFallbackNotification(appLabel: String, openBlockIntent: Intent) {
        if (!PermissionChecker.hasNotificationPermission(context)) return
        ensureChannels()
        val pi = PendingIntent.getActivity(
            context,
            BLOCK_FALLBACK_NOTIF_ID,
            openBlockIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_cadence_lock)
            .setContentTitle("$appLabel is locked by Cadence")
            .setContentText("Tap to view timer or grant Display Over Other Apps for auto-blocking.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setTimeoutAfter(8_000L)
            .setContentIntent(pi)
            .build()
        notificationManager.notify(BLOCK_FALLBACK_NOTIF_ID, notification)
    }

    fun clearAllReminders() {
        val snapshot = synchronized(activeReminderIds) {
            val copy = activeReminderIds.toList()
            activeReminderIds.clear()
            copy
        }
        snapshot.forEach { notificationManager.cancel(it) }
    }

    fun postWeeklySummaryNotification(report: WeeklyScreenTimeReport) {
        if (!PermissionChecker.hasNotificationPermission(context)) return
        ensureChannels()

        val totalStr = formatDurationShort(report.totalForegroundSec)
        val avgStr = formatDurationShort(report.dailyAverageSec)
        val deltaStr = report.percentDeltaVsLastWeek?.let { delta ->
            when {
                delta < 0 -> " · ↓ ${-delta}% vs last week"
                delta > 0 -> " · ↑ $delta% vs last week"
                else -> " · same as last week"
            }
        } ?: ""

        val topAppsText = if (report.topApps.isEmpty()) {
            "No recorded app usage this week."
        } else {
            report.topApps.take(3).joinToString(" · ") {
                "${it.label} ${formatDurationShort(it.totalForegroundSec)}"
            }
        }

        val expandedLines = buildString {
            append("Daily avg: $avgStr$deltaStr\n")
            if (report.topApps.isNotEmpty()) {
                append("Most time spent:\n")
                report.topApps.take(5).forEachIndexed { idx, app ->
                    append("${idx + 1}. ${app.label} — ${formatDurationShort(app.totalForegroundSec)}")
                    if (idx < minOf(4, report.topApps.lastIndex)) append("\n")
                }
            }
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_WEEKLY_INSIGHTS)
        }
        val pi = PendingIntent.getActivity(
            context,
            WEEKLY_SUMMARY_NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_WEEKLY_SUMMARY)
            .setSmallIcon(R.drawable.ic_cadence_timer)
            .setContentTitle("Weekly Screen Time: $totalStr")
            .setContentText("Avg $avgStr/day$deltaStr · $topAppsText")
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedLines))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        notificationManager.notify(WEEKLY_SUMMARY_NOTIF_ID, notification)
    }

    fun vibrateGentlePulse() {
        vibrate(VibrationEffect.createOneShot(90L, 140))
    }

    fun vibrateDoublePulse() {
        vibrate(
            VibrationEffect.createWaveform(
                longArrayOf(0L, 90L, 90L, 130L),
                intArrayOf(0, 180, 0, 230),
                -1
            )
        )
    }

    fun vibrateLockConfirmation() {
        vibrate(VibrationEffect.createOneShot(140L, 220))
    }

    fun vibrateFocusToggle(activating: Boolean) {
        val effect = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsPrimitiveClick() -> {
                VibrationEffect.startComposition().apply {
                    if (activating) {
                        addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.7f)
                        addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 55)
                    } else {
                        addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.65f)
                    }
                }.compose()
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                VibrationEffect.createPredefined(
                    if (activating) VibrationEffect.EFFECT_HEAVY_CLICK else VibrationEffect.EFFECT_CLICK
                )
            }
            else -> VibrationEffect.createOneShot(if (activating) 35L else 18L, if (activating) 220 else 160)
        }
        vibrate(effect)
    }

    private fun getVibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    private fun supportsPrimitiveClick(): Boolean = runCatching {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            getVibrator()?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK) == true
    }.getOrDefault(false)

    private fun vibrate(effect: VibrationEffect) {
        runCatching {
            val vibrator = getVibrator()
            if (vibrator?.hasVibrator() == true) {
                vibrator.vibrate(effect)
            }
        }
    }

    private fun reminderNotifId(packageName: String): Int =
        REMINDER_BASE_ID + (packageName.hashCode() and 0x0FFF)

    companion object {
        const val CHANNEL_REMINDERS = "cadence_reminders"
        const val CHANNEL_WEEKLY_SUMMARY = "cadence_weekly_summary"
        const val CHANNEL_FOCUS_SESSION = "cadence_focus_session"
        private const val REMINDER_BASE_ID = 2000
        const val FOCUS_SESSION_NOTIF_ID = 8901
        private const val BLOCK_FALLBACK_NOTIF_ID = 8903
        private const val WEEKLY_SUMMARY_NOTIF_ID = 9001
    }
}
