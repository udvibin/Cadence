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
import androidx.glance.Image
import androidx.glance.ImageProvider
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
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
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

    val bgColor = if (isLocked) {
        ColorProvider(day = Color(0xFF0E122B), night = Color(0xFF0E122B))
    } else {
        ColorProvider(day = Color(0xFFECF0F5), night = Color(0xFF161B26))
    }
    val titleFg = if (isLocked) {
        ColorProvider(day = Color.White, night = Color.White)
    } else {
        ColorProvider(day = Color(0xFF14171F), night = Color(0xFFF5F6FA))
    }
    val subFg = if (isLocked) {
        ColorProvider(day = Color(0xFFC7D2FE), night = Color(0xFFC7D2FE))
    } else {
        ColorProvider(day = Color(0xFF525B6B), night = Color(0xFF9AA3B5))
    }
    val actionBg = if (isLocked) {
        ColorProvider(day = Color.White, night = Color.White)
    } else {
        ColorProvider(day = Color(0xFF161922), night = Color(0xFF433FD8))
    }
    val actionFg = if (isLocked) {
        ColorProvider(day = Color(0xFF25228B), night = Color(0xFF25228B))
    } else {
        ColorProvider(day = Color.White, night = Color.White)
    }
    val activeDotColor = ColorProvider(day = Color(0xFF38BDF8), night = Color(0xFF38BDF8))

    val scopeText = if (allowlistMode) {
        if (allowedCount == 0) "Deep Focus" else "Allow $allowedCount app${if (allowedCount == 1) "" else "s"}"
    } else {
        "$blockedCount app${if (blockedCount == 1) "" else "s"}"
    }

    val subtitle = when {
        isLocked && remainingSec != null -> "${formatDurationShort(remainingSec)} left · $scopeText"
        isLocked -> "Active · $scopeText"
        !allowlistMode && blockedCount == 0 -> "Tap to choose apps"
        else -> scopeText
    }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(22.dp)
            .background(bgColor)
            .clickable(actionStartActivity(openAppIntent))
    ) {
        if (isLocked) {
            Image(
                provider = ImageProvider(WidgetGraphics.getUltraFocusBackground()),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = GlanceModifier.fillMaxSize()
            )
        }

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isTall) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isLocked) {
                        Box(
                            modifier = GlanceModifier
                                .size(7.dp)
                                .cornerRadius(50.dp)
                                .background(activeDotColor)
                        ) {}
                        Spacer(modifier = GlanceModifier.width(6.dp))
                    }
                    Text(
                        text = if (isLocked) "FOCUS ACTIVE" else "CADENCE",
                        style = TextStyle(
                            color = subFg,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
                Spacer(modifier = GlanceModifier.height(4.dp))
                Text(
                    text = when {
                        isLocked && remainingSec != null -> "${formatDurationShort(remainingSec)} left"
                        isLocked -> "Focus on"
                        else -> "Focus"
                    },
                    style = TextStyle(
                        color = titleFg,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
                Text(
                    text = if (!allowlistMode && blockedCount == 0) "Tap to configure in Cadence" else scopeText,
                    style = TextStyle(color = subFg, fontSize = 13.sp),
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
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isLocked) {
                                Box(
                                    modifier = GlanceModifier
                                        .size(7.dp)
                                        .cornerRadius(50.dp)
                                        .background(activeDotColor)
                                ) {}
                                Spacer(modifier = GlanceModifier.width(7.dp))
                            }
                            Text(
                                text = if (isLocked) "Focus active" else "Focus",
                                style = TextStyle(
                                    color = titleFg,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
                            )
                        }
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
                                else -> "Off"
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

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? CadenceApp ?: return
        app.container.bumpStateAndWidgets()
        WidgetUpdater.updateAll(context)
    }
}
