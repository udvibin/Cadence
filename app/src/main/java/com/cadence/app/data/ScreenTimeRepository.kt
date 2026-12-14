package com.cadence.app.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import com.cadence.app.domain.AppUsageStat
import com.cadence.app.domain.DailyScreenTimeSummary
import com.cadence.app.domain.DayUsageTotal
import com.cadence.app.domain.WeeklyScreenTimeReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Zero-battery-cost screen time analytics powered directly by Android's
 * system-maintained UsageStatsManager, queried strictly on demand (UI open,
 * widget refresh, or weekly digest worker).
 */
class ScreenTimeRepository(
    private val context: Context,
    private val installedApps: InstalledAppsRepository
) {
    private val usageStatsManager: UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    private val defaultSystemExclusions = setOf(
        "com.android.systemui",
        "android",
        "com.android.settings.intelligence",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller"
    )

    fun currentDateKey(
        nowEpochMs: Long = System.currentTimeMillis(),
        dailyResetMinute: Int = 0,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val shifted = Instant.ofEpochMilli(nowEpochMs)
            .atZone(zoneId)
            .minusMinutes(dailyResetMinute.toLong())
        return shifted.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)
    }

    fun startOfLogicalDayEpochMs(
        logicalDate: LocalDate,
        dailyResetMinute: Int = 0,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val resetTime = LocalTime.of(dailyResetMinute / 60, dailyResetMinute % 60)
        return ZonedDateTime.of(logicalDate, resetTime, zoneId).toInstant().toEpochMilli()
    }

    suspend fun getTodaySummary(
        dailyResetMinute: Int = 0,
        excludedPackages: Set<String> = emptySet(),
        nowEpochMs: Long = System.currentTimeMillis()
    ): DailyScreenTimeSummary = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val logicalToday = Instant.ofEpochMilli(nowEpochMs)
            .atZone(zone)
            .minusMinutes(dailyResetMinute.toLong())
            .toLocalDate()
        val startMs = startOfLogicalDayEpochMs(logicalToday, dailyResetMinute, zone)
        val dateKey = logicalToday.format(DateTimeFormatter.ISO_LOCAL_DATE)

        val stats = queryRangeForegroundStats(
            startMs = startMs,
            endMs = nowEpochMs,
            excludedPackages = buildExclusionSet(excludedPackages)
        )
        val totalSec = stats.sumOf { it.totalForegroundSec }
        DailyScreenTimeSummary(
            dateKey = dateKey,
            totalForegroundSec = totalSec,
            appStats = stats
        )
    }

    suspend fun getWeeklyReport(
        dailyResetMinute: Int = 0,
        excludedPackages: Set<String> = emptySet(),
        nowEpochMs: Long = System.currentTimeMillis()
    ): WeeklyScreenTimeReport = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val logicalToday = Instant.ofEpochMilli(nowEpochMs)
            .atZone(zone)
            .minusMinutes(dailyResetMinute.toLong())
            .toLocalDate()
        val exclusions = buildExclusionSet(excludedPackages)

        // Current 7 days (logicalToday - 6 days .. now)
        val dailyTotals = ArrayList<DayUsageTotal>(7)
        val weekTotalsByPkg = HashMap<String, Int>()
        val weekLaunchesByPkg = HashMap<String, Int>()
        val perDayAppStats = LinkedHashMap<String, List<AppUsageStat>>(7)

        for (offset in 6 downTo 0) {
            val day = logicalToday.minusDays(offset.toLong())
            val dateKey = day.format(DateTimeFormatter.ISO_LOCAL_DATE)
            val startMs = startOfLogicalDayEpochMs(day, dailyResetMinute, zone)
            val endMs = if (offset == 0) nowEpochMs else startOfLogicalDayEpochMs(day.plusDays(1), dailyResetMinute, zone)
            val dayStats = queryRangeForegroundStats(startMs, endMs, exclusions)
            perDayAppStats[dateKey] = dayStats
            val dayTotalSec = dayStats.sumOf { it.totalForegroundSec }
            dailyTotals.add(
                DayUsageTotal(
                    dateKey = dateKey,
                    dayLabel = day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    totalForegroundSec = dayTotalSec
                )
            )
            for (stat in dayStats) {
                weekTotalsByPkg[stat.packageName] = (weekTotalsByPkg[stat.packageName] ?: 0) + stat.totalForegroundSec
                weekLaunchesByPkg[stat.packageName] = (weekLaunchesByPkg[stat.packageName] ?: 0) + stat.launchCount
            }
        }

        // Previous 7 days for week-over-week comparison
        val prevStartMs = startOfLogicalDayEpochMs(logicalToday.minusDays(13), dailyResetMinute, zone)
        val prevEndMs = startOfLogicalDayEpochMs(logicalToday.minusDays(6), dailyResetMinute, zone)
        val prevStats = queryRangeForegroundStats(prevStartMs, prevEndMs, exclusions)
        val prevTotalSec = prevStats.sumOf { it.totalForegroundSec }

        val currentWeekTotal = dailyTotals.sumOf { it.totalForegroundSec }
        val deltaPercent = if (prevTotalSec >= 60) {
            (((currentWeekTotal - prevTotalSec).toDouble() / prevTotalSec.toDouble()) * 100.0).toInt()
        } else {
            null
        }

        val topApps = weekTotalsByPkg.entries
            .filter { it.value > 0 }
            .map { (pkg, sec) ->
                AppUsageStat(
                    packageName = pkg,
                    label = installedApps.getAppLabel(pkg),
                    totalForegroundSec = sec,
                    launchCount = weekLaunchesByPkg[pkg] ?: 0
                )
            }
            .sortedByDescending { it.totalForegroundSec }

        WeeklyScreenTimeReport(
            totalForegroundSec = currentWeekTotal,
            dailyAverageSec = currentWeekTotal / 7,
            previousWeekTotalSec = prevTotalSec,
            percentDeltaVsLastWeek = deltaPercent,
            dailyTotals = dailyTotals,
            topApps = topApps,
            perDayAppStats = perDayAppStats
        )
    }

    /**
     * Reconstructs exact foreground durations from UsageEvents.
     * Significantly more accurate than queryUsageStats buckets (which aggregate by UTC days).
     */
    private fun queryRangeForegroundStats(
        startMs: Long,
        endMs: Long,
        excludedPackages: Set<String>
    ): List<AppUsageStat> {
        val manager = usageStatsManager ?: return emptyList()
        if (endMs <= startMs) return emptyList()

        val events = runCatching { manager.queryEvents(startMs, endMs) }.getOrNull()
            ?: return emptyList()

        val activeStartByPkg = HashMap<String, Long>()
        val durationMsByPkg = HashMap<String, Long>()
        val launchCountByPkg = HashMap<String, Int>()
        val event = UsageEvents.Event()

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            val ts = event.timeStamp.coerceIn(startMs, endMs)
            val type = event.eventType

            val isResume = type == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && type == UsageEvents.Event.ACTIVITY_RESUMED)
            val isPause = type == UsageEvents.Event.MOVE_TO_BACKGROUND ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    (type == UsageEvents.Event.ACTIVITY_PAUSED || type == UsageEvents.Event.ACTIVITY_STOPPED))
            val isScreenOff = type == UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
                type == UsageEvents.Event.KEYGUARD_SHOWN

            when {
                isResume -> {
                    if (!activeStartByPkg.containsKey(pkg)) {
                        activeStartByPkg[pkg] = ts
                        launchCountByPkg[pkg] = (launchCountByPkg[pkg] ?: 0) + 1
                    }
                }
                isPause -> {
                    val start = activeStartByPkg.remove(pkg)
                    if (start != null && ts > start) {
                        durationMsByPkg[pkg] = (durationMsByPkg[pkg] ?: 0L) + (ts - start)
                    }
                }
                isScreenOff -> {
                    // Close all currently open foreground sessions on screen off
                    for ((openPkg, start) in activeStartByPkg) {
                        if (ts > start) {
                            durationMsByPkg[openPkg] = (durationMsByPkg[openPkg] ?: 0L) + (ts - start)
                        }
                    }
                    activeStartByPkg.clear()
                }
            }
        }

        // Close any session still active at endMs (capped to endMs)
        for ((openPkg, start) in activeStartByPkg) {
            if (endMs > start) {
                durationMsByPkg[openPkg] = (durationMsByPkg[openPkg] ?: 0L) + (endMs - start)
            }
        }

        return durationMsByPkg.entries
            .asSequence()
            .filter { (pkg, ms) ->
                ms >= 1000L && pkg !in excludedPackages
            }
            .map { (pkg, ms) ->
                AppUsageStat(
                    packageName = pkg,
                    label = installedApps.getAppLabel(pkg),
                    totalForegroundSec = (ms / 1000L).toInt(),
                    launchCount = launchCountByPkg[pkg] ?: 0
                )
            }
            .sortedByDescending { it.totalForegroundSec }
            .toList()
    }

    private fun buildExclusionSet(userExcluded: Set<String>): Set<String> {
        val result = HashSet<String>(defaultSystemExclusions.size + userExcluded.size + 2)
        result.addAll(defaultSystemExclusions)
        result.addAll(userExcluded)
        installedApps.getDefaultLauncherPackage()?.let { result.add(it) }
        return result
    }
}
