package com.cadence.app

import com.cadence.app.data.db.LockProfileEntity
import com.cadence.app.data.db.LockProfileWithDetails
import com.cadence.app.data.db.ProfileAppCrossRef
import com.cadence.app.data.db.ScheduleWindowEntity
import com.cadence.app.domain.ScheduleEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleEvaluatorTest {

    private val utc = ZoneId.of("UTC")

    @Test
    fun overnightScheduleMatchesLateNightAndEarlyMorningSpillover() {
        val pkg = "com.instagram.android"
        // Monday-Friday 23:00 -> 07:00
        val monToFriMask = ScheduleEvaluator.bitForDay(DayOfWeek.MONDAY) or
            ScheduleEvaluator.bitForDay(DayOfWeek.TUESDAY) or
            ScheduleEvaluator.bitForDay(DayOfWeek.WEDNESDAY) or
            ScheduleEvaluator.bitForDay(DayOfWeek.THURSDAY) or
            ScheduleEvaluator.bitForDay(DayOfWeek.FRIDAY)

        val nightProfile = LockProfileWithDetails(
            profile = LockProfileEntity(id = 1L, name = "Night Wind-Down", isEnabled = true),
            windows = listOf(
                ScheduleWindowEntity(
                    id = 1L,
                    profileId = 1L,
                    daysBitmask = monToFriMask,
                    startMinuteOfDay = 23 * 60,
                    endMinuteOfDay = 7 * 60,
                    isEnabled = true
                )
            ),
            apps = listOf(ProfileAppCrossRef(1L, pkg))
        )

        // Monday 2026-12-14 at 23:30 UTC -> ACTIVE, unlocks Tuesday 07:00
        val monNight = ZonedDateTime.of(2026, 12, 14, 23, 30, 0, 0, utc).toInstant().toEpochMilli()
        val match1 = ScheduleEvaluator.evaluateActiveSchedule(pkg, listOf(nightProfile), emptyList(), monNight, utc)
        assertNotNull(match1)
        assertEquals("Night Wind-Down", match1!!.label)

        // Saturday 2026-12-19 at 02:00 UTC -> ACTIVE (Friday's overnight spillover!)
        val satEarly = ZonedDateTime.of(2026, 12, 19, 2, 0, 0, 0, utc).toInstant().toEpochMilli()
        val match2 = ScheduleEvaluator.evaluateActiveSchedule(pkg, listOf(nightProfile), emptyList(), satEarly, utc)
        assertNotNull(match2)

        // Saturday 2026-12-19 at 23:30 UTC -> NOT active (Saturday not in Mon-Fri)
        val satNight = ZonedDateTime.of(2026, 12, 19, 23, 30, 0, 0, utc).toInstant().toEpochMilli()
        val match3 = ScheduleEvaluator.evaluateActiveSchedule(pkg, listOf(nightProfile), emptyList(), satNight, utc)
        assertNull(match3)
    }

    @Test
    fun daytimePerAppScheduleLocksOnlyWithinRange() {
        val pkg = "com.reddit.frontpage"
        val workWindow = ScheduleWindowEntity(
            id = 2L,
            packageName = pkg,
            label = "Work Hours",
            daysBitmask = 127,
            startMinuteOfDay = 9 * 60,
            endMinuteOfDay = 17 * 60,
            isEnabled = true
        )

        val at10am = ZonedDateTime.of(2026, 12, 14, 10, 0, 0, 0, utc).toInstant().toEpochMilli()
        val at18pm = ZonedDateTime.of(2026, 12, 14, 18, 0, 0, 0, utc).toInstant().toEpochMilli()

        assertNotNull(ScheduleEvaluator.evaluateActiveSchedule(pkg, emptyList(), listOf(workWindow), at10am, utc))
        assertNull(ScheduleEvaluator.evaluateActiveSchedule(pkg, emptyList(), listOf(workWindow), at18pm, utc))
    }
}
