package com.cadence.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cadence.app.data.db.AppRuleEntity
import com.cadence.app.domain.AppLockStatus
import com.cadence.app.domain.InstalledAppInfo
import com.cadence.app.domain.LockReason
import com.cadence.app.domain.formatDurationClock
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.CadenceViewModel
import com.cadence.app.ui.components.AppIconView
import com.cadence.app.ui.components.CadenceCard
import com.cadence.app.ui.components.CadenceIcons
import com.cadence.app.ui.components.HapticDurationPickerDialog
import com.cadence.app.ui.components.HapticPickerMode
import com.cadence.app.ui.components.PacingPillBar
import com.cadence.app.ui.components.RingSegment
import com.cadence.app.ui.components.ScreenTimeDonutRing
import com.cadence.app.ui.components.SectionEyebrow
import com.cadence.app.ui.components.UltraFocusParticlesBackground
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
    val opensToday: Int,
    val rule: AppRuleEntity?,
    val lockStatus: AppLockStatus
)

/**
 * Editorial Digital Wellbeing-inspired Hub:
 * - Scrolling header (never fixed) with Refresh left of Trend Graph icon + 3-dot overflow.
 * - Architectural clickable donut ring with live open counts.
 * - Reimagined Focus card supporting BOTH Allow-only (Deep Focus) and Block-selected modes + 1-tap timers.
 * - Apps section directly on an elevated warm ivory / midnight card.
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
    val profiles by viewModel.profiles.collectAsState()
    val todaySummary by viewModel.todaySummary.collectAsState()
    val health by viewModel.permissionHealth.collectAsState()
    val revision by viewModel.engineRevision.collectAsState()

    var menuExpanded by remember { mutableStateOf(false) }
    var showFocusConfigSheet by remember { mutableStateOf(false) }

    val rulesByPkg = remember(rules) { rules.associateBy { it.packageName } }

    val homeAppRows = remember(rules, todaySummary, revision) {
        val list = ArrayList<HomeAppRowModel>()
        val seen = HashSet<String>()
        for (rule in rules.filter { it.isEnabled }) {
            seen.add(rule.packageName)
            list.add(
                HomeAppRowModel(
                    packageName = rule.packageName,
                    label = viewModel.container.installedApps.getAppLabel(rule.packageName),
                    usedTodaySec = viewModel.getTrackedUsedTodaySec(rule.packageName),
                    opensToday = viewModel.getTrackedOpensToday(rule.packageName),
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
                        opensToday = maxOf(stat.launchCount, viewModel.getTrackedOpensToday(stat.packageName)),
                        rule = rulesByPkg[stat.packageName],
                        lockStatus = viewModel.evaluateLockStatus(stat.packageName)
                    )
                )
            }
            if (list.size >= 12) break
        }
        list
    }

    val dateLabel = remember(todaySummary?.dateKey) {
        LocalDate.now().format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
    }
    val borderCol = CadenceColors.cardBorder()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Non-Fixed Scrolling Top Header: Refresh -> Trend Graph -> 3-dots
            item(key = "header") {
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
                        IconButton(onClick = { viewModel.refreshPermissionsAndScreenTime(invalidateWeekly = true) }) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh screen time",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onOpenMetrics) {
                            Icon(
                                imageVector = CadenceIcons.BarChart,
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
                item(key = "perms") {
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
                            imageVector = CadenceIcons.WarningAmber,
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

            // Architectural Clickable Donut Ring (Top 3–4 + Other + total opens)
            item(key = "donut") {
                val totalToday = todaySummary?.totalForegroundSec ?: 0
                val appStats = todaySummary?.appStats.orEmpty()
                val totalOpens = remember(appStats) { appStats.sumOf { it.launchCount } }
                val ringSegments = remember(appStats, totalToday) {
                    if (appStats.size <= 4) {
                        appStats.map {
                            RingSegment(
                                packageName = it.packageName,
                                label = it.label,
                                seconds = it.totalForegroundSec
                            )
                        }
                    } else {
                        val top = appStats.take(3).map {
                            RingSegment(
                                packageName = it.packageName,
                                label = it.label,
                                seconds = it.totalForegroundSec
                            )
                        }
                        val restSec = appStats.drop(3).sumOf { it.totalForegroundSec }
                        if (restSec > 0) top + RingSegment(null, "Other", restSec) else top
                    }
                }
                val subtitle = when {
                    !health.usageAccessGranted -> "Grant Usage Access"
                    totalOpens > 0 -> "Today · $totalOpens open${if (totalOpens == 1) "" else "s"}"
                    else -> "Today · ${appStats.size} app${if (appStats.size == 1) "" else "s"}"
                }

                ScreenTimeDonutRing(
                    totalSec = totalToday,
                    subtitle = subtitle,
                    segments = ringSegments,
                    onCenterAppClick = onEditApp
                )
            }

            // Clean single-bar Focus control (no bubbles): 1 tap toggles saved Focus settings; tap bar to edit
            item(key = "focus") {
                val blockedCount = remember(settings.lockNowCustomPackages, rules, profiles) {
                    if (settings.lockNowCustomPackages.isNotEmpty()) {
                        settings.lockNowCustomPackages.size
                    } else {
                        val pkgs = HashSet<String>()
                        rules.filter { it.isEnabled }.forEach { pkgs.add(it.packageName) }
                        profiles.filter { it.profile.isEnabled }.forEach { p ->
                            p.apps.forEach { pkgs.add(it.packageName) }
                        }
                        pkgs.size
                    }
                }
                FocusLockCard(
                    focusEnabled = settings.lockNowActive,
                    focusUntilEpochMs = settings.lockNowUntilEpochMs,
                    focusStartedAtEpochMs = settings.lockNowStartedAtEpochMs,
                    allowlistMode = settings.lockNowAllowlistMode,
                    allowedCount = settings.lockNowAllowedPackages.size,
                    blockedCount = blockedCount,
                    onToggle = {
                        if (!settings.lockNowActive && !settings.lockNowAllowlistMode && blockedCount == 0) {
                            showFocusConfigSheet = true
                        } else {
                            viewModel.toggleLockNow()
                        }
                    },
                    onConfigureFocus = { showFocusConfigSheet = true }
                )
            }

            // Apps Section directly on Warm Ivory / Midnight elevated card
            item(key = "apps_hdr") {
                SectionEyebrow(
                    title = "Apps",
                    trailingText = "All apps",
                    onTrailingClick = onOpenAllApps
                )
            }

            item(key = "apps_card") {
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
                            key(row.packageName) {
                                HomeAppRow(
                                    row = row,
                                    onClick = { onEditApp(row.packageName) }
                                )
                            }
                            if (idx < homeAppRows.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = borderCol.copy(alpha = 0.65f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFocusConfigSheet) {
        val installedApps by viewModel.installedApps.collectAsState()
        FocusConfigSheet(
            initialAllowlistMode = settings.lockNowAllowlistMode,
            initialBlockedPackages = settings.lockNowCustomPackages,
            initialAllowedPackages = settings.lockNowAllowedPackages,
            initialDefaultDurationMin = settings.focusDefaultDurationMin,
            installedApps = installedApps,
            strictLocked = settings.strictModeEnabled && settings.lockNowActive,
            onDismiss = { showFocusConfigSheet = false },
            onSave = { allowlistMode, blocked, allowed, durationMin ->
                viewModel.setFocusConfig(allowlistMode, blocked, allowed, durationMin)
                showFocusConfigSheet = false
            }
        )
    }
}

@Composable
private fun FocusLockCard(
    focusEnabled: Boolean,
    focusUntilEpochMs: Long?,
    focusStartedAtEpochMs: Long?,
    allowlistMode: Boolean,
    allowedCount: Int,
    blockedCount: Int,
    onToggle: () -> Unit,
    onConfigureFocus: () -> Unit
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(focusEnabled, focusUntilEpochMs) {
        nowMs = System.currentTimeMillis()
        if (focusEnabled && focusUntilEpochMs != null) {
            while (System.currentTimeMillis() < focusUntilEpochMs) {
                delay(1000L)
                nowMs = System.currentTimeMillis()
            }
        }
    }

    val focusActive = focusEnabled &&
        (focusUntilEpochMs == null || focusUntilEpochMs > nowMs)
    val remMs = focusUntilEpochMs?.let { (it - nowMs).coerceAtLeast(0L) }
    val remSec = remMs?.let { (it / 1000L).toInt() }
    val progressFraction = if (focusActive && focusUntilEpochMs != null && focusStartedAtEpochMs != null) {
        val totalMs = (focusUntilEpochMs - focusStartedAtEpochMs).coerceAtLeast(1_000L)
        ((remMs ?: 0L).toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }

    val bgColor by animateColorAsState(
        targetValue = if (focusActive) Color(0xFF0E122B) else CadenceColors.Obsidian,
        animationSpec = tween(durationMillis = 280),
        label = "focusCardBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (focusActive) Color(0xFF818CF8).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(durationMillis = 280),
        label = "focusCardBorder"
    )
    val shape = RoundedCornerShape(20.dp)

    val scopeDesc = if (allowlistMode) {
        if (allowedCount == 0) "Deep Focus · essentials only" else "Allow $allowedCount app${if (allowedCount == 1) "" else "s"}"
    } else {
        if (blockedCount == 0) "Tap to configure" else "Lock $blockedCount app${if (blockedCount == 1) "" else "s"}"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onConfigureFocus)
    ) {
        // Codex Ultra Mode floating particles & glimmer cosmos when Focus is active
        if (focusActive) {
            UltraFocusParticlesBackground(modifier = Modifier.matchParentSize())
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 16.dp, top = 16.dp, bottom = if (progressFraction != null) 13.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Clean status indicator dot (no lock icon): glows cyan-indigo in Focus Ultra mode
                Box(
                    modifier = Modifier.size(18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (focusActive) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF38BDF8).copy(alpha = 0.28f))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (focusActive) Color(0xFF7DD3FC) else CadenceColors.MintDark)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (focusActive) "Focus active" else "Focus",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    val sub = when {
                        focusActive && remSec == null -> "Until off · $scopeDesc"
                        focusActive -> scopeDesc
                        blockedCount == 0 && !allowlistMode -> "Tap to choose apps"
                        else -> scopeDesc
                    }
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (focusActive) Color(0xFFC7D2FE) else Color.White.copy(alpha = 0.70f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (focusActive && remSec != null) {
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = formatDurationClock(remSec),
                        style = MaterialTheme.typography.titleMedium.merge(TabularNumStyle),
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = focusActive,
                    onCheckedChange = { onToggle() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF1A1648),
                        checkedTrackColor = Color.White,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color.White.copy(alpha = 0.22f),
                        uncheckedBorderColor = Color.Transparent
                    )
                )
            }

            // Ultra-minimal flush progress rail at the bottom edge when a timed Focus session is running
            if (progressFraction != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.14f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFraction)
                            .fillMaxHeight()
                            .background(Color(0xFF7DD3FC))
                    )
                }
            }
        }
    }
}

/**
 * Clean bottom sheet for Focus Settings:
 * Configure saved session length, mode ("Allow only" vs "Block selected"), and apps in one place.
 * Turning Focus on from Home, either widget, or Quick Settings runs these exact settings in 1 tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusConfigSheet(
    initialAllowlistMode: Boolean,
    initialBlockedPackages: Set<String>,
    initialAllowedPackages: Set<String>,
    initialDefaultDurationMin: Int,
    installedApps: List<InstalledAppInfo>,
    strictLocked: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (
        allowlistMode: Boolean,
        blockedPackages: Set<String>,
        allowedPackages: Set<String>,
        defaultDurationMin: Int
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var allowlistMode by remember { mutableStateOf(initialAllowlistMode) }
    var blockedPkgs by remember { mutableStateOf(initialBlockedPackages) }
    var allowedPkgs by remember { mutableStateOf(initialAllowedPackages) }
    var durationMin by remember { mutableIntStateOf(initialDefaultDurationMin) }
    var showDurationPicker by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }

    val activeSet = if (allowlistMode) allowedPkgs else blockedPkgs
    val filteredApps = remember(installedApps, search, activeSet) {
        installedApps
            .filter { search.isBlank() || it.label.contains(search, ignoreCase = true) }
            .sortedWith(
                compareByDescending<InstalledAppInfo> { it.packageName in activeSet }
                    .thenBy { it.label.lowercase() }
            )
    }

    val borderCol = CadenceColors.cardBorder()
    val accent = CadenceColors.indigoAccent()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 670.dp)
                .padding(horizontal = 20.dp)
        ) {
            Text(
                text = "Focus settings",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.height(10.dp))

            // Clean inline Session Length row (opens tactile Haptic Wheel + Numpad picker)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = !strictLocked) { showDurationPicker = true }
                    .padding(vertical = 12.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Session length",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Used whenever you turn Focus on",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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

            HorizontalDivider(color = borderCol.copy(alpha = 0.65f))
            Spacer(modifier = Modifier.height(12.dp))

            // 2-Mode Segmented Switch: Allow only vs Block selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FocusModeTab(
                    label = "Allow only",
                    selected = allowlistMode,
                    enabled = !strictLocked,
                    onClick = { allowlistMode = true },
                    modifier = Modifier.weight(1f)
                )
                FocusModeTab(
                    label = "Block selected",
                    selected = !allowlistMode,
                    enabled = !strictLocked,
                    onClick = { allowlistMode = false },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (allowlistMode) {
                    "Locks every app EXCEPT the ones checked below. Phone, Settings, Clock, Camera & Cadence stay open."
                } else {
                    "Locks only the apps checked below (or all paced apps if none are checked)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))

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
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.background,
                    unfocusedContainerColor = MaterialTheme.colorScheme.background,
                    focusedBorderColor = accent,
                    unfocusedBorderColor = borderCol
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 290.dp)
            ) {
                items(filteredApps, key = { it.packageName }) { app ->
                    val checked = app.packageName in activeSet
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !strictLocked) {
                                if (allowlistMode) {
                                    allowedPkgs = if (checked) allowedPkgs - app.packageName else allowedPkgs + app.packageName
                                } else {
                                    blockedPkgs = if (checked) blockedPkgs - app.packageName else blockedPkgs + app.packageName
                                }
                            }
                            .padding(vertical = 7.dp),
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
                        AppIconView(packageName = app.packageName, size = 34.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            HorizontalDivider(color = borderCol)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (activeSet.isNotEmpty() && !strictLocked) {
                    TextButton(onClick = {
                        if (allowlistMode) allowedPkgs = emptySet() else blockedPkgs = emptySet()
                    }) {
                        Text("Clear", color = CadenceColors.Coral)
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(
                    enabled = !strictLocked,
                    onClick = { onSave(allowlistMode, blockedPkgs, allowedPkgs, durationMin) },
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Save", color = Color.White, modifier = Modifier.padding(horizontal = 8.dp))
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
private fun FocusModeTab(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent,
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier.padding(vertical = 9.dp),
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

@Composable
private fun HomeAppRow(
    row: HomeAppRowModel,
    onClick: () -> Unit
) {
    val rule = row.rule
    val status = row.lockStatus
    var rowNowMs by remember(status.unlockAtEpochMs) { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(status.isLocked, status.unlockAtEpochMs) {
        val unlockAt = status.unlockAtEpochMs
        if (status.isLocked && unlockAt != null) {
            while (System.currentTimeMillis() < unlockAt) {
                val remMs = unlockAt - System.currentTimeMillis()
                delay(if (remMs <= 65_000L) 1000L else 15_000L)
                rowNowMs = System.currentTimeMillis()
            }
        }
    }

    val subtitleColor = when {
        status.isLocked && status.reason == LockReason.COOLDOWN -> CadenceColors.Amber
        status.isLocked -> CadenceColors.Coral
        rule?.isEnabled == true -> CadenceColors.indigoAccent()
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val opensSuffix = if (row.opensToday > 0) {
        " · ${row.opensToday} open${if (row.opensToday == 1) "" else "s"}"
    } else ""

    val subtitle = when {
        status.isLocked && status.reason == LockReason.COOLDOWN -> {
            val rem = status.unlockAtEpochMs?.let { ((it - rowNowMs) / 1000L).toInt().coerceAtLeast(0) }
            if (rem != null) "Cooldown · ${formatDurationShort(rem)} left" else "Cooldown active"
        }
        status.isLocked && status.reason == LockReason.DAILY_LIMIT -> "Daily limit reached"
        status.isLocked && status.reason == LockReason.SCHEDULE -> status.detailLabel
        status.isLocked && status.reason == LockReason.LOCK_NOW -> {
            val rem = status.unlockAtEpochMs?.let { ((it - rowNowMs) / 1000L).toInt().coerceAtLeast(0) }
            if (rem != null) "Focus locked · ${formatDurationShort(rem)} left" else "Focus locked"
        }
        rule?.isEnabled == true -> buildString {
            append(formatDurationShort(row.usedTodaySec))
            if (rule.dailyLimitSec != null) {
                append(" / ${formatDurationShort(rule.dailyLimitSec)}")
            }
            if (rule.sessionBlockSec != null) {
                append(" · ${formatDurationShort(rule.sessionBlockSec)} block")
            }
            append(opensSuffix)
        }
        else -> "${formatDurationShort(row.usedTodaySec)}$opensSuffix"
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
            rule?.isEnabled == true -> CadenceIcons.HourglassFilled
            else -> CadenceIcons.HourglassEmpty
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
