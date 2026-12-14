package com.cadence.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AppRuleEntity::class,
        LockProfileEntity::class,
        ProfileAppCrossRef::class,
        ScheduleWindowEntity::class,
        DailyUsageEntity::class,
        AppRuntimeStateEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CadenceDatabase : RoomDatabase() {
    abstract fun appRuleDao(): AppRuleDao
    abstract fun lockProfileDao(): LockProfileDao
    abstract fun scheduleWindowDao(): ScheduleWindowDao
    abstract fun dailyUsageDao(): DailyUsageDao
    abstract fun runtimeStateDao(): RuntimeStateDao

    companion object {
        fun build(context: Context): CadenceDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                CadenceDatabase::class.java,
                "cadence.db"
            ).build()
    }
}
