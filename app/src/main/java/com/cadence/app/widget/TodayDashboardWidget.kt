package com.cadence.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class WidgetAppSlice(
    val packageName: String,
    val label: String,
    val seconds: Int,
    val opens: Int
)

private data class TodayWidgetSnapshot(
    val totalTodaySec: Int = 0,
    val topApps: List<WidgetAppSlice> = emptyList(),
    val otherSec: Int = 0
)

class TodayDashboardWidgetReceiver : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_TOGGLE_FOCUS -> {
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
            }
            ACTION_REFRESH -> {
                val pending = goAsync()
                widgetScope.launch {
                    try {
                        val manager = AppWidgetManager.getInstance(context)
                        val ids = manager.getAppWidgetIds(
                            ComponentName(context, TodayDashboardWidgetReceiver::class.java)
                        )
                        val app = context.applicationContext as? CadenceApp
                        app?.container?.awaitInitialHydration()
                        if (ids.isNotEmpty()) {
                            updateWidgets(context, manager, ids, isRefreshing = true)
                        }
                        app?.container?.screenTime?.invalidateTodayCache()
                        app?.container?.bumpRevisionOnly()
                        delay(650L)
                        if (ids.isNotEmpty()) {
                            updateWidgets(context, manager, ids, isRefreshing = false)
                        }
                        QuickLockWidgetReceiver.updateAll(context)
                    } finally {
                        pending.finish()
                    }
                }
            }
            else -> super.onReceive(context, intent)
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
        private const val ACTION_TOGGLE_FOCUS = "com.cadence.app.widget.ACTION_TODAY_TOGGLE_FOCUS"
        private const val ACTION_REFRESH = "com.cadence.app.widget.ACTION_TODAY_REFRESH"

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val ROW_IDS = intArrayOf(R.id.row_app_0, R.id.row_app_1, R.id.row_app_2)
        private val BAR_IDS = intArrayOf(R.id.bar_app_0, R.id.bar_app_1, R.id.bar_app_2)
        private val NAME_IDS = intArrayOf(R.id.tv_app_name_0, R.id.tv_app_name_1, R.id.tv_app_name_2)
        private val META_IDS = intArrayOf(R.id.tv_app_meta_0, R.id.tv_app_meta_1, R.id.tv_app_meta_2)

        suspend fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, TodayDashboardWidgetReceiver::class.java)
            )
            if (ids.isEmpty()) return
            updateWidgets(context, manager, ids)
        }

        private suspend fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray,
            isRefreshing: Boolean = false
        ) {
            val container = (context.applicationContext as? CadenceApp)?.container
            val settings = if (container != null) {
                container.awaitInitialHydration()
                container.settingsStore.getCurrent()
            } else {
                GlobalSettings()
            }
            val snapshot = if (container != null) {
                loadSnapshot(container, settings)
            } else {
                TodayWidgetSnapshot()
            }

            val nowMs = System.currentTimeMillis()
            val isFocusActive = settings.lockNowActive &&
                (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs!! > nowMs)
            val focusRemainingSec = settings.lockNowUntilEpochMs?.let {
                ((it - nowMs) / 1000L).toInt().coerceAtLeast(0)
            }
            val isDark = WidgetGraphics.isDarkTheme(context, settings.themeMode)

            val sliceColors = when {
                isFocusActive -> WidgetGraphics.ULTRA_SLICE_COLORS
                isDark -> WidgetGraphics.DARK_SLICE_COLORS
                else -> WidgetGraphics.LIGHT_SLICE_COLORS
            }
            val otherColor = when {
                isFocusActive -> WidgetGraphics.ULTRA_OTHER_COLOR
                isDark -> WidgetGraphics.DARK_OTHER_COLOR
                else -> WidgetGraphics.LIGHT_OTHER_COLOR
            }

            val segments = ArrayList<Pair<Int, Int>>(4)
            snapshot.topApps.take(3).forEachIndexed { idx, app ->
                segments.add(sliceColors[idx % sliceColors.size] to app.seconds)
            }
            if (snapshot.otherSec > 0) {
                segments.add(otherColor to snapshot.otherSec)
            }
            val donutBitmap = WidgetGraphics.renderDonutBitmap(
                segments = segments,
                isFocusActive = isFocusActive,
                isDark = isDark
            )

            val compactRv = buildCompactRemoteViews(
                context = context,
                snapshot = snapshot,
                isFocusActive = isFocusActive,
                focusRemainingSec = focusRemainingSec,
                isDark = isDark
            )
            val wideRv = buildWideRemoteViews(
                context = context,
                layoutRes = if (isFocusActive) R.layout.widget_today_wide_ultra else R.layout.widget_today_wide,
                snapshot = snapshot,
                donutBitmap = donutBitmap,
                sliceColors = sliceColors,
                isFocusActive = isFocusActive,
                focusRemainingSec = focusRemainingSec,
                isDark = isDark,
                isRefreshing = isRefreshing
            )
            val tallRv = buildWideRemoteViews(
                context = context,
                layoutRes = if (isFocusActive) R.layout.widget_today_tall_ultra else R.layout.widget_today_tall,
                snapshot = snapshot,
                donutBitmap = donutBitmap,
                sliceColors = sliceColors,
                isFocusActive = isFocusActive,
                focusRemainingSec = focusRemainingSec,
                isDark = isDark,
                isRefreshing = isRefreshing
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val responsive = RemoteViews(
                    mapOf(
                        SizeF(140f, 110f) to compactRv,
                        SizeF(230f, 110f) to wideRv,
                        SizeF(230f, 196f) to tallRv
                    )
                )
                for (id in appWidgetIds) {
                    manager.updateAppWidget(id, responsive)
                }
            } else {
                for (id in appWidgetIds) {
                    val opts = manager.getAppWidgetOptions(id)
                    val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
                    val minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 140)
                    val chosen = when {
                        minW < 215 -> compactRv
                        minH >= 196 -> tallRv
                        else -> wideRv
                    }
                    manager.updateAppWidget(id, chosen)
                }
            }
        }

        private fun buildWideRemoteViews(
            context: Context,
            layoutRes: Int,
            snapshot: TodayWidgetSnapshot,
            donutBitmap: Bitmap,
            sliceColors: IntArray,
            isFocusActive: Boolean,
            focusRemainingSec: Int?,
            isDark: Boolean,
            isRefreshing: Boolean = false
        ): RemoteViews {
            val rv = RemoteViews(context.packageName, layoutRes)

            val cardBgRes = when {
                isFocusActive -> R.drawable.bg_widget_card_ultra
                isDark -> R.drawable.bg_widget_card_dark
                else -> R.drawable.bg_widget_card_light
            }
            val titleColor = when {
                isFocusActive -> WidgetGraphics.ULTRA_TITLE
                isDark -> WidgetGraphics.DARK_TITLE
                else -> WidgetGraphics.LIGHT_TITLE
            }
            val subColor = when {
                isFocusActive -> WidgetGraphics.ULTRA_SUB
                isDark -> WidgetGraphics.DARK_SUB
                else -> WidgetGraphics.LIGHT_SUB
            }
            val headerColor = if (isFocusActive) WidgetGraphics.ULTRA_ACCENT else subColor
            val focusCircleBgRes = when {
                isFocusActive -> R.drawable.bg_widget_circle_ultra
                isDark -> R.drawable.bg_widget_circle_dark
                else -> R.drawable.bg_widget_circle_light
            }
            val focusBtnFg = if (isFocusActive) WidgetGraphics.ULTRA_BTN_FG else titleColor
            val refreshBgRes = if (isFocusActive || isDark) {
                R.drawable.bg_widget_refresh_dark
            } else {
                R.drawable.bg_widget_refresh_light
            }
            val refreshTint = when {
                isFocusActive -> 0xFFE0E7FF.toInt()
                isDark -> WidgetGraphics.DARK_SUB
                else -> WidgetGraphics.LIGHT_SUB
            }

            rv.setInt(R.id.widget_root, "setBackgroundResource", cardBgRes)
            rv.setViewVisibility(R.id.focus_dot, if (isFocusActive) View.VISIBLE else View.GONE)

            val headerText = when {
                isFocusActive && focusRemainingSec != null ->
                    "Focus · ${formatDurationShort(focusRemainingSec)} left"
                isFocusActive -> "Focus active"
                else -> "Screen time"
            }
            rv.setTextViewText(R.id.tv_header, headerText)
            rv.setTextColor(R.id.tv_header, headerColor)

            rv.setTextViewText(R.id.tv_total_time, formatDurationSpaced(snapshot.totalTodaySec))
            rv.setTextColor(R.id.tv_total_time, titleColor)

            // Top 3 apps with Cadence colored vertical pills + duration + opens count
            val top3 = snapshot.topApps.take(3)
            if (top3.isEmpty()) {
                rv.setViewVisibility(R.id.tv_empty, View.VISIBLE)
                rv.setTextColor(R.id.tv_empty, subColor)
                ROW_IDS.forEach { rv.setViewVisibility(it, View.GONE) }
            } else {
                rv.setViewVisibility(R.id.tv_empty, View.GONE)
                for (i in 0 until 3) {
                    if (i < top3.size) {
                        val app = top3[i]
                        rv.setViewVisibility(ROW_IDS[i], View.VISIBLE)
                        rv.setInt(BAR_IDS[i], "setColorFilter", sliceColors[i % sliceColors.size])
                        rv.setTextViewText(NAME_IDS[i], app.label)
                        rv.setTextColor(NAME_IDS[i], titleColor)

                        val durStr = formatDurationShort(app.seconds)
                        val metaSpan = SpannableStringBuilder(durStr).apply {
                            setSpan(
                                ForegroundColorSpan(titleColor),
                                0,
                                length,
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                            if (app.opens > 0) {
                                val start = length
                                append(" · ${app.opens}×")
                                setSpan(
                                    ForegroundColorSpan(subColor),
                                    start,
                                    length,
                                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                                )
                            }
                        }
                        rv.setTextViewText(META_IDS[i], metaSpan)
                        rv.setOnClickPendingIntent(
                            ROW_IDS[i],
                            editAppPendingIntent(context, app.packageName, 101 + i)
                        )
                    } else {
                        rv.setViewVisibility(ROW_IDS[i], View.GONE)
                    }
                }
            }

            // Donut & centered Focus / End circle (no lock icon)
            rv.setImageViewBitmap(R.id.iv_donut, donutBitmap)
            rv.setInt(R.id.btn_focus, "setBackgroundResource", focusCircleBgRes)
            rv.setTextViewText(R.id.btn_focus, if (isFocusActive) "End" else "Focus")
            rv.setTextColor(R.id.btn_focus, focusBtnFg)

            // Corner refresh button (shows fluid spinning animation during refresh)
            rv.setInt(R.id.btn_refresh, "setBackgroundResource", refreshBgRes)
            rv.setInt(R.id.iv_refresh, "setColorFilter", refreshTint)
            rv.setViewVisibility(R.id.iv_refresh, if (isRefreshing) View.GONE else View.VISIBLE)
            rv.setViewVisibility(R.id.pb_refresh, if (isRefreshing) View.VISIBLE else View.GONE)

            // Click actions
            rv.setOnClickPendingIntent(R.id.widget_root, openHomePendingIntent(context, 100))
            rv.setOnClickPendingIntent(R.id.btn_focus, actionBroadcastPendingIntent(context, ACTION_TOGGLE_FOCUS, 200))
            rv.setOnClickPendingIntent(R.id.btn_refresh, actionBroadcastPendingIntent(context, ACTION_REFRESH, 201))

            return rv
        }

        private fun buildCompactRemoteViews(
            context: Context,
            snapshot: TodayWidgetSnapshot,
            isFocusActive: Boolean,
            focusRemainingSec: Int?,
            isDark: Boolean
        ): RemoteViews {
            val layoutRes = if (isFocusActive) {
                R.layout.widget_today_compact_ultra
            } else {
                R.layout.widget_today_compact
            }
            val rv = RemoteViews(context.packageName, layoutRes)

            val cardBgRes = when {
                isFocusActive -> R.drawable.bg_widget_card_ultra
                isDark -> R.drawable.bg_widget_card_dark
                else -> R.drawable.bg_widget_card_light
            }
            val titleColor = when {
                isFocusActive -> WidgetGraphics.ULTRA_TITLE
                isDark -> WidgetGraphics.DARK_TITLE
                else -> WidgetGraphics.LIGHT_TITLE
            }
            val subColor = when {
                isFocusActive -> WidgetGraphics.ULTRA_SUB
                isDark -> WidgetGraphics.DARK_SUB
                else -> WidgetGraphics.LIGHT_SUB
            }
            val pillBgRes = when {
                isFocusActive -> R.drawable.bg_widget_pill_ultra
                isDark -> R.drawable.bg_widget_pill_dark
                else -> R.drawable.bg_widget_pill_light
            }
            val pillFg = if (isFocusActive) WidgetGraphics.ULTRA_BTN_FG else 0xFFFFFFFF.toInt()

            rv.setInt(R.id.widget_root, "setBackgroundResource", cardBgRes)
            rv.setViewVisibility(R.id.focus_dot, if (isFocusActive) View.VISIBLE else View.GONE)
            rv.setTextViewText(R.id.tv_header, if (isFocusActive) "Focus on" else "Screen time")
            rv.setTextColor(R.id.tv_header, if (isFocusActive) WidgetGraphics.ULTRA_ACCENT else subColor)

            rv.setTextViewText(R.id.tv_total_time, formatDurationSpaced(snapshot.totalTodaySec))
            rv.setTextColor(R.id.tv_total_time, titleColor)

            if (isFocusActive && focusRemainingSec != null) {
                rv.setViewVisibility(R.id.tv_compact_sub, View.VISIBLE)
                rv.setTextViewText(R.id.tv_compact_sub, "${formatDurationShort(focusRemainingSec)} left")
                rv.setTextColor(R.id.tv_compact_sub, subColor)
            } else {
                rv.setViewVisibility(R.id.tv_compact_sub, View.GONE)
            }

            rv.setInt(R.id.btn_focus, "setBackgroundResource", pillBgRes)
            rv.setTextViewText(R.id.btn_focus, if (isFocusActive) "End Focus" else "Focus")
            rv.setTextColor(R.id.btn_focus, pillFg)

            rv.setOnClickPendingIntent(R.id.widget_root, openHomePendingIntent(context, 100))
            rv.setOnClickPendingIntent(R.id.btn_focus, actionBroadcastPendingIntent(context, ACTION_TOGGLE_FOCUS, 200))

            return rv
        }

        private suspend fun loadSnapshot(
            container: CadenceContainer,
            settings: GlobalSettings
        ): TodayWidgetSnapshot {
            val todaySummary = container.screenTime.getTodaySummary(
                dailyResetMinute = settings.dailyResetMinute,
                excludedPackages = settings.excludedScreenTimePackages
            )
            val allSlices = todaySummary.appStats.map { stat ->
                val sec = maxOf(
                    stat.totalForegroundSec,
                    container.sessionEngine.getDailyUsage(stat.packageName).totalForegroundSec
                )
                val opens = maxOf(
                    stat.launchCount,
                    container.sessionEngine.getDailyUsage(stat.packageName).openCount
                )
                WidgetAppSlice(
                    packageName = stat.packageName,
                    label = stat.label,
                    seconds = sec,
                    opens = opens
                )
            }.sortedByDescending { it.seconds }

            val top3 = allSlices.take(3)
            val otherSec = allSlices.drop(3).sumOf { it.seconds }
            val totalSec = maxOf(todaySummary.totalForegroundSec, allSlices.sumOf { it.seconds })

            return TodayWidgetSnapshot(
                totalTodaySec = totalSec,
                topApps = top3,
                otherSec = otherSec
            )
        }

        private fun openHomePendingIntent(context: Context, reqCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun editAppPendingIntent(context: Context, packageName: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_EDIT_PACKAGE, packageName)
            }
            return PendingIntent.getActivity(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun actionBroadcastPendingIntent(
            context: Context,
            actionName: String,
            reqCode: Int
        ): PendingIntent {
            val intent = Intent(context, TodayDashboardWidgetReceiver::class.java).apply {
                action = actionName
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun formatDurationSpaced(totalSec: Int): String {
            val clamped = totalSec.coerceAtLeast(0)
            val hours = clamped / 3600
            val mins = (clamped % 3600) / 60
            val secs = clamped % 60
            return when {
                hours > 0 && mins > 0 -> "$hours h $mins m"
                hours > 0 -> "$hours h"
                mins > 0 -> "$mins m"
                else -> "$secs s"
            }
        }
    }
}
