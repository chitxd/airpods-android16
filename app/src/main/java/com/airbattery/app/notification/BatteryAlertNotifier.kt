package com.airbattery.app.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.airbattery.app.R
import com.airbattery.app.battery.BatteryAlertEvent
import com.airbattery.app.battery.BatteryAlertSlot
import com.airbattery.app.ui.MainActivity

/**
 * Posts one-shot Vietnamese notifications for low battery (<= 20%) and full charge (100%).
 */
class BatteryAlertNotifier(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(NotificationManager::class.java)

    init {
        ensureChannel()
    }

    fun postAll(events: List<BatteryAlertEvent>, deviceName: String?) {
        if (events.isEmpty()) return
        if (!hasNotificationPermission()) return
        val label = deviceName?.takeIf { it.isNotBlank() } ?: "AirPods"
        for (event in events) {
            when (event) {
                is BatteryAlertEvent.LowBattery -> postNotification(
                    notificationId = notifIdFor(event.slot, isFull = false),
                    title = "Pin yếu: $label",
                    body = "${event.slot.label} chỉ còn ${event.percent}%. Hãy đặt vào hộp sạc."
                )
                is BatteryAlertEvent.FullyCharged -> postNotification(
                    notificationId = notifIdFor(event.slot, isFull = true),
                    title = "Đã sạc đầy: $label",
                    body = "${event.slot.label} đã đạt 100% pin."
                )
            }
        }
    }

    private fun postNotification(notificationId: Int, title: String, body: String) {
        ensureChannel()
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            appContext,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_airpods_notif)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pi)
            .build()

        runCatching { manager?.notify(notificationId, notification) }
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Cảnh báo pin AirPods",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Thông báo khi pin AirPods yếu (≤ 20%) hoặc đã sạc đầy (100%)."
        }
        runCatching { manager?.createNotificationChannel(channel) }
    }

    private fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun notifIdFor(slot: BatteryAlertSlot, isFull: Boolean): Int {
        val base = if (isFull) 3100 else 3000
        return base + slot.ordinal
    }

    companion object {
        const val CHANNEL_ID = "airpods_alerts_channel"
    }
}
