package com.cadence.app.domain

import com.cadence.app.data.db.LockProfileWithDetails
import com.cadence.app.data.db.ScheduleWindowEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

data class ActiveScheduleMatch(
    val label: String,
    val endsAtEpochMs: Long
)

object ScheduleEvaluator {

    /**
     * Bit 0 = Monday .. Bit 6 = Sunday.
     */
    fun isDayEnabled(daysBitmask: Int, dayOfWeek: DayOfWeek): Boolean {
        val bit = 1 shl (dayOfWeek.value - 1)
        return (daysBitmask and bit) != 0
    }

    fun bitForDay(dayOfWeek: DayOfWeek): Int = 1 shl (dayOfWeek.value - 1)

    fun evaluateActiveSchedule(
        packageName: String,
        profiles: List<LockProfileWithDetails>,
        perAppWindows: List<ScheduleWindowEntity>,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ActiveScheduleMatch? {
        val now = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        var bestMatch: ActiveScheduleMatch? = null

        for (profileWithDetails in profiles) {
            if (!profileWithDetails.profile.isEnabled) continue
            val applies = profileWithDetails.apps.any { it.packageName == packageName }
            if (!applies) continue
            for (window in profileWithDetails.windows) {
                if (!window.isEnabled) continue
                val endsAt = activeWindowEndEpochMs(window, now, zoneId) ?: continue
                val label = window.label.ifBlank { profileWithDetails.profile.name }
                if (bestMatch == null || endsAt > bestMatch.endsAtEpochMs) {
                    bestMatch = ActiveScheduleMatch(label = label, endsAtEpochMs = endsAt)
                }
            }
        }

        for (window in perAppWindows) {
            if (!window.isEnabled || window.packageName != packageName) continue
            val endsAt = activeWindowEndEpochMs(window, now, zoneId) ?: continue
            val label = window.label.ifBlank { "Scheduled lock" }
            if (bestMatch == null || endsAt > bestMatch.endsAtEpochMs) {
                bestMatch = ActiveScheduleMatch(label = label, endsAtEpochMs = endsAt)
            }
        }

        return bestMatch
    }

    /**
     * Finds the soonest future schedule START epochMs for [packageName] within the next 24h
     * (used so an already-open app is locked the instant its scheduled window begins).
     */
    fun nextScheduleStartEpochMs(
        packageName: String,
        profiles: List<LockProfileWithDetails>,
        perAppWindows: List<ScheduleWindowEntity>,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        val windows = ArrayList<ScheduleWindowEntity>()
        for (p in profiles) {
            if (p.profile.isEnabled && p.apps.any { it.packageName == packageName }) {
                windows.addAll(p.windows.filter { it.isEnabled })
            }
        }
        windows.addAll(perAppWindows.filter { it.isEnabled && it.packageName == packageName })
        return nextTransitionForWindows(windows, nowEpochMs, includeEnds = false, zoneId = zoneId)
    }

    /**
     * Finds the soonest future schedule boundary (start or end) across ALL enabled profiles
     * and per-app windows, used by AlarmScheduler for zero-polling transitions.
     */
    fun nextGlobalScheduleTransitionEpochMs(
        profiles: List<LockProfileWithDetails>,
        perAppWindows: List<ScheduleWindowEntity>,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        val windows = ArrayList<ScheduleWindowEntity>()
        for (p in profiles) {
            if (p.profile.isEnabled && p.apps.isNotEmpty()) {
                windows.addAll(p.windows.filter { it.isEnabled })
            }
        }
        windows.addAll(perAppWindows.filter { it.isEnabled && !it.packageName.isNullOrBlank() })
        return nextTransitionForWindows(windows, nowEpochMs, includeEnds = true, zoneId = zoneId)
    }

    private fun nextTransitionForWindows(
        windows: List<ScheduleWindowEntity>,
        nowEpochMs: Long,
        includeEnds: Boolean,
        zoneId: ZoneId
    ): Long? {
        if (windows.isEmpty()) return null
        val now = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        val today = now.toLocalDate()
        var earliest: Long? = null

        for (w in windows) {
            if (w.daysBitmask == 0) continue
            val startTime = minuteToLocalTime(w.startMinuteOfDay)
            val endTime = minuteToLocalTime(w.endMinuteOfDay)
            val overnight = w.endMinuteOfDay <= w.startMinuteOfDay

            // Check today and tomorrow (plus up to 7 days ahead for sparse weekly schedules)
            for (dayOffset in 0L..7L) {
                val date = today.plusDays(dayOffset)
                if (!isDayEnabled(w.daysBitmask, date.dayOfWeek)) continue

                val startMs = ZonedDateTime.of(date, startTime, zoneId).toInstant().toEpochMilli()
                if (startMs > nowEpochMs && (earliest == null || startMs < earliest)) {
                    earliest = startMs
                }

                if (includeEnds) {
                    val endDate = if (overnight) date.plusDays(1) else date
                    val endMs = ZonedDateTime.of(endDate, endTime, zoneId).toInstant().toEpochMilli()
                    if (endMs > nowEpochMs && (earliest == null || endMs < earliest)) {
                        earliest = endMs
                    }
                }
            }

            // Also consider yesterday's overnight window ending today
            if (includeEnds && overnight) {
                val yesterday = today.minusDays(1)
                if (isDayEnabled(w.daysBitmask, yesterday.dayOfWeek)) {
                    val endMs = ZonedDateTime.of(today, endTime, zoneId).toInstant().toEpochMilli()
                    if (endMs > nowEpochMs && (earliest == null || endMs < earliest)) {
                        earliest = endMs
                    }
                }
            }
        }
        return earliest
    }

    private fun activeWindowEndEpochMs(
        window: ScheduleWindowEntity,
        now: ZonedDateTime,
        zoneId: ZoneId
    ): Long? {
        if (window.daysBitmask == 0) return null
        val nowMin = now.hour * 60 + now.minute
        val start = window.startMinuteOfDay.coerceIn(0, 1439)
        val end = window.endMinuteOfDay.coerceIn(0, 1439)
        val today: LocalDate = now.toLocalDate()

        return when {
            start == end -> {
                // Full 24-hour lock on enabled days
                if (isDayEnabled(window.daysBitmask, today.dayOfWeek)) {
                    ZonedDateTime.of(today.plusDays(1), minuteToLocalTime(end), zoneId)
                        .toInstant().toEpochMilli()
                } else null
            }
            start < end -> {
                // Same-day window (e.g. 09:00 - 17:00)
                if (isDayEnabled(window.daysBitmask, today.dayOfWeek) && nowMin in start until end) {
                    ZonedDateTime.of(today, minuteToLocalTime(end), zoneId)
                        .toInstant().toEpochMilli()
                } else null
            }
            else -> {
                // Overnight window (e.g. 23:00 - 07:00)
                when {
                    nowMin >= start && isDayEnabled(window.daysBitmask, today.dayOfWeek) -> {
                        ZonedDateTime.of(today.plusDays(1), minuteToLocalTime(end), zoneId)
                            .toInstant().toEpochMilli()
                    }
                    nowMin < end && isDayEnabled(window.daysBitmask, today.minusDays(1).dayOfWeek) -> {
                        ZonedDateTime.of(today, minuteToLocalTime(end), zoneId)
                            .toInstant().toEpochMilli()
                    }
                    else -> null
                }
            }
        }
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val clamped = minuteOfDay.coerceIn(0, 1439)
        val h24 = clamped / 60
        val m = clamped % 60
        val amPm = if (h24 < 12) "AM" else "PM"
        val h12 = when {
            h24 == 0 -> 12
            h24 > 12 -> h24 - 12
            else -> h24
        }
        return String.format("%d:%02d %s", h12, m, amPm)
    }

    private fun minuteToLocalTime(minuteOfDay: Int): LocalTime {
        val c = minuteOfDay.coerceIn(0, 1439)
        return LocalTime.of(c / 60, c % 60)
    }
}
