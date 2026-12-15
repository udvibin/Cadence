package com.cadence.app.domain

enum class UsageEventKind {
    ACTIVITY_RESUMED,
    ACTIVITY_PAUSED,
    ACTIVITY_STOPPED,
    SCREEN_OFF
}

data class UsageEventSample(
    val packageName: String?,
    val activityKey: String,
    val timestampMs: Long,
    val kind: UsageEventKind
)

data class AggregatedBucketStats(
    val durationMsByPkg: Map<String, Long>,
    val launchCountByPkg: Map<String, Int>
)

/**
 * Pure-Kotlin UsageEvents foreground-time reconstructor matching Android Digital Wellbeing semantics:
 * - Tracks active activities per (packageName, activityKey) so a delayed ACTIVITY_STOPPED from a
 *   previously paused Activity inside multi-activity apps NEVER prematurely kills the newly resumed timer.
 * - Zero per-event object or concatenated-string allocations via [BucketAccumulator.onEvent].
 * - Supports optional hour-of-day distribution tracking over `[hourBoundaries[0], hourBoundaries.last()]`
 *   in the same single pass with zero extra IPC.
 */
object UsageEventAggregator {

    private const val LAUNCH_DEBOUNCE_MS = 3_000L
    private const val STOP_AFTER_RESUME_GUARD_MS = 2_500L

    class BucketAccumulator(
        private val boundaries: LongArray,
        private val excludedPackages: Set<String> = emptySet(),
        private val allowedPackages: Set<String> = emptySet(),
        private val hourBoundaries: LongArray? = null,
        private val hourlyTotalsMs: LongArray? = null
    ) {
        init {
            require(boundaries.size >= 2) { "Need at least 2 boundaries (start, end)" }
            if (hourBoundaries != null && hourlyTotalsMs != null) {
                require(hourBoundaries.size >= 2 && hourlyTotalsMs.size == 24) {
                    "Expected hourBoundaries >= 2 and 24-element hourlyTotalsMs"
                }
            }
        }

        private val bucketCount = boundaries.size - 1
        private val windowStart = boundaries[0]
        private val windowEnd = boundaries[bucketCount]

        private val durByBucket = Array(bucketCount) { HashMap<String, Long>(32) }
        private val launchByBucket = Array(bucketCount) { HashMap<String, Int>(32) }

        private val activeInstancesByPkg = HashMap<String, HashSet<String>>(16)
        private val lastResumedByPkg = HashMap<String, HashMap<String, Long>>(32)
        private val sessionStartByPkg = HashMap<String, Long>(16)
        private val lastClosedByPkg = HashMap<String, Long>(32)

        fun onEvent(
            packageName: String?,
            activityKey: String,
            timestampMs: Long,
            kind: UsageEventKind
        ) {
            if (timestampMs > windowEnd) return

            if (kind == UsageEventKind.SCREEN_OFF) {
                closeAllActive(timestampMs)
                return
            }

            val pkg = packageName ?: return
            if (pkg in excludedPackages) return
            if (allowedPackages.isNotEmpty() && pkg !in allowedPackages) return

            when (kind) {
                UsageEventKind.ACTIVITY_RESUMED -> {
                    val instances = activeInstancesByPkg.getOrPut(pkg) { HashSet(2) }
                    instances.add(activityKey)
                    lastResumedByPkg.getOrPut(pkg) { HashMap(4) }[activityKey] = timestampMs
                    if (!sessionStartByPkg.containsKey(pkg)) {
                        sessionStartByPkg[pkg] = timestampMs
                        recordLaunch(pkg, timestampMs)
                    }
                }
                UsageEventKind.ACTIVITY_PAUSED -> {
                    val instances = activeInstancesByPkg[pkg] ?: return
                    if (instances.remove(activityKey) && instances.isEmpty()) {
                        activeInstancesByPkg.remove(pkg)
                        val start = sessionStartByPkg.remove(pkg)
                        if (start != null && timestampMs > start) {
                            recordSpan(pkg, start, timestampMs)
                        }
                        lastClosedByPkg[pkg] = timestampMs
                    }
                }
                UsageEventKind.ACTIVITY_STOPPED -> {
                    val instances = activeInstancesByPkg[pkg] ?: return
                    val lastResumed = lastResumedByPkg[pkg]?.get(activityKey) ?: Long.MIN_VALUE
                    if ((timestampMs - lastResumed) in 0L..STOP_AFTER_RESUME_GUARD_MS) {
                        return
                    }
                    if (instances.remove(activityKey) && instances.isEmpty()) {
                        activeInstancesByPkg.remove(pkg)
                        val start = sessionStartByPkg.remove(pkg)
                        if (start != null && timestampMs > start) {
                            recordSpan(pkg, start, timestampMs)
                        }
                        lastClosedByPkg[pkg] = timestampMs
                    }
                }
                UsageEventKind.SCREEN_OFF -> Unit
            }
        }

        fun finish(): List<AggregatedBucketStats> {
            closeAllActive(windowEnd)
            return List(bucketCount) { b ->
                AggregatedBucketStats(
                    durationMsByPkg = durByBucket[b],
                    launchCountByPkg = launchByBucket[b]
                )
            }
        }

        private fun recordSpan(pkg: String, rawStart: Long, rawEnd: Long) {
            val s = maxOf(rawStart, windowStart)
            val e = minOf(rawEnd, windowEnd)
            if (e <= s) return

            // Binary-search starting bucket for O(log N) lookup on 168-bucket hourly sweeps
            var b = findBucketIndex(boundaries, bucketCount, s)
            while (b < bucketCount) {
                val bStart = boundaries[b]
                val bEnd = boundaries[b + 1]
                if (e <= bStart) break
                val overlap = minOf(e, bEnd) - maxOf(s, bStart)
                if (overlap > 0L) {
                    val map = durByBucket[b]
                    map[pkg] = (map[pkg] ?: 0L) + overlap
                }
                if (e <= bEnd) break
                b++
            }

            val hBounds = hourBoundaries
            val hTotals = hourlyTotalsMs
            if (hBounds != null && hTotals != null && e > hBounds[0] && s < hBounds[hBounds.lastIndex]) {
                val hCount = hBounds.size - 1
                var hb = findBucketIndex(hBounds, hCount, maxOf(s, hBounds[0]))
                while (hb < hCount) {
                    val hStart = hBounds[hb]
                    val hEnd = hBounds[hb + 1]
                    if (e <= hStart) break
                    val overlap = minOf(e, hEnd) - maxOf(s, hStart)
                    if (overlap > 0L) {
                        hTotals[hb % 24] += overlap
                    }
                    if (e <= hEnd) break
                    hb++
                }
            }
        }

        private fun recordLaunch(pkg: String, ts: Long) {
            if (ts < windowStart || ts > windowEnd) return
            val lastClosed = lastClosedByPkg[pkg]
            if (lastClosed != null && (ts - lastClosed) in 0L..LAUNCH_DEBOUNCE_MS) {
                return
            }
            val b = findBucketIndex(boundaries, bucketCount, ts)
            val map = launchByBucket[b]
            map[pkg] = (map[pkg] ?: 0) + 1
        }

        private fun closeAllActive(atTs: Long) {
            for ((openPkg, start) in sessionStartByPkg) {
                if (atTs > start) {
                    recordSpan(openPkg, start, atTs)
                }
                lastClosedByPkg[openPkg] = atTs
            }
            sessionStartByPkg.clear()
            activeInstancesByPkg.clear()
        }

        private fun findBucketIndex(bounds: LongArray, count: Int, ts: Long): Int {
            var lo = 0
            var hi = count - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                when {
                    ts < bounds[mid] -> hi = mid - 1
                    ts >= bounds[mid + 1] -> lo = mid + 1
                    else -> return mid
                }
            }
            return count - 1
        }
    }

    fun aggregateIntoBuckets(
        events: Iterable<UsageEventSample>,
        boundaries: LongArray,
        excludedPackages: Set<String> = emptySet(),
        allowedPackages: Set<String> = emptySet()
    ): List<AggregatedBucketStats> {
        val acc = BucketAccumulator(boundaries, excludedPackages, allowedPackages)
        for (ev in events) {
            acc.onEvent(ev.packageName, ev.activityKey, ev.timestampMs, ev.kind)
        }
        return acc.finish()
    }
}
