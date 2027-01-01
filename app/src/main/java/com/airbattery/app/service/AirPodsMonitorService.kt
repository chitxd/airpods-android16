package com.airbattery.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.airbattery.app.AirBatteryApplication
import com.airbattery.app.R
import com.airbattery.app.data.AirPodsRepository
import com.airbattery.app.model.AirPodsUiState
import com.airbattery.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Android 16 (API 36)-compliant connectedDevice Foreground Service that keeps
 * AirPods BLE battery updates visible in an ongoing notification.
 */
class AirPodsMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var collectorJob: Job? = null
    private var lastNotificationKey: String? = null
    private var isScreenReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> repository.onScreenInteractiveChanged(true)
                Intent.ACTION_SCREEN_OFF -> repository.onScreenInteractiveChanged(false)
            }
        }
    }

    private val repository: AirPodsRepository
        get() = (application as AirBatteryApplication).repository

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        if (!isScreenReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            ContextCompat.registerReceiver(
                this,
                screenReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            isScreenReceiverRegistered = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!hasRequiredBluetoothPermissions(this)) {
            repository.setServiceRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        val initialNotification = buildNotification(repository.uiState.value)
        try {
            val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, initialNotification, serviceType)
        } catch (_: SecurityException) {
            repository.setServiceRunning(false)
            stopSelf()
            return START_NOT_STICKY
        } catch (_: RuntimeException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                repository.setServiceRunning(false)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        repository.setServiceRunning(true)
        val isInteractive = runCatching {
            getSystemService(PowerManager::class.java)?.isInteractive == true
        }.getOrDefault(false)
        val lowLatency = isInteractive && repository.uiState.value.features.screenAwareFastScan
        repository.startScanning(lowLatency = lowLatency)
        observeRepository()

        return START_STICKY
    }

    override fun onDestroy() {
        if (isScreenReceiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            isScreenReceiverRegistered = false
        }
        collectorJob?.cancel()
        serviceScope.cancel()
        repository.setServiceRunning(false)
        super.onDestroy()
    }

    private fun observeRepository() {
        if (collectorJob?.isActive == true) return
        collectorJob = serviceScope.launch {
            repository.uiState.collectLatest { state ->
                val contentKey = notificationKey(state)
                if (contentKey != lastNotificationKey) {
                    lastNotificationKey = contentKey
                    val manager = getSystemService(NotificationManager::class.java)
                    manager?.notify(NOTIFICATION_ID, buildNotification(state))
                }
            }
        }
    }

    private fun notificationKey(state: AirPodsUiState): String {
        val status = state.activeStatus
        val device = state.selectedOrConnectedAirPods
        return buildString {
            append(device?.name ?: "")
            append('|')
            append(state.isClassicConnected)
            append('|')
            append(state.hfpFallbackBattery ?: -1)
            append('|')
            if (status != null) {
                append(status.model.name)
                append(':')
                append(status.left.levelPercent ?: -1)
                append(if (status.left.isCharging) "C" else "")
                append(':')
                append(status.right.levelPercent ?: -1)
                append(if (status.right.isCharging) "C" else "")
                append(':')
                append(status.caseBattery.levelPercent ?: -1)
                append(if (status.caseBattery.isCharging) "C" else "")
                append(if (status.caseBattery.isCached) "~" else "")
            }
        }
    }

    private fun buildNotification(state: AirPodsUiState): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AirPodsMonitorService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val status = state.activeStatus
        val deviceName = state.selectedOrConnectedAirPods?.name
        val title: String
        val text: String

        if (status != null) {
            title = deviceName?.takeIf { it.isNotBlank() } ?: status.model.shortName
            val leftText = formatBatteryPart("T", status.left.levelPercent, status.left.isCharging)
            val rightText = formatBatteryPart("P", status.right.levelPercent, status.right.isCharging)
            val caseSuffix = if (status.caseBattery.isCached && status.caseBattery.levelPercent != null) "*" else ""
            val caseText = formatBatteryPart(
                "Hộp",
                status.caseBattery.levelPercent,
                status.caseBattery.isCharging,
                caseSuffix
            )
            text = "$leftText  •  $rightText  •  $caseText"
        } else if (state.hfpFallbackBattery != null) {
            title = deviceName?.takeIf { it.isNotBlank() } ?: getString(R.string.notif_waiting_title)
            text = "Pin chung (HFP): ${state.hfpFallbackBattery}% • Mở nắp hộp để đọc chi tiết L/R/Hộp"
        } else {
            title = deviceName?.takeIf { it.isNotBlank() } ?: getString(R.string.notif_waiting_title)
            text = getString(R.string.notif_waiting_text)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_airpods_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentPendingIntent)
            .addAction(
                R.drawable.ic_airpods_notif,
                getString(R.string.notif_action_stop),
                stopPendingIntent
            )
            .build()
    }

    private fun formatBatteryPart(
        label: String,
        percent: Int?,
        isCharging: Boolean,
        suffix: String = ""
    ): String {
        val value = percent?.let { "$it%$suffix" } ?: "--"
        val bolt = if (isCharging) " ⚡" else ""
        return "$label: $value$bolt"
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_description)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "airpods_battery_channel"
        const val NOTIFICATION_ID = 2019
        const val ACTION_STOP = "com.airbattery.app.action.STOP_SERVICE"

        fun hasRequiredBluetoothPermissions(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.BLUETOOTH_SCAN
                    ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        fun start(context: Context): Boolean {
            if (!hasRequiredBluetoothPermissions(context)) return false
            val intent = Intent(context, AirPodsMonitorService::class.java)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (_: SecurityException) {
                false
            } catch (_: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    // Handles ForegroundServiceStartNotAllowedException cleanly
                    false
                } else {
                    false
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AirPodsMonitorService::class.java)
            context.stopService(intent)
        }
    }
}
