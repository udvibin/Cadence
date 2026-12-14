package com.cadence.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.CadenceViewModel
import com.cadence.app.ui.components.AppIconView
import com.cadence.app.ui.components.CadenceCard
import com.cadence.app.ui.components.CadenceIcons
import com.cadence.app.ui.components.DigitalWellbeingBarChart
import com.cadence.app.ui.components.PacingPillBar
import com.cadence.app.ui.components.SectionEyebrow
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.ui.theme.TabularNumStyle

/**
 * Google Digital Wellbeing-inspired Screen Time Metrics screen:
 * - Vertical 7-day bar graph with horizontal Y-axis gridlines.
 * - Tapping any bar updates the headline and per-day app breakdown below.
 * - Top-right toggle between Selected Day view and 7-Day Total view.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetricsScreen(
    viewModel: CadenceViewModel,
    onBack: () -> Unit,
    onEditApp: (String) -> Unit
) {
    val weeklyReport by viewModel.weeklyReport.collectAsState()
    val rules by viewModel.rules.collectAsState()
    val rulesByPkg = remember(rules) { rules.associateBy { it.packageName } }

    LaunchedEffect(Unit) {
        viewModel.ensureWeeklyReportLoaded()
    }

    val dailyTotals = weeklyReport?.dailyTotals.orEmpty()
    var selectedDayIndex by rememberSaveable(dailyTotals.size) {
        mutableIntStateOf((dailyTotals.lastIndex).coerceAtLeast(0))
    }
    var showWeeklyAggregate by rememberSaveable { mutableStateOf(false) }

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

    val borderCol = CadenceColors.cardBorder()
    val palette = CadenceColors.chartPalette()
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
                    TextButton(onClick = { showWeeklyAggregate = !showWeeklyAggregate }) {
                        Text(
                            text = if (showWeeklyAggregate) "Daily" else "7-day total",
                            color = CadenceColors.indigoAccent()
                        )
                    }
                    IconButton(onClick = { viewModel.ensureWeeklyReportLoaded(force = true) }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                    }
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
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Headline Summary
            item(key = "headline") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val headingLabel = if (showWeeklyAggregate) {
                        "Last 7 days"
                    } else if (selectedDayIndex == dailyTotals.lastIndex) {
                        "Today (${selectedDay?.dayLabel ?: ""})"
                    } else {
                        selectedDay?.dayLabel ?: "Selected day"
                    }
                    Text(
                        text = headingLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatDurationShort(displayedTotalSec),
                        style = MaterialTheme.typography.displaySmall.merge(TabularNumStyle)
                    )
                    val displayedOpens = remember(displayedApps) { displayedApps.sumOf { it.launchCount } }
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
                                text = if (down) "↓ ${-delta}% vs last week" else "↑ $delta% vs last week",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (down) CadenceColors.Mint else CadenceColors.Coral
                            )
                        }
                    }
                }
            }

            // Digital Wellbeing-Style Vertical Bar Graph on subtle elevated card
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
                        DigitalWellbeingBarChart(
                            dailyTotals = dailyTotals,
                            selectedIndex = selectedDayIndex,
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

            item(key = "apps_hdr") {
                HorizontalDivider(color = borderCol)
                Spacer(modifier = Modifier.height(12.dp))
                SectionEyebrow(
                    title = if (showWeeklyAggregate) "Weekly app usage" else "${selectedDay?.dayLabel ?: "Day"} app usage",
                    trailingText = "${displayedApps.size} app${if (displayedApps.size == 1) "" else "s"}"
                )
            }

            when {
                weeklyReport == null -> Unit
                displayedApps.isEmpty() -> {
                    item {
                        Text(
                            text = "No recorded foreground usage for this period.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    }
                }
                else -> {
                    val maxSec = (displayedApps.firstOrNull()?.totalForegroundSec ?: 1).coerceAtLeast(1)
                    itemsIndexed(displayedApps, key = { _, stat -> "${selectedDay?.dateKey}_${showWeeklyAggregate}_${stat.packageName}" }) { idx, stat ->
                        val rule = rulesByPkg[stat.packageName]
                        val barColor = palette[idx % palette.size]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onEditApp(stat.packageName) }
                                .padding(vertical = 10.dp),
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
                                        " · ${stat.launchCount} open${if (stat.launchCount == 1) "" else "s"}"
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
                            Spacer(modifier = Modifier.width(12.dp))
                            Icon(
                                imageVector = if (rule?.isEnabled == true) CadenceIcons.HourglassFilled else CadenceIcons.HourglassEmpty,
                                contentDescription = "Set timer",
                                tint = if (rule?.isEnabled == true) CadenceColors.indigoAccent() else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (idx < displayedApps.lastIndex) {
                            HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                        }
                    }
                }
            }
        }
    }
}
