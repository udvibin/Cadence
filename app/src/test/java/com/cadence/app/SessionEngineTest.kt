package com.cadence.app

import com.cadence.app.data.db.AppRuleEntity
import com.cadence.app.data.db.AppRuntimeStateEntity
import com.cadence.app.data.db.DailyUsageEntity
import com.cadence.app.domain.AppLockStatus
import com.cadence.app.domain.EngineCallback
import com.cadence.app.domain.EngineClock
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.domain.LockReason
import com.cadence.app.domain.ReminderMode
import com.cadence.app.domain.SessionEngine
import com.cadence.app.domain.TimerScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class SessionEngineTest {

    private class FakeClock(
        var elapsedMs: Long = 10_000L,
        var epochMs: Long = ZonedDateTime.of(2026, 12, 14, 14, 0, 0, 0, ZoneId.of("UTC"))
            .toInstant().toEpochMilli()
    ) : EngineClock {
        override fun elapsedRealtimeMs(): Long = elapsedMs
        override fun epochMs(): Long = epochMs
        override fun zoneId(): ZoneId = ZoneId.of("UTC")

        fun advanceSec(sec: Int) {
            elapsedMs += sec * 1000L
            epochMs += sec * 1000L
        }
    }

    private class FakeScheduler : TimerScheduler {
        var scheduledDelayMs: Long? = null
        var task: (() -> Unit)? = null
        var scheduleCalls: Int = 0

        override fun schedule(delayMs: Long, task: () -> Unit) {
            scheduleCalls++
            this.scheduledDelayMs = delayMs
            this.task = task
        }

        override fun cancel() {
            scheduledDelayMs = null
            task = null
        }

        fun fire(clock: FakeClock) {
            val delay = scheduledDelayMs ?: error("No task scheduled")
            val t = task ?: error("No task scheduled")
            scheduledDelayMs = null
            task = null
            clock.elapsedMs += delay
            clock.epochMs += delay
            t.invoke()
        }
    }

    private class RecordingCallback : EngineCallback {
        val locks = mutableListOf<Pair<String, AppLockStatus>>()
        val reminders = mutableListOf<Triple<String, Int, Boolean>>()
        val clearedReminders = mutableListOf<String>()
        val persistedUsage = mutableListOf<DailyUsageEntity>()
        val persistedRuntime = mutableListOf<AppRuntimeStateEntity>()

        override fun onEnforceLock(packageName: String, status: AppLockStatus) {
            locks.add(packageName to status)
        }

        override fun onTriggerReminder(
            packageName: String,
            remainingSec: Int,
            isDailyLimit: Boolean,
            mode: ReminderMode,
            isFinalWarning: Boolean
        ) {
            reminders.add(Triple(packageName, remainingSec, isFinalWarning))
        }

        override fun onClearReminder(packageName: String) {
            clearedReminders.add(packageName)
        }
        override fun onPersistUsage(entity: DailyUsageEntity) { persistedUsage.add(entity) }
        override fun onPersistRuntime(entity: AppRuntimeStateEntity) { persistedRuntime.add(entity) }
        override fun onLockNowAutoExpired() {}
        override fun onStateChanged() {}
    }

    @Test
    fun graceWindowResumesSameBlockWithinWindowAndResetsAfterWindow() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.hydrate(
            settings = GlobalSettings(),
            rules = listOf(
                AppRuleEntity(
                    packageName = ig,
                    dailyLimitSec = 45 * 60,
                    sessionBlockSec = 300, // 5m block
                    graceWindowSec = 15,
                    cooldownSec = 900,
                    reminderLeadTimesCsv = ""
                )
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        // Open IG for 120s
        engine.onForegroundAppChanged(ig)
        assertEquals(300_000L, scheduler.scheduledDelayMs)
        clock.advanceSec(120)

        // Leave IG for 10s (within 15s grace window)
        engine.onForegroundAppChanged("com.android.launcher")
        assertEquals(120, engine.getDailyUsage(ig).totalForegroundSec)
        assertEquals(null, scheduler.scheduledDelayMs) // Zero timers when backgrounded!
        clock.advanceSec(10)

        // Return to IG -> should continue the same 5m block with 180s left!
        engine.onForegroundAppChanged(ig)
        assertEquals(180_000L, scheduler.scheduledDelayMs)

        // Use 60s more (total 180s today), then leave for 20s (> 15s grace window)
        clock.advanceSec(60)
        engine.onScreenOff()
        assertEquals(180, engine.getDailyUsage(ig).totalForegroundSec)
        clock.advanceSec(20)

        // Return to IG -> block resets to fresh 300s, while daily total stays 180s!
        engine.onForegroundAppChanged(ig)
        assertEquals(300_000L, scheduler.scheduledDelayMs)
        assertEquals(180, engine.getDailyUsage(ig).totalForegroundSec)
    }

    @Test
    fun remindersFireAtExactLeadTimesAndBlockTriggersCooldown() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.hydrate(
            settings = GlobalSettings(),
            rules = listOf(
                AppRuleEntity(
                    packageName = ig,
                    dailyLimitSec = 45 * 60,
                    sessionBlockSec = 300, // 5m
                    graceWindowSec = 15,
                    cooldownSec = 900,     // 15m
                    reminderMode = ReminderMode.NOTIFICATION_AND_HAPTIC.name,
                    reminderLeadTimesCsv = "60,15"
                )
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        engine.onForegroundAppChanged(ig)
        // First wakeup scheduled at 240s (when 60s left) — NOT every second!
        assertEquals(240_000L, scheduler.scheduledDelayMs)
        scheduler.fire(clock)
        assertEquals(1, cb.reminders.size)
        assertEquals(60, cb.reminders[0].second)
        assertFalse(cb.reminders[0].third)

        // Second wakeup scheduled 45s later (when 15s left)
        assertEquals(45_000L, scheduler.scheduledDelayMs)
        scheduler.fire(clock)
        assertEquals(2, cb.reminders.size)
        assertEquals(15, cb.reminders[1].second)
        assertTrue(cb.reminders[1].third)

        // Third wakeup scheduled 15s later (expiry!)
        assertEquals(15_000L, scheduler.scheduledDelayMs)
        scheduler.fire(clock)

        // Total wakeups across entire 5-minute session = literally 3!
        assertEquals(3, scheduler.scheduleCalls)
        assertEquals(1, cb.locks.size)
        assertEquals(LockReason.COOLDOWN, cb.locks[0].second.reason)
        assertNotNull(cb.locks[0].second.unlockAtEpochMs)

        // Immediately trying to re-open IG during cooldown is blocked
        engine.onForegroundAppChanged(ig)
        assertEquals(2, cb.locks.size)

        // After 15m cooldown passes, IG can be opened again
        clock.advanceSec(901)
        assertFalse(engine.evaluateLockStatus(ig).isLocked)
    }

    @Test
    fun remainingDailyBudgetSmallerThanBlockCapsAtDailyLimit() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val yt = "com.google.android.youtube"
        engine.hydrate(
            settings = GlobalSettings(),
            rules = listOf(
                AppRuleEntity(
                    packageName = yt,
                    dailyLimitSec = 600,   // 10m daily
                    sessionBlockSec = 300, // 5m block
                    graceWindowSec = 15,
                    cooldownSec = 600,
                    reminderLeadTimesCsv = ""
                )
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = listOf(DailyUsageEntity("2026-12-14", yt, totalForegroundSec = 480)), // 2m left!
            runtimeStates = emptyList()
        )

        engine.onForegroundAppChanged(yt)
        assertEquals(120_000L, scheduler.scheduledDelayMs)
        scheduler.fire(clock)

        assertEquals(1, cb.locks.size)
        assertEquals(LockReason.DAILY_LIMIT, cb.locks[0].second.reason)
    }

    @Test
    fun emergencyUnlockWorksAndIsBlockedInStrictMode() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.hydrate(
            settings = GlobalSettings(
                lockNowActive = true,
                strictModeEnabled = false,
                defaultDailyPasses = 1,
                defaultEmergencyExtensionSec = 180
            ),
            rules = listOf(AppRuleEntity(packageName = ig)),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        val locked = engine.evaluateLockStatus(ig)
        assertTrue(locked.isLocked)
        assertEquals(LockReason.LOCK_NOW, locked.reason)
        assertTrue(locked.canEmergencyUnlock)

        // Consume the 1 pass -> temporarily unlocked for 3m
        assertTrue(engine.grantEmergencyUnlock(ig))
        assertFalse(engine.evaluateLockStatus(ig).isLocked)

        // After 3m, locked again with 0 passes left
        clock.advanceSec(181)
        val relocked = engine.evaluateLockStatus(ig)
        assertTrue(relocked.isLocked)
        assertFalse(relocked.canEmergencyUnlock)
        assertFalse(engine.grantEmergencyUnlock(ig))

        // In Strict Mode, emergency unlock is never allowed even with passes available
        engine.updateSettings(GlobalSettings(lockNowActive = true, strictModeEnabled = true, defaultDailyPasses = 5))
        assertFalse(engine.grantEmergencyUnlock(ig))
    }

    @Test
    fun closingAppOrScreenOffClearsActiveReminderNotificationImmediately() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.hydrate(
            settings = GlobalSettings(),
            rules = listOf(
                AppRuleEntity(
                    packageName = ig,
                    sessionBlockSec = 300,
                    graceWindowSec = 15,
                    cooldownSec = 600,
                    reminderLeadTimesCsv = "60,15"
                )
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        engine.onForegroundAppChanged(ig)
        // Fire the 60s pre-expiry reminder
        scheduler.fire(clock)
        assertEquals(1, cb.reminders.size)
        assertTrue(cb.clearedReminders.isEmpty())

        // User closes IG to Home before block ends -> notification must clear immediately!
        engine.onForegroundAppChanged("com.android.launcher")
        assertEquals(listOf(ig), cb.clearedReminders)

        // Return to IG, fire reminder again, then turn screen off -> must also clear immediately!
        clock.advanceSec(5)
        engine.onForegroundAppChanged(ig)
        scheduler.fire(clock)
        engine.onScreenOff()
        assertEquals(listOf(ig, ig), cb.clearedReminders)
    }

    @Test
    fun clearRuntimeStateRemovesStaleCooldownWhenRuleDeletedAndReadded() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val chrome = "com.android.chrome"
        val rule = AppRuleEntity(
            packageName = chrome,
            sessionBlockSec = 60,
            cooldownSec = 900,
            reminderLeadTimesCsv = ""
        )
        engine.hydrate(
            settings = GlobalSettings(),
            rules = listOf(rule),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        engine.onForegroundAppChanged(chrome)
        scheduler.fire(clock) // block ends -> enters 15m cooldown
        assertTrue(engine.evaluateLockStatus(chrome).isLocked)

        // Delete rule & clear runtime state -> re-adding rule must start unlocked!
        engine.updateRules(emptyList())
        engine.clearRuntimeState(chrome)
        engine.updateRules(listOf(rule))
        assertFalse(engine.evaluateLockStatus(chrome).isLocked)
    }

    @Test
    fun zeroCooldownEmitsNullUnlockTimestampSoBlockScreenStaysOpen() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.hydrate(
            settings = GlobalSettings(),
            rules = listOf(
                AppRuleEntity(
                    packageName = ig,
                    sessionBlockSec = 60,
                    cooldownSec = 0, // None
                    reminderLeadTimesCsv = ""
                )
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        engine.onForegroundAppChanged(ig)
        scheduler.fire(clock)

        assertEquals(1, cb.locks.size)
        assertEquals(LockReason.COOLDOWN, cb.locks[0].second.reason)
        assertEquals(null, cb.locks[0].second.unlockAtEpochMs)
    }

    @Test
    fun midDaySeededSystemUsageEnforcesRemainingDailyBudgetAccurately() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.hydrate(
            settings = GlobalSettings(),
            rules = listOf(
                AppRuleEntity(
                    packageName = ig,
                    dailyLimitSec = 45 * 60, // 45m daily cap
                    sessionBlockSec = 10 * 60,
                    cooldownSec = 600,
                    reminderLeadTimesCsv = ""
                )
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(), // 0s in Room initially
            runtimeStates = emptyList()
        )

        // System UsageStatsManager already recorded 42m today -> only 3m should remain!
        engine.seedDailyUsageFromSystem(mapOf(ig to 42 * 60))
        engine.onForegroundAppChanged(ig)
        assertEquals(180_000L, scheduler.scheduledDelayMs)

        scheduler.fire(clock)
        assertEquals(1, cb.locks.size)
        assertEquals(LockReason.DAILY_LIMIT, cb.locks[0].second.reason)
    }
}
