package com.cadence.app.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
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
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.cadence.app.CadenceApp
import com.cadence.app.CadenceContainer
import com.cadence.app.R
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.MainActivity

class TodayDashboardWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayDashboardWidget()
}

private data class WidgetAppRow(
    val packageName: String,
    val label: String,
    val metaText: String,
    val isLocked: Boolean,
    val iconBitmap: Bitmap?
)

private data class TodayWidgetSnapshot(
    val totalTodaySec: Int = 0,
    val totalOpens: Int = 0,
    val rows: List<WidgetAppRow> = emptyList()
)

class TodayDashboardWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(
        setOf(SQUARE_SIZE, WIDE_SIZE, TALL_SIZE)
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

        // Modelled after Digital Wellbeing: show top used apps today (pinned apps first),
        // complete with real app icons, durations, and clear per-app open counts.
        val rows = ArrayList<WidgetAppRow>(4)
        val seen = HashSet<String>()

        val pinnedRules = container.database.appRuleDao().getAll()
            .filter { it.isEnabled && it.pinToWidget }
            .sortedByDescending { usageMap[it.packageName]?.totalForegroundSec ?: 0 }

        for (rule in pinnedRules) {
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
            val meta = formatAppMeta(usedSec, opens, status.isLocked)
            rows.add(
                WidgetAppRow(
                    packageName = rule.packageName,
                    label = container.installedApps.getAppLabel(rule.packageName),
                    metaText = meta,
                    isLocked = status.isLocked,
                    iconBitmap = container.installedApps.loadWidgetIconBitmap(rule.packageName)
                )
            )
        }

        for (stat in todaySummary.appStats) {
            if (rows.size >= 4) break
            if (!seen.add(stat.packageName)) continue
            val usedSec = maxOf(
                stat.totalForegroundSec,
                container.sessionEngine.getDailyUsage(stat.packageName).totalForegroundSec
            )
            val opens = maxOf(
                stat.launchCount,
                container.sessionEngine.getDailyUsage(stat.packageName).openCount
            )
            val status = container.sessionEngine.evaluateLockStatus(stat.packageName)
            rows.add(
                WidgetAppRow(
                    packageName = stat.packageName,
                    label = stat.label,
                    metaText = formatAppMeta(usedSec, opens, status.isLocked),
                    isLocked = status.isLocked,
                    iconBitmap = container.installedApps.loadWidgetIconBitmap(stat.packageName)
                )
            )
        }

        return TodayWidgetSnapshot(
            totalTodaySec = totalTodaySec,
            totalOpens = totalOpens,
            rows = rows
        )
    }

    private fun formatAppMeta(usedSec: Int, opens: Int, isLocked: Boolean): String {
        val dur = formatDurationShort(usedSec)
        return when {
            isLocked -> "$dur · Locked"
            opens > 0 -> "$dur · $opens ${if (opens == 1) "open" else "opens"}"
            else -> dur
        }
    }

    companion object {
        private val SQUARE_SIZE = DpSize(150.dp, 120.dp)
        private val WIDE_SIZE = DpSize(240.dp, 120.dp)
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
    rows: List<WidgetAppRow>
) {
    val size = LocalSize.current
    val isWide = size.width >= 215.dp
    val isTall = size.height >= 235.dp
    val visibleRows = rows.take(if (isTall) 4 else 3)

    val openHomeIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    // Whole widget shifts into Focus Indigo when Focus mode is active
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

    // Digital Wellbeing-style per-app vertical bar palette (matches Home donut ring)
    val barColors = if (isFocusActive) {
        listOf(
            ColorProvider(day = Color(0xFFA5B4FC), night = Color(0xFFA5B4FC)),
            ColorProvider(day = Color(0xFF5EEAD4), night = Color(0xFF5EEAD4)),
            ColorProvider(day = Color(0xFFFCD34D), night = Color(0xFFFCD34D)),
            ColorProvider(day = Color(0xFFFDA4AF), night = Color(0xFFFDA4AF))
        )
    } else {
        listOf(
            ColorProvider(day = Color(0xFF4F46E5), night = Color(0xFF818CF8)),
            ColorProvider(day = Color(0xFF0F9D85), night = Color(0xFF34D399)),
            ColorProvider(day = Color(0xFFD97706), night = Color(0xFFFBBF24)),
            ColorProvider(day = Color(0xFFE11D48), night = Color(0xFFFB7185))
        )
    }

    val opensLabel = "$totalOpens app ${if (totalOpens == 1) "open" else "opens"}"

    if (!isWide) {
        // Compact 2x2 Digital Wellbeing-style card: Screen time + app opens + Focus button
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(24.dp)
                .background(cardBg)
                .clickable(actionStartActivity(openHomeIntent))
                .padding(16.dp)
        ) {
            Text(
                text = if (isFocusActive) "Focus active" else "Screen time",
                style = TextStyle(color = subFg, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                maxLines = 1
            )
            Spacer(modifier = GlanceModifier.height(4.dp))
            Text(
                text = formatDurationShort(totalTodaySec),
                style = TextStyle(color = titleFg, fontSize = 28.sp, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
            Text(
                text = if (isFocusActive && focusRemainingSec != null) {
                    "${formatDurationShort(focusRemainingSec)} left"
                } else {
                    opensLabel
                },
                style = TextStyle(color = subFg, fontSize = 12.sp),
                maxLines = 1
            )

            Spacer(modifier = GlanceModifier.defaultWeight())

            FocusActionButton(
                isFocusActive = isFocusActive,
                bg = focusBtnBg,
                fg = focusBtnFg,
                modifier = GlanceModifier.fillMaxWidth()
            )
        }
        return
    }

    // Iconic 4x2 / 4x3 Digital Wellbeing two-column Screen Time layout:
    // Left: Screen time total + explicit "X app opens" + clean 1-tap Focus button
    // Right: Top 3 (or 4) apps with color indicator bar, real app icon, name, and time · opens
    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(24.dp)
            .background(cardBg)
            .clickable(actionStartActivity(openHomeIntent))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left Column: Screen time summary + Focus control
        Column(
            modifier = GlanceModifier
                .width(126.dp)
                .fillMaxHeight()
        ) {
            Text(
                text = if (isFocusActive) "Focus active" else "Screen time",
                style = TextStyle(
                    color = subFg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 1
            )
            Spacer(modifier = GlanceModifier.height(2.dp))
            Text(
                text = formatDurationShort(totalTodaySec),
                style = TextStyle(
                    color = titleFg,
                    fontSize = if (isTall) 30.sp else 27.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            Spacer(modifier = GlanceModifier.height(2.dp))
            Text(
                text = if (isFocusActive && focusRemainingSec != null) {
                    "${formatDurationShort(focusRemainingSec)} left"
                } else {
                    opensLabel
                },
                style = TextStyle(color = subFg, fontSize = 12.sp),
                maxLines = 1
            )

            Spacer(modifier = GlanceModifier.defaultWeight())

            FocusActionButton(
                isFocusActive = isFocusActive,
                bg = focusBtnBg,
                fg = focusBtnFg,
                modifier = GlanceModifier.fillMaxWidth()
            )
        }

        Spacer(modifier = GlanceModifier.width(14.dp))

        // Right Column: Top Apps with Digital Wellbeing color bar + real app icon + time & opens
        Column(
            modifier = GlanceModifier
                .defaultWeight()
                .fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (visibleRows.isEmpty()) {
                Text(
                    text = "No usage yet today",
                    style = TextStyle(color = subFg, fontSize = 13.sp)
                )
            } else {
                visibleRows.forEachIndexed { idx, row ->
                    val editIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(MainActivity.EXTRA_EDIT_PACKAGE, row.packageName)
                    }
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .clickable(actionStartActivity(editIntent))
                            .padding(vertical = if (isTall) 5.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Signature Digital Wellbeing colored indicator bar
                        Box(
                            modifier = GlanceModifier
                                .width(3.dp)
                                .height(26.dp)
                                .cornerRadius(2.dp)
                                .background(barColors[idx % barColors.size])
                        ) {}

                        Spacer(modifier = GlanceModifier.width(8.dp))

                        if (row.iconBitmap != null && !row.iconBitmap.isRecycled) {
                            Image(
                                provider = ImageProvider(row.iconBitmap),
                                contentDescription = row.label,
                                modifier = GlanceModifier.size(24.dp)
                            )
                            Spacer(modifier = GlanceModifier.width(8.dp))
                        }

                        Column(modifier = GlanceModifier.defaultWeight()) {
                            Text(
                                text = row.label,
                                style = TextStyle(
                                    color = titleFg,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                maxLines = 1
                            )
                            Text(
                                text = row.metaText,
                                style = TextStyle(
                                    color = if (row.isLocked) lockedFg else subFg,
                                    fontSize = 11.sp,
                                    fontWeight = if (row.isLocked) FontWeight.Bold else FontWeight.Normal
                                ),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FocusActionButton(
    isFocusActive: Boolean,
    bg: androidx.glance.unit.ColorProvider,
    fg: androidx.glance.unit.ColorProvider,
    modifier: GlanceModifier = GlanceModifier
) {
    Row(
        modifier = modifier
            .cornerRadius(12.dp)
            .background(bg)
            .clickable(actionRunCallback<ToggleLockNowAction>())
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_cadence_lock),
            contentDescription = null,
            colorFilter = ColorFilter.tint(fg),
            modifier = GlanceModifier.size(14.dp)
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        Text(
            text = if (isFocusActive) "End" else "Focus",
            style = TextStyle(
                color = fg,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
    }
}
