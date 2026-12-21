package com.cadence.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AppRuleEntity::class,
        LockProfileEntity::class,
        ProfileAppCrossRef::class,
        ScheduleWindowEntity::class,
        DailyUsageEntity::class,
        AppRuntimeStateEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class CadenceDatabase : RoomDatabase() {
    abstract fun appRuleDao(): AppRuleDao
    abstract fun lockProfileDao(): LockProfileDao
    abstract fun scheduleWindowDao(): ScheduleWindowDao
    abstract fun dailyUsageDao(): DailyUsageDao
    abstract fun runtimeStateDao(): RuntimeStateDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE daily_usage ADD COLUMN openCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE daily_usage ADD COLUMN bonusDailyLimitSec INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun build(context: Context): CadenceDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                CadenceDatabase::class.java,
                "cadence.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
