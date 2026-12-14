package com.cadence.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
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

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as? CadenceApp
        var totalTodaySec = 0
        var isLockNowActive = false
        val rows = ArrayList<WidgetAppRow>()

        if (app != null) {
            val container = app.container
            container.awaitInitialHydration()
            val settings = container.settingsStore.getCurrent()
            val nowMs = System.currentTimeMillis()
            isLockNowActive = settings.lockNowActive &&
                (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs > nowMs)

            val todaySummary = container.screenTime.getTodaySummary(
                dailyResetMinute = settings.dailyResetMinute,
                excludedPackages = settings.excludedScreenTimePackages
            )
            totalTodaySec = todaySummary.totalForegroundSec
            val usageMap = todaySummary.appStats.associateBy { it.packageName }

            val rules = container.database.appRuleDao().getAll()
                .filter { it.isEnabled }
                .sortedWith(
                    compareByDescending<com.cadence.app.data.db.AppRuleEntity> { it.pinToWidget }
                        .thenByDescending { usageMap[it.packageName]?.totalForegroundSec ?: 0 }
                )

            if (rules.isNotEmpty()) {
                for (rule in rules.take(4)) {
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
                        status.isLocked && status.reason == LockReason.DAILY_LIMIT -> "Done"
                        status.isLocked -> "Locked"
                        rule.sessionBlockSec != null -> "${formatDurationShort(rule.sessionBlockSec)} blk"
                        else -> "Open"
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
                for (stat in todaySummary.appStats.take(4)) {
                    rows.add(
                        WidgetAppRow(
                            packageName = stat.packageName,
                            label = stat.label,
                            usageText = formatDurationShort(stat.totalForegroundSec),
                            badgeText = "Track",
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
                    isLockNowActive = isLockNowActive,
                    rows = rows
                )
            }
        }
    }
}

@Composable
private fun TodayDashboardContent(
    context: Context,
    totalTodaySec: Int,
    isLockNowActive: Boolean,
    rows: List<WidgetAppRow>
) {
    val openHomeIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    val cardBg = ColorProvider(day = Color(0xFFFAF8F3), night = Color(0xFF141824))
    val titleFg = ColorProvider(day = Color(0xFF16181D), night = Color(0xFFF5F4F0))
    val subFg = ColorProvider(day = Color(0xFF61646F), night = Color(0xFF9096A8))
    val pillBg = if (isLockNowActive) {
        ColorProvider(day = Color(0xFF2D2A8A), night = Color(0xFF34319E))
    } else {
        ColorProvider(day = Color(0xFF161922), night = Color(0xFF1E2332))
    }
    val pillFg = ColorProvider(day = Color.White, night = Color.White)

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(24.dp)
            .background(cardBg)
            .padding(16.dp)
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionStartActivity(openHomeIntent))
            ) {
                Text(
                    text = "CADENCE TODAY",
                    style = TextStyle(
                        color = subFg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
                Text(
                    text = formatDurationShort(totalTodaySec),
                    style = TextStyle(
                        color = titleFg,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            Box(
                modifier = GlanceModifier
                    .cornerRadius(50.dp)
                    .background(pillBg)
                    .clickable(actionRunCallback<ToggleLockNowAction>())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isLockNowActive) "Locked" else "Lock Now",
                    style = TextStyle(
                        color = pillFg,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(10.dp))

        if (rows.isEmpty()) {
            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .clickable(actionStartActivity(openHomeIntent)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Tap to set up app timers",
                    style = TextStyle(color = subFg, fontSize = 12.sp)
                )
            }
        } else {
            rows.forEach { row ->
                val editIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_EDIT_PACKAGE, row.packageName)
                }
                val badgeBg = if (row.isLocked) {
                    ColorProvider(day = Color(0xFFFFF1F2), night = Color(0xFF4C0519))
                } else {
                    ColorProvider(day = Color(0xFFEEF2FF), night = Color(0xFF1E1B4B))
                }
                val badgeFg = if (row.isLocked) {
                    ColorProvider(day = Color(0xFFF43F5E), night = Color(0xFFFB7185))
                } else {
                    ColorProvider(day = Color(0xFF4F46E5), night = Color(0xFF818CF8))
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
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight()
                    )
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    Text(
                        text = row.usageText,
                        style = TextStyle(color = subFg, fontSize = 12.sp),
                        maxLines = 1
                    )
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    Box(
                        modifier = GlanceModifier
                            .cornerRadius(50.dp)
                            .background(badgeBg)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = row.badgeText,
                            style = TextStyle(
                                color = badgeFg,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
