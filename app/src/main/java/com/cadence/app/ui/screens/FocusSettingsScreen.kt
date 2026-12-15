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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cadence.app.domain.AppSearchMatcher
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.CadenceViewModel
import com.cadence.app.ui.components.AppIconView
import com.cadence.app.ui.components.CadenceIcons
import com.cadence.app.ui.components.HapticDurationPickerDialog
import com.cadence.app.ui.components.HapticPickerMode
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.ui.theme.TabularNumStyle

/**
 * Full-screen spacious Focus Settings editor:
 * - Zero cramped bottom-sheet scrolling or wasted dead space.
 * - Ranked search puts exact/prefix matches first ("x" -> X, "swi" -> Swiggy).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusSettingsScreen(
    viewModel: CadenceViewModel,
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()

    val strictLocked = settings.strictModeEnabled && settings.lockNowActive && settings.lockNowUntilEpochMs != null
    val pkgSetSaver = remember {
        listSaver<Set<String>, String>(
            save = { it.toList() },
            restore = { it.toSet() }
        )
    }
    var allowlistMode by rememberSaveable { mutableStateOf(settings.lockNowAllowlistMode) }
    var blockedPkgs by rememberSaveable(stateSaver = pkgSetSaver) { mutableStateOf(settings.lockNowCustomPackages) }
    var allowedPkgs by rememberSaveable(stateSaver = pkgSetSaver) { mutableStateOf(settings.lockNowAllowedPackages) }
    var durationMin by rememberSaveable { mutableIntStateOf(settings.focusDefaultDurationMin) }
    var showDurationPicker by remember { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }

    val activeSet = if (allowlistMode) allowedPkgs else blockedPkgs
    val filteredApps = remember(installedApps, search, activeSet) {
        AppSearchMatcher.filterAndRank(
            apps = installedApps,
            query = search,
            priorityPackages = activeSet
        )
    }

    val borderCol = CadenceColors.cardBorder()
    val accent = CadenceColors.indigoAccent()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Focus settings", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Button(
                        enabled = !strictLocked,
                        onClick = {
                            viewModel.setFocusConfig(allowlistMode, blockedPkgs, allowedPkgs, durationMin)
                            onBack()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        Text("Save", fontWeight = FontWeight.SemiBold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            // Compact top configuration block (minimal vertical chrome so apps occupy most of screen)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (strictLocked) {
                    Text(
                        text = "Strict Mode is active — Focus settings unlock when the timer ends.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CadenceColors.Coral
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = !strictLocked) { showDurationPicker = true }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Session length",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (durationMin > 0) formatDurationShort(durationMin * 60) else "Until off",
                            style = MaterialTheme.typography.titleSmall.merge(TabularNumStyle),
                            fontWeight = FontWeight.SemiBold,
                            color = accent
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = CadenceIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // 2-Mode Segmented Switch: Allow only vs Block selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FocusScreenModeTab(
                        label = "Allow only",
                        selected = allowlistMode,
                        enabled = !strictLocked,
                        onClick = { allowlistMode = true },
                        modifier = Modifier.weight(1f)
                    )
                    FocusScreenModeTab(
                        label = "Block selected",
                        selected = !allowlistMode,
                        enabled = !strictLocked,
                        onClick = { allowlistMode = false },
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = if (allowlistMode) {
                        "Locks everything except selected apps (Phone, Clock & Camera stay open)."
                    } else {
                        "Locks checked apps (or all paced apps if none are checked)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search apps…") },
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    trailingIcon = {
                        if (search.isNotEmpty()) {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedBorderColor = accent,
                        unfocusedBorderColor = borderCol
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (allowlistMode) {
                            "${allowedPkgs.size} allowed · Essentials safe"
                        } else {
                            "${blockedPkgs.size} selected"
                        },
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (activeSet.isNotEmpty() && !strictLocked) {
                        TextButton(
                            onClick = {
                                if (allowlistMode) allowedPkgs = emptySet() else blockedPkgs = emptySet()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Clear all", color = CadenceColors.Coral)
                        }
                    }
                }
            }

            HorizontalDivider(color = borderCol.copy(alpha = 0.7f))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                items(filteredApps, key = { it.packageName }) { app ->
                    val checked = app.packageName in activeSet
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !strictLocked) {
                                if (allowlistMode) {
                                    allowedPkgs = if (checked) allowedPkgs - app.packageName else allowedPkgs + app.packageName
                                } else {
                                    blockedPkgs = if (checked) blockedPkgs - app.packageName else blockedPkgs + app.packageName
                                }
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            enabled = !strictLocked,
                            onCheckedChange = { isChecked ->
                                if (allowlistMode) {
                                    allowedPkgs = if (isChecked) allowedPkgs + app.packageName else allowedPkgs - app.packageName
                                } else {
                                    blockedPkgs = if (isChecked) blockedPkgs + app.packageName else blockedPkgs - app.packageName
                                }
                            }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        AppIconView(packageName = app.packageName, size = 36.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    if (showDurationPicker) {
        HapticDurationPickerDialog(
            title = "Focus length",
            mode = HapticPickerMode.HOURS_MINUTES,
            initialValue = (if (durationMin > 0) durationMin else 25) * 60,
            minValue = 60,
            maxValue = 8 * 3600,
            clearButtonLabel = "Until off",
            onDismiss = { showDurationPicker = false },
            onClear = {
                durationMin = 0
                showDurationPicker = false
            },
            onConfirm = { sec ->
                durationMin = (sec / 60).coerceAtLeast(1)
                showDurationPicker = false
            }
        )
    }
}

@Composable
private fun FocusScreenModeTab(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(9.dp),
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent,
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier.padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) CadenceColors.indigoAccent() else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
