package com.airbattery.app.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.ParcelUuid
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.airbattery.app.model.PairedBluetoothDevice
import java.util.UUID

/**
 * Monitors Classic Bluetooth A2DP/HFP connection state, bonded devices, and HFP battery level
 * broadcasts for paired AirPods.
 */
class BluetoothClassicMonitor(
    private val context: Context,
    private val onStateChanged: () -> Unit
) {
    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(BluetoothManager::class.java)
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private var a2dpProxy: BluetoothA2dp? = null
    private var headsetProxy: BluetoothHeadset? = null
    private var isRegistered = false

    private val hfpBatteryByAddress = mutableMapOf<String, Int>()
    private val connectedAddresses = mutableSetOf<String>()

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            when (profile) {
                BluetoothProfile.A2DP -> a2dpProxy = proxy as? BluetoothA2dp
                BluetoothProfile.HEADSET -> headsetProxy = proxy as? BluetoothHeadset
            }
            refreshConnectedProfiles()
            onStateChanged()
        }

        override fun onServiceDisconnected(profile: Int) {
            when (profile) {
                BluetoothProfile.A2DP -> a2dpProxy = null
                BluetoothProfile.HEADSET -> headsetProxy = null
            }
            refreshConnectedProfiles()
            onStateChanged()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        connectedAddresses.clear()
                    }
                    onStateChanged()
                }

                ACTION_BATTERY_LEVEL_CHANGED -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java
                    )
                    val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                    if (device != null) {
                        val address = safeAddress(device)
                        if (address != null && level in 0..100) {
                            hfpBatteryByAddress[address] = level
                        }
                    }
                    onStateChanged()
                }

                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java
                    )
                    val state = intent.getIntExtra(
                        BluetoothProfile.EXTRA_STATE,
                        BluetoothProfile.STATE_DISCONNECTED
                    )
                    val address = device?.let(::safeAddress)
                    if (address != null) {
                        when (state) {
                            BluetoothProfile.STATE_CONNECTED -> connectedAddresses.add(address)
                            BluetoothProfile.STATE_DISCONNECTED -> {
                                // Only remove if neither profile remains connected.
                                if (!isDeviceConnectedViaProxy(address)) {
                                    connectedAddresses.remove(address)
                                }
                            }
                        }
                    }
                    refreshConnectedProfiles()
                    onStateChanged()
                }

                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java
                    )
                    device?.let(::safeAddress)?.let(connectedAddresses::add)
                    onStateChanged()
                }

                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java
                    )
                    val address = device?.let(::safeAddress)
                    if (address != null) {
                        connectedAddresses.remove(address)
                        hfpBatteryByAddress.remove(address)
                    }
                    onStateChanged()
                }

                BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT -> {
                    val command = intent.getStringExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD)
                    if (command == "+IPHONEACCEV") {
                        val args = intent.getSerializableExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS) as? Array<*>
                        val percent = parseIphoneAccevBattery(args)
                        val device = IntentCompat.getParcelableExtra(
                            intent,
                            BluetoothDevice.EXTRA_DEVICE,
                            BluetoothDevice::class.java
                        )
                        val address = device?.let(::safeAddress)
                        if (address != null && percent != null) {
                            hfpBatteryByAddress[address] = percent
                            onStateChanged()
                        }
                    }
                }
            }
        }
    }

    fun start() {
        if (!isRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(ACTION_BATTERY_LEVEL_CHANGED)
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT)
                addCategory(BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY + ".76")
            }
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            isRegistered = true
        }
        bindProfileProxies()
    }

    fun stop() {
        if (isRegistered) {
            runCatching { context.unregisterReceiver(receiver) }
            isRegistered = false
        }
        val adapter = bluetoothAdapter
        a2dpProxy?.let { runCatching { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) } }
        headsetProxy?.let { runCatching { adapter?.closeProfileProxy(BluetoothProfile.HEADSET, it) } }
        a2dpProxy = null
        headsetProxy = null
    }

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isLocationEnabled(): Boolean {
        return try {
            val locationManager = context.getSystemService(LocationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && locationManager != null) {
                locationManager.isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                Settings.Secure.getInt(
                    context.contentResolver,
                    Settings.Secure.LOCATION_MODE,
                    Settings.Secure.LOCATION_MODE_OFF
                ) != Settings.Secure.LOCATION_MODE_OFF
            }
        } catch (_: Exception) {
            true
        }
    }

    fun hasScanPermission(): Boolean {
        val btScan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return btScan && hasLocationPermission()
    }

    fun hasAllBluetoothPermissions(): Boolean = hasConnectPermission() && hasScanPermission()

    fun isBluetoothEnabled(): Boolean {
        return runCatching { bluetoothAdapter?.isEnabled == true }.getOrDefault(false)
    }

    fun bindProfileProxies() {
        val adapter = bluetoothAdapter ?: return
        if (!hasConnectPermission()) return
        try {
            if (a2dpProxy == null) {
                adapter.getProfileProxy(context, profileListener, BluetoothProfile.A2DP)
            }
            if (headsetProxy == null) {
                adapter.getProfileProxy(context, profileListener, BluetoothProfile.HEADSET)
            }
        } catch (_: SecurityException) {
            // Permission may have been revoked at runtime.
        }
    }

    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<PairedBluetoothDevice> {
        val adapter = bluetoothAdapter ?: return emptyList()
        if (!hasConnectPermission()) return emptyList()

        refreshConnectedProfiles()

        return try {
            adapter.bondedDevices.orEmpty()
                .map { device ->
                    val name = runCatching { device.name }.getOrNull().orEmpty()
                        .ifBlank { "Thiết bị Bluetooth" }
                    val address = device.address.orEmpty()
                    val uuids = runCatching { device.uuids }.getOrNull().orEmpty()
                    val isLikelyAirPods = isLikelyAirPodsDevice(name, uuids)
                    val isConnected = connectedAddresses.contains(address) ||
                        isDeviceConnectedViaProxy(address)
                    val battery = hfpBatteryByAddress[address]
                        ?: if (isConnected) readCachedBatteryLevel(device) else null

                    PairedBluetoothDevice(
                        name = name,
                        address = address,
                        isConnected = isConnected,
                        isLikelyAirPods = isLikelyAirPods,
                        hfpBatteryPercent = battery
                    )
                }
                .sortedWith(
                    compareByDescending<PairedBluetoothDevice> { it.isConnected && it.isLikelyAirPods }
                        .thenByDescending { it.isLikelyAirPods }
                        .thenByDescending { it.isConnected }
                        .thenBy { it.name.lowercase() }
                )
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    fun getAdapter(): BluetoothAdapter? = bluetoothAdapter

    @SuppressLint("MissingPermission")
    fun getBluetoothDevice(address: String?): BluetoothDevice? {
        if (address.isNullOrBlank() || !hasConnectPermission()) return null
        return try {
            bluetoothAdapter?.bondedDevices?.firstOrNull { it.address == address }
                ?: bluetoothAdapter?.getRemoteDevice(address)
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    fun isHfpProfileConnected(address: String?): Boolean {
        if (!hasConnectPermission()) return false
        return try {
            val devices = headsetProxy?.connectedDevices.orEmpty()
            if (address != null) {
                devices.any { it.address == address }
            } else {
                devices.isNotEmpty()
            }
        } catch (_: SecurityException) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun refreshConnectedProfiles() {
        if (!hasConnectPermission()) return
        val active = mutableSetOf<String>()
        try {
            a2dpProxy?.connectedDevices?.forEach { device ->
                device.address?.let(active::add)
            }
            headsetProxy?.connectedDevices?.forEach { device ->
                device.address?.let(active::add)
            }
        } catch (_: SecurityException) {
            return
        }
        connectedAddresses.clear()
        connectedAddresses.addAll(active)
    }

    @SuppressLint("MissingPermission")
    private fun isDeviceConnectedViaProxy(address: String): Boolean {
        if (!hasConnectPermission()) return false
        return try {
            val inA2dp = a2dpProxy?.connectedDevices?.any { it.address == address } == true
            val inHfp = headsetProxy?.connectedDevices?.any { it.address == address } == true
            inA2dp || inHfp
        } catch (_: SecurityException) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun nudgeConnection(address: String): NudgeOutcome {
        if (!hasConnectPermission() || !isBluetoothEnabled()) return NudgeOutcome.REJECTED
        val device = getBluetoothDevice(address) ?: return NudgeOutcome.REJECTED

        val a2dpResult = invokeHiddenConnect(a2dpProxy, BluetoothA2dp::class.java, device)
        if (a2dpResult == NudgeOutcome.ACCEPTED) return NudgeOutcome.ACCEPTED

        val hfpResult = invokeHiddenConnect(headsetProxy, BluetoothHeadset::class.java, device)
        if (hfpResult == NudgeOutcome.ACCEPTED) return NudgeOutcome.ACCEPTED

        return if (a2dpResult == NudgeOutcome.UNAVAILABLE_HIDDEN_API &&
            hfpResult == NudgeOutcome.UNAVAILABLE_HIDDEN_API
        ) {
            NudgeOutcome.UNAVAILABLE_HIDDEN_API
        } else {
            NudgeOutcome.REJECTED
        }
    }

    private fun invokeHiddenConnect(
        proxy: Any?,
        profileClass: Class<*>,
        device: BluetoothDevice
    ): NudgeOutcome {
        if (proxy == null) return NudgeOutcome.REJECTED
        return try {
            val method = profileClass.getDeclaredMethod("connect", BluetoothDevice::class.java).apply {
                isAccessible = true
            }
            val accepted = method.invoke(proxy, device) as? Boolean ?: false
            if (accepted) NudgeOutcome.ACCEPTED else NudgeOutcome.REJECTED
        } catch (e: SecurityException) {
            NudgeOutcome.UNAVAILABLE_HIDDEN_API
        } catch (e: java.lang.reflect.InvocationTargetException) {
            if (e.cause is SecurityException) NudgeOutcome.UNAVAILABLE_HIDDEN_API else NudgeOutcome.REJECTED
        } catch (_: NoSuchMethodException) {
            NudgeOutcome.UNAVAILABLE_HIDDEN_API
        } catch (_: Exception) {
            NudgeOutcome.REJECTED
        }
    }

    fun isXiaomiBluetoothAddonEnabled(): Boolean {
        return runCatching {
            val info = context.packageManager.getApplicationInfo(XIAOMI_BT_ADDON_PACKAGE, 0)
            info.enabled
        }.getOrDefault(false)
    }

    private fun readCachedBatteryLevel(device: BluetoothDevice): Int? {
        return try {
            val method = runCatching {
                BluetoothDevice::class.java.getMethod("getBatteryLevel")
            }.getOrElse {
                BluetoothDevice::class.java.getDeclaredMethod("getBatteryLevel").apply {
                    isAccessible = true
                }
            }
            val value = method.invoke(device) as? Int ?: return null
            if (value in 0..100) value else null
        } catch (_: Exception) {
            null
        }
    }

    private fun safeAddress(device: BluetoothDevice): String? {
        return try {
            device.address
        } catch (_: SecurityException) {
            null
        }
    }

    private fun isLikelyAirPodsDevice(name: String, uuids: Array<out ParcelUuid?>): Boolean {
        val lowerName = name.lowercase()
        if (lowerName.contains("airpod") || lowerName.contains("beats")) {
            return true
        }
        return uuids.any { parcelUuid ->
            val uuid = parcelUuid?.uuid
            uuid == APPLE_AIRPODS_UUID_1 || uuid == APPLE_AIRPODS_UUID_2
        }
    }

    companion object {
        const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
        const val XIAOMI_BT_ADDON_PACKAGE = "com.xiaomi.bluetooth"

        /**
         * Parses Apple HFP AT+IPHONEACCEV vendor-specific event arguments.
         * Format: [count, key1, val1, key2, val2, ...]; key == 1 is battery level (0..9 => 10..100%).
         */
        fun parseIphoneAccevBattery(args: Array<out Any?>?): Int? {
            if (args == null || args.size < 3) return null
            val count = (args[0] as? Number)?.toInt() ?: (args[0] as? String)?.toIntOrNull() ?: return null
            if (count <= 0) return null
            var i = 1
            var pairsRead = 0
            while (pairsRead < count && i + 1 < args.size) {
                val key = (args[i] as? Number)?.toInt() ?: (args[i] as? String)?.toIntOrNull()
                val value = (args[i + 1] as? Number)?.toInt() ?: (args[i + 1] as? String)?.toIntOrNull()
                if (key == 1 && value != null && value in 0..9) {
                    return ((value + 1) * 10).coerceIn(0, 100)
                }
                i += 2
                pairsRead += 1
            }
            return null
        }

        // Known Apple accessory SDP UUIDs broadcast by genuine AirPods
        private val APPLE_AIRPODS_UUID_1: UUID =
            UUID.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
        private val APPLE_AIRPODS_UUID_2: UUID =
            UUID.fromString("2a72e02b-7b99-778f-014d-ad0b7221ec74")
    }
}
