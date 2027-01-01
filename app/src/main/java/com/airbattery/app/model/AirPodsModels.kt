package com.airbattery.app.model

import com.airbattery.app.bluetooth.aap.AapAncMode
import com.airbattery.app.bluetooth.aap.AapConnectionState

enum class AirPodsModel(
    val modelId: Int,
    val displayName: String,
    val shortName: String
) {
    AIRPODS_PRO_1(0x0E20, "AirPods Pro (Gen 1)", "AirPods Pro"),
    AIRPODS_1(0x0220, "AirPods (Gen 1)", "AirPods 1"),
    AIRPODS_2(0x0F20, "AirPods (Gen 2)", "AirPods 2"),
    AIRPODS_3(0x1320, "AirPods (Gen 3)", "AirPods 3"),
    AIRPODS_PRO_2_LIGHTNING(0x1420, "AirPods Pro 2 (Lightning)", "AirPods Pro 2"),
    AIRPODS_PRO_2_USBC(0x2420, "AirPods Pro 2 (USB-C)", "AirPods Pro 2"),
    AIRPODS_4(0x1920, "AirPods 4", "AirPods 4"),
    AIRPODS_4_ANC(0x1B20, "AirPods 4 (ANC)", "AirPods 4 ANC"),
    AIRPODS_MAX(0x0A20, "AirPods Max (Lightning)", "AirPods Max"),
    AIRPODS_MAX_USBC(0x1F20, "AirPods Max (USB-C)", "AirPods Max"),
    UNKNOWN(-1, "AirPods (không xác định)", "AirPods");

    companion object {
        fun fromModelId(modelId: Int): AirPodsModel {
            return entries.firstOrNull { it.modelId == modelId } ?: UNKNOWN
        }
    }
}

enum class BatterySource(val badgeLabel: String) {
    NONE("Chưa có dữ liệu"),
    AAP_L2CAP("AAP 1%"),
    BLE_BEACON("BLE 10%"),
    HFP_FALLBACK("HFP")
}

enum class LidState {
    OPEN,
    CLOSED,
    NOT_IN_CASE,
    UNKNOWN
}

enum class MicSide(val label: String) {
    NONE(""),
    LEFT("Mic trái"),
    RIGHT("Mic phải")
}

enum class AutoConnectMode(val label: String) {
    OFF("Tắt"),
    WHEN_LID_OPEN("Khi mở nắp"),
    WHEN_IN_EAR("Khi đeo tai"),
    WHEN_SEEN("Khi thấy tín hiệu")
}

data class PodBattery(
    val levelPercent: Int?,
    val isCharging: Boolean,
    val isInEar: Boolean
)

data class CaseBattery(
    val levelPercent: Int?,
    val isCharging: Boolean,
    val isCached: Boolean = false
)

data class AirPodsStatus(
    val model: AirPodsModel,
    val rawModelId: Int,
    val left: PodBattery,
    val right: PodBattery,
    val caseBattery: CaseBattery,
    val isFlipped: Boolean,
    val isLidOpen: Boolean,
    val rssi: Int,
    val bleAddress: String?,
    val timestampMs: Long,
    val rawHex: String,
    val batterySource: BatterySource = BatterySource.BLE_BEACON,
    val lidState: LidState = if (isLidOpen) LidState.OPEN else LidState.CLOSED,
    val activeMicSide: MicSide = MicSide.NONE
)

data class PairedBluetoothDevice(
    val name: String,
    val address: String,
    val isConnected: Boolean,
    val isLikelyAirPods: Boolean,
    val hfpBatteryPercent: Int?
)

enum class ModelFilterMode {
    ALL_AIRPODS,
    AIRPODS_PRO_1_ONLY
}

enum class EarDetectionMode {
    OFF,
    PAUSE_ON_ONE_REMOVED,
    PAUSE_ON_BOTH_REMOVED
}

enum class EarDetectionSpeed(val debounceMs: Long, val label: String) {
    INSTANT(150L, "Tức thì (0.15s)"),
    FAST(350L, "Nhanh (0.35s)"),
    BALANCED(700L, "Cân bằng (0.7s)"),
    STABLE(1_200L, "Ổn định (1.2s)")
}

enum class RingingSinglePressAction {
    ANSWER_CALL,
    REJECT_CALL
}

enum class CallStateKind {
    IDLE,
    RINGING,
    OFFHOOK
}

enum class FinderChannel {
    LEFT,
    RIGHT,
    BOTH
}

data class FeatureSettings(
    val lidPopupEnabled: Boolean = true,
    val earDetectionMode: EarDetectionMode = EarDetectionMode.PAUSE_ON_ONE_REMOVED,
    val earDetectionSpeed: EarDetectionSpeed = EarDetectionSpeed.FAST,
    val autoTryAapL2cap: Boolean = true,
    val announceNotificationsEnabled: Boolean = false,
    val announceOnlyWhenInEar: Boolean = true,
    val autoRouteCallAudio: Boolean = true,
    val stemButtonCallControl: Boolean = true,
    val ringingSinglePressAction: RingingSinglePressAction = RingingSinglePressAction.ANSWER_CALL,
    val announceCallerEnabled: Boolean = true,
    val screenAwareFastScan: Boolean = true,
    val autoConnectMode: AutoConnectMode = AutoConnectMode.OFF,
    val lowBatteryAlertEnabled: Boolean = true,
    val fullChargeAlertEnabled: Boolean = true,
    val autoStartOnBoot: Boolean = false
)

data class AppleBleSample(
    val typeHex: String,
    val length: Int,
    val rssi: Int,
    val hex: String,
    val isProximity07: Boolean
)

data class AirPodsUiState(
    val hasBluetoothPermissions: Boolean = false,
    val hasLocationPermission: Boolean = false,
    val isLocationEnabled: Boolean = true,
    val hasNotificationPermission: Boolean = true,
    val hasOverlayPermission: Boolean = false,
    val hasNotificationListenerAccess: Boolean = false,
    val hasPhonePermissions: Boolean = false,
    val isBatteryOptimizationIgnored: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val pairedDevices: List<PairedBluetoothDevice> = emptyList(),
    val selectedDeviceAddress: String? = null,
    val activeStatus: AirPodsStatus? = null,
    val hfpFallbackBattery: Int? = null,
    val isHfpCallProfileConnected: Boolean = false,
    val callState: CallStateKind = CallStateKind.IDLE,
    val isCallAudioRoutedToAirPods: Boolean = false,
    val lastCallActionNote: String? = null,
    val activeFinderChannel: FinderChannel? = null,
    val smoothedRssi: Int? = null,
    val proximityPercent: Int = 0,
    val proximityLabel: String = "Chưa có tín hiệu",
    val totalBlePacketsSeen: Int = 0,
    val appleBlePacketsSeen: Int = 0,
    val proximity07PacketsSeen: Int = 0,
    val nearbyFindMyDetected: Boolean = false,
    val nearbyFindMyRssi: Int? = null,
    val useStrict07BleFilter: Boolean = false,
    val useOpenPodsBatching: Boolean = false,
    val isXiaomiBluetoothAddonEnabled: Boolean = false,
    val bleWorkerError: String? = null,
    val topAppleBleSamples: List<AppleBleSample> = emptyList(),
    val lastAppleRawHex: String? = null,
    val lastAppleRssi: Int? = null,
    val aapConnectionState: AapConnectionState = AapConnectionState.DISCONNECTED,
    val aapStrategy: String? = null,
    val aapLastError: String? = null,
    val aapAttemptSummary: String? = null,
    val aapPacketsReceived: Int = 0,
    val aapLastRawHex: String? = null,
    val ancMode: AapAncMode? = null,
    val isScanning: Boolean = false,
    val isServiceRunning: Boolean = false,
    val modelFilter: ModelFilterMode = ModelFilterMode.ALL_AIRPODS,
    val minRssi: Int = -85,
    val features: FeatureSettings = FeatureSettings(),
    val estimatedMinutesLeft: Int? = null,
    val estimatedMinutesRight: Int? = null,
    val isEstimateCharging: Boolean = false,
    val bleCadenceMs: Long? = null,
    val lastAutoConnectNote: String? = null,
    val errorMessage: String? = null
) {
    val selectedOrConnectedAirPods: PairedBluetoothDevice?
        get() = pairedDevices.firstOrNull { it.address == selectedDeviceAddress }
            ?: pairedDevices.firstOrNull { it.isConnected && it.isLikelyAirPods }
            ?: pairedDevices.firstOrNull { it.isLikelyAirPods }

    val isClassicConnected: Boolean
        get() = selectedOrConnectedAirPods?.isConnected == true
}
