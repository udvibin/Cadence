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
import androidx.glance.layout.ContentScale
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

private data class WidgetAppSlice(
    val packageName: String,
    val label: String,
    val seconds: Int,
    val opens: Int
)

private data class TodayWidgetSnapshot(
    val totalTodaySec: Int = 0,
    val topApps: List<WidgetAppSlice> = emptyList(),
    val otherSec: Int = 0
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

            val donutBitmap = remember(snapshot, isFocusActive) {
                val sliceColors = if (isFocusActive) FOCUS_SLICE_COLORS_INT else IDLE_SLICE_COLORS_INT
                val otherColor = if (isFocusActive) 0xFF475569.toInt() else 0xFF9CA3AF.toInt()
                val segs = ArrayList<Pair<Int, Int>>(4)
                snapshot.topApps.take(3).forEachIndexed { idx, app ->
                    segs.add(sliceColors[idx % sliceColors.size] to app.seconds)
                }
                if (snapshot.otherSec > 0) {
                    segs.add(otherColor to snapshot.otherSec)
                }
                WidgetGraphics.renderDonutBitmap(segs, isFocusActive = isFocusActive)
            }

            GlanceTheme {
                TodayDashboardContent(
                    context = context,
                    totalTodaySec = snapshot.totalTodaySec,
                    topApps = snapshot.topApps.take(3),
                    donutBitmap = donutBitmap,
                    isFocusActive = isFocusActive,
                    focusRemainingSec = focusRemainingSec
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
        val allSlices = todaySummary.appStats.map { stat ->
            val sec = maxOf(
                stat.totalForegroundSec,
                container.sessionEngine.getDailyUsage(stat.packageName).totalForegroundSec
            )
            val opens = maxOf(
                stat.launchCount,
                container.sessionEngine.getDailyUsage(stat.packageName).openCount
            )
            WidgetAppSlice(
                packageName = stat.packageName,
                label = stat.label,
                seconds = sec,
                opens = opens
            )
        }.sortedByDescending { it.seconds }

        val top3 = allSlices.take(3)
        val otherSec = allSlices.drop(3).sumOf { it.seconds }
        val totalSec = maxOf(todaySummary.totalForegroundSec, allSlices.sumOf { it.seconds })

        return TodayWidgetSnapshot(
            totalTodaySec = totalSec,
            topApps = top3,
            otherSec = otherSec
        )
    }

    companion object {
        private val SQUARE_SIZE = DpSize(150.dp, 120.dp)
        private val WIDE_SIZE = DpSize(240.dp, 120.dp)
        private val TALL_SIZE = DpSize(240.dp, 240.dp)

        // Exact Samsung One UI 7 Digital Wellbeing harmony (Blue, Cyan, Green)
        private val IDLE_SLICE_COLORS_INT = intArrayOf(
            0xFF3B7BF6.toInt(),
            0xFF2BB5CE.toInt(),
            0xFF4AC972.toInt()
        )
        // Codex Ultra luminous cosmic harmony (Indigo glow, Electric Cyan, Soft Violet)
        private val FOCUS_SLICE_COLORS_INT = intArrayOf(
            0xFF818CF8.toInt(),
            0xFF38BDF8.toInt(),
            0xFFC084FC.toInt()
        )
    }
}

@Composable
private fun TodayDashboardContent(
    context: Context,
    totalTodaySec: Int,
    topApps: List<WidgetAppSlice>,
    donutBitmap: Bitmap,
    isFocusActive: Boolean,
    focusRemainingSec: Int?
) {
    val size = LocalSize.current
    val isWide = size.width >= 215.dp

    val openHomeIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    // Crisp One UI frosted card when idle -> Codex Ultra cosmic glimmer & particles when Focus is on
    val cardBg = if (isFocusActive) {
        ColorProvider(day = Color(0xFF0E122B), night = Color(0xFF0E122B))
    } else {
        ColorProvider(day = Color(0xFFECF0F5), night = Color(0xFF161B26))
    }
    val titleFg = if (isFocusActive) {
        ColorProvider(day = Color.White, night = Color.White)
    } else {
        ColorProvider(day = Color(0xFF14171F), night = Color(0xFFF5F6FA))
    }
    val subFg = if (isFocusActive) {
        ColorProvider(day = Color(0xFFCBD5E1), night = Color(0xFFCBD5E1))
    } else {
        ColorProvider(day = Color(0xFF525B6B), night = Color(0xFF9AA3B5))
    }
    val activeAccentFg = ColorProvider(day = Color(0xFF7DD3FC), night = Color(0xFF7DD3FC))
    val focusCenterBg = if (isFocusActive) {
        ColorProvider(day = Color.White, night = Color.White)
    } else {
        ColorProvider(day = Color(0xFFDCE3EE), night = Color(0xFF242C3F))
    }
    val focusCenterFg = if (isFocusActive) {
        ColorProvider(day = Color(0xFF25228B), night = Color(0xFF25228B))
    } else {
        ColorProvider(day = Color(0xFF14171F), night = Color(0xFFF5F6FA))
    }
    val refreshBg = if (isFocusActive) {
        ColorProvider(day = Color(0x28FFFFFF), night = Color(0x28FFFFFF))
    } else {
        ColorProvider(day = Color(0x2014171F), night = Color(0x24FFFFFF))
    }
    val refreshFg = if (isFocusActive) {
        ColorProvider(day = Color(0xFFE0E7FF), night = Color(0xFFE0E7FF))
    } else {
        ColorProvider(day = Color(0xFF525B6B), night = Color(0xFF9AA3B5))
    }

    val barColors = if (isFocusActive) {
        listOf(
            ColorProvider(day = Color(0xFF818CF8), night = Color(0xFF818CF8)),
            ColorProvider(day = Color(0xFF38BDF8), night = Color(0xFF38BDF8)),
            ColorProvider(day = Color(0xFFC084FC), night = Color(0xFFC084FC))
        )
    } else {
        listOf(
            ColorProvider(day = Color(0xFF3B7BF6), night = Color(0xFF60A5FA)),
            ColorProvider(day = Color(0xFF2BB5CE), night = Color(0xFF38BDF8)),
            ColorProvider(day = Color(0xFF4AC972), night = Color(0xFF4ADE80))
        )
    }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(26.dp)
            .background(cardBg)
            .clickable(actionStartActivity(openHomeIntent))
    ) {
        // Codex Ultra Mode cosmic nebula glimmer & starry particles when Focus is active
        if (isFocusActive) {
            Image(
                provider = ImageProvider(WidgetGraphics.getUltraFocusBackground()),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = GlanceModifier.fillMaxSize()
            )
        }

        if (!isWide) {
            // Compact 2x2: Screen time + Focus button (no lock icon)
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isFocusActive) {
                        Box(
                            modifier = GlanceModifier
                                .size(7.dp)
                                .cornerRadius(50.dp)
                                .background(activeAccentFg)
                        ) {}
                        Spacer(modifier = GlanceModifier.width(6.dp))
                    }
                    Text(
                        text = if (isFocusActive) "Focus on" else "Screen time",
                        style = TextStyle(
                            color = if (isFocusActive) activeAccentFg else subFg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                }
                Spacer(modifier = GlanceModifier.height(4.dp))
                Text(
                    text = formatDurationSpaced(totalTodaySec),
                    style = TextStyle(
                        color = titleFg,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1
                )
                if (isFocusActive && focusRemainingSec != null) {
                    Text(
                        text = "${formatDurationShort(focusRemainingSec)} left",
                        style = TextStyle(color = subFg, fontSize = 12.sp),
                        maxLines = 1
                    )
                }

                Spacer(modifier = GlanceModifier.defaultWeight())

                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .cornerRadius(50.dp)
                        .background(focusCenterBg)
                        .clickable(actionRunCallback<ToggleLockNowAction>())
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isFocusActive) "End Focus" else "Focus",
                        style = TextStyle(
                            color = focusCenterFg,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
            }
            return@Box
        }

        // Exact Samsung One UI 7 Digital Wellbeing 4x2 layout:
        // Left: Screen time, airy total, compact top-3 list with colored bars + time & opens
        // Right: Segmented donut ring with clean centered Focus button (no lock icon) + tiny refresh top-right
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(start = 20.dp, top = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Column: Screen time + Top 3 apps with open counts
            Column(
                modifier = GlanceModifier
                    .defaultWeight()
                    .fillMaxHeight()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isFocusActive) {
                        Box(
                            modifier = GlanceModifier
                                .size(7.dp)
                                .cornerRadius(50.dp)
                                .background(activeAccentFg)
                        ) {}
                        Spacer(modifier = GlanceModifier.width(6.dp))
                    }
                    val topLabel = when {
                        isFocusActive && focusRemainingSec != null ->
                            "Focus · ${formatDurationShort(focusRemainingSec)} left"
                        isFocusActive -> "Focus active"
                        else -> "Screen time"
                    }
                    Text(
                        text = topLabel,
                        style = TextStyle(
                            color = if (isFocusActive) activeAccentFg else subFg,
                            fontSize = 13.sp,
                            fontWeight = if (isFocusActive) FontWeight.Bold else FontWeight.Normal
                        ),
                        maxLines = 1
                    )
                }

                Spacer(modifier = GlanceModifier.height(2.dp))

                Text(
                    text = formatDurationSpaced(totalTodaySec),
                    style = TextStyle(
                        color = titleFg,
                        fontSize = 29.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1
                )

                Spacer(modifier = GlanceModifier.defaultWeight())

                // Top 3 Apps — crisp compact Digital Wellbeing vertical bars + name + time + opens
                if (topApps.isEmpty()) {
                    Text(
                        text = "No usage yet today",
                        style = TextStyle(color = subFg, fontSize = 12.sp),
                        maxLines = 1
                    )
                } else {
                    Column(modifier = GlanceModifier.fillMaxWidth()) {
                        topApps.forEachIndexed { idx, app ->
                            val editIntent = Intent(context, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                putExtra(MainActivity.EXTRA_EDIT_PACKAGE, app.packageName)
                            }
                            val durStr = formatDurationShort(app.seconds)
                            val opensStr = if (app.opens > 0) " · ${app.opens}×" else ""
                            val shortName = if (app.label.length > 11) app.label.take(10) + "…" else app.label
                            Row(
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .clickable(actionStartActivity(editIntent))
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = GlanceModifier
                                        .width(3.dp)
                                        .height(14.dp)
                                        .cornerRadius(2.dp)
                                        .background(barColors[idx % barColors.size])
                                ) {}
                                Spacer(modifier = GlanceModifier.width(7.dp))
                                Text(
                                    text = "$shortName  $durStr$opensStr",
                                    style = TextStyle(
                                        color = titleFg,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = GlanceModifier.width(10.dp))

            // Right Column: Subtle Refresh icon top-right + Thick Segmented Donut with centered Focus button
            Box(
                modifier = GlanceModifier
                    .width(126.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                // Thick Digital Wellbeing Donut Ring
                Image(
                    provider = ImageProvider(donutBitmap),
                    contentDescription = "Screen time breakdown",
                    modifier = GlanceModifier.size(116.dp)
                )

                // Subtle Samsung-style refresh button tucked in the top-right corner
                Box(
                    modifier = GlanceModifier.fillMaxSize(),
                    contentAlignment = Alignment.TopEnd
                ) {
                    Box(
                        modifier = GlanceModifier
                            .size(24.dp)
                            .cornerRadius(50.dp)
                            .background(refreshBg)
                            .clickable(actionRunCallback<RefreshWidgetAction>()),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.ic_cadence_refresh),
                            contentDescription = "Refresh",
                            colorFilter = ColorFilter.tint(refreshFg),
                            modifier = GlanceModifier.size(14.dp)
                        )
                    }
                }

                // Clean centered Focus toggle inside the donut ring (topmost Z-order, NO lock icon)
                Box(
                    modifier = GlanceModifier
                        .size(64.dp)
                        .cornerRadius(50.dp)
                        .background(focusCenterBg)
                        .clickable(actionRunCallback<ToggleLockNowAction>()),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isFocusActive) "End" else "Focus",
                        style = TextStyle(
                            color = focusCenterFg,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun formatDurationSpaced(totalSec: Int): String {
    val clamped = totalSec.coerceAtLeast(0)
    val hours = clamped / 3600
    val mins = (clamped % 3600) / 60
    val secs = clamped % 60
    return when {
        hours > 0 && mins > 0 -> "$hours h $mins m"
        hours > 0 -> "$hours h"
        mins > 0 -> "$mins m"
        else -> "$secs s"
    }
}
