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

/**
 * Aggressive BLE scanner for Apple Continuity Proximity Pairing packets (manufacturer ID 0x004C).
 *
 * - Foreground (lowLatency = true): Uses an empty ScanFilter list and filters in Kotlin so
 *   OEM chipsets (Xiaomi HyperOS / Qualcomm / MediaTek) never silently drop Apple 0x004C beacons.
 * - Background (lowLatency = false): Uses a permissive 0x004C-only manufacturer filter so
 *   Android 16 permits screen-off scanning while still accepting multi-TLV payloads.
 */
class AirPodsBleScanner(
    private val context: Context,
    private val onPacketParsed: (AirPodsStatus) -> Unit,
    private val onRawBleStats: (
        totalPackets: Int,
        applePackets: Int,
        lastAppleHex: String?,
        lastAppleRssi: Int?
    ) -> Unit,
    private val onScanStateChanged: (isScanning: Boolean, errorMessage: String?) -> Unit
) {
    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(BluetoothManager::class.java)

    private var activeScanner: BluetoothLeScanner? = null
    private var currentLowLatency: Boolean? = null
    private var totalPacketsSeen: Int = 0
    private var applePacketsSeen: Int = 0
    private var lastAppleHex: String? = null
    private var lastAppleRssi: Int? = null
    private var lastAppleTimestampMs: Long = 0L
    private var lastStatsEmitMs: Long = 0L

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
            isScanning = false
            currentLowLatency = null
            onScanStateChanged(false, scanErrorMessage(errorCode))
        }
    }

    private fun handleResult(result: ScanResult) {
        totalPacketsSeen += 1
        val now = System.currentTimeMillis()

        val data = result.scanRecord
            ?.getManufacturerSpecificData(AirPodsPacketParser.APPLE_MANUFACTURER_ID)

        if (data != null) {
            applePacketsSeen += 1
            val shouldUpdateBestApple = lastAppleHex == null ||
                (now - lastAppleTimestampMs) > STRONGEST_APPLE_WINDOW_MS ||
                result.rssi >= (lastAppleRssi ?: Int.MIN_VALUE)
            if (shouldUpdateBestApple) {
                lastAppleHex = AirPodsPacketParser.toHexString(data)
                lastAppleRssi = result.rssi
                lastAppleTimestampMs = now
            }
            onRawBleStats(totalPacketsSeen, applePacketsSeen, lastAppleHex, lastAppleRssi)
            lastStatsEmitMs = now

            val address = runCatching { result.device?.address }.getOrNull()
            val parsed = AirPodsPacketParser.parse(
                manufacturerData = data,
                rssi = result.rssi,
                bleAddress = address,
                timestampMs = now
            )
            if (parsed != null) {
                onPacketParsed(parsed)
            }
        } else if (now - lastStatsEmitMs >= STATS_THROTTLE_MS) {
            lastStatsEmitMs = now
            onRawBleStats(totalPacketsSeen, applePacketsSeen, lastAppleHex, lastAppleRssi)
        }
    }

    @SuppressLint("MissingPermission")
    fun start(lowLatency: Boolean): Boolean {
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

        if (isScanning && currentLowLatency == lowLatency) {
            return true
        }

        if (isScanning) {
            stop()
        }

        val filters = if (lowLatency) {
            // Foreground: unfiltered scan avoids OEM chipset bugs dropping Apple 0x004C packets
            emptyList()
        } else {
            // Background: permissive Apple company-ID-only filter keeps Android 16 screen-off scan active
            listOf(
                ScanFilter.Builder()
                    .setManufacturerData(
                        AirPodsPacketParser.APPLE_MANUFACTURER_ID,
                        ByteArray(0),
                        ByteArray(0)
                    )
                    .build()
            )
        }

        val settings = ScanSettings.Builder()
            .setScanMode(
                if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY
                else ScanSettings.SCAN_MODE_BALANCED
            )
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(0L)
            .build()

        return try {
            scanner.startScan(filters, settings, scanCallback)
            activeScanner = scanner
            isScanning = true
            currentLowLatency = lowLatency
            onScanStateChanged(true, null)
            true
        } catch (_: SecurityException) {
            isScanning = false
            currentLowLatency = null
            onScanStateChanged(false, "Thiếu quyền Bluetooth hoặc Vị trí để quét BLE.")
            false
        } catch (e: IllegalStateException) {
            isScanning = false
            currentLowLatency = null
            onScanStateChanged(false, "Bluetooth chưa sẵn sàng: ${e.message ?: "lỗi không xác định"}")
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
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
        onScanStateChanged(false, null)
    }

    fun resetStats() {
        totalPacketsSeen = 0
        applePacketsSeen = 0
        lastAppleHex = null
        lastAppleRssi = null
        lastAppleTimestampMs = 0L
        lastStatsEmitMs = 0L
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
        private const val STATS_THROTTLE_MS = 1_000L
        private const val STRONGEST_APPLE_WINDOW_MS = 15_000L
    }
}
