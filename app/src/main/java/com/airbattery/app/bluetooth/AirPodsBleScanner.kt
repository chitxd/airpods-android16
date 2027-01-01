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
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.AppleBleSample
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

data class BleScanStats(
    val totalPackets: Int,
    val applePackets: Int,
    val proximity07Packets: Int,
    val nearbyFindMyDetected: Boolean,
    val nearbyFindMyRssi: Int?,
    val topAppleSamples: List<AppleBleSample>,
    val lastAppleHex: String?,
    val lastAppleRssi: Int?,
    val bleCadenceMs: Long?,
    val lastWorkerError: String? = null
)

/**
 * BLE scanner aligned with CAPod BleScanner (#603 HyperOS fix) + OpenPods PodsService:
 *  - Dispatches all ScanCallback decoding onto a dedicated background thread (zero main-thread jank)
 *  - Uses standard legacy 1M BLE scanning (no setLegacy(false)/PHY_LE_ALL_SUPPORTED) so AirPods Pro 1 0x07 frames arrive reliably on Xiaomi HyperOS
 *  - Uses software filtering (emptyList()) by default to avoid HyperOS hardware filter packet drops
 *  - Supports optional OpenPods compatibility batching (reportDelay=1ms + periodic flushPendingScanResults)
 *  - Surfaces any worker exception in diagnostics instead of swallowing it silently
 */
class AirPodsBleScanner(
    private val context: Context,
    private val onPacketParsed: (AirPodsStatus) -> Unit,
    private val onRawBleStats: (BleScanStats) -> Unit,
    private val onScanStateChanged: (isScanning: Boolean, errorMessage: String?) -> Unit
) {
    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(BluetoothManager::class.java)

    private val workerExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AirPodsBleWorker").apply { isDaemon = true }
    }
    private val flushScheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "AirPodsBleFlush").apply { isDaemon = true }
    }

    private var activeScanner: BluetoothLeScanner? = null
    private var flushTask: ScheduledFuture<*>? = null
    private var currentLowLatency: Boolean? = null
    private var currentStrict07: Boolean? = null
    private var currentOpenPodsBatching: Boolean? = null

    private var totalPacketsSeen: Int = 0
    private var applePacketsSeen: Int = 0
    private var proximity07PacketsSeen: Int = 0
    private var nearbyFindMyRssi: Int? = null
    private var nearbyFindMyTimestampMs: Long = 0L
    private var lastAppleHex: String? = null
    private var lastAppleRssi: Int? = null
    private var lastAppleTimestampMs: Long = 0L
    private var lastAirPodsPacketElapsedMs: Long = 0L
    private var bleCadenceMs: Long? = null
    private var lastStatsEmitMs: Long = 0L
    private var lastWorkerError: String? = null

    private val recentSamplesByKey = LinkedHashMap<String, Pair<AppleBleSample, Long>>()

    @Volatile
    var isScanning: Boolean = false
        private set

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            workerExecutor.execute {
                runCatching { handleResult(result) }
                    .onFailure { recordWorkerError(it) }
            }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            val snapshot = ArrayList(results)
            workerExecutor.execute {
                for (result in snapshot) {
                    runCatching { handleResult(result) }
                        .onFailure { recordWorkerError(it) }
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            currentLowLatency = null
            currentStrict07 = null
            currentOpenPodsBatching = null
            cancelFlushTask()
            onScanStateChanged(false, scanErrorMessage(errorCode))
        }
    }

    private fun recordWorkerError(error: Throwable) {
        val msg = "${error.javaClass.simpleName}: ${error.message ?: "unknown"}"
        lastWorkerError = msg
        pruneAndEmitStats(System.currentTimeMillis())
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
                    val elapsed = SystemClock.elapsedRealtime()
                    val prevElapsed = lastAirPodsPacketElapsedMs
                    if (prevElapsed > 0L) {
                        val delta = elapsed - prevElapsed
                        if (delta in 10L..60_000L) {
                            bleCadenceMs = delta
                        }
                    }
                    lastAirPodsPacketElapsedMs = elapsed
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
                lastAppleRssi = lastAppleRssi,
                bleCadenceMs = bleCadenceMs,
                lastWorkerError = lastWorkerError
            )
        )
    }

    @SuppressLint("MissingPermission")
    fun start(
        lowLatency: Boolean,
        useStrict07Filter: Boolean = false,
        useOpenPodsBatching: Boolean = false
    ): Boolean {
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

        if (isScanning &&
            currentLowLatency == lowLatency &&
            currentStrict07 == useStrict07Filter &&
            currentOpenPodsBatching == useOpenPodsBatching
        ) {
            return true
        }

        if (isScanning) {
            stop()
        }

        val offloadFilteringSupported = runCatching { adapter.isOffloadedFilteringSupported }.getOrDefault(false)
        // CAPod #603 HyperOS fix: always use software filtering (emptyList()) by default so
        // Xiaomi HyperOS never drops AirPods 0x07 Proximity Pairing packets in hardware filters.
        val filters = if (useStrict07Filter && offloadFilteringSupported) {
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
        } else {
            emptyList()
        }

        // Standard legacy 1M BLE scan settings (matches CAPod BleScanner & OpenPods PodsService).
        // Do NOT call setLegacy(false) or PHY_LE_ALL_SUPPORTED — AirPods Pro 1 uses legacy adverts.
        val settings = ScanSettings.Builder()
            .setScanMode(
                if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY
                else ScanSettings.SCAN_MODE_BALANCED
            )
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(if (useOpenPodsBatching) 1L else 0L)
            .build()

        return try {
            scanner.startScan(filters, settings, scanCallback)
            activeScanner = scanner
            isScanning = true
            currentLowLatency = lowLatency
            currentStrict07 = useStrict07Filter
            currentOpenPodsBatching = useOpenPodsBatching
            if (useOpenPodsBatching) {
                startFlushTask(scanner)
            } else {
                cancelFlushTask()
            }
            onScanStateChanged(true, null)
            true
        } catch (_: SecurityException) {
            isScanning = false
            currentLowLatency = null
            currentStrict07 = null
            currentOpenPodsBatching = null
            cancelFlushTask()
            onScanStateChanged(false, "Thiếu quyền Bluetooth hoặc Vị trí để quét BLE.")
            false
        } catch (e: IllegalStateException) {
            isScanning = false
            currentLowLatency = null
            currentStrict07 = null
            currentOpenPodsBatching = null
            cancelFlushTask()
            onScanStateChanged(false, "Bluetooth chưa sẵn sàng: ${e.message ?: "lỗi không xác định"}")
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun startFlushTask(scanner: BluetoothLeScanner) {
        cancelFlushTask()
        flushTask = flushScheduler.scheduleWithFixedDelay({
            if (!isScanning || !hasRequiredScanPermissions()) return@scheduleWithFixedDelay
            runCatching { scanner.flushPendingScanResults(scanCallback) }
        }, OPENPODS_FLUSH_INTERVAL_MS, OPENPODS_FLUSH_INTERVAL_MS, TimeUnit.MILLISECONDS)
    }

    private fun cancelFlushTask() {
        flushTask?.cancel(false)
        flushTask = null
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        cancelFlushTask()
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
        currentOpenPodsBatching = null
        onScanStateChanged(false, null)
    }

    fun resetStats() {
        workerExecutor.execute {
            totalPacketsSeen = 0
            applePacketsSeen = 0
            proximity07PacketsSeen = 0
            nearbyFindMyRssi = null
            nearbyFindMyTimestampMs = 0L
            lastAppleHex = null
            lastAppleRssi = null
            lastAppleTimestampMs = 0L
            lastAirPodsPacketElapsedMs = 0L
            bleCadenceMs = null
            lastStatsEmitMs = 0L
            lastWorkerError = null
            recentSamplesByKey.clear()
        }
    }

    fun close() {
        stop()
        flushScheduler.shutdown()
        workerExecutor.shutdown()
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
        private const val STATS_THROTTLE_MS = 350L
        private const val STRONGEST_APPLE_WINDOW_MS = 15_000L
        private const val SAMPLE_RETENTION_MS = 30_000L
        private const val OPENPODS_FLUSH_INTERVAL_MS = 500L
    }
}
