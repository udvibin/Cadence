package com.cadence.app

import android.app.Notification
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.cadence.app.data.BackupManager
import com.cadence.app.data.DiagnosticLogger
import com.cadence.app.data.InstalledAppsRepository
import com.cadence.app.data.ScreenTimeRepository
import com.cadence.app.data.db.AppRuntimeStateEntity
import com.cadence.app.data.db.CadenceDatabase
import com.cadence.app.data.db.DailyUsageEntity
import com.cadence.app.data.prefs.CadenceSettingsStore
import com.cadence.app.domain.AppLockStatus
import com.cadence.app.domain.EngineCallback
import com.cadence.app.domain.EngineClock
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.domain.ReminderMode
import com.cadence.app.domain.ScheduleEvaluator
import com.cadence.app.domain.SessionEngine
import com.cadence.app.domain.TimerScheduler
import com.cadence.app.service.AlarmScheduler
import com.cadence.app.service.CadenceMonitorService
import com.cadence.app.service.LockNowTileService
import com.cadence.app.service.ReminderManager
import com.cadence.app.ui.BlockActivity
import com.cadence.app.widget.WidgetUpdater
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class CadenceContainer(private val appContext: Context) {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database = CadenceDatabase.build(appContext)
    val settingsStore = CadenceSettingsStore(appContext)
    val installedApps = InstalledAppsRepository(appContext)
    val screenTime = ScreenTimeRepository(appContext, installedApps)
    val reminderManager = ReminderManager(appContext)
    val alarmScheduler = AlarmScheduler(appContext)
    val diagnosticLogger = DiagnosticLogger(appContext)
    val backupManager: BackupManager by lazy { BackupManager(database, settingsStore) }

    private val _engineRevision = MutableStateFlow(0L)
    val engineRevision: StateFlow<Long> = _engineRevision.asStateFlow()

    @Volatile
    var currentSettingsSnapshot: GlobalSettings = GlobalSettings()
        private set

    @Volatile
    var currentFocusNotification: Notification? = null
        private set

    private val hydratedDeferred = CompletableDeferred<Unit>()
    val isHydrated: Boolean
        get() = hydratedDeferred.isCompleted

    @Volatile
    private var hydrationStarted = false

    private val androidClock = object : EngineClock {
        override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
        override fun epochMs(): Long = System.currentTimeMillis()
    }

    private val handlerScheduler = object : TimerScheduler {
        private val handler = Handler(Looper.getMainLooper())
        private var currentRunnable: Runnable? = null

        override fun schedule(delayMs: Long, task: () -> Unit) {
            cancel()
            val r = Runnable {
                currentRunnable = null
                task()
            }
            currentRunnable = r
            handler.postDelayed(r, delayMs)
        }

        override fun cancel() {
            currentRunnable?.let { handler.removeCallbacks(it) }
            currentRunnable = null
        }
    }

    val sessionEngine: SessionEngine = SessionEngine(
        clock = androidClock,
        scheduler = handlerScheduler,
        callback = object : EngineCallback {
            override fun onEnforceLock(packageName: String, status: AppLockStatus) {
                diagnosticLogger.log("LOCK_ENFORCED") {
                    "pkg=$packageName reason=${status.reason} unlockAt=${status.unlockAtEpochMs}"
                }
                reminderManager.clearReminder(packageName)
                reminderManager.vibrateLockConfirmation()
                val monitor = CadenceMonitorService.current()
                if (monitor != null) {
                    monitor.launchBlockScreen(packageName, status)
                    runCatching { monitor.refreshForeground() }
                } else {
                    val intent = BlockActivity.createIntent(appContext, packageName, status)
                    if (Settings.canDrawOverlays(appContext)) {
                        runCatching { appContext.startActivity(intent) }.onFailure {
                            reminderManager.triggerBlockFallbackNotification(
                                installedApps.getAppLabel(packageName),
                                intent
                            )
                        }
                    } else {
                        reminderManager.triggerBlockFallbackNotification(
                            installedApps.getAppLabel(packageName),
                            intent
                        )
                    }
                }
                bumpStateAndWidgets()
            }

            override fun onTriggerMindfulPause(
                packageName: String,
                openCountToday: Int,
                pauseDurationSec: Int
            ) {
                diagnosticLogger.log("MINDFUL_PAUSE") {
                    "pkg=$packageName opens=$openCountToday durSec=$pauseDurationSec"
                }
                reminderManager.vibrateGentlePulse()
                CadenceMonitorService.current()?.launchMindfulPauseScreen(
                    targetPackage = packageName,
                    openCountToday = openCountToday,
                    pauseDurationSec = pauseDurationSec
                )
            }

            override fun onTriggerReminder(
                packageName: String,
                remainingSec: Int,
                isDailyLimit: Boolean,
                mode: ReminderMode,
                isFinalWarning: Boolean
            ) {
                val label = installedApps.getAppLabel(packageName)
                reminderManager.triggerPreExpiryReminder(
                    packageName = packageName,
                    appLabel = label,
                    remainingSec = remainingSec,
                    isDailyLimit = isDailyLimit,
                    mode = mode,
                    isFinalWarning = isFinalWarning
                )
            }

            override fun onClearReminder(packageName: String) {
                reminderManager.clearReminder(packageName)
            }

            override fun onPersistUsage(entity: DailyUsageEntity) {
                scope.launch { database.dailyUsageDao().upsert(entity) }
            }

            override fun onPersistRuntime(entity: AppRuntimeStateEntity) {
                scope.launch { database.runtimeStateDao().upsert(entity) }
            }

            override fun onLockNowAutoExpired() {
                scope.launch {
                    settingsStore.setLockNow(active = false, untilEpochMs = null)
                    alarmScheduler.scheduleLockNowExpiry(null)
                    reminderManager.cancelFocusSessionNotification()
                    bumpStateAndWidgets()
                }
            }

            override fun onStateChanged() {
                bumpStateAndWidgets()
            }
        }
    )

    fun ensureEngineHydrated() {
        if (hydrationStarted) return
        hydrationStarted = true

        scope.launch {
            val settingsDeferred = async { settingsStore.settingsFlow.first() }
            val rulesDeferred = async { database.appRuleDao().getAll() }
            val profilesDeferred = async { database.lockProfileDao().getAllWithDetails() }
            val perAppDeferred = async { database.scheduleWindowDao().getAllPerApp() }
            val runtimeDeferred = async { database.runtimeStateDao().getAll() }
            launch { reminderManager.ensureChannels() }

            val settings = settingsDeferred.await()
            currentSettingsSnapshot = settings
            diagnosticLogger.setEnabled(settings.diagnosticModeEnabled)
            diagnosticLogger.installCrashHandler()
            val dateKey = screenTime.currentDateKey(dailyResetMinute = settings.dailyResetMinute)
            val usage = database.dailyUsageDao().getForDate(dateKey)

            sessionEngine.hydrate(
                settings = settings,
                rules = rulesDeferred.await(),
                profiles = profilesDeferred.await(),
                perAppSchedules = perAppDeferred.await(),
                todayUsage = usage,
                runtimeStates = runtimeDeferred.await()
            )
            // Populate safety-exempt packages immediately (no heavy PackageManager scan yet)
            sessionEngine.updateDevicePackages(
                launchable = emptySet(),
                safetyExempt = buildSafetyExemptPackages()
            )
            // Unblock UI & widgets immediately after Room + DataStore hydrate
            hydratedDeferred.complete(Unit)
            observeLiveChanges()

            // Schedule alarms, Focus notification & Banking-Safe monitor immediately
            alarmScheduler.scheduleWeeklySummary(
                enabled = settings.weeklySummaryEnabled,
                isoDayOfWeek = settings.weeklySummaryDayOfWeek,
                hour = settings.weeklySummaryHour,
                minute = settings.weeklySummaryMinute
            )
            alarmScheduler.scheduleLockNowExpiry(
                if (settings.lockNowActive) settings.lockNowUntilEpochMs else null
            )
            syncFocusNotification(settings)
            syncMonitorService(settings)
            rescheduleNextScheduleAlarm()
            if (settings.lockNowActive) {
                launch {
                    WidgetUpdater.updateAll(appContext)
                    LockNowTileService.requestListeningUpdate(appContext)
                }
            }

            // Run slower PackageManager + UsageStatsManager seeding + 30-day DB prune off the critical startup path
            launch {
                runCatching {
                    val launchable = installedApps.getLaunchablePackageSet()
                    sessionEngine.updateDevicePackages(
                        launchable = launchable,
                        safetyExempt = buildSafetyExemptPackages()
                    )
                }
                runCatching {
                    val sysToday = screenTime.getTodaySummary(
                        dailyResetMinute = settings.dailyResetMinute,
                        excludedPackages = settings.excludedScreenTimePackages
                    )
                    sessionEngine.seedDailyUsageFromSystem(
                        statsByPkg = sysToday.appStats.associate { it.packageName to it.totalForegroundSec },
                        opensByPkg = sysToday.appStats.associate { it.packageName to it.launchCount }
                    )
                }
                runCatching {
                    val cutoffKey = java.time.LocalDate.now().minusDays(30)
                        .format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE)
                    database.dailyUsageDao().pruneOlderThan(cutoffKey)
                }
            }
        }
    }

    suspend fun awaitInitialHydration() {
        ensureEngineHydrated()
        hydratedDeferred.await()
    }

    private fun observeLiveChanges() {
        scope.launch {
            settingsStore.settingsFlow.drop(1).collect { s ->
                // Skip redundant engine/widget churn if toggleLockNow/stopFocusMode already applied & synced
                if (s == currentSettingsSnapshot) return@collect
                currentSettingsSnapshot = s
                diagnosticLogger.setEnabled(s.diagnosticModeEnabled)
                sessionEngine.updateSettings(s)
                alarmScheduler.scheduleLockNowExpiry(if (s.lockNowActive) s.lockNowUntilEpochMs else null)
                syncFocusNotification(s)
                syncMonitorService(s)
                bumpStateAndWidgets()
            }
        }
        scope.launch {
            database.appRuleDao().observeAll().drop(1).collect { rules ->
                sessionEngine.updateRules(rules)
                disableLockNowIfNoTargets()
                syncMonitorService()
                bumpStateAndWidgets()
            }
        }
        scope.launch {
            combine(
                database.lockProfileDao().observeAllWithDetails(),
                database.scheduleWindowDao().observeAllPerApp()
            ) { profiles, perApp -> profiles to perApp }.drop(1).collect { (profiles, perApp) ->
                sessionEngine.updateSchedules(profiles, perApp)
                disableLockNowIfNoTargets()
                syncMonitorService()
                val nextMs = ScheduleEvaluator.nextGlobalScheduleTransitionEpochMs(
                    profiles = profiles,
                    perAppWindows = perApp,
                    nowEpochMs = System.currentTimeMillis()
                )
                alarmScheduler.scheduleNextScheduleBoundary(nextMs)
                bumpStateAndWidgets()
            }
        }
    }

    private fun buildSafetyExemptPackages(): Set<String> {
        val set = HashSet<String>(16)
        set.add(appContext.packageName)
        installedApps.getDefaultLauncherPackage()?.let { set.add(it) }
        // Never lock or mindful-pause essential OS/calling/safety apps
        set.addAll(
            listOf(
                "com.android.settings",
                "com.android.dialer",
                "com.google.android.dialer",
                "com.samsung.android.dialer",
                "com.android.phone",
                "com.android.server.telecom",
                "com.samsung.android.incallui",
                "com.android.emergency",
                "com.android.contacts",
                "com.google.android.contacts",
                "com.samsung.android.app.contacts",
                "com.android.deskclock",
                "com.google.android.deskclock",
                "com.sec.android.app.clockpackage",
                "com.android.camera",
                "com.android.camera2",
                "com.google.android.GoogleCamera",
                "com.sec.android.app.camera"
            )
        )
        return set
    }

    suspend fun hasLockNowTargets(): Boolean {
        val current = settingsStore.getCurrent()
        if (current.lockNowAllowlistMode) return true
        if (current.lockNowCustomPackages.isNotEmpty()) return true
        if (database.appRuleDao().getAll().any { it.isEnabled }) return true
        return database.lockProfileDao().getAllWithDetails().any { it.profile.isEnabled && it.apps.isNotEmpty() }
    }

    suspend fun disableLockNowIfNoTargets() {
        val current = settingsStore.getCurrent()
        if (current.lockNowActive && !hasLockNowTargets()) {
            settingsStore.setLockNow(active = false, untilEpochMs = null)
            alarmScheduler.scheduleLockNowExpiry(null)
            hideFocusNotification()
            currentSettingsSnapshot = current.copy(
                lockNowActive = false,
                lockNowUntilEpochMs = null,
                lockNowStartedAtEpochMs = null
            )
            sessionEngine.updateSettings(currentSettingsSnapshot)
        }
    }

    /** Single source of truth for the one Focus/monitor notification (never duplicates). */
    private fun hideFocusNotification() {
        currentFocusNotification = null
        val monitor = CadenceMonitorService.current()
        if (monitor != null) {
            runCatching { monitor.refreshForeground() }
        } else {
            reminderManager.cancelFocusSessionNotification()
        }
    }

    private fun showFocusNotification(notification: Notification?) {
        currentFocusNotification = notification
        val monitor = CadenceMonitorService.current()
        if (monitor != null) {
            runCatching { monitor.refreshForeground() }
        } else if (notification != null) {
            reminderManager.postFocusNotification(notification)
        } else {
            reminderManager.cancelFocusSessionNotification()
        }
    }

    suspend fun syncFocusNotification(settings: GlobalSettings = currentSettingsSnapshot) {
        val nowMs = System.currentTimeMillis()
        val isActive = settings.lockNowActive &&
            (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs > nowMs)
        if (!isActive) {
            hideFocusNotification()
            return
        }
        val scopeSummary = if (settings.lockNowAllowlistMode) {
            val count = settings.lockNowAllowedPackages.size
            if (count == 0) "Deep Focus · essentials only"
            else "Allow only $count app${if (count == 1) "" else "s"}"
        } else {
            val count = if (settings.lockNowCustomPackages.isNotEmpty()) {
                settings.lockNowCustomPackages.size
            } else {
                val rulesCount = database.appRuleDao().getAll().count { it.isEnabled }
                val profilePkgs = database.lockProfileDao().getAllWithDetails()
                    .filter { it.profile.isEnabled }
                    .flatMap { p -> p.apps.map { it.packageName } }
                    .toSet()
                maxOf(rulesCount, profilePkgs.size)
            }
            if (count > 0) "Blocking $count app${if (count == 1) "" else "s"}" else "Blocking paced apps"
        }
        val canStopEarly = !(settings.strictModeEnabled && settings.lockNowUntilEpochMs != null)
        showFocusNotification(
            reminderManager.buildFocusSessionNotification(
                untilEpochMs = settings.lockNowUntilEpochMs,
                startedAtEpochMs = settings.lockNowStartedAtEpochMs ?: nowMs,
                scopeSummary = scopeSummary,
                canStopEarly = canStopEarly
            )
        )
    }

    suspend fun stopFocusMode(syncWidgets: Boolean = true, haptic: Boolean = true): Boolean {
        awaitInitialHydration()
        val current = settingsStore.getCurrent()
        if (!current.lockNowActive) return true
        if (current.strictModeEnabled && current.lockNowUntilEpochMs != null) {
            return false
        }
        if (haptic) reminderManager.vibrateFocusToggle(activating = false)
        currentSettingsSnapshot = current.copy(
            lockNowActive = false,
            lockNowUntilEpochMs = null,
            lockNowStartedAtEpochMs = null
        )
        settingsStore.setLockNow(active = false, untilEpochMs = null, startedAtEpochMs = null)
        alarmScheduler.scheduleLockNowExpiry(null)
        hideFocusNotification()
        sessionEngine.updateSettings(currentSettingsSnapshot)
        syncMonitorService(currentSettingsSnapshot)
        if (syncWidgets) {
            synchronized(widgetLock) { widgetUpdateJob?.cancel() }
            _engineRevision.value = _engineRevision.value + 1L
            WidgetUpdater.updateAll(appContext)
            LockNowTileService.requestListeningUpdate(appContext)
        } else {
            bumpStateAndWidgets()
        }
        return true
    }

    suspend fun toggleLockNow(
        durationMinutes: Int? = null,
        syncWidgets: Boolean = false,
        haptic: Boolean = true
    ): Boolean {
        awaitInitialHydration()
        val current = settingsStore.getCurrent()
        val nowMs = System.currentTimeMillis()
        val isCurrentlyActive = current.lockNowActive &&
            (current.lockNowUntilEpochMs == null || current.lockNowUntilEpochMs > nowMs)

        // Respect Strict Mode if trying to turn OFF an active timed Focus early
        if (isCurrentlyActive && durationMinutes == null && current.strictModeEnabled && current.lockNowUntilEpochMs != null) {
            return false
        }

        val nextActive: Boolean
        val nextUntil: Long?
        val nextStarted: Long?
        if (durationMinutes != null) {
            nextActive = true
            nextStarted = nowMs
            nextUntil = if (durationMinutes > 0) {
                nowMs + durationMinutes * 60_000L
            } else {
                null // Until turned off
            }
        } else if (isCurrentlyActive) {
            nextActive = false
            nextStarted = null
            nextUntil = null
        } else {
            // 1-tap Focus activation uses the user's saved Focus session length from Focus Settings
            nextActive = true
            nextStarted = nowMs
            nextUntil = if (current.focusDefaultDurationMin > 0) {
                nowMs + current.focusDefaultDurationMin * 60_000L
            } else {
                null
            }
        }

        // Never turn Focus ON when there are zero target apps to lock
        if (nextActive && !hasLockNowTargets()) {
            return false
        }

        if (haptic) reminderManager.vibrateFocusToggle(activating = nextActive)

        currentSettingsSnapshot = current.copy(
            lockNowActive = nextActive,
            lockNowUntilEpochMs = nextUntil,
            lockNowStartedAtEpochMs = nextStarted
        )
        settingsStore.setLockNow(nextActive, nextUntil, nextStarted)
        alarmScheduler.scheduleLockNowExpiry(nextUntil)
        sessionEngine.updateSettings(currentSettingsSnapshot)
        syncFocusNotification(currentSettingsSnapshot)
        syncMonitorService(currentSettingsSnapshot)
        if (nextActive) {
            CadenceMonitorService.current()?.resetLastForegroundPackage()
            sessionEngine.reevaluateCurrentForeground()
        }
        if (syncWidgets) {
            synchronized(widgetLock) { widgetUpdateJob?.cancel() }
            _engineRevision.value = _engineRevision.value + 1L
            WidgetUpdater.updateAll(appContext)
            LockNowTileService.requestListeningUpdate(appContext)
        } else {
            bumpStateAndWidgets()
        }
        return true
    }

    suspend fun clearExpiredLockNowIfNeeded() {
        val current = settingsStore.getCurrent()
        val until = current.lockNowUntilEpochMs
        if (current.lockNowActive && until != null && until <= System.currentTimeMillis()) {
            settingsStore.setLockNow(false, null, null)
            alarmScheduler.scheduleLockNowExpiry(null)
            hideFocusNotification()
            currentSettingsSnapshot = current.copy(
                lockNowActive = false,
                lockNowUntilEpochMs = null,
                lockNowStartedAtEpochMs = null
            )
            sessionEngine.updateSettings(currentSettingsSnapshot)
            syncMonitorService(currentSettingsSnapshot)
            bumpStateAndWidgets()
        }
    }

    suspend fun rescheduleNextScheduleAlarm() {
        val profiles = database.lockProfileDao().getAllWithDetails()
        val perApp = database.scheduleWindowDao().getAllPerApp()
        val nextMs = ScheduleEvaluator.nextGlobalScheduleTransitionEpochMs(
            profiles = profiles,
            perAppWindows = perApp,
            nowEpochMs = System.currentTimeMillis()
        )
        alarmScheduler.scheduleNextScheduleBoundary(nextMs)
    }

    suspend fun restoreAfterBoot() {
        awaitInitialHydration()
        clearExpiredLockNowIfNeeded()
        rescheduleNextScheduleAlarm()
        val s = settingsStore.getCurrent()
        syncFocusNotification(s)
        syncMonitorService(s)
        alarmScheduler.scheduleWeeklySummary(
            enabled = s.weeklySummaryEnabled,
            isoDayOfWeek = s.weeklySummaryDayOfWeek,
            hour = s.weeklySummaryHour,
            minute = s.weeklySummaryMinute
        )
    }

    /**
     * Handles midnight 12:00 AM rollover, device unlock, or system clock change cleanly:
     * NEVER kills an unexpired or indefinite Focus session; re-posts notifications & widgets
     * and resets today's usage bucket to the new logical date.
     */
    suspend fun onDateOrClockChanged() {
        awaitInitialHydration()
        clearExpiredLockNowIfNeeded()
        val s = settingsStore.getCurrent()
        screenTime.invalidateTodayCache()
        sessionEngine.onClockOrDateChanged()
        alarmScheduler.scheduleLockNowExpiry(if (s.lockNowActive) s.lockNowUntilEpochMs else null)
        rescheduleNextScheduleAlarm()
        syncFocusNotification(s)
        syncMonitorService(s)
        WidgetUpdater.updateAll(appContext)
        LockNowTileService.requestListeningUpdate(appContext)
    }

    fun onDateOrClockChangedAsync() {
        scope.launch { onDateOrClockChanged() }
    }

    fun syncMonitorServiceAsync() {
        scope.launch {
            awaitInitialHydration()
            syncMonitorService(currentSettingsSnapshot)
        }
    }

    suspend fun refreshDevicePackages(): Set<String> {
        val launchable = installedApps.getLaunchableApps(forceRefresh = true)
            .map { it.packageName }
            .toSet()
        sessionEngine.updateDevicePackages(
            launchable = launchable,
            safetyExempt = buildSafetyExemptPackages()
        )
        return launchable
    }

    suspend fun syncMonitorService(settings: GlobalSettings = currentSettingsSnapshot) {
        val nowMs = System.currentTimeMillis()
        val focusRunning = settings.lockNowActive &&
            (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs > nowMs)
        val hasEnabledRules = database.appRuleDao().getAll().any { it.isEnabled }
        val hasEnabledProfiles = database.lockProfileDao().getAllWithDetails()
            .any { it.profile.isEnabled && it.apps.isNotEmpty() }
        val hasPerAppSchedules = database.scheduleWindowDao().getAllPerApp().any { it.isEnabled }
        if (focusRunning || hasEnabledRules || hasEnabledProfiles || hasPerAppSchedules) {
            runCatching { CadenceMonitorService.start(appContext) }
        } else {
            runCatching { CadenceMonitorService.stop(appContext) }
        }
    }

    private var widgetUpdateJob: Job? = null
    private val widgetLock = Any()

    fun bumpRevisionOnly() {
        synchronized(widgetLock) { widgetUpdateJob?.cancel() }
        _engineRevision.value = _engineRevision.value + 1L
    }

    fun bumpStateAndWidgets() {
        _engineRevision.value = _engineRevision.value + 1L
        synchronized(widgetLock) {
            widgetUpdateJob?.cancel()
            widgetUpdateJob = scope.launch {
                delay(250L)
                WidgetUpdater.updateAll(appContext)
                LockNowTileService.requestListeningUpdate(appContext)
            }
        }
    }
}
