package com.cadence.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.cadence.app.util.PermissionChecker

/**
 * Schedules zero-polling exact wakeups ONLY when a timed Lock Now or schedule transition exists.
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
        private const val REQ_LOCK_NOW = 4101
        private const val REQ_SCHEDULE = 4102
    }
}
