package com.airbattery.app.bluetooth

import com.airbattery.app.model.AirPodsModel
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.CaseBattery
import com.airbattery.app.model.PodBattery

/**
 * Decodes Apple Continuity Proximity Pairing BLE manufacturer data (company ID 0x004C).
 *
 * Byte layout (27 bytes):
 *  - [0]   : Message type (0x07 = Proximity Pairing)
 *  - [1]   : Remaining payload length (0x19 = 25 bytes)
 *  - [2]   : Prefix / device subtype (typically 0x01)
 *  - [3..4]: Model ID (big-endian uint16, e.g., 0x0E20 = AirPods Pro Gen 1)
 *  - [5]   : Upper nibble bit 1 == 0 means left/right fields are flipped;
 *            lower nibble holds in-ear flags (0x02 / 0x08 depending on flip)
 *  - [6]   : Left & Right battery nibbles (0..10 -> 0..100%, 0x0F -> disconnected)
 *  - [7]   : Upper nibble holds charging flags (L/R/Case); lower nibble is case battery
 *  - [8]   : Lid state flags (bit 3 == 0 -> lid open)
 *  - [9..26]: Color, suffix & encrypted pairing payload
 */
object AirPodsPacketParser {
    const val APPLE_MANUFACTURER_ID: Int = 0x004C
    const val PROXIMITY_PAIRING_TYPE: Int = 0x07
    const val PROXIMITY_PAIRING_LENGTH: Int = 0x19
    const val EXPECTED_PACKET_LENGTH: Int = 27

    fun parse(
        manufacturerData: ByteArray,
        rssi: Int,
        bleAddress: String? = null,
        timestampMs: Long = System.currentTimeMillis()
    ): AirPodsStatus? {
        if (manufacturerData.size != EXPECTED_PACKET_LENGTH) return null

        val typeByte = manufacturerData[0].toInt() and 0xFF
        val lengthByte = manufacturerData[1].toInt() and 0xFF
        if (typeByte != PROXIMITY_PAIRING_TYPE || lengthByte != PROXIMITY_PAIRING_LENGTH) {
            return null
        }

        val rawModelId = ((manufacturerData[3].toInt() and 0xFF) shl 8) or
            (manufacturerData[4].toInt() and 0xFF)
        val model = AirPodsModel.fromModelId(rawModelId)

        val b5 = manufacturerData[5].toInt() and 0xFF
        val isFlipped = ((b5 ushr 4) and 0x02) == 0
        val inEarNibble = b5 and 0x0F
        val inEarLeft = (inEarNibble and (if (isFlipped) 0x08 else 0x02)) != 0
        val inEarRight = (inEarNibble and (if (isFlipped) 0x02 else 0x08)) != 0

        val b6 = manufacturerData[6].toInt() and 0xFF
        val upper6 = (b6 ushr 4) and 0x0F
        val lower6 = b6 and 0x0F
        val leftRaw = if (isFlipped) upper6 else lower6
        val rightRaw = if (isFlipped) lower6 else upper6

        val b7 = manufacturerData[7].toInt() and 0xFF
        val chargeNibble = (b7 ushr 4) and 0x0F
        val chargeLeft = (chargeNibble and (if (isFlipped) 0x02 else 0x01)) != 0
        val chargeRight = (chargeNibble and (if (isFlipped) 0x01 else 0x02)) != 0
        val chargeCase = (chargeNibble and 0x04) != 0
        val caseRaw = b7 and 0x0F

        val b8 = manufacturerData[8].toInt() and 0xFF
        val isLidOpen = (b8 and 0x08) == 0

        return AirPodsStatus(
            model = model,
            rawModelId = rawModelId,
            left = PodBattery(
                levelPercent = rawToPercent(leftRaw),
                isCharging = chargeLeft,
                isInEar = inEarLeft
            ),
            right = PodBattery(
                levelPercent = rawToPercent(rightRaw),
                isCharging = chargeRight,
                isInEar = inEarRight
            ),
            caseBattery = CaseBattery(
                levelPercent = rawToPercent(caseRaw),
                isCharging = chargeCase,
                isCached = false
            ),
            isFlipped = isFlipped,
            isLidOpen = isLidOpen,
            rssi = rssi,
            bleAddress = bleAddress,
            timestampMs = timestampMs,
            rawHex = toHexString(manufacturerData)
        )
    }

    fun rawToPercent(raw: Int): Int? = if (raw in 0..10) raw * 10 else null

    fun toHexString(data: ByteArray): String {
        val hexChars = "0123456789ABCDEF"
        val out = StringBuilder(data.size * 2)
        for (byte in data) {
            val v = byte.toInt() and 0xFF
            out.append(hexChars[v ushr 4])
            out.append(hexChars[v and 0x0F])
        }
        return out.toString()
    }
}
