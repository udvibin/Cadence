package com.cadence.app.data

import com.cadence.app.data.db.AppRuleEntity
import com.cadence.app.data.db.CadenceDatabase
import com.cadence.app.data.db.LockProfileEntity
import com.cadence.app.data.db.ScheduleWindowEntity
import com.cadence.app.data.prefs.CadenceSettingsStore
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.domain.ReminderMode
import com.cadence.app.domain.formatLeadTimesCsv
import com.cadence.app.domain.parseLeadTimesCsv
import org.json.JSONArray
import org.json.JSONObject

/**
 * Zero-dependency JSON export/import using Android's built-in org.json.
 */
class BackupManager(
    private val db: CadenceDatabase,
    private val settingsStore: CadenceSettingsStore
) {
    suspend fun exportJson(): String {
        val settings = settingsStore.getCurrent()
        val rules = db.appRuleDao().getAll()
        val profiles = db.lockProfileDao().getAllWithDetails()
        val perAppWindows = db.scheduleWindowDao().getAllPerApp()

        val root = JSONObject().apply {
            put("version", 1)
            put("exportedAtEpochMs", System.currentTimeMillis())

            put("settings", JSONObject().apply {
                put("strictModeEnabled", settings.strictModeEnabled)
                put("defaultBlockSec", settings.defaultBlockSec)
                put("defaultGraceSec", settings.defaultGraceSec)
                put("defaultCooldownSec", settings.defaultCooldownSec)
                put("defaultDailyPasses", settings.defaultDailyPasses)
                put("defaultEmergencyExtensionSec", settings.defaultEmergencyExtensionSec)
                put("defaultReminderMode", settings.defaultReminderMode.name)
                put("defaultReminderLeadTimesCsv", formatLeadTimesCsv(settings.defaultReminderLeadTimesSec))
                put("dailyResetMinute", settings.dailyResetMinute)
                put("weeklySummaryEnabled", settings.weeklySummaryEnabled)
                put("weeklySummaryDayOfWeek", settings.weeklySummaryDayOfWeek)
                put("weeklySummaryHour", settings.weeklySummaryHour)
                put("weeklySummaryMinute", settings.weeklySummaryMinute)
                put("excludedScreenTimePackages", JSONArray(settings.excludedScreenTimePackages.toList()))
                put("lockNowAllowlistMode", settings.lockNowAllowlistMode)
                put("lockNowCustomPackages", JSONArray(settings.lockNowCustomPackages.toList()))
                put("lockNowAllowedPackages", JSONArray(settings.lockNowAllowedPackages.toList()))
                put("focusDefaultDurationMin", settings.focusDefaultDurationMin)
                put("mindfulPauseEnabled", settings.mindfulPauseEnabled)
                put("mindfulPauseThreshold", settings.mindfulPauseThreshold)
                put("mindfulPauseDurationSec", settings.mindfulPauseDurationSec)
            })

            put("rules", JSONArray().apply {
                for (r in rules) {
                    put(JSONObject().apply {
                        put("packageName", r.packageName)
                        put("isEnabled", r.isEnabled)
                        put("dailyLimitSec", r.dailyLimitSec ?: JSONObject.NULL)
                        put("sessionBlockSec", r.sessionBlockSec ?: JSONObject.NULL)
                        put("graceWindowSec", r.graceWindowSec)
                        put("cooldownSec", r.cooldownSec)
                        put("reminderMode", r.reminderMode)
                        put("reminderLeadTimesCsv", r.reminderLeadTimesCsv)
                        put("customEmergencyPasses", r.customEmergencyPasses ?: JSONObject.NULL)
                        put("pinToWidget", r.pinToWidget)
                    })
                }
            })

            put("profiles", JSONArray().apply {
                for (p in profiles) {
                    put(JSONObject().apply {
                        put("name", p.profile.name)
                        put("isEnabled", p.profile.isEnabled)
                        put("iconKey", p.profile.iconKey)
                        put("apps", JSONArray(p.apps.map { it.packageName }))
                        put("windows", JSONArray().apply {
                            for (w in p.windows) {
                                put(JSONObject().apply {
                                    put("label", w.label)
                                    put("daysBitmask", w.daysBitmask)
                                    put("startMinuteOfDay", w.startMinuteOfDay)
                                    put("endMinuteOfDay", w.endMinuteOfDay)
                                    put("isEnabled", w.isEnabled)
                                })
                            }
                        })
                    })
                }
            })

            put("perAppSchedules", JSONArray().apply {
                for (w in perAppWindows) {
                    put(JSONObject().apply {
                        put("packageName", w.packageName)
                        put("label", w.label)
                        put("daysBitmask", w.daysBitmask)
                        put("startMinuteOfDay", w.startMinuteOfDay)
                        put("endMinuteOfDay", w.endMinuteOfDay)
                        put("isEnabled", w.isEnabled)
                    })
                }
            })
        }
        return root.toString(2)
    }

    suspend fun importJson(jsonString: String): Result<Int> = runCatching {
        val root = JSONObject(jsonString)

        root.optJSONObject("settings")?.let { s ->
            val current = settingsStore.getCurrent()
            val excluded = buildSet {
                val arr = s.optJSONArray("excludedScreenTimePackages")
                if (arr != null) for (i in 0 until arr.length()) add(arr.getString(i))
            }
            val lockNowCustom = buildSet {
                val arr = s.optJSONArray("lockNowCustomPackages")
                if (arr != null) for (i in 0 until arr.length()) add(arr.getString(i))
            }
            val lockNowAllowed = buildSet {
                val arr = s.optJSONArray("lockNowAllowedPackages")
                if (arr != null) for (i in 0 until arr.length()) add(arr.getString(i))
            }
            settingsStore.applyImportedSettings(
                current.copy(
                    strictModeEnabled = s.optBoolean("strictModeEnabled", current.strictModeEnabled),
                    defaultBlockSec = s.optInt("defaultBlockSec", current.defaultBlockSec),
                    defaultGraceSec = s.optInt("defaultGraceSec", current.defaultGraceSec),
                    defaultCooldownSec = s.optInt("defaultCooldownSec", current.defaultCooldownSec),
                    defaultDailyPasses = s.optInt("defaultDailyPasses", current.defaultDailyPasses),
                    defaultEmergencyExtensionSec = s.optInt("defaultEmergencyExtensionSec", current.defaultEmergencyExtensionSec),
                    defaultReminderMode = ReminderMode.fromName(s.optString("defaultReminderMode")),
                    defaultReminderLeadTimesSec = parseLeadTimesCsv(s.optString("defaultReminderLeadTimesCsv", "60,15")),
                    dailyResetMinute = s.optInt("dailyResetMinute", current.dailyResetMinute),
                    weeklySummaryEnabled = s.optBoolean("weeklySummaryEnabled", current.weeklySummaryEnabled),
                    weeklySummaryDayOfWeek = s.optInt("weeklySummaryDayOfWeek", current.weeklySummaryDayOfWeek),
                    weeklySummaryHour = s.optInt("weeklySummaryHour", current.weeklySummaryHour),
                    weeklySummaryMinute = s.optInt("weeklySummaryMinute", current.weeklySummaryMinute),
                    excludedScreenTimePackages = excluded,
                    lockNowAllowlistMode = s.optBoolean("lockNowAllowlistMode", current.lockNowAllowlistMode),
                    lockNowCustomPackages = lockNowCustom,
                    lockNowAllowedPackages = lockNowAllowed,
                    focusDefaultDurationMin = s.optInt("focusDefaultDurationMin", current.focusDefaultDurationMin),
                    mindfulPauseEnabled = s.optBoolean("mindfulPauseEnabled", current.mindfulPauseEnabled),
                    mindfulPauseThreshold = s.optInt("mindfulPauseThreshold", current.mindfulPauseThreshold),
                    mindfulPauseDurationSec = s.optInt("mindfulPauseDurationSec", current.mindfulPauseDurationSec)
                )
            )
        }

        var importedCount = 0

        root.optJSONArray("rules")?.let { arr ->
            val rules = ArrayList<AppRuleEntity>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                rules.add(
                    AppRuleEntity(
                        packageName = o.getString("packageName"),
                        isEnabled = o.optBoolean("isEnabled", true),
                        dailyLimitSec = if (o.isNull("dailyLimitSec")) null else o.optInt("dailyLimitSec"),
                        sessionBlockSec = if (o.isNull("sessionBlockSec")) null else o.optInt("sessionBlockSec"),
                        graceWindowSec = o.optInt("graceWindowSec", 15),
                        cooldownSec = o.optInt("cooldownSec", 900),
                        reminderMode = o.optString("reminderMode", ReminderMode.NOTIFICATION_AND_HAPTIC.name),
                        reminderLeadTimesCsv = o.optString("reminderLeadTimesCsv", "60,15"),
                        customEmergencyPasses = if (o.isNull("customEmergencyPasses")) null else o.optInt("customEmergencyPasses"),
                        pinToWidget = o.optBoolean("pinToWidget", false)
                    )
                )
            }
            db.appRuleDao().clearAll()
            db.appRuleDao().upsertAll(rules)
            importedCount += rules.size
        }

        root.optJSONArray("profiles")?.let { arr ->
            db.lockProfileDao().clearAllCrossRefs()
            db.lockProfileDao().clearAllProfiles()
            db.scheduleWindowDao().clearAll()
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                val apps = buildSet {
                    val appsArr = p.optJSONArray("apps")
                    if (appsArr != null) for (j in 0 until appsArr.length()) add(appsArr.getString(j))
                }
                val windows = ArrayList<ScheduleWindowEntity>()
                val winArr = p.optJSONArray("windows")
                if (winArr != null) {
                    for (j in 0 until winArr.length()) {
                        val w = winArr.getJSONObject(j)
                        windows.add(
                            ScheduleWindowEntity(
                                label = w.optString("label", ""),
                                daysBitmask = w.optInt("daysBitmask", 127),
                                startMinuteOfDay = w.optInt("startMinuteOfDay", 23 * 60),
                                endMinuteOfDay = w.optInt("endMinuteOfDay", 7 * 60),
                                isEnabled = w.optBoolean("isEnabled", true)
                            )
                        )
                    }
                }
                db.lockProfileDao().saveProfileComplete(
                    profile = LockProfileEntity(
                        name = p.getString("name"),
                        isEnabled = p.optBoolean("isEnabled", true),
                        iconKey = p.optString("iconKey", "night")
                    ),
                    packageNames = apps,
                    windows = windows
                )
                importedCount++
            }
        }

        root.optJSONArray("perAppSchedules")?.let { arr ->
            for (i in 0 until arr.length()) {
                val w = arr.getJSONObject(i)
                val pkg = w.optString("packageName").takeIf { it.isNotBlank() } ?: continue
                db.scheduleWindowDao().upsert(
                    ScheduleWindowEntity(
                        packageName = pkg,
                        label = w.optString("label", ""),
                        daysBitmask = w.optInt("daysBitmask", 127),
                        startMinuteOfDay = w.optInt("startMinuteOfDay", 23 * 60),
                        endMinuteOfDay = w.optInt("endMinuteOfDay", 7 * 60),
                        isEnabled = w.optBoolean("isEnabled", true)
                    )
                )
            }
        }

        importedCount
    }
}
