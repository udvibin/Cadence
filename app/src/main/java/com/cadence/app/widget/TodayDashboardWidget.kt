package com.cadence.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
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
import com.cadence.app.CadenceContainer
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.MainActivity

class TodayDashboardWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayDashboardWidget()
}

private data class WidgetAppRow(
    val packageName: String,
    val label: String,
    val detailText: String,
    val isLocked: Boolean
)

private data class TodayWidgetSnapshot(
    val totalTodaySec: Int = 0,
    val totalOpens: Int = 0,
    val rows: List<WidgetAppRow> = emptyList()
)

class TodayDashboardWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, TALL_SIZE)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as? CadenceApp)?.container
        val initialSettings = if (container != null) {
            container.awaitInitialHydration()
            container.settingsStore.getCurrent()
        } else {
            GlobalSettings()
        }
        val initialSnapshot = if (container != null) {
            loadSnapshot(container, initialSettings)
        } else {
            TodayWidgetSnapshot()
        }

        provideContent {
            // Live reactive collection inside provideContent so tapping Focus on the widget
            // OR toggling inside Cadence updates color & lock statuses instantaneously!
            val settings by (container?.settingsStore?.settingsFlow?.collectAsState(initial = initialSettings)
                ?: remember { mutableStateOf(initialSettings) })
            val revision by (container?.engineRevision?.collectAsState()
                ?: remember { mutableStateOf(0L) })
            var snapshot by remember { mutableStateOf(initialSnapshot) }

            LaunchedEffect(settings, revision) {
                if (container != null) {
                    snapshot = loadSnapshot(container, settings)
                }
            }

            val nowMs = System.currentTimeMillis()
            val isFocusActive = settings.lockNowActive &&
                (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs!! > nowMs)
            val focusRemainingSec = settings.lockNowUntilEpochMs?.let {
                ((it - nowMs) / 1000L).toInt().coerceAtLeast(0)
            }

            GlanceTheme {
                TodayDashboardContent(
                    context = context,
                    totalTodaySec = snapshot.totalTodaySec,
                    totalOpens = snapshot.totalOpens,
                    isFocusActive = isFocusActive,
                    focusRemainingSec = focusRemainingSec,
                    focusDefaultDurationMin = settings.focusDefaultDurationMin,
                    rows = snapshot.rows
                )
            }
        }
    }

    private suspend fun loadSnapshot(
        container: CadenceContainer,
        settings: GlobalSettings
    ): TodayWidgetSnapshot {
        val todaySummary = container.screenTime.getTodaySummary(
            dailyResetMinute = settings.dailyResetMinute,
            excludedPackages = settings.excludedScreenTimePackages
        )
        val totalTodaySec = todaySummary.totalForegroundSec
        val totalOpens = todaySummary.appStats.sumOf {
            maxOf(it.launchCount, container.sessionEngine.getDailyUsage(it.packageName).openCount)
        }
        val usageMap = todaySummary.appStats.associateBy { it.packageName }

        val rows = ArrayList<WidgetAppRow>(4)
        val seen = HashSet<String>()
        val rules = container.database.appRuleDao().getAll()
            .filter { it.isEnabled }
            .sortedWith(
                compareByDescending<com.cadence.app.data.db.AppRuleEntity> { it.pinToWidget }
                    .thenByDescending { usageMap[it.packageName]?.totalForegroundSec ?: 0 }
            )

        for (rule in rules) {
            if (rows.size >= 4) break
            seen.add(rule.packageName)
            val usedSec = maxOf(
                container.sessionEngine.getDailyUsage(rule.packageName).totalForegroundSec,
                usageMap[rule.packageName]?.totalForegroundSec ?: 0
            )
            val opens = maxOf(
                container.sessionEngine.getDailyUsage(rule.packageName).openCount,
                usageMap[rule.packageName]?.launchCount ?: 0
            )
            val status = container.sessionEngine.evaluateLockStatus(rule.packageName)
            val detail = when {
                status.isLocked -> "${formatDurationShort(usedSec)} · Locked"
                rule.dailyLimitSec != null -> "${formatDurationShort(usedSec)} / ${formatDurationShort(rule.dailyLimitSec)}"
                opens > 0 -> "${formatDurationShort(usedSec)} · ${opens}×"
                else -> formatDurationShort(usedSec)
            }
            rows.add(
                WidgetAppRow(
                    packageName = rule.packageName,
                    label = container.installedApps.getAppLabel(rule.packageName),
                    detailText = detail,
                    isLocked = status.isLocked
                )
            )
        }

        for (stat in todaySummary.appStats) {
            if (rows.size >= 4) break
            if (!seen.add(stat.packageName)) continue
            val opens = maxOf(
                stat.launchCount,
                container.sessionEngine.getDailyUsage(stat.packageName).openCount
            )
            val status = container.sessionEngine.evaluateLockStatus(stat.packageName)
            val detail = when {
                status.isLocked -> "${formatDurationShort(stat.totalForegroundSec)} · Locked"
                opens > 0 -> "${formatDurationShort(stat.totalForegroundSec)} · ${opens}×"
                else -> formatDurationShort(stat.totalForegroundSec)
            }
            rows.add(
                WidgetAppRow(
                    packageName = stat.packageName,
                    label = stat.label,
                    detailText = detail,
                    isLocked = status.isLocked
                )
            )
        }

        return TodayWidgetSnapshot(
            totalTodaySec = totalTodaySec,
            totalOpens = totalOpens,
            rows = rows
        )
    }

    companion object {
        private val COMPACT_SIZE = DpSize(240.dp, 120.dp)
        private val TALL_SIZE = DpSize(240.dp, 240.dp)
    }
}

@Composable
private fun TodayDashboardContent(
    context: Context,
    totalTodaySec: Int,
    totalOpens: Int,
    isFocusActive: Boolean,
    focusRemainingSec: Int?,
    focusDefaultDurationMin: Int,
    rows: List<WidgetAppRow>
) {
    // 4x2 slots (~165-215dp tall) show 3 spacious rows with zero clipping; 4x3+ (>= 235dp) shows 4 rows
    val isTall = LocalSize.current.height >= 235.dp
    val visibleRows = rows.take(if (isTall) 4 else 3)

    val openHomeIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    // Whole widget shifts dramatically into Focus Indigo when Focus mode is active
    val cardBg = if (isFocusActive) {
        ColorProvider(day = Color(0xFF3330B8), night = Color(0xFF3B38C9))
    } else {
        ColorProvider(day = Color(0xFFFAF8F3), night = Color(0xFF141824))
    }
    val titleFg = if (isFocusActive) {
        ColorProvider(day = Color.White, night = Color.White)
    } else {
        ColorProvider(day = Color(0xFF16181D), night = Color(0xFFF5F4F0))
    }
    val subFg = if (isFocusActive) {
        ColorProvider(day = Color(0xFFDADDFD), night = Color(0xFFDADDFD))
    } else {
        ColorProvider(day = Color(0xFF61646F), night = Color(0xFF949AB0))
    }
    val dividerColor = if (isFocusActive) {
        ColorProvider(day = Color(0x33FFFFFF), night = Color(0x33FFFFFF))
    } else {
        ColorProvider(day = Color(0x1816181D), night = Color(0x22FFFFFF))
    }
    val focusBtnBg = if (isFocusActive) {
        ColorProvider(day = Color.White, night = Color.White)
    } else {
        ColorProvider(day = Color(0xFF161922), night = Color(0xFF433FD8))
    }
    val focusBtnFg = if (isFocusActive) {
        ColorProvider(day = Color(0xFF3330B8), night = Color(0xFF3B38C9))
    } else {
        ColorProvider(day = Color.White, night = Color.White)
    }
    val lockedFg = if (isFocusActive) {
        ColorProvider(day = Color(0xFFFFD6E0), night = Color(0xFFFFD6E0))
    } else {
        ColorProvider(day = Color(0xFFE11D48), night = Color(0xFFFB7185))
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(24.dp)
            .background(cardBg)
            .clickable(actionStartActivity(openHomeIntent))
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        // Editorial Top Row: Big Screen Time + Clear 1-tap Focus Toggle (no extra bubbles)
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                val eyebrow = when {
                    isFocusActive && focusRemainingSec != null ->
                        "FOCUS ACTIVE · ${formatDurationShort(focusRemainingSec).uppercase()} LEFT"
                    isFocusActive -> "FOCUS ACTIVE"
                    totalOpens > 0 -> "TODAY · $totalOpens OPENS"
                    else -> "CADENCE TODAY"
                }
                Text(
                    text = eyebrow,
                    style = TextStyle(
                        color = subFg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
                Text(
                    text = formatDurationShort(totalTodaySec),
                    style = TextStyle(
                        color = titleFg,
                        fontSize = if (isTall) 32.sp else 28.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
            }

            Box(
                modifier = GlanceModifier
                    .cornerRadius(14.dp)
                    .background(focusBtnBg)
                    .clickable(actionRunCallback<ToggleLockNowAction>())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                val btnLabel = when {
                    isFocusActive -> "End"
                    focusDefaultDurationMin > 0 -> "Focus · ${formatDurationShort(focusDefaultDurationMin * 60)}"
                    else -> "Focus"
                }
                Text(
                    text = btnLabel,
                    style = TextStyle(
                        color = focusBtnFg,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(10.dp))

        // Crisp hairline divider
        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(1.dp)
                .background(dividerColor)
        ) {}

        Spacer(modifier = GlanceModifier.defaultWeight())

        // Clean Typographic Top-App Rows (zero badge bubbles)
        if (visibleRows.isEmpty()) {
            Text(
                text = "Tap to open Cadence",
                style = TextStyle(color = subFg, fontSize = 14.sp)
            )
            Spacer(modifier = GlanceModifier.defaultWeight())
        } else {
            Column(modifier = GlanceModifier.fillMaxWidth()) {
                visibleRows.forEach { row ->
                    val editIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(MainActivity.EXTRA_EDIT_PACKAGE, row.packageName)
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
                        Spacer(modifier = GlanceModifier.width(10.dp))
                        Text(
                            text = row.detailText,
                            style = TextStyle(
                                color = if (row.isLocked) lockedFg else subFg,
                                fontSize = 14.sp,
                                fontWeight = if (row.isLocked) FontWeight.Bold else FontWeight.Normal
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(modifier = GlanceModifier.defaultWeight())
        }
    }
}
