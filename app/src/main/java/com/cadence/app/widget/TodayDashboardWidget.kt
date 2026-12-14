package com.cadence.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider as GlanceColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.cadence.app.CadenceApp
import com.cadence.app.domain.LockReason
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.MainActivity

class TodayDashboardWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayDashboardWidget()
}

private data class WidgetAppRow(
    val packageName: String,
    val label: String,
    val usageText: String,
    val badgeText: String,
    val isLocked: Boolean
)

class TodayDashboardWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, TALL_SIZE)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as? CadenceApp
        var totalTodaySec = 0
        var totalOpens = 0
        var isFocusActive = false
        var focusRemainingSec: Int? = null
        var focusScopeText = ""
        val rows = ArrayList<WidgetAppRow>()

        if (app != null) {
            val container = app.container
            container.awaitInitialHydration()
            val settings = container.settingsStore.getCurrent()
            val nowMs = System.currentTimeMillis()
            isFocusActive = settings.lockNowActive &&
                (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs > nowMs)
            focusRemainingSec = settings.lockNowUntilEpochMs?.let {
                ((it - nowMs) / 1000L).toInt().coerceAtLeast(0)
            }

            val todaySummary = container.screenTime.getTodaySummary(
                dailyResetMinute = settings.dailyResetMinute,
                excludedPackages = settings.excludedScreenTimePackages
            )
            totalTodaySec = todaySummary.totalForegroundSec
            totalOpens = todaySummary.appStats.sumOf {
                maxOf(it.launchCount, container.sessionEngine.getDailyUsage(it.packageName).openCount)
            }
            val usageMap = todaySummary.appStats.associateBy { it.packageName }

            val rules = container.database.appRuleDao().getAll()
                .filter { it.isEnabled }
                .sortedWith(
                    compareByDescending<com.cadence.app.data.db.AppRuleEntity> { it.pinToWidget }
                        .thenByDescending { usageMap[it.packageName]?.totalForegroundSec ?: 0 }
                )

            focusScopeText = if (settings.lockNowAllowlistMode) {
                "Allow ${settings.lockNowAllowedPackages.size}"
            } else {
                val count = if (settings.lockNowCustomPackages.isNotEmpty()) settings.lockNowCustomPackages.size else rules.size
                "$count app${if (count == 1) "" else "s"}"
            }

            if (rules.isNotEmpty()) {
                for (rule in rules.take(3)) {
                    val usedSec = maxOf(
                        container.sessionEngine.getDailyUsage(rule.packageName).totalForegroundSec,
                        usageMap[rule.packageName]?.totalForegroundSec ?: 0
                    )
                    val status = container.sessionEngine.evaluateLockStatus(rule.packageName)
                    val badge = when {
                        status.isLocked && status.reason == LockReason.COOLDOWN -> {
                            val rem = status.unlockAtEpochMs?.let { ((it - nowMs) / 1000L).toInt().coerceAtLeast(0) }
                            if (rem != null) "CD ${formatDurationShort(rem)}" else "Cooldown"
                        }
                        status.isLocked && status.reason == LockReason.DAILY_LIMIT -> "Cap"
                        status.isLocked -> "Locked"
                        rule.sessionBlockSec != null -> "${formatDurationShort(rule.sessionBlockSec)} blk"
                        else -> "Paced"
                    }
                    val usageText = if (rule.dailyLimitSec != null) {
                        "${formatDurationShort(usedSec)}/${formatDurationShort(rule.dailyLimitSec)}"
                    } else {
                        formatDurationShort(usedSec)
                    }
                    rows.add(
                        WidgetAppRow(
                            packageName = rule.packageName,
                            label = container.installedApps.getAppLabel(rule.packageName),
                            usageText = usageText,
                            badgeText = badge,
                            isLocked = status.isLocked
                        )
                    )
                }
            } else {
                for (stat in todaySummary.appStats.take(3)) {
                    val openStr = if (stat.launchCount > 0) "${stat.launchCount}×" else ""
                    rows.add(
                        WidgetAppRow(
                            packageName = stat.packageName,
                            label = stat.label,
                            usageText = formatDurationShort(stat.totalForegroundSec),
                            badgeText = openStr.ifEmpty { "Today" },
                            isLocked = false
                        )
                    )
                }
            }
        }

        provideContent {
            GlanceTheme {
                TodayDashboardContent(
                    context = context,
                    totalTodaySec = totalTodaySec,
                    totalOpens = totalOpens,
                    isFocusActive = isFocusActive,
                    focusRemainingSec = focusRemainingSec,
                    focusScopeText = focusScopeText,
                    rows = rows
                )
            }
        }
    }

    companion object {
        private val COMPACT_SIZE = DpSize(240.dp, 120.dp)
        private val TALL_SIZE = DpSize(240.dp, 200.dp)
    }
}

@Composable
private fun TodayDashboardContent(
    context: Context,
    totalTodaySec: Int,
    totalOpens: Int,
    isFocusActive: Boolean,
    focusRemainingSec: Int?,
    focusScopeText: String,
    rows: List<WidgetAppRow>
) {
    val isTall = LocalSize.current.height >= 190.dp
    val visibleRows = rows.take(if (isTall) 3 else 2)

    val openHomeIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    val cardBg = ColorProvider(day = Color(0xFFFAF8F3), night = Color(0xFF141824))
    val titleFg = ColorProvider(day = Color(0xFF16181D), night = Color(0xFFF5F4F0))
    val subFg = ColorProvider(day = Color(0xFF61646F), night = Color(0xFF9096A8))
    val pillBg = if (isFocusActive) {
        ColorProvider(day = Color(0xFF2D2A8A), night = Color(0xFF34319E))
    } else {
        ColorProvider(day = Color(0xFF161922), night = Color(0xFF232A3E))
    }
    val pillFg = ColorProvider(day = Color.White, night = Color.White)
    val chipBg = ColorProvider(day = Color(0xFFEBE6DC), night = Color(0xFF1E2436))
    val chipFg = ColorProvider(day = Color(0xFF16181D), night = Color(0xFFE6E8F0))

    // Whole widget background launches Cadence cleanly; dedicated buttons handle interactive Focus
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(24.dp)
            .background(cardBg)
            .clickable(actionStartActivity(openHomeIntent))
            .padding(horizontal = 16.dp, vertical = if (isTall) 16.dp else 12.dp)
    ) {
        // Spacious Top Header: Large Today Time + Opens + Responsive Focus Toggle
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                val eyebrow = if (totalOpens > 0) "TODAY · $totalOpens OPENS" else "CADENCE TODAY"
                Text(
                    text = eyebrow,
                    style = TextStyle(
                        color = subFg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1
                )
                Text(
                    text = formatDurationShort(totalTodaySec),
                    style = TextStyle(
                        color = titleFg,
                        fontSize = if (isTall) 28.sp else 24.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
            }

            Box(
                modifier = GlanceModifier
                    .cornerRadius(50.dp)
                    .background(pillBg)
                    .clickable(actionRunCallback<ToggleLockNowAction>())
                    .padding(horizontal = 16.dp, vertical = if (isTall) 10.dp else 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isFocusActive) "Unlock" else "Focus",
                    style = TextStyle(
                        color = pillFg,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
        }

        Spacer(modifier = GlanceModifier.defaultWeight())

        // Expanded Middle Section: Larger, Legible Top Apps
        if (visibleRows.isEmpty()) {
            Text(
                text = "Tap to open Cadence and pace your apps",
                style = TextStyle(color = subFg, fontSize = 14.sp)
            )
        } else {
            Column(modifier = GlanceModifier.fillMaxWidth()) {
                visibleRows.forEach { row ->
                    val editIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(MainActivity.EXTRA_EDIT_PACKAGE, row.packageName)
                    }
                    val badgeBg = if (row.isLocked) {
                        ColorProvider(day = Color(0xFFFFEBF0), night = Color(0xFF4C0519))
                    } else {
                        ColorProvider(day = Color(0xFFEAE8FF), night = Color(0xFF1E1B4B))
                    }
                    val badgeFg = if (row.isLocked) {
                        ColorProvider(day = Color(0xFFE11D48), night = Color(0xFFFB7185))
                    } else {
                        ColorProvider(day = Color(0xFF3A36B3), night = Color(0xFF818CF8))
                    }
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .clickable(actionStartActivity(editIntent))
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = row.label,
                            style = TextStyle(
                                color = titleFg,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 1,
                            modifier = GlanceModifier.defaultWeight()
                        )
                        Spacer(modifier = GlanceModifier.width(8.dp))
                        Text(
                            text = row.usageText,
                            style = TextStyle(color = subFg, fontSize = 14.sp),
                            maxLines = 1
                        )
                        Spacer(modifier = GlanceModifier.width(8.dp))
                        Box(
                            modifier = GlanceModifier
                                .cornerRadius(50.dp)
                                .background(badgeBg)
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = row.badgeText,
                                style = TextStyle(
                                    color = badgeFg,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = GlanceModifier.defaultWeight())

        // Interactive Bottom Focus Strip (1-tap timed Focus right on the widget!)
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isFocusActive) {
                val activeLabel = if (focusRemainingSec != null) {
                    "Focus · ${formatDurationShort(focusRemainingSec)} left"
                } else {
                    "Focus active · $focusScopeText"
                }
                Text(
                    text = activeLabel,
                    style = TextStyle(
                        color = ColorProvider(day = Color(0xFF3A36B3), night = Color(0xFF818CF8)),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight()
                )
                Spacer(modifier = GlanceModifier.width(8.dp))
                Box(
                    modifier = GlanceModifier
                        .cornerRadius(12.dp)
                        .background(chipBg)
                        .clickable(
                            actionRunCallback<ExtendLockNowAction>(
                                actionParametersOf(ExtendLockNowAction.KEY_MINUTES to 15)
                            )
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "+15m",
                        style = TextStyle(color = chipFg, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    )
                }
            } else {
                DashboardFocusChip("25m", 25, chipBg, chipFg, GlanceModifier.defaultWeight())
                Spacer(modifier = GlanceModifier.width(6.dp))
                DashboardFocusChip("45m", 45, chipBg, chipFg, GlanceModifier.defaultWeight())
                Spacer(modifier = GlanceModifier.width(6.dp))
                DashboardFocusChip("1h", 60, chipBg, chipFg, GlanceModifier.defaultWeight())
                Spacer(modifier = GlanceModifier.width(6.dp))
                DashboardFocusChip("∞", 0, chipBg, chipFg, GlanceModifier.defaultWeight())
            }
        }
    }
}

@Composable
private fun DashboardFocusChip(
    label: String,
    minutes: Int,
    bg: GlanceColorProvider,
    fg: GlanceColorProvider,
    modifier: GlanceModifier = GlanceModifier
) {
    Box(
        modifier = modifier
            .cornerRadius(12.dp)
            .background(bg)
            .clickable(
                actionRunCallback<TimedLockNowAction>(
                    actionParametersOf(TimedLockNowAction.KEY_MINUTES to minutes)
                )
            )
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = TextStyle(color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
    }
}
