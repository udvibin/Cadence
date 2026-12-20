package com.cadence.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cadence.app.domain.AppThemeMode
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.domain.ReminderMode
import com.cadence.app.domain.formatLeadTimesCsv
import com.cadence.app.domain.parseLeadTimesCsv
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.cadenceDataStore: DataStore<Preferences> by preferencesDataStore(name = "cadence_settings")

class CadenceSettingsStore(private val context: Context) {

    private object Keys {
        val LOCK_NOW_ACTIVE = booleanPreferencesKey("lock_now_active")
        val LOCK_NOW_UNTIL_MS = longPreferencesKey("lock_now_until_ms")
        val LOCK_NOW_STARTED_MS = longPreferencesKey("lock_now_started_ms")
        val FOCUS_DEFAULT_DURATION_MIN = intPreferencesKey("focus_default_duration_min")
        val LOCK_NOW_ALLOWLIST_MODE = booleanPreferencesKey("lock_now_allowlist_mode")
        val LOCK_NOW_CUSTOM_PKGS = stringSetPreferencesKey("lock_now_custom_pkgs")
        val LOCK_NOW_ALLOWED_PKGS = stringSetPreferencesKey("lock_now_allowed_pkgs")
        val MINDFUL_PAUSE_ENABLED = booleanPreferencesKey("mindful_pause_enabled")
        val MINDFUL_PAUSE_THRESHOLD = intPreferencesKey("mindful_pause_threshold")
        val MINDFUL_PAUSE_DURATION_SEC = intPreferencesKey("mindful_pause_duration_sec")
        val STRICT_MODE = booleanPreferencesKey("strict_mode")
        val DEFAULT_BLOCK_SEC = intPreferencesKey("default_block_sec")
        val DEFAULT_GRACE_SEC = intPreferencesKey("default_grace_sec")
        val DEFAULT_COOLDOWN_SEC = intPreferencesKey("default_cooldown_sec")
        val DEFAULT_DAILY_PASSES = intPreferencesKey("default_daily_passes")
        val DEFAULT_EMERGENCY_EXT_SEC = intPreferencesKey("default_emergency_ext_sec")
        val DEFAULT_REMINDER_MODE = stringPreferencesKey("default_reminder_mode")
        val DEFAULT_REMINDER_LEADS = stringPreferencesKey("default_reminder_leads")
        val DAILY_RESET_MINUTE = intPreferencesKey("daily_reset_minute")
        val WEEKLY_SUMMARY_ENABLED = booleanPreferencesKey("weekly_summary_enabled")
        val WEEKLY_SUMMARY_DOW = intPreferencesKey("weekly_summary_dow")
        val WEEKLY_SUMMARY_HOUR = intPreferencesKey("weekly_summary_hour")
        val WEEKLY_SUMMARY_MIN = intPreferencesKey("weekly_summary_min")
        val EXCLUDED_SCREEN_TIME_PKGS = stringSetPreferencesKey("excluded_screen_time_pkgs")
        val PINNED_WIDGET_PKGS = stringPreferencesKey("pinned_widget_pkgs")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val SHOW_TIMER_BANNER = booleanPreferencesKey("show_timer_banner")
        val DIAGNOSTIC_MODE_ENABLED = booleanPreferencesKey("diagnostic_mode_enabled")
    }

    val settingsFlow: Flow<GlobalSettings> = context.cadenceDataStore.data.map { prefs ->
        val lockUntilRaw = prefs[Keys.LOCK_NOW_UNTIL_MS] ?: 0L
        val lockStartedRaw = prefs[Keys.LOCK_NOW_STARTED_MS] ?: 0L
        GlobalSettings(
            lockNowActive = prefs[Keys.LOCK_NOW_ACTIVE] ?: false,
            lockNowUntilEpochMs = lockUntilRaw.takeIf { it > 0L },
            lockNowStartedAtEpochMs = lockStartedRaw.takeIf { it > 0L },
            focusDefaultDurationMin = prefs[Keys.FOCUS_DEFAULT_DURATION_MIN] ?: 25,
            lockNowAllowlistMode = prefs[Keys.LOCK_NOW_ALLOWLIST_MODE] ?: false,
            lockNowCustomPackages = prefs[Keys.LOCK_NOW_CUSTOM_PKGS] ?: emptySet(),
            lockNowAllowedPackages = prefs[Keys.LOCK_NOW_ALLOWED_PKGS] ?: emptySet(),
            mindfulPauseEnabled = prefs[Keys.MINDFUL_PAUSE_ENABLED] ?: true,
            mindfulPauseThreshold = prefs[Keys.MINDFUL_PAUSE_THRESHOLD] ?: 20,
            mindfulPauseDurationSec = prefs[Keys.MINDFUL_PAUSE_DURATION_SEC] ?: 5,
            strictModeEnabled = prefs[Keys.STRICT_MODE] ?: false,
            defaultBlockSec = prefs[Keys.DEFAULT_BLOCK_SEC] ?: (5 * 60),
            defaultGraceSec = prefs[Keys.DEFAULT_GRACE_SEC] ?: 15,
            defaultCooldownSec = prefs[Keys.DEFAULT_COOLDOWN_SEC] ?: (15 * 60),
            defaultDailyPasses = prefs[Keys.DEFAULT_DAILY_PASSES] ?: 2,
            defaultEmergencyExtensionSec = prefs[Keys.DEFAULT_EMERGENCY_EXT_SEC] ?: (3 * 60),
            defaultReminderMode = ReminderMode.fromName(prefs[Keys.DEFAULT_REMINDER_MODE]),
            defaultReminderLeadTimesSec = parseLeadTimesCsv(
                prefs[Keys.DEFAULT_REMINDER_LEADS] ?: "60,15"
            ),
            dailyResetMinute = prefs[Keys.DAILY_RESET_MINUTE] ?: 0,
            weeklySummaryEnabled = prefs[Keys.WEEKLY_SUMMARY_ENABLED] ?: true,
            weeklySummaryDayOfWeek = prefs[Keys.WEEKLY_SUMMARY_DOW] ?: 7,
            weeklySummaryHour = prefs[Keys.WEEKLY_SUMMARY_HOUR] ?: 20,
            weeklySummaryMinute = prefs[Keys.WEEKLY_SUMMARY_MIN] ?: 0,
            excludedScreenTimePackages = prefs[Keys.EXCLUDED_SCREEN_TIME_PKGS] ?: emptySet(),
            pinnedWidgetPackages = (prefs[Keys.PINNED_WIDGET_PKGS] ?: "")
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() },
            themeMode = AppThemeMode.fromName(prefs[Keys.THEME_MODE]),
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            showTimerBanner = prefs[Keys.SHOW_TIMER_BANNER] ?: true,
            diagnosticModeEnabled = prefs[Keys.DIAGNOSTIC_MODE_ENABLED] ?: false
        )
    }

    suspend fun getCurrent(): GlobalSettings = settingsFlow.first()

    suspend fun setLockNow(
        active: Boolean,
        untilEpochMs: Long? = null,
        startedAtEpochMs: Long? = null
    ) {
        context.cadenceDataStore.edit { prefs ->
            prefs[Keys.LOCK_NOW_ACTIVE] = active
            prefs[Keys.LOCK_NOW_UNTIL_MS] = if (active) (untilEpochMs ?: 0L) else 0L
            prefs[Keys.LOCK_NOW_STARTED_MS] = if (active) (startedAtEpochMs ?: System.currentTimeMillis()) else 0L
        }
    }

    suspend fun setLockNowCustomPackages(packages: Set<String>) {
        context.cadenceDataStore.edit { it[Keys.LOCK_NOW_CUSTOM_PKGS] = packages }
    }

    suspend fun setFocusConfig(
        allowlistMode: Boolean,
        blockedPackages: Set<String>,
        allowedPackages: Set<String>,
        defaultDurationMin: Int
    ) {
        context.cadenceDataStore.edit { prefs ->
            prefs[Keys.LOCK_NOW_ALLOWLIST_MODE] = allowlistMode
            prefs[Keys.LOCK_NOW_CUSTOM_PKGS] = blockedPackages
            prefs[Keys.LOCK_NOW_ALLOWED_PKGS] = allowedPackages
            prefs[Keys.FOCUS_DEFAULT_DURATION_MIN] = defaultDurationMin.coerceIn(0, 8 * 60)
        }
    }

    suspend fun setMindfulPause(enabled: Boolean, threshold: Int = 10, durationSec: Int = 5) {
        context.cadenceDataStore.edit { prefs ->
            prefs[Keys.MINDFUL_PAUSE_ENABLED] = enabled
            prefs[Keys.MINDFUL_PAUSE_THRESHOLD] = threshold.coerceIn(1, 100)
            prefs[Keys.MINDFUL_PAUSE_DURATION_SEC] = durationSec.coerceIn(3, 10)
        }
    }

    suspend fun setStrictMode(enabled: Boolean) {
        context.cadenceDataStore.edit { it[Keys.STRICT_MODE] = enabled }
    }

    suspend fun updateGlobalDefaults(
        blockSec: Int,
        graceSec: Int,
        cooldownSec: Int,
        dailyPasses: Int,
        emergencyExtSec: Int,
        reminderMode: ReminderMode,
        reminderLeadsSec: List<Int>
    ) {
        context.cadenceDataStore.edit { prefs ->
            prefs[Keys.DEFAULT_BLOCK_SEC] = blockSec.coerceAtLeast(30)
            prefs[Keys.DEFAULT_GRACE_SEC] = graceSec.coerceIn(0, 300)
            prefs[Keys.DEFAULT_COOLDOWN_SEC] = cooldownSec.coerceAtLeast(0)
            prefs[Keys.DEFAULT_DAILY_PASSES] = dailyPasses.coerceIn(0, 20)
            prefs[Keys.DEFAULT_EMERGENCY_EXT_SEC] = emergencyExtSec.coerceIn(30, 1800)
            prefs[Keys.DEFAULT_REMINDER_MODE] = reminderMode.name
            prefs[Keys.DEFAULT_REMINDER_LEADS] = formatLeadTimesCsv(reminderLeadsSec)
        }
    }

    suspend fun setDailyResetMinute(minuteOfDay: Int) {
        context.cadenceDataStore.edit { it[Keys.DAILY_RESET_MINUTE] = minuteOfDay.coerceIn(0, 1439) }
    }

    suspend fun setWeeklySummary(enabled: Boolean, dayOfWeek: Int, hour: Int, minute: Int) {
        context.cadenceDataStore.edit { prefs ->
            prefs[Keys.WEEKLY_SUMMARY_ENABLED] = enabled
            prefs[Keys.WEEKLY_SUMMARY_DOW] = dayOfWeek.coerceIn(1, 7)
            prefs[Keys.WEEKLY_SUMMARY_HOUR] = hour.coerceIn(0, 23)
            prefs[Keys.WEEKLY_SUMMARY_MIN] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setExcludedScreenTimePackages(packages: Set<String>) {
        context.cadenceDataStore.edit { it[Keys.EXCLUDED_SCREEN_TIME_PKGS] = packages }
    }

    suspend fun setPinnedWidgetPackages(packages: List<String>) {
        context.cadenceDataStore.edit {
            it[Keys.PINNED_WIDGET_PKGS] = packages.distinct().joinToString(",")
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.cadenceDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.cadenceDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setShowTimerBanner(enabled: Boolean) {
        context.cadenceDataStore.edit { it[Keys.SHOW_TIMER_BANNER] = enabled }
    }

    suspend fun setDiagnosticModeEnabled(enabled: Boolean) {
        context.cadenceDataStore.edit { it[Keys.DIAGNOSTIC_MODE_ENABLED] = enabled }
    }

    suspend fun applyImportedSettings(settings: GlobalSettings) {
        context.cadenceDataStore.edit { prefs ->
            prefs[Keys.LOCK_NOW_ALLOWLIST_MODE] = settings.lockNowAllowlistMode
            prefs[Keys.LOCK_NOW_CUSTOM_PKGS] = settings.lockNowCustomPackages
            prefs[Keys.LOCK_NOW_ALLOWED_PKGS] = settings.lockNowAllowedPackages
            prefs[Keys.FOCUS_DEFAULT_DURATION_MIN] = settings.focusDefaultDurationMin
            prefs[Keys.MINDFUL_PAUSE_ENABLED] = settings.mindfulPauseEnabled
            prefs[Keys.MINDFUL_PAUSE_THRESHOLD] = settings.mindfulPauseThreshold
            prefs[Keys.MINDFUL_PAUSE_DURATION_SEC] = settings.mindfulPauseDurationSec
            prefs[Keys.STRICT_MODE] = settings.strictModeEnabled
            prefs[Keys.DEFAULT_BLOCK_SEC] = settings.defaultBlockSec
            prefs[Keys.DEFAULT_GRACE_SEC] = settings.defaultGraceSec
            prefs[Keys.DEFAULT_COOLDOWN_SEC] = settings.defaultCooldownSec
            prefs[Keys.DEFAULT_DAILY_PASSES] = settings.defaultDailyPasses
            prefs[Keys.DEFAULT_EMERGENCY_EXT_SEC] = settings.defaultEmergencyExtensionSec
            prefs[Keys.DEFAULT_REMINDER_MODE] = settings.defaultReminderMode.name
            prefs[Keys.DEFAULT_REMINDER_LEADS] = formatLeadTimesCsv(settings.defaultReminderLeadTimesSec)
            prefs[Keys.DAILY_RESET_MINUTE] = settings.dailyResetMinute
            prefs[Keys.WEEKLY_SUMMARY_ENABLED] = settings.weeklySummaryEnabled
            prefs[Keys.WEEKLY_SUMMARY_DOW] = settings.weeklySummaryDayOfWeek
            prefs[Keys.WEEKLY_SUMMARY_HOUR] = settings.weeklySummaryHour
            prefs[Keys.WEEKLY_SUMMARY_MIN] = settings.weeklySummaryMinute
            prefs[Keys.EXCLUDED_SCREEN_TIME_PKGS] = settings.excludedScreenTimePackages
            prefs[Keys.SHOW_TIMER_BANNER] = settings.showTimerBanner
            prefs[Keys.DIAGNOSTIC_MODE_ENABLED] = settings.diagnosticModeEnabled
        }
    }
}
