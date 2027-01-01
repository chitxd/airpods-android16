package com.airbattery.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.airbattery.app.AirBatteryApplication
import com.airbattery.app.bluetooth.aap.AapAncMode
import com.airbattery.app.model.AirPodsUiState
import com.airbattery.app.model.AutoConnectMode
import com.airbattery.app.model.EarDetectionMode
import com.airbattery.app.model.EarDetectionSpeed
import com.airbattery.app.model.FinderChannel
import com.airbattery.app.model.ModelFilterMode
import com.airbattery.app.model.RingingSinglePressAction
import com.airbattery.app.service.AirPodsMonitorService
import kotlinx.coroutines.flow.StateFlow

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as AirBatteryApplication).repository
    val uiState: StateFlow<AirPodsUiState> = repository.uiState

    fun onForegroundStart() {
        repository.refreshState()
        val state = repository.uiState.value
        if (state.hasBluetoothPermissions && state.isBluetoothEnabled) {
            repository.startScanning(lowLatency = true)
        }
    }

    fun onForegroundStop() {
        val state = repository.uiState.value
        if (state.isServiceRunning) {
            repository.startScanning(lowLatency = false)
        } else {
            repository.stopScanning()
        }
    }

    fun refresh() {
        repository.refreshState()
        val state = repository.uiState.value
        if (state.hasBluetoothPermissions && state.isBluetoothEnabled) {
            repository.startScanning(lowLatency = true)
        }
    }

    fun onPermissionsResult() {
        repository.refreshState()
        val state = repository.uiState.value
        if (state.hasBluetoothPermissions && state.isBluetoothEnabled) {
            repository.startScanning(lowLatency = true)
        }
    }

    fun selectPairedDevice(address: String?) = repository.selectPairedDevice(address)

    fun setModelFilter(mode: ModelFilterMode) = repository.setModelFilter(mode)

    fun setMinRssi(rssi: Int) = repository.setMinRssi(rssi)

    fun clearCachedStatus() = repository.clearCachedStatus()

    fun setBackgroundServiceEnabled(enabled: Boolean): Boolean {
        val app = getApplication<Application>()
        return if (enabled) {
            AirPodsMonitorService.start(app)
        } else {
            AirPodsMonitorService.stop(app)
            repository.setServiceRunning(false)
            true
        }
    }

    fun setLidPopupEnabled(enabled: Boolean) {
        repository.updateFeatures { it.copy(lidPopupEnabled = enabled) }
    }

    fun showPopupPreview() = repository.showPopupPreview()

    fun setEarDetectionMode(mode: EarDetectionMode) {
        repository.updateFeatures { it.copy(earDetectionMode = mode) }
    }

    fun setEarDetectionSpeed(speed: EarDetectionSpeed) {
        repository.updateFeatures { it.copy(earDetectionSpeed = speed) }
    }

    fun setAutoTryAapL2cap(enabled: Boolean) {
        repository.updateFeatures { it.copy(autoTryAapL2cap = enabled) }
        if (enabled) {
            repository.reconnectAap()
        }
    }

    fun setAnnounceNotificationsEnabled(enabled: Boolean) {
        repository.updateFeatures { it.copy(announceNotificationsEnabled = enabled) }
    }

    fun setAnnounceOnlyWhenInEar(onlyInEar: Boolean) {
        repository.updateFeatures { it.copy(announceOnlyWhenInEar = onlyInEar) }
    }

    fun speakTestAnnouncement() = repository.speakTestAnnouncement()

    fun setAutoRouteCallAudio(enabled: Boolean) {
        repository.updateFeatures { it.copy(autoRouteCallAudio = enabled) }
    }

    fun setStemButtonCallControl(enabled: Boolean) {
        repository.updateFeatures { it.copy(stemButtonCallControl = enabled) }
    }

    fun setRingingSinglePressAction(action: RingingSinglePressAction) {
        repository.updateFeatures { it.copy(ringingSinglePressAction = action) }
    }

    fun setAnnounceCallerEnabled(enabled: Boolean) {
        repository.updateFeatures { it.copy(announceCallerEnabled = enabled) }
    }

    fun runHfpAudioTest() = repository.runHfpAudioTest()

    fun triggerManualCallAction(accept: Boolean) = repository.triggerManualCallAction(accept)

    fun startFinder(channel: FinderChannel) = repository.startFinder(channel)

    fun stopFinder() = repository.stopFinder()

    fun setAncMode(mode: AapAncMode): Boolean = repository.setAncMode(mode)

    fun reconnectAap() = repository.reconnectAap()

    fun setStrict07BleFilter(enabled: Boolean) = repository.setStrict07BleFilter(enabled)

    fun setOpenPodsBatching(enabled: Boolean) = repository.setOpenPodsBatching(enabled)

    fun setScreenAwareFastScan(enabled: Boolean) {
        repository.updateFeatures { it.copy(screenAwareFastScan = enabled) }
    }

    fun setAutoConnectMode(mode: AutoConnectMode) {
        repository.updateFeatures { it.copy(autoConnectMode = mode) }
    }

    fun setLowBatteryAlertEnabled(enabled: Boolean) {
        repository.updateFeatures { it.copy(lowBatteryAlertEnabled = enabled) }
    }

    fun setFullChargeAlertEnabled(enabled: Boolean) {
        repository.updateFeatures { it.copy(fullChargeAlertEnabled = enabled) }
    }

    fun setAutoStartOnBoot(enabled: Boolean) {
        repository.updateFeatures { it.copy(autoStartOnBoot = enabled) }
    }
}
