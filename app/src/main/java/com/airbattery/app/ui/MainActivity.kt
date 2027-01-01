package com.airbattery.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airbattery.app.ui.theme.AirPodsBatteryTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onPermissionsResult()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            AirPodsBatteryTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                AirPodsScreen(
                    uiState = uiState,
                    onRequestBluetoothPermissions = ::requestBluetoothAndNotifPermissions,
                    onRequestPhonePermissions = ::requestPhonePermissions,
                    onOpenOverlaySettings = ::openOverlaySettings,
                    onOpenNotificationListenerSettings = ::openNotificationListenerSettings,
                    onOpenAppSettings = ::openAppSettings,
                    onOpenBluetoothSettings = ::openBluetoothSettings,
                    onOpenLocationSettings = ::openLocationSettings,
                    onOpenSoundSettings = ::openSoundSettings,
                    onOpenBatteryOptimizationSettings = ::openBatteryOptimizationSettings,
                    onOpenDeveloperSettings = ::openDeveloperSettings,
                    onRefresh = viewModel::refresh,
                    onSelectDevice = viewModel::selectPairedDevice,
                    onToggleService = { enabled ->
                        if (enabled && !uiState.hasNotificationPermission) {
                            requestBluetoothAndNotifPermissions()
                        }
                        viewModel.setBackgroundServiceEnabled(enabled)
                    },
                    onLidPopupToggle = viewModel::setLidPopupEnabled,
                    onShowPopupPreview = viewModel::showPopupPreview,
                    onEarDetectionModeChange = viewModel::setEarDetectionMode,
                    onEarDetectionSpeedChange = viewModel::setEarDetectionSpeed,
                    onAutoTryAapToggle = viewModel::setAutoTryAapL2cap,
                    onAnnounceNotificationsToggle = viewModel::setAnnounceNotificationsEnabled,
                    onAnnounceOnlyInEarToggle = viewModel::setAnnounceOnlyWhenInEar,
                    onSpeakTest = viewModel::speakTestAnnouncement,
                    onAutoRouteCallToggle = viewModel::setAutoRouteCallAudio,
                    onStemButtonCallToggle = viewModel::setStemButtonCallControl,
                    onRingingSingleActionChange = viewModel::setRingingSinglePressAction,
                    onAnnounceCallerToggle = viewModel::setAnnounceCallerEnabled,
                    onRunHfpTest = viewModel::runHfpAudioTest,
                    onManualCallAction = viewModel::triggerManualCallAction,
                    onStartFinder = viewModel::startFinder,
                    onStopFinder = viewModel::stopFinder,
                    onFilterChange = viewModel::setModelFilter,
                    onMinRssiChange = viewModel::setMinRssi,
                    onClearCache = viewModel::clearCachedStatus,
                    onSetAncMode = viewModel::setAncMode,
                    onReconnectAap = viewModel::reconnectAap,
                    onStrict07FilterToggle = viewModel::setStrict07BleFilter,
                    onOpenPodsBatchingToggle = viewModel::setOpenPodsBatching,
                    onOpenXiaomiBluetoothSettings = ::openXiaomiBluetoothSettings,
                    onScreenAwareFastScanToggle = viewModel::setScreenAwareFastScan,
                    onAutoConnectModeChange = viewModel::setAutoConnectMode,
                    onLowBatteryAlertToggle = viewModel::setLowBatteryAlertEnabled,
                    onFullChargeAlertToggle = viewModel::setFullChargeAlertEnabled,
                    onAutoStartOnBootToggle = viewModel::setAutoStartOnBoot
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onForegroundStart()
    }

    override fun onResume() {
        super.onResume()
        // Refresh overlay, notification listener, and phone permissions after returning from Settings.
        viewModel.onPermissionsResult()
    }

    override fun onStop() {
        viewModel.onForegroundStop()
        super.onStop()
    }

    private fun requestBluetoothAndNotifPermissions() {
        val permissions = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            // Required on Android 8–16 so OS does not strip Apple 0x004C BLE beacons.
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionLauncher.launch(permissions.toTypedArray())
    }

    private fun requestPhonePermissions() {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.ANSWER_PHONE_CALLS
            )
        )
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(intent) }
    }

    private fun openNotificationListenerSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        )
        startActivity(intent)
    }

    private fun openBluetoothSettings() {
        startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }

    private fun openXiaomiBluetoothSettings() {
        val opened = runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", "com.xiaomi.bluetooth", null)
            )
            startActivity(intent)
            true
        }.getOrDefault(false)
        if (!opened) openBluetoothSettings()
    }

    private fun openLocationSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    private fun openSoundSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
        }
    }

    private fun openBatteryOptimizationSettings() {
        val opened = runCatching {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            true
        }.getOrDefault(false)
        if (!opened) openAppSettings()
    }

    private fun openDeveloperSettings() {
        val opened = runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            true
        }.getOrDefault(false)
        if (!opened) {
            runCatching { startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }
        }
    }
}
