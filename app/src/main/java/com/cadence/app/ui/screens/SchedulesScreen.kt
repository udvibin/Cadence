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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cadence.app.data.db.LockProfileEntity
import com.cadence.app.data.db.LockProfileWithDetails
import com.cadence.app.data.db.ScheduleWindowEntity
import com.cadence.app.domain.InstalledAppInfo
import com.cadence.app.domain.ScheduleEvaluator
import com.cadence.app.ui.CadenceViewModel
import com.cadence.app.ui.components.AppIconView
import com.cadence.app.ui.components.CadenceCard
import com.cadence.app.ui.components.CadenceIcons
import com.cadence.app.ui.components.DayOfWeekSelector
import com.cadence.app.ui.components.SectionEyebrow
import com.cadence.app.ui.components.SettingValueRow
import com.cadence.app.ui.components.TimeOfDayPickerChip
import com.cadence.app.ui.theme.CadenceColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulesScreen(
    viewModel: CadenceViewModel,
    onBack: () -> Unit
) {
    val profiles by viewModel.profiles.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()
    val settings by viewModel.settings.collectAsState()

    var editingProfile by remember { mutableStateOf<LockProfileWithDetails?>(null) }
    var creatingNewProfile by remember { mutableStateOf(false) }
    var presetTemplate by remember { mutableStateOf<Pair<String, Triple<Int, Int, Int>>?>(null) }
    var showLockNowAppPicker by remember { mutableStateOf(false) }

    val borderCol = CadenceColors.cardBorder()
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Schedules & Focus", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        presetTemplate = null
                        creatingNewProfile = true
                    }) {
                        Icon(Icons.Rounded.Add, contentDescription = "New lock profile")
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
            // Focus Controls Card (Strict Mode + Lock Now Target Apps)
            item {
                CadenceCard(cornerRadius = 20.dp) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Strict Mode", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                Text(
                                    "Blocks emergency passes & rule edits while locked",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = settings.strictModeEnabled,
                                onCheckedChange = { viewModel.setStrictMode(it) }
                            )
                        }
                        HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                        SettingValueRow(
                            title = "Focus settings",
                            subtitle = if (settings.lockNowAllowlistMode) {
                                "Allow-only · locks everything except selected"
                            } else {
                                "Block-selected · locks chosen apps"
                            },
                            valueText = buildString {
                                append(if (settings.focusDefaultDurationMin > 0) "${settings.focusDefaultDurationMin}m" else "Until off")
                                append(" · ")
                                if (settings.lockNowAllowlistMode) {
                                    append("${settings.lockNowAllowedPackages.size} allowed")
                                } else if (settings.lockNowCustomPackages.isEmpty()) {
                                    append("Paced")
                                } else {
                                    append("${settings.lockNowCustomPackages.size} apps")
                                }
                            },
                            onClick = { showLockNowAppPicker = true }
                        )
                    }
                }
            }

            // Sleek Side-by-Side Quick Templates
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionEyebrow("Quick templates")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CadenceCard(
                            modifier = Modifier.weight(1f),
                            cornerRadius = 18.dp,
                            onClick = {
                                presetTemplate = "Night Wind-Down" to Triple(127, 23 * 60, 7 * 60)
                                creatingNewProfile = true
                            }
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = CadenceIcons.Bedtime,
                                    contentDescription = null,
                                    tint = CadenceColors.Violet,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text("Night", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "11 PM – 7 AM",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        CadenceCard(
                            modifier = Modifier.weight(1f),
                            cornerRadius = 18.dp,
                            onClick = {
                                presetTemplate = "Deep Work" to Triple(31, 9 * 60, 17 * 60)
                                creatingNewProfile = true
                            }
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = CadenceIcons.WorkOutline,
                                    contentDescription = null,
                                    tint = CadenceColors.Amber,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text("Work", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "9 AM – 5 PM · M–F",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item {
                SectionEyebrow(
                    title = "Lock profiles",
                    trailingText = if (profiles.isEmpty()) "None" else "${profiles.size}"
                )
            }

            if (profiles.isEmpty()) {
                item {
                    Text(
                        text = "Tap + in the top right or a template above to group apps onto a shared schedule.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            items(profiles, key = { it.profile.id }) { details ->
                CadenceCard(
                    cornerRadius = 18.dp,
                    onClick = { editingProfile = details }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = details.profile.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            val winSummary = details.windows.firstOrNull()?.let { w ->
                                "${ScheduleEvaluator.formatMinuteOfDay(w.startMinuteOfDay)} – ${ScheduleEvaluator.formatMinuteOfDay(w.endMinuteOfDay)}"
                            } ?: "No time window"
                            Text(
                                text = "$winSummary · ${details.apps.size} app${if (details.apps.size == 1) "" else "s"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = details.profile.isEnabled,
                            onCheckedChange = { enabled ->
                                viewModel.toggleProfileEnabled(details.profile.id, enabled)
                            }
                        )
                    }
                }
            }
        }
    }

    if (creatingNewProfile || editingProfile != null) {
        val current = editingProfile
        val defaultName = current?.profile?.name ?: presetTemplate?.first ?: "Focus Mode"
        val defaultWindow = current?.windows?.firstOrNull() ?: presetTemplate?.second?.let { (mask, s, e) ->
            ScheduleWindowEntity(daysBitmask = mask, startMinuteOfDay = s, endMinuteOfDay = e)
        } ?: ScheduleWindowEntity(daysBitmask = 127, startMinuteOfDay = 23 * 60, endMinuteOfDay = 7 * 60)

        ProfileEditorSheet(
            initialId = current?.profile?.id ?: 0L,
            initialName = defaultName,
            initialEnabled = current?.profile?.isEnabled ?: true,
            initialWindow = defaultWindow,
            initialApps = current?.apps?.map { it.packageName }?.toSet() ?: emptySet(),
            installedApps = installedApps,
            onDismiss = {
                creatingNewProfile = false
                editingProfile = null
            },
            onSave = { entity, apps, window ->
                viewModel.saveLockProfile(entity, apps, listOf(window))
                creatingNewProfile = false
                editingProfile = null
            },
            onDelete = if (current != null) {
                {
                    viewModel.deleteProfile(current.profile.id)
                    editingProfile = null
                }
            } else null
        )
    }

    if (showLockNowAppPicker) {
        FocusConfigSheet(
            initialAllowlistMode = settings.lockNowAllowlistMode,
            initialBlockedPackages = settings.lockNowCustomPackages,
            initialAllowedPackages = settings.lockNowAllowedPackages,
            initialDefaultDurationMin = settings.focusDefaultDurationMin,
            installedApps = installedApps,
            strictLocked = settings.strictModeEnabled && settings.lockNowActive,
            onDismiss = { showLockNowAppPicker = false },
            onSave = { allowlistMode, blocked, allowed, durationMin ->
                viewModel.setFocusConfig(allowlistMode, blocked, allowed, durationMin)
                showLockNowAppPicker = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileEditorSheet(
    initialId: Long,
    initialName: String,
    initialEnabled: Boolean,
    initialWindow: ScheduleWindowEntity,
    initialApps: Set<String>,
    installedApps: List<InstalledAppInfo>,
    onDismiss: () -> Unit,
    onSave: (LockProfileEntity, Set<String>, ScheduleWindowEntity) -> Unit,
    onDelete: (() -> Unit)?
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf(initialName) }
    var daysMask by remember { mutableIntStateOf(initialWindow.daysBitmask) }
    var startMin by remember { mutableIntStateOf(initialWindow.startMinuteOfDay) }
    var endMin by remember { mutableIntStateOf(initialWindow.endMinuteOfDay) }
    var selectedApps by remember { mutableStateOf(initialApps) }
    var showAppPicker by remember { mutableStateOf(false) }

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
            Text(
                text = if (initialId == 0L) "New lock profile" else "Edit lock profile",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = borderCol)

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                SectionEyebrow("Active days")
                DayOfWeekSelector(daysBitmask = daysMask, onChanged = { daysMask = it })

                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                TimeOfDayPickerChip(
                    label = "Start lock",
                    minuteOfDay = startMin,
                    onMinuteSelected = { startMin = it }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))
                TimeOfDayPickerChip(
                    label = "End lock",
                    minuteOfDay = endMin,
                    onMinuteSelected = { endMin = it }
                )

                if (endMin <= startMin) {
                    Text(
                        text = "Overnight: locks ${ScheduleEvaluator.formatMinuteOfDay(startMin)} until ${ScheduleEvaluator.formatMinuteOfDay(endMin)} next morning.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(color = borderCol.copy(alpha = 0.55f))

                SettingValueRow(
                    title = "Apps in profile",
                    valueText = "${selectedApps.size} selected",
                    onClick = { showAppPicker = true }
                )
            }

            HorizontalDivider(color = borderCol)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete profile", tint = CadenceColors.Coral)
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onSave(
                            LockProfileEntity(
                                id = initialId,
                                name = name.trim(),
                                isEnabled = initialEnabled
                            ),
                            selectedApps,
                            ScheduleWindowEntity(
                                label = name.trim(),
                                daysBitmask = daysMask,
                                startMinuteOfDay = startMin,
                                endMinuteOfDay = endMin,
                                isEnabled = true
                            )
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

    if (showAppPicker) {
        MultiAppPickerDialog(
            title = "Select apps",
            subtitle = "Choose which apps lock during this schedule.",
            installedApps = installedApps,
            initialSelected = selectedApps,
            onDismiss = { showAppPicker = false },
            onConfirm = {
                selectedApps = it
                showAppPicker = false
            }
        )
    }
}

@Composable
fun MultiAppPickerDialog(
    title: String,
    subtitle: String,
    installedApps: List<InstalledAppInfo>,
    initialSelected: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit
) {
    var selected by remember { mutableStateOf(initialSelected) }
    var search by remember { mutableStateOf("") }
    val filtered = remember(installedApps, search) {
        installedApps.filter {
            search.isBlank() || it.label.contains(search, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search apps…") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(modifier = Modifier.height(300.dp)) {
                    items(filtered, key = { it.packageName }) { app ->
                        val checked = app.packageName in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = if (checked) selected - app.packageName else selected + app.packageName
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selected = if (it) selected + app.packageName else selected - app.packageName
                                }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            AppIconView(packageName = app.packageName, size = 32.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(app.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selected) }) { Text("Done (${selected.size})") }
        },
        dismissButton = {
            Row {
                if (selected.isNotEmpty()) {
                    TextButton(onClick = { selected = emptySet() }) { Text("Clear") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
