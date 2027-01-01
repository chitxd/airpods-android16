package com.airbattery.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.airbattery.app.battery.BatteryAlertStateMachine
import com.airbattery.app.battery.BatteryDrainEstimator
import com.airbattery.app.bluetooth.AirPodsBleScanner
import com.airbattery.app.bluetooth.AutoConnectController
import com.airbattery.app.bluetooth.BeaconSelector
import com.airbattery.app.bluetooth.BluetoothClassicMonitor
import com.airbattery.app.bluetooth.aap.AapAncMode
import com.airbattery.app.bluetooth.aap.AapConnectionState
import com.airbattery.app.bluetooth.aap.AapL2capClient
import com.airbattery.app.bluetooth.aap.AapSessionSnapshot
import com.airbattery.app.bluetooth.aap.AirPodsStatusMerger
import com.airbattery.app.call.AirPodsCallManager
import com.airbattery.app.finder.AirPodsFinderPlayer
import com.airbattery.app.finder.RssiDistanceEstimator
import com.airbattery.app.media.EarDetectionController
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.AirPodsUiState
import com.airbattery.app.model.AutoConnectMode
import com.airbattery.app.model.CallStateKind
import com.airbattery.app.model.EarDetectionMode
import com.airbattery.app.model.FeatureSettings
import com.airbattery.app.model.FinderChannel
import com.airbattery.app.model.ModelFilterMode
import com.airbattery.app.model.RingingSinglePressAction
import com.airbattery.app.notification.BatteryAlertNotifier
import com.airbattery.app.notification.SpeechAnnouncer
import com.airbattery.app.service.BootCompletedReceiver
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
    private val batteryAlertStateMachine = BatteryAlertStateMachine()
    private val batteryAlertNotifier = BatteryAlertNotifier(appContext)
    private val autoConnectController = AutoConnectController()
    private val batteryDrainEstimator = BatteryDrainEstimator(
        initialLeftDrainRate = loadOptionalFloat(KEY_LEFT_DRAIN_RATE),
        initialRightDrainRate = loadOptionalFloat(KEY_RIGHT_DRAIN_RATE)
    )
    private var lastPersistedLeftRate: Float? = loadOptionalFloat(KEY_LEFT_DRAIN_RATE)
    private var lastPersistedRightRate: Float? = loadOptionalFloat(KEY_RIGHT_DRAIN_RATE)

    @Volatile
    private var latestAapSnapshot: AapSessionSnapshot? = null

    private val classicMonitor = BluetoothClassicMonitor(appContext) {
        refreshState()
    }

    private val aapClient = AapL2capClient(
        onSnapshot = ::handleAapSnapshot,
        onAllStrategiesTimedOut = {
            // Remember this ROM blocks L2CAP 0x1001 so future opens have 0 ms L2CAP lag.
            updateFeatures { it.copy(autoTryAapL2cap = false) }
        }
    )

    private val bleScanner = AirPodsBleScanner(
        context = appContext,
        onPacketParsed = ::handleParsedPacket,
        onRawBleStats = { stats ->
            _uiState.update { state ->
                state.copy(
                    totalBlePacketsSeen = stats.totalPackets,
                    appleBlePacketsSeen = stats.applePackets,
                    proximity07PacketsSeen = stats.proximity07Packets,
                    nearbyFindMyDetected = stats.nearbyFindMyDetected,
                    nearbyFindMyRssi = stats.nearbyFindMyRssi,
                    topAppleBleSamples = stats.topAppleSamples,
                    lastAppleRawHex = stats.lastAppleHex,
                    lastAppleRssi = stats.lastAppleRssi,
                    bleCadenceMs = stats.bleCadenceMs,
                    bleWorkerError = stats.lastWorkerError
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
            useOpenPodsBatching = prefs.getBoolean(KEY_USE_OPENPODS_BATCHING, false),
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
        val batteryOptIgnored = isBatteryOptimizationIgnored()
        val btEnabled = classicMonitor.isBluetoothEnabled()

        if (classicMonitor.hasConnectPermission() && btEnabled) {
            classicMonitor.bindProfileProxies()
        }
        callManager.refreshPermissions()

        val pairedDevices = if (classicMonitor.hasConnectPermission()) {
            classicMonitor.getPairedDevices()
        } else {
            emptyList()
        }

        val currentState = _uiState.value
        val bleStatus = beaconSelector.selectCurrent(
            filterMode = currentState.modelFilter,
            minRssi = currentState.minRssi
        )

        val targetDevice = pairedDevices.firstOrNull { it.address == currentState.selectedDeviceAddress }
            ?: pairedDevices.firstOrNull { it.isConnected && it.isLikelyAirPods }
            ?: pairedDevices.firstOrNull { it.isLikelyAirPods }

        // Automatically maintain direct AAP L2CAP socket only when enabled by user/auto-probe.
        if (classicMonitor.hasConnectPermission() && btEnabled && targetDevice?.isConnected == true && currentState.features.autoTryAapL2cap) {
            val btDevice = classicMonitor.getBluetoothDevice(targetDevice.address)
            aapClient.ensureConnected(classicMonitor.getAdapter(), btDevice)
        } else if (targetDevice?.isConnected != true) {
            aapClient.disconnect()
        }

        val mergedStatus = AirPodsStatusMerger.merge(
            aapSnapshot = latestAapSnapshot,
            bleStatus = bleStatus,
            connectedAddress = targetDevice?.address
        )

        val prevConnected = currentState.isClassicConnected
        val updated = _uiState.updateAndGetCompat { state ->
            val hfpConnected = classicMonitor.isHfpProfileConnected(targetDevice?.address)
            val xiaomiAddonEnabled = classicMonitor.isXiaomiBluetoothAddonEnabled()
            state.copy(
                hasBluetoothPermissions = hasBtPermissions,
                hasLocationPermission = hasLocationPerm,
                isLocationEnabled = locationEnabled,
                hasNotificationPermission = hasNotifPermission,
                hasOverlayPermission = hasOverlay,
                hasNotificationListenerAccess = hasNotifListener,
                hasPhonePermissions = hasPhone,
                isBatteryOptimizationIgnored = batteryOptIgnored,
                isBluetoothEnabled = btEnabled,
                pairedDevices = pairedDevices,
                activeStatus = mergedStatus,
                hfpFallbackBattery = targetDevice?.hfpBatteryPercent,
                isHfpCallProfileConnected = hfpConnected,
                isXiaomiBluetoothAddonEnabled = xiaomiAddonEnabled,
                isScanning = bleScanner.isScanning
            )
        }

        if (!prevConnected && updated.isClassicConnected && updated.features.lidPopupEnabled && mergedStatus != null) {
            if (lidPopupTrigger.shouldShowPopup(mergedStatus.lidState, true, System.currentTimeMillis())) {
                popupOverlayManager.show(mergedStatus, updated.selectedOrConnectedAirPods?.name)
            }
        }

        AirPodsBatteryWidgetProvider.updateAll(appContext, updated)
    }

    fun onScreenInteractiveChanged(isInteractive: Boolean) {
        val state = _uiState.value
        if (!state.isServiceRunning || !state.hasBluetoothPermissions || !state.isBluetoothEnabled) return
        val lowLatency = isInteractive && state.features.screenAwareFastScan
        bleScanner.start(lowLatency, state.useStrict07BleFilter, state.useOpenPodsBatching)
    }

    fun reconnectAap() {
        val target = _uiState.value.selectedOrConnectedAirPods ?: return
        if (!classicMonitor.hasConnectPermission() || !classicMonitor.isBluetoothEnabled()) return
        val btDevice = classicMonitor.getBluetoothDevice(target.address) ?: return
        aapClient.reconnectNow(classicMonitor.getAdapter(), btDevice)
    }

    fun setAncMode(mode: AapAncMode): Boolean {
        val ok = aapClient.setAncMode(mode)
        if (ok) {
            _uiState.update { it.copy(ancMode = mode) }
        }
        return ok
    }

    fun startScanning(lowLatency: Boolean) {
        refreshState()
        val state = _uiState.value
        bleScanner.start(lowLatency, state.useStrict07BleFilter, state.useOpenPodsBatching)
    }

    fun setStrict07BleFilter(enabled: Boolean) {
        _uiState.update { it.copy(useStrict07BleFilter = enabled) }
        if (bleScanner.isScanning) {
            bleScanner.start(
                lowLatency = true,
                useStrict07Filter = enabled,
                useOpenPodsBatching = _uiState.value.useOpenPodsBatching
            )
        }
    }

    fun setOpenPodsBatching(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USE_OPENPODS_BATCHING, enabled).apply()
        _uiState.update { it.copy(useOpenPodsBatching = enabled) }
        if (bleScanner.isScanning) {
            bleScanner.start(
                lowLatency = true,
                useStrict07Filter = _uiState.value.useStrict07BleFilter,
                useOpenPodsBatching = enabled
            )
        }
    }

    fun stopScanning() {
        bleScanner.stop()
    }

    fun selectPairedDevice(address: String?) {
        prefs.edit().putString(KEY_SELECTED_ADDRESS, address).apply()
        latestAapSnapshot = null
        _uiState.update { it.copy(selectedDeviceAddress = address) }
        refreshState()
    }

    fun setModelFilter(mode: ModelFilterMode) {
        prefs.edit().putString(KEY_MODEL_FILTER, mode.name).apply()
        val bleStatus = beaconSelector.selectCurrent(
            filterMode = mode,
            minRssi = _uiState.value.minRssi
        )
        val merged = AirPodsStatusMerger.merge(
            aapSnapshot = latestAapSnapshot,
            bleStatus = bleStatus,
            connectedAddress = _uiState.value.selectedOrConnectedAirPods?.address
        )
        _uiState.update { state ->
            state.copy(
                modelFilter = mode,
                activeStatus = merged
            )
        }
    }

    fun setMinRssi(rssi: Int) {
        val clamped = rssi.coerceIn(-95, -40)
        prefs.edit().putInt(KEY_MIN_RSSI, clamped).apply()
        val bleStatus = beaconSelector.selectCurrent(
            filterMode = _uiState.value.modelFilter,
            minRssi = clamped
        )
        val merged = AirPodsStatusMerger.merge(
            aapSnapshot = latestAapSnapshot,
            bleStatus = bleStatus,
            connectedAddress = _uiState.value.selectedOrConnectedAirPods?.address
        )
        _uiState.update { state ->
            state.copy(
                minRssi = clamped,
                activeStatus = merged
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
        batteryDrainEstimator.reset()
        batteryAlertStateMachine.reset()
        autoConnectController.reset()
        latestAapSnapshot = null
        val updated = _uiState.updateAndGetCompat {
            it.copy(
                activeStatus = null,
                errorMessage = null,
                smoothedRssi = null,
                proximityPercent = 0,
                proximityLabel = "Chưa có tín hiệu",
                totalBlePacketsSeen = 0,
                appleBlePacketsSeen = 0,
                proximity07PacketsSeen = 0,
                nearbyFindMyDetected = false,
                nearbyFindMyRssi = null,
                topAppleBleSamples = emptyList(),
                lastAppleRawHex = null,
                lastAppleRssi = null,
                bleCadenceMs = null,
                bleWorkerError = null,
                estimatedMinutesLeft = null,
                estimatedMinutesRight = null,
                isEstimateCharging = false,
                lastAutoConnectNote = null,
                aapPacketsReceived = 0,
                aapLastRawHex = null,
                aapLastError = null,
                aapAttemptSummary = null,
                ancMode = null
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

    fun isBatteryOptimizationIgnored(): Boolean {
        return runCatching {
            val pm = appContext.getSystemService(PowerManager::class.java)
            pm?.isIgnoringBatteryOptimizations(appContext.packageName) == true
        }.getOrDefault(false)
    }

    fun isNotificationListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(
            appContext.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return flat.contains(appContext.packageName)
    }

    private fun handleAapSnapshot(snapshot: AapSessionSnapshot) {
        // Keep last good battery data while reconnecting, only overwrite batteries when new frame arrives.
        val prev = latestAapSnapshot
        val mergedAap = if (!snapshot.hasAnyBattery && prev != null && prev.hasAnyBattery && snapshot.connectionState != AapConnectionState.DISCONNECTED) {
            prev.copy(
                connectionState = snapshot.connectionState,
                strategy = snapshot.strategy ?: prev.strategy,
                lastError = snapshot.lastError,
                packetsReceived = maxOf(snapshot.packetsReceived, prev.packetsReceived),
                lastPacketHex = snapshot.lastPacketHex ?: prev.lastPacketHex
            )
        } else if (snapshot.connectionState == AapConnectionState.DISCONNECTED && prev != null && prev.hasAnyBattery) {
            prev.copy(
                connectionState = AapConnectionState.DISCONNECTED,
                strategy = snapshot.strategy ?: prev.strategy,
                lastError = snapshot.lastError
            )
        } else {
            snapshot
        }
        latestAapSnapshot = mergedAap

        val currentState = _uiState.value
        val bleStatus = beaconSelector.selectCurrent(
            filterMode = currentState.modelFilter,
            minRssi = currentState.minRssi
        )
        val mergedStatus = AirPodsStatusMerger.merge(
            aapSnapshot = mergedAap,
            bleStatus = bleStatus,
            connectedAddress = currentState.selectedOrConnectedAirPods?.address
        )

        val updated = _uiState.updateAndGetCompat { state ->
            state.copy(
                activeStatus = mergedStatus,
                aapConnectionState = snapshot.connectionState,
                aapStrategy = snapshot.strategy ?: state.aapStrategy,
                aapLastError = snapshot.lastError,
                aapAttemptSummary = snapshot.attemptSummary ?: state.aapAttemptSummary,
                aapPacketsReceived = maxOf(snapshot.packetsReceived, state.aapPacketsReceived),
                aapLastRawHex = snapshot.lastPacketHex ?: state.aapLastRawHex,
                ancMode = snapshot.ancMode ?: state.ancMode
            )
        }

        if (mergedStatus != null) {
            applyStatusSideEffects(updated, mergedStatus)
        }
    }

    private fun handleParsedPacket(status: AirPodsStatus) {
        val currentState = _uiState.value
        val bleSelected = beaconSelector.onBeaconReceived(
            status = status,
            filterMode = currentState.modelFilter,
            minRssi = currentState.minRssi
        ) ?: return

        val proximity = rssiEstimator.addSample(bleSelected.rssi)
        val mergedStatus = AirPodsStatusMerger.merge(
            aapSnapshot = latestAapSnapshot,
            bleStatus = bleSelected,
            connectedAddress = currentState.selectedOrConnectedAirPods?.address
        ) ?: bleSelected

        val updated = _uiState.updateAndGetCompat { state ->
            state.copy(
                activeStatus = mergedStatus,
                smoothedRssi = proximity.smoothedRssi,
                proximityPercent = proximity.percent,
                proximityLabel = proximity.label,
                errorMessage = null
            )
        }

        applyStatusSideEffects(updated, mergedStatus)
    }

    private fun applyStatusSideEffects(updated: AirPodsUiState, status: AirPodsStatus) {
        earDetectionController.onStatusUpdate(
            status = status,
            mode = updated.features.earDetectionMode,
            isCallActive = updated.callState != CallStateKind.IDLE,
            debounceMs = updated.features.earDetectionSpeed.debounceMs,
            nowMs = status.timestampMs
        )

        val estimate = batteryDrainEstimator.update(
            leftPercent = status.left.levelPercent,
            leftCharging = status.left.isCharging,
            rightPercent = status.right.levelPercent,
            rightCharging = status.right.isCharging,
            source = status.batterySource,
            timestampMs = status.timestampMs
        )
        persistDrainRatesIfChanged(estimate.learnedLeftDrainRate, estimate.learnedRightDrainRate)

        val alertEvents = batteryAlertStateMachine.onUpdate(
            leftPercent = status.left.levelPercent,
            leftCharging = status.left.isCharging,
            rightPercent = status.right.levelPercent,
            rightCharging = status.right.isCharging,
            casePercent = status.caseBattery.levelPercent,
            caseCharging = status.caseBattery.isCharging,
            lowBatteryEnabled = updated.features.lowBatteryAlertEnabled,
            fullChargeEnabled = updated.features.fullChargeAlertEnabled
        )
        val deviceName = updated.selectedOrConnectedAirPods?.name
        if (alertEvents.isNotEmpty()) {
            batteryAlertNotifier.postAll(alertEvents, deviceName)
        }

        val targetAddress = updated.selectedOrConnectedAirPods?.address
        val autoConnectDecision = autoConnectController.evaluate(
            address = targetAddress,
            mode = updated.features.autoConnectMode,
            isAlreadyConnected = updated.isClassicConnected,
            status = status,
            nowMs = status.timestampMs
        )
        var autoConnectNote: String? = updated.lastAutoConnectNote
        if (autoConnectDecision.shouldNudge && targetAddress != null) {
            val outcome = classicMonitor.nudgeConnection(targetAddress)
            autoConnectController.recordAttempt(targetAddress, outcome, status.timestampMs)
            autoConnectNote = when (outcome) {
                com.airbattery.app.bluetooth.NudgeOutcome.ACCEPTED -> "Đã gửi lệnh tự kết nối tới AirPods"
                com.airbattery.app.bluetooth.NudgeOutcome.REJECTED -> "Tự kết nối bị từ chối (thử lại sau 60s)"
                com.airbattery.app.bluetooth.NudgeOutcome.UNAVAILABLE_HIDDEN_API ->
                    "ROM Android 16 chặn API tự kết nối Bluetooth ẩn"
            }
        }

        val finalState = _uiState.updateAndGetCompat { state ->
            state.copy(
                estimatedMinutesLeft = estimate.leftMinutes,
                estimatedMinutesRight = estimate.rightMinutes,
                isEstimateCharging = estimate.isCharging,
                lastAutoConnectNote = autoConnectNote
            )
        }

        if (finalState.features.lidPopupEnabled) {
            if (lidPopupTrigger.shouldShowPopup(status.lidState, finalState.isClassicConnected, status.timestampMs)) {
                popupOverlayManager.show(status, deviceName)
            } else {
                popupOverlayManager.updateIfShowing(status, deviceName)
            }
        }

        AirPodsBatteryWidgetProvider.updateAll(appContext, finalState)
    }

    private fun loadOptionalFloat(key: String): Float? {
        return if (prefs.contains(key)) prefs.getFloat(key, 0f).takeIf { it > 0f } else null
    }

    private fun persistDrainRatesIfChanged(left: Float?, right: Float?) {
        val leftChanged = left != null && kotlin.math.abs((lastPersistedLeftRate ?: -1f) - left) > 0.005f
        val rightChanged = right != null && kotlin.math.abs((lastPersistedRightRate ?: -1f) - right) > 0.005f
        if (!leftChanged && !rightChanged) return
        val editor = prefs.edit()
        if (leftChanged && left != null) {
            editor.putFloat(KEY_LEFT_DRAIN_RATE, left)
            lastPersistedLeftRate = left
        }
        if (rightChanged && right != null) {
            editor.putFloat(KEY_RIGHT_DRAIN_RATE, right)
            lastPersistedRightRate = right
        }
        editor.apply()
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

        val earSpeedName = prefs.getString(KEY_EAR_DETECTION_SPEED, null)
        val earSpeed = runCatching {
            if (earSpeedName != null) com.airbattery.app.model.EarDetectionSpeed.valueOf(earSpeedName)
            else com.airbattery.app.model.EarDetectionSpeed.FAST
        }.getOrDefault(com.airbattery.app.model.EarDetectionSpeed.FAST)

        val singleActionName = prefs.getString(KEY_RINGING_SINGLE_ACTION, null)
        val singleAction = runCatching {
            if (singleActionName != null) RingingSinglePressAction.valueOf(singleActionName)
            else RingingSinglePressAction.ANSWER_CALL
        }.getOrDefault(RingingSinglePressAction.ANSWER_CALL)

        val autoConnectName = prefs.getString(KEY_AUTO_CONNECT_MODE, null)
        val autoConnectMode = runCatching {
            if (autoConnectName != null) AutoConnectMode.valueOf(autoConnectName)
            else AutoConnectMode.OFF
        }.getOrDefault(AutoConnectMode.OFF)

        return FeatureSettings(
            lidPopupEnabled = prefs.getBoolean(KEY_LID_POPUP, true),
            earDetectionMode = earMode,
            earDetectionSpeed = earSpeed,
            autoTryAapL2cap = prefs.getBoolean(KEY_AUTO_TRY_AAP, true),
            announceNotificationsEnabled = prefs.getBoolean(KEY_ANNOUNCE_NOTIFS, false),
            announceOnlyWhenInEar = prefs.getBoolean(KEY_ANNOUNCE_IN_EAR_ONLY, true),
            autoRouteCallAudio = prefs.getBoolean(KEY_AUTO_ROUTE_CALL, true),
            stemButtonCallControl = prefs.getBoolean(KEY_STEM_CALL_CONTROL, true),
            ringingSinglePressAction = singleAction,
            announceCallerEnabled = prefs.getBoolean(KEY_ANNOUNCE_CALLER, true),
            screenAwareFastScan = prefs.getBoolean(KEY_SCREEN_AWARE_FAST_SCAN, true),
            autoConnectMode = autoConnectMode,
            lowBatteryAlertEnabled = prefs.getBoolean(KEY_LOW_BATTERY_ALERT, true),
            fullChargeAlertEnabled = prefs.getBoolean(KEY_FULL_CHARGE_ALERT, true),
            autoStartOnBoot = prefs.getBoolean(BootCompletedReceiver.KEY_AUTO_START_ON_BOOT, false)
        )
    }

    private fun saveFeatureSettings(settings: FeatureSettings) {
        prefs.edit()
            .putBoolean(KEY_LID_POPUP, settings.lidPopupEnabled)
            .putString(KEY_EAR_DETECTION_MODE, settings.earDetectionMode.name)
            .putString(KEY_EAR_DETECTION_SPEED, settings.earDetectionSpeed.name)
            .putBoolean(KEY_AUTO_TRY_AAP, settings.autoTryAapL2cap)
            .putBoolean(KEY_ANNOUNCE_NOTIFS, settings.announceNotificationsEnabled)
            .putBoolean(KEY_ANNOUNCE_IN_EAR_ONLY, settings.announceOnlyWhenInEar)
            .putBoolean(KEY_AUTO_ROUTE_CALL, settings.autoRouteCallAudio)
            .putBoolean(KEY_STEM_CALL_CONTROL, settings.stemButtonCallControl)
            .putString(KEY_RINGING_SINGLE_ACTION, settings.ringingSinglePressAction.name)
            .putBoolean(KEY_ANNOUNCE_CALLER, settings.announceCallerEnabled)
            .putBoolean(KEY_SCREEN_AWARE_FAST_SCAN, settings.screenAwareFastScan)
            .putString(KEY_AUTO_CONNECT_MODE, settings.autoConnectMode.name)
            .putBoolean(KEY_LOW_BATTERY_ALERT, settings.lowBatteryAlertEnabled)
            .putBoolean(KEY_FULL_CHARGE_ALERT, settings.fullChargeAlertEnabled)
            .putBoolean(BootCompletedReceiver.KEY_AUTO_START_ON_BOOT, settings.autoStartOnBoot)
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
        private const val KEY_EAR_DETECTION_SPEED = "ear_detection_speed"
        private const val KEY_AUTO_TRY_AAP = "auto_try_aap_l2cap"
        private const val KEY_ANNOUNCE_NOTIFS = "announce_notifs_enabled"
        private const val KEY_ANNOUNCE_IN_EAR_ONLY = "announce_in_ear_only"
        private const val KEY_AUTO_ROUTE_CALL = "auto_route_call_audio"
        private const val KEY_STEM_CALL_CONTROL = "stem_button_call_control"
        private const val KEY_RINGING_SINGLE_ACTION = "ringing_single_press_action"
        private const val KEY_ANNOUNCE_CALLER = "announce_caller_enabled"
        private const val KEY_SCREEN_AWARE_FAST_SCAN = "screen_aware_fast_scan"
        private const val KEY_AUTO_CONNECT_MODE = "auto_connect_mode"
        private const val KEY_LOW_BATTERY_ALERT = "low_battery_alert"
        private const val KEY_FULL_CHARGE_ALERT = "full_charge_alert"
        private const val KEY_LEFT_DRAIN_RATE = "learned_left_drain_rate"
        private const val KEY_RIGHT_DRAIN_RATE = "learned_right_drain_rate"
        private const val KEY_USE_OPENPODS_BATCHING = "use_openpods_batching"
        private const val DEFAULT_MIN_RSSI = -85
    }
}
