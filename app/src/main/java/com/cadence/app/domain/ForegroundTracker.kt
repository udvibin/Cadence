package com.cadence.app.domain

/**
 * Pure-Kotlin foreground-app state machine fed by Android UsageEvents.
 *
 * Key guarantees:
 * - Tracks open activities per `(packageName, activityKey)` with a 2.5s delayed-STOPPED guard
 *   so internal multi-activity transitions (e.g. Feed -> Reels) NEVER wipe the active app.
 * - Preserves underlying live-tile apps when Quickstep/Recents resumes the launcher without
 *   pausing the app, and restores the underlying app when the launcher pauses/stops without
 *   a new `ACTIVITY_RESUMED` (exact Android 14–17 Recents behavior).
 * - Deduplicates overlapping poll windows using `(lastProcessedTs, processedKeysAtLastTs)`
 *   so events are never replayed or skipped.
 */
class ForegroundTracker {

    sealed class TrackerEvent {
        data class ForegroundChanged(
            val newPkg: String,
            val prevPkg: String?,
            val eventTs: Long
        ) : TrackerEvent()

        data class SamePackageResumed(
            val pkg: String,
            val eventTs: Long
        ) : TrackerEvent()

        data class ActiveAppPaused(
            val pkg: String,
            val eventTs: Long
        ) : TrackerEvent()

        data class ActiveAppBackgrounded(
            val pkg: String,
            val pausedAtTs: Long
        ) : TrackerEvent()

        data class ScreenLocked(
            val eventTs: Long
        ) : TrackerEvent()
    }

    private val activeActivitiesByPkg = HashMap<String, HashSet<String>>(8)
    private val lastResumedByPkg = HashMap<String, HashMap<String, Long>>(8)

    var currentForegroundPkg: String? = null
        private set
    private var currentIsLauncher: Boolean = false
    private var launcherPackagesSeen = HashSet<String>(4)
    var lastHandledResumeTs: Long = 0L
        private set
    var lastProcessedTs: Long = 0L
        private set

    private val processedKeysAtLastTs = HashSet<String>(8)
    private var lastPausedActivePkg: String? = null
    private var lastPausedActiveTs: Long = 0L
    private var backgroundedEmittedForPkg: String? = null
    private var backgroundedEmittedAtTs: Long = 0L

    fun reset() {
        activeActivitiesByPkg.clear()
        lastResumedByPkg.clear()
        launcherPackagesSeen.clear()
        lastProcessedTs = 0L
        processedKeysAtLastTs.clear()
        resetLastForegroundPackage()
    }

    /**
     * Softly forgets the last foreground package so the next RESUMED event for that package
     * is treated cleanly as a foreground check (used after BlockActivity / Mindful Pause / unlock).
     */
    fun resetLastForegroundPackage() {
        currentForegroundPkg = null
        currentIsLauncher = false
        lastHandledResumeTs = 0L
        lastPausedActivePkg = null
        lastPausedActiveTs = 0L
        backgroundedEmittedForPkg = null
        backgroundedEmittedAtTs = 0L
    }

    /**
     * Reconstructs the currently open foreground app across a wide lookback window
     * using full multi-activity RESUMED / PAUSED / 2.5s-guarded STOPPED / SCREEN_OFF tracking.
     * Does NOT clear live-tile apps when the launcher resumes over them.
     */
    fun reconstructInitial(
        events: List<UsageEventSample>,
        isSignificant: (String) -> Boolean,
        isLauncher: (String) -> Boolean = { false }
    ): Pair<String, Long>? {
        activeActivitiesByPkg.clear()
        lastResumedByPkg.clear()
        val openStartByPkg = HashMap<String, Long>(8)
        var lastResumedPkg: String? = null
        var lastResumedTs = 0L

        for (ev in events) {
            if (ev.timestampMs > lastProcessedTs) {
                lastProcessedTs = ev.timestampMs
                processedKeysAtLastTs.clear()
                processedKeysAtLastTs.add(eventDedupKey(ev))
            } else if (ev.timestampMs == lastProcessedTs) {
                processedKeysAtLastTs.add(eventDedupKey(ev))
            }

            if (ev.kind == UsageEventKind.SCREEN_OFF) {
                activeActivitiesByPkg.clear()
                openStartByPkg.clear()
                lastResumedPkg = null
                lastResumedTs = 0L
                continue
            }

            val pkg = ev.packageName ?: continue
            if (pkg.isEmpty() || !isSignificant(pkg)) continue
            if (isLauncher(pkg)) launcherPackagesSeen.add(pkg)

            when (ev.kind) {
                UsageEventKind.ACTIVITY_RESUMED -> {
                    activeActivitiesByPkg.getOrPut(pkg) { HashSet(2) }.add(ev.activityKey)
                    openStartByPkg[pkg] = ev.timestampMs
                    lastResumedByPkg.getOrPut(pkg) { HashMap(4) }[ev.activityKey] = ev.timestampMs
                    if (ev.timestampMs >= lastResumedTs) {
                        lastResumedTs = ev.timestampMs
                        lastResumedPkg = pkg
                    }
                }
                UsageEventKind.ACTIVITY_PAUSED -> {
                    val set = activeActivitiesByPkg[pkg] ?: continue
                    if (set.remove(ev.activityKey) && set.isEmpty()) {
                        activeActivitiesByPkg.remove(pkg)
                        openStartByPkg.remove(pkg)
                    }
                }
                UsageEventKind.ACTIVITY_STOPPED -> {
                    val set = activeActivitiesByPkg[pkg] ?: continue
                    val resumedAt = lastResumedByPkg[pkg]?.get(ev.activityKey) ?: Long.MIN_VALUE
                    if ((ev.timestampMs - resumedAt) in 0L..STOP_AFTER_RESUME_GUARD_MS) {
                        continue
                    }
                    if (set.remove(ev.activityKey) && set.isEmpty()) {
                        activeActivitiesByPkg.remove(pkg)
                        openStartByPkg.remove(pkg)
                    }
                }
                UsageEventKind.SCREEN_OFF -> Unit
            }
        }

        val activeEntry = openStartByPkg.entries.maxByOrNull { it.value }
        val result = when {
            activeEntry != null -> activeEntry.key to activeEntry.value
            lastResumedPkg != null -> lastResumedPkg to lastResumedTs
            else -> null
        }

        if (result != null) {
            currentForegroundPkg = result.first
            currentIsLauncher = isLauncher(result.first)
            lastHandledResumeTs = result.second
        }
        return result
    }

    /**
     * Marks a package as the initial foreground app (used when falling back to UsageStatsManager.queryUsageStats).
     */
    fun seedInitialForeground(pkg: String, timestampMs: Long, isLauncher: Boolean = false) {
        currentForegroundPkg = pkg
        currentIsLauncher = isLauncher
        if (isLauncher) launcherPackagesSeen.add(pkg)
        lastHandledResumeTs = timestampMs
        if (timestampMs > lastProcessedTs) {
            lastProcessedTs = timestampMs
            processedKeysAtLastTs.clear()
        }
    }

    /**
     * Processes a chronological batch of UsageEvents, deduplicating overlapping poll windows
     * and emitting every meaningful transition.
     */
    fun processEvents(
        events: List<UsageEventSample>,
        isSignificant: (String) -> Boolean,
        isLauncher: (String) -> Boolean = { false }
    ): List<TrackerEvent> {
        val out = ArrayList<TrackerEvent>(4)
        for (idx in events.indices) {
            val ev = events[idx]
            val ts = ev.timestampMs
            if (ts < lastProcessedTs) continue
            val dedupKey = eventDedupKey(ev)
            if (ts == lastProcessedTs && dedupKey in processedKeysAtLastTs) continue

            if (ts > lastProcessedTs) {
                lastProcessedTs = ts
                processedKeysAtLastTs.clear()
            }
            processedKeysAtLastTs.add(dedupKey)

            if (ev.kind == UsageEventKind.SCREEN_OFF) {
                activeActivitiesByPkg.clear()
                resetLastForegroundPackage()
                out.add(TrackerEvent.ScreenLocked(ts))
                continue
            }

            val pkg = ev.packageName ?: continue
            if (pkg.isEmpty() || !isSignificant(pkg)) continue
            val pkgIsLauncher = isLauncher(pkg)
            if (pkgIsLauncher) launcherPackagesSeen.add(pkg)

            when (ev.kind) {
                UsageEventKind.ACTIVITY_RESUMED -> {
                    activeActivitiesByPkg.getOrPut(pkg) { HashSet(2) }.add(ev.activityKey)
                    lastResumedByPkg.getOrPut(pkg) { HashMap(4) }[ev.activityKey] = ts

                    val prev = currentForegroundPkg
                    if (pkg != prev) {
                        currentForegroundPkg = pkg
                        currentIsLauncher = pkgIsLauncher
                        lastHandledResumeTs = ts
                        lastPausedActivePkg = null
                        lastPausedActiveTs = 0L
                        backgroundedEmittedForPkg = null
                        out.add(TrackerEvent.ForegroundChanged(newPkg = pkg, prevPkg = prev, eventTs = ts))
                    } else if (ts > lastHandledResumeTs) {
                        currentIsLauncher = pkgIsLauncher
                        lastHandledResumeTs = ts
                        lastPausedActivePkg = null
                        lastPausedActiveTs = 0L
                        backgroundedEmittedForPkg = null
                        out.add(TrackerEvent.SamePackageResumed(pkg = pkg, eventTs = ts))
                    }
                }
                UsageEventKind.ACTIVITY_PAUSED -> {
                    val set = activeActivitiesByPkg[pkg]
                    val becameEmpty = if (set != null) {
                        set.remove(ev.activityKey) && set.isEmpty()
                    } else {
                        pkg == currentForegroundPkg
                    }
                    if (becameEmpty) {
                        activeActivitiesByPkg.remove(pkg)
                        if (pkg == currentForegroundPkg && ts >= lastHandledResumeTs) {
                            lastPausedActivePkg = pkg
                            lastPausedActiveTs = ts
                            out.add(TrackerEvent.ActiveAppPaused(pkg = pkg, eventTs = ts))
                        }
                    }
                }
                UsageEventKind.ACTIVITY_STOPPED -> {
                    val set = activeActivitiesByPkg[pkg]
                    val resumedAt = lastResumedByPkg[pkg]?.get(ev.activityKey) ?: Long.MIN_VALUE
                    if (set != null && (ts - resumedAt) in 0L..STOP_AFTER_RESUME_GUARD_MS) {
                        continue
                    }
                    val becameEmpty = set != null && set.remove(ev.activityKey) && set.isEmpty()
                    if (becameEmpty) {
                        activeActivitiesByPkg.remove(pkg)
                    }
                    // Quickstep live-tile Recents return: launcher stopped with no subsequent RESUMED
                    // in this batch while an underlying non-launcher app is still open.
                    if (pkgIsLauncher && pkg == currentForegroundPkg && !activeActivitiesByPkg.containsKey(pkg)) {
                        if (!hasSubsequentSignificantResume(events, idx + 1, isSignificant)) {
                            restoreUnderlyingApp(pkg, ts)?.let(out::add)
                        }
                    } else if (becameEmpty && pkg == currentForegroundPkg && ts >= lastHandledResumeTs) {
                        lastPausedActivePkg = pkg
                        lastPausedActiveTs = ts
                        out.add(TrackerEvent.ActiveAppPaused(pkg = pkg, eventTs = ts))
                    }
                }
                UsageEventKind.SCREEN_OFF -> Unit
            }
        }
        return out
    }

    /**
     * Checks paused-idle state:
     * - If the launcher paused over an open live-tile app for >= [LAUNCHER_RETURN_IDLE_MS],
     *   restores that underlying app via [TrackerEvent.ForegroundChanged].
     * - Otherwise, if a normal app paused for >= [idleThresholdMs],
     *   emits [TrackerEvent.ActiveAppBackgrounded].
     */
    fun checkPausedIdle(
        nowTs: Long,
        idleThresholdMs: Long = DEFAULT_IDLE_THRESHOLD_MS
    ): TrackerEvent? {
        val pkg = lastPausedActivePkg ?: return null
        val pausedAt = lastPausedActiveTs
        if (pausedAt <= 0L || pkg != currentForegroundPkg) return null
        if (activeActivitiesByPkg[pkg]?.isNotEmpty() == true) return null

        if (currentIsLauncher && (nowTs - pausedAt) >= LAUNCHER_RETURN_IDLE_MS) {
            restoreUnderlyingApp(pkg, nowTs)?.let { return it }
        }

        if (backgroundedEmittedForPkg == pkg && backgroundedEmittedAtTs == pausedAt) return null
        if ((nowTs - pausedAt) >= idleThresholdMs) {
            backgroundedEmittedForPkg = pkg
            backgroundedEmittedAtTs = pausedAt
            return TrackerEvent.ActiveAppBackgrounded(pkg = pkg, pausedAtTs = pausedAt)
        }
        return null
    }

    private fun restoreUnderlyingApp(prevLauncher: String, eventTs: Long): TrackerEvent.ForegroundChanged? {
        val restored = findMostRecentOpenNonLauncher() ?: return null
        currentForegroundPkg = restored
        currentIsLauncher = false
        lastHandledResumeTs = eventTs
        lastPausedActivePkg = null
        lastPausedActiveTs = 0L
        backgroundedEmittedForPkg = null
        return TrackerEvent.ForegroundChanged(newPkg = restored, prevPkg = prevLauncher, eventTs = eventTs)
    }

    private fun hasSubsequentSignificantResume(
        events: List<UsageEventSample>,
        fromIndex: Int,
        isSignificant: (String) -> Boolean
    ): Boolean {
        for (i in fromIndex until events.size) {
            val e = events[i]
            if (e.kind == UsageEventKind.ACTIVITY_RESUMED) {
                val p = e.packageName ?: continue
                if (p.isNotEmpty() && isSignificant(p)) return true
            }
        }
        return false
    }

    private fun findMostRecentOpenNonLauncher(): String? {
        var bestPkg: String? = null
        var bestTs = Long.MIN_VALUE
        for ((pkg, openSet) in activeActivitiesByPkg) {
            if (openSet.isEmpty() || pkg in launcherPackagesSeen) continue
            val latestTs = lastResumedByPkg[pkg]?.values?.maxOrNull() ?: continue
            if (latestTs > bestTs) {
                bestTs = latestTs
                bestPkg = pkg
            }
        }
        return bestPkg
    }

    private fun eventDedupKey(ev: UsageEventSample): String =
        "${ev.kind.ordinal}:${ev.packageName.orEmpty()}:${ev.activityKey}"

    companion object {
        const val STOP_AFTER_RESUME_GUARD_MS = 2_500L
        const val LAUNCHER_RETURN_IDLE_MS = 500L
        const val DEFAULT_IDLE_THRESHOLD_MS = 1_500L
    }
}
