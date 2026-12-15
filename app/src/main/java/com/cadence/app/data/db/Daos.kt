package com.cadence.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AppRuleDao {
    @Query("SELECT * FROM app_rules ORDER BY packageName ASC")
    fun observeAll(): Flow<List<AppRuleEntity>>

    @Query("SELECT * FROM app_rules")
    suspend fun getAll(): List<AppRuleEntity>

    @Query("SELECT * FROM app_rules WHERE packageName = :packageName")
    suspend fun getByPackage(packageName: String): AppRuleEntity?

    @Query("SELECT * FROM app_rules WHERE packageName = :packageName")
    fun observeByPackage(packageName: String): Flow<AppRuleEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: AppRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rules: List<AppRuleEntity>)

    @Query("DELETE FROM app_rules WHERE packageName = :packageName")
    suspend fun deleteByPackage(packageName: String)

    @Query("DELETE FROM app_rules")
    suspend fun clearAll()
}

@Dao
interface LockProfileDao {
    @Transaction
    @Query("SELECT * FROM lock_profiles ORDER BY id ASC")
    fun observeAllWithDetails(): Flow<List<LockProfileWithDetails>>

    @Transaction
    @Query("SELECT * FROM lock_profiles ORDER BY id ASC")
    suspend fun getAllWithDetails(): List<LockProfileWithDetails>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: LockProfileEntity): Long

    @Query("UPDATE lock_profiles SET isEnabled = :enabled WHERE id = :profileId")
    suspend fun setEnabled(profileId: Long, enabled: Boolean)

    @Query("DELETE FROM lock_profiles WHERE id = :profileId")
    suspend fun deleteProfile(profileId: Long)

    @Query("DELETE FROM profile_app_cross_ref WHERE profileId = :profileId")
    suspend fun clearAppsForProfile(profileId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfileApps(refs: List<ProfileAppCrossRef>)

    @Query("DELETE FROM schedule_windows WHERE profileId = :profileId")
    suspend fun clearWindowsForProfile(profileId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWindows(windows: List<ScheduleWindowEntity>)

    @Transaction
    suspend fun saveProfileComplete(
        profile: LockProfileEntity,
        packageNames: Set<String>,
        windows: List<ScheduleWindowEntity>
    ): Long {
        val profileId = upsertProfile(profile)
        clearAppsForProfile(profileId)
        if (packageNames.isNotEmpty()) {
            insertProfileApps(packageNames.map { ProfileAppCrossRef(profileId, it) })
        }
        clearWindowsForProfile(profileId)
        if (windows.isNotEmpty()) {
            insertWindows(windows.map { it.copy(id = 0L, profileId = profileId, packageName = null) })
        }
        return profileId
    }

    @Transaction
    suspend fun deleteProfileComplete(profileId: Long) {
        clearAppsForProfile(profileId)
        clearWindowsForProfile(profileId)
        deleteProfile(profileId)
    }

    @Query("DELETE FROM profile_app_cross_ref")
    suspend fun clearAllCrossRefs()

    @Query("DELETE FROM lock_profiles")
    suspend fun clearAllProfiles()
}

@Dao
interface ScheduleWindowDao {
    @Query("SELECT * FROM schedule_windows WHERE packageName = :packageName ORDER BY startMinuteOfDay ASC")
    fun observeForPackage(packageName: String): Flow<List<ScheduleWindowEntity>>

    @Query("SELECT * FROM schedule_windows WHERE packageName IS NOT NULL")
    fun observeAllPerApp(): Flow<List<ScheduleWindowEntity>>

    @Query("SELECT * FROM schedule_windows WHERE packageName IS NOT NULL")
    suspend fun getAllPerApp(): List<ScheduleWindowEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(window: ScheduleWindowEntity): Long

    @Delete
    suspend fun delete(window: ScheduleWindowEntity)

    @Query("DELETE FROM schedule_windows WHERE packageName = :packageName")
    suspend fun clearForPackage(packageName: String)

    @Query("DELETE FROM schedule_windows")
    suspend fun clearAll()
}

@Dao
interface DailyUsageDao {
    @Query("SELECT * FROM daily_usage WHERE dateKey = :dateKey")
    fun observeForDate(dateKey: String): Flow<List<DailyUsageEntity>>

    @Query("SELECT * FROM daily_usage WHERE dateKey = :dateKey")
    suspend fun getForDate(dateKey: String): List<DailyUsageEntity>

    @Query("SELECT * FROM daily_usage WHERE dateKey = :dateKey AND packageName = :packageName")
    suspend fun get(dateKey: String, packageName: String): DailyUsageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DailyUsageEntity)

    @Query("SELECT COALESCE(SUM(blocksCompleted), 0) FROM daily_usage WHERE dateKey >= :sinceDateKey")
    suspend fun getTotalBlocksCompletedSince(sinceDateKey: String): Int

    @Query("DELETE FROM daily_usage WHERE dateKey < :olderThanDateKey")
    suspend fun pruneOlderThan(olderThanDateKey: String)
}

@Dao
interface RuntimeStateDao {
    @Query("SELECT * FROM app_runtime_state")
    fun observeAll(): Flow<List<AppRuntimeStateEntity>>

    @Query("SELECT * FROM app_runtime_state")
    suspend fun getAll(): List<AppRuntimeStateEntity>

    @Query("SELECT * FROM app_runtime_state WHERE packageName = :packageName")
    suspend fun get(packageName: String): AppRuntimeStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: AppRuntimeStateEntity)

    @Query("DELETE FROM app_runtime_state WHERE packageName = :packageName")
    suspend fun delete(packageName: String)
}
