package com.cadence.app.widget

import android.content.Context

object WidgetUpdater {
    suspend fun updateAll(context: Context) {
        runCatching { QuickLockWidgetReceiver.updateAll(context) }
        runCatching { TodayDashboardWidgetReceiver.updateAll(context) }
    }
}
