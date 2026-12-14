package com.cadence.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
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
        val app = context.applicationContext as? CadenceApp
        val settings = app?.container?.settingsStore?.getCurrent()
        val rulesPkgs = app?.container?.database?.appRuleDao()?.getAll()
            ?.filter { it.isEnabled }?.map { it.packageName }.orEmpty()
        val profilePkgs = app?.container?.database?.lockProfileDao()?.getAllWithDetails()
            ?.filter { it.profile.isEnabled }?.flatMap { p -> p.apps.map { it.packageName } }.orEmpty()
        val rulesCount = (rulesPkgs + profilePkgs).toSet().size

        val nowMs = System.currentTimeMillis()
        val isLocked = settings != null && settings.lockNowActive &&
            (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs > nowMs)
        val remainingSec = settings?.lockNowUntilEpochMs?.let {
            ((it - nowMs) / 1000L).toInt().coerceAtLeast(0)
        }
        val allowlistMode = settings?.lockNowAllowlistMode ?: false
        val allowedCount = settings?.lockNowAllowedPackages?.size ?: 0
        val blockedCount = if (settings != null && settings.lockNowCustomPackages.isNotEmpty()) {
            settings.lockNowCustomPackages.size
        } else {
            rulesCount
        }

        provideContent {
            GlanceTheme {
                QuickLockContent(
                    context = context,
                    isLocked = isLocked,
                    remainingSec = remainingSec,
                    allowlistMode = allowlistMode,
                    allowedCount = allowedCount,
                    blockedCount = blockedCount
                )
            }
        }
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
        ColorProvider(day = Color(0xFF2D2A8A), night = Color(0xFF34319E))
    } else {
        ColorProvider(day = Color(0xFF161922), night = Color(0xFF161922))
    }
    val fgColor = ColorProvider(day = Color.White, night = Color.White)
    val subColor = ColorProvider(day = Color(0xFFD5DAE5), night = Color(0xFFD5DAE5))
    val actionBg = if (isLocked) {
        ColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFFFFFFFF))
    } else {
        ColorProvider(day = Color(0xFF2B3145), night = Color(0xFF2B3145))
    }
    val actionFg = if (isLocked) {
        ColorProvider(day = Color(0xFF2D2A8A), night = Color(0xFF2D2A8A))
    } else {
        ColorProvider(day = Color.White, night = Color.White)
    }

    val scopeText = if (allowlistMode) {
        if (allowedCount == 0) "Deep Focus" else "Allow $allowedCount"
    } else {
        "$blockedCount app${if (blockedCount == 1) "" else "s"}"
    }

    val subtitle = when {
        isLocked && remainingSec != null -> "${formatDurationShort(remainingSec)} left · $scopeText"
        isLocked -> "Locked · $scopeText"
        allowlistMode -> "Allow only $allowedCount app${if (allowedCount == 1) "" else "s"}"
        blockedCount == 0 -> "Tap to pick apps"
        else -> "Lock $blockedCount app${if (blockedCount == 1) "" else "s"}"
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(22.dp)
            .background(bgColor)
            .clickable(actionStartActivity(openAppIntent))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isTall) {
            // Spacious 4x2 interactive Focus layout
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = if (isLocked) "Focus active" else "Focus",
                        style = TextStyle(
                            color = fgColor,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = TextStyle(color = subColor, fontSize = 13.sp),
                        maxLines = 1
                    )
                }
                Spacer(modifier = GlanceModifier.width(10.dp))
                Box(
                    modifier = GlanceModifier
                        .cornerRadius(50.dp)
                        .background(actionBg)
                        .clickable(actionRunCallback<ToggleLockNowAction>())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isLocked) "Unlock" else "Lock",
                        style = TextStyle(
                            color = actionFg,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }

            Spacer(modifier = GlanceModifier.defaultWeight())

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isLocked) {
                    QuickActionPill("+15m", actionRunCallback<ExtendLockNowAction>(actionParametersOf(ExtendLockNowAction.KEY_MINUTES to 15)), GlanceModifier.defaultWeight())
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    QuickActionPill("+30m", actionRunCallback<ExtendLockNowAction>(actionParametersOf(ExtendLockNowAction.KEY_MINUTES to 30)), GlanceModifier.defaultWeight())
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    QuickActionPill("Open App", actionStartActivity(openAppIntent), GlanceModifier.defaultWeight())
                } else {
                    QuickDurationChip("25m", 25, GlanceModifier.defaultWeight())
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    QuickDurationChip("45m", 45, GlanceModifier.defaultWeight())
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    QuickDurationChip("1h", 60, GlanceModifier.defaultWeight())
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    QuickDurationChip("∞", 0, GlanceModifier.defaultWeight())
                }
            }
        } else if (isWide) {
            // Spacious 4x1 interactive Focus bar
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = if (isLocked) "Focus On" else "Focus",
                        style = TextStyle(
                            color = fgColor,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = TextStyle(color = subColor, fontSize = 12.sp),
                        maxLines = 1
                    )
                }

                Spacer(modifier = GlanceModifier.width(8.dp))

                if (isLocked) {
                    QuickActionPill(
                        label = "+15m",
                        action = actionRunCallback<ExtendLockNowAction>(
                            actionParametersOf(ExtendLockNowAction.KEY_MINUTES to 15)
                        )
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Box(
                        modifier = GlanceModifier
                            .cornerRadius(50.dp)
                            .background(actionBg)
                            .clickable(actionRunCallback<ToggleLockNowAction>())
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Unlock",
                            style = TextStyle(
                                color = actionFg,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                } else {
                    QuickDurationChip("25m", 25)
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    QuickDurationChip("1h", 60)
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Box(
                        modifier = GlanceModifier
                            .cornerRadius(50.dp)
                            .background(actionBg)
                            .clickable(actionRunCallback<ToggleLockNowAction>())
                            .padding(horizontal = 13.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Lock",
                            style = TextStyle(
                                color = actionFg,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
            }
        } else {
            // Compact 2x1: left opens app, right pill toggles lock/unlock immediately
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = if (isLocked) "Focus" else "Focus",
                        style = TextStyle(
                            color = fgColor,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = if (isLocked && remainingSec != null) formatDurationShort(remainingSec) else scopeText,
                        style = TextStyle(color = subColor, fontSize = 12.sp),
                        maxLines = 1
                    )
                }
                Spacer(modifier = GlanceModifier.width(6.dp))
                Box(
                    modifier = GlanceModifier
                        .cornerRadius(50.dp)
                        .background(actionBg)
                        .clickable(actionRunCallback<ToggleLockNowAction>())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isLocked) "Off" else "On",
                        style = TextStyle(
                            color = actionFg,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickDurationChip(
    label: String,
    minutes: Int,
    modifier: GlanceModifier = GlanceModifier
) {
    QuickActionPill(
        label = label,
        action = actionRunCallback<TimedLockNowAction>(
            actionParametersOf(TimedLockNowAction.KEY_MINUTES to minutes)
        ),
        modifier = modifier
    )
}

@Composable
private fun QuickActionPill(
    label: String,
    action: androidx.glance.action.Action,
    modifier: GlanceModifier = GlanceModifier
) {
    val chipBg = ColorProvider(day = Color(0xFF282E42), night = Color(0xFF282E42))
    val chipFg = ColorProvider(day = Color.White, night = Color.White)
    Box(
        modifier = modifier
            .cornerRadius(12.dp)
            .background(chipBg)
            .clickable(action)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = chipFg,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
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

class TimedLockNowAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? CadenceApp ?: return
        val minutes = parameters[KEY_MINUTES] ?: 0
        val ok = app.container.toggleLockNow(durationMinutes = minutes, syncWidgets = true)
        if (!ok && !app.container.hasLockNowTargets()) {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            runCatching { context.startActivity(intent) }
        }
    }

    companion object {
        val KEY_MINUTES = ActionParameters.Key<Int>("minutes")
    }
}

class ExtendLockNowAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? CadenceApp ?: return
        val minutes = parameters[KEY_MINUTES] ?: 15
        app.container.extendLockNow(extraMinutes = minutes, syncWidgets = true)
    }

    companion object {
        val KEY_MINUTES = ActionParameters.Key<Int>("extra_minutes")
    }
}
