package com.cadence.app

import com.cadence.app.domain.UsageEventAggregator
import com.cadence.app.domain.UsageEventKind
import com.cadence.app.domain.UsageEventSample
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenTimeAggregatorTest {

    @Test
    fun delayedActivityStoppedFromPreviousActivityDoesNotKillNewActivitySession() {
        val ig = "com.instagram.android"
        val t0 = 1_000_000L
        val events = listOf(
            // Feed resumes for 10s
            UsageEventSample(ig, "MainActivity#1", t0, UsageEventKind.ACTIVITY_RESUMED),
            // User taps a Reel: Feed pauses, Reels resumes 15ms later
            UsageEventSample(ig, "MainActivity#1", t0 + 10_000L, UsageEventKind.ACTIVITY_PAUSED),
            UsageEventSample(ig, "ClipsActivity#2", t0 + 10_015L, UsageEventKind.ACTIVITY_RESUMED),
            // 400ms later, Feed finishes going off-screen and emits delayed ACTIVITY_STOPPED
            UsageEventSample(ig, "MainActivity#1", t0 + 10_400L, UsageEventKind.ACTIVITY_STOPPED),
            // User watches Reels for 20 full minutes before closing Instagram
            UsageEventSample(ig, "ClipsActivity#2", t0 + 1_210_015L, UsageEventKind.ACTIVITY_PAUSED),
            UsageEventSample(ig, "ClipsActivity#2", t0 + 1_210_500L, UsageEventKind.ACTIVITY_STOPPED)
        )

        val buckets = UsageEventAggregator.aggregateIntoBuckets(
            events = events,
            boundaries = longArrayOf(t0, t0 + 2_000_000L)
        )

        // Total should be 10s (Feed) + 1200s (Reels) = 1210s (20m 10s), NOT 10.4s!
        assertEquals(1_210_000L, buckets[0].durationMsByPkg[ig])
        // Internal Activity transition within 3s should count as 1 launch, not 2
        assertEquals(1, buckets[0].launchCountByPkg[ig])
    }

    @Test
    fun delayedActivityStoppedFromSameActivityClassDoesNotKillNewInstance() {
        val ig = "com.instagram.android"
        val t0 = 2_000_000L
        val events = listOf(
            // ModalActivity #1 resumes for 10s, then opens ModalActivity #2 (identical className!)
            UsageEventSample(ig, "ModalActivity", t0, UsageEventKind.ACTIVITY_RESUMED),
            UsageEventSample(ig, "ModalActivity", t0 + 10_000L, UsageEventKind.ACTIVITY_PAUSED),
            UsageEventSample(ig, "ModalActivity", t0 + 10_020L, UsageEventKind.ACTIVITY_RESUMED),
            // 450ms later, ModalActivity #1 fires delayed ACTIVITY_STOPPED with same className
            UsageEventSample(ig, "ModalActivity", t0 + 10_470L, UsageEventKind.ACTIVITY_STOPPED),
            // User stays in ModalActivity #2 for 15 minutes
            UsageEventSample(ig, "ModalActivity", t0 + 910_020L, UsageEventKind.ACTIVITY_PAUSED)
        )

        val buckets = UsageEventAggregator.aggregateIntoBuckets(
            events = events,
            boundaries = longArrayOf(t0, t0 + 1_500_000L)
        )

        assertEquals(910_000L, buckets[0].durationMsByPkg[ig])
    }

    @Test
    fun crossMidnightSessionCountsOnlyPostMidnightPortionInTodayBucket() {
        val x = "com.twitter.android"
        val midnight = 10_000_000L
        val tenMinBefore = midnight - 600_000L
        val fifteenMinAfter = midnight + 900_000L

        val events = listOf(
            // Opened 10m before midnight, closed 15m after midnight
            UsageEventSample(x, "Main#1", tenMinBefore, UsageEventKind.ACTIVITY_RESUMED),
            UsageEventSample(x, "Main#1", fifteenMinAfter, UsageEventKind.ACTIVITY_PAUSED)
        )

        val todayBuckets = UsageEventAggregator.aggregateIntoBuckets(
            events = events,
            boundaries = longArrayOf(midnight, midnight + 3_600_000L)
        )
        assertEquals(900_000L, todayBuckets[0].durationMsByPkg[x])

        // Multi-day split: yesterday gets 10m, today gets 15m
        val twoDayBuckets = UsageEventAggregator.aggregateIntoBuckets(
            events = events,
            boundaries = longArrayOf(midnight - 86_400_000L, midnight, midnight + 3_600_000L)
        )
        assertEquals(600_000L, twoDayBuckets[0].durationMsByPkg[x])
        assertEquals(900_000L, twoDayBuckets[1].durationMsByPkg[x])
    }

    @Test
    fun screenOffClosesAllOpenSessionsAndOrphanStopIsIgnored() {
        val yt = "com.google.android.youtube"
        val t0 = 5_000_000L
        val events = listOf(
            // Orphan STOPPED from an old backgrounded activity -> must NOT hallucinate duration
            UsageEventSample(yt, "OldActivity#9", t0 + 1_000L, UsageEventKind.ACTIVITY_STOPPED),
            // Real 30s session closed by screen-off
            UsageEventSample(yt, "WatchActivity#10", t0 + 5_000L, UsageEventKind.ACTIVITY_RESUMED),
            UsageEventSample("android", "#0", t0 + 35_000L, UsageEventKind.SCREEN_OFF)
        )

        val buckets = UsageEventAggregator.aggregateIntoBuckets(
            events = events,
            boundaries = longArrayOf(t0, t0 + 120_000L)
        )
        assertEquals(30_000L, buckets[0].durationMsByPkg[yt])
    }

    @Test
    fun hourlyAggregationSplitsMultiHourSessionAndTracksPeakHour() {
        val x = "com.twitter.android"
        val h0 = 36_000_000L // arbitrary top-of-hour 0
        val hourBounds = LongArray(25) { idx -> h0 + idx * 3_600_000L }
        val hourlyTotals = LongArray(24)

        val acc = UsageEventAggregator.BucketAccumulator(
            boundaries = longArrayOf(hourBounds[0], hourBounds[24]),
            hourBoundaries = hourBounds,
            hourlyTotalsMs = hourlyTotals
        )
        // Session from 00:45:00 to 01:30:00 (15m in hour 0, 30m in hour 1)
        acc.onEvent(x, "Home", h0 + 45 * 60_000L, UsageEventKind.ACTIVITY_RESUMED)
        acc.onEvent(x, "Home", h0 + 90 * 60_000L, UsageEventKind.ACTIVITY_PAUSED)
        val res = acc.finish()

        assertEquals(45 * 60_000L, res[0].durationMsByPkg[x])
        assertEquals(15 * 60_000L, hourlyTotals[0])
        assertEquals(30 * 60_000L, hourlyTotals[1])
        assertEquals(0L, hourlyTotals[2])
    }

    @Test
    fun quickstepRecentsLauncherResumeDoesNotCutOffLiveTileAppSession() {
        val chrome = "com.android.chrome"
        val launcher = "com.google.android.apps.nexuslauncher"
        val t0 = 50_000_000L
        val events = listOf(
            UsageEventSample(chrome, "FirstRunActivity", t0, UsageEventKind.ACTIVITY_RESUMED),
            // Quickstep live-tile Recents briefly resumes launcher without pausing Chrome
            UsageEventSample(launcher, "NexusLauncherActivity", t0 + 3_000L, UsageEventKind.ACTIVITY_RESUMED),
            UsageEventSample(launcher, "NexusLauncherActivity", t0 + 14_000L, UsageEventKind.ACTIVITY_PAUSED),
            UsageEventSample(launcher, "NexusLauncherActivity", t0 + 14_200L, UsageEventKind.ACTIVITY_STOPPED),
            // User stays in Chrome until 2m total
            UsageEventSample(chrome, "FirstRunActivity", t0 + 120_000L, UsageEventKind.ACTIVITY_PAUSED)
        )

        val buckets = UsageEventAggregator.aggregateIntoBuckets(
            events = events,
            boundaries = longArrayOf(t0, t0 + 600_000L),
            excludedPackages = setOf(launcher)
        )

        assertEquals(120_000L, buckets[0].durationMsByPkg[chrome])
    }
}
