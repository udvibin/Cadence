package com.cadence.app.service

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.cadence.app.CadenceApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LockNowTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val app = applicationContext as? CadenceApp ?: return
        app.container.scope.launch {
            app.container.awaitInitialHydration()
            val settings = app.container.settingsStore.getCurrent()
            val active = settings.lockNowActive &&
                (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs > System.currentTimeMillis())
            withContext(Dispatchers.Main) {
                applyTileState(active)
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val app = applicationContext as? CadenceApp ?: return
        app.container.scope.launch {
            app.container.toggleLockNow()
            val settings = app.container.settingsStore.getCurrent()
            val active = settings.lockNowActive &&
                (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs > System.currentTimeMillis())
            withContext(Dispatchers.Main) {
                applyTileState(active)
            }
        }
    }

    private fun applyTileState(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Cadence Focus"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "Focus active" else "Off"
        }
        tile.updateTile()
    }

    companion object {
        fun requestListeningUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context,
                    ComponentName(context, LockNowTileService::class.java)
                )
            }
        }
    }
}
