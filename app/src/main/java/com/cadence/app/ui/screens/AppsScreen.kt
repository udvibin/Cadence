package com.cadence.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cadence.app.data.db.AppRuleEntity
import com.cadence.app.data.db.ScheduleWindowEntity
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.domain.InstalledAppInfo
import com.cadence.app.domain.ReminderMode
import com.cadence.app.domain.ScheduleEvaluator
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.domain.formatLeadTimesCsv
import com.cadence.app.domain.parseLeadTimesCsv
import com.cadence.app.ui.CadenceViewModel
import com.cadence.app.ui.components.AppIconView
import com.cadence.app.ui.components.CadenceIcons
import com.cadence.app.ui.components.DayOfWeekSelector
import com.cadence.app.ui.components.HapticDurationPickerDialog
import com.cadence.app.ui.components.HapticPickerMode
import com.cadence.app.ui.components.SectionEyebrow
import com.cadence.app.ui.components.SettingValueRow
import com.cadence.app.ui.components.TimeOfDayPickerChip
import com.cadence.app.ui.theme.CadenceColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllAppsScreen(
    viewModel: CadenceViewModel,
    onBack: () -> Unit,
    onSelectApp: (String) -> Unit
) {
    val installedApps by viewModel.installedApps.collectAsState()
    val rules by viewModel.rules.collectAsState()
    val rulesByPkg = remember(rules) { rules.associateBy { it.packageName } }

    var query by rememberSaveable { mutableStateOf("") }
    var showOnlyPaced by rememberSaveable { mutableStateOf(false) }

    val filtered = remember(installedApps, rulesByPkg, query, showOnlyPaced) {
        installedApps
            .filter { app ->
                val matchesSearch = query.isBlank() ||
                    app.label.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true)
                val matchesFilter = !showOnlyPaced || rulesByPkg.containsKey(app.packageName)
                matchesSearch && matchesFilter
            }
            .sortedWith(
                compareByDescending<InstalledAppInfo> { rulesByPkg[it.packageName]?.isEnabled == true }
                    .thenByDescending { rulesByPkg.containsKey(it.packageName) }
                    .thenBy { it.label.lowercase() }
            )
    }

    val borderCol = CadenceColors.cardBorder()
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("All apps", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { showOnlyPaced = !showOnlyPaced }) {
                        Text(
                            text = if (showOnlyPaced) "Show all" else "Paced (${rules.size})",
                            color = CadenceColors.indigoAccent()
                        )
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search apps…") },
                leadingIcon = {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedBorderColor = CadenceColors.indigoAccent(),
                    unfocusedBorderColor = borderCol
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) {
                itemsIndexed(filtered, key = { _, app -> app.packageName }) { idx, app ->
                    val rule = rulesByPkg[app.packageName]
                    val rowShape = when {
                        filtered.size == 1 -> RoundedCornerShape(20.dp)
                        idx == 0 -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                        idx == filtered.lastIndex -> RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
                        else -> RectangleShape
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = rowShape
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectApp(app.packageName) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AppIconView(packageName = app.packageName, size = 40.dp)
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (rule != null) summarizeRule(rule) else "No timer",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (rule?.isEnabled == true) {
                                            CadenceColors.indigoAccent()
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = if (rule != null) CadenceIcons.HourglassFilled else CadenceIcons.HourglassEmpty,
                                    contentDescription = if (rule != null) "Paced" else "Set timer",
                                    tint = when {
                                        rule?.isEnabled == true -> CadenceColors.indigoAccent()
                                        rule != null -> MaterialTheme.colorScheme.onSurfaceVariant
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (idx < filtered.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = borderCol.copy(alpha = 0.55f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

fun summarizeRule(rule: AppRuleEntity): String {
    if (!rule.isEnabled) return "Paused"
    val parts = ArrayList<String>()
    rule.dailyLimitSec?.let { parts.add("${formatDurationShort(it)}/day") }
    rule.sessionBlockSec?.let { parts.add("${formatDurationShort(it)} blocks") }
    if (rule.sessionBlockSec != null && rule.cooldownSec > 0) {
        parts.add("${formatDurationShort(rule.cooldownSec)} cooldown")
    }
    return if (parts.isEmpty()) "Scheduled / Lock Now" else parts.joinToString(" · ")
}

private enum class RulePickerKind {
    DAILY_LIMIT,
    SESSION_BLOCK,
    GRACE_WINDOW,
    COOLDOWN
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRuleEditorSheet(
    packageName: String,
    appLabel: String,
    existingRule: AppRuleEntity?,
    existingSchedules: List<ScheduleWindowEntity>,
    defaults: GlobalSettings,
    strictLocked: Boolean,
    onDismiss: () -> Unit,
    onSave: (AppRuleEntity, List<ScheduleWindowEntity>) -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var isEnabled by remember { mutableStateOf(existingRule?.isEnabled ?: true) }
    var dailyLimitSec by remember { mutableStateOf(existingRule?.dailyLimitSec) }
    var sessionBlockSec by remember {
        mutableStateOf(
            if (existingRule != null) existingRule.sessionBlockSec else defaults.defaultBlockSec
        )
    }
    var graceSec by remember { mutableIntStateOf(existingRule?.graceWindowSec ?: defaults.defaultGraceSec) }
    var cooldownSec by remember { mutableIntStateOf(existingRule?.cooldownSec ?: defaults.defaultCooldownSec) }
    var reminderMode by remember {
        mutableStateOf(
            if (existingRule != null) ReminderMode.fromName(existingRule.reminderMode)
            else defaults.defaultReminderMode
        )
    }
    var selectedLeadTimes by remember {
        mutableStateOf(
            if (existingRule != null) parseLeadTimesCsv(existingRule.reminderLeadTimesCsv)
            else defaults.defaultReminderLeadTimesSec
        )
    }
    var pinToWidget by remember { mutableStateOf(existingRule?.pinToWidget ?: false) }

    val schedules = remember { mutableStateListOf<ScheduleWindowEntity>().apply { addAll(existingSchedules) } }

    var showMoreOptions by remember { mutableStateOf(false) }
    var activePicker by remember { mutableStateOf<RulePickerKind?>(null) }
    var showReminderDialog by remember { mutableStateOf(false) }
    var showScheduleDialog by remember { mutableStateOf(false) }
    var showAddScheduleForm by remember { mutableStateOf(false) }

    val borderCol = CadenceColors.cardBorder()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .padding(horizontal = 20.dp)
        ) {
            // Clean Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                AppIconView(packageName = packageName, size = 42.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(appLabel, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = if (strictLocked) "Strict Mode locked" else "App timer",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (strictLocked) CadenceColors.Coral else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = isEnabled,
                    enabled = !strictLocked,
                    onCheckedChange = { isEnabled = it }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = borderCol)

            // Focused 3-Row Essential View + Collapsible More Options
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                SettingValueRow(
                    title = "Daily limit",
                    valueText = dailyLimitSec?.let { formatDurationShort(it) } ?: "No limit",
                    valueColor = if (dailyLimitSec != null) CadenceColors.indigoAccent() else MaterialTheme.colorScheme.onSurfaceVariant,
                    enabled = !strictLocked,
                    onClick = { activePicker = RulePickerKind.DAILY_LIMIT }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                SettingValueRow(
                    title = "Session block",
                    valueText = sessionBlockSec?.let { formatDurationShort(it) } ?: "Off",
                    valueColor = if (sessionBlockSec != null) CadenceColors.indigoAccent() else MaterialTheme.colorScheme.onSurfaceVariant,
                    enabled = !strictLocked,
                    onClick = { activePicker = RulePickerKind.SESSION_BLOCK }
                )

                if (sessionBlockSec != null) {
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    SettingValueRow(
                        title = "Cooldown",
                        valueText = if (cooldownSec > 0) formatDurationShort(cooldownSec) else "None",
                        valueColor = if (cooldownSec > 0) CadenceColors.Amber else MaterialTheme.colorScheme.onSurfaceVariant,
                        enabled = !strictLocked,
                        onClick = { activePicker = RulePickerKind.COOLDOWN }
                    )
                }

                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                // Expandable "More options" row
                val moreSummary = buildList {
                    if (sessionBlockSec != null) add("${graceSec}s grace")
                    if (reminderMode != ReminderMode.OFF) {
                        add("${selectedLeadTimes.size} alert${if (selectedLeadTimes.size == 1) "" else "s"}")
                    } else {
                        add("reminders off")
                    }
                    if (schedules.isNotEmpty()) add("${schedules.size} schedule${if (schedules.size == 1) "" else "s"}")
                }.joinToString(" · ")

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showMoreOptions = !showMoreOptions }
                        .padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "More options",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = moreSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (showMoreOptions) CadenceIcons.ExpandLess else CadenceIcons.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(visible = showMoreOptions) {
                    Column {
                        if (sessionBlockSec != null) {
                            HorizontalDivider(color = borderCol.copy(alpha = 0.45f))
                            SettingValueRow(
                                title = "Grace window",
                                subtitle = "Brief return keeps the active block",
                                valueText = "${graceSec}s",
                                enabled = !strictLocked,
                                onClick = { activePicker = RulePickerKind.GRACE_WINDOW }
                            )
                        }

                        HorizontalDivider(color = borderCol.copy(alpha = 0.45f))
                        val reminderSummary = if (reminderMode == ReminderMode.OFF) {
                            "Off"
                        } else {
                            val leads = if (selectedLeadTimes.isEmpty()) "none"
                            else selectedLeadTimes.sortedDescending().joinToString(", ") { formatDurationShort(it) }
                            "${reminderMode.label} · $leads"
                        }
                        SettingValueRow(
                            title = "Reminders & haptics",
                            subtitle = reminderSummary,
                            valueText = if (reminderMode == ReminderMode.OFF) "Off" else "${selectedLeadTimes.size} alert${if (selectedLeadTimes.size == 1) "" else "s"}",
                            enabled = !strictLocked,
                            onClick = { showReminderDialog = true }
                        )

                        HorizontalDivider(color = borderCol.copy(alpha = 0.45f))
                        SettingValueRow(
                            title = "Lock schedules",
                            subtitle = if (schedules.isEmpty()) "None" else schedules.joinToString(", ") {
                                "${it.label.ifBlank { "Locked" }} (${ScheduleEvaluator.formatMinuteOfDay(it.startMinuteOfDay)}–${ScheduleEvaluator.formatMinuteOfDay(it.endMinuteOfDay)})"
                            },
                            valueText = if (schedules.isEmpty()) "None" else "${schedules.size}",
                            enabled = !strictLocked,
                            onClick = { showScheduleDialog = true }
                        )

                        HorizontalDivider(color = borderCol.copy(alpha = 0.45f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Pin to Today widget", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                Text(
                                    "Show first on home screen widget",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = pinToWidget, onCheckedChange = { pinToWidget = it })
                        }
                    }
                }
            }

            HorizontalDivider(color = borderCol)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (existingRule != null) {
                    TextButton(
                        onClick = onDelete,
                        enabled = !strictLocked
                    ) {
                        Text("Remove", color = CadenceColors.Coral)
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
                Button(
                    enabled = !strictLocked,
                    onClick = {
                        onSave(
                            AppRuleEntity(
                                packageName = packageName,
                                isEnabled = isEnabled,
                                dailyLimitSec = dailyLimitSec,
                                sessionBlockSec = sessionBlockSec,
                                graceWindowSec = graceSec,
                                cooldownSec = cooldownSec,
                                reminderMode = reminderMode.name,
                                reminderLeadTimesCsv = formatLeadTimesCsv(selectedLeadTimes),
                                customEmergencyPasses = existingRule?.customEmergencyPasses,
                                pinToWidget = pinToWidget
                            ),
                            schedules.toList()
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CadenceColors.indigoAccent()),
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Save", color = Color.White, modifier = Modifier.padding(horizontal = 10.dp))
                }
            }
        }
    }

    when (activePicker) {
        RulePickerKind.DAILY_LIMIT -> {
            HapticDurationPickerDialog(
                title = "Daily limit",
                mode = HapticPickerMode.HOURS_MINUTES,
                initialValue = dailyLimitSec ?: (45 * 60),
                minValue = 60,
                maxValue = 12 * 3600,
                clearButtonLabel = "No limit",
                onDismiss = { activePicker = null },
                onClear = {
                    dailyLimitSec = null
                    activePicker = null
                },
                onConfirm = { sec ->
                    dailyLimitSec = sec.takeIf { it > 0 }
                    activePicker = null
                }
            )
        }
        RulePickerKind.SESSION_BLOCK -> {
            HapticDurationPickerDialog(
                title = "Session block",
                mode = HapticPickerMode.MINUTES_ONLY,
                initialValue = sessionBlockSec ?: (5 * 60),
                minValue = 60,
                maxValue = 120 * 60,
                clearButtonLabel = "Off",
                onDismiss = { activePicker = null },
                onClear = {
                    sessionBlockSec = null
                    activePicker = null
                },
                onConfirm = { sec ->
                    sessionBlockSec = sec.takeIf { it > 0 }
                    activePicker = null
                }
            )
        }
        RulePickerKind.GRACE_WINDOW -> {
            HapticDurationPickerDialog(
                title = "Grace window",
                mode = HapticPickerMode.SECONDS_ONLY,
                initialValue = graceSec,
                minValue = 0,
                maxValue = 120,
                onDismiss = { activePicker = null },
                onConfirm = { sec ->
                    graceSec = sec
                    activePicker = null
                }
            )
        }
        RulePickerKind.COOLDOWN -> {
            HapticDurationPickerDialog(
                title = "Cooldown",
                mode = HapticPickerMode.MINUTES_ONLY,
                initialValue = cooldownSec,
                minValue = 0,
                maxValue = 180 * 60,
                clearButtonLabel = "None",
                onDismiss = { activePicker = null },
                onClear = {
                    cooldownSec = 0
                    activePicker = null
                },
                onConfirm = { sec ->
                    cooldownSec = sec
                    activePicker = null
                }
            )
        }
        null -> Unit
    }

    if (showReminderDialog) {
        var showLeadPicker by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showReminderDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Reminders & haptics") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ReminderMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { reminderMode = mode }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = reminderMode == mode,
                                onClick = { reminderMode = mode }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    if (reminderMode != ReminderMode.OFF) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = borderCol)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionEyebrow("Warn before expiry", modifier = Modifier.weight(1f))
                            TextButton(onClick = { showLeadPicker = true }) {
                                Text("+ Add", color = CadenceColors.indigoAccent())
                            }
                        }
                        selectedLeadTimes.sortedDescending().forEach { sec ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${formatDurationShort(sec)} before end",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                IconButton(onClick = { selectedLeadTimes = selectedLeadTimes - sec }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove", tint = CadenceColors.Coral)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showReminderDialog = false }) { Text("Done") }
            }
        )

        if (showLeadPicker) {
            HapticDurationPickerDialog(
                title = "Add reminder lead time",
                mode = HapticPickerMode.SECONDS_ONLY,
                initialValue = 30,
                minValue = 10,
                maxValue = 300,
                onDismiss = { showLeadPicker = false },
                onConfirm = { sec ->
                    selectedLeadTimes = (selectedLeadTimes + sec).distinct().sortedDescending()
                    showLeadPicker = false
                }
            )
        }
    }

    if (showScheduleDialog) {
        AlertDialog(
            onDismissRequest = { showScheduleDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Lock schedules") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (schedules.isEmpty()) {
                        Text(
                            "No custom schedules for $appLabel.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        schedules.forEachIndexed { idx, w ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${w.label.ifBlank { "Locked" }} · ${ScheduleEvaluator.formatMinuteOfDay(w.startMinuteOfDay)}–${ScheduleEvaluator.formatMinuteOfDay(w.endMinuteOfDay)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { schedules.removeAt(idx) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove", tint = CadenceColors.Coral)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showScheduleDialog = false }) { Text("Done") }
            },
            dismissButton = {
                TextButton(onClick = { showAddScheduleForm = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add window")
                }
            }
        )
    }

    if (showAddScheduleForm) {
        var label by remember { mutableStateOf("Night Lock") }
        var daysMask by remember { mutableIntStateOf(127) }
        var startMin by remember { mutableIntStateOf(23 * 60) }
        var endMin by remember { mutableIntStateOf(7 * 60) }

        AlertDialog(
            onDismissRequest = { showAddScheduleForm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Add lock window") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    DayOfWeekSelector(daysBitmask = daysMask, onChanged = { daysMask = it })
                    HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                    TimeOfDayPickerChip(
                        label = "Start",
                        minuteOfDay = startMin,
                        onMinuteSelected = { startMin = it }
                    )
                    TimeOfDayPickerChip(
                        label = "End",
                        minuteOfDay = endMin,
                        onMinuteSelected = { endMin = it }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    schedules.add(
                        ScheduleWindowEntity(
                            packageName = packageName,
                            label = label.ifBlank { "Scheduled lock" },
                            daysBitmask = daysMask,
                            startMinuteOfDay = startMin,
                            endMinuteOfDay = endMin,
                            isEnabled = true
                        )
                    )
                    showAddScheduleForm = false
                }) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showAddScheduleForm = false }) { Text("Cancel") }
            }
        )
    }
}
