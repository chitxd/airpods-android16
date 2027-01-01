package com.airbattery.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Optionally restarts AirPods background monitoring after phone reboot or app update.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val autoStart = prefs.getBoolean(KEY_AUTO_START_ON_BOOT, false)
        if (!autoStart) return
        if (!AirPodsMonitorService.hasRequiredBluetoothPermissions(context)) return

        runCatching {
            AirPodsMonitorService.start(context)
        }
    }

    companion object {
        const val PREFS_NAME = "airpods_battery_prefs"
        const val KEY_AUTO_START_ON_BOOT = "auto_start_on_boot"
    }
}
