package com.cadence.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.cadence.app.util.PermissionChecker
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * Schedules zero-polling exact wakeups ONLY when a timed Lock Now, schedule transition,
 * or weekly screen-time summary exists. Replaces WorkManager completely (zero extra DB/init).
 */
class AlarmScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun scheduleLockNowExpiry(triggerAtEpochMs: Long?) {
        val pi = pendingIntent(ACTION_LOCK_NOW_EXPIRED, REQ_LOCK_NOW)
        if (triggerAtEpochMs == null || triggerAtEpochMs <= System.currentTimeMillis()) {
            alarmManager.cancel(pi)
            return
        }
        scheduleExactOrFallback(triggerAtEpochMs, pi)
    }

    fun scheduleNextScheduleBoundary(triggerAtEpochMs: Long?) {
        val pi = pendingIntent(ACTION_SCHEDULE_BOUNDARY, REQ_SCHEDULE)
        if (triggerAtEpochMs == null || triggerAtEpochMs <= System.currentTimeMillis()) {
            alarmManager.cancel(pi)
            return
        }
        scheduleExactOrFallback(triggerAtEpochMs, pi)
    }

    fun scheduleWeeklySummary(
        enabled: Boolean,
        isoDayOfWeek: Int,
        hour: Int,
        minute: Int
    ) {
        val pi = pendingIntent(ACTION_WEEKLY_SUMMARY, REQ_WEEKLY_SUMMARY)
        if (!enabled) {
            alarmManager.cancel(pi)
            return
        }
        val now = ZonedDateTime.now()
        val targetDow = DayOfWeek.of(isoDayOfWeek.coerceIn(1, 7))
        val targetTime = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        var next = now.with(TemporalAdjusters.nextOrSame(targetDow))
            .withHour(targetTime.hour)
            .withMinute(targetTime.minute)
            .withSecond(0)
            .withNano(0)
        if (!next.isAfter(now.plusMinutes(1))) {
            next = next.plusWeeks(1)
        }
        scheduleExactOrFallback(next.toInstant().toEpochMilli(), pi)
    }

    private fun scheduleExactOrFallback(triggerAtEpochMs: Long, pi: PendingIntent) {
        runCatching {
            if (PermissionChecker.canScheduleExactAlarms(context)) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtEpochMs, pi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtEpochMs, pi)
            }
        }
    }

    private fun pendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, CadenceAlarmReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val ACTION_LOCK_NOW_EXPIRED = "com.cadence.app.action.LOCK_NOW_EXPIRED"
        const val ACTION_SCHEDULE_BOUNDARY = "com.cadence.app.action.SCHEDULE_BOUNDARY"
        const val ACTION_WEEKLY_SUMMARY = "com.cadence.app.action.WEEKLY_SUMMARY"
        private const val REQ_LOCK_NOW = 4101
        private const val REQ_SCHEDULE = 4102
        private const val REQ_WEEKLY_SUMMARY = 4103
    }
}
