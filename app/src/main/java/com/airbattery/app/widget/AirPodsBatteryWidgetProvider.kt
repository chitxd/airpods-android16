package com.airbattery.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.airbattery.app.AirBatteryApplication
import com.airbattery.app.R
import com.airbattery.app.model.AirPodsUiState
import com.airbattery.app.ui.MainActivity

/**
 * Home screen battery widget showing Left, Right, and Case battery levels.
 */
class AirPodsBatteryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val app = context.applicationContext as? AirBatteryApplication
        val state = app?.repository?.uiState?.value ?: AirPodsUiState()
        for (widgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(widgetId, buildRemoteViews(context, state))
        }
    }

    companion object {
        @Volatile
        private var lastWidgetKey: String? = null

        fun updateAll(context: Context, state: AirPodsUiState) {
            val key = widgetKey(state)
            if (key == lastWidgetKey) return
            val manager = AppWidgetManager.getInstance(context) ?: return
            val component = ComponentName(context, AirPodsBatteryWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            lastWidgetKey = key
            val views = buildRemoteViews(context, state)
            for (id in ids) {
                manager.updateAppWidget(id, views)
            }
        }

        private fun widgetKey(state: AirPodsUiState): String {
            val status = state.activeStatus
            return buildString {
                append(state.selectedOrConnectedAirPods?.name.orEmpty())
                append('|')
                append(state.isClassicConnected)
                append('|')
                append(state.hfpFallbackBattery ?: -1)
                append('|')
                if (status != null) {
                    append(status.model.name)
                    append('|')
                    append(status.lidState.name)
                    append('|')
                    append(status.left.levelPercent ?: -1)
                    append(if (status.left.isCharging) "C" else "")
                    append('|')
                    append(status.right.levelPercent ?: -1)
                    append(if (status.right.isCharging) "C" else "")
                    append('|')
                    append(status.caseBattery.levelPercent ?: -1)
                    append(if (status.caseBattery.isCharging) "C" else "")
                    append(if (status.caseBattery.isCached) "~" else "")
                }
            }
        }

        private fun buildRemoteViews(context: Context, state: AirPodsUiState): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_airpods_battery)
            val status = state.activeStatus
            val deviceName = state.selectedOrConnectedAirPods?.name
                ?: status?.model?.shortName
                ?: "AirPods Pro"

            val subtitle = when {
                status != null && status.isLidOpen -> "Nắp đang mở"
                status != null -> "Đã cập nhật BLE"
                state.isClassicConnected && state.hfpFallbackBattery != null ->
                    "HFP: ${state.hfpFallbackBattery}%"
                state.isClassicConnected -> "Đã kết nối BT"
                else -> "Chưa kết nối"
            }

            views.setTextViewText(R.id.widget_title, deviceName)
            views.setTextViewText(R.id.widget_subtitle, subtitle)
            views.setTextViewText(
                R.id.widget_left_text,
                formatBattery(status?.left?.levelPercent, status?.left?.isCharging == true)
            )
            views.setTextViewText(
                R.id.widget_right_text,
                formatBattery(status?.right?.levelPercent, status?.right?.isCharging == true)
            )
            val suffix = if (status?.caseBattery?.isCached == true && status.caseBattery.levelPercent != null) "*" else ""
            views.setTextViewText(
                R.id.widget_case_text,
                formatBattery(status?.caseBattery?.levelPercent, status?.caseBattery?.isCharging == true, suffix)
            )

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            return views
        }

        private fun formatBattery(percent: Int?, isCharging: Boolean, suffix: String = ""): String {
            val value = percent?.let { "$it%$suffix" } ?: "--"
            return if (isCharging) "$value ⚡" else value
        }
    }
}
