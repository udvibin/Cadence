package com.cadence.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.cadence.app.CadenceApp
import com.cadence.app.CadenceContainer
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.MainActivity

class QuickLockWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickLockWidget()
}

class QuickLockWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, WIDE_SIZE, TALL_SIZE)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as? CadenceApp)?.container
        val initialSettings = container?.settingsStore?.getCurrent() ?: GlobalSettings()
        val initialRulesCount = if (container != null) loadManagedCount(container) else 0

        provideContent {
            // Collect live settings & revision inside provideContent so every tap or in-app toggle
            // recomposes the widget instantaneously instead of waiting for SessionWorker timeout.
            val settings by (container?.settingsStore?.settingsFlow?.collectAsState(initial = initialSettings)
                ?: remember { androidx.compose.runtime.mutableStateOf(initialSettings) })
            val revision by (container?.engineRevision?.collectAsState()
                ?: remember { androidx.compose.runtime.mutableStateOf(0L) })
            var rulesCount by remember { mutableIntStateOf(initialRulesCount) }

            LaunchedEffect(revision) {
                if (container != null) {
                    rulesCount = loadManagedCount(container)
                }
            }

            val nowMs = System.currentTimeMillis()
            val isLocked = settings.lockNowActive &&
                (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs!! > nowMs)
            val remainingSec = settings.lockNowUntilEpochMs?.let {
                ((it - nowMs) / 1000L).toInt().coerceAtLeast(0)
            }
            val blockedCount = if (settings.lockNowCustomPackages.isNotEmpty()) {
                settings.lockNowCustomPackages.size
            } else {
                rulesCount
            }

            GlanceTheme {
                QuickLockContent(
                    context = context,
                    isLocked = isLocked,
                    remainingSec = remainingSec,
                    defaultDurationMin = settings.focusDefaultDurationMin,
                    allowlistMode = settings.lockNowAllowlistMode,
                    allowedCount = settings.lockNowAllowedPackages.size,
                    blockedCount = blockedCount
                )
            }
        }
    }

    private suspend fun loadManagedCount(container: CadenceContainer): Int {
        val rulesPkgs = container.database.appRuleDao().getAll()
            .filter { it.isEnabled }.map { it.packageName }
        val profilePkgs = container.database.lockProfileDao().getAllWithDetails()
            .filter { it.profile.isEnabled }.flatMap { p -> p.apps.map { it.packageName } }
        return (rulesPkgs + profilePkgs).toSet().size
    }

    companion object {
        private val COMPACT_SIZE = DpSize(120.dp, 56.dp)
        private val WIDE_SIZE = DpSize(240.dp, 64.dp)
        private val TALL_SIZE = DpSize(240.dp, 120.dp)
    }
}

@Composable
private fun QuickLockContent(
    context: Context,
    isLocked: Boolean,
    remainingSec: Int?,
    defaultDurationMin: Int,
    allowlistMode: Boolean,
    allowedCount: Int,
    blockedCount: Int
) {
    val size = LocalSize.current
    val isWide = size.width >= 210.dp
    val isTall = size.height >= 108.dp

    val openAppIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    // Dramatic full-widget color shift when Focus mode is active
    val bgColor = if (isLocked) {
        ColorProvider(day = Color(0xFF3B38C9), night = Color(0xFF433FD8))
    } else {
        ColorProvider(day = Color(0xFFFAF8F3), night = Color(0xFF141824))
    }
    val titleFg = if (isLocked) {
        ColorProvider(day = Color.White, night = Color.White)
    } else {
        ColorProvider(day = Color(0xFF16181D), night = Color(0xFFF5F4F0))
    }
    val subFg = if (isLocked) {
        ColorProvider(day = Color(0xFFDADDFD), night = Color(0xFFDADDFD))
    } else {
        ColorProvider(day = Color(0xFF61646F), night = Color(0xFF949AB0))
    }
    val actionBg = if (isLocked) {
        ColorProvider(day = Color.White, night = Color.White)
    } else {
        ColorProvider(day = Color(0xFF161922), night = Color(0xFF433FD8))
    }
    val actionFg = if (isLocked) {
        ColorProvider(day = Color(0xFF3B38C9), night = Color(0xFF3B38C9))
    } else {
        ColorProvider(day = Color.White, night = Color.White)
    }

    val durationText = if (defaultDurationMin > 0) {
        formatDurationShort(defaultDurationMin * 60)
    } else {
        "Until off"
    }
    val scopeText = if (allowlistMode) {
        if (allowedCount == 0) "Deep Focus" else "Allow $allowedCount"
    } else {
        "$blockedCount app${if (blockedCount == 1) "" else "s"}"
    }

    val subtitle = when {
        isLocked && remainingSec != null -> "${formatDurationShort(remainingSec)} left · $scopeText"
        isLocked -> "Until off · $scopeText"
        !allowlistMode && blockedCount == 0 -> "Tap to configure"
        else -> "$durationText · $scopeText"
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(22.dp)
            .background(bgColor)
            .clickable(actionStartActivity(openAppIntent))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isTall) {
            // Spacious editorial 4x2 Focus card (no bubble strips)
            Text(
                text = if (isLocked) "FOCUS ACTIVE" else "CADENCE FOCUS",
                style = TextStyle(
                    color = subFg,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            Spacer(modifier = GlanceModifier.height(4.dp))
            Text(
                text = when {
                    isLocked && remainingSec != null -> "${formatDurationShort(remainingSec)} left"
                    isLocked -> "Active"
                    else -> durationText
                },
                style = TextStyle(
                    color = titleFg,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            Text(
                text = if (!allowlistMode && blockedCount == 0) "Tap to choose apps in Cadence" else scopeText,
                style = TextStyle(color = subFg, fontSize = 14.sp),
                maxLines = 1
            )

            Spacer(modifier = GlanceModifier.defaultWeight())

            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .cornerRadius(14.dp)
                    .background(actionBg)
                    .clickable(actionRunCallback<ToggleLockNowAction>())
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isLocked) "End Focus" else "Start Focus",
                    style = TextStyle(
                        color = actionFg,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
            }
        } else if (isWide) {
            // Crisp single-bar 4x1 Focus widget
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = if (isLocked) "Focus active" else "Focus",
                        style = TextStyle(
                            color = titleFg,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = TextStyle(color = subFg, fontSize = 13.sp),
                        maxLines = 1
                    )
                }

                Spacer(modifier = GlanceModifier.width(12.dp))

                Box(
                    modifier = GlanceModifier
                        .cornerRadius(14.dp)
                        .background(actionBg)
                        .clickable(actionRunCallback<ToggleLockNowAction>())
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isLocked) "End" else "Start",
                        style = TextStyle(
                            color = actionFg,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
            }
        } else {
            // Clean compact 2x1 Focus toggle
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = "Focus",
                        style = TextStyle(
                            color = titleFg,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = when {
                            isLocked && remainingSec != null -> formatDurationShort(remainingSec)
                            isLocked -> "On"
                            else -> durationText
                        },
                        style = TextStyle(color = subFg, fontSize = 12.sp),
                        maxLines = 1
                    )
                }
                Spacer(modifier = GlanceModifier.width(8.dp))
                Box(
                    modifier = GlanceModifier
                        .cornerRadius(12.dp)
                        .background(actionBg)
                        .clickable(actionRunCallback<ToggleLockNowAction>())
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isLocked) "End" else "On",
                        style = TextStyle(
                            color = actionFg,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

class ToggleLockNowAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? CadenceApp ?: return
        val ok = app.container.toggleLockNow(durationMinutes = null, syncWidgets = true)
        if (!ok && !app.container.hasLockNowTargets()) {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            runCatching { context.startActivity(intent) }
        }
    }
}
