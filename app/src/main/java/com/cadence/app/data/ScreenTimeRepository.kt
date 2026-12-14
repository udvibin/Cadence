package com.cadence.app.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.cadence.app.domain.AggregatedBucketStats
import com.cadence.app.domain.AppUsageStat
import com.cadence.app.domain.DailyScreenTimeSummary
import com.cadence.app.domain.DayUsageTotal
import com.cadence.app.domain.UsageEventAggregator
import com.cadence.app.domain.UsageEventKind
import com.cadence.app.domain.WeeklyScreenTimeReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 * Uses zero-allocation streaming over UsageEvents + a short 2.5s coalescing cache
 * so cold-start hydration, ViewModel, and widgets share a single IPC pass.
 */
class ScreenTimeRepository(
    private val context: Context,
    private val installedApps: InstalledAppsRepository
) {
    private val usageStatsManager: UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    private val todayMutex = Mutex()
    @Volatile
    private var cachedTodaySummary: DailyScreenTimeSummary? = null
    @Volatile
    private var cachedTodayElapsedMs: Long = 0L
    @Volatile
    private var cachedTodayKeyHash: Int = 0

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

    fun getCachedTodaySummary(): DailyScreenTimeSummary? = cachedTodaySummary

    fun invalidateTodayCache() {
        cachedTodayElapsedMs = 0L
    }

    suspend fun getTodaySummary(
        dailyResetMinute: Int = 0,
        excludedPackages: Set<String> = emptySet(),
        nowEpochMs: Long = System.currentTimeMillis(),
        forceRefresh: Boolean = false
    ): DailyScreenTimeSummary = withContext(Dispatchers.IO) {
        val keyHash = 31 * dailyResetMinute + excludedPackages.hashCode()
        if (!forceRefresh) {
            val cached = cachedTodaySummary
            if (cached != null &&
                cachedTodayKeyHash == keyHash &&
                (SystemClock.elapsedRealtime() - cachedTodayElapsedMs) < TODAY_CACHE_TTL_MS
            ) {
                return@withContext cached
            }
        }

        todayMutex.withLock {
            if (!forceRefresh) {
                val cached = cachedTodaySummary
                if (cached != null &&
                    cachedTodayKeyHash == keyHash &&
                    (SystemClock.elapsedRealtime() - cachedTodayElapsedMs) < TODAY_CACHE_TTL_MS
                ) {
                    return@withLock cached
                }
            }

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
            val summary = DailyScreenTimeSummary(
                dateKey = dateKey,
                totalForegroundSec = stats.sumOf { it.totalForegroundSec },
                appStats = stats
            )
            cachedTodaySummary = summary
            cachedTodayKeyHash = keyHash
            cachedTodayElapsedMs = SystemClock.elapsedRealtime()
            summary
        }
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

        var prevTotalSec = 0
        buckets.getOrNull(0)?.durationMsByPkg?.values?.forEach { ms ->
            if (ms >= 1000L) prevTotalSec += (ms / 1000L).toInt()
        }

        val locale = Locale.getDefault()
        val dailyTotals = ArrayList<DayUsageTotal>(7)
        val weekTotalsByPkg = HashMap<String, Int>(48)
        val weekLaunchesByPkg = HashMap<String, Int>(48)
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
                    dayLabel = day.dayOfWeek.getDisplayName(TextStyle.SHORT, locale),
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

        val topApps = ArrayList<AppUsageStat>(weekTotalsByPkg.size)
        for ((pkg, sec) in weekTotalsByPkg) {
            if (sec > 0) {
                topApps.add(
                    AppUsageStat(
                        packageName = pkg,
                        label = installedApps.getAppLabel(pkg),
                        totalForegroundSec = sec,
                        launchCount = weekLaunchesByPkg[pkg] ?: 0
                    )
                )
            }
        }
        topApps.sortByDescending { it.totalForegroundSec }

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
    ): List<AggregatedBucketStats> {
        val manager = usageStatsManager ?: return emptyList()
        val windowStart = boundaries.first()
        val windowEnd = boundaries.last()
        if (windowEnd <= windowStart) return emptyList()

        val queryStart = (windowStart - LOOKBACK_MS).coerceAtLeast(0L)
        val events = runCatching { manager.queryEvents(queryStart, windowEnd) }.getOrNull()
            ?: return emptyList()

        val accumulator = UsageEventAggregator.BucketAccumulator(
            boundaries = boundaries,
            excludedPackages = excludedPackages,
            allowedPackages = allowedPackages
        )
        val reusable = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(reusable)
            val kind = mapEventKind(reusable.eventType) ?: continue
            accumulator.onEvent(
                packageName = reusable.packageName,
                activityKey = reusable.className ?: "",
                timestampMs = reusable.timeStamp,
                kind = kind
            )
        }
        return accumulator.finish()
    }

    @Suppress("DEPRECATION")
    private fun mapEventKind(eventType: Int): UsageEventKind? = when {
        eventType == UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
            eventType == UsageEvents.Event.KEYGUARD_SHOWN ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && eventType == UsageEvents.Event.DEVICE_SHUTDOWN) ->
            UsageEventKind.SCREEN_OFF

        eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && eventType == UsageEvents.Event.ACTIVITY_RESUMED) ->
            UsageEventKind.ACTIVITY_RESUMED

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
    ): List<AppUsageStat> {
        val out = ArrayList<AppUsageStat>(durationMsByPkg.size)
        for ((pkg, ms) in durationMsByPkg) {
            if (ms >= 1000L) {
                out.add(
                    AppUsageStat(
                        packageName = pkg,
                        label = installedApps.getAppLabel(pkg),
                        totalForegroundSec = (ms / 1000L).toInt(),
                        launchCount = launchCountByPkg[pkg] ?: 0
                    )
                )
            }
        }
        out.sortByDescending { it.totalForegroundSec }
        return out
    }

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
        private const val TODAY_CACHE_TTL_MS = 2_500L // Coalesces back-to-back startup/widget queries
    }
}
