package com.cadence.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.cadence.app.CadenceApp
import com.cadence.app.CadenceContainer
import com.cadence.app.R
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class QuickLockWidgetReceiver : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE_FOCUS) {
            val pending = goAsync()
            widgetScope.launch {
                try {
                    val app = context.applicationContext as? CadenceApp
                    if (app != null) {
                        app.container.awaitInitialHydration()
                        val ok = app.container.toggleLockNow(durationMinutes = null, syncWidgets = true)
                        if (!ok && !app.container.hasLockNowTargets()) {
                            val openIntent = Intent(context, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }
                            runCatching { context.startActivity(openIntent) }
                        }
                    }
                } finally {
                    pending.finish()
                }
            }
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val pending = goAsync()
        widgetScope.launch {
            try {
                updateWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val pending = goAsync()
        widgetScope.launch {
            try {
                updateWidgets(context, appWidgetManager, intArrayOf(appWidgetId))
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val ACTION_TOGGLE_FOCUS = "com.cadence.app.widget.ACTION_FOCUS_BAR_TOGGLE"
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        suspend fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, QuickLockWidgetReceiver::class.java)
            )
            if (ids.isEmpty()) return
            updateWidgets(context, manager, ids)
        }

        private suspend fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val container = (context.applicationContext as? CadenceApp)?.container
            val settings = if (container != null) {
                container.awaitInitialHydration()
                container.settingsStore.getCurrent()
            } else {
                GlobalSettings()
            }
            val rulesCount = if (container != null) loadManagedCount(container) else 0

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
            val isDark = WidgetGraphics.isDarkTheme(context, settings.themeMode)

            val scopeText = if (settings.lockNowAllowlistMode) {
                val allowed = settings.lockNowAllowedPackages.size
                if (allowed == 0) "Deep Focus" else "Allow $allowed app${if (allowed == 1) "" else "s"}"
            } else {
                "$blockedCount app${if (blockedCount == 1) "" else "s"}"
            }
            val wideSub = when {
                isLocked && remainingSec != null -> "${formatDurationShort(remainingSec)} left · $scopeText"
                isLocked -> "Active · $scopeText"
                !settings.lockNowAllowlistMode && blockedCount == 0 -> "Tap to choose apps"
                else -> scopeText
            }
            val compactSub = when {
                isLocked && remainingSec != null -> formatDurationShort(remainingSec)
                isLocked -> "On"
                else -> "Off"
            }

            val barRv = buildBarRemoteViews(
                context = context,
                isLocked = isLocked,
                isDark = isDark,
                subtitle = wideSub
            )
            val compactRv = buildCompactRemoteViews(
                context = context,
                isLocked = isLocked,
                isDark = isDark,
                subtitle = compactSub
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val responsive = RemoteViews(
                    mapOf(
                        SizeF(120f, 56f) to compactRv,
                        SizeF(210f, 64f) to barRv
                    )
                )
                for (id in appWidgetIds) {
                    manager.updateAppWidget(id, responsive)
                }
            } else {
                for (id in appWidgetIds) {
                    val opts = manager.getAppWidgetOptions(id)
                    val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 240)
                    manager.updateAppWidget(id, if (minW < 210) compactRv else barRv)
                }
            }
        }

        private fun buildBarRemoteViews(
            context: Context,
            isLocked: Boolean,
            isDark: Boolean,
            subtitle: String
        ): RemoteViews {
            val layoutRes = if (isLocked) R.layout.widget_focus_bar_ultra else R.layout.widget_focus_bar
            val rv = RemoteViews(context.packageName, layoutRes)

            val cardBgRes = when {
                isLocked -> R.drawable.bg_widget_card_ultra
                isDark -> R.drawable.bg_widget_card_dark
                else -> R.drawable.bg_widget_card_light
            }
            val titleColor = when {
                isLocked -> WidgetGraphics.ULTRA_TITLE
                isDark -> WidgetGraphics.DARK_TITLE
                else -> WidgetGraphics.LIGHT_TITLE
            }
            val subColor = when {
                isLocked -> WidgetGraphics.ULTRA_SUB
                isDark -> WidgetGraphics.DARK_SUB
                else -> WidgetGraphics.LIGHT_SUB
            }
            val pillBgRes = when {
                isLocked -> R.drawable.bg_widget_pill_ultra
                isDark -> R.drawable.bg_widget_pill_dark
                else -> R.drawable.bg_widget_pill_light
            }
            val pillFg = if (isLocked) WidgetGraphics.ULTRA_BTN_FG else 0xFFFFFFFF.toInt()

            rv.setInt(R.id.widget_root, "setBackgroundResource", cardBgRes)
            rv.setViewVisibility(R.id.focus_dot, if (isLocked) View.VISIBLE else View.GONE)
            rv.setTextViewText(R.id.tv_focus_title, if (isLocked) "Focus active" else "Focus")
            rv.setTextColor(R.id.tv_focus_title, titleColor)
            rv.setTextViewText(R.id.tv_focus_sub, subtitle)
            rv.setTextColor(R.id.tv_focus_sub, subColor)
            rv.setInt(R.id.btn_focus_action, "setBackgroundResource", pillBgRes)
            rv.setTextViewText(R.id.btn_focus_action, if (isLocked) "End" else "Start")
            rv.setTextColor(R.id.btn_focus_action, pillFg)

            rv.setOnClickPendingIntent(R.id.widget_root, openHomePendingIntent(context))
            rv.setOnClickPendingIntent(R.id.btn_focus_action, togglePendingIntent(context))
            return rv
        }

        private fun buildCompactRemoteViews(
            context: Context,
            isLocked: Boolean,
            isDark: Boolean,
            subtitle: String
        ): RemoteViews {
            val layoutRes = if (isLocked) {
                R.layout.widget_focus_compact_ultra
            } else {
                R.layout.widget_focus_compact
            }
            val rv = RemoteViews(context.packageName, layoutRes)

            val cardBgRes = when {
                isLocked -> R.drawable.bg_widget_card_ultra
                isDark -> R.drawable.bg_widget_card_dark
                else -> R.drawable.bg_widget_card_light
            }
            val titleColor = when {
                isLocked -> WidgetGraphics.ULTRA_TITLE
                isDark -> WidgetGraphics.DARK_TITLE
                else -> WidgetGraphics.LIGHT_TITLE
            }
            val subColor = when {
                isLocked -> WidgetGraphics.ULTRA_SUB
                isDark -> WidgetGraphics.DARK_SUB
                else -> WidgetGraphics.LIGHT_SUB
            }
            val pillBgRes = when {
                isLocked -> R.drawable.bg_widget_pill_ultra
                isDark -> R.drawable.bg_widget_pill_dark
                else -> R.drawable.bg_widget_pill_light
            }
            val pillFg = if (isLocked) WidgetGraphics.ULTRA_BTN_FG else 0xFFFFFFFF.toInt()

            rv.setInt(R.id.widget_root, "setBackgroundResource", cardBgRes)
            rv.setTextViewText(R.id.tv_focus_title, "Focus")
            rv.setTextColor(R.id.tv_focus_title, titleColor)
            rv.setTextViewText(R.id.tv_focus_sub, subtitle)
            rv.setTextColor(R.id.tv_focus_sub, subColor)
            rv.setInt(R.id.btn_focus_action, "setBackgroundResource", pillBgRes)
            rv.setTextViewText(R.id.btn_focus_action, if (isLocked) "End" else "On")
            rv.setTextColor(R.id.btn_focus_action, pillFg)

            rv.setOnClickPendingIntent(R.id.widget_root, openHomePendingIntent(context))
            rv.setOnClickPendingIntent(R.id.btn_focus_action, togglePendingIntent(context))
            return rv
        }

        private suspend fun loadManagedCount(container: CadenceContainer): Int {
            val rulesPkgs = container.database.appRuleDao().getAll()
                .filter { it.isEnabled }.map { it.packageName }
            val profilePkgs = container.database.lockProfileDao().getAllWithDetails()
                .filter { it.profile.isEnabled }.flatMap { p -> p.apps.map { it.packageName } }
            return (rulesPkgs + profilePkgs).toSet().size
        }

        private fun openHomePendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                300,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun togglePendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, QuickLockWidgetReceiver::class.java).apply {
                action = ACTION_TOGGLE_FOCUS
            }
            return PendingIntent.getBroadcast(
                context,
                301,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
