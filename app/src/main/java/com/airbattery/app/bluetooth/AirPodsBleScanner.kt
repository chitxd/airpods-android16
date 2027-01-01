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
 * Hardware-filtered BLE scanner listening exclusively for Apple Continuity
 * Proximity Pairing packets (manufacturer ID 0x004C, header 0x07 0x19).
 */
class AirPodsBleScanner(
    private val context: Context,
    private val onPacketParsed: (AirPodsStatus) -> Unit,
    private val onScanStateChanged: (isScanning: Boolean, errorMessage: String?) -> Unit
) {
    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(BluetoothManager::class.java)

    private var activeScanner: BluetoothLeScanner? = null
    private var currentLowLatency: Boolean? = null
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
        val data = result.scanRecord
            ?.getManufacturerSpecificData(AirPodsPacketParser.APPLE_MANUFACTURER_ID)
            ?: return

        val address = runCatching { result.device?.address }.getOrNull()
        val parsed = AirPodsPacketParser.parse(
            manufacturerData = data,
            rssi = result.rssi,
            bleAddress = address,
            timestampMs = System.currentTimeMillis()
        ) ?: return

        onPacketParsed(parsed)
    }

    @SuppressLint("MissingPermission")
    fun start(lowLatency: Boolean): Boolean {
        if (!hasScanPermission()) {
            onScanStateChanged(false, "Chưa cấp quyền quét Bluetooth.")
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

        val filter = ScanFilter.Builder()
            .setManufacturerData(
                AirPodsPacketParser.APPLE_MANUFACTURER_ID,
                byteArrayOf(
                    AirPodsPacketParser.PROXIMITY_PAIRING_TYPE.toByte(),
                    AirPodsPacketParser.PROXIMITY_PAIRING_LENGTH.toByte()
                ),
                byteArrayOf(0xFF.toByte(), 0xFF.toByte())
            )
            .build()

        val settings = ScanSettings.Builder()
            .setScanMode(
                if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY
                else ScanSettings.SCAN_MODE_BALANCED
            )
            .setReportDelay(0L)
            .build()

        return try {
            scanner.startScan(listOf(filter), settings, scanCallback)
            activeScanner = scanner
            isScanning = true
            currentLowLatency = lowLatency
            onScanStateChanged(true, null)
            true
        } catch (e: SecurityException) {
            isScanning = false
            currentLowLatency = null
            onScanStateChanged(false, "Thiếu quyền Bluetooth để quét BLE.")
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
                if (hasScanPermission()) {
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

    private fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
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
}
