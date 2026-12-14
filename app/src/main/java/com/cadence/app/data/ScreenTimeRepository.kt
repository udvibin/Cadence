package com.cadence.app.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import com.cadence.app.domain.AppUsageStat
import com.cadence.app.domain.DailyScreenTimeSummary
import com.cadence.app.domain.DayUsageTotal
import com.cadence.app.domain.UsageEventAggregator
import com.cadence.app.domain.UsageEventKind
import com.cadence.app.domain.UsageEventSample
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
 * widget refresh, or weekly digest alarm).
 *
 * Uses per-(package, activityClass, instanceId) tracking with a 2-hour pre-window
 * lookback so multi-activity apps (Instagram, X, etc.) and cross-midnight sessions
 * match Android Digital Wellbeing accurately.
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
        val endMs = maxOf(nowEpochMs, startMs)
        val dateKey = logicalToday.format(DateTimeFormatter.ISO_LOCAL_DATE)

        val exclusions = buildExclusionSet(excludedPackages)
        val launchablePkgs = installedApps.getLaunchablePackageSet()

        val boundaries = longArrayOf(startMs, endMs)
        val bucket = queryAndAggregate(
            boundaries = boundaries,
            excludedPackages = exclusions,
            allowedPackages = launchablePkgs
        ).firstOrNull()

        val stats = bucket?.let { toSortedAppStats(it.durationMsByPkg, it.launchCountByPkg) }.orEmpty()
        DailyScreenTimeSummary(
            dateKey = dateKey,
            totalForegroundSec = stats.sumOf { it.totalForegroundSec },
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

        val buckets = queryAndAggregate(
            boundaries = boundaries,
            excludedPackages = exclusions,
            allowedPackages = launchablePkgs
        )

        val prevTotalSec = buckets.getOrNull(0)?.durationMsByPkg?.values
            ?.asSequence()
            ?.filter { it >= 1000L }
            ?.sumOf { (it / 1000L).toInt() } ?: 0

        val dailyTotals = ArrayList<DayUsageTotal>(7)
        val weekTotalsByPkg = HashMap<String, Int>()
        val weekLaunchesByPkg = HashMap<String, Int>()
        val perDayAppStats = LinkedHashMap<String, List<AppUsageStat>>(7)

        for (i in 0..6) {
            val day = logicalToday.minusDays((6 - i).toLong())
            val dateKey = day.format(DateTimeFormatter.ISO_LOCAL_DATE)
            val b = buckets.getOrNull(i + 1)
            val dayStats = b?.let { toSortedAppStats(it.durationMsByPkg, it.launchCountByPkg) }.orEmpty()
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

    private fun queryAndAggregate(
        boundaries: LongArray,
        excludedPackages: Set<String>,
        allowedPackages: Set<String>
    ) = run {
        val manager = usageStatsManager
        val windowStart = boundaries.first()
        val windowEnd = boundaries.last()
        val queryStart = (windowStart - LOOKBACK_MS).coerceAtLeast(0L)

        val events = if (manager != null && windowEnd > windowStart) {
            runCatching { manager.queryEvents(queryStart, windowEnd) }.getOrNull()
        } else {
            null
        }

        if (events == null) {
            emptyList()
        } else {
            val stream = Iterable {
                object : Iterator<UsageEventSample> {
                    private val reusable = UsageEvents.Event()
                    private var nextSample: UsageEventSample? = null

                    private fun advance() {
                        nextSample = null
                        while (events.hasNextEvent()) {
                            events.getNextEvent(reusable)
                            val kind = mapEventKind(reusable.eventType) ?: continue
                            nextSample = UsageEventSample(
                                packageName = reusable.packageName,
                                activityKey = reusable.className.orEmpty(),
                                timestampMs = reusable.timeStamp,
                                kind = kind
                            )
                            return
                        }
                    }

                    init {
                        advance()
                    }

                    override fun hasNext(): Boolean = nextSample != null

                    override fun next(): UsageEventSample {
                        val out = nextSample ?: throw NoSuchElementException()
                        advance()
                        return out
                    }
                }
            }

            UsageEventAggregator.aggregateIntoBuckets(
                events = stream,
                boundaries = boundaries,
                excludedPackages = excludedPackages,
                allowedPackages = allowedPackages
            )
        }
    }

    private fun mapEventKind(eventType: Int): UsageEventKind? = when {
        eventType == UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
            eventType == UsageEvents.Event.KEYGUARD_SHOWN ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && eventType == UsageEvents.Event.DEVICE_SHUTDOWN) ->
            UsageEventKind.SCREEN_OFF

        @Suppress("DEPRECATION")
        eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && eventType == UsageEvents.Event.ACTIVITY_RESUMED) ->
            UsageEventKind.ACTIVITY_RESUMED

        @Suppress("DEPRECATION")
        eventType == UsageEvents.Event.MOVE_TO_BACKGROUND ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && eventType == UsageEvents.Event.ACTIVITY_PAUSED) ->
            UsageEventKind.ACTIVITY_PAUSED

        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && eventType == UsageEvents.Event.ACTIVITY_STOPPED ->
            UsageEventKind.ACTIVITY_STOPPED

        else -> null
    }

    private fun toSortedAppStats(
        durationMsByPkg: Map<String, Long>,
        launchCountByPkg: Map<String, Int>
    ): List<AppUsageStat> = durationMsByPkg.entries
        .asSequence()
        .filter { it.value >= 1000L }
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

    private fun buildExclusionSet(userExcluded: Set<String>): Set<String> {
        val result = HashSet<String>(defaultSystemExclusions.size + userExcluded.size + 4)
        result.addAll(defaultSystemExclusions)
        result.add(context.packageName) // Exclude Cadence itself (matches Digital Wellbeing)
        result.addAll(userExcluded)
        installedApps.getDefaultLauncherPackage()?.let { result.add(it) }
        return result
    }

    companion object {
        private const val LOOKBACK_MS = 2L * 3600_000L // 2h lookback catches cross-midnight sessions
    }
}
