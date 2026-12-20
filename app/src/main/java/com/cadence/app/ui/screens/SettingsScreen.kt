package com.cadence.app.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cadence.app.data.DiagnosticStats
import com.cadence.app.domain.AppThemeMode
import com.cadence.app.domain.ScheduleEvaluator
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.CadenceViewModel
import com.cadence.app.ui.components.CadenceCard
import com.cadence.app.ui.components.CadenceIcons
import com.cadence.app.ui.components.HapticDurationPickerDialog
import com.cadence.app.ui.components.HapticPickerMode
import com.cadence.app.ui.components.PermissionStatusRow
import com.cadence.app.ui.components.SettingValueRow
import com.cadence.app.ui.components.TimeOfDayPickerChip
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.util.PermissionChecker
import kotlinx.coroutines.launch

private enum class DefaultPickerKind {
    BLOCK,
    GRACE,
    COOLDOWN,
    PASSES,
    EMERGENCY_DURATION,
    MINDFUL_THRESHOLD
}

private val SHORT_DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/**
 * Refined 6-row Settings screen:
 * All 100% functionality preserved inside clean progressive dialogs/sheets
 * so the main screen stays serene, readable, and clutter-free.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: CadenceViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by viewModel.settings.collectAsState()
    val health by viewModel.permissionHealth.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()

    var permissionsExpanded by remember(health.allCoreGranted) { mutableStateOf(!health.allCoreGranted) }
    var showAppearanceDialog by remember { mutableStateOf(false) }
    var showWeeklyDialog by remember { mutableStateOf(false) }
    var showDefaultsSheet by remember { mutableStateOf(false) }
    var showEmergencyDialog by remember { mutableStateOf(false) }
    var showExcludedPicker by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var diagStats by remember { mutableStateOf(DiagnosticStats()) }
    var activeDefaultPicker by remember { mutableStateOf<DefaultPickerKind?>(null) }

    LaunchedEffect(showDiagnosticsDialog, settings.diagnosticModeEnabled) {
        if (showDiagnosticsDialog || settings.diagnosticModeEnabled) {
            diagStats = viewModel.getDiagnosticStats()
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshPermissionsAndScreenTime() }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = viewModel.exportBackupJson()
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
                if (!json.isNullOrBlank()) {
                    viewModel.importBackupJson(json)
                }
            }
        }
    }

    val exportDiagLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val report = viewModel.buildDiagnosticReport()
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(report.toByteArray(Charsets.UTF_8))
                    }
                }
            }
        }
    }

    val grantedCoreCount = health.grantedCount
    val borderCol = CadenceColors.cardBorder()
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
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
            // Row 1: Collapsible Permissions & Health Card (auto-collapsed when healthy)
            item {
                CadenceCard(cornerRadius = 20.dp) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { permissionsExpanded = !permissionsExpanded }
                                .padding(vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Permissions",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = if (health.allGranted) "All 3 active" else "$grantedCoreCount of 3 active",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (health.allGranted) CadenceColors.Mint else CadenceColors.Amber,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Icon(
                                imageVector = if (permissionsExpanded) CadenceIcons.ExpandLess else CadenceIcons.ExpandMore,
                                contentDescription = if (permissionsExpanded) "Collapse permissions" else "Expand permissions",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AnimatedVisibility(visible = permissionsExpanded) {
                            Column(modifier = Modifier.padding(bottom = 8.dp)) {
                                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                                PermissionStatusRow(
                                    title = "Usage Access",
                                    subtitle = "Screen time stats & instant app-timer detection",
                                    granted = health.usageAccessGranted,
                                    icon = CadenceIcons.QueryStats,
                                    accentColor = CadenceColors.Indigo,
                                    onAction = { runCatching { context.startActivity(PermissionChecker.usageAccessIntent(context)) } }
                                )
                                HorizontalDivider(color = borderCol.copy(alpha = 0.45f))
                                PermissionStatusRow(
                                    title = "Display over other apps",
                                    subtitle = "Snaps timer & Focus shields instantly over locked apps",
                                    granted = health.overlayGranted,
                                    icon = Icons.Rounded.Lock,
                                    accentColor = CadenceColors.Cyan,
                                    onAction = { runCatching { context.startActivity(PermissionChecker.overlaySettingsIntent(context)) } }
                                )
                                HorizontalDivider(color = borderCol.copy(alpha = 0.45f))
                                PermissionStatusRow(
                                    title = "Notifications",
                                    subtitle = "Pre-expiry nudges & Weekly summary",
                                    granted = health.notificationsGranted,
                                    icon = CadenceIcons.NotificationsActive,
                                    accentColor = CadenceColors.Amber,
                                    onAction = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    }
                                )
                                HorizontalDivider(color = borderCol.copy(alpha = 0.45f))
                                PermissionStatusRow(
                                    title = "Unrestricted battery",
                                    subtitle = "Prevents OEM battery killers from pausing timers",
                                    granted = health.batteryUnrestricted,
                                    icon = CadenceIcons.QueryStats,
                                    accentColor = CadenceColors.Indigo,
                                    actionLabel = "Open",
                                    onAction = {
                                        runCatching {
                                            context.startActivity(PermissionChecker.batteryOptimizationSettingsIntent())
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Rows 2–6: Single Unified Preferences Card
            item {
                val dayName = SHORT_DAY_NAMES[(settings.weeklySummaryDayOfWeek - 1).coerceIn(0, 6)]
                val timeLabel = ScheduleEvaluator.formatMinuteOfDay(
                    settings.weeklySummaryHour * 60 + settings.weeklySummaryMinute
                )
                val cooldownShort = if (settings.defaultCooldownSec > 0) {
                    "${formatDurationShort(settings.defaultCooldownSec)} cooldown"
                } else {
                    "no cooldown"
                }

                CadenceCard(cornerRadius = 20.dp) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        // Row 2: Appearance
                        SettingValueRow(
                            title = "Appearance",
                            valueText = settings.themeMode.label,
                            onClick = { showAppearanceDialog = true }
                        )
                        HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                        // Background monitor icon: hide the silent status-bar icon in one tap
                        SettingValueRow(
                            title = "Background monitor icon",
                            subtitle = "Silent while a timer or lock is active — hide it in one tap",
                            valueText = "Hide",
                            onClick = {
                                runCatching { context.startActivity(PermissionChecker.monitorChannelSettingsIntent(context)) }
                            }
                        )
                        HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                        // Row 3: Mindful pause (>10 opens)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { activeDefaultPicker = DefaultPickerKind.MINDFUL_THRESHOLD }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Mindful pause",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = if (settings.mindfulPauseEnabled) {
                                        "${settings.mindfulPauseDurationSec}s pause on timed apps after ${settings.mindfulPauseThreshold} opens"
                                    } else {
                                        "Off"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (settings.mindfulPauseEnabled) {
                                        CadenceColors.indigoAccent()
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = settings.mindfulPauseEnabled,
                                onCheckedChange = { enabled ->
                                    viewModel.setMindfulPause(
                                        enabled = enabled,
                                        threshold = settings.mindfulPauseThreshold,
                                        durationSec = settings.mindfulPauseDurationSec
                                    )
                                }
                            )
                        }
                        HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                        // Row 3b: Remaining-time bottom banner (current block + daily left)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Remaining-time banner",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = if (settings.showTimerBanner) {
                                        "Shows block & daily time left on timed apps and Recents"
                                    } else {
                                        "Off — live timer still shows in notification shade"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (settings.showTimerBanner) {
                                        CadenceColors.indigoAccent()
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = settings.showTimerBanner,
                                onCheckedChange = { enabled -> viewModel.setShowTimerBanner(enabled) }
                            )
                        }
                        HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                        // Row 3c: Emergency passes (how many times & how long after lock)
                        val emergencySummary = if (settings.defaultDailyPasses > 0) {
                            "${settings.defaultDailyPasses} pass${if (settings.defaultDailyPasses == 1) "" else "es"}/day · ${formatDurationShort(settings.defaultEmergencyExtensionSec)} each"
                        } else {
                            "Off — no overrides when locked"
                        }
                        SettingValueRow(
                            title = "Emergency passes",
                            subtitle = emergencySummary,
                            valueText = "Edit",
                            onClick = { showEmergencyDialog = true }
                        )
                        HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                        // Row 4: Weekly summary (tap row to customize day/time/preview, toggle switch inline)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showWeeklyDialog = true }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Weekly summary",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = if (settings.weeklySummaryEnabled) "$dayName · $timeLabel" else "Off",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (settings.weeklySummaryEnabled) {
                                        CadenceColors.indigoAccent()
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = settings.weeklySummaryEnabled,
                                onCheckedChange = { enabled ->
                                    viewModel.updateWeeklySummary(
                                        enabled = enabled,
                                        dayOfWeek = settings.weeklySummaryDayOfWeek,
                                        hour = settings.weeklySummaryHour,
                                        minute = settings.weeklySummaryMinute
                                    )
                                }
                            )
                        }
                        HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                        // Row 4: New-app defaults
                        SettingValueRow(
                            title = "New-app defaults",
                            subtitle = "${formatDurationShort(settings.defaultBlockSec)} block · $cooldownShort",
                            valueText = "Edit",
                            onClick = { showDefaultsSheet = true }
                        )
                        HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                        // Row 5: Hidden from screen time
                        SettingValueRow(
                            title = "Hidden from screen time",
                            valueText = "${settings.excludedScreenTimePackages.size} app${if (settings.excludedScreenTimePackages.size == 1) "" else "s"}",
                            onClick = { showExcludedPicker = true }
                        )
                        HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                        // Row 6: Backup & restore
                        SettingValueRow(
                            title = "Backup & restore",
                            valueText = "JSON",
                            onClick = { showBackupDialog = true }
                        )
                        HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                        // Row 7: 7-day local Diagnostics
                        SettingValueRow(
                            title = "Diagnostics",
                            subtitle = if (settings.diagnosticModeEnabled) {
                                "Recording (${diagStats.eventCount} event${if (diagStats.eventCount == 1) "" else "s"})"
                            } else {
                                "Off — 7-day local debug log"
                            },
                            valueText = if (settings.diagnosticModeEnabled) "On" else "Off",
                            valueColor = if (settings.diagnosticModeEnabled) {
                                CadenceColors.Mint
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            onClick = { showDiagnosticsDialog = true }
                        )
                    }
                }
            }

            // Quiet Privacy Footer
            item {
                Text(
                    text = "100% offline · Zero internet · Zero Accessibility",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 24.dp)
                )
            }
        }
    }

    // Appearance Dialog
    if (showAppearanceDialog) {
        AlertDialog(
            onDismissRequest = { showAppearanceDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Appearance") },
            text = {
                Column {
                    AppThemeMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setThemeMode(mode)
                                    showAppearanceDialog = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.themeMode == mode,
                                onClick = {
                                    viewModel.setThemeMode(mode)
                                    showAppearanceDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(mode.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAppearanceDialog = false }) { Text("Close") }
            }
        )
    }

    // Weekly Summary Schedule & Preview Dialog
    if (showWeeklyDialog) {
        val days = listOf(1 to "M", 2 to "T", 3 to "W", 4 to "T", 5 to "F", 6 to "S", 7 to "S")
        AlertDialog(
            onDismissRequest = { showWeeklyDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Weekly summary") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "Delivers total screen time, daily average, week-over-week change, and top apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        days.forEach { (iso, letter) ->
                            val selected = settings.weeklySummaryDayOfWeek == iso
                            Surface(
                                shape = CircleShape,
                                color = if (selected) CadenceColors.indigoAccent() else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        viewModel.updateWeeklySummary(
                                            enabled = true,
                                            dayOfWeek = iso,
                                            hour = settings.weeklySummaryHour,
                                            minute = settings.weeklySummaryMinute
                                        )
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = letter,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    TimeOfDayPickerChip(
                        label = "Delivery time",
                        minuteOfDay = settings.weeklySummaryHour * 60 + settings.weeklySummaryMinute,
                        onMinuteSelected = { min ->
                            viewModel.updateWeeklySummary(
                                enabled = true,
                                dayOfWeek = settings.weeklySummaryDayOfWeek,
                                hour = min / 60,
                                minute = min % 60
                            )
                        }
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    viewModel.sendTestWeeklySummaryNow()
                    showWeeklyDialog = false
                }) {
                    Text("Preview now", color = CadenceColors.indigoAccent())
                }
            },
            confirmButton = {
                TextButton(onClick = { showWeeklyDialog = false }) { Text("Done") }
            }
        )
    }

    // New-App Defaults Sheet (All Haptic Wheel Pickers)
    if (showDefaultsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showDefaultsSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text("New-app defaults", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Applied automatically when you pace a new app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = borderCol)

                SettingValueRow(
                    title = "Session block",
                    valueText = formatDurationShort(settings.defaultBlockSec),
                    onClick = { activeDefaultPicker = DefaultPickerKind.BLOCK }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                SettingValueRow(
                    title = "Cooldown",
                    valueText = if (settings.defaultCooldownSec > 0) formatDurationShort(settings.defaultCooldownSec) else "None",
                    onClick = { activeDefaultPicker = DefaultPickerKind.COOLDOWN }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                SettingValueRow(
                    title = "Grace window",
                    valueText = "${settings.defaultGraceSec}s",
                    onClick = { activeDefaultPicker = DefaultPickerKind.GRACE }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                SettingValueRow(
                    title = "Daily emergency passes",
                    valueText = if (settings.defaultDailyPasses > 0) "${settings.defaultDailyPasses}" else "Off",
                    onClick = { activeDefaultPicker = DefaultPickerKind.PASSES }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                SettingValueRow(
                    title = "Emergency pass length",
                    valueText = formatDurationShort(settings.defaultEmergencyExtensionSec),
                    onClick = { activeDefaultPicker = DefaultPickerKind.EMERGENCY_DURATION }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                TimeOfDayPickerChip(
                    label = "Daily reset time",
                    minuteOfDay = settings.dailyResetMinute,
                    onMinuteSelected = { viewModel.updateDailyResetMinute(it) }
                )
            }
        }
    }

    // Emergency Passes Dialog (passes/day + duration per pass)
    if (showEmergencyDialog) {
        AlertDialog(
            onDismissRequest = { showEmergencyDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Emergency passes") },
            text = {
                Column {
                    Text(
                        "Choose how many times per day you can override a lock (10s hold) and how long each emergency pass lasts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    SettingValueRow(
                        title = "Passes per day",
                        valueText = if (settings.defaultDailyPasses > 0) "${settings.defaultDailyPasses}" else "Off",
                        onClick = { activeDefaultPicker = DefaultPickerKind.PASSES }
                    )
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    SettingValueRow(
                        title = "Time per pass",
                        valueText = formatDurationShort(settings.defaultEmergencyExtensionSec),
                        onClick = { activeDefaultPicker = DefaultPickerKind.EMERGENCY_DURATION }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showEmergencyDialog = false }) { Text("Done") }
            }
        )
    }

    // Backup & Restore Dialog
    if (showBackupDialog) {
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Backup & restore") },
            text = {
                Column {
                    Text(
                        "Save or restore all app timers, lock profiles, and preferences locally as JSON.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    SettingValueRow(
                        title = "Export backup",
                        valueText = ".json",
                        onClick = {
                            showBackupDialog = false
                            exportLauncher.launch("cadence-backup.json")
                        }
                    )
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    SettingValueRow(
                        title = "Import backup",
                        valueText = ".json",
                        onClick = {
                            showBackupDialog = false
                            importLauncher.launch(arrayOf("application/json", "*/*"))
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showBackupDialog = false }) { Text("Close") }
            }
        )
    }

    // 7-day Diagnostic Mode Dialog
    if (showDiagnosticsDialog) {
        AlertDialog(
            onDismissRequest = { showDiagnosticsDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Diagnostics") },
            text = {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "7-day Diagnostic mode",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "100% local · auto-prunes >7 days · max 3 MB",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = settings.diagnosticModeEnabled,
                            onCheckedChange = { enabled ->
                                viewModel.setDiagnosticModeEnabled(enabled)
                                scope.launch { diagStats = viewModel.getDiagnosticStats() }
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = buildString {
                            append("Events recorded: ${diagStats.eventCount}\n")
                            append("Size: ${"%.1f".format(diagStats.fileSizeBytes / 1024.0)} KB\n")
                            append("Poll stalls (>2s): ${diagStats.pollStalls}\n")
                            append("Unlock races: ${diagStats.unlockRaces}\n")
                            append("Usage drifts (>15s): ${diagStats.usageDrifts}\n")
                            append("Service starts: ${diagStats.serviceRestarts}\n")
                            append("Crashes: ${diagStats.crashes}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    SettingValueRow(
                        title = "Export report",
                        valueText = ".txt",
                        onClick = {
                            val today = java.time.LocalDate.now().toString()
                            exportDiagLauncher.launch("cadence-diagnostics-$today.txt")
                        }
                    )
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    SettingValueRow(
                        title = "Share report",
                        valueText = "Send",
                        onClick = {
                            scope.launch {
                                val report = viewModel.buildDiagnosticReport()
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Cadence Diagnostics")
                                    putExtra(Intent.EXTRA_TEXT, report)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(sendIntent, "Share Cadence diagnostics"))
                                }
                            }
                        }
                    )
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    SettingValueRow(
                        title = "Clear logs",
                        valueText = "Reset",
                        valueColor = CadenceColors.Coral,
                        onClick = {
                            scope.launch {
                                viewModel.clearDiagnosticLogs()
                                diagStats = viewModel.getDiagnosticStats()
                            }
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showDiagnosticsDialog = false }) { Text("Done") }
            }
        )
    }

    // Haptic Wheel Pickers for Defaults
    when (activeDefaultPicker) {
        DefaultPickerKind.BLOCK -> {
            HapticDurationPickerDialog(
                title = "Default session block",
                mode = HapticPickerMode.MINUTES_ONLY,
                initialValue = settings.defaultBlockSec,
                minValue = 60,
                maxValue = 120 * 60,
                onDismiss = { activeDefaultPicker = null },
                onConfirm = { sec ->
                    viewModel.updateGlobalDefaults(
                        blockSec = sec,
                        graceSec = settings.defaultGraceSec,
                        cooldownSec = settings.defaultCooldownSec,
                        dailyPasses = settings.defaultDailyPasses,
                        emergencyExtSec = settings.defaultEmergencyExtensionSec,
                        reminderMode = settings.defaultReminderMode,
                        reminderLeadsSec = settings.defaultReminderLeadTimesSec
                    )
                    activeDefaultPicker = null
                }
            )
        }
        DefaultPickerKind.GRACE -> {
            HapticDurationPickerDialog(
                title = "Default grace window",
                mode = HapticPickerMode.SECONDS_ONLY,
                initialValue = settings.defaultGraceSec,
                minValue = 0,
                maxValue = 120,
                onDismiss = { activeDefaultPicker = null },
                onConfirm = { sec ->
                    viewModel.updateGlobalDefaults(
                        blockSec = settings.defaultBlockSec,
                        graceSec = sec,
                        cooldownSec = settings.defaultCooldownSec,
                        dailyPasses = settings.defaultDailyPasses,
                        emergencyExtSec = settings.defaultEmergencyExtensionSec,
                        reminderMode = settings.defaultReminderMode,
                        reminderLeadsSec = settings.defaultReminderLeadTimesSec
                    )
                    activeDefaultPicker = null
                }
            )
        }
        DefaultPickerKind.COOLDOWN -> {
            HapticDurationPickerDialog(
                title = "Default cooldown",
                mode = HapticPickerMode.MINUTES_ONLY,
                initialValue = settings.defaultCooldownSec,
                minValue = 0,
                maxValue = 180 * 60,
                clearButtonLabel = "None",
                onDismiss = { activeDefaultPicker = null },
                onClear = {
                    viewModel.updateGlobalDefaults(
                        blockSec = settings.defaultBlockSec,
                        graceSec = settings.defaultGraceSec,
                        cooldownSec = 0,
                        dailyPasses = settings.defaultDailyPasses,
                        emergencyExtSec = settings.defaultEmergencyExtensionSec,
                        reminderMode = settings.defaultReminderMode,
                        reminderLeadsSec = settings.defaultReminderLeadTimesSec
                    )
                    activeDefaultPicker = null
                },
                onConfirm = { sec ->
                    viewModel.updateGlobalDefaults(
                        blockSec = settings.defaultBlockSec,
                        graceSec = settings.defaultGraceSec,
                        cooldownSec = sec,
                        dailyPasses = settings.defaultDailyPasses,
                        emergencyExtSec = settings.defaultEmergencyExtensionSec,
                        reminderMode = settings.defaultReminderMode,
                        reminderLeadsSec = settings.defaultReminderLeadTimesSec
                    )
                    activeDefaultPicker = null
                }
            )
        }
        DefaultPickerKind.PASSES -> {
            HapticDurationPickerDialog(
                title = "Daily emergency passes",
                mode = HapticPickerMode.COUNT_ONLY,
                initialValue = settings.defaultDailyPasses,
                minValue = 0,
                maxValue = 10,
                onDismiss = { activeDefaultPicker = null },
                onConfirm = { count ->
                    viewModel.updateGlobalDefaults(
                        blockSec = settings.defaultBlockSec,
                        graceSec = settings.defaultGraceSec,
                        cooldownSec = settings.defaultCooldownSec,
                        dailyPasses = count,
                        emergencyExtSec = settings.defaultEmergencyExtensionSec,
                        reminderMode = settings.defaultReminderMode,
                        reminderLeadsSec = settings.defaultReminderLeadTimesSec
                    )
                    activeDefaultPicker = null
                }
            )
        }
        DefaultPickerKind.EMERGENCY_DURATION -> {
            HapticDurationPickerDialog(
                title = "Time per emergency pass",
                mode = HapticPickerMode.MINUTES_ONLY,
                initialValue = settings.defaultEmergencyExtensionSec,
                minValue = 60,
                maxValue = 30 * 60,
                onDismiss = { activeDefaultPicker = null },
                onConfirm = { sec ->
                    viewModel.updateGlobalDefaults(
                        blockSec = settings.defaultBlockSec,
                        graceSec = settings.defaultGraceSec,
                        cooldownSec = settings.defaultCooldownSec,
                        dailyPasses = settings.defaultDailyPasses,
                        emergencyExtSec = sec,
                        reminderMode = settings.defaultReminderMode,
                        reminderLeadsSec = settings.defaultReminderLeadTimesSec
                    )
                    activeDefaultPicker = null
                }
            )
        }
        DefaultPickerKind.MINDFUL_THRESHOLD -> {
            HapticDurationPickerDialog(
                title = "Pause after opens",
                mode = HapticPickerMode.COUNT_ONLY,
                initialValue = settings.mindfulPauseThreshold,
                minValue = 1,
                maxValue = 100,
                onDismiss = { activeDefaultPicker = null },
                onConfirm = { opens ->
                    viewModel.setMindfulPause(
                        enabled = true,
                        threshold = opens,
                        durationSec = settings.mindfulPauseDurationSec
                    )
                    activeDefaultPicker = null
                }
            )
        }
        null -> Unit
    }

    if (showExcludedPicker) {
        MultiAppPickerDialog(
            title = "Hidden from screen time",
            subtitle = "Selected apps won't be counted in Today or Weekly screen time charts.",
            installedApps = installedApps,
            initialSelected = settings.excludedScreenTimePackages,
            onDismiss = { showExcludedPicker = false },
            onConfirm = {
                viewModel.setExcludedScreenTimePackages(it)
                showExcludedPicker = false
            }
        )
    }
}
