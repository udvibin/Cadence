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
        val mindfulPauses = mutableListOf<Triple<String, Int, Int>>()
        val reminders = mutableListOf<Triple<String, Int, Boolean>>()
        val clearedReminders = mutableListOf<String>()
        val persistedUsage = mutableListOf<DailyUsageEntity>()
        val persistedRuntime = mutableListOf<AppRuntimeStateEntity>()

        override fun onEnforceLock(packageName: String, status: AppLockStatus) {
            locks.add(packageName to status)
        }

        override fun onTriggerMindfulPause(packageName: String, openCountToday: Int, pauseDurationSec: Int) {
            mindfulPauses.add(Triple(packageName, openCountToday, pauseDurationSec))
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
    fun focusModeDisallowsEmergencyUnlockAndOverridesExistingPass() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.hydrate(
            settings = GlobalSettings(
                lockNowActive = true,
                strictModeEnabled = false,
                defaultDailyPasses = 3,
                defaultEmergencyExtensionSec = 180
            ),
            rules = listOf(AppRuleEntity(packageName = ig, sessionBlockSec = 60, cooldownSec = 900)),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = listOf(
                AppRuntimeStateEntity(
                    packageName = ig,
                    cooldownUntilEpochMs = clock.epochMs() + 900_000L,
                    emergencyUnlockUntilEpochMs = clock.epochMs() + 180_000L
                )
            )
        )

        // Focus takes precedence even over an active cooldown emergency pass, and offers zero passes
        val locked = engine.evaluateLockStatus(ig)
        assertTrue(locked.isLocked)
        assertEquals(LockReason.LOCK_NOW, locked.reason)
        assertFalse(locked.canEmergencyUnlock)
        assertEquals(0, locked.remainingEmergencyPasses)
        assertFalse(engine.grantEmergencyUnlock(ig))

        // Watchdog tick during Focus with an active cooldown pass must enforce Focus immediately
        engine.onForegroundAppChanged(ig)
        assertEquals(1, cb.locks.size)
        assertEquals(LockReason.LOCK_NOW, cb.locks[0].second.reason)
    }

    @Test
    fun cooldownEmergencyUnlockWorksAndIsBlockedInStrictMode() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.updateDevicePackages(
            launchable = setOf(ig),
            safetyExempt = setOf("com.cadence.app")
        )
        engine.hydrate(
            settings = GlobalSettings(
                lockNowActive = false,
                strictModeEnabled = false,
                mindfulPauseEnabled = true,
                mindfulPauseThreshold = 1,
                defaultDailyPasses = 1,
                defaultEmergencyExtensionSec = 180
            ),
            rules = listOf(AppRuleEntity(packageName = ig, sessionBlockSec = 60, cooldownSec = 900)),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = listOf(DailyUsageEntity("2026-12-14", ig, openCount = 20)),
            runtimeStates = listOf(
                AppRuntimeStateEntity(
                    packageName = ig,
                    cooldownUntilEpochMs = clock.epochMs() + 900_000L
                )
            )
        )

        val locked = engine.evaluateLockStatus(ig)
        assertTrue(locked.isLocked)
        assertEquals(LockReason.COOLDOWN, locked.reason)
        assertTrue(locked.canEmergencyUnlock)

        // Consume the 1 pass -> temporary wall-clock unlock for 3m + suppresses Mindful Pause
        assertTrue(engine.grantEmergencyUnlock(ig))
        assertFalse(engine.evaluateLockStatus(ig).isLocked)
        engine.onForegroundAppChanged(ig)
        assertTrue(cb.mindfulPauses.isEmpty())
        assertTrue(cb.locks.isEmpty())

        clock.advanceSec(1)
        val banner = engine.getRemainingBannerInfo(ig)
        assertNotNull(banner)
        assertEquals(179, banner?.emergencyRemainingSec)

        // After 3m, locked again with 0 passes left
        clock.advanceSec(180)
        val relocked = engine.evaluateLockStatus(ig)
        assertTrue(relocked.isLocked)
        assertFalse(relocked.canEmergencyUnlock)
        assertFalse(engine.grantEmergencyUnlock(ig))

        // In Strict Mode, emergency unlock is never allowed even with passes available
        engine.updateSettings(GlobalSettings(strictModeEnabled = true, defaultDailyPasses = 5))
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

    @Test
    fun allowlistFocusBlocksEverythingExceptAllowedAndSafetyExemptApps() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        val spotify = "com.spotify.music"
        val dialer = "com.samsung.android.dialer"
        val settingsApp = "com.android.settings"

        engine.updateDevicePackages(
            launchable = setOf(ig, spotify, dialer, settingsApp),
            safetyExempt = setOf(dialer, settingsApp, "com.cadence.app")
        )
        engine.hydrate(
            settings = GlobalSettings(
                lockNowActive = true,
                lockNowAllowlistMode = true,
                lockNowAllowedPackages = setOf(spotify)
            ),
            rules = emptyList(),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        // Instagram is NOT in allowlist -> LOCKED
        assertTrue(engine.evaluateLockStatus(ig).isLocked)
        assertEquals(LockReason.LOCK_NOW, engine.evaluateLockStatus(ig).reason)

        // Spotify IS in allowlist -> ALLOWED
        assertFalse(engine.evaluateLockStatus(spotify).isLocked)

        // Phone dialer & Settings are safety-exempt -> ALWAYS ALLOWED
        assertFalse(engine.evaluateLockStatus(dialer).isLocked)
        assertFalse(engine.evaluateLockStatus(settingsApp).isLocked)
    }

    @Test
    fun mindfulPauseTriggersOnlyForTimedAppsAfterTenOpensAndApprovesWithoutLooping() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        val notes = "com.example.notes"
        val launcher = "com.sec.android.app.launcher"
        engine.updateDevicePackages(
            launchable = setOf(ig, notes),
            safetyExempt = setOf(launcher, "com.cadence.app")
        )
        engine.hydrate(
            settings = GlobalSettings(
                mindfulPauseEnabled = true,
                mindfulPauseThreshold = 10,
                mindfulPauseDurationSec = 5
            ),
            rules = listOf(
                AppRuleEntity(packageName = ig, sessionBlockSec = 300, cooldownSec = 600)
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )
        // Both apps opened 10 times today -> only IG has a timer!
        engine.seedDailyUsageFromSystem(
            statsByPkg = mapOf(ig to 600, notes to 300),
            opensByPkg = mapOf(ig to 10, notes to 10)
        )

        // Untimed app opened an 11th time -> MUST NOT trigger Mindful Pause!
        engine.onForegroundAppChanged(notes)
        assertTrue(cb.mindfulPauses.isEmpty())
        assertEquals(11, engine.getDailyUsage(notes).openCount)

        // Timed app (IG) opened an 11th time -> MUST trigger 5s Mindful Pause!
        engine.onForegroundAppChanged(ig)
        assertEquals(1, cb.mindfulPauses.size)
        assertEquals(Triple(ig, 11, 5), cb.mindfulPauses[0])

        // User completes the 5s breathing pause and taps "Open Instagram" -> returns to IG cleanly without looping!
        engine.onForegroundAppChanged("com.cadence.app") // BlockActivity opened
        engine.approveMindfulPause(ig)
        clock.advanceSec(5)
        engine.onForegroundAppChanged(ig)
        assertEquals(1, cb.mindfulPauses.size) // Did NOT re-trigger!
        assertEquals(11, engine.getDailyUsage(ig).openCount) // Did NOT double-count!

        // User leaves IG for > 3s, then opens it a 12th time -> triggers Mindful Pause again!
        engine.onForegroundAppChanged(launcher)
        clock.advanceSec(10)
        engine.onForegroundAppChanged(ig)
        assertEquals(2, cb.mindfulPauses.size)
        assertEquals(Triple(ig, 12, 5), cb.mindfulPauses[1])
    }

    @Test
    fun duplicateSamePackageEventsDoNotDoubleCountOpensOrRetriggerMindfulPause() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val chrome = "com.android.chrome"
        val ig = "com.instagram.android"
        engine.updateDevicePackages(
            launchable = setOf(chrome, ig),
            safetyExempt = setOf("com.cadence.app")
        )
        engine.hydrate(
            settings = GlobalSettings(mindfulPauseEnabled = true, mindfulPauseThreshold = 10),
            rules = listOf(
                AppRuleEntity(packageName = chrome, sessionBlockSec = 300, cooldownSec = 600)
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        // Unmanaged app firing multiple internal activity window events stays at 1 open (and never pauses)
        engine.onForegroundAppChanged(ig)
        engine.onForegroundAppChanged(ig)
        engine.onForegroundAppChanged(ig)
        assertEquals(1, engine.getDailyUsage(ig).openCount)
        assertTrue(cb.mindfulPauses.isEmpty())

        // Timed app over threshold firing splash + main activity before BlockActivity renders: +1 open & 1 pause only
        engine.seedDailyUsageFromSystem(statsByPkg = mapOf(chrome to 600), opensByPkg = mapOf(chrome to 14))
        engine.onForegroundAppChanged(chrome)
        engine.onForegroundAppChanged(chrome)
        assertEquals(15, engine.getDailyUsage(chrome).openCount)
        assertEquals(1, cb.mindfulPauses.size)
        assertEquals(Triple(chrome, 15, 5), cb.mindfulPauses[0])
    }

    @Test
    fun turningOnAllowlistFocusLocksCurrentlyOpenUnmanagedAppImmediately() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.updateDevicePackages(
            launchable = setOf(ig),
            safetyExempt = setOf("com.cadence.app")
        )
        engine.hydrate(
            settings = GlobalSettings(lockNowActive = false, lockNowAllowlistMode = true),
            rules = emptyList(),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        // User is browsing unmanaged Instagram
        engine.onForegroundAppChanged(ig)
        assertTrue(cb.locks.isEmpty())

        // User turns on Allowlist Focus via Quick Settings tile -> must lock IG immediately!
        engine.updateSettings(GlobalSettings(lockNowActive = true, lockNowAllowlistMode = true))
        assertEquals(1, cb.locks.size)
        assertEquals(ig, cb.locks[0].first)
        assertEquals(LockReason.LOCK_NOW, cb.locks[0].second.reason)
    }

    @Test
    fun focusModeTimedSurvivesMidnightRolloverAndExpiresAtDeadline() {
        // 2026-12-14 23:50:00 UTC
        val clock = FakeClock(epochMs = 1_797_292_200_000L, elapsedMs = 50_000L)
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        val untilEpoch = clock.epochMs() + 45 * 60_000L // Ends 00:35:00 next day
        engine.hydrate(
            settings = GlobalSettings(
                lockNowActive = true,
                lockNowUntilEpochMs = untilEpoch,
                lockNowCustomPackages = setOf(ig)
            ),
            rules = emptyList(),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        assertTrue(engine.evaluateLockStatus(ig).isLocked)

        // Advance 25 minutes -> now 00:15:00 next day (past midnight!). Focus MUST remain active!
        clock.advanceSec(25 * 60)
        engine.onClockOrDateChanged()
        val postMidnight = engine.evaluateLockStatus(ig)
        assertTrue(postMidnight.isLocked)
        assertEquals(LockReason.LOCK_NOW, postMidnight.reason)

        // Advance past 00:35:00 -> now expires cleanly
        clock.advanceSec(21 * 60)
        assertFalse(engine.evaluateLockStatus(ig).isLocked)
    }

    @Test
    fun focusModeIndefiniteSurvivesMidnightRollover() {
        val clock = FakeClock(epochMs = 1_797_292_500_000L, elapsedMs = 50_000L) // 23:55:00 UTC
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val x = "com.twitter.android"
        engine.updateDevicePackages(launchable = setOf(x), safetyExempt = setOf("com.cadence.app"))
        engine.hydrate(
            settings = GlobalSettings(
                lockNowActive = true,
                lockNowUntilEpochMs = null, // Until turned off
                lockNowAllowlistMode = true
            ),
            rules = emptyList(),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        clock.advanceSec(20 * 60) // 00:15:00 next day
        engine.onClockOrDateChanged()
        val status = engine.evaluateLockStatus(x)
        assertTrue(status.isLocked)
        assertEquals(LockReason.LOCK_NOW, status.reason)
    }

    @Test
    fun activeSessionCrossingMidnightResetsNewDayBaselineCleanly() {
        // 2026-12-14 23:55:00 UTC
        val clock = FakeClock(epochMs = 1_797_292_500_000L, elapsedMs = 10_000L)
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.hydrate(
            settings = GlobalSettings(),
            rules = listOf(AppRuleEntity(packageName = ig, dailyLimitSec = 3600, reminderLeadTimesCsv = "")),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        // User opens IG at 23:55 and stays inside through midnight into 00:02:00
        engine.onForegroundAppChanged(ig)
        clock.advanceSec(5 * 60) // 00:00:00
        engine.onClockOrDateChanged()
        clock.advanceSec(2 * 60) // 00:02:00

        // Post-midnight usage MUST only reflect the 2 minutes after midnight rollover, not the 5m before,
        // while the outgoing 5 minutes (300s) before midnight were persisted to 2026-12-14.
        assertEquals(120, engine.getDailyUsage(ig).totalForegroundSec)
        val outgoing = cb.persistedUsage.lastOrNull { it.dateKey == "2026-12-14" && it.packageName == ig }
        assertNotNull(outgoing)
        assertEquals(300, outgoing?.totalForegroundSec)
    }

    @Test
    fun watchdogTickEnforcesSessionBlockEvenIfHandlerTimerDelayed() {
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
                    sessionBlockSec = 5 * 60, // 5-minute block
                    cooldownSec = 15 * 60,
                    reminderLeadTimesCsv = ""
                )
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        engine.onForegroundAppChanged(ig)
        // Simulate OEM delaying Handler callback: advance 5m WITHOUT firing scheduler.fire(clock)
        clock.advanceSec(5 * 60)
        assertTrue(cb.locks.isEmpty())

        // Monitor watchdog ticks -> MUST enforce lock immediately!
        engine.tickActiveSessionIfDue()
        assertEquals(1, cb.locks.size)
        assertEquals(ig, cb.locks[0].first)
        assertEquals(LockReason.COOLDOWN, cb.locks[0].second.reason)
    }

    @Test
    fun remainingBannerInfoReportsBothBlockAndDailyRemainingDuringActiveAndGrace() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val x = "com.twitter.android"
        engine.hydrate(
            settings = GlobalSettings(),
            rules = listOf(
                AppRuleEntity(
                    packageName = x,
                    dailyLimitSec = 45 * 60,
                    sessionBlockSec = 5 * 60,
                    graceWindowSec = 15,
                    cooldownSec = 10 * 60,
                    reminderLeadTimesCsv = ""
                )
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = listOf(DailyUsageEntity("2026-12-14", x, totalForegroundSec = 10 * 60)),
            runtimeStates = emptyList()
        )

        engine.onForegroundAppChanged(x)
        clock.advanceSec(90) // 1m 30s into 5m block

        val live = engine.getRemainingBannerInfo(x)
        assertNotNull(live)
        assertEquals(210, live?.blockRemainingSec) // 3m 30s left in block
        assertEquals(33 * 60 + 30, live?.dailyRemainingSec) // 33m 30s left today
        assertFalse(live?.isInGrace == true)

        // Swipe to Recents/Launcher -> still inside 15s grace window -> Recents banner shows remaining block & daily
        engine.onForegroundAppChanged("com.sec.android.app.launcher")
        clock.advanceSec(5)
        val recents = engine.getRecentTimedAppForRecentsBanner()
        assertNotNull(recents)
        assertEquals(x, recents?.packageName)
        assertEquals(210, recents?.blockRemainingSec)
        assertEquals(33 * 60 + 30, recents?.dailyRemainingSec)
        assertTrue(recents?.isInGrace == true)
    }

    @Test
    fun dailyLimitEmergencyPassAddsUsageBasedBudgetStacksAndResetsAtMidnight() {
        // 2026-12-14 14:00:00 UTC
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.updateDevicePackages(
            launchable = setOf(ig),
            safetyExempt = setOf("com.cadence.app")
        )
        engine.hydrate(
            settings = GlobalSettings(
                mindfulPauseEnabled = true,
                mindfulPauseThreshold = 1,
                mindfulPauseDurationSec = 5,
                defaultDailyPasses = 2,
                defaultEmergencyExtensionSec = 180 // +3m
            ),
            rules = listOf(
                AppRuleEntity(
                    packageName = ig,
                    dailyLimitSec = 60,
                    sessionBlockSec = 60,
                    cooldownSec = 600,
                    reminderLeadTimesCsv = ""
                )
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = listOf(DailyUsageEntity("2026-12-14", ig, totalForegroundSec = 60, openCount = 25)),
            runtimeStates = listOf(
                AppRuntimeStateEntity(
                    packageName = ig,
                    cooldownUntilEpochMs = clock.epochMs() + 600_000L
                )
            )
        )

        // Daily limit already hit -> locked with DAILY_LIMIT, passes available
        assertTrue(engine.evaluateLockStatus(ig).isLocked)
        assertEquals(LockReason.DAILY_LIMIT, engine.evaluateLockStatus(ig).reason)

        // Grant pass #1 -> adds +180s to today's effective limit (60 -> 240), clears cooldown, no wall-clock pass
        assertTrue(engine.grantEmergencyUnlock(ig))
        assertEquals(240, engine.getEffectiveDailyLimitSec(ig))
        assertEquals(180, engine.getDailyUsage(ig).bonusDailyLimitSec)
        assertEquals(1, engine.getDailyUsage(ig).emergencyPassesUsed)
        assertFalse(engine.evaluateLockStatus(ig).isLocked)

        // Immediate return suppresses Mindful Pause (zero double pause) and reports daily remaining (not emergency countdown)
        engine.onForegroundAppChanged(ig)
        assertTrue(cb.mindfulPauses.isEmpty())
        assertTrue(cb.locks.isEmpty())
        assertEquals(25, engine.getDailyUsage(ig).openCount)
        val startInfo = engine.getRemainingBannerInfo(ig)
        assertNotNull(startInfo)
        assertEquals(null, startInfo?.emergencyRemainingSec)
        assertEquals(180, startInfo?.dailyRemainingSec)

        // Use 60s (1 block completes -> cooldown is fine, or leave early for 5m > 3m extension!)
        clock.advanceSec(45)
        engine.onForegroundAppChanged("com.android.launcher")
        assertEquals(105, engine.getDailyUsage(ig).totalForegroundSec)

        // Stay away for 5 minutes (longer than the 3m extension!) -> unused 135s MUST still be available!
        clock.advanceSec(300)
        assertFalse(engine.evaluateLockStatus(ig).isLocked)
        val afterAway = engine.getRemainingBannerInfo(ig)
        assertEquals(135, afterAway?.dailyRemainingSec)
        assertEquals(null, afterAway?.emergencyRemainingSec)

        // Return 5 minutes later -> normal Mindful Pause triggers on fresh open (was only suppressed right after pass)
        engine.onForegroundAppChanged(ig)
        assertEquals(1, cb.mindfulPauses.size)
        engine.approveMindfulPause(ig)
        engine.onForegroundAppChanged("com.cadence.app")
        engine.onForegroundAppChanged(ig)
        assertEquals(1, cb.mindfulPauses.size)

        // Consume remaining 135s -> re-locks with DAILY_LIMIT showing updated 4m total
        clock.advanceSec(135)
        engine.tickActiveSessionIfDue()
        val relocked = engine.evaluateLockStatus(ig)
        assertTrue(relocked.isLocked)
        assertEquals(LockReason.DAILY_LIMIT, relocked.reason)
        assertTrue(relocked.detailLabel.contains("4m"))
        assertEquals(1, relocked.remainingEmergencyPasses)

        // Stack pass #2 -> bonus becomes 360s, effective daily limit 420s (7m)
        assertTrue(engine.grantEmergencyUnlock(ig))
        assertEquals(360, engine.getDailyUsage(ig).bonusDailyLimitSec)
        assertEquals(420, engine.getEffectiveDailyLimitSec(ig))
        assertEquals(2, engine.getDailyUsage(ig).emergencyPassesUsed)
        assertFalse(engine.evaluateLockStatus(ig).isLocked)

        // Midnight rollover resets bonus back to 0 -> effective daily limit returns to base 60s
        clock.advanceSec(11 * 60 * 60)
        engine.onClockOrDateChanged()
        assertEquals(60, engine.getEffectiveDailyLimitSec(ig))
        assertEquals(0, engine.getDailyUsage(ig).bonusDailyLimitSec)
        assertEquals(0, engine.getDailyUsage(ig).emergencyPassesUsed)
    }

    @Test
    fun dailyLimitEmergencyPassGivesFullExtensionEvenWhenUsedExceedsBaseLimit() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.hydrate(
            settings = GlobalSettings(
                defaultDailyPasses = 1,
                defaultEmergencyExtensionSec = 180
            ),
            rules = listOf(AppRuleEntity(packageName = ig, dailyLimitSec = 3600, sessionBlockSec = 300, cooldownSec = 600)),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            // Seeded usage was already 3720s (2m over the 1h limit)
            todayUsage = listOf(DailyUsageEntity("2026-12-14", ig, totalForegroundSec = 3720)),
            runtimeStates = emptyList()
        )

        assertTrue(engine.evaluateLockStatus(ig).isLocked)
        assertTrue(engine.grantEmergencyUnlock(ig))
        assertEquals(3900, engine.getEffectiveDailyLimitSec(ig))
        assertEquals(300, engine.getDailyUsage(ig).bonusDailyLimitSec)
        assertEquals(180, engine.getRemainingBannerInfo(ig)?.dailyRemainingSec)
    }

    @Test
    fun briefFlickerUnderThreeSecondsDoesNotRetriggerMindfulPause() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val ig = "com.instagram.android"
        engine.updateDevicePackages(
            launchable = setOf(ig),
            safetyExempt = setOf("com.cadence.app")
        )
        engine.hydrate(
            settings = GlobalSettings(mindfulPauseEnabled = true, mindfulPauseThreshold = 5),
            rules = listOf(AppRuleEntity(packageName = ig, sessionBlockSec = 300, cooldownSec = 600)),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = listOf(DailyUsageEntity("2026-12-14", ig, totalForegroundSec = 60, openCount = 10)),
            runtimeStates = emptyList()
        )

        // First open triggers Mindful Pause
        engine.onForegroundAppChanged(ig)
        assertEquals(1, cb.mindfulPauses.size)
        engine.approveMindfulPause(ig)
        engine.onForegroundAppChanged(ig)
        assertEquals(1, cb.mindfulPauses.size)

        // Brief 1s flicker to launcher and right back -> NOT a fresh open, NO second pause!
        engine.onForegroundAppChanged("com.android.launcher")
        clock.advanceSec(1)
        engine.onForegroundAppChanged(ig)
        assertEquals(1, cb.mindfulPauses.size)
    }

    @Test
    fun onActiveAppBackgroundedCommitsTimeAndStartsGraceWindow() {
        val clock = FakeClock()
        val scheduler = FakeScheduler()
        val cb = RecordingCallback()
        val engine = SessionEngine(clock, scheduler, cb)

        val x = "com.twitter.android"
        engine.hydrate(
            settings = GlobalSettings(),
            rules = listOf(
                AppRuleEntity(
                    packageName = x,
                    dailyLimitSec = 600,
                    sessionBlockSec = 300,
                    graceWindowSec = 15,
                    cooldownSec = 600,
                    reminderLeadTimesCsv = ""
                )
            ),
            profiles = emptyList(),
            perAppSchedules = emptyList(),
            todayUsage = emptyList(),
            runtimeStates = emptyList()
        )

        engine.onForegroundAppChanged(x)
        clock.advanceSec(45)
        engine.onActiveAppBackgrounded(x)
        assertEquals(45, engine.getDailyUsage(x).totalForegroundSec)
        assertEquals(null, scheduler.scheduledDelayMs)

        // Return within 15s grace -> resumes same block with 255s left
        clock.advanceSec(10)
        engine.onForegroundAppChanged(x)
        assertEquals(255_000L, scheduler.scheduledDelayMs)
    }
}
