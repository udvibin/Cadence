package com.cadence.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.cadence.app.domain.AppThemeMode
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.CadenceViewModel
import com.cadence.app.ui.components.HapticDurationPickerDialog
import com.cadence.app.ui.components.HapticPickerMode
import com.cadence.app.ui.components.PermissionStatusRow
import com.cadence.app.ui.components.SectionEyebrow
import com.cadence.app.ui.components.SettingValueRow
import com.cadence.app.ui.components.TimeOfDayPickerChip
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.util.PermissionChecker
import kotlinx.coroutines.launch

private enum class DefaultPickerKind {
    BLOCK,
    GRACE,
    COOLDOWN,
    PASSES
}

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

    var showExcludedPicker by remember { mutableStateOf(false) }
    var showAppearanceDialog by remember { mutableStateOf(false) }
    var activeDefaultPicker by remember { mutableStateOf<DefaultPickerKind?>(null) }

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
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Appearance Theme Switcher
            item {
                SectionEyebrow("Appearance")
                SettingValueRow(
                    title = "Theme",
                    subtitle = "Warm editorial sand or midnight dark",
                    valueText = settings.themeMode.label,
                    onClick = { showAppearanceDialog = true }
                )
                HorizontalDivider(color = borderCol)
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Permissions & Battery Health
            item {
                SectionEyebrow(
                    title = "Permissions & health",
                    trailingText = if (health.allCoreGranted) "Healthy" else "Action needed"
                )
                Spacer(modifier = Modifier.height(6.dp))
                PermissionStatusRow(
                    title = "Usage Access",
                    subtitle = "Zero-polling system screen time & weekly stats",
                    granted = health.usageAccessGranted,
                    icon = Icons.Rounded.QueryStats,
                    accentColor = CadenceColors.Indigo,
                    onAction = { runCatching { context.startActivity(PermissionChecker.usageAccessIntent(context)) } }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                PermissionStatusRow(
                    title = "Accessibility Service",
                    subtitle = "Instant app detection & block enforcement",
                    granted = health.accessibilityEnabled,
                    icon = Icons.Rounded.AccessibilityNew,
                    accentColor = CadenceColors.Cyan,
                    onAction = { runCatching { context.startActivity(PermissionChecker.accessibilitySettingsIntent()) } }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                PermissionStatusRow(
                    title = "Display Over Other Apps",
                    subtitle = "Reliable full-screen lock display",
                    granted = health.overlayGranted,
                    icon = Icons.Rounded.Layers,
                    accentColor = CadenceColors.Violet,
                    onAction = { runCatching { context.startActivity(PermissionChecker.overlayPermissionIntent(context)) } }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                PermissionStatusRow(
                    title = "Notifications",
                    subtitle = "Pre-expiry warnings & Weekly Screen Time digest",
                    granted = health.notificationsGranted,
                    icon = Icons.Rounded.NotificationsActive,
                    accentColor = CadenceColors.Amber,
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                PermissionStatusRow(
                    title = "Unrestricted Battery",
                    subtitle = "Prevents OEM killers from stopping schedules",
                    granted = health.batteryOptimizationIgnored,
                    icon = Icons.Rounded.BatterySaver,
                    accentColor = CadenceColors.Mint,
                    actionLabel = "Allow",
                    onAction = { runCatching { context.startActivity(PermissionChecker.batteryOptimizationIntent(context)) } }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                PermissionStatusRow(
                    title = "Exact Alarms",
                    subtitle = "Exact schedule & cooldown transitions",
                    granted = health.exactAlarmsGranted,
                    icon = Icons.Rounded.Alarm,
                    accentColor = CadenceColors.Indigo,
                    actionLabel = "Allow",
                    onAction = { runCatching { context.startActivity(PermissionChecker.exactAlarmSettingsIntent(context)) } }
                )
                HorizontalDivider(color = borderCol)
            }

            // Weekly Digest
            item {
                Spacer(modifier = Modifier.height(16.dp))
                SectionEyebrow("Weekly digest")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Weekly screen time summary", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            "Notification with total time, daily avg & top apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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

                if (settings.weeklySummaryEnabled) {
                    val days = listOf(1 to "M", 2 to "T", 3 to "W", 4 to "T", 5 to "F", 6 to "S", 7 to "S")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        days.forEach { (iso, letter) ->
                            val selected = settings.weeklySummaryDayOfWeek == iso
                            Surface(
                                shape = CircleShape,
                                color = if (selected) CadenceColors.indigoAccent() else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .size(36.dp)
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
                                        style = MaterialTheme.typography.labelLarge,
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
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.sendTestWeeklySummaryNow() }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Preview notification now",
                            style = MaterialTheme.typography.bodyLarge,
                            color = CadenceColors.indigoAccent(),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                HorizontalDivider(color = borderCol)
            }

            // Default Pacing (All Haptic Wheel Pickers!)
            item {
                Spacer(modifier = Modifier.height(16.dp))
                SectionEyebrow("Default pacing")
                SettingValueRow(
                    title = "Default session block",
                    valueText = formatDurationShort(settings.defaultBlockSec),
                    onClick = { activeDefaultPicker = DefaultPickerKind.BLOCK }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                SettingValueRow(
                    title = "Default grace window",
                    valueText = "${settings.defaultGraceSec}s",
                    onClick = { activeDefaultPicker = DefaultPickerKind.GRACE }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                SettingValueRow(
                    title = "Default cooldown",
                    valueText = if (settings.defaultCooldownSec > 0) formatDurationShort(settings.defaultCooldownSec) else "None",
                    onClick = { activeDefaultPicker = DefaultPickerKind.COOLDOWN }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                SettingValueRow(
                    title = "Daily emergency passes",
                    valueText = "${settings.defaultDailyPasses}",
                    onClick = { activeDefaultPicker = DefaultPickerKind.PASSES }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                TimeOfDayPickerChip(
                    label = "Daily reset time",
                    minuteOfDay = settings.dailyResetMinute,
                    onMinuteSelected = { viewModel.updateDailyResetMinute(it) }
                )
                HorizontalDivider(color = borderCol)
            }

            // Data & Privacy
            item {
                Spacer(modifier = Modifier.height(16.dp))
                SectionEyebrow("Data & privacy")
                SettingValueRow(
                    title = "Excluded from screen time",
                    valueText = "${settings.excludedScreenTimePackages.size} apps",
                    onClick = { showExcludedPicker = true }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    TextButton(onClick = { exportLauncher.launch("cadence-backup.json") }) {
                        Text("Export JSON", color = CadenceColors.indigoAccent())
                    }
                    TextButton(onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }) {
                        Text("Import JSON", color = CadenceColors.indigoAccent())
                    }
                }
                Text(
                    text = "100% offline · Zero internet permission · Zero background polling",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 24.dp)
                )
            }
        }
    }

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
                onDismiss = { activeDefaultPicker = null },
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
        null -> Unit
    }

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

    if (showExcludedPicker) {
        MultiAppPickerDialog(
            title = "Exclude from screen time",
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
