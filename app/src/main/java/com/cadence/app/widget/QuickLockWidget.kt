package com.cadence.app.widget

import android.content.Context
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

class QuickLockWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickLockWidget()
}

class QuickLockWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, WIDE_SIZE)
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
        val managedCount = if (settings != null && settings.lockNowCustomPackages.isNotEmpty()) {
            settings.lockNowCustomPackages.size
        } else {
            rulesCount
        }

        provideContent {
            GlanceTheme {
                QuickLockContent(
                    isLocked = isLocked,
                    remainingSec = remainingSec,
                    managedCount = managedCount
                )
            }
        }
    }

    companion object {
        private val COMPACT_SIZE = DpSize(120.dp, 56.dp)
        private val WIDE_SIZE = DpSize(240.dp, 56.dp)
    }
}

@Composable
private fun QuickLockContent(
    isLocked: Boolean,
    remainingSec: Int?,
    managedCount: Int
) {
    val size = LocalSize.current
    val isWide = size.width >= 220.dp

    val bgColor = if (isLocked) {
        ColorProvider(day = Color(0xFF2D2A8A), night = Color(0xFF34319E))
    } else {
        ColorProvider(day = Color(0xFF161922), night = Color(0xFF161922))
    }
    val fgColor = ColorProvider(day = Color.White, night = Color.White)
    val subColor = ColorProvider(day = Color(0xFFCBD5E1), night = Color(0xFFCBD5E1))

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(22.dp)
            .background(bgColor)
            .padding(14.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionRunCallback<ToggleLockNowAction>())
            ) {
                Text(
                    text = if (isLocked) "Focus Locked" else "Lock Now",
                    style = TextStyle(
                        color = fgColor,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
                Spacer(modifier = GlanceModifier.height(2.dp))
                val subtitle = when {
                    isLocked && remainingSec != null -> "${formatDurationShort(remainingSec)} left"
                    isLocked -> "Tap to unlock"
                    else -> "$managedCount app${if (managedCount == 1) "" else "s"}"
                }
                Text(
                    text = subtitle,
                    style = TextStyle(color = subColor, fontSize = 11.sp),
                    maxLines = 1
                )
            }

            if (isWide) {
                Spacer(modifier = GlanceModifier.width(8.dp))
                QuickDurationChip("30m", 30)
                Spacer(modifier = GlanceModifier.width(6.dp))
                QuickDurationChip("1h", 60)
                Spacer(modifier = GlanceModifier.width(6.dp))
                QuickDurationChip("∞", 0)
            }
        }
    }
}

@Composable
private fun QuickDurationChip(label: String, minutes: Int) {
    val chipBg = ColorProvider(day = Color(0xFF1E293B), night = Color(0xFF252D40))
    val chipFg = ColorProvider(day = Color.White, night = Color.White)
    Box(
        modifier = GlanceModifier
            .cornerRadius(50.dp)
            .background(chipBg)
            .clickable(
                actionRunCallback<TimedLockNowAction>(
                    actionParametersOf(TimedLockNowAction.KEY_MINUTES to minutes)
                )
            )
            .padding(horizontal = 11.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = chipFg,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        )
    }
}

class ToggleLockNowAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? CadenceApp ?: return
        app.container.toggleLockNow(durationMinutes = null)
    }
}

class TimedLockNowAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? CadenceApp ?: return
        val minutes = parameters[KEY_MINUTES] ?: 0
        app.container.toggleLockNow(durationMinutes = minutes)
    }

    companion object {
        val KEY_MINUTES = ActionParameters.Key<Int>("minutes")
    }
}
