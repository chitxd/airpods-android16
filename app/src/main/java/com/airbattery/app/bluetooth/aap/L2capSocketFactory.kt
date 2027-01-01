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
 * Inspects the runtime device's [BluetoothSocket] constructors and [BluetoothDevice] methods
 * so only REAL, existing L2CAP socket strategies are attempted (no NoSuchMethodException noise).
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
        val existingCtors = BluetoothSocket::class.java.declaredConstructors.toList()

        fun addMatchingCtor(label: String, args: Array<Any>) {
            val paramTypes = args.map { it::class.javaPrimitiveType ?: it::class.java }.toTypedArray()
            val matched = existingCtors.firstOrNull { ctor ->
                ctor.parameterTypes.size == paramTypes.size &&
                    ctor.parameterTypes.indices.all { i -> ctor.parameterTypes[i] == paramTypes[i] }
            } ?: return
            candidates.add(SocketCandidate(label) {
                try {
                    matched.isAccessible = true
                    matched.newInstance(*args) as BluetoothSocket
                } catch (e: InvocationTargetException) {
                    throw e.cause ?: IOException("BluetoothSocket ctor failed", e)
                }
            })
        }

        // 1. LibrePods secure BluetoothSocket constructors (only those present on this ROM)
        buildConstructorSpecs(adapter, device, psm, auth = true, encrypt = true).forEach { (label, args) ->
            addMatchingCtor("LibrePods-Secure[$label]", args)
        }

        // 2. Secure hidden API createL2capSocket(int psm)
        if (hasDeviceMethod("createL2capSocket")) {
            candidates.add(SocketCandidate("createL2capSocket(0x${psm.toString(16)})") {
                invokeDeviceMethod(device, "createL2capSocket", psm)
            })
        }

        // 3. Public BluetoothSocketSettings API (Android 17 / API 37+ only; throws invalid socketType on API 36)
        if (Build.VERSION.SDK_INT >= 37) {
            candidates.add(SocketCandidate("BluetoothSocketSettings(Secure)") {
                createViaPublicSocketSettings(device, psm, auth = true, encrypt = true)
            })
        }

        // 4. CAPod insecure hidden API createInsecureL2capSocket(int psm)
        if (hasDeviceMethod("createInsecureL2capSocket")) {
            candidates.add(SocketCandidate("createInsecureL2capSocket(0x${psm.toString(16)})") {
                invokeDeviceMethod(device, "createInsecureL2capSocket", psm)
            })
        }

        // 5. LibrePods insecure BluetoothSocket constructors (only those present on this ROM)
        buildConstructorSpecs(adapter, device, psm, auth = false, encrypt = false).forEach { (label, args) ->
            addMatchingCtor("LibrePods-Insecure[$label]", args)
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
            add("A16QPR3" to arrayOf(adapter, device, TYPE_L2CAP, auth, encrypt, psm, APPLE_AAP_UUID))
        }
        add("dev-type-auth-enc-psm-uuid" to arrayOf(device, TYPE_L2CAP, auth, encrypt, psm, APPLE_AAP_UUID))
        add("dev-type-fd-auth-enc-psm-uuid" to arrayOf(device, TYPE_L2CAP, -1, auth, encrypt, psm, APPLE_AAP_UUID))
        add("type-fd-auth-enc-dev-psm-uuid" to arrayOf(TYPE_L2CAP, -1, auth, encrypt, device, psm, APPLE_AAP_UUID))
        add("type-auth-enc-dev-psm-uuid" to arrayOf(TYPE_L2CAP, auth, encrypt, device, psm, APPLE_AAP_UUID))
    }

    private fun hasDeviceMethod(name: String): Boolean {
        return runCatching {
            BluetoothDevice::class.java.getDeclaredMethod(name, Int::class.javaPrimitiveType)
            true
        }.getOrDefault(false)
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
