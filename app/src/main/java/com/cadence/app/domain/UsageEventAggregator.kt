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
 *   previously paused Activity inside multi-activity apps (e.g. Instagram Feed -> Reels/Stories/DMs)
 *   NEVER prematurely kills the newly resumed Activity's foreground timer.
 * - Zero per-event object or concatenated-string allocations via [BucketAccumulator.onEvent].
 * - Supports a pre-window lookback (e.g. 2h before midnight) whose spans are clamped accurately
 *   into contiguous [boundaries[i], boundaries[i + 1]) buckets.
 * - Closes all active sessions cleanly on SCREEN_NON_INTERACTIVE / KEYGUARD_SHOWN / DEVICE_SHUTDOWN.
 */
object UsageEventAggregator {

    private const val LAUNCH_DEBOUNCE_MS = 3_000L
    // A delayed ACTIVITY_STOPPED from an earlier instance of the same Activity class typically
    // fires 100–800ms after the new instance's ACTIVITY_RESUMED; ignore STOPPED inside this window.
    private const val STOP_AFTER_RESUME_GUARD_MS = 2_500L

    /**
     * Streaming zero-allocation accumulator for Android's [android.app.usage.UsageEvents] loop.
     */
    class BucketAccumulator(
        private val boundaries: LongArray,
        private val excludedPackages: Set<String> = emptySet(),
        private val allowedPackages: Set<String> = emptySet()
    ) {
        init {
            require(boundaries.size >= 2) { "Need at least 2 boundaries (start, end)" }
        }

        private val bucketCount = boundaries.size - 1
        private val windowStart = boundaries[0]
        private val windowEnd = boundaries[bucketCount]

        private val durByBucket = Array(bucketCount) { HashMap<String, Long>(32) }
        private val launchByBucket = Array(bucketCount) { HashMap<String, Int>(32) }

        // Nested maps avoid per-event "$pkg/$activityKey" StringBuilder allocations across 30k+ events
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
                        // Delayed STOPPED from an earlier instance of the same Activity class — ignore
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
            for (b in 0 until bucketCount) {
                val bStart = boundaries[b]
                val bEnd = boundaries[b + 1]
                if (e <= bStart) break
                if (s >= bEnd) continue
                val overlap = minOf(e, bEnd) - maxOf(s, bStart)
                if (overlap > 0L) {
                    val map = durByBucket[b]
                    map[pkg] = (map[pkg] ?: 0L) + overlap
                }
            }
        }

        private fun recordLaunch(pkg: String, ts: Long) {
            if (ts < windowStart || ts > windowEnd) return
            val lastClosed = lastClosedByPkg[pkg]
            if (lastClosed != null && (ts - lastClosed) in 0L..LAUNCH_DEBOUNCE_MS) {
                return // Same app visit transitioning between two internal Activities
            }
            for (b in 0 until bucketCount) {
                if (ts < boundaries[b + 1] || b == bucketCount - 1) {
                    val map = launchByBucket[b]
                    map[pkg] = (map[pkg] ?: 0) + 1
                    break
                }
            }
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
    }

    /**
     * Aggregates [events] into `boundaries.size - 1` contiguous time buckets
     * `[boundaries[b], boundaries[b + 1])`.
     */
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
