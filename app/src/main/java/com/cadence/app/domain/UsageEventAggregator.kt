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
     * Aggregates [events] into `boundaries.size - 1` contiguous time buckets
     * `[boundaries[b], boundaries[b + 1])`.
     * Events before `boundaries[0]` are processed solely to seed already-open sessions crossing
     * into `boundaries[0]` (e.g. an app opened at 11:50 PM and kept open past midnight).
     */
    fun aggregateIntoBuckets(
        events: Iterable<UsageEventSample>,
        boundaries: LongArray,
        excludedPackages: Set<String> = emptySet(),
        allowedPackages: Set<String> = emptySet()
    ): List<AggregatedBucketStats> {
        require(boundaries.size >= 2) { "Need at least 2 boundaries (start, end)" }
        val bucketCount = boundaries.size - 1
        val windowStart = boundaries[0]
        val windowEnd = boundaries[bucketCount]

        val durByBucket = Array(bucketCount) { HashMap<String, Long>() }
        val launchByBucket = Array(bucketCount) { HashMap<String, Int>() }

        // Per-package active activity class keys and last-resumed timestamp per (pkg, activityKey)
        val activeInstancesByPkg = HashMap<String, HashSet<String>>()
        val lastResumedByPkgActivity = HashMap<String, Long>()
        val sessionStartByPkg = HashMap<String, Long>()
        val lastClosedByPkg = HashMap<String, Long>()

        fun recordSpan(pkg: String, rawStart: Long, rawEnd: Long) {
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

        fun recordLaunch(pkg: String, ts: Long) {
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

        fun closeAllActive(atTs: Long) {
            for ((openPkg, start) in sessionStartByPkg) {
                if (atTs > start) {
                    recordSpan(openPkg, start, atTs)
                }
                lastClosedByPkg[openPkg] = atTs
            }
            sessionStartByPkg.clear()
            activeInstancesByPkg.clear()
        }

        for (ev in events) {
            val ts = ev.timestampMs
            if (ts > windowEnd) continue

            if (ev.kind == UsageEventKind.SCREEN_OFF) {
                closeAllActive(ts)
                continue
            }

            val pkg = ev.packageName ?: continue
            if (pkg in excludedPackages) continue
            if (allowedPackages.isNotEmpty() && pkg !in allowedPackages) continue

            when (ev.kind) {
                UsageEventKind.ACTIVITY_RESUMED -> {
                    val instances = activeInstancesByPkg.getOrPut(pkg) { HashSet(2) }
                    instances.add(ev.activityKey)
                    lastResumedByPkgActivity["$pkg/${ev.activityKey}"] = ts
                    if (!sessionStartByPkg.containsKey(pkg)) {
                        sessionStartByPkg[pkg] = ts
                        recordLaunch(pkg, ts)
                    }
                }
                UsageEventKind.ACTIVITY_PAUSED -> {
                    val instances = activeInstancesByPkg[pkg] ?: continue
                    val removed = instances.remove(ev.activityKey)
                    if (removed && instances.isEmpty()) {
                        activeInstancesByPkg.remove(pkg)
                        val start = sessionStartByPkg.remove(pkg)
                        if (start != null && ts > start) {
                            recordSpan(pkg, start, ts)
                        }
                        lastClosedByPkg[pkg] = ts
                    }
                }
                UsageEventKind.ACTIVITY_STOPPED -> {
                    val instances = activeInstancesByPkg[pkg] ?: continue
                    val lastResumed = lastResumedByPkgActivity["$pkg/${ev.activityKey}"] ?: Long.MIN_VALUE
                    if ((ts - lastResumed) in 0L..STOP_AFTER_RESUME_GUARD_MS) {
                        // Delayed STOPPED from an earlier instance of the same Activity class — ignore
                        continue
                    }
                    val removed = instances.remove(ev.activityKey)
                    if (removed && instances.isEmpty()) {
                        activeInstancesByPkg.remove(pkg)
                        val start = sessionStartByPkg.remove(pkg)
                        if (start != null && ts > start) {
                            recordSpan(pkg, start, ts)
                        }
                        lastClosedByPkg[pkg] = ts
                    }
                }
                UsageEventKind.SCREEN_OFF -> Unit
            }
        }

        // Close any session still in the foreground right now at windowEnd
        closeAllActive(windowEnd)

        return List(bucketCount) { b ->
            AggregatedBucketStats(
                durationMsByPkg = durByBucket[b],
                launchCountByPkg = launchByBucket[b]
            )
        }
    }
}
