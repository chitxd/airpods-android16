package com.airbattery.app.service

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.airbattery.app.AirBatteryApplication
import com.airbattery.app.R
import com.airbattery.app.ui.MainActivity

/**
 * Quick Settings tile showing live AirPods battery summary and toggling
 * background monitoring with one tap.
 */
class AirPodsQuickSettingsTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? AirBatteryApplication ?: return
        val repository = app.repository
        val state = repository.uiState.value

        if (!state.hasBluetoothPermissions) {
            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = android.app.PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }

        if (state.isServiceRunning) {
            AirPodsMonitorService.stop(this)
            repository.setServiceRunning(false)
        } else {
            AirPodsMonitorService.start(this)
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val app = application as? AirBatteryApplication ?: return
        val state = app.repository.uiState.value
        val status = state.activeStatus

        tile.label = getString(R.string.qs_tile_label)
        tile.state = if (state.isServiceRunning || state.isClassicConnected || status != null) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                status != null -> {
                    val l = status.left.levelPercent?.let { "$it%" } ?: "--"
                    val r = status.right.levelPercent?.let { "$it%" } ?: "--"
                    val c = status.caseBattery.levelPercent?.let { "$it%" } ?: "--"
                    "T:$l P:$r H:$c"
                }
                state.hfpFallbackBattery != null -> "Pin ${state.hfpFallbackBattery}%"
                state.isServiceRunning -> "Đang quét…"
                else -> "Chạm để theo dõi"
            }
        }
        tile.updateTile()
    }
}
