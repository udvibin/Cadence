package com.cadence.app.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cadence.app.CadenceApp
import com.cadence.app.data.DiagnosticStats
import com.cadence.app.data.db.AppRuleEntity
import com.cadence.app.data.db.LockProfileEntity
import com.cadence.app.data.db.LockProfileWithDetails
import com.cadence.app.data.db.ScheduleWindowEntity
import com.cadence.app.domain.AppDetailReport
import com.cadence.app.domain.AppLockStatus
import com.cadence.app.domain.AppThemeMode
import com.cadence.app.domain.AppUsageStat
import com.cadence.app.domain.DailyScreenTimeSummary
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.domain.InstalledAppInfo
import com.cadence.app.domain.PermissionHealth
import com.cadence.app.domain.ReminderMode
import com.cadence.app.domain.WeeklyScreenTimeReport
import com.cadence.app.util.PermissionChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CadenceViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as CadenceApp
    val container = app.container

    val settingsOrNull: StateFlow<GlobalSettings?> = container.settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val settings: StateFlow<GlobalSettings> = container.settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, container.currentSettingsSnapshot)

    val rules: StateFlow<List<AppRuleEntity>> = container.database.appRuleDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val profiles: StateFlow<List<LockProfileWithDetails>> =
        container.database.lockProfileDao().observeAllWithDetails()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val perAppSchedules: StateFlow<List<ScheduleWindowEntity>> =
        container.database.scheduleWindowDao().observeAllPerApp()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val engineRevision: StateFlow<Long> = container.engineRevision

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _todaySummary = MutableStateFlow(container.screenTime.getCachedTodaySummary())
    val todaySummary: StateFlow<DailyScreenTimeSummary?> = _todaySummary.asStateFlow()

    @Volatile
    private var todayStatsByPkg: Map<String, AppUsageStat> =
        _todaySummary.value?.appStats?.associateBy { it.packageName }.orEmpty()

    private val _weeklyReport = MutableStateFlow<WeeklyScreenTimeReport?>(null)
    val weeklyReport: StateFlow<WeeklyScreenTimeReport?> = _weeklyReport.asStateFlow()

    private val _weeklyBlocksCompleted = MutableStateFlow(0)
    val weeklyBlocksCompleted: StateFlow<Int> = _weeklyBlocksCompleted.asStateFlow()

    private val _appDetailReport = MutableStateFlow<AppDetailReport?>(null)
    val appDetailReport: StateFlow<AppDetailReport?> = _appDetailReport.asStateFlow()

    private val _permissionHealth = MutableStateFlow(
        PermissionHealth(
            usageAccessGranted = true,
            overlayGranted = true,
            notificationsGranted = true
        )
    )
    val permissionHealth: StateFlow<PermissionHealth> = _permissionHealth.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private var lastWeeklyFetchMs: Long = 0L
    private var todayRefreshJob: Job? = null
    private var weeklyRefreshJob: Job? = null
    private var appDetailJob: Job? = null

    init {
        refreshInstalledApps()
        refreshTodayFast()
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun refreshPermissionsAndScreenTime(invalidateWeekly: Boolean = false) {
        viewModelScope.launch {
            _permissionHealth.value = withContext(Dispatchers.IO) {
                PermissionChecker.checkHealth(app)
            }
        }
        if (invalidateWeekly) {
            lastWeeklyFetchMs = 0L
        }
        refreshTodayFast(forceRefresh = invalidateWeekly)
    }

    fun refreshInstalledApps(force: Boolean = false) {
        viewModelScope.launch {
            _installedApps.value = container.installedApps.getLaunchableApps(forceRefresh = force)
        }
    }

    /**
     * Fast single-IPC refresh of Today's screen time + off-main-thread prefetch of top visible icons.
     */
    fun refreshTodayFast(forceRefresh: Boolean = false) {
        todayRefreshJob?.cancel()
        todayRefreshJob = viewModelScope.launch {
            val s = container.settingsStore.getCurrent()
            val summary = container.screenTime.getTodaySummary(
                dailyResetMinute = s.dailyResetMinute,
                excludedPackages = s.excludedScreenTimePackages,
                forceRefresh = forceRefresh
            )
            todayStatsByPkg = summary.appStats.associateBy { it.packageName }
            _todaySummary.value = summary
            container.sessionEngine.seedDailyUsageFromSystem(
                statsByPkg = summary.appStats.associate { it.packageName to it.totalForegroundSec },
                opensByPkg = summary.appStats.associate { it.packageName to it.launchCount }
            )

            val prefetchPkgs = LinkedHashSet<String>(16)
            summary.appStats.take(12).forEach { prefetchPkgs.add(it.packageName) }
            rules.value.take(12).forEach { prefetchPkgs.add(it.packageName) }
            container.installedApps.prefetchIcons(prefetchPkgs)
        }
    }

    /**
     * Lazy-loads the 7-day Metrics report via a single 14-day UsageEvents IPC pass,
     * cached for 60s so switching into Metrics is instant.
     */
    fun ensureWeeklyReportLoaded(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && _weeklyReport.value != null && (now - lastWeeklyFetchMs) < 60_000L) {
            return
        }
        weeklyRefreshJob?.cancel()
        weeklyRefreshJob = viewModelScope.launch {
            val s = container.settingsStore.getCurrent()
            val report = container.screenTime.getWeeklyReport(
                dailyResetMinute = s.dailyResetMinute,
                excludedPackages = s.excludedScreenTimePackages
            )
            _weeklyReport.value = report
            val sinceKey = report.dailyTotals.firstOrNull()?.dateKey
                ?: container.screenTime.currentDateKey(dailyResetMinute = s.dailyResetMinute)
            _weeklyBlocksCompleted.value = container.database.dailyUsageDao()
                .getTotalBlocksCompletedSince(sinceKey)
            lastWeeklyFetchMs = SystemClock.elapsedRealtime()
            container.installedApps.prefetchIcons(report.topApps.take(12).map { it.packageName })
        }
    }

    fun loadAppDetailReport(packageName: String, force: Boolean = false) {
        val current = _appDetailReport.value
        if (!force && current?.packageName == packageName) return
        if (current?.packageName != packageName) {
            _appDetailReport.value = null
        }
        appDetailJob?.cancel()
        appDetailJob = viewModelScope.launch {
            val s = container.settingsStore.getCurrent()
            _appDetailReport.value = container.screenTime.getAppDetailReport(
                packageName = packageName,
                dailyResetMinute = s.dailyResetMinute
            )
        }
    }

    fun refreshScreenTime() {
        lastWeeklyFetchMs = 0L
        refreshTodayFast(forceRefresh = true)
        if (_weeklyReport.value != null) {
            ensureWeeklyReportLoaded(force = true)
        }
    }

    fun evaluateLockStatus(packageName: String): AppLockStatus =
        container.sessionEngine.evaluateLockStatus(packageName)

    fun getEffectiveDailyLimitSec(packageName: String): Int? =
        container.sessionEngine.getEffectiveDailyLimitSec(packageName)

    fun getTrackedUsedTodaySec(packageName: String): Int {
        val engineSec = container.sessionEngine.getDailyUsage(packageName).totalForegroundSec
        val usageStatsSec = todayStatsByPkg[packageName]?.totalForegroundSec ?: 0
        return maxOf(engineSec, usageStatsSec)
    }

    fun getTrackedOpensToday(packageName: String): Int {
        val engineOpens = container.sessionEngine.getDailyUsage(packageName).openCount
        val usageStatsOpens = todayStatsByPkg[packageName]?.launchCount ?: 0
        return maxOf(engineOpens, usageStatsOpens)
    }

    fun isStrictLockedForEditing(packageName: String? = null): Boolean =
        container.sessionEngine.isStrictLockedForEditing(packageName)

    fun saveAppRule(rule: AppRuleEntity, customSchedules: List<ScheduleWindowEntity>? = null) {
        viewModelScope.launch {
            if (isStrictLockedForEditing(rule.packageName)) {
                _statusMessage.value = "Strict Mode: cannot modify this app while it is locked."
                return@launch
            }
            container.database.appRuleDao().upsert(rule)
            if (customSchedules != null) {
                container.database.scheduleWindowDao().clearForPackage(rule.packageName)
                customSchedules.forEach { w ->
                    container.database.scheduleWindowDao().upsert(
                        w.copy(id = 0L, profileId = null, packageName = rule.packageName)
                    )
                }
            }
            container.syncMonitorServiceAsync()
            refreshTodayFast(forceRefresh = true)
            _statusMessage.value = "Saved pacing rule for ${container.installedApps.getAppLabel(rule.packageName)}"
        }
    }

    fun deleteAppRule(packageName: String) {
        viewModelScope.launch {
            if (isStrictLockedForEditing(packageName)) {
                _statusMessage.value = "Strict Mode: cannot remove rule while locked."
                return@launch
            }
            container.database.appRuleDao().deleteByPackage(packageName)
            container.database.scheduleWindowDao().clearForPackage(packageName)
            container.database.runtimeStateDao().delete(packageName)
            container.sessionEngine.clearRuntimeState(packageName)
            container.disableLockNowIfNoTargets()
            _statusMessage.value = "Removed timer for ${container.installedApps.getAppLabel(packageName)}"
        }
    }

    fun toggleLockNow(durationMinutes: Int? = null) {
        viewModelScope.launch {
            val ok = container.toggleLockNow(durationMinutes)
            if (!ok) {
                val hasTargets = container.hasLockNowTargets()
                _statusMessage.value = if (!hasTargets) {
                    "Pick apps for Focus (or switch to Allow-only mode) first."
                } else {
                    "Strict Mode prevents ending a timed Focus session early."
                }
            }
        }
    }

    fun setFocusConfig(
        allowlistMode: Boolean,
        blockedPackages: Set<String>,
        allowedPackages: Set<String>,
        defaultDurationMin: Int
    ) {
        viewModelScope.launch {
            val prev = container.settingsStore.getCurrent()
            val nowMs = System.currentTimeMillis()
            val isStillActive = prev.lockNowActive &&
                (prev.lockNowUntilEpochMs == null || prev.lockNowUntilEpochMs > nowMs)
            container.settingsStore.setFocusConfig(
                allowlistMode = allowlistMode,
                blockedPackages = blockedPackages,
                allowedPackages = allowedPackages,
                defaultDurationMin = defaultDurationMin
            )
            // If Focus is currently active and user changed the duration (and not Strict Mode), apply it cleanly
            if (isStillActive && prev.focusDefaultDurationMin != defaultDurationMin && !prev.strictModeEnabled) {
                container.toggleLockNow(durationMinutes = defaultDurationMin, haptic = false)
            } else {
                container.disableLockNowIfNoTargets()
                container.syncFocusNotification(container.settingsStore.getCurrent())
                container.bumpStateAndWidgets()
            }
            val durLabel = if (defaultDurationMin > 0) "${defaultDurationMin}m" else "Until off"
            _statusMessage.value = if (allowlistMode) {
                "Focus saved · $durLabel · Allow ${allowedPackages.size} app${if (allowedPackages.size == 1) "" else "s"}"
            } else {
                "Focus saved · $durLabel"
            }
        }
    }

    fun setMindfulPause(enabled: Boolean, threshold: Int = 20, durationSec: Int = 5) {
        viewModelScope.launch {
            container.settingsStore.setMindfulPause(enabled, threshold, durationSec)
        }
    }

    fun setShowTimerBanner(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsStore.setShowTimerBanner(enabled)
        }
    }

    fun setDiagnosticModeEnabled(enabled: Boolean) {
        container.diagnosticLogger.setEnabled(enabled)
        viewModelScope.launch {
            container.settingsStore.setDiagnosticModeEnabled(enabled)
        }
    }

    suspend fun getDiagnosticStats(): DiagnosticStats = withContext(Dispatchers.IO) {
        container.diagnosticLogger.getStats()
    }

    suspend fun buildDiagnosticReport(): String = withContext(Dispatchers.IO) {
        val currentSettings = container.settingsStore.getCurrent()
        val rulesSummary = rules.value.joinToString("; ") { r ->
            "${r.packageName}(enabled=${r.isEnabled},daily=${r.dailyLimitSec}s,block=${r.sessionBlockSec}s,cool=${r.cooldownSec}s,grace=${r.graceWindowSec}s)"
        }.ifBlank { "none" }
        container.diagnosticLogger.buildExportReport(
            settings = currentSettings,
            rulesSummary = rulesSummary
        )
    }

    suspend fun clearDiagnosticLogs() = withContext(Dispatchers.IO) {
        container.diagnosticLogger.clear()
    }

    fun ensureMonitorRunning() {
        container.syncMonitorServiceAsync()
    }

    fun setLockNowCustomPackages(packages: Set<String>) {
        viewModelScope.launch {
            container.settingsStore.setLockNowCustomPackages(packages)
        }
    }

    fun setStrictMode(enabled: Boolean) {
        viewModelScope.launch {
            if (!enabled && isStrictLockedForEditing()) {
                _statusMessage.value = "Strict Mode cannot be turned off while an app or Lock Now is actively locked."
                return@launch
            }
            container.settingsStore.setStrictMode(enabled)
        }
    }

    fun saveLockProfile(
        profile: LockProfileEntity,
        apps: Set<String>,
        windows: List<ScheduleWindowEntity>
    ) {
        viewModelScope.launch {
            if (isStrictLockedForEditing() && !profile.isEnabled) {
                _statusMessage.value = "Strict Mode prevents disabling profiles during an active lock."
                return@launch
            }
            container.database.lockProfileDao().saveProfileComplete(profile, apps, windows)
            _statusMessage.value = "Saved profile \"${profile.name}\""
        }
    }

    fun toggleProfileEnabled(profileId: Long, enabled: Boolean) {
        viewModelScope.launch {
            if (!enabled && isStrictLockedForEditing()) {
                _statusMessage.value = "Strict Mode prevents disabling profiles while locked."
                return@launch
            }
            container.database.lockProfileDao().setEnabled(profileId, enabled)
        }
    }

    fun deleteProfile(profileId: Long) {
        viewModelScope.launch {
            if (isStrictLockedForEditing()) {
                _statusMessage.value = "Strict Mode prevents deleting profiles while locked."
                return@launch
            }
            container.database.lockProfileDao().deleteProfileComplete(profileId)
        }
    }

    fun updateGlobalDefaults(
        blockSec: Int,
        graceSec: Int,
        cooldownSec: Int,
        dailyPasses: Int,
        emergencyExtSec: Int,
        reminderMode: ReminderMode,
        reminderLeadsSec: List<Int>
    ) {
        viewModelScope.launch {
            container.settingsStore.updateGlobalDefaults(
                blockSec = blockSec,
                graceSec = graceSec,
                cooldownSec = cooldownSec,
                dailyPasses = dailyPasses,
                emergencyExtSec = emergencyExtSec,
                reminderMode = reminderMode,
                reminderLeadsSec = reminderLeadsSec
            )
            _statusMessage.value = "Updated default pacing preferences"
        }
    }

    fun updateDailyResetMinute(minuteOfDay: Int) {
        viewModelScope.launch {
            container.settingsStore.setDailyResetMinute(minuteOfDay)
            refreshScreenTime()
        }
    }

    fun updateWeeklySummary(enabled: Boolean, dayOfWeek: Int, hour: Int, minute: Int) {
        viewModelScope.launch {
            container.settingsStore.setWeeklySummary(enabled, dayOfWeek, hour, minute)
            container.alarmScheduler.scheduleWeeklySummary(enabled, dayOfWeek, hour, minute)
        }
    }

    fun sendTestWeeklySummaryNow() {
        viewModelScope.launch {
            val s = container.settingsStore.getCurrent()
            val report = container.screenTime.getWeeklyReport(
                dailyResetMinute = s.dailyResetMinute,
                excludedPackages = s.excludedScreenTimePackages
            )
            container.reminderManager.postWeeklySummaryNotification(report)
            _statusMessage.value = "Sent weekly screen time summary notification"
        }
    }

    fun setExcludedScreenTimePackages(packages: Set<String>) {
        viewModelScope.launch {
            container.settingsStore.setExcludedScreenTimePackages(packages)
            refreshScreenTime()
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            container.settingsStore.setThemeMode(mode)
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            container.settingsStore.setOnboardingCompleted(true)
        }
    }

    suspend fun exportBackupJson(): String = container.backupManager.exportJson()

    fun importBackupJson(json: String) {
        viewModelScope.launch {
            val res = container.backupManager.importJson(json)
            res.onSuccess { count ->
                _statusMessage.value = "Restored $count items from backup"
                refreshScreenTime()
            }.onFailure { err ->
                _statusMessage.value = "Import failed: ${err.message}"
            }
        }
    }
}
