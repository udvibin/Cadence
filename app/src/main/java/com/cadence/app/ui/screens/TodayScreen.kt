package com.cadence.app.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cadence.app.data.db.AppRuleEntity
import com.cadence.app.domain.AppLockStatus
import com.cadence.app.domain.LockReason
import com.cadence.app.domain.formatDurationClock
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.CadenceViewModel
import com.cadence.app.ui.components.AppIconView
import com.cadence.app.ui.components.CadenceCard
import com.cadence.app.ui.components.HapticDurationPickerDialog
import com.cadence.app.ui.components.HapticPickerMode
import com.cadence.app.ui.components.PacingPillBar
import com.cadence.app.ui.components.RingSegment
import com.cadence.app.ui.components.ScreenTimeDonutRing
import com.cadence.app.ui.components.SectionEyebrow
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.ui.theme.TabularNumStyle
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class HomeAppRowModel(
    val packageName: String,
    val label: String,
    val usedTodaySec: Int,
    val rule: AppRuleEntity?,
    val lockStatus: AppLockStatus
)

/**
 * Stylised Digital Wellbeing-inspired Hub:
 * - Scrolling header (never fixed) with Refresh left of Trend Graph icon + 3-dot overflow.
 * - Warm Sand / Midnight Obsidian surface with subtle top aurora atmosphere.
 * - Clickable multi-segment donut ring.
 * - Sleek Focus Lock strip + Apps section directly on an elevated ivory/slate card.
 */
@Composable
fun TodayScreen(
    viewModel: CadenceViewModel,
    onEditApp: (String) -> Unit,
    onOpenMetrics: () -> Unit,
    onOpenAllApps: () -> Unit,
    onOpenSchedules: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val rules by viewModel.rules.collectAsState()
    val todaySummary by viewModel.todaySummary.collectAsState()
    val health by viewModel.permissionHealth.collectAsState()
    val revision by viewModel.engineRevision.collectAsState()

    var menuExpanded by remember { mutableStateOf(false) }
    var showLockNowTimerPicker by remember { mutableStateOf(false) }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lockNowActive = settings.lockNowActive &&
        (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs!! > nowMs)

    LaunchedEffect(settings.lockNowActive, settings.lockNowUntilEpochMs, revision) {
        nowMs = System.currentTimeMillis()
        if (settings.lockNowActive && settings.lockNowUntilEpochMs != null) {
            while (System.currentTimeMillis() < settings.lockNowUntilEpochMs!!) {
                delay(1000L)
                nowMs = System.currentTimeMillis()
            }
        }
    }

    val rulesByPkg = remember(rules) { rules.associateBy { it.packageName } }

    val homeAppRows = remember(rules, todaySummary, revision, nowMs) {
        val list = ArrayList<HomeAppRowModel>()
        val seen = HashSet<String>()
        for (rule in rules.filter { it.isEnabled }) {
            seen.add(rule.packageName)
            list.add(
                HomeAppRowModel(
                    packageName = rule.packageName,
                    label = viewModel.container.installedApps.getAppLabel(rule.packageName),
                    usedTodaySec = viewModel.getTrackedUsedTodaySec(rule.packageName),
                    rule = rule,
                    lockStatus = viewModel.evaluateLockStatus(rule.packageName)
                )
            )
        }
        val todayStats = todaySummary?.appStats.orEmpty()
        for (stat in todayStats) {
            if (seen.add(stat.packageName)) {
                list.add(
                    HomeAppRowModel(
                        packageName = stat.packageName,
                        label = stat.label,
                        usedTodaySec = stat.totalForegroundSec,
                        rule = rulesByPkg[stat.packageName],
                        lockStatus = AppLockStatus(isLocked = false)
                    )
                )
            }
            if (list.size >= 12) break
        }
        list
    }

    val dateLabel = remember {
        LocalDate.now().format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
    }
    val borderCol = CadenceColors.cardBorder()
    val aurora1 = CadenceColors.auroraPrimary()
    val aurora2 = CadenceColors.auroraSecondary()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Subtle top ambient aurora glow
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(aurora1, Color.Transparent),
                    center = Offset(size.width * 0.18f, size.height * 0.12f),
                    radius = size.width * 0.85f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(aurora2, Color.Transparent),
                    center = Offset(size.width * 0.85f, size.height * 0.22f),
                    radius = size.width * 0.72f
                )
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Non-Fixed Scrolling Top Header: Refresh -> Trend Graph -> 3-dots
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Cadence",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = dateLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { viewModel.refreshPermissionsAndScreenTime() }) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh screen time",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onOpenMetrics) {
                            Icon(
                                imageVector = Icons.Rounded.BarChart,
                                contentDescription = "Screen time metrics",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "More options",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Schedules & Focus") },
                                    onClick = {
                                        menuExpanded = false
                                        onOpenSchedules()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Settings") },
                                    onClick = {
                                        menuExpanded = false
                                        onOpenSettings()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (!health.allCoreGranted) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(CadenceColors.amberSoft())
                            .clickable(onClick = onOpenSettings)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = CadenceColors.Amber,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Permissions incomplete — tap to finish setup",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Interactive Clickable Donut Ring
            item {
                val totalToday = todaySummary?.totalForegroundSec ?: 0
                val appStats = todaySummary?.appStats.orEmpty()
                val ringSegments = remember(appStats) {
                    val top = appStats.take(5).map {
                        RingSegment(
                            packageName = it.packageName,
                            label = it.label,
                            seconds = it.totalForegroundSec
                        )
                    }
                    val restSec = appStats.drop(5).sumOf { it.totalForegroundSec }
                    if (restSec > 0) top + RingSegment(null, "Other", restSec) else top
                }
                val subtitle = if (health.usageAccessGranted) {
                    "Today · ${appStats.size} app${if (appStats.size == 1) "" else "s"}"
                } else {
                    "Grant Usage Access"
                }

                ScreenTimeDonutRing(
                    totalSec = totalToday,
                    subtitle = subtitle,
                    segments = ringSegments,
                    onCenterAppClick = onEditApp
                )
            }

            // Sleek Focus Lock Bar
            item {
                val managedCount = if (settings.lockNowCustomPackages.isNotEmpty()) {
                    settings.lockNowCustomPackages.size
                } else {
                    rules.count { it.isEnabled }
                }
                val lockRemSec = settings.lockNowUntilEpochMs?.let {
                    ((it - nowMs) / 1000L).toInt().coerceAtLeast(0)
                }
                val bgBrush = if (lockNowActive) {
                    Brush.linearGradient(listOf(CadenceColors.Indigo, CadenceColors.Violet))
                } else {
                    Brush.linearGradient(listOf(CadenceColors.Obsidian, CadenceColors.ObsidianSurface))
                }
                val canTap = managedCount > 0 || lockNowActive

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(bgBrush)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (lockNowActive) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = null,
                        tint = if (lockNowActive) Color.White else CadenceColors.MintDark,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (lockNowActive) "Lock Now active" else "Lock Now",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        val sub = when {
                            lockNowActive && lockRemSec != null ->
                                "Unlocks in ${formatDurationClock(lockRemSec)} · $managedCount app${if (managedCount == 1) "" else "s"}"
                            lockNowActive ->
                                "Locked until off · $managedCount app${if (managedCount == 1) "" else "s"}"
                            managedCount == 0 ->
                                "Set a timer on any app below first"
                            else ->
                                "1-tap lock for $managedCount paced app${if (managedCount == 1) "" else "s"}"
                        }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodySmall.merge(TabularNumStyle),
                            color = Color.White.copy(alpha = 0.78f)
                        )
                    }
                    if (managedCount > 0) {
                        IconButton(onClick = { showLockNowTimerPicker = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = "Set Lock Now timer",
                                tint = Color.White
                            )
                        }
                    }
                    Switch(
                        checked = lockNowActive,
                        enabled = canTap,
                        onCheckedChange = { viewModel.toggleLockNow() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color.White.copy(alpha = 0.35f),
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color.White.copy(alpha = 0.2f),
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }
            }

            // Apps Section directly on Warm Ivory / Midnight elevated card
            item {
                SectionEyebrow(
                    title = "Apps",
                    trailingText = "All apps",
                    onTrailingClick = onOpenAllApps
                )
            }

            item {
                CadenceCard(cornerRadius = 22.dp) {
                    if (homeAppRows.isEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenAllApps)
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Tap All apps to add your first block timer or daily cap.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        homeAppRows.forEachIndexed { idx, row ->
                            HomeAppRow(
                                row = row,
                                nowMs = nowMs,
                                onClick = { onEditApp(row.packageName) }
                            )
                            if (idx < homeAppRows.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = borderCol.copy(alpha = 0.65f)
                                )
                            }
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = borderCol.copy(alpha = 0.65f)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenAllApps)
                                .padding(vertical = 14.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "Manage all installed apps",
                                style = MaterialTheme.typography.labelLarge,
                                color = CadenceColors.indigoAccent()
                            )
                        }
                    }
                }
            }
        }
    }

    if (showLockNowTimerPicker) {
        HapticDurationPickerDialog(
            title = "Lock Now duration",
            mode = HapticPickerMode.HOURS_MINUTES,
            initialValue = 30 * 60,
            minValue = 60,
            maxValue = 8 * 3600,
            clearButtonLabel = "Until off",
            onDismiss = { showLockNowTimerPicker = false },
            onClear = {
                viewModel.toggleLockNow(durationMinutes = 0)
                showLockNowTimerPicker = false
            },
            onConfirm = { sec ->
                val mins = (sec / 60).coerceAtLeast(1)
                viewModel.toggleLockNow(durationMinutes = mins)
                showLockNowTimerPicker = false
            }
        )
    }
}

@Composable
private fun HomeAppRow(
    row: HomeAppRowModel,
    nowMs: Long,
    onClick: () -> Unit
) {
    val rule = row.rule
    val status = row.lockStatus

    val subtitleColor = when {
        status.isLocked && status.reason == LockReason.COOLDOWN -> CadenceColors.Amber
        status.isLocked -> CadenceColors.Coral
        rule?.isEnabled == true -> CadenceColors.indigoAccent()
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val subtitle = when {
        status.isLocked && status.reason == LockReason.COOLDOWN -> {
            val rem = status.unlockAtEpochMs?.let { ((it - nowMs) / 1000L).toInt().coerceAtLeast(0) }
            if (rem != null) "Cooldown · ${formatDurationShort(rem)} left" else "Cooldown active"
        }
        status.isLocked && status.reason == LockReason.DAILY_LIMIT -> "Daily limit reached"
        status.isLocked && status.reason == LockReason.SCHEDULE -> status.detailLabel
        status.isLocked && status.reason == LockReason.LOCK_NOW -> {
            val rem = status.unlockAtEpochMs?.let { ((it - nowMs) / 1000L).toInt().coerceAtLeast(0) }
            if (rem != null) "Locked · ${formatDurationShort(rem)} left" else "Locked"
        }
        rule?.isEnabled == true -> buildString {
            append(formatDurationShort(row.usedTodaySec))
            if (rule.dailyLimitSec != null) {
                append(" / ${formatDurationShort(rule.dailyLimitSec)}")
            }
            if (rule.sessionBlockSec != null) {
                append(" · ${formatDurationShort(rule.sessionBlockSec)} block")
            }
        }
        else -> "${formatDurationShort(row.usedTodaySec)} today"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIconView(packageName = row.packageName, size = 40.dp)
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.merge(TabularNumStyle),
                color = subtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (rule?.isEnabled == true && rule.dailyLimitSec != null && rule.dailyLimitSec > 0) {
                Spacer(modifier = Modifier.height(6.dp))
                val progress = (row.usedTodaySec.toFloat() / rule.dailyLimitSec.toFloat()).coerceIn(0f, 1f)
                PacingPillBar(
                    progress = progress,
                    fillColor = if (progress >= 1f) CadenceColors.Coral else CadenceColors.indigoAccent(),
                    height = 3.dp
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        val trailingIcon = when {
            status.isLocked -> Icons.Rounded.Lock
            rule?.isEnabled == true -> Icons.Rounded.HourglassBottom
            else -> Icons.Rounded.HourglassEmpty
        }
        val trailingTint = when {
            status.isLocked -> CadenceColors.Coral
            rule?.isEnabled == true -> CadenceColors.indigoAccent()
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        }
        Icon(
            imageVector = trailingIcon,
            contentDescription = "App timer",
            tint = trailingTint,
            modifier = Modifier.size(20.dp)
        )
    }
}
