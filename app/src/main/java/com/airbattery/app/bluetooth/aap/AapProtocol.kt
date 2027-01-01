package com.airbattery.app.bluetooth.aap

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

enum class AapAncMode(val wireValue: Int, val label: String) {
    OFF(0x01, "Tắt"),
    ANC(0x02, "Chống ồn"),
    TRANSPARENCY(0x03, "Xuyên âm"),
    ADAPTIVE(0x04, "Thích ứng");

    companion object {
        fun fromWire(value: Int): AapAncMode? = entries.firstOrNull { it.wireValue == value }
    }
}

enum class AapPodPlacement {
    IN_EAR,
    NOT_IN_EAR,
    IN_CASE,
    DISCONNECTED;

    companion object {
        fun fromWire(value: Int): AapPodPlacement = when (value) {
            0x00 -> IN_EAR
            0x01 -> NOT_IN_EAR
            0x02 -> IN_CASE
            else -> DISCONNECTED
        }
    }
}

enum class AapConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

data class AapBatteryReading(
    val levelPercent: Int,
    val isCharging: Boolean,
    val isDisconnected: Boolean
)

data class AapSessionSnapshot(
    val connectionState: AapConnectionState = AapConnectionState.DISCONNECTED,
    val strategy: String? = null,
    val leftBattery: AapBatteryReading? = null,
    val rightBattery: AapBatteryReading? = null,
    val caseBattery: AapBatteryReading? = null,
    val caseCached: Boolean = false,
    val singleBattery: AapBatteryReading? = null,
    val primaryPodLeft: Boolean = true,
    val leftPlacement: AapPodPlacement = AapPodPlacement.DISCONNECTED,
    val rightPlacement: AapPodPlacement = AapPodPlacement.DISCONNECTED,
    val ancMode: AapAncMode? = null,
    val packetsReceived: Int = 0,
    val lastPacketHex: String? = null,
    val lastError: String? = null,
    val attemptSummary: String? = null,
    val lastUpdatedMs: Long = 0L
) {
    val hasAnyBattery: Boolean
        get() = leftBattery != null || rightBattery != null || caseBattery != null || singleBattery != null
}

sealed interface AapDecodedPacket {
    data class ConnectResponse(val status: Int) : AapDecodedPacket
    data class Disconnect(val status: Int) : AapDecodedPacket
    data class BatteryInfo(
        val left: AapBatteryReading?,
        val right: AapBatteryReading?,
        val caseBattery: AapBatteryReading?,
        val single: AapBatteryReading?
    ) : AapDecodedPacket
    data class BudRole(val primaryPodLeft: Boolean) : AapDecodedPacket
    data class EarDetection(
        val primaryPlacement: AapPodPlacement,
        val secondaryPlacement: AapPodPlacement
    ) : AapDecodedPacket
    data class AncModeChanged(val mode: AapAncMode) : AapDecodedPacket
    data class Other(val packetType: Int, val commandType: Int?) : AapDecodedPacket
}

/**
 * Pure-Kotlin Apple Accessory Protocol (AAP / AACP) framing, encoders, and decoders
 * over BR/EDR L2CAP PSM 0x1001.
 * Wire format matches CAPod / MagicPodsCore / LibrePods captures for AirPods Pro 1/2/3.
 */
object AapProtocol {
    const val AAP_PSM: Int = 0x1001

    const val PACKET_TYPE_CONNECT: Int = 0x0000
    const val PACKET_TYPE_CONNECT_RESPONSE: Int = 0x0001
    const val PACKET_TYPE_DISCONNECT: Int = 0x0002
    const val PACKET_TYPE_DISCONNECT_RESPONSE: Int = 0x0003
    const val PACKET_TYPE_MESSAGE: Int = 0x0004

    const val CMD_BATTERY_INFO: Int = 0x0004
    const val CMD_EAR_DETECTION: Int = 0x0006
    const val CMD_BUD_ROLE: Int = 0x0008
    const val CMD_CONTROL: Int = 0x0009
    const val CMD_SET_NOTIFICATION_FILTER: Int = 0x000F
    const val CMD_SOURCE_FEATURE_CAPABILITIES: Int = 0x004D

    const val CONTROL_LISTEN_MODE: Int = 0x0D

    private const val BATTERY_TYPE_SINGLE = 0x01
    private const val BATTERY_TYPE_RIGHT = 0x02
    private const val BATTERY_TYPE_LEFT = 0x04
    private const val BATTERY_TYPE_CASE = 0x08

    private const val CHARGE_STATE_CHARGING = 0x01
    private const val CHARGE_STATE_DISCONNECTED = 0x04
    private const val CHARGE_STATE_CHARGING_OPTIMIZED = 0x05

    fun encodeHandshake(): ByteArray = byteArrayOf(
        0x00, 0x00, 0x04, 0x00,
        0x01, 0x00, 0x02, 0x00,
        0x00, 0x00, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x00
    )

    fun encodeNotificationEnable1(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x0F, 0x00,
        0xFF.toByte(), 0xFF.toByte(), 0xEF.toByte(), 0xFF.toByte()
    )

    fun encodeNotificationEnable2(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x0F, 0x00,
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
    )

    fun encodeInitExt(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x4D, 0x00, 0xD7.toByte(), 0x00,
        0x00, 0x00, 0x00, 0x00,
        0x00, 0x00
    )

    fun encodeSetAncMode(mode: AapAncMode): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x09, 0x00,
        CONTROL_LISTEN_MODE.toByte(),
        mode.wireValue.toByte(),
        0x00, 0x00, 0x00
    )

    fun toHex(data: ByteArray, length: Int = data.size): String {
        val hexChars = "0123456789ABCDEF"
        val end = length.coerceAtMost(data.size)
        val out = StringBuilder(end * 2)
        for (i in 0 until end) {
            val v = data[i].toInt() and 0xFF
            out.append(hexChars[v ushr 4])
            out.append(hexChars[v and 0x0F])
        }
        return out.toString()
    }
}

object AapPacketDecoder {
    fun decode(raw: ByteArray): AapDecodedPacket? {
        if (raw.size < 4) return null
        val packetType = readLe16(raw, 0)
        return when (packetType) {
            AapProtocol.PACKET_TYPE_CONNECT_RESPONSE -> {
                if (raw.size < 6) return null
                AapDecodedPacket.ConnectResponse(status = readLe16(raw, 4))
            }

            AapProtocol.PACKET_TYPE_DISCONNECT -> {
                if (raw.size < 6) return null
                AapDecodedPacket.Disconnect(status = readLe16(raw, 4))
            }

            AapProtocol.PACKET_TYPE_MESSAGE -> decodeMessage(raw)

            else -> AapDecodedPacket.Other(packetType = packetType, commandType = null)
        }
    }

    private fun decodeMessage(raw: ByteArray): AapDecodedPacket? {
        if (raw.size < 6) return null
        val cmd = readLe16(raw, 4)
        val payload = if (raw.size > 6) raw.copyOfRange(6, raw.size) else ByteArray(0)

        return when (cmd) {
            AapProtocol.CMD_BATTERY_INFO -> decodeBatteryInfo(payload)
            AapProtocol.CMD_BUD_ROLE -> decodeBudRole(payload)
            AapProtocol.CMD_EAR_DETECTION -> decodeEarDetection(payload)
            AapProtocol.CMD_CONTROL -> decodeControl(payload)
            else -> AapDecodedPacket.Other(AapProtocol.PACKET_TYPE_MESSAGE, cmd)
        }
    }

    private fun decodeBatteryInfo(payload: ByteArray): AapDecodedPacket.BatteryInfo {
        if (payload.isEmpty()) {
            return AapDecodedPacket.BatteryInfo(null, null, null, null)
        }

        val count = payload[0].toInt() and 0xFF
        var left: AapBatteryReading? = null
        var right: AapBatteryReading? = null
        var caseBattery: AapBatteryReading? = null
        var single: AapBatteryReading? = null

        var offset = 1
        for (i in 0 until count) {
            if (offset + 5 > payload.size) break
            val type = payload[offset].toInt() and 0xFF
            val percent = payload[offset + 2].toInt() and 0xFF
            val chargingState = payload[offset + 3].toInt() and 0xFF
            offset += 5

            // 127 (0x7F) = stale/fake after case close, 255 (0xFF) = disconnected
            if (percent > 100) continue

            val reading = AapBatteryReading(
                levelPercent = percent,
                isCharging = chargingState == 0x01 || chargingState == 0x05,
                isDisconnected = chargingState == 0x04
            )
            if (reading.isDisconnected) continue

            when (type) {
                0x01 -> single = reading
                0x02 -> right = reading
                0x04 -> left = reading
                0x08 -> caseBattery = reading
            }
        }

        return AapDecodedPacket.BatteryInfo(
            left = left,
            right = right,
            caseBattery = caseBattery,
            single = single
        )
    }

    private fun decodeBudRole(payload: ByteArray): AapDecodedPacket? {
        if (payload.size < 4) return null
        if ((payload[1].toInt() and 0xFF) != 0x00) return null
        val byte2 = payload[2].toInt() and 0xFF
        if (byte2 != 0x00 && byte2 != 0x01) return null

        val podId = payload[0].toInt() and 0xFF
        return when (podId) {
            0x01 -> AapDecodedPacket.BudRole(primaryPodLeft = true)
            0x02 -> AapDecodedPacket.BudRole(primaryPodLeft = false)
            else -> null
        }
    }

    private fun decodeEarDetection(payload: ByteArray): AapDecodedPacket? {
        if (payload.size < 2) return null
        return AapDecodedPacket.EarDetection(
            primaryPlacement = AapPodPlacement.fromWire(payload[0].toInt() and 0xFF),
            secondaryPlacement = AapPodPlacement.fromWire(payload[1].toInt() and 0xFF)
        )
    }

    private fun decodeControl(payload: ByteArray): AapDecodedPacket {
        if (payload.size >= 2 && (payload[0].toInt() and 0xFF) == AapProtocol.CONTROL_LISTEN_MODE) {
            val mode = AapAncMode.fromWire(payload[1].toInt() and 0xFF)
            if (mode != null) {
                return AapDecodedPacket.AncModeChanged(mode)
            }
        }
        return AapDecodedPacket.Other(AapProtocol.PACKET_TYPE_MESSAGE, AapProtocol.CMD_CONTROL)
    }

    private fun readLe16(data: ByteArray, offset: Int): Int {
        return (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
    }
}

/**
 * Pure stateful reducer mapping decoded AAP frames into an immutable [AapSessionSnapshot].
 */
class AapSessionStateReducer {
    private var snapshot = AapSessionSnapshot()
    private var lastPrimaryPlacement = AapPodPlacement.DISCONNECTED
    private var lastSecondaryPlacement = AapPodPlacement.DISCONNECTED

    fun current(): AapSessionSnapshot = snapshot

    fun markConnecting(strategy: String? = null): AapSessionSnapshot {
        snapshot = snapshot.copy(
            connectionState = AapConnectionState.CONNECTING,
            strategy = strategy ?: snapshot.strategy,
            lastError = null
        )
        return snapshot
    }

    fun markConnected(strategy: String, nowMs: Long = System.currentTimeMillis()): AapSessionSnapshot {
        snapshot = snapshot.copy(
            connectionState = AapConnectionState.CONNECTED,
            strategy = strategy,
            lastError = null,
            lastUpdatedMs = nowMs
        )
        return snapshot
    }

    fun markDisconnected(error: String? = null): AapSessionSnapshot {
        snapshot = snapshot.copy(
            connectionState = AapConnectionState.DISCONNECTED,
            lastError = error
        )
        return snapshot
    }

    fun applyRawFrame(raw: ByteArray, nowMs: Long = System.currentTimeMillis()): AapSessionSnapshot {
        val hex = AapProtocol.toHex(raw)
        val decoded = AapPacketDecoder.decode(raw)
        var next = snapshot.copy(
            packetsReceived = snapshot.packetsReceived + 1,
            lastPacketHex = hex,
            lastUpdatedMs = nowMs
        )

        when (decoded) {
            is AapDecodedPacket.BatteryInfo -> {
                val resolvedCase = decoded.caseBattery ?: next.caseBattery
                val caseCached = decoded.caseBattery == null && resolvedCase != null
                next = next.copy(
                    leftBattery = decoded.left ?: next.leftBattery,
                    rightBattery = decoded.right ?: next.rightBattery,
                    caseBattery = resolvedCase,
                    caseCached = caseCached,
                    singleBattery = decoded.single ?: next.singleBattery
                )
            }

            is AapDecodedPacket.BudRole -> {
                next = next.copy(
                    primaryPodLeft = decoded.primaryPodLeft,
                    leftPlacement = if (decoded.primaryPodLeft) lastPrimaryPlacement else lastSecondaryPlacement,
                    rightPlacement = if (decoded.primaryPodLeft) lastSecondaryPlacement else lastPrimaryPlacement
                )
            }

            is AapDecodedPacket.EarDetection -> {
                lastPrimaryPlacement = decoded.primaryPlacement
                lastSecondaryPlacement = decoded.secondaryPlacement
                next = next.copy(
                    leftPlacement = if (next.primaryPodLeft) lastPrimaryPlacement else lastSecondaryPlacement,
                    rightPlacement = if (next.primaryPodLeft) lastSecondaryPlacement else lastPrimaryPlacement
                )
            }

            is AapDecodedPacket.AncModeChanged -> {
                next = next.copy(ancMode = decoded.mode)
            }

            else -> Unit
        }

        snapshot = next
        return snapshot
    }

    fun updateOptimisticAnc(mode: AapAncMode): AapSessionSnapshot {
        snapshot = snapshot.copy(ancMode = mode)
        return snapshot
    }
}

/**
 * Pure JVM AAP stream runner operating on generic [InputStream]/[OutputStream]
 * so the complete protocol flow can be simulated end-to-end in unit tests.
 */
class AapStreamSession(
    private val input: InputStream,
    private val output: OutputStream,
    private val strategy: String,
    private val onSnapshot: (AapSessionSnapshot) -> Unit,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val reducer = AapSessionStateReducer()
    private val writeLock = Any()

    @Volatile
    private var running = false

    fun sendRaw(bytes: ByteArray): Boolean {
        return synchronized(writeLock) {
            try {
                output.write(bytes)
                output.flush()
                true
            } catch (_: IOException) {
                false
            }
        }
    }

    fun setAncMode(mode: AapAncMode): Boolean {
        val sent = sendRaw(AapProtocol.encodeSetAncMode(mode))
        if (sent) {
            onSnapshot(reducer.updateOptimisticAnc(mode))
        }
        return sent
    }

    fun stop() {
        running = false
    }

    fun runLoop() {
        running = true
        onSnapshot(reducer.markConnected(strategy, clockMs()))

        // 1. Handshake + Notification Enable packets (matches CAPod AapConnection)
        if (!sendRaw(AapProtocol.encodeHandshake())) {
            onSnapshot(reducer.markDisconnected("Không gửi được AAP Handshake."))
            return
        }
        sendRaw(AapProtocol.encodeNotificationEnable1())
        sendRaw(AapProtocol.encodeNotificationEnable2())

        val buffer = ByteArray(1024)
        var exitError: String? = null
        try {
            while (running) {
                val read = input.read(buffer)
                if (read <= 0) break

                val frame = buffer.copyOfRange(0, read)
                val decoded = AapPacketDecoder.decode(frame)
                val updated = reducer.applyRawFrame(frame, clockMs())
                onSnapshot(updated)

                if (decoded is AapDecodedPacket.ConnectResponse && decoded.status == 0) {
                    sendRaw(AapProtocol.encodeInitExt())
                }
                if (decoded is AapDecodedPacket.Disconnect) {
                    exitError = "Tai nghe đã ngắt kênh AAP (status=0x${decoded.status.toString(16)})."
                    break
                }
            }
        } catch (e: IOException) {
            if (running) {
                exitError = e.message ?: "Mất kết nối luồng L2CAP AAP."
            }
        } finally {
            running = false
            onSnapshot(reducer.markDisconnected(exitError))
        }
    }
}
