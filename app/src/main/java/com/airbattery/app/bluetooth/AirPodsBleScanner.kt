package com.airbattery.app.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.AppleBleSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class BleScanStats(
    val totalPackets: Int,
    val applePackets: Int,
    val proximity07Packets: Int,
    val nearbyFindMyDetected: Boolean,
    val nearbyFindMyRssi: Int?,
    val topAppleSamples: List<AppleBleSample>,
    val lastAppleHex: String?,
    val lastAppleRssi: Int?
)

/**
 * BLE scanner matching CAPod BleScanner + OpenPods PodsService best practices:
 *  - Captures legacy AND BLE 5.0 extended adverts (setLegacy(false), PHY_LE_ALL_SUPPORTED)
 *  - Uses 500ms offloaded batching + periodic flushPendingScanResults() when supported
 *  - Extracts ALL 0xFF 4C 00 AD structures directly from raw scanRecord.bytes
 *  - Supports toggling between unfiltered foreground scan and strict 27-byte 0x07 0x19 filter
 *  - Detects nearby Apple Find My (0x12 0x19) beacons so UI can guide the user accurately
 */
class AirPodsBleScanner(
    private val context: Context,
    private val onPacketParsed: (AirPodsStatus) -> Unit,
    private val onRawBleStats: (BleScanStats) -> Unit,
    private val onScanStateChanged: (isScanning: Boolean, errorMessage: String?) -> Unit
) {
    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(BluetoothManager::class.java)
    private val flushScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var activeScanner: BluetoothLeScanner? = null
    private var flushJob: Job? = null
    private var currentLowLatency: Boolean? = null
    private var currentStrict07: Boolean? = null

    private var totalPacketsSeen: Int = 0
    private var applePacketsSeen: Int = 0
    private var proximity07PacketsSeen: Int = 0
    private var nearbyFindMyRssi: Int? = null
    private var nearbyFindMyTimestampMs: Long = 0L
    private var lastAppleHex: String? = null
    private var lastAppleRssi: Int? = null
    private var lastAppleTimestampMs: Long = 0L
    private var lastStatsEmitMs: Long = 0L

    private val recentSamplesByKey = LinkedHashMap<String, Pair<AppleBleSample, Long>>()

    var isScanning: Boolean = false
        private set

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            for (result in results) {
                handleResult(result)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            flushJob?.cancel()
            flushJob = null
            isScanning = false
            currentLowLatency = null
            currentStrict07 = null
            onScanStateChanged(false, scanErrorMessage(errorCode))
        }
    }

    private fun handleResult(result: ScanResult) {
        totalPacketsSeen += 1
        val now = System.currentTimeMillis()
        val scanRecord = result.scanRecord

        val applePayloads = collectApplePayloads(
            rawBytes = scanRecord?.bytes,
            apiData = scanRecord?.getManufacturerSpecificData(AirPodsPacketParser.APPLE_MANUFACTURER_ID)
        )

        if (applePayloads.isNotEmpty()) {
            val address = runCatching { result.device?.address }.getOrNull()
            for (data in applePayloads) {
                applePacketsSeen += 1
                val hex = AirPodsPacketParser.toHexString(data)
                val firstType = if (data.isNotEmpty()) data[0].toInt() and 0xFF else -1
                val typeHex = if (firstType >= 0) {
                    "0x" + firstType.toString(16).uppercase().padStart(2, '0')
                } else {
                    "--"
                }
                val isProximity07 = firstType == AirPodsPacketParser.PROXIMITY_PAIRING_TYPE ||
                    AirPodsPacketParser.extractProximityPairingPayload(data) != null

                if (isProximity07) {
                    proximity07PacketsSeen += 1
                } else if (firstType == FIND_MY_TYPE && data.size >= 27 && result.rssi >= FIND_MY_NEARBY_RSSI) {
                    val prev = nearbyFindMyRssi
                    if (prev == null || (now - nearbyFindMyTimestampMs) > FIND_MY_WINDOW_MS || result.rssi >= prev) {
                        nearbyFindMyRssi = result.rssi
                        nearbyFindMyTimestampMs = now
                    }
                }

                val sampleKey = "${address ?: "anon"}|$typeHex|${data.size}"
                recentSamplesByKey[sampleKey] = AppleBleSample(
                    typeHex = typeHex,
                    length = data.size,
                    rssi = result.rssi,
                    hex = hex,
                    isProximity07 = isProximity07
                ) to now

                val shouldUpdateBestApple = lastAppleHex == null ||
                    (now - lastAppleTimestampMs) > STRONGEST_APPLE_WINDOW_MS ||
                    result.rssi >= (lastAppleRssi ?: Int.MIN_VALUE)
                if (shouldUpdateBestApple) {
                    lastAppleHex = hex
                    lastAppleRssi = result.rssi
                    lastAppleTimestampMs = now
                }

                val parsed = AirPodsPacketParser.parse(
                    manufacturerData = data,
                    rssi = result.rssi,
                    bleAddress = address,
                    timestampMs = now
                )
                if (parsed != null) {
                    onPacketParsed(parsed)
                }
            }
            pruneAndEmitStats(now)
        } else if (now - lastStatsEmitMs >= STATS_THROTTLE_MS) {
            pruneAndEmitStats(now)
        }
    }

    private fun collectApplePayloads(rawBytes: ByteArray?, apiData: ByteArray?): List<ByteArray> {
        val fromRaw = AirPodsPacketParser.extractAllAppleManufacturerData(rawBytes)
        if (apiData == null || apiData.isEmpty()) return fromRaw
        val apiHex = AirPodsPacketParser.toHexString(apiData)
        val alreadyPresent = fromRaw.any { AirPodsPacketParser.toHexString(it) == apiHex }
        return if (alreadyPresent) fromRaw else fromRaw + listOf(apiData)
    }

    private fun pruneAndEmitStats(now: Long) {
        lastStatsEmitMs = now
        val iter = recentSamplesByKey.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (now - entry.value.second > SAMPLE_RETENTION_MS) {
                iter.remove()
            }
        }
        val findMyActive = nearbyFindMyRssi != null && (now - nearbyFindMyTimestampMs) <= FIND_MY_WINDOW_MS
        if (!findMyActive) {
            nearbyFindMyRssi = null
        }

        val top3 = recentSamplesByKey.values
            .map { it.first }
            .sortedWith(compareByDescending<AppleBleSample> { it.isProximity07 }.thenByDescending { it.rssi })
            .take(3)

        onRawBleStats(
            BleScanStats(
                totalPackets = totalPacketsSeen,
                applePackets = applePacketsSeen,
                proximity07Packets = proximity07PacketsSeen,
                nearbyFindMyDetected = findMyActive,
                nearbyFindMyRssi = nearbyFindMyRssi,
                topAppleSamples = top3,
                lastAppleHex = lastAppleHex,
                lastAppleRssi = lastAppleRssi
            )
        )
    }

    @SuppressLint("MissingPermission")
    fun start(lowLatency: Boolean, useStrict07Filter: Boolean = false): Boolean {
        if (!hasRequiredScanPermissions()) {
            onScanStateChanged(
                false,
                "Cần cấp cả quyền Quét Bluetooth và Vị trí chính xác để Android giao gói tin BLE Apple (0x004C)."
            )
            return false
        }

        val adapter = bluetoothManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            stop()
            onScanStateChanged(false, "Bluetooth đang tắt.")
            return false
        }

        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            stop()
            onScanStateChanged(false, "Không thể khởi tạo BLE scanner trên thiết bị này.")
            return false
        }

        if (isScanning && currentLowLatency == lowLatency && currentStrict07 == useStrict07Filter) {
            return true
        }

        if (isScanning) {
            stop()
        }

        val filters = when {
            useStrict07Filter -> {
                // Exact OpenPods / CAPod 27-byte 0x07 0x19 manufacturer data filter
                val data = ByteArray(27).apply {
                    this[0] = AirPodsPacketParser.PROXIMITY_PAIRING_TYPE.toByte()
                    this[1] = AirPodsPacketParser.PROXIMITY_PAIRING_LENGTH.toByte()
                }
                val mask = ByteArray(27).apply {
                    this[0] = 0xFF.toByte()
                    this[1] = 0xFF.toByte()
                }
                listOf(
                    ScanFilter.Builder()
                        .setManufacturerData(AirPodsPacketParser.APPLE_MANUFACTURER_ID, data, mask)
                        .build()
                )
            }

            lowLatency -> emptyList()

            else -> listOf(
                ScanFilter.Builder()
                    .setManufacturerData(
                        AirPodsPacketParser.APPLE_MANUFACTURER_ID,
                        ByteArray(0),
                        ByteArray(0)
                    )
                    .build()
            )
        }

        val useBatching = runCatching { adapter.isOffloadedScanBatchingSupported }.getOrDefault(false)
        val reportDelayMs = if (useBatching) {
            if (lowLatency) 500L else 1_000L
        } else {
            0L
        }

        val settings = ScanSettings.Builder()
            .setScanMode(
                if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY
                else ScanSettings.SCAN_MODE_BALANCED
            )
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setLegacy(false)
            .setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
            .setReportDelay(reportDelayMs)
            .build()

        return try {
            scanner.startScan(filters, settings, scanCallback)
            activeScanner = scanner
            isScanning = true
            currentLowLatency = lowLatency
            currentStrict07 = useStrict07Filter
            if (useBatching) {
                startFlushLoop(scanner, if (lowLatency) 500L else 2_000L)
            }
            onScanStateChanged(true, null)
            true
        } catch (_: SecurityException) {
            isScanning = false
            currentLowLatency = null
            currentStrict07 = null
            onScanStateChanged(false, "Thiếu quyền Bluetooth hoặc Vị trí để quét BLE.")
            false
        } catch (e: IllegalStateException) {
            isScanning = false
            currentLowLatency = null
            currentStrict07 = null
            onScanStateChanged(false, "Bluetooth chưa sẵn sàng: ${e.message ?: "lỗi không xác định"}")
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun startFlushLoop(scanner: BluetoothLeScanner, intervalMs: Long) {
        flushJob?.cancel()
        flushJob = flushScope.launch {
            while (isActive && isScanning) {
                delay(intervalMs)
                if (!isActive || !isScanning) break
                try {
                    if (hasRequiredScanPermissions()) {
                        scanner.flushPendingScanResults(scanCallback)
                    }
                } catch (_: SecurityException) {
                    break
                } catch (_: IllegalStateException) {
                    break
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        flushJob?.cancel()
        flushJob = null
        val scanner = activeScanner
        if (isScanning && scanner != null) {
            try {
                if (hasRequiredScanPermissions()) {
                    scanner.stopScan(scanCallback)
                }
            } catch (_: SecurityException) {
                // Ignore if permission revoked while stopping.
            } catch (_: IllegalStateException) {
                // Ignore if Bluetooth adapter turned off mid-stop.
            }
        }
        activeScanner = null
        isScanning = false
        currentLowLatency = null
        currentStrict07 = null
        onScanStateChanged(false, null)
    }

    fun resetStats() {
        totalPacketsSeen = 0
        applePacketsSeen = 0
        proximity07PacketsSeen = 0
        nearbyFindMyRssi = null
        nearbyFindMyTimestampMs = 0L
        lastAppleHex = null
        lastAppleRssi = null
        lastAppleTimestampMs = 0L
        lastStatsEmitMs = 0L
        recentSamplesByKey.clear()
    }

    private fun hasRequiredScanPermissions(): Boolean {
        val hasFineLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFineLocation) return false

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun scanErrorMessage(errorCode: Int): String = when (errorCode) {
        ScanCallback.SCAN_FAILED_ALREADY_STARTED ->
            "Quét BLE đã chạy rồi (mã $errorCode)."
        ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED ->
            "Hệ thống không đăng ký được ứng dụng quét BLE (mã $errorCode)."
        ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED ->
            "Thiết bị không hỗ trợ lọc quét BLE phần cứng (mã $errorCode)."
        ScanCallback.SCAN_FAILED_INTERNAL_ERROR ->
            "Lỗi nội bộ Bluetooth BLE (mã $errorCode)."
        ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY ->
            "Quét quá tần suất cho phép của Android. Vui lòng chờ vài giây rồi thử lại."
        else -> "Không thể quét BLE (mã lỗi $errorCode)."
    }

    companion object {
        private const val FIND_MY_TYPE = 0x12
        private const val FIND_MY_NEARBY_RSSI = -65
        private const val FIND_MY_WINDOW_MS = 30_000L
        private const val STATS_THROTTLE_MS = 1_000L
        private const val STRONGEST_APPLE_WINDOW_MS = 15_000L
        private const val SAMPLE_RETENTION_MS = 30_000L
    }
}
