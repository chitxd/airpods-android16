package com.airbattery.app.bluetooth.aap

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Build
import android.os.ParcelUuid
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.IOException
import java.lang.reflect.InvocationTargetException

data class SocketCandidate(
    val name: String,
    val create: () -> BluetoothSocket
)

/**
 * Builds an ordered list of BR/EDR L2CAP socket strategies for AirPods AAP (PSM 0x1001),
 * combining proven techniques from LibrePods (kavishdevar/librepods) and CAPod (d4rken-org/capod):
 *  1) LibrePods Secure BluetoothSocket constructor (auth=true, encrypt=true, Apple UUID, incl. A16 QPR3)
 *  2) Secure BluetoothDevice.createL2capSocket(psm)
 *  3) Public BluetoothSocketSettings API (Android 17 / API 37+)
 *  4) Insecure BluetoothDevice.createInsecureL2capSocket(psm) (CAPod)
 *  5) LibrePods Insecure BluetoothSocket constructor (auth=false, encrypt=false, Apple UUID)
 */
@SuppressLint("MissingPermission")
object L2capSocketFactory {
    private const val TYPE_L2CAP = 3
    val APPLE_AAP_UUID: ParcelUuid = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")

    fun buildCandidates(
        adapter: BluetoothAdapter?,
        device: BluetoothDevice,
        psm: Int = AapProtocol.AAP_PSM
    ): List<SocketCandidate> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/") }
        }

        val candidates = mutableListOf<SocketCandidate>()

        // 1. LibrePods secure BluetoothSocket constructors (Android 16 QPR3 + legacy AOSP signatures)
        val secureSpecs = buildConstructorSpecs(adapter, device, psm, auth = true, encrypt = true)
        secureSpecs.forEach { (label, args) ->
            candidates.add(SocketCandidate("LibrePods-Secure[$label]") { invokeConstructor(args) })
        }

        // 2. Secure hidden API createL2capSocket(int psm)
        candidates.add(SocketCandidate("createL2capSocket(0x${psm.toString(16)})") {
            invokeDeviceMethod(device, "createL2capSocket", psm)
        })

        // 3. Public BluetoothSocketSettings API (API 37+)
        candidates.add(SocketCandidate("BluetoothSocketSettings(Secure)") {
            createViaPublicSocketSettings(device, psm, auth = true, encrypt = true)
        })

        // 4. CAPod insecure hidden API createInsecureL2capSocket(int psm)
        candidates.add(SocketCandidate("createInsecureL2capSocket(0x${psm.toString(16)})") {
            invokeDeviceMethod(device, "createInsecureL2capSocket", psm)
        })

        // 5. LibrePods insecure BluetoothSocket constructors fallback
        val insecureSpecs = buildConstructorSpecs(adapter, device, psm, auth = false, encrypt = false)
        insecureSpecs.forEach { (label, args) ->
            candidates.add(SocketCandidate("LibrePods-Insecure[$label]") { invokeConstructor(args) })
        }

        return candidates
    }

    private fun buildConstructorSpecs(
        adapter: BluetoothAdapter?,
        device: BluetoothDevice,
        psm: Int,
        auth: Boolean,
        encrypt: Boolean
    ): List<Pair<String, Array<Any>>> = buildList {
        if (adapter != null) {
            // Android 16 QPR3 signature used in LibrePods
            add("A16QPR3" to arrayOf(adapter, device, TYPE_L2CAP, auth, encrypt, psm, APPLE_AAP_UUID))
        }
        add("dev-type-auth-enc-psm-uuid" to arrayOf(device, TYPE_L2CAP, auth, encrypt, psm, APPLE_AAP_UUID))
        add("dev-type-fd-auth-enc-psm-uuid" to arrayOf(device, TYPE_L2CAP, -1, auth, encrypt, psm, APPLE_AAP_UUID))
        add("type-fd-auth-enc-dev-psm-uuid" to arrayOf(TYPE_L2CAP, -1, auth, encrypt, device, psm, APPLE_AAP_UUID))
        add("type-auth-enc-dev-psm-uuid" to arrayOf(TYPE_L2CAP, auth, encrypt, device, psm, APPLE_AAP_UUID))
    }

    private fun invokeConstructor(params: Array<Any>): BluetoothSocket {
        val paramTypes = params.map { it::class.javaPrimitiveType ?: it::class.java }.toTypedArray()
        return try {
            val constructor = BluetoothSocket::class.java.getDeclaredConstructor(*paramTypes)
            constructor.isAccessible = true
            constructor.newInstance(*params) as BluetoothSocket
        } catch (e: InvocationTargetException) {
            throw e.cause ?: IOException("BluetoothSocket ctor failed", e)
        }
    }

    private fun invokeDeviceMethod(device: BluetoothDevice, name: String, psm: Int): BluetoothSocket {
        return try {
            val method = BluetoothDevice::class.java.getDeclaredMethod(name, Int::class.javaPrimitiveType)
            method.isAccessible = true
            method.invoke(device, psm) as? BluetoothSocket
                ?: throw IOException("$name returned null")
        } catch (e: InvocationTargetException) {
            throw e.cause ?: IOException("$name failed", e)
        }
    }

    private fun createViaPublicSocketSettings(
        device: BluetoothDevice,
        psm: Int,
        auth: Boolean,
        encrypt: Boolean
    ): BluetoothSocket {
        return try {
            val settingsClass = Class.forName("android.bluetooth.BluetoothSocketSettings")
            val builderClass = Class.forName("android.bluetooth.BluetoothSocketSettings\$Builder")
            val builder = builderClass.getDeclaredConstructor().newInstance()
            builderClass.getMethod("setSocketType", Int::class.javaPrimitiveType).invoke(builder, TYPE_L2CAP)
            builderClass.getMethod("setL2capPsm", Int::class.javaPrimitiveType).invoke(builder, psm)
            builderClass.getMethod("setAuthenticationRequired", Boolean::class.javaPrimitiveType).invoke(builder, auth)
            builderClass.getMethod("setEncryptionRequired", Boolean::class.javaPrimitiveType).invoke(builder, encrypt)
            val settings = builderClass.getMethod("build").invoke(builder)
            val createMethod = BluetoothDevice::class.java.getMethod("createUsingSocketSettings", settingsClass)
            createMethod.invoke(device, settings) as? BluetoothSocket
                ?: throw IOException("createUsingSocketSettings returned null")
        } catch (e: InvocationTargetException) {
            throw e.cause ?: IOException("BluetoothSocketSettings failed", e)
        }
    }
}
