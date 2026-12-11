package com.example.service

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.R
import com.example.core.ProxyRuntimeRegistry
import com.example.data.ProxyStatus

class ProxyTileService : TileService() {

  override fun onStartListening() {
    super.onStartListening()
    syncTile()
  }

  override fun onClick() {
    super.onClick()
    ProxyServiceController.toggle(applicationContext)
    syncTile(optimisticFlip = true)
  }

  private fun syncTile(optimisticFlip: Boolean = false) {
    val tile = qsTile ?: return
    val runtime = ProxyRuntimeRegistry.state.value
    val isCurrentlyActive =
      runtime.status == ProxyStatus.RUNNING || runtime.status == ProxyStatus.STARTING
    val showActive = if (optimisticFlip) !isCurrentlyActive else isCurrentlyActive

    tile.state = if (showActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
    tile.label = getString(R.string.tile_label)
    tile.icon = Icon.createWithResource(this, R.drawable.ic_tiny_notification)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      tile.subtitle = if (showActive) {
        "${runtime.activeBindHost}:${runtime.activePort}"
      } else {
        "Offline"
      }
    }
    tile.updateTile()
  }
}
