package com.cadence.app

import com.cadence.app.domain.ForegroundTracker
import com.cadence.app.domain.UsageEventKind
import com.cadence.app.domain.UsageEventSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundTrackerTest {

    @Test
    fun multiActivityTransitionAndDelayedStoppedKeepAppActiveInInitialReconstruction() {
        val tracker = ForegroundTracker()
        val ig = "com.instagram.android"
        val t0 = 1_000_000L
        val events = listOf(
            UsageEventSample(ig, "MainActivity", t0, UsageEventKind.ACTIVITY_RESUMED),
            UsageEventSample(ig, "MainActivity", t0 + 5_000L, UsageEventKind.ACTIVITY_PAUSED),
            UsageEventSample(ig, "ReelsActivity", t0 + 5_020L, UsageEventKind.ACTIVITY_RESUMED),
            UsageEventSample(ig, "MainActivity", t0 + 5_400L, UsageEventKind.ACTIVITY_STOPPED),
            // Even a delayed STOPPED for the newly resumed class within 2.5s must be ignored
            UsageEventSample(ig, "ReelsActivity", t0 + 5_600L, UsageEventKind.ACTIVITY_STOPPED)
        )

        val res = tracker.reconstructInitial(
            events = events,
            isSignificant = { true }
        )
        assertNotNull(res)
        assertEquals(ig, res?.first)
        assertEquals(t0 + 5_020L, res?.second)
    }

    @Test
    fun overlappingPollWindowsAreDeduplicatedAndEmitZeroDuplicates() {
        val tracker = ForegroundTracker()
        val yt = "com.google.android.youtube"
        val launcher = "com.google.android.apps.nexuslauncher"
        val t0 = 10_000L
        val batch1 = listOf(
            UsageEventSample(launcher, "Launcher", t0, UsageEventKind.ACTIVITY_RESUMED),
            UsageEventSample(launcher, "Launcher", t0 + 2_000L, UsageEventKind.ACTIVITY_PAUSED),
            UsageEventSample(yt, "HomeActivity", t0 + 2_050L, UsageEventKind.ACTIVITY_RESUMED)
        )

        val out1 = tracker.processEvents(
            events = batch1,
            isSignificant = { true },
            isLauncher = { it == launcher }
        )
        assertEquals(3, out1.size)
        assertEquals(
            ForegroundTracker.TrackerEvent.ForegroundChanged(launcher, null, t0),
            out1[0]
        )
        assertEquals(
            ForegroundTracker.TrackerEvent.ActiveAppPaused(launcher, t0 + 2_000L),
            out1[1]
        )
        assertEquals(
            ForegroundTracker.TrackerEvent.ForegroundChanged(yt, launcher, t0 + 2_050L),
            out1[2]
        )

        // Re-query overlapping window with exact same events
        val out2 = tracker.processEvents(
            events = batch1,
            isSignificant = { true },
            isLauncher = { it == launcher }
        )
        assertTrue(out2.isEmpty())
    }

    @Test
    fun swipeToRecentsEmitsActiveAppPausedThenActiveAppBackgroundedAfterIdle() {
        val tracker = ForegroundTracker()
        val chrome = "com.android.chrome"
        val t0 = 20_000L

        tracker.processEvents(
            events = listOf(UsageEventSample(chrome, "Main", t0, UsageEventKind.ACTIVITY_RESUMED)),
            isSignificant = { true }
        )

        val paused = tracker.processEvents(
            events = listOf(UsageEventSample(chrome, "Main", t0 + 5_000L, UsageEventKind.ACTIVITY_PAUSED)),
            isSignificant = { true }
        )
        assertEquals(1, paused.size)
        assertEquals(
            ForegroundTracker.TrackerEvent.ActiveAppPaused(chrome, t0 + 5_000L),
            paused[0]
        )

        // Before 1.5s idle threshold -> no background event yet
        assertNull(tracker.checkPausedIdle(t0 + 6_000L))

        // After 1.5s idle threshold -> emits ActiveAppBackgrounded exactly once
        val bg = tracker.checkPausedIdle(t0 + 6_600L)
        assertEquals(
            ForegroundTracker.TrackerEvent.ActiveAppBackgrounded(chrome, t0 + 5_000L),
            bg
        )
        assertNull(tracker.checkPausedIdle(t0 + 8_000L))
    }

    @Test
    fun quickstepRecentsReturnWithoutAppResumedRestoresUnderlyingApp() {
        val tracker = ForegroundTracker()
        val chrome = "com.android.chrome"
        val launcher = "com.google.android.apps.nexuslauncher"
        val t0 = 60_000L

        // Exact Android 16/17 dumpsys trace:
        // Chrome.RESUMED -> Launcher.RESUMED (Chrome NOT paused!) -> Launcher.PAUSED -> Launcher.STOPPED
        val out = tracker.processEvents(
            events = listOf(
                UsageEventSample(chrome, "FirstRunActivity", t0, UsageEventKind.ACTIVITY_RESUMED),
                UsageEventSample(launcher, "NexusLauncherActivity", t0 + 3_000L, UsageEventKind.ACTIVITY_RESUMED),
                UsageEventSample(launcher, "NexusLauncherActivity", t0 + 14_000L, UsageEventKind.ACTIVITY_PAUSED),
                UsageEventSample(launcher, "NexusLauncherActivity", t0 + 14_200L, UsageEventKind.ACTIVITY_STOPPED)
            ),
            isSignificant = { true },
            isLauncher = { it == launcher }
        )

        assertTrue(out.any { it == ForegroundTracker.TrackerEvent.ForegroundChanged(chrome, launcher, t0 + 14_200L) })
        assertEquals(chrome, tracker.currentForegroundPkg)
    }

    @Test
    fun launcherPauseWithoutUnderlyingOpenAppDoesNotFalselyRestoreClosedApp() {
        val tracker = ForegroundTracker()
        val chrome = "com.android.chrome"
        val launcher = "com.google.android.apps.nexuslauncher"
        val t0 = 90_000L

        tracker.processEvents(
            events = listOf(
                UsageEventSample(chrome, "FirstRunActivity", t0, UsageEventKind.ACTIVITY_RESUMED),
                UsageEventSample(chrome, "FirstRunActivity", t0 + 2_000L, UsageEventKind.ACTIVITY_PAUSED),
                UsageEventSample(launcher, "NexusLauncherActivity", t0 + 2_100L, UsageEventKind.ACTIVITY_RESUMED),
                UsageEventSample(chrome, "FirstRunActivity", t0 + 2_200L, UsageEventKind.ACTIVITY_STOPPED),
                UsageEventSample(launcher, "NexusLauncherActivity", t0 + 5_000L, UsageEventKind.ACTIVITY_PAUSED),
                UsageEventSample(launcher, "NexusLauncherActivity", t0 + 5_200L, UsageEventKind.ACTIVITY_STOPPED)
            ),
            isSignificant = { true },
            isLauncher = { it == launcher }
        )

        assertEquals(launcher, tracker.currentForegroundPkg)
    }

    @Test
    fun returningToSamePackageEmitsSamePackageResumedAndCancelsIdleBackground() {
        val tracker = ForegroundTracker()
        val ig = "com.instagram.android"
        val t0 = 30_000L

        tracker.processEvents(
            events = listOf(
                UsageEventSample(ig, "Main", t0, UsageEventKind.ACTIVITY_RESUMED),
                UsageEventSample(ig, "Main", t0 + 4_000L, UsageEventKind.ACTIVITY_PAUSED)
            ),
            isSignificant = { true }
        )

        val returned = tracker.processEvents(
            events = listOf(
                UsageEventSample(ig, "Main", t0 + 4_500L, UsageEventKind.ACTIVITY_RESUMED)
            ),
            isSignificant = { true }
        )
        assertEquals(1, returned.size)
        assertEquals(
            ForegroundTracker.TrackerEvent.SamePackageResumed(ig, t0 + 4_500L),
            returned[0]
        )
        assertNull(tracker.checkPausedIdle(t0 + 10_000L))
    }

    @Test
    fun ignoredPackagesDoNotInterruptActiveForegroundApp() {
        val tracker = ForegroundTracker()
        val ig = "com.instagram.android"
        val ime = "com.google.android.inputmethod.latin"
        val t0 = 40_000L

        val out = tracker.processEvents(
            events = listOf(
                UsageEventSample(ig, "Main", t0, UsageEventKind.ACTIVITY_RESUMED),
                UsageEventSample(ime, "Keyboard", t0 + 1_000L, UsageEventKind.ACTIVITY_RESUMED),
                UsageEventSample("com.android.systemui", "Shade", t0 + 2_000L, UsageEventKind.ACTIVITY_RESUMED)
            ),
            isSignificant = { it == ig }
        )
        assertEquals(1, out.size)
        assertEquals(ig, tracker.currentForegroundPkg)
    }
}
