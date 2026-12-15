package com.cadence.app.domain

import android.graphics.drawable.Drawable
import androidx.compose.runtime.Immutable

enum class EnforcementMode(val label: String, val subtitle: String) {
    ACCESSIBILITY(
        "Accessibility (0% polling)",
        "Instant detection on app switch with zero background polling"
    ),
    BANKING_SAFE(
        "Banking-Safe (No Accessibility)",
        "Uses Usage Access only while screen is on — compatible with banking apps like HSBC"
    );

    companion object {
        fun fromName(name: String?): EnforcementMode =
            entries.firstOrNull { it.name == name } ?: ACCESSIBILITY
    }
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Midnight Dark"),
    LIGHT("Warm Sand");

    companion object {
        fun fromName(name: String?): AppThemeMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

enum class ReminderMode(val label: String) {
    NOTIFICATION_AND_HAPTIC("Notification + Haptics"),
    HAPTIC_ONLY("Haptics only"),
    NOTIFICATION_ONLY("Notification only"),
    OFF("Off");

    companion object {
        fun fromName(name: String?): ReminderMode =
            entries.firstOrNull { it.name == name } ?: NOTIFICATION_AND_HAPTIC
    }
}

enum class LockReason(val title: String) {
    LOCK_NOW("Focus active"),
    SCHEDULE("Scheduled lock"),
    DAILY_LIMIT("Daily limit reached"),
    COOLDOWN("Cooldown active")
}

@Immutable
data class AppLockStatus(
    val isLocked: Boolean,
    val reason: LockReason? = null,
    val detailLabel: String = "",
    val unlockAtEpochMs: Long? = null, // null when locked indefinitely (manual Lock Now)
    val canEmergencyUnlock: Boolean = false,
    val remainingEmergencyPasses: Int = 0
)

enum class SessionPhase {
    IDLE,
    ACTIVE,
    GRACE
}

data class ActiveSessionSnapshot(
    val packageName: String,
    val phase: SessionPhase,
    val blockElapsedSec: Int,
    val effectiveBlockLimitSec: Int?,
    val dailyUsedSec: Int,
    val dailyLimitSec: Int?,
    val graceWindowSec: Int,
    val lastChangeElapsedMs: Long
)

@Immutable
data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val icon: Drawable? = null
)

@Immutable
data class AppUsageStat(
    val packageName: String,
    val label: String,
    val totalForegroundSec: Int,
    val launchCount: Int = 0
)

@Immutable
data class DayBarSegment(
    val packageName: String?,
    val seconds: Int
)

@Immutable
data class DayUsageTotal(
    val dateKey: String,
    val dayLabel: String,
    val totalForegroundSec: Int,
    val totalOpens: Int = 0,
    val topSegments: List<DayBarSegment> = emptyList()
)

@Immutable
data class DailyScreenTimeSummary(
    val dateKey: String,
    val totalForegroundSec: Int,
    val appStats: List<AppUsageStat>
)

@Immutable
data class WeeklyScreenTimeReport(
    val totalForegroundSec: Int,
    val dailyAverageSec: Int,
    val previousWeekTotalSec: Int,
    val percentDeltaVsLastWeek: Int?, // null if no previous data
    val dailyTotals: List<DayUsageTotal>,
    val topApps: List<AppUsageStat>,
    val perDayAppStats: Map<String, List<AppUsageStat>> = emptyMap(),
    val peakHour: Int? = null,
    val totalOpens: Int = 0,
    val dailyAverageOpens: Int = 0,
    val mostOpenedApp: AppUsageStat? = null
)

@Immutable
data class AppDayDetail(
    val dateKey: String,
    val dayOfMonth: Int,
    val dayLabel: String,
    val totalForegroundSec: Int,
    val totalOpens: Int,
    val hourlySec: List<Int>,
    val hourlyOpens: List<Int>
)

@Immutable
data class AppDetailReport(
    val packageName: String,
    val label: String,
    val days: List<AppDayDetail>,
    val weeklyTotalSec: Int,
    val weeklyTotalOpens: Int
)

@Immutable
data class GlobalSettings(
    val lockNowActive: Boolean = false,
    val lockNowUntilEpochMs: Long? = null,
    val lockNowStartedAtEpochMs: Long? = null,
    val focusDefaultDurationMin: Int = 25, // Saved Focus length (0 = Until turned off)
    val lockNowAllowlistMode: Boolean = false, // false = block selected/paced, true = block ALL except selected essentials
    val lockNowCustomPackages: Set<String> = emptySet(), // blocklist targets
    val lockNowAllowedPackages: Set<String> = emptySet(), // dedicated allowlist essentials so switching modes remembers both lists
    val mindfulPauseEnabled: Boolean = true,
    val mindfulPauseThreshold: Int = 10, // trigger calm pause when timed app opened > 10 times today
    val mindfulPauseDurationSec: Int = 5, // 5-second breathing pause
    val strictModeEnabled: Boolean = false,
    val defaultBlockSec: Int = 5 * 60,
    val defaultGraceSec: Int = 15,
    val defaultCooldownSec: Int = 15 * 60,
    val defaultDailyPasses: Int = 2,
    val defaultEmergencyExtensionSec: Int = 3 * 60,
    val defaultReminderMode: ReminderMode = ReminderMode.NOTIFICATION_AND_HAPTIC,
    val defaultReminderLeadTimesSec: List<Int> = listOf(60, 15),
    val dailyResetMinute: Int = 0, // 00:00
    val weeklySummaryEnabled: Boolean = true,
    val weeklySummaryDayOfWeek: Int = 7, // ISO 1=Mon .. 7=Sun
    val weeklySummaryHour: Int = 20,
    val weeklySummaryMinute: Int = 0,
    val excludedScreenTimePackages: Set<String> = emptySet(),
    val pinnedWidgetPackages: List<String> = emptyList(),
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val onboardingCompleted: Boolean = false,
    val enforcementMode: EnforcementMode = EnforcementMode.ACCESSIBILITY
)

@Immutable
data class PermissionHealth(
    val usageAccessGranted: Boolean,
    val accessibilityEnabled: Boolean,
    val notificationsGranted: Boolean,
    val overlayGranted: Boolean = false,
    val enforcementMode: EnforcementMode = EnforcementMode.ACCESSIBILITY
) {
    val allCoreGranted: Boolean
        get() = usageAccessGranted &&
            (enforcementMode == EnforcementMode.BANKING_SAFE || accessibilityEnabled)

    val allGranted: Boolean
        get() = allCoreGranted && notificationsGranted

    val grantedCount: Int
        get() = if (enforcementMode == EnforcementMode.BANKING_SAFE) {
            (if (usageAccessGranted) 1 else 0) +
                (if (overlayGranted) 1 else 0) +
                (if (notificationsGranted) 1 else 0)
        } else {
            (if (usageAccessGranted) 1 else 0) +
                (if (accessibilityEnabled) 1 else 0) +
                (if (notificationsGranted) 1 else 0)
        }
}

fun formatDurationShort(totalSec: Int): String {
    val clamped = totalSec.coerceAtLeast(0)
    val hours = clamped / 3600
    val mins = (clamped % 3600) / 60
    val secs = clamped % 60
    return when {
        hours > 0 && mins > 0 -> "${hours}h ${mins}m"
        hours > 0 -> "${hours}h"
        mins > 0 -> "${mins}m"
        else -> "${secs}s"
    }
}

fun formatDurationClock(totalSec: Int): String {
    val clamped = totalSec.coerceAtLeast(0)
    val hours = clamped / 3600
    val mins = (clamped % 3600) / 60
    val secs = clamped % 60
    return if (hours > 0) {
        String.format("%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format("%02d:%02d", mins, secs)
    }
}

fun parseLeadTimesCsv(csv: String): List<Int> =
    csv.split(",")
        .mapNotNull { it.trim().toIntOrNull() }
        .filter { it > 0 }
        .distinct()
        .sortedDescending()

fun formatLeadTimesCsv(values: List<Int>): String =
    values.filter { it > 0 }.distinct().sortedDescending().joinToString(",")
