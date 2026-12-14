package com.cadence.app.service

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.cadence.app.CadenceApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class LockNowTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val app = applicationContext as? CadenceApp ?: return
        CoroutineScope(Dispatchers.IO).launch {
            app.container.toggleLockNow()
            refreshTileState()
        }
    }

    private fun refreshTileState() {
        val tile = qsTile ?: return
        val app = applicationContext as? CadenceApp ?: return
        val settings = app.container.currentSettingsSnapshot
        val active = settings.lockNowActive &&
            (settings.lockNowUntilEpochMs == null || settings.lockNowUntilEpochMs > System.currentTimeMillis())

        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Cadence Lock"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "Apps locked" else "Off"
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
