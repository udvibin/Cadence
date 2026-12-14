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
        "com.android.permissioncontroller",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.google.android.ext.services",
        "com.android.companiondevicemanager"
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

        val launchablePkgs = installedApps.getLaunchablePackageSet()
        val stats = queryRangeForegroundStats(
            startMs = startMs,
            endMs = nowEpochMs,
            excludedPackages = buildExclusionSet(excludedPackages),
            allowedPackages = launchablePkgs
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
        val launchablePkgs = installedApps.getLaunchablePackageSet()

        // Single 14-day UsageEvents IPC pass partitioned into 8 contiguous buckets:
        // bucket 0 = previous 7 days, buckets 1..7 = each of the 7 current logical days.
        val boundaries = LongArray(9)
        boundaries[0] = startOfLogicalDayEpochMs(logicalToday.minusDays(13), dailyResetMinute, zone)
        for (i in 0..6) {
            val day = logicalToday.minusDays((6 - i).toLong())
            boundaries[i + 1] = startOfLogicalDayEpochMs(day, dailyResetMinute, zone)
        }
        boundaries[8] = maxOf(nowEpochMs, boundaries[7])

        val prevDurByPkg = HashMap<String, Long>()
        val dayDurByPkg = Array(7) { HashMap<String, Long>() }
        val dayLaunchByPkg = Array(7) { HashMap<String, Int>() }

        val manager = usageStatsManager
        val events = if (manager != null && boundaries[8] > boundaries[0]) {
            runCatching { manager.queryEvents(boundaries[0], boundaries[8]) }.getOrNull()
        } else {
            null
        }

        if (events != null) {
            val activeStartByPkg = HashMap<String, Long>()
            val event = UsageEvents.Event()

            fun recordSpan(pkg: String, rawStart: Long, rawEnd: Long) {
                val s = maxOf(rawStart, boundaries[0])
                val e = minOf(rawEnd, boundaries[8])
                if (e <= s) return
                for (b in 0..7) {
                    val bStart = boundaries[b]
                    val bEnd = boundaries[b + 1]
                    if (e <= bStart) break
                    if (s >= bEnd) continue
                    val overlap = minOf(e, bEnd) - maxOf(s, bStart)
                    if (overlap > 0L) {
                        if (b == 0) {
                            prevDurByPkg[pkg] = (prevDurByPkg[pkg] ?: 0L) + overlap
                        } else {
                            val map = dayDurByPkg[b - 1]
                            map[pkg] = (map[pkg] ?: 0L) + overlap
                        }
                    }
                }
            }

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val ts = event.timeStamp.coerceIn(boundaries[0], boundaries[8])
                val type = event.eventType

                val isScreenOff = type == UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
                    type == UsageEvents.Event.KEYGUARD_SHOWN
                if (isScreenOff) {
                    for ((openPkg, start) in activeStartByPkg) {
                        if (ts > start) recordSpan(openPkg, start, ts)
                    }
                    activeStartByPkg.clear()
                    continue
                }

                val pkg = event.packageName ?: continue
                if (pkg in exclusions) continue
                if (launchablePkgs.isNotEmpty() && pkg !in launchablePkgs) continue

                val isResume = type == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && type == UsageEvents.Event.ACTIVITY_RESUMED)
                val isPause = type == UsageEvents.Event.MOVE_TO_BACKGROUND ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        (type == UsageEvents.Event.ACTIVITY_PAUSED || type == UsageEvents.Event.ACTIVITY_STOPPED))

                when {
                    isResume -> {
                        if (!activeStartByPkg.containsKey(pkg)) {
                            activeStartByPkg[pkg] = ts
                            if (ts >= boundaries[1]) {
                                for (d in 0..6) {
                                    if (ts < boundaries[d + 2] || d == 6) {
                                        val launches = dayLaunchByPkg[d]
                                        launches[pkg] = (launches[pkg] ?: 0) + 1
                                        break
                                    }
                                }
                            }
                        }
                    }
                    isPause -> {
                        val start = activeStartByPkg.remove(pkg)
                        if (start != null && ts > start) {
                            recordSpan(pkg, start, ts)
                        }
                    }
                }
            }

            // Close any session still active at nowEpochMs
            for ((openPkg, start) in activeStartByPkg) {
                if (boundaries[8] > start) {
                    recordSpan(openPkg, start, boundaries[8])
                }
            }
        }

        val dailyTotals = ArrayList<DayUsageTotal>(7)
        val weekTotalsByPkg = HashMap<String, Int>()
        val weekLaunchesByPkg = HashMap<String, Int>()
        val perDayAppStats = LinkedHashMap<String, List<AppUsageStat>>(7)

        for (i in 0..6) {
            val day = logicalToday.minusDays((6 - i).toLong())
            val dateKey = day.format(DateTimeFormatter.ISO_LOCAL_DATE)
            val launches = dayLaunchByPkg[i]
            val dayStats = dayDurByPkg[i].entries
                .asSequence()
                .filter { it.value >= 1000L }
                .map { (pkg, ms) ->
                    AppUsageStat(
                        packageName = pkg,
                        label = installedApps.getAppLabel(pkg),
                        totalForegroundSec = (ms / 1000L).toInt(),
                        launchCount = launches[pkg] ?: 0
                    )
                }
                .sortedByDescending { it.totalForegroundSec }
                .toList()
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

        val prevTotalSec = prevDurByPkg.values
            .asSequence()
            .filter { it >= 1000L }
            .sumOf { (it / 1000L).toInt() }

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
        excludedPackages: Set<String>,
        allowedPackages: Set<String>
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
                ms >= 1000L &&
                    pkg !in excludedPackages &&
                    (allowedPackages.isEmpty() || pkg in allowedPackages)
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
        val result = HashSet<String>(defaultSystemExclusions.size + userExcluded.size + 4)
        result.addAll(defaultSystemExclusions)
        result.add(context.packageName) // Exclude Cadence itself (matches Digital Wellbeing)
        result.addAll(userExcluded)
        installedApps.getDefaultLauncherPackage()?.let { result.add(it) }
        return result
    }
}
