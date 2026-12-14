package com.cadence.app.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cadence.app.CadenceApp
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/**
 * Runs once per week at the user's chosen day/time to post the Weekly Screen Time Summary
 * notification (total time, daily avg, week-over-week change, and top apps) using UsageStatsManager.
 */
class WeeklySummaryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? CadenceApp ?: return Result.success()
        val container = app.container
        val settings = container.settingsStore.getCurrent()

        if (settings.weeklySummaryEnabled) {
            val report = container.screenTime.getWeeklyReport(
                dailyResetMinute = settings.dailyResetMinute,
                excludedPackages = settings.excludedScreenTimePackages
            )
            container.reminderManager.postWeeklySummaryNotification(report)
            scheduleNext(
                context = applicationContext,
                enabled = true,
                isoDayOfWeek = settings.weeklySummaryDayOfWeek,
                hour = settings.weeklySummaryHour,
                minute = settings.weeklySummaryMinute
            )
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "cadence_weekly_summary"

        fun scheduleNext(
            context: Context,
            enabled: Boolean,
            isoDayOfWeek: Int,
            hour: Int,
            minute: Int
        ) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(UNIQUE_WORK_NAME)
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

            val delayMs = Duration.between(now, next).toMillis().coerceAtLeast(60_000L)
            val request = OneTimeWorkRequestBuilder<WeeklySummaryWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .build()

            wm.enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
