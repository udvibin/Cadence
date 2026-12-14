package com.cadence.app.widget

import android.content.Context
import androidx.glance.appwidget.updateAll

object WidgetUpdater {
    suspend fun updateAll(context: Context) {
        runCatching { QuickLockWidget().updateAll(context) }
        runCatching { TodayDashboardWidget().updateAll(context) }
    }
}
