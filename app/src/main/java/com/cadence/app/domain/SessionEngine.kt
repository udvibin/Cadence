package com.cadence.app.domain

import com.cadence.app.data.db.AppRuleEntity
import com.cadence.app.data.db.AppRuntimeStateEntity
import com.cadence.app.data.db.DailyUsageEntity
import com.cadence.app.data.db.LockProfileWithDetails
import com.cadence.app.data.db.ScheduleWindowEntity
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

interface EngineClock {
    fun elapsedRealtimeMs(): Long
    fun epochMs(): Long
    fun zoneId(): ZoneId = ZoneId.systemDefault()
}

interface TimerScheduler {
    fun schedule(delayMs: Long, task: () -> Unit)
    fun cancel()
}

interface EngineCallback {
    fun onEnforceLock(packageName: String, status: AppLockStatus)
    fun onTriggerMindfulPause(packageName: String, openCountToday: Int, pauseDurationSec: Int) {}
    fun onTriggerReminder(
        packageName: String,
        remainingSec: Int,
        isDailyLimit: Boolean,
        mode: ReminderMode,
        isFinalWarning: Boolean
    )
    fun onClearReminder(packageName: String)
    fun onPersistUsage(entity: DailyUsageEntity)
    fun onPersistRuntime(entity: AppRuntimeStateEntity)
    fun onLockNowAutoExpired()
    fun onStateChanged()
}

/**
 * Ultra-lightweight, strictly event-driven session pacing engine.
 *
 * Key battery invariant:
 * - Zero 1-second background polling loops.
 * - Schedules at most ONE delayed callback for the exact next reminder or lock deadline
 *   and ONLY while a managed app is actively in the foreground.
 * - Cancels all callbacks immediately when the user leaves the app or turns off the screen.
 */
class SessionEngine(
    private val clock: EngineClock,
    private val scheduler: TimerScheduler,
    private val callback: EngineCallback
) {
    private var settings: GlobalSettings = GlobalSettings()
    private var rulesByPkg: Map<String, AppRuleEntity> = emptyMap()
    private var profiles: List<LockProfileWithDetails> = emptyList()
    private var perAppSchedules: List<ScheduleWindowEntity> = emptyList()
    private var launchableUserPackages: Set<String> = emptySet()
    private var safetyExemptPackages: Set<String> = emptySet()

    private val runtimeByPkg = HashMap<String, AppRuntimeStateEntity>()
    private val usageByPkg = HashMap<String, DailyUsageEntity>()
    private var currentDateKey: String = computeDateKey(clock.epochMs(), 0)

    // In-process monotonic tracking for exact foreground duration, grace window & mindful pause
    private var activePackage: String? = null
    private var lastObservedPackage: String? = null
    private var lastForegroundUserPackage: String? = null
    private var pausePendingPackage: String? = null
    private var pausePendingAtElapsedMs: Long = 0L
    private var activeSessionStartElapsedMs: Long = 0L
    private var activeBlockBaseSec: Int = 0
    private var activeDailyBaseSec: Int = 0
    private val firedRemindersForCurrentSegment = HashSet<Int>()

    // Tracks monotonic last-background timestamp for zero-clock-skew grace window & open debounce
    private val lastBackgroundElapsedByPkg = HashMap<String, Long>()
    private val lastVisitEndElapsedByPkg = HashMap<String, Long>()
    private val pauseApprovedUntilElapsedMs = HashMap<String, Long>()

    @Synchronized
    fun hydrate(
        settings: GlobalSettings,
        rules: List<AppRuleEntity>,
        profiles: List<LockProfileWithDetails>,
        perAppSchedules: List<ScheduleWindowEntity>,
        todayUsage: List<DailyUsageEntity>,
        runtimeStates: List<AppRuntimeStateEntity>
    ) {
        this.settings = settings
        this.rulesByPkg = rules.associateBy { it.packageName }
        this.profiles = profiles
        this.perAppSchedules = perAppSchedules
        this.currentDateKey = computeDateKey(clock.epochMs(), settings.dailyResetMinute)

        usageByPkg.clear()
        for (u in todayUsage) {
            if (u.dateKey == currentDateKey) {
                usageByPkg[u.packageName] = u
            }
        }
        runtimeByPkg.clear()
        for (r in runtimeStates) {
            runtimeByPkg[r.packageName] = r
        }

        // If a managed app is currently open, re-evaluate immediately against updated rules/schedules
        activePackage?.let { currentPkg ->
            if (!isPackageManaged(currentPkg)) {
                scheduler.cancel()
                activePackage = null
            } else {
                val status = evaluateLockStatusLocked(currentPkg)
                if (status.isLocked) {
                    stopActiveSessionLocked(commitElapsed = true, recordGraceStart = false)
                    callback.onEnforceLock(currentPkg, status)
                } else {
                    scheduleNextDeadlineLocked(currentPkg)
                }
            }
        }
    }

    @Synchronized
    fun updateSettings(newSettings: GlobalSettings) {
        val resetChanged = settings.dailyResetMinute != newSettings.dailyResetMinute
        settings = newSettings
        if (resetChanged) {
            checkDailyRolloverLocked()
        }
        val pkg = activePackage ?: lastObservedPackage
        if (pkg != null) {
            val status = evaluateLockStatusLocked(pkg)
            if (status.isLocked) {
                if (activePackage == pkg) {
                    stopActiveSessionLocked(commitElapsed = true, recordGraceStart = false)
                }
                callback.onEnforceLock(pkg, status)
            } else if (activePackage == pkg) {
                scheduleNextDeadlineLocked(pkg)
            }
        }
    }

    @Synchronized
    fun updateDevicePackages(launchable: Set<String>, safetyExempt: Set<String>) {
        launchableUserPackages = launchable
        safetyExemptPackages = safetyExempt
    }

    @Synchronized
    fun approveMindfulPause(packageName: String) {
        if (pausePendingPackage == packageName) {
            pausePendingPackage = null
        }
        pauseApprovedUntilElapsedMs[packageName] = clock.elapsedRealtimeMs() + 20_000L
    }

    @Synchronized
    fun isMindfulPausePendingFor(packageName: String): Boolean {
        return pausePendingPackage == packageName &&
            (clock.elapsedRealtimeMs() - pausePendingAtElapsedMs) < 12_000L
    }

    @Synchronized
    fun onActiveAppBackgrounded(packageName: String) {
        val nowElapsed = clock.elapsedRealtimeMs()
        lastVisitEndElapsedByPkg[packageName] = nowElapsed
        if (activePackage == packageName) {
            stopActiveSessionLocked(commitElapsed = true, recordGraceStart = true)
        }
        if (lastObservedPackage == packageName) {
            lastObservedPackage = null
        }
    }

    @Synchronized
    fun seedDailyUsageFromSystem(
        statsByPkg: Map<String, Int>,
        opensByPkg: Map<String, Int> = emptyMap()
    ) {
        if (statsByPkg.isEmpty() && opensByPkg.isEmpty()) return
        checkDailyRolloverLocked()
        val allPkgs = HashSet<String>(statsByPkg.size + opensByPkg.size)
        allPkgs.addAll(statsByPkg.keys)
        allPkgs.addAll(opensByPkg.keys)
        for (pkg in allPkgs) {
            val systemSec = statsByPkg[pkg] ?: 0
            val systemOpens = opensByPkg[pkg] ?: 0
            if (systemSec <= 0 && systemOpens <= 0) continue
            val existing = usageByPkg[pkg] ?: DailyUsageEntity(currentDateKey, pkg)
            val mergedSec = maxOf(existing.totalForegroundSec, systemSec)
            val mergedOpens = maxOf(existing.openCount, systemOpens)
            if (mergedSec != existing.totalForegroundSec || mergedOpens != existing.openCount) {
                usageByPkg[pkg] = existing.copy(
                    totalForegroundSec = mergedSec,
                    openCount = mergedOpens
                )
                if (activePackage == pkg) {
                    val delta = currentActiveElapsedSecLocked()
                    if (mergedSec > activeDailyBaseSec + delta) {
                        activeDailyBaseSec = (mergedSec - delta).coerceAtLeast(0)
                    }
                }
            }
        }
        val pkg = activePackage ?: lastObservedPackage
        if (pkg != null) {
            val status = evaluateLockStatusLocked(pkg)
            if (status.isLocked) {
                if (activePackage == pkg) {
                    stopActiveSessionLocked(commitElapsed = true, recordGraceStart = false)
                }
                callback.onEnforceLock(pkg, status)
            } else if (activePackage == pkg) {
                scheduleNextDeadlineLocked(pkg)
            }
        }
    }

    @Synchronized
    fun clearRuntimeState(packageName: String) {
        if (activePackage == packageName) {
            stopActiveSessionLocked(commitElapsed = false, recordGraceStart = false)
        }
        runtimeByPkg.remove(packageName)
        lastBackgroundElapsedByPkg.remove(packageName)
        callback.onClearReminder(packageName)
        callback.onStateChanged()
    }

    @Synchronized
    fun updateRules(rules: List<AppRuleEntity>) {
        rulesByPkg = rules.associateBy { it.packageName }
        activePackage?.let { pkg ->
            val status = evaluateLockStatusLocked(pkg)
            if (status.isLocked) {
                stopActiveSessionLocked(commitElapsed = true, recordGraceStart = false)
                callback.onEnforceLock(pkg, status)
            } else if (!isPackageManaged(pkg)) {
                stopActiveSessionLocked(commitElapsed = true, recordGraceStart = false)
            } else {
                scheduleNextDeadlineLocked(pkg)
            }
        }
    }

    @Synchronized
    fun updateSchedules(
        profiles: List<LockProfileWithDetails>,
        perAppSchedules: List<ScheduleWindowEntity>
    ) {
        this.profiles = profiles
        this.perAppSchedules = perAppSchedules
        val pkg = activePackage ?: lastObservedPackage
        if (pkg != null) {
            val status = evaluateLockStatusLocked(pkg)
            if (status.isLocked) {
                if (activePackage == pkg) {
                    stopActiveSessionLocked(commitElapsed = true, recordGraceStart = false)
                }
                callback.onEnforceLock(pkg, status)
            } else if (activePackage == pkg) {
                scheduleNextDeadlineLocked(pkg)
            }
        }
    }

    @Synchronized
    fun isPackageManaged(packageName: String): Boolean {
        val rule = rulesByPkg[packageName]
        if (rule != null && rule.isEnabled) return true
        if (isCoveredByLockNowLocked(packageName)) return true
        if (profiles.any { it.profile.isEnabled && it.apps.any { a -> a.packageName == packageName } }) return true
        if (perAppSchedules.any { it.isEnabled && it.packageName == packageName }) return true
        return false
    }

    @Synchronized
    fun onClockOrDateChanged() {
        checkDailyRolloverLocked()
        isLockNowActiveAndUnexpiredLocked()
        reevaluateCurrentForeground()
        callback.onStateChanged()
    }

    /**
     * Watchdog invoked periodically by CadenceMonitorService while the screen is interactive.
     * Guarantees an active session block or daily limit ALWAYS fires on time even if the OS
     * throttles or delays Handler.postDelayed() under aggressive OEM power management.
     */
    @Synchronized
    fun tickActiveSessionIfDue() {
        val pkg = activePackage ?: return
        checkDailyRolloverLocked()
        if (activePackage != pkg) return
        val nowEpoch = clock.epochMs()
        val rule = rulesByPkg[pkg]?.takeIf { it.isEnabled }
        val runtime = runtimeByPkg[pkg]
        val delta = currentActiveElapsedSecLocked()
        val blockElapsed = activeBlockBaseSec + delta
        val dailyUsed = activeDailyBaseSec + delta

        val emergencyUntil = runtime?.emergencyUnlockUntilEpochMs ?: 0L
        val focusLocked = isLockNowActiveAndUnexpiredLocked() && isCoveredByLockNowLocked(pkg)
        if (!focusLocked && isEmergencyUnlockedLocked(pkg, nowEpoch)) return

        val effectiveDailyLimit = effectiveDailyLimitSecLocked(pkg, rule)
        val emergencyExpired = emergencyUntil in 1L..nowEpoch
        val dailyHit = effectiveDailyLimit != null && dailyUsed >= effectiveDailyLimit
        val blockHit = rule?.sessionBlockSec != null && blockElapsed >= rule.sessionBlockSec
        val scheduleHit = focusLocked || evaluateLockStatusLocked(pkg).isLocked

        if (emergencyExpired || dailyHit || blockHit || scheduleHit) {
            onDeadlineFired(pkg)
        }
    }

    /**
     * Returns live remaining block & daily budget for [packageName] if it has an enabled timer,
     * or null for untimed apps.
     */
    @Synchronized
    fun getRemainingBannerInfo(packageName: String): RemainingBannerInfo? {
        checkDailyRolloverLocked()
        val rule = rulesByPkg[packageName]?.takeIf { it.isEnabled } ?: return null
        if (rule.dailyLimitSec == null && rule.sessionBlockSec == null) return null

        val nowElapsed = clock.elapsedRealtimeMs()
        val nowEpoch = clock.epochMs()
        val usage = usageByPkg[packageName] ?: DailyUsageEntity(currentDateKey, packageName)
        val runtime = runtimeByPkg[packageName]

        val effectiveDailyLimit = effectiveDailyLimitSecLocked(packageName, rule)

        // Active emergency override -> report emergency pass countdown as primary
        if (isEmergencyUnlockedLocked(packageName, nowEpoch)) {
            val emergRem = ((runtime!!.emergencyUnlockUntilEpochMs - nowEpoch) / 1000L).toInt().coerceAtLeast(1)
            val dailyRem = effectiveDailyLimit?.let { limit ->
                val used = if (activePackage == packageName) {
                    activeDailyBaseSec + currentActiveElapsedSecLocked()
                } else {
                    usage.totalForegroundSec
                }
                (limit - used).coerceAtLeast(0)
            }
            return RemainingBannerInfo(
                packageName = packageName,
                blockRemainingSec = null,
                dailyRemainingSec = dailyRem,
                isInGrace = false,
                emergencyRemainingSec = emergRem
            )
        }

        return if (activePackage == packageName) {
            val delta = currentActiveElapsedSecLocked()
            val dailyUsed = activeDailyBaseSec + delta
            val blockElapsed = activeBlockBaseSec + delta
            val dailyRem = effectiveDailyLimit?.let { (it - dailyUsed).coerceAtLeast(0) }
            val blockRem = rule.sessionBlockSec?.let { b ->
                val raw = (b - blockElapsed).coerceAtLeast(0)
                if (dailyRem != null) minOf(raw, dailyRem) else raw
            }
            RemainingBannerInfo(
                packageName = packageName,
                blockRemainingSec = blockRem,
                dailyRemainingSec = dailyRem,
                isInGrace = false
            )
        } else {
            val graceMs = rule.graceWindowSec * 1000L
            val lastBgElapsed = lastBackgroundElapsedByPkg[packageName]
            val elapsedAwayMs = when {
                lastBgElapsed != null && lastBgElapsed > 0L -> nowElapsed - lastBgElapsed
                runtime != null && runtime.lastBackgroundEpochMs > 0L -> nowEpoch - runtime.lastBackgroundEpochMs
                else -> Long.MAX_VALUE
            }
            val inGrace = runtime != null && runtime.activeBlockElapsedSec > 0 && elapsedAwayMs in 0..graceMs
            val blockElapsed = if (inGrace) runtime!!.activeBlockElapsedSec else 0
            val dailyRem = effectiveDailyLimit?.let { (it - usage.totalForegroundSec).coerceAtLeast(0) }
            val blockRem = rule.sessionBlockSec?.let { b ->
                val raw = (b - blockElapsed).coerceAtLeast(0)
                if (dailyRem != null) minOf(raw, dailyRem) else raw
            }
            RemainingBannerInfo(
                packageName = packageName,
                blockRemainingSec = blockRem,
                dailyRemainingSec = dailyRem,
                isInGrace = inGrace
            )
        }
    }

    /**
     * Returns the most recently active timed app if it is still inside its grace window
     * (used to show the Digital Wellbeing-style bottom remaining-time pill in Recents/Launcher).
     */
    @Synchronized
    fun getRecentTimedAppForRecentsBanner(): RemainingBannerInfo? {
        val nowElapsed = clock.elapsedRealtimeMs()
        var bestPkg: String? = null
        var bestBgElapsed = 0L
        for ((pkg, bgElapsed) in lastBackgroundElapsedByPkg) {
            val rule = rulesByPkg[pkg]?.takeIf { it.isEnabled } ?: continue
            if (rule.dailyLimitSec == null && rule.sessionBlockSec == null) continue
            // Show Recents banner if user left this timed app within the last 20 seconds (or grace window)
            val windowMs = maxOf(rule.graceWindowSec * 1000L, 20_000L)
            if (nowElapsed - bgElapsed in 0..windowMs && bgElapsed > bestBgElapsed) {
                bestBgElapsed = bgElapsed
                bestPkg = pkg
            }
        }
        val pkg = bestPkg ?: return null
        if (evaluateLockStatusLocked(pkg).isLocked) return null
        return getRemainingBannerInfo(pkg)
    }

    @Synchronized
    fun getExplicitlyManagedPackages(): Set<String> {
        val set = HashSet<String>(rulesByPkg.size + 8)
        for ((pkg, rule) in rulesByPkg) {
            if (rule.isEnabled) set.add(pkg)
        }
        for (p in profiles) {
            if (p.profile.isEnabled) p.apps.forEach { set.add(it.packageName) }
        }
        for (w in perAppSchedules) {
            if (w.isEnabled) w.packageName?.let { set.add(it) }
        }
        set.addAll(settings.lockNowCustomPackages)
        return set
    }

    /**
     * True while Focus is running or any enabled rule/profile/schedule currently locks an app.
     * The monitor service uses this to poll at turbo speed only when a lock could actually fire.
     */
    @Synchronized
    fun hasActiveLockOrFocus(): Boolean {
        if (isLockNowActiveAndUnexpiredLocked()) return true
        for (pkg in rulesByPkg.keys) {
            if (evaluateLockStatusLocked(pkg).isLocked) return true
        }
        for (p in profiles) {
            if (!p.profile.isEnabled) continue
            for (a in p.apps) {
                if (evaluateLockStatusLocked(a.packageName).isLocked) return true
            }
        }
        for (w in perAppSchedules) {
            val pkg = w.packageName ?: continue
            if (w.isEnabled && evaluateLockStatusLocked(pkg).isLocked) return true
        }
        return false
    }

    /**
     * Called when the foreground-app monitor observes a new foreground app package.
     */
    @Synchronized
    fun onForegroundAppChanged(packageName: String) {
        checkDailyRolloverLocked()

        // Same app already active -> ignore duplicate window state events
        if (activePackage == packageName) return

        val nowElapsed = clock.elapsedRealtimeMs()
        val prevObserved = lastObservedPackage

        // Guard against consecutive same-package window events (e.g. splash -> main activity
        // before BlockActivity renders, or internal activity transitions in unmanaged apps).
        if (prevObserved == packageName) {
            if (pausePendingPackage == packageName && (nowElapsed - pausePendingAtElapsedMs) < 10_000L) {
                return
            }
            if (!isPackageManaged(packageName)) {
                return
            }
        }
        lastObservedPackage = packageName

        // Record visit end for the previous user app (even if it wasn't paced) for open-count debounce
        lastForegroundUserPackage?.let { prev ->
            if (prev != packageName) {
                lastVisitEndElapsedByPkg[prev] = nowElapsed
            }
        }

        // Close previous active session (starts its grace window & clears reminder notification)
        if (activePackage != null) {
            stopActiveSessionLocked(commitElapsed = true, recordGraceStart = true)
        }

        val isTrackableUserApp = packageName !in safetyExemptPackages &&
            (launchableUserPackages.isEmpty() || packageName in launchableUserPackages)

        // Check if returning immediately after completing a Mindful Pause or inside an Emergency Unlock pass
        val approvedUntil = pauseApprovedUntilElapsedMs[packageName] ?: 0L
        val isEmergencyUnlocked = isEmergencyUnlockedLocked(packageName)
        val isPostPauseReturn = isTrackableUserApp && (nowElapsed <= approvedUntil || isEmergencyUnlocked)
        if (nowElapsed <= approvedUntil && isTrackableUserApp) {
            pauseApprovedUntilElapsedMs.remove(packageName)
            if (pausePendingPackage == packageName) {
                pausePendingPackage = null
            }
        } else if (isEmergencyUnlocked && pausePendingPackage == packageName) {
            pausePendingPackage = null
        }

        // Track live app-open count for real user apps (debounced by 3s + distinct foreground transition)
        var currentOpenCount = usageByPkg[packageName]?.openCount ?: 0
        var isFreshOpen = false
        if (isTrackableUserApp) {
            lastForegroundUserPackage = packageName
            if (!isPostPauseReturn && prevObserved != packageName) {
                val lastEnded = lastVisitEndElapsedByPkg[packageName]
                isFreshOpen = lastEnded == null || (nowElapsed - lastEnded) > 3_000L
                if (isFreshOpen) {
                    val existing = usageByPkg[packageName] ?: DailyUsageEntity(currentDateKey, packageName)
                    val updated = existing.copy(openCount = existing.openCount + 1)
                    usageByPkg[packageName] = updated
                    currentOpenCount = updated.openCount
                    callback.onPersistUsage(updated)
                }
            }
        } else {
            lastForegroundUserPackage = null
        }

        // Enforcement locks ALWAYS take priority over Mindful Pause
        val managed = isPackageManaged(packageName)
        if (managed) {
            val lockStatus = evaluateLockStatusLocked(packageName)
            if (lockStatus.isLocked) {
                callback.onEnforceLock(packageName, lockStatus)
                return
            }
        }

        // Mindful Pause: ONLY for fresh opens of apps under an active timer or lock schedule (> threshold opens today)
        // NEVER fires after completing a Mindful Pause or during/right after an Emergency Unlock pass.
        val appRule = rulesByPkg[packageName]
        val hasActiveTimer = appRule != null && appRule.isEnabled &&
            (appRule.dailyLimitSec != null || appRule.sessionBlockSec != null)
        val hasScheduleLock = perAppSchedules.any { it.isEnabled && it.packageName == packageName } ||
            profiles.any { it.profile.isEnabled && it.apps.any { a -> a.packageName == packageName } }
        if ((hasActiveTimer || hasScheduleLock) &&
            isFreshOpen &&
            !isPostPauseReturn &&
            !isEmergencyUnlocked &&
            settings.mindfulPauseEnabled &&
            currentOpenCount > settings.mindfulPauseThreshold
        ) {
            pausePendingPackage = packageName
            pausePendingAtElapsedMs = nowElapsed
            callback.onTriggerMindfulPause(
                packageName = packageName,
                openCountToday = currentOpenCount,
                pauseDurationSec = settings.mindfulPauseDurationSec
            )
            return
        }

        // Fast O(1) exit for unmanaged apps -> zero timers needed
        if (!managed) {
            return
        }

        startActiveSessionLocked(packageName)
    }

    /**
     * Called when screen turns off or device locks.
     * Immediately pauses active foreground counting and begins grace window.
     */
    @Synchronized
    fun onScreenOff() {
        lastForegroundUserPackage?.let { prev ->
            lastVisitEndElapsedByPkg[prev] = clock.elapsedRealtimeMs()
        }
        lastObservedPackage = null
        lastForegroundUserPackage = null
        pausePendingPackage = null
        if (activePackage != null) {
            stopActiveSessionLocked(commitElapsed = true, recordGraceStart = true)
        }
    }

    /**
     * Called by AlarmReceiver or Lock Now toggle to re-evaluate the currently open app.
     */
    @Synchronized
    fun reevaluateCurrentForeground() {
        checkDailyRolloverLocked()
        val pkg = activePackage ?: lastObservedPackage ?: return
        val status = evaluateLockStatusLocked(pkg)
        if (status.isLocked) {
            if (activePackage == pkg) {
                stopActiveSessionLocked(commitElapsed = true, recordGraceStart = false)
            }
            callback.onEnforceLock(pkg, status)
        } else if (activePackage == pkg) {
            scheduleNextDeadlineLocked(pkg)
        }
    }

    @Synchronized
    fun evaluateLockStatus(packageName: String): AppLockStatus {
        checkDailyRolloverLocked()
        return evaluateLockStatusLocked(packageName)
    }

    @Synchronized
    fun getDailyUsage(packageName: String): DailyUsageEntity {
        checkDailyRolloverLocked()
        val stored = usageByPkg[packageName] ?: DailyUsageEntity(currentDateKey, packageName)
        if (activePackage == packageName) {
            val delta = currentActiveElapsedSecLocked()
            return stored.copy(totalForegroundSec = activeDailyBaseSec + delta)
        }
        return stored
    }

    @Synchronized
    fun getEffectiveDailyLimitSec(packageName: String): Int? {
        checkDailyRolloverLocked()
        return effectiveDailyLimitSecLocked(packageName, rulesByPkg[packageName])
    }

    @Synchronized
    fun getActiveSessionSnapshot(): ActiveSessionSnapshot? {
        val pkg = activePackage ?: return null
        val rule = rulesByPkg[pkg]
        val delta = currentActiveElapsedSecLocked()
        val blockElapsed = activeBlockBaseSec + delta
        val dailyUsed = activeDailyBaseSec + delta
        val effectiveDailyLimit = effectiveDailyLimitSecLocked(pkg, rule)
        val effectiveBlockLimit = computeEffectiveBlockLimitSecLocked(pkg, rule, dailyUsed)
        return ActiveSessionSnapshot(
            packageName = pkg,
            phase = SessionPhase.ACTIVE,
            blockElapsedSec = blockElapsed,
            effectiveBlockLimitSec = effectiveBlockLimit,
            dailyUsedSec = dailyUsed,
            dailyLimitSec = effectiveDailyLimit,
            graceWindowSec = rule?.graceWindowSec ?: settings.defaultGraceSec,
            lastChangeElapsedMs = activeSessionStartElapsedMs
        )
    }

    /**
     * Grants a friction-based emergency unlock pass if allowed (Strict Mode off, not Focus, passes > 0).
     *
     * - For [LockReason.DAILY_LIMIT], adds [GlobalSettings.defaultEmergencyExtensionSec] to today's
     *   effective daily limit (usage-based budget that resets automatically on the next logical day).
     * - For [LockReason.COOLDOWN] / [LockReason.SCHEDULE], grants a temporary wall-clock override.
     */
    @Synchronized
    fun grantEmergencyUnlock(packageName: String): Boolean {
        checkDailyRolloverLocked()
        val status = evaluateLockStatusLocked(packageName)
        if (!status.isLocked || !status.canEmergencyUnlock || status.reason == LockReason.LOCK_NOW) {
            return false
        }
        val rule = rulesByPkg[packageName]
        val maxPasses = rule?.customEmergencyPasses ?: settings.defaultDailyPasses
        val usage = usageByPkg[packageName] ?: DailyUsageEntity(currentDateKey, packageName)
        if (usage.emergencyPassesUsed >= maxPasses) return false

        val extSec = settings.defaultEmergencyExtensionSec
        if (pausePendingPackage == packageName) {
            pausePendingPackage = null
        }

        if (status.reason == LockReason.DAILY_LIMIT) {
            val baseLimit = rule?.takeIf { it.isEnabled }?.dailyLimitSec ?: return false
            val usedToday = if (activePackage == packageName) {
                activeDailyBaseSec + currentActiveElapsedSecLocked()
            } else {
                usage.totalForegroundSec
            }
            val targetLimit = maxOf(baseLimit + usage.bonusDailyLimitSec, usedToday) + extSec
            val newBonus = (targetLimit - baseLimit).coerceAtLeast(usage.bonusDailyLimitSec + extSec)
            val updatedUsage = usage.copy(
                emergencyPassesUsed = usage.emergencyPassesUsed + 1,
                bonusDailyLimitSec = newBonus
            )
            usageByPkg[packageName] = updatedUsage
            callback.onPersistUsage(updatedUsage)

            val runtime = (runtimeByPkg[packageName] ?: AppRuntimeStateEntity(packageName)).copy(
                activeBlockElapsedSec = 0,
                lastBackgroundEpochMs = 0L,
                cooldownUntilEpochMs = 0L,
                emergencyUnlockUntilEpochMs = 0L
            )
            runtimeByPkg[packageName] = runtime
            lastBackgroundElapsedByPkg.remove(packageName)
            pauseApprovedUntilElapsedMs[packageName] = clock.elapsedRealtimeMs() + 20_000L
            callback.onPersistRuntime(runtime)
            callback.onStateChanged()
            return true
        }

        val updatedUsage = usage.copy(emergencyPassesUsed = usage.emergencyPassesUsed + 1)
        usageByPkg[packageName] = updatedUsage
        callback.onPersistUsage(updatedUsage)

        val nowEpoch = clock.epochMs()
        val untilEpoch = nowEpoch + extSec * 1000L
        val runtime = (runtimeByPkg[packageName] ?: AppRuntimeStateEntity(packageName)).copy(
            emergencyUnlockUntilEpochMs = untilEpoch,
            activeBlockElapsedSec = 0
        )
        runtimeByPkg[packageName] = runtime
        // Suppress Mindful Pause for the ENTIRE emergency pass + 15s return margin (zero double pause!)
        pauseApprovedUntilElapsedMs[packageName] =
            clock.elapsedRealtimeMs() + extSec * 1000L + 15_000L
        callback.onPersistRuntime(runtime)
        callback.onStateChanged()
        return true
    }

    /**
     * Returns true if Strict Mode currently prevents editing/disabling locks for [packageName] or globally.
     */
    @Synchronized
    fun isStrictLockedForEditing(packageName: String? = null): Boolean {
        if (!settings.strictModeEnabled) return false
        checkDailyRolloverLocked()
        if (packageName != null) {
            return evaluateLockStatusLocked(packageName).isLocked
        }
        if (isLockNowActiveAndUnexpiredLocked()) return true
        return rulesByPkg.keys.any { evaluateLockStatusLocked(it).isLocked }
    }

    // ---- Internal state machine ----

    private fun startActiveSessionLocked(packageName: String) {
        val rule = rulesByPkg[packageName]
        val nowElapsed = clock.elapsedRealtimeMs()
        val nowEpoch = clock.epochMs()
        val runtime = runtimeByPkg[packageName] ?: AppRuntimeStateEntity(packageName)
        val usage = usageByPkg[packageName] ?: DailyUsageEntity(currentDateKey, packageName)

        // Check grace window to decide whether to resume previous block or reset it
        val graceMs = (rule?.graceWindowSec ?: settings.defaultGraceSec) * 1000L
        val lastBgElapsed = lastBackgroundElapsedByPkg[packageName]
        val elapsedAwayMs = when {
            lastBgElapsed != null && lastBgElapsed > 0L -> nowElapsed - lastBgElapsed
            runtime.lastBackgroundEpochMs > 0L -> nowEpoch - runtime.lastBackgroundEpochMs
            else -> Long.MAX_VALUE
        }

        val resumedBlockSec = if (runtime.activeBlockElapsedSec > 0 && elapsedAwayMs in 0..graceMs) {
            runtime.activeBlockElapsedSec
        } else {
            0
        }

        activePackage = packageName
        activeSessionStartElapsedMs = nowElapsed
        activeBlockBaseSec = resumedBlockSec
        activeDailyBaseSec = usage.totalForegroundSec
        firedRemindersForCurrentSegment.clear()

        if (resumedBlockSec != runtime.activeBlockElapsedSec) {
            val updatedRuntime = runtime.copy(activeBlockElapsedSec = resumedBlockSec)
            runtimeByPkg[packageName] = updatedRuntime
            callback.onPersistRuntime(updatedRuntime)
        }

        scheduleNextDeadlineLocked(packageName)
        callback.onStateChanged()
    }

    private fun stopActiveSessionLocked(commitElapsed: Boolean, recordGraceStart: Boolean) {
        val pkg = activePackage ?: return
        scheduler.cancel()
        callback.onClearReminder(pkg)

        val deltaSec = if (commitElapsed) currentActiveElapsedSecLocked() else 0
        val newBlockElapsed = activeBlockBaseSec + deltaSec
        val newDailyTotal = activeDailyBaseSec + deltaSec

        val usage = (usageByPkg[pkg] ?: DailyUsageEntity(currentDateKey, pkg)).copy(
            totalForegroundSec = newDailyTotal
        )
        usageByPkg[pkg] = usage
        callback.onPersistUsage(usage)

        val nowElapsed = clock.elapsedRealtimeMs()
        val nowEpoch = clock.epochMs()
        if (recordGraceStart) {
            lastBackgroundElapsedByPkg[pkg] = nowElapsed
        }

        val existingRuntime = runtimeByPkg[pkg] ?: AppRuntimeStateEntity(pkg)
        val updatedRuntime = existingRuntime.copy(
            activeBlockElapsedSec = if (recordGraceStart) newBlockElapsed else 0,
            lastBackgroundEpochMs = if (recordGraceStart) nowEpoch else 0L
        )
        runtimeByPkg[pkg] = updatedRuntime
        callback.onPersistRuntime(updatedRuntime)

        activePackage = null
        activeSessionStartElapsedMs = 0L
        activeBlockBaseSec = 0
        activeDailyBaseSec = 0
        firedRemindersForCurrentSegment.clear()
        callback.onStateChanged()
    }

    private fun scheduleNextDeadlineLocked(packageName: String) {
        scheduler.cancel()
        val nowElapsed = clock.elapsedRealtimeMs()
        val nowEpoch = clock.epochMs()
        val rule = rulesByPkg[packageName]?.takeIf { it.isEnabled }
        val runtime = runtimeByPkg[packageName]

        val deltaSec = currentActiveElapsedSecLocked()
        val blockElapsed = activeBlockBaseSec + deltaSec
        val dailyUsed = activeDailyBaseSec + deltaSec

        // If currently inside a temporary emergency unlock window, cap solely by its expiry
        val emergencyUntil = runtime?.emergencyUnlockUntilEpochMs ?: 0L
        if (emergencyUntil > nowEpoch) {
            val delayMs = (emergencyUntil - nowEpoch).coerceAtLeast(250L)
            scheduler.schedule(delayMs) { onDeadlineFired(packageName) }
            return
        }

        // Compute seconds remaining until each possible enforcement boundary
        val effectiveDailyLimit = effectiveDailyLimitSecLocked(packageName, rule)
        val dailyRemSec = effectiveDailyLimit?.let { (it - dailyUsed).coerceAtLeast(0) }
        val blockRemSec = rule?.sessionBlockSec?.let { (it - blockElapsed).coerceAtLeast(0) }
        val nextScheduleStartMs = ScheduleEvaluator.nextScheduleStartEpochMs(
            packageName = packageName,
            profiles = profiles,
            perAppWindows = perAppSchedules,
            nowEpochMs = nowEpoch,
            zoneId = clock.zoneId()
        )
        val scheduleRemSec = nextScheduleStartMs?.let { ((it - nowEpoch) / 1000L).toInt().coerceAtLeast(0) }

        val minRemSec = listOfNotNull(dailyRemSec, blockRemSec, scheduleRemSec).minOrNull()
            ?: return // No finite deadline while open -> zero timers needed!

        if (minRemSec <= 0) {
            onDeadlineFired(packageName)
            return
        }

        // Check whether a pre-expiry reminder should fire BEFORE minRemSec (always notification + haptics)
        val leadTimes = if (rule != null) {
            parseLeadTimesCsv(rule.reminderLeadTimesCsv)
        } else {
            emptyList()
        }

        // Pick the soonest unfired lead time strictly smaller than minRemSec
        val nextLeadTime = leadTimes
            .filter { it < minRemSec && it !in firedRemindersForCurrentSegment }
            .maxOrNull() // largest remaining threshold triggers first (e.g., 60s before 15s)

        val delaySec = if (nextLeadTime != null) {
            (minRemSec - nextLeadTime).coerceAtLeast(1)
        } else {
            minRemSec
        }

        val delayMs = delaySec * 1000L
        // Also guard against sub-second drift by anchoring from nowElapsed
        val targetDelayMs = delayMs.coerceAtLeast(200L)
        val expectedPkg = packageName
        scheduler.schedule(targetDelayMs) {
            onDeadlineFired(expectedPkg)
        }
    }

    @Synchronized
    private fun onDeadlineFired(expectedPackage: String) {
        if (activePackage != expectedPackage) return
        checkDailyRolloverLocked()

        val nowEpoch = clock.epochMs()
        val rule = rulesByPkg[expectedPackage]?.takeIf { it.isEnabled }
        val runtime = runtimeByPkg[expectedPackage]
        val deltaSec = currentActiveElapsedSecLocked()
        val blockElapsed = activeBlockBaseSec + deltaSec
        val dailyUsed = activeDailyBaseSec + deltaSec

        // 1. Active emergency unlock or expired?
        val emergencyUntil = runtime?.emergencyUnlockUntilEpochMs ?: 0L
        if (isEmergencyUnlockedLocked(expectedPackage, nowEpoch)) {
            scheduleNextDeadlineLocked(expectedPackage)
            return
        }
        if (emergencyUntil in 1L..nowEpoch) {
            val cleared = (runtime ?: AppRuntimeStateEntity(expectedPackage)).copy(
                emergencyUnlockUntilEpochMs = 0L
            )
            runtimeByPkg[expectedPackage] = cleared
            callback.onPersistRuntime(cleared)
            val status = evaluateLockStatusLocked(expectedPackage)
            if (status.isLocked) {
                stopActiveSessionLocked(commitElapsed = true, recordGraceStart = false)
                callback.onEnforceLock(expectedPackage, status)
                return
            }
        }

        // 2. Daily limit reached?
        val dailyLimit = effectiveDailyLimitSecLocked(expectedPackage, rule)
        if (dailyLimit != null && dailyUsed >= dailyLimit) {
            stopActiveSessionLocked(commitElapsed = true, recordGraceStart = false)
            val status = evaluateLockStatusLocked(expectedPackage)
            callback.onEnforceLock(expectedPackage, status)
            return
        }

        // 3. Session block completed?
        val blockLimit = rule?.sessionBlockSec
        if (blockLimit != null && blockElapsed >= blockLimit) {
            // Commit elapsed time & increment completed blocks
            val usage = (usageByPkg[expectedPackage] ?: DailyUsageEntity(currentDateKey, expectedPackage)).copy(
                totalForegroundSec = dailyUsed,
                blocksCompleted = (usageByPkg[expectedPackage]?.blocksCompleted ?: 0) + 1
            )
            usageByPkg[expectedPackage] = usage
            callback.onPersistUsage(usage)

            val cooldownUntil = if (rule.cooldownSec > 0) {
                nowEpoch + rule.cooldownSec * 1000L
            } else {
                0L
            }
            val updatedRuntime = (runtimeByPkg[expectedPackage] ?: AppRuntimeStateEntity(expectedPackage)).copy(
                activeBlockElapsedSec = 0,
                lastBackgroundEpochMs = 0L,
                cooldownUntilEpochMs = cooldownUntil
            )
            runtimeByPkg[expectedPackage] = updatedRuntime
            callback.onPersistRuntime(updatedRuntime)

            scheduler.cancel()
            callback.onClearReminder(expectedPackage)
            activePackage = null
            activeSessionStartElapsedMs = 0L
            activeBlockBaseSec = 0
            activeDailyBaseSec = 0
            firedRemindersForCurrentSegment.clear()

            val status = if (cooldownUntil > nowEpoch) {
                evaluateLockStatusLocked(expectedPackage)
            } else {
                // Cooldown = 0 -> keep BlockActivity open cleanly until user taps Go Home
                AppLockStatus(
                    isLocked = true,
                    reason = LockReason.COOLDOWN,
                    detailLabel = "${formatDurationShort(blockLimit)} session block complete",
                    unlockAtEpochMs = null,
                    canEmergencyUnlock = false
                )
            }
            callback.onEnforceLock(expectedPackage, status)
            callback.onStateChanged()
            return
        }

        // 4. Scheduled lock just started?
        val scheduleStatus = evaluateLockStatusLocked(expectedPackage)
        if (scheduleStatus.isLocked) {
            stopActiveSessionLocked(commitElapsed = true, recordGraceStart = false)
            callback.onEnforceLock(expectedPackage, scheduleStatus)
            return
        }

        // 5. Otherwise, a pre-expiry reminder threshold was reached!
        if (rule != null) {
            val dailyRem = effectiveDailyLimitSecLocked(expectedPackage, rule)?.let { (it - dailyUsed).coerceAtLeast(0) }
            val blockRem = rule.sessionBlockSec?.let { (it - blockElapsed).coerceAtLeast(0) }
            val minRem = listOfNotNull(dailyRem, blockRem).minOrNull()
            val isDailyTighter = dailyRem != null && (blockRem == null || dailyRem <= blockRem)
            val leadTimes = parseLeadTimesCsv(rule.reminderLeadTimesCsv)

            if (minRem != null && leadTimes.isNotEmpty()) {
                // Find any unfired lead time we've reached (within 1s tolerance)
                val dueLead = leadTimes
                    .filter { it !in firedRemindersForCurrentSegment && minRem <= it + 1 }
                    .maxOrNull()
                if (dueLead != null) {
                    firedRemindersForCurrentSegment.add(dueLead)
                    val isFinal = dueLead == leadTimes.minOrNull()
                    callback.onTriggerReminder(
                        packageName = expectedPackage,
                        remainingSec = minRem.coerceAtLeast(1),
                        isDailyLimit = isDailyTighter,
                        mode = ReminderMode.NOTIFICATION_AND_HAPTIC,
                        isFinalWarning = isFinal
                    )
                }
            }
        }

        // Schedule next reminder or expiry
        scheduleNextDeadlineLocked(expectedPackage)
    }

    private fun evaluateLockStatusLocked(packageName: String): AppLockStatus {
        val nowEpoch = clock.epochMs()
        val rule = rulesByPkg[packageName]
        val runtime = runtimeByPkg[packageName]
        val usage = usageByPkg[packageName] ?: DailyUsageEntity(currentDateKey, packageName)

        // Priority 1: Focus Session (Blocklist or Allowlist) — never bypassable with emergency passes
        if (isLockNowActiveAndUnexpiredLocked() && isCoveredByLockNowLocked(packageName)) {
            val until = settings.lockNowUntilEpochMs
            val detail = when {
                settings.lockNowAllowlistMode && until != null -> "Deep Focus — only allowed apps open"
                settings.lockNowAllowlistMode -> "Deep Focus until turned off"
                until != null -> "Focus session active"
                else -> "Locked until Focus is turned off"
            }
            return AppLockStatus(
                isLocked = true,
                reason = LockReason.LOCK_NOW,
                detailLabel = detail,
                unlockAtEpochMs = until,
                canEmergencyUnlock = false,
                remainingEmergencyPasses = 0
            )
        }

        // Active emergency unlock temporarily overrides Schedule / Cooldown locks (except if Strict Mode was enabled)
        if (isEmergencyUnlockedLocked(packageName, nowEpoch)) {
            return AppLockStatus(isLocked = false)
        }

        val maxPasses = rule?.customEmergencyPasses ?: settings.defaultDailyPasses
        val remainingPasses = (maxPasses - usage.emergencyPassesUsed).coerceAtLeast(0)
        val canEmergency = !settings.strictModeEnabled && remainingPasses > 0

        // Priority 2: Active Lock Profile or Per-App Schedule
        val activeSchedule = ScheduleEvaluator.evaluateActiveSchedule(
            packageName = packageName,
            profiles = profiles,
            perAppWindows = perAppSchedules,
            nowEpochMs = nowEpoch,
            zoneId = clock.zoneId()
        )
        if (activeSchedule != null) {
            return AppLockStatus(
                isLocked = true,
                reason = LockReason.SCHEDULE,
                detailLabel = activeSchedule.label,
                unlockAtEpochMs = activeSchedule.endsAtEpochMs,
                canEmergencyUnlock = canEmergency,
                remainingEmergencyPasses = remainingPasses
            )
        }

        // Priority 3: Daily Limit Reached
        val effectiveDailyLimit = effectiveDailyLimitSecLocked(packageName, rule)
        if (effectiveDailyLimit != null) {
            val usedToday = if (activePackage == packageName) {
                activeDailyBaseSec + currentActiveElapsedSecLocked()
            } else {
                usage.totalForegroundSec
            }
            if (usedToday >= effectiveDailyLimit) {
                return AppLockStatus(
                    isLocked = true,
                    reason = LockReason.DAILY_LIMIT,
                    detailLabel = "Daily limit reached (${formatDurationShort(effectiveDailyLimit)})",
                    unlockAtEpochMs = nextDailyResetEpochMsLocked(nowEpoch),
                    canEmergencyUnlock = canEmergency,
                    remainingEmergencyPasses = remainingPasses
                )
            }
        }

        // Priority 4: Active Post-Block Cooldown
        if (rule != null && rule.isEnabled && runtime != null && runtime.cooldownUntilEpochMs > nowEpoch) {
            return AppLockStatus(
                isLocked = true,
                reason = LockReason.COOLDOWN,
                detailLabel = "Take a breather between blocks",
                unlockAtEpochMs = runtime.cooldownUntilEpochMs,
                canEmergencyUnlock = canEmergency,
                remainingEmergencyPasses = remainingPasses
            )
        }

        return AppLockStatus(isLocked = false)
    }

    private fun isEmergencyUnlockedLocked(packageName: String, nowEpoch: Long = clock.epochMs()): Boolean =
        !settings.strictModeEnabled &&
            (runtimeByPkg[packageName]?.emergencyUnlockUntilEpochMs ?: 0L) > nowEpoch

    private fun isLockNowActiveAndUnexpiredLocked(): Boolean {
        if (!settings.lockNowActive) return false
        val until = settings.lockNowUntilEpochMs ?: return true
        return if (clock.epochMs() < until) {
            true
        } else {
            settings = settings.copy(lockNowActive = false, lockNowUntilEpochMs = null)
            callback.onLockNowAutoExpired()
            false
        }
    }

    private fun isCoveredByLockNowLocked(packageName: String): Boolean {
        if (packageName in safetyExemptPackages) return false
        return if (settings.lockNowAllowlistMode) {
            // Allowlist mode ("Allow only selected"): lock EVERY user-launchable app NOT in allowed list
            val isLaunchable = launchableUserPackages.isEmpty() || packageName in launchableUserPackages
            isLaunchable && packageName !in settings.lockNowAllowedPackages
        } else if (settings.lockNowCustomPackages.isNotEmpty()) {
            packageName in settings.lockNowCustomPackages
        } else {
            rulesByPkg[packageName]?.isEnabled == true ||
                profiles.any { it.profile.isEnabled && it.apps.any { a -> a.packageName == packageName } }
        }
    }

    private fun effectiveDailyLimitSecLocked(packageName: String, rule: AppRuleEntity?): Int? {
        val base = rule?.takeIf { it.isEnabled }?.dailyLimitSec ?: return null
        val bonus = usageByPkg[packageName]?.bonusDailyLimitSec ?: 0
        return base + bonus
    }

    private fun computeEffectiveBlockLimitSecLocked(
        packageName: String,
        rule: AppRuleEntity?,
        dailyUsed: Int
    ): Int? {
        if (rule == null || !rule.isEnabled) return null
        val dailyRem = effectiveDailyLimitSecLocked(packageName, rule)?.let { (it - dailyUsed).coerceAtLeast(0) }
        val block = rule.sessionBlockSec
        return when {
            block != null && dailyRem != null -> minOf(block, dailyRem)
            block != null -> block
            dailyRem != null -> dailyRem
            else -> null
        }
    }

    private fun currentActiveElapsedSecLocked(): Int {
        if (activePackage == null || activeSessionStartElapsedMs <= 0L) return 0
        return ((clock.elapsedRealtimeMs() - activeSessionStartElapsedMs) / 1000L)
            .toInt()
            .coerceAtLeast(0)
    }

    private fun checkDailyRolloverLocked() {
        val newKey = computeDateKey(clock.epochMs(), settings.dailyResetMinute)
        if (newKey != currentDateKey) {
            val activePkg = activePackage
            if (activePkg != null) {
                val outgoingElapsed = currentActiveElapsedSecLocked()
                if (outgoingElapsed > 0) {
                    val updatedUsage = (usageByPkg[activePkg] ?: DailyUsageEntity(currentDateKey, activePkg)).copy(
                        totalForegroundSec = activeDailyBaseSec + outgoingElapsed
                    )
                    callback.onPersistUsage(updatedUsage)
                }
            }
            currentDateKey = newKey
            usageByPkg.clear()
            pauseApprovedUntilElapsedMs.clear()
            firedRemindersForCurrentSegment.clear()
            if (activePkg != null) {
                activeSessionStartElapsedMs = clock.elapsedRealtimeMs()
                activeDailyBaseSec = 0
            }
            callback.onStateChanged()
        }
    }

    private fun computeDateKey(epochMs: Long, resetMinute: Int): String {
        val shifted = Instant.ofEpochMilli(epochMs)
            .atZone(clock.zoneId())
            .minusMinutes(resetMinute.toLong())
        return shifted.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)
    }

    private fun nextDailyResetEpochMsLocked(nowEpochMs: Long): Long {
        val zone = clock.zoneId()
        val resetTime = LocalTime.of(settings.dailyResetMinute / 60, settings.dailyResetMinute % 60)
        val nowZdt = Instant.ofEpochMilli(nowEpochMs).atZone(zone)
        var candidate = ZonedDateTime.of(nowZdt.toLocalDate(), resetTime, zone)
        if (!candidate.isAfter(nowZdt)) {
            candidate = candidate.plusDays(1)
        }
        return candidate.toInstant().toEpochMilli()
    }
}
