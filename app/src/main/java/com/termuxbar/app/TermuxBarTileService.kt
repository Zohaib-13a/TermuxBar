package com.termuxbar.app

import android.content.Intent
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

class TermuxBarTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        if (!Settings.canDrawOverlays(this)) {
            val openApp = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { startActivity(openApp) }
            return
        }
        if (FloatingBarService.isRunning.value) {
            val toggle = Intent(this, FloatingBarService::class.java).apply {
                action = FloatingBarService.ACTION_TOGGLE_EXPANDED
            }
            startService(toggle)
        } else {
            val start = Intent(this, FloatingBarService::class.java).apply {
                action = FloatingBarService.ACTION_START_EXPANDED
            }
            ContextCompat.startForegroundService(this, start)
        }
        syncTileState()
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        tile.state = if (FloatingBarService.isRunning.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "TermuxBar"
        tile.updateTile()
    }
}
