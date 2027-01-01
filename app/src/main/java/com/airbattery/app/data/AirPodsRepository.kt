package com.airbattery.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.airbattery.app.bluetooth.AirPodsBleScanner
import com.airbattery.app.bluetooth.BeaconSelector
import com.airbattery.app.bluetooth.BluetoothClassicMonitor
import com.airbattery.app.call.AirPodsCallManager
import com.airbattery.app.finder.AirPodsFinderPlayer
import com.airbattery.app.finder.RssiDistanceEstimator
import com.airbattery.app.media.EarDetectionController
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.AirPodsUiState
import com.airbattery.app.model.EarDetectionMode
import com.airbattery.app.model.FeatureSettings
import com.airbattery.app.model.FinderChannel
import com.airbattery.app.model.ModelFilterMode
import com.airbattery.app.model.RingingSinglePressAction
import com.airbattery.app.notification.SpeechAnnouncer
import com.airbattery.app.ui.LidPopupTrigger
import com.airbattery.app.ui.PopupOverlayManager
import com.airbattery.app.widget.AirPodsBatteryWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class AirPodsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val beaconSelector = BeaconSelector()
    private val earDetectionController = EarDetectionController(appContext)
    private val popupOverlayManager = PopupOverlayManager(appContext)
    private val lidPopupTrigger = LidPopupTrigger()
    private val rssiEstimator = RssiDistanceEstimator()
    private val finderPlayer = AirPodsFinderPlayer()
    private val speechAnnouncer = SpeechAnnouncer(appContext)

    private val classicMonitor = BluetoothClassicMonitor(appContext) {
        refreshState()
    }

    private val bleScanner = AirPodsBleScanner(
        context = appContext,
        onPacketParsed = ::handleParsedPacket,
        onRawBleStats = { total, apple, lastHex, lastRssi ->
            _uiState.update { state ->
                state.copy(
                    totalBlePacketsSeen = total,
                    appleBlePacketsSeen = apple,
                    lastAppleRawHex = lastHex,
                    lastAppleRssi = lastRssi
                )
            }
        },
        onScanStateChanged = { scanning, error ->
            _uiState.update { state ->
                state.copy(
                    isScanning = scanning,
                    errorMessage = error
                )
            }
        }
    )

    private val callManager = AirPodsCallManager(
        context = appContext,
        shouldAutoRoute = { _uiState.value.features.autoRouteCallAudio },
        shouldHandleStemButtons = { _uiState.value.features.stemButtonCallControl },
        getSinglePressAction = { _uiState.value.features.ringingSinglePressAction },
        onCallStateChanged = { callState, isRouted, note ->
            _uiState.update { state ->
                state.copy(
                    callState = callState,
                    isCallAudioRoutedToAirPods = isRouted,
                    lastCallActionNote = note ?: state.lastCallActionNote
                )
            }
        }
    )

    private val _uiState = MutableStateFlow(
        AirPodsUiState(
            selectedDeviceAddress = prefs.getString(KEY_SELECTED_ADDRESS, null),
            modelFilter = loadModelFilter(),
            minRssi = prefs.getInt(KEY_MIN_RSSI, DEFAULT_MIN_RSSI),
            features = loadFeatureSettings()
        )
    )
    val uiState: StateFlow<AirPodsUiState> = _uiState.asStateFlow()

    init {
        classicMonitor.start()
        callManager.start()
        refreshState()
    }

    fun refreshState() {
        val hasBtPermissions = classicMonitor.hasAllBluetoothPermissions()
        val hasLocationPerm = classicMonitor.hasLocationPermission()
        val locationEnabled = classicMonitor.isLocationEnabled()
        val hasNotifPermission = hasNotificationPermission()
        val hasOverlay = popupOverlayManager.canDrawOverlays()
        val hasNotifListener = isNotificationListenerEnabled()
        val hasPhone = callManager.hasPhonePermissions()
        val btEnabled = classicMonitor.isBluetoothEnabled()

        if (hasBtPermissions && btEnabled) {
            classicMonitor.bindProfileProxies()
        }
        callManager.refreshPermissions()

        val pairedDevices = if (classicMonitor.hasConnectPermission()) {
            classicMonitor.getPairedDevices()
        } else {
            emptyList()
        }

        val currentState = _uiState.value
        val activeStatus = beaconSelector.selectCurrent(
            filterMode = currentState.modelFilter,
            minRssi = currentState.minRssi
        )

        val prevConnected = currentState.isClassicConnected
        val updated = _uiState.updateAndGetCompat { state ->
            val targetDevice = pairedDevices.firstOrNull { it.address == state.selectedDeviceAddress }
                ?: pairedDevices.firstOrNull { it.isConnected && it.isLikelyAirPods }
                ?: pairedDevices.firstOrNull { it.isLikelyAirPods }

            val hfpConnected = classicMonitor.isHfpProfileConnected(targetDevice?.address)

            state.copy(
                hasBluetoothPermissions = hasBtPermissions,
                hasLocationPermission = hasLocationPerm,
                isLocationEnabled = locationEnabled,
                hasNotificationPermission = hasNotifPermission,
                hasOverlayPermission = hasOverlay,
                hasNotificationListenerAccess = hasNotifListener,
                hasPhonePermissions = hasPhone,
                isBluetoothEnabled = btEnabled,
                pairedDevices = pairedDevices,
                activeStatus = activeStatus,
                hfpFallbackBattery = targetDevice?.hfpBatteryPercent,
                isHfpCallProfileConnected = hfpConnected,
                isScanning = bleScanner.isScanning
            )
        }

        // Trigger popup when AirPods just connected over Classic BT and a recent status exists.
        if (!prevConnected && updated.isClassicConnected && updated.features.lidPopupEnabled && activeStatus != null) {
            if (lidPopupTrigger.shouldShowPopup(activeStatus.isLidOpen, true, System.currentTimeMillis())) {
                popupOverlayManager.show(activeStatus, updated.selectedOrConnectedAirPods?.name)
            }
        }

        AirPodsBatteryWidgetProvider.updateAll(appContext, updated)
    }

    fun startScanning(lowLatency: Boolean) {
        refreshState()
        bleScanner.start(lowLatency)
    }

    fun stopScanning() {
        bleScanner.stop()
    }

    fun selectPairedDevice(address: String?) {
        prefs.edit().putString(KEY_SELECTED_ADDRESS, address).apply()
        _uiState.update { it.copy(selectedDeviceAddress = address) }
        refreshState()
    }

    fun setModelFilter(mode: ModelFilterMode) {
        prefs.edit().putString(KEY_MODEL_FILTER, mode.name).apply()
        val activeStatus = beaconSelector.selectCurrent(
            filterMode = mode,
            minRssi = _uiState.value.minRssi
        )
        _uiState.update { state ->
            state.copy(
                modelFilter = mode,
                activeStatus = activeStatus
            )
        }
    }

    fun setMinRssi(rssi: Int) {
        val clamped = rssi.coerceIn(-95, -40)
        prefs.edit().putInt(KEY_MIN_RSSI, clamped).apply()
        val activeStatus = beaconSelector.selectCurrent(
            filterMode = _uiState.value.modelFilter,
            minRssi = clamped
        )
        _uiState.update { state ->
            state.copy(
                minRssi = clamped,
                activeStatus = activeStatus
            )
        }
    }

    fun updateFeatures(transform: (FeatureSettings) -> FeatureSettings) {
        val next = transform(_uiState.value.features)
        saveFeatureSettings(next)
        _uiState.update { it.copy(features = next) }
        if (next.earDetectionMode == EarDetectionMode.OFF) {
            earDetectionController.reset()
        }
    }

    fun setServiceRunning(running: Boolean) {
        _uiState.update { it.copy(isServiceRunning = running) }
    }

    fun clearCachedStatus() {
        beaconSelector.clear()
        earDetectionController.reset()
        lidPopupTrigger.reset()
        rssiEstimator.reset()
        bleScanner.resetStats()
        val updated = _uiState.updateAndGetCompat {
            it.copy(
                activeStatus = null,
                errorMessage = null,
                smoothedRssi = null,
                proximityPercent = 0,
                proximityLabel = "Chưa có tín hiệu",
                totalBlePacketsSeen = 0,
                appleBlePacketsSeen = 0,
                lastAppleRawHex = null,
                lastAppleRssi = null
            )
        }
        AirPodsBatteryWidgetProvider.updateAll(appContext, updated)
    }

    fun showPopupPreview() {
        val state = _uiState.value
        popupOverlayManager.showPreview(
            currentStatus = state.activeStatus,
            deviceName = state.selectedOrConnectedAirPods?.name
        )
    }

    fun speakText(text: String) {
        speechAnnouncer.speak(text)
    }

    fun speakTestAnnouncement() {
        speechAnnouncer.speak("Xin chào! AirPods đã sẵn sàng đọc thông báo và cuộc gọi đến cho bạn.")
    }

    fun startFinder(channel: FinderChannel) {
        finderPlayer.start(channel)
        _uiState.update { it.copy(activeFinderChannel = channel) }
    }

    fun stopFinder() {
        finderPlayer.stop()
        _uiState.update { it.copy(activeFinderChannel = null) }
    }

    fun runHfpAudioTest() {
        callManager.runHfpAudioTest()
    }

    fun triggerManualCallAction(accept: Boolean) {
        callManager.triggerManualCallAction(accept)
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isNotificationListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(
            appContext.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return flat.contains(appContext.packageName)
    }

    private fun handleParsedPacket(status: AirPodsStatus) {
        val currentState = _uiState.value
        val selected = beaconSelector.onBeaconReceived(
            status = status,
            filterMode = currentState.modelFilter,
            minRssi = currentState.minRssi
        ) ?: return

        val proximity = rssiEstimator.addSample(selected.rssi)

        val updated = _uiState.updateAndGetCompat { state ->
            state.copy(
                activeStatus = selected,
                smoothedRssi = proximity.smoothedRssi,
                proximityPercent = proximity.percent,
                proximityLabel = proximity.label,
                errorMessage = null
            )
        }

        // Automatic Ear Detection (Play / Pause)
        earDetectionController.onStatusUpdate(
            status = selected,
            mode = updated.features.earDetectionMode,
            isCallActive = updated.callState != com.airbattery.app.model.CallStateKind.IDLE,
            nowMs = selected.timestampMs
        )

        // iPhone-style lid-open popup overlay
        val deviceName = updated.selectedOrConnectedAirPods?.name
        if (updated.features.lidPopupEnabled) {
            if (lidPopupTrigger.shouldShowPopup(selected.isLidOpen, updated.isClassicConnected, selected.timestampMs)) {
                popupOverlayManager.show(selected, deviceName)
            } else {
                popupOverlayManager.updateIfShowing(selected, deviceName)
            }
        }

        AirPodsBatteryWidgetProvider.updateAll(appContext, updated)
    }

    private fun loadModelFilter(): ModelFilterMode {
        val saved = prefs.getString(KEY_MODEL_FILTER, null)
        return runCatching {
            if (saved != null) ModelFilterMode.valueOf(saved) else ModelFilterMode.ALL_AIRPODS
        }.getOrDefault(ModelFilterMode.ALL_AIRPODS)
    }

    private fun loadFeatureSettings(): FeatureSettings {
        val earModeName = prefs.getString(KEY_EAR_DETECTION_MODE, null)
        val earMode = runCatching {
            if (earModeName != null) EarDetectionMode.valueOf(earModeName)
            else EarDetectionMode.PAUSE_ON_ONE_REMOVED
        }.getOrDefault(EarDetectionMode.PAUSE_ON_ONE_REMOVED)

        val singleActionName = prefs.getString(KEY_RINGING_SINGLE_ACTION, null)
        val singleAction = runCatching {
            if (singleActionName != null) RingingSinglePressAction.valueOf(singleActionName)
            else RingingSinglePressAction.ANSWER_CALL
        }.getOrDefault(RingingSinglePressAction.ANSWER_CALL)

        return FeatureSettings(
            lidPopupEnabled = prefs.getBoolean(KEY_LID_POPUP, true),
            earDetectionMode = earMode,
            announceNotificationsEnabled = prefs.getBoolean(KEY_ANNOUNCE_NOTIFS, false),
            announceOnlyWhenInEar = prefs.getBoolean(KEY_ANNOUNCE_IN_EAR_ONLY, true),
            autoRouteCallAudio = prefs.getBoolean(KEY_AUTO_ROUTE_CALL, true),
            stemButtonCallControl = prefs.getBoolean(KEY_STEM_CALL_CONTROL, true),
            ringingSinglePressAction = singleAction,
            announceCallerEnabled = prefs.getBoolean(KEY_ANNOUNCE_CALLER, true)
        )
    }

    private fun saveFeatureSettings(settings: FeatureSettings) {
        prefs.edit()
            .putBoolean(KEY_LID_POPUP, settings.lidPopupEnabled)
            .putString(KEY_EAR_DETECTION_MODE, settings.earDetectionMode.name)
            .putBoolean(KEY_ANNOUNCE_NOTIFS, settings.announceNotificationsEnabled)
            .putBoolean(KEY_ANNOUNCE_IN_EAR_ONLY, settings.announceOnlyWhenInEar)
            .putBoolean(KEY_AUTO_ROUTE_CALL, settings.autoRouteCallAudio)
            .putBoolean(KEY_STEM_CALL_CONTROL, settings.stemButtonCallControl)
            .putString(KEY_RINGING_SINGLE_ACTION, settings.ringingSinglePressAction.name)
            .putBoolean(KEY_ANNOUNCE_CALLER, settings.announceCallerEnabled)
            .apply()
    }

    private inline fun MutableStateFlow<AirPodsUiState>.updateAndGetCompat(
        transform: (AirPodsUiState) -> AirPodsUiState
    ): AirPodsUiState {
        while (true) {
            val prev = value
            val next = transform(prev)
            if (compareAndSet(prev, next)) return next
        }
    }

    companion object {
        private const val PREFS_NAME = "airpods_battery_prefs"
        private const val KEY_SELECTED_ADDRESS = "selected_device_address"
        private const val KEY_MODEL_FILTER = "model_filter"
        private const val KEY_MIN_RSSI = "min_rssi"
        private const val KEY_LID_POPUP = "lid_popup_enabled"
        private const val KEY_EAR_DETECTION_MODE = "ear_detection_mode"
        private const val KEY_ANNOUNCE_NOTIFS = "announce_notifs_enabled"
        private const val KEY_ANNOUNCE_IN_EAR_ONLY = "announce_in_ear_only"
        private const val KEY_AUTO_ROUTE_CALL = "auto_route_call_audio"
        private const val KEY_STEM_CALL_CONTROL = "stem_button_call_control"
        private const val KEY_RINGING_SINGLE_ACTION = "ringing_single_press_action"
        private const val KEY_ANNOUNCE_CALLER = "announce_caller_enabled"
        private const val DEFAULT_MIN_RSSI = -85
    }
}
