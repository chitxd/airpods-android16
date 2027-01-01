package com.airbattery.app.bluetooth.aap

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Build
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.IOException
import java.lang.reflect.InvocationTargetException

/**
 * Creates BR/EDR L2CAP sockets to Apple AirPods PSM 0x1001 without root,
 * following the exact fallback chain used by CAPod on Android 12–16/17:
 *  1) Public BluetoothSocketSettings API (Android 17 / API 37+)
 *  2) HiddenApiBypass + createInsecureL2capSocket(psm)
 *  3) HiddenApiBypass + createL2capSocket(psm)
 */
@SuppressLint("MissingPermission")
object L2capSocketFactory {
    private const val TYPE_L2CAP = 3

    fun createSocket(device: BluetoothDevice, psm: Int = AapProtocol.AAP_PSM): Pair<BluetoothSocket, String> {
        // Strategy 1: Public BluetoothSocketSettings API (API 37+)
        tryPublicSocketSettings(device, psm)?.let { socket ->
            return socket to "BluetoothSocketSettings (Public API)"
        }

        // Exempt hidden Bluetooth APIs on Android 9–16
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/") }
        }

        val errors = mutableListOf<String>()

        // Strategy 2: createInsecureL2capSocket(int psm)
        try {
            val method = BluetoothDevice::class.java.getDeclaredMethod(
                "createInsecureL2capSocket",
                Int::class.javaPrimitiveType
            )
            val socket = method.invoke(device, psm) as? BluetoothSocket
            if (socket != null) {
                return socket to "createInsecureL2capSocket(0x${psm.toString(16)})"
            }
        } catch (e: InvocationTargetException) {
            val cause = e.cause ?: e
            errors.add("insecure: ${cause.javaClass.simpleName}: ${cause.message}")
        } catch (e: Exception) {
            errors.add("insecure: ${e.javaClass.simpleName}: ${e.message}")
        }

        // Strategy 3: createL2capSocket(int psm)
        try {
            val method = BluetoothDevice::class.java.getDeclaredMethod(
                "createL2capSocket",
                Int::class.javaPrimitiveType
            )
            val socket = method.invoke(device, psm) as? BluetoothSocket
            if (socket != null) {
                return socket to "createL2capSocket(0x${psm.toString(16)})"
            }
        } catch (e: InvocationTargetException) {
            val cause = e.cause ?: e
            errors.add("secure: ${cause.javaClass.simpleName}: ${cause.message}")
        } catch (e: Exception) {
            errors.add("secure: ${e.javaClass.simpleName}: ${e.message}")
        }

        throw IOException("Không tạo được L2CAP socket: ${errors.joinToString(" | ")}")
    }

    private fun tryPublicSocketSettings(device: BluetoothDevice, psm: Int): BluetoothSocket? {
        return try {
            val settingsClass = Class.forName("android.bluetooth.BluetoothSocketSettings")
            val builderClass = Class.forName("android.bluetooth.BluetoothSocketSettings\$Builder")
            val builder = builderClass.getDeclaredConstructor().newInstance()
            builderClass.getMethod("setSocketType", Int::class.javaPrimitiveType).invoke(builder, TYPE_L2CAP)
            builderClass.getMethod("setL2capPsm", Int::class.javaPrimitiveType).invoke(builder, psm)
            builderClass.getMethod("setAuthenticationRequired", Boolean::class.javaPrimitiveType).invoke(builder, false)
            builderClass.getMethod("setEncryptionRequired", Boolean::class.javaPrimitiveType).invoke(builder, false)
            val settings = builderClass.getMethod("build").invoke(builder)
            val createMethod = BluetoothDevice::class.java.getMethod("createUsingSocketSettings", settingsClass)
            createMethod.invoke(device, settings) as? BluetoothSocket
        } catch (_: ClassNotFoundException) {
            null
        } catch (_: Exception) {
            null
        }
    }
}
