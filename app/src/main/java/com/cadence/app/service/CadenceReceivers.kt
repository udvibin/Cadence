package com.cadence.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.cadence.app.CadenceApp
import com.cadence.app.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val pending = goAsync()
        val app = context.applicationContext as? CadenceApp
        if (app == null) {
            pending.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                        app.container.restoreAfterBoot()
                        WidgetUpdater.updateAll(context)
                    }
                    Intent.ACTION_DATE_CHANGED,
                    Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED -> {
                        app.container.onDateOrClockChanged()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

class CadenceAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        val app = context.applicationContext as? CadenceApp
        if (app == null) {
            pending.finish()
            return
        }
        val action = intent?.action
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val container = app.container
                container.awaitInitialHydration()
                when (action) {
                    AlarmScheduler.ACTION_LOCK_NOW_EXPIRED -> {
                        container.clearExpiredLockNowIfNeeded()
                        WidgetUpdater.updateAll(context)
                        LockNowTileService.requestListeningUpdate(context)
                    }
                    AlarmScheduler.ACTION_STOP_FOCUS -> {
                        container.stopFocusMode(syncWidgets = true)
                    }
                    AlarmScheduler.ACTION_SCHEDULE_BOUNDARY -> {
                        CadenceAccessibilityService.current()?.resetLastHandledPackage()
                        CadenceMonitorService.current()?.resetLastForegroundPackage()
                        container.sessionEngine.reevaluateCurrentForeground()
                        container.rescheduleNextScheduleAlarm()
                        WidgetUpdater.updateAll(context)
                        LockNowTileService.requestListeningUpdate(context)
                    }
                    AlarmScheduler.ACTION_WEEKLY_SUMMARY -> {
                        val settings = container.settingsStore.getCurrent()
                        if (settings.weeklySummaryEnabled) {
                            val report = container.screenTime.getWeeklyReport(
                                dailyResetMinute = settings.dailyResetMinute,
                                excludedPackages = settings.excludedScreenTimePackages
                            )
                            container.reminderManager.postWeeklySummaryNotification(report)
                            container.alarmScheduler.scheduleWeeklySummary(
                                enabled = true,
                                isoDayOfWeek = settings.weeklySummaryDayOfWeek,
                                hour = settings.weeklySummaryHour,
                                minute = settings.weeklySummaryMinute
                            )
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
