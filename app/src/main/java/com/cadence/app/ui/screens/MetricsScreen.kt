package com.cadence.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.CadenceViewModel
import com.cadence.app.ui.components.AppIconView
import com.cadence.app.ui.components.AppOpensBarChart
import com.cadence.app.ui.components.CadenceCard
import com.cadence.app.ui.components.CadenceIcons
import com.cadence.app.ui.components.PacingPillBar
import com.cadence.app.ui.components.SectionEyebrow
import com.cadence.app.ui.components.SpinningRefreshButton
import com.cadence.app.ui.components.StackedWeeklyBarChart
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.ui.theme.TabularNumStyle

/**
 * Digital Wellbeing-inspired Screen Time Metrics:
 * - Intuitive [Daily | 7-day] toggle where the active pill always matches the displayed numbers.
 * - Multi-color stacked 7-day bar graph (top 3 weekly apps + Other).
 * - Top 5 apps card with expandable "Show all", tapping any app opens day-by-day AppDetailScreen.
 * - Dedicated 7-day App Opens bar chart + Intentionality & Focus Insights grid.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetricsScreen(
    viewModel: CadenceViewModel,
    onBack: () -> Unit,
    onEditApp: (String) -> Unit,
    onOpenAppDetail: (String) -> Unit
) {
    val weeklyReport by viewModel.weeklyReport.collectAsState()
    val weeklyBlocksCompleted by viewModel.weeklyBlocksCompleted.collectAsState()
    val rules by viewModel.rules.collectAsState()
    val rulesByPkg = remember(rules) { rules.associateBy { it.packageName } }

    LaunchedEffect(Unit) {
        viewModel.ensureWeeklyReportLoaded()
    }

    val dailyTotals = weeklyReport?.dailyTotals.orEmpty()
    val latestDateKey = dailyTotals.lastOrNull()?.dateKey
    var selectedDayIndex by rememberSaveable(latestDateKey) {
        mutableIntStateOf((dailyTotals.lastIndex).coerceAtLeast(0))
    }
    var showWeeklyAggregate by rememberSaveable { mutableStateOf(false) }
    var showAllApps by rememberSaveable { mutableStateOf(false) }

    val selectedDay = dailyTotals.getOrNull(selectedDayIndex)
    val displayedTotalSec = if (showWeeklyAggregate) {
        weeklyReport?.totalForegroundSec ?: 0
    } else {
        selectedDay?.totalForegroundSec ?: 0
    }

    val displayedApps = remember(weeklyReport, selectedDay, showWeeklyAggregate) {
        if (showWeeklyAggregate) {
            weeklyReport?.topApps.orEmpty()
        } else {
            val key = selectedDay?.dateKey
            if (key != null) weeklyReport?.perDayAppStats?.get(key).orEmpty() else emptyList()
        }
    }
    val visibleApps = remember(displayedApps, showAllApps) {
        if (showAllApps || displayedApps.size <= 5) displayedApps else displayedApps.take(5)
    }

    val top3Weekly = remember(weeklyReport) { weeklyReport?.topApps?.take(3).orEmpty() }
    val top3Pkgs = remember(top3Weekly) { top3Weekly.map { it.packageName } }
    val top3Labels = remember(top3Weekly) { top3Weekly.map { it.label } }

    val borderCol = CadenceColors.cardBorder()
    val palette = CadenceColors.chartPalette()
    val accent = CadenceColors.indigoAccent()
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Screen time", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    SpinningRefreshButton(
                        onRefresh = { viewModel.ensureWeeklyReportLoaded(force = true) },
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Headline Summary + intuitive [Daily | 7-day] segmented pill
            item(key = "headline") {
                val displayedOpens = remember(displayedApps, selectedDay, showWeeklyAggregate) {
                    if (showWeeklyAggregate) {
                        weeklyReport?.totalOpens ?: displayedApps.sumOf { it.launchCount }
                    } else {
                        selectedDay?.totalOpens ?: displayedApps.sumOf { it.launchCount }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val headingLabel = when {
                            showWeeklyAggregate -> "Last 7 days"
                            dailyTotals.isEmpty() -> "Today"
                            selectedDayIndex == dailyTotals.lastIndex -> "Today (${selectedDay?.dayLabel ?: ""})"
                            else -> selectedDay?.dayLabel ?: "Selected day"
                        }
                        Text(
                            text = headingLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            MetricsRangeTab(
                                label = "Daily",
                                selected = !showWeeklyAggregate,
                                onClick = { showWeeklyAggregate = false }
                            )
                            MetricsRangeTab(
                                label = "7-day",
                                selected = showWeeklyAggregate,
                                onClick = { showWeeklyAggregate = true }
                            )
                        }
                    }

                    Text(
                        text = formatDurationShort(displayedTotalSec),
                        style = MaterialTheme.typography.displaySmall.merge(TabularNumStyle)
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Daily avg ${formatDurationShort(weeklyReport?.dailyAverageSec ?: 0)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (displayedOpens > 0) {
                            Text(
                                text = "$displayedOpens open${if (displayedOpens == 1) "" else "s"}",
                                style = MaterialTheme.typography.bodySmall.merge(TabularNumStyle),
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        weeklyReport?.percentDeltaVsLastWeek?.let { delta ->
                            val down = delta <= 0
                            Text(
                                text = if (down) "↓ ${-delta}% vs last wk" else "↑ $delta% vs last wk",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (down) CadenceColors.Mint else CadenceColors.Coral
                            )
                        }
                    }
                }
            }

            // Stacked Multi-Color 7-Day Screen Time Chart
            if (weeklyReport == null) {
                item(key = "chart_loading") {
                    CadenceCard(cornerRadius = 20.dp) {
                        Text(
                            text = "Loading screen time…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 28.dp)
                        )
                    }
                }
            } else if (dailyTotals.isNotEmpty()) {
                item(key = "chart") {
                    CadenceCard(cornerRadius = 20.dp) {
                        StackedWeeklyBarChart(
                            dailyTotals = dailyTotals,
                            top3Packages = top3Pkgs,
                            top3Labels = top3Labels,
                            selectedIndex = selectedDayIndex,
                            highlightAllDays = showWeeklyAggregate,
                            dailyAverageSec = weeklyReport?.dailyAverageSec ?: 0,
                            onSelectDay = { idx ->
                                selectedDayIndex = idx
                                showWeeklyAggregate = false
                            },
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            // Top 5 Apps + "Show all" (tap row -> day-by-day App Detail; tap hourglass -> edit timer)
            if (weeklyReport != null) {
                item(key = "apps_hdr") {
                    SectionEyebrow(
                        title = if (showWeeklyAggregate) "Top apps (7 days)" else "${selectedDay?.dayLabel ?: "Day"} apps",
                        trailingText = "${displayedApps.size} app${if (displayedApps.size == 1) "" else "s"}"
                    )
                }

                item(key = "apps_card") {
                    if (displayedApps.isEmpty()) {
                        CadenceCard(cornerRadius = 20.dp) {
                            Text(
                                text = "No recorded foreground usage for this period.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    } else {
                        val maxSec = (displayedApps.firstOrNull()?.totalForegroundSec ?: 1).coerceAtLeast(1)
                        CadenceCard(cornerRadius = 20.dp) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                visibleApps.forEachIndexed { idx, stat ->
                                    val rule = rulesByPkg[stat.packageName]
                                    val colorIdx = top3Pkgs.indexOf(stat.packageName)
                                    val barColor = if (colorIdx >= 0) {
                                        palette[colorIdx % palette.size]
                                    } else {
                                        palette[idx % palette.size]
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenAppDetail(stat.packageName) }
                                            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AppIconView(packageName = stat.packageName, size = 38.dp)
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = stat.label,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                val openMeta = if (stat.launchCount > 0) {
                                                    " · ${stat.launchCount}×"
                                                } else ""
                                                Text(
                                                    text = "${formatDurationShort(stat.totalForegroundSec)}$openMeta",
                                                    style = MaterialTheme.typography.labelLarge.merge(TabularNumStyle),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            PacingPillBar(
                                                progress = (stat.totalForegroundSec.toFloat() / maxSec.toFloat()).coerceIn(0.03f, 1f),
                                                fillColor = barColor,
                                                height = 4.dp
                                            )
                                        }
                                        IconButton(onClick = { onEditApp(stat.packageName) }) {
                                            Icon(
                                                imageVector = if (rule?.isEnabled == true) CadenceIcons.HourglassFilled else CadenceIcons.HourglassEmpty,
                                                contentDescription = "Set timer for ${stat.label}",
                                                tint = if (rule?.isEnabled == true) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    if (idx < visibleApps.lastIndex || displayedApps.size > 5) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            color = borderCol.copy(alpha = 0.55f)
                                        )
                                    }
                                }

                                if (displayedApps.size > 5) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { showAllApps = !showAllApps }
                                            .padding(vertical = 13.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (showAllApps) {
                                                "Show top 5"
                                            } else {
                                                "Show all (${displayedApps.size - 5} more)"
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = accent
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 7-Day App Opens Chart Card
                if (dailyTotals.isNotEmpty()) {
                    val opensHeadingCount = if (showWeeklyAggregate) {
                        weeklyReport?.totalOpens ?: 0
                    } else {
                        selectedDay?.totalOpens ?: 0
                    }
                    item(key = "opens_hdr") {
                        SectionEyebrow(
                            title = "App opens",
                            trailingText = if (showWeeklyAggregate) {
                                "$opensHeadingCount this week"
                            } else {
                                "$opensHeadingCount ${selectedDay?.dayLabel ?: "day"}"
                            }
                        )
                    }

                    item(key = "opens_chart") {
                        CadenceCard(cornerRadius = 20.dp) {
                            AppOpensBarChart(
                                dailyTotals = dailyTotals,
                                selectedIndex = selectedDayIndex,
                                dailyAverageOpens = weeklyReport?.dailyAverageOpens ?: 0,
                                highlightAllDays = showWeeklyAggregate,
                                onSelectDay = { idx ->
                                    selectedDayIndex = idx
                                    showWeeklyAggregate = false
                                },
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }

                // Focus & Habits Insights 2x2 Grid
                item(key = "insights_hdr") {
                    SectionEyebrow(title = "Insights")
                }

                item(key = "insights_card") {
                    val totalOpens = weeklyReport?.totalOpens ?: 0
                    val avgPerOpenSec = if (totalOpens > 0) {
                        (weeklyReport?.totalForegroundSec ?: 0) / totalOpens
                    } else 0
                    val peakLabel = weeklyReport?.peakHour?.let { h ->
                        val amPm = if (h < 12) "AM" else "PM"
                        val h12 = when {
                            h == 0 -> 12
                            h > 12 -> h - 12
                            else -> h
                        }
                        "$h12 $amPm"
                    } ?: "—"
                    val mostOpened = weeklyReport?.mostOpenedApp
                    val pacedCount = rules.count { it.isEnabled }

                    CadenceCard(cornerRadius = 20.dp) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                InsightTile(
                                    label = "Avg per open",
                                    value = if (avgPerOpenSec > 0) formatDurationShort(avgPerOpenSec) else "—",
                                    sub = "Last 7 days",
                                    modifier = Modifier.weight(1f)
                                )
                                InsightTile(
                                    label = "Peak hour",
                                    value = peakLabel,
                                    sub = "Highest screen use",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                InsightTile(
                                    label = "Most opened",
                                    value = mostOpened?.label ?: "—",
                                    sub = if (mostOpened != null) "${mostOpened.launchCount} opens" else "No opens yet",
                                    modifier = Modifier.weight(1f)
                                )
                                InsightTile(
                                    label = "Pacing",
                                    value = "$weeklyBlocksCompleted block${if (weeklyBlocksCompleted == 1) "" else "s"}",
                                    sub = "$pacedCount paced app${if (pacedCount == 1) "" else "s"}",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricsRangeTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent,
        shadowElevation = 0.dp,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) CadenceColors.indigoAccent() else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun InsightTile(
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = sub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
