package com.cadence.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cadence.app.domain.PermissionHealth
import com.cadence.app.ui.components.PermissionStatusRow
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.util.PermissionChecker

@Composable
fun OnboardingScreen(
    health: PermissionHealth,
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* refreshed on resume */ }

    val grantedCount = listOf(
        health.usageAccessGranted,
        health.accessibilityEnabled,
        health.overlayGranted,
        health.notificationsGranted,
        health.batteryOptimizationIgnored
    ).count { it }

    val borderCol = CadenceColors.cardBorder()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 48.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(56.dp)) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 5.dp.toPx()
                        val inset = stroke / 2f + 4.dp.toPx()
                        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                        val tl = Offset(inset, inset)
                        drawArc(CadenceColors.Indigo, -90f, 210f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                        drawArc(CadenceColors.Cyan, 140f, 60f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                        drawArc(CadenceColors.Mint, 218f, 36f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                }
                Text(
                    text = "$grantedCount of 5 ready",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (health.allCoreGranted) CadenceColors.Mint else CadenceColors.indigoAccent()
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Take back your attention.",
                    style = MaterialTheme.typography.headlineLarge
                )
                Text(
                    text = "Cadence pairs zero-battery screen time metrics with intentional session blocks, gentle haptics, and calm cooldowns — 100% offline.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column {
                PermissionStatusRow(
                    title = "Usage Access",
                    subtitle = "Zero-polling daily & weekly screen time across all apps",
                    granted = health.usageAccessGranted,
                    icon = Icons.Rounded.QueryStats,
                    accentColor = CadenceColors.Indigo,
                    onAction = {
                        runCatching { context.startActivity(PermissionChecker.usageAccessIntent(context)) }
                    }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.6f))
                PermissionStatusRow(
                    title = "Accessibility Service",
                    subtitle = "Detects app switches only — never reads screen content",
                    granted = health.accessibilityEnabled,
                    icon = Icons.Rounded.AccessibilityNew,
                    accentColor = CadenceColors.Cyan,
                    onAction = {
                        runCatching { context.startActivity(PermissionChecker.accessibilitySettingsIntent()) }
                    }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.6f))
                PermissionStatusRow(
                    title = "Display Over Other Apps",
                    subtitle = "Shows the full-screen lock smoothly when time runs out",
                    granted = health.overlayGranted,
                    icon = Icons.Rounded.Layers,
                    accentColor = CadenceColors.Violet,
                    onAction = {
                        runCatching { context.startActivity(PermissionChecker.overlayPermissionIntent(context)) }
                    }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.6f))
                PermissionStatusRow(
                    title = "Notifications",
                    subtitle = "Pre-expiry nudges & Weekly Screen Time Summary",
                    granted = health.notificationsGranted,
                    icon = Icons.Rounded.NotificationsActive,
                    accentColor = CadenceColors.Amber,
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
                HorizontalDivider(color = borderCol.copy(alpha = 0.6f))
                PermissionStatusRow(
                    title = "Unrestricted Battery",
                    subtitle = "Prevents Android from pausing scheduled locks",
                    granted = health.batteryOptimizationIgnored,
                    icon = Icons.Rounded.BatterySaver,
                    accentColor = CadenceColors.Mint,
                    actionLabel = "Allow",
                    onAction = {
                        runCatching { context.startActivity(PermissionChecker.batteryOptimizationIntent(context)) }
                    }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onFinish),
                shape = RoundedCornerShape(50),
                color = CadenceColors.indigoAccent()
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = if (health.allCoreGranted) "Get Started" else "Continue to Cadence",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }
            }

            if (!health.allCoreGranted) {
                TextButton(
                    onClick = onFinish,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Finish anytime in Settings",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
