package com.cadence.app.ui.screens

import android.view.HapticFeedbackConstants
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cadence.app.domain.DayUsageTotal
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.CadenceViewModel
import com.cadence.app.ui.components.AppIconView
import com.cadence.app.ui.components.AppOpensBarChart
import com.cadence.app.ui.components.CadenceCard
import com.cadence.app.ui.components.CadenceIcons
import com.cadence.app.ui.components.HourlyHistogramChart
import com.cadence.app.ui.components.SpinningRefreshButton
import com.cadence.app.ui.components.StackedWeeklyBarChart
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.ui.theme.TabularNumStyle

/**
 * Digital Wellbeing-inspired single-app analytics screen:
 * - 7-day date strip + intuitive Daily / Weekly toggle
 * - Card 1: Screen time + 24h hourly bars (or 7-day bars in Weekly view)
 * - Card 2: App timer status & 1-tap editor
 * - Card 3: App opens + 24h hourly opens (or 7-day opens in Weekly view)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(
    packageName: String,
    viewModel: CadenceViewModel,
    onBack: () -> Unit,
    onEditApp: (String) -> Unit
) {
    val report by viewModel.appDetailReport.collectAsState()
    val rules by viewModel.rules.collectAsState()
    val view = LocalView.current

    LaunchedEffect(packageName) {
        viewModel.loadAppDetailReport(packageName)
    }

    val activeReport = report?.takeIf { it.packageName == packageName }
    val rule = remember(rules, packageName) { rules.firstOrNull { it.packageName == packageName } }
    val appLabel = remember(activeReport, packageName) {
        activeReport?.label ?: viewModel.container.installedApps.getAppLabel(packageName)
    }
    val days = activeReport?.days.orEmpty()
    val latestDateKey = days.lastOrNull()?.dateKey
    var selectedDayIndex by rememberSaveable(packageName, latestDateKey) {
        mutableIntStateOf((days.lastIndex).coerceAtLeast(0))
    }
    var showWeekly by rememberSaveable(packageName) { mutableStateOf(false) }

    val selectedDay = days.getOrNull(selectedDayIndex)
    val accent = CadenceColors.indigoAccent()
    val teal = CadenceColors.chartPalette()[1]
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIconView(packageName = packageName, size = 26.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = appLabel,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    SpinningRefreshButton(
                        onRefresh = { viewModel.loadAppDetailReport(packageName, force = true) },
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
            // 7-day date selector strip (matching DW screenshot)
            if (days.isNotEmpty()) {
                item(key = "date_strip") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        days.forEachIndexed { idx, day ->
                            val isSelected = !showWeekly && idx == selectedDayIndex
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        selectedDayIndex = idx
                                        showWeekly = false
                                    }
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = day.dayLabel.take(1),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) accent else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) accent else Color.Transparent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${day.dayOfMonth}",
                                        style = MaterialTheme.typography.labelLarge.merge(TabularNumStyle),
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Sub-header row: Day label + intuitive Daily | Weekly switch
            item(key = "view_toggle") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = when {
                            showWeekly -> "Last 7 days"
                            days.isEmpty() -> "Today"
                            selectedDayIndex == days.lastIndex -> "Today (${selectedDay?.dayLabel ?: ""})"
                            else -> "${selectedDay?.dayLabel ?: ""} ${selectedDay?.dayOfMonth ?: ""}"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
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
                        DetailRangeChip(
                            label = "Daily",
                            selected = !showWeekly,
                            onClick = { showWeekly = false }
                        )
                        DetailRangeChip(
                            label = "Weekly",
                            selected = showWeekly,
                            onClick = { showWeekly = true }
                        )
                    }
                }
            }

            if (activeReport == null) {
                item(key = "loading") {
                    CadenceCard(cornerRadius = 20.dp) {
                        Text(
                            text = "Loading app breakdown…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            } else {
                val displayedSec = if (showWeekly) {
                    activeReport.weeklyTotalSec
                } else {
                    selectedDay?.totalForegroundSec ?: 0
                }
                val displayedOpens = if (showWeekly) {
                    activeReport.weeklyTotalOpens
                } else {
                    selectedDay?.totalOpens ?: 0
                }
                val asDayTotals = days.map {
                    DayUsageTotal(
                        dateKey = it.dateKey,
                        dayLabel = it.dayLabel,
                        totalForegroundSec = it.totalForegroundSec,
                        totalOpens = it.totalOpens
                    )
                }

                // Card 1: Screen Time
                item(key = "screen_time_card") {
                    CadenceCard(cornerRadius = 20.dp) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(
                                text = formatDurationShort(displayedSec),
                                style = MaterialTheme.typography.displaySmall.merge(TabularNumStyle)
                            )
                            Text(
                                text = "$appLabel screen time",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            if (showWeekly) {
                                StackedWeeklyBarChart(
                                    dailyTotals = asDayTotals,
                                    top3Packages = emptyList(),
                                    top3Labels = emptyList(),
                                    selectedIndex = selectedDayIndex,
                                    highlightAllDays = true,
                                    dailyAverageSec = activeReport.weeklyTotalSec / 7,
                                    onSelectDay = { idx ->
                                        selectedDayIndex = idx
                                        showWeekly = false
                                    }
                                )
                            } else {
                                HourlyHistogramChart(
                                    values = selectedDay?.hourlySec.orEmpty(),
                                    barColor = accent,
                                    formatAxisLabel = { sec -> if (sec <= 0) "0m" else formatDurationShort(sec) },
                                    scaleStep = 600, // 10m clean ticks
                                    minScaleMax = 600
                                )
                            }
                        }
                    }
                }

                // Card 2: App timer (direct edit action)
                item(key = "app_timer_card") {
                    val timerSummary = if (rule?.isEnabled == true) {
                        buildList {
                            rule.dailyLimitSec?.let { add("${formatDurationShort(it)} daily") }
                            rule.sessionBlockSec?.let { add("${formatDurationShort(it)} blocks") }
                        }.joinToString(" · ").ifBlank { "Pacing active" }
                    } else {
                        "Timer off today"
                    }
                    CadenceCard(
                        cornerRadius = 20.dp,
                        onClick = { onEditApp(packageName) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "App timer",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = timerSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (rule?.isEnabled == true) accent else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = CadenceIcons.ChevronRight,
                                contentDescription = "Configure timer",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Card 3: App Opens (24h hourly or 7-day breakdown — zero notifications card per user preference)
                item(key = "app_opens_card") {
                    val avgPerOpenSec = if (displayedOpens > 0) displayedSec / displayedOpens else 0
                    CadenceCard(cornerRadius = 20.dp) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "$displayedOpens app open${if (displayedOpens == 1) "" else "s"}",
                                        style = MaterialTheme.typography.headlineMedium.merge(TabularNumStyle)
                                    )
                                    if (avgPerOpenSec > 0) {
                                        Text(
                                            text = "Avg ${formatDurationShort(avgPerOpenSec)} per open",
                                            style = MaterialTheme.typography.bodySmall.merge(TabularNumStyle),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            if (showWeekly) {
                                AppOpensBarChart(
                                    dailyTotals = asDayTotals,
                                    selectedIndex = selectedDayIndex,
                                    dailyAverageOpens = activeReport.weeklyTotalOpens / 7,
                                    highlightAllDays = true,
                                    onSelectDay = { idx ->
                                        selectedDayIndex = idx
                                        showWeekly = false
                                    }
                                )
                            } else {
                                HourlyHistogramChart(
                                    values = selectedDay?.hourlyOpens.orEmpty(),
                                    barColor = teal,
                                    formatAxisLabel = { c -> "$c" },
                                    scaleStep = 2,
                                    minScaleMax = 4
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
private fun DetailRangeChip(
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
