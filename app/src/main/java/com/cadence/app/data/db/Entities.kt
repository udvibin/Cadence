package com.cadence.app.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "app_rules")
data class AppRuleEntity(
    @PrimaryKey val packageName: String,
    val isEnabled: Boolean = true,
    val dailyLimitSec: Int? = null,        // e.g. 2700 (45m), null = no daily cap
    val sessionBlockSec: Int? = 300,       // e.g. 300 (5m), null = no session block
    val graceWindowSec: Int = 15,          // e.g. 15s
    val cooldownSec: Int = 900,            // e.g. 900 (15m), 0 = no cooldown
    val reminderMode: String = "NOTIFICATION_AND_HAPTIC",
    val reminderLeadTimesCsv: String = "60,15",
    val customEmergencyPasses: Int? = null, // null = inherit global default
    val pinToWidget: Boolean = false
)

@Entity(tableName = "lock_profiles")
data class LockProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val isEnabled: Boolean = true,
    val iconKey: String = "night"
)

@Entity(
    tableName = "profile_app_cross_ref",
    primaryKeys = ["profileId", "packageName"],
    indices = [Index("packageName")]
)
data class ProfileAppCrossRef(
    val profileId: Long,
    val packageName: String
)

/**
 * Either belongs to a reusable LockProfile (profileId != null)
 * OR belongs directly to a single app as a per-app schedule (packageName != null).
 *
 * daysBitmask: bit 0 = Monday .. bit 6 = Sunday (0b1111111 = 127 = every day).
 * startMinuteOfDay & endMinuteOfDay: 0..1439. If endMinuteOfDay <= startMinuteOfDay, spans overnight.
 */
@Entity(
    tableName = "schedule_windows",
    indices = [Index("profileId"), Index("packageName")]
)
data class ScheduleWindowEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val profileId: Long? = null,
    val packageName: String? = null,
    val label: String = "",
    val daysBitmask: Int = 127,
    val startMinuteOfDay: Int = 23 * 60,
    val endMinuteOfDay: Int = 7 * 60,
    val isEnabled: Boolean = true
)

@Entity(
    tableName = "daily_usage",
    primaryKeys = ["dateKey", "packageName"]
)
data class DailyUsageEntity(
    val dateKey: String, // YYYY-MM-DD based on dailyResetMinute
    val packageName: String,
    val totalForegroundSec: Int = 0,
    val blocksCompleted: Int = 0,
    val emergencyPassesUsed: Int = 0,
    val openCount: Int = 0,
    val bonusDailyLimitSec: Int = 0
)

@Entity(tableName = "app_runtime_state")
data class AppRuntimeStateEntity(
    @PrimaryKey val packageName: String,
    val activeBlockElapsedSec: Int = 0,
    val lastBackgroundEpochMs: Long = 0L,
    val cooldownUntilEpochMs: Long = 0L,
    val emergencyUnlockUntilEpochMs: Long = 0L
)

data class LockProfileWithDetails(
    @Embedded val profile: LockProfileEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "profileId"
    )
    val windows: List<ScheduleWindowEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "profileId"
    )
    val apps: List<ProfileAppCrossRef>
)
