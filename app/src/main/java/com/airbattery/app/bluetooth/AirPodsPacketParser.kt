package com.airbattery.app.bluetooth

import com.airbattery.app.model.AirPodsModel
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.CaseBattery
import com.airbattery.app.model.LidState
import com.airbattery.app.model.MicSide
import com.airbattery.app.model.PodBattery

/**
 * Decodes Apple Continuity Proximity Pairing BLE manufacturer data (company ID 0x004C).
 * Supports both standalone 27-byte packets and multi-TLV Continuity packets where
 * another TLV (e.g. Nearby Info 0x10) precedes or follows the 0x07 Proximity Pairing block.
 *
 * Proximity Pairing TLV layout:
 *  - [0]   : Message type (0x07 = Proximity Pairing)
 *  - [1]   : Remaining payload length (typically 0x19 = 25 bytes, or shorter variants >= 9)
 *  - [2]   : Prefix / device subtype (typically 0x01)
 *  - [3..4]: Model ID (big-endian uint16, e.g., 0x0E20 = AirPods Pro Gen 1)
 *  - [5]   : Upper nibble bit 1 == 0 means left/right fields are flipped;
 *            lower nibble holds in-ear flags (0x02 / 0x08 depending on flip)
 *  - [6]   : Left & Right battery nibbles (0..10 -> 0..100%, 0x0F -> disconnected)
 *  - [7]   : Upper nibble holds charging flags (L/R/Case); lower nibble is case battery
 *  - [8]   : Lid state flags (bit 3 == 0 -> lid open)
 *  - [9..] : Color, suffix & encrypted pairing payload
 */
object AirPodsPacketParser {
    const val APPLE_MANUFACTURER_ID: Int = 0x004C
    const val PROXIMITY_PAIRING_TYPE: Int = 0x07
    const val PROXIMITY_PAIRING_LENGTH: Int = 0x19
    const val EXPECTED_PACKET_LENGTH: Int = 27
    private const val MIN_SLICE_LENGTH: Int = 9

    /**
     * Walks raw BLE AD structures ([len, adType, ...data]) from ScanRecord.bytes
     * and extracts EVERY Apple (0x004C, little-endian bytes 0x4C 0x00) Manufacturer
     * Specific Data block so ADV_IND and SCAN_RSP blocks never overwrite each other.
     */
    fun extractAllAppleManufacturerData(rawScanRecordBytes: ByteArray?): List<ByteArray> {
        if (rawScanRecordBytes == null || rawScanRecordBytes.size < 4) return emptyList()
        val results = mutableListOf<ByteArray>()
        var offset = 0
        while (offset < rawScanRecordBytes.size) {
            val len = rawScanRecordBytes[offset].toInt() and 0xFF
            if (len == 0) break
            val end = offset + 1 + len
            if (end > rawScanRecordBytes.size) break

            val adType = rawScanRecordBytes[offset + 1].toInt() and 0xFF
            // AD Type 0xFF = Manufacturer Specific Data; Apple ID little-endian = 0x4C 0x00
            if (adType == 0xFF && len >= 3) {
                val idLo = rawScanRecordBytes[offset + 2].toInt() and 0xFF
                val idHi = rawScanRecordBytes[offset + 3].toInt() and 0xFF
                if (idLo == 0x4C && idHi == 0x00) {
                    val payloadStart = offset + 4
                    if (payloadStart < end) {
                        results.add(rawScanRecordBytes.copyOfRange(payloadStart, end))
                    }
                }
            }
            offset = end
        }
        return results
    }

    /**
     * Walks Apple Continuity TLV records to extract the Proximity Pairing (0x07) slice.
     * Falls back to scanning for a consecutive (0x07, 0x19) header if TLV framing is non-standard.
     */
    fun extractProximityPairingPayload(manufacturerData: ByteArray): ByteArray? {
        if (manufacturerData.size < MIN_SLICE_LENGTH) return null

        // 1. Strict TLV walk
        var offset = 0
        while (offset + 2 <= manufacturerData.size) {
            val type = manufacturerData[offset].toInt() and 0xFF
            val len = manufacturerData[offset + 1].toInt() and 0xFF
            if (len <= 0) break

            val totalTlvSize = 2 + len
            if (offset + totalTlvSize > manufacturerData.size) break

            if (type == PROXIMITY_PAIRING_TYPE && totalTlvSize >= MIN_SLICE_LENGTH) {
                return manufacturerData.copyOfRange(offset, offset + totalTlvSize)
            }
            offset += totalTlvSize
        }

        // 2. Fallback signature scan for (0x07, 0x19) anywhere in the payload
        for (idx in 0..(manufacturerData.size - MIN_SLICE_LENGTH)) {
            val type = manufacturerData[idx].toInt() and 0xFF
            val len = manufacturerData[idx + 1].toInt() and 0xFF
            if (type == PROXIMITY_PAIRING_TYPE && len == PROXIMITY_PAIRING_LENGTH) {
                val end = (idx + 2 + len).coerceAtMost(manufacturerData.size)
                if (end - idx >= MIN_SLICE_LENGTH) {
                    return manufacturerData.copyOfRange(idx, end)
                }
            }
        }

        return null
    }

    fun parse(
        manufacturerData: ByteArray,
        rssi: Int,
        bleAddress: String? = null,
        timestampMs: Long = System.currentTimeMillis()
    ): AirPodsStatus? {
        val slice = extractProximityPairingPayload(manufacturerData) ?: return null
        if (slice.size < MIN_SLICE_LENGTH) return null

        val rawModelId = ((slice[3].toInt() and 0xFF) shl 8) or
            (slice[4].toInt() and 0xFF)
        val model = AirPodsModel.fromModelId(rawModelId)

        // Guard against garbage non-0x01 0x07 identity-address frames (CAPod #603),
        // while still allowing non-0x01 variants if the model ID is recognized and battery nibbles are valid.
        val prefix = slice[2].toInt() and 0xFF
        val b6Check = slice[6].toInt() and 0xFF
        val b7Check = slice[7].toInt() and 0xFF
        val hasValidBatteryNibble = ((b6Check ushr 4) and 0x0F) in 0..10 ||
            (b6Check and 0x0F) in 0..10 ||
            (b7Check and 0x0F) in 0..10
        if (prefix != 0x01 && (model == AirPodsModel.UNKNOWN || !hasValidBatteryNibble)) {
            return null
        }

        val b5 = slice[5].toInt() and 0xFF
        val isThisPodInCase = (b5 and 0x40) != 0
        val isPrimaryLeft = (b5 and 0x20) != 0
        val isFlipped = !isPrimaryLeft
        val isOnePodInCase = (b5 and 0x10) != 0
        val areBothPodsInCase = (b5 and 0x04) != 0

        // CAPod DualApplePods.kt in-ear XOR fix: when the broadcasting pod is inside the case,
        // the in-ear bit positions are flipped again relative to primaryPod.
        val earFlipped = isFlipped xor isThisPodInCase
        val inEarLeft = (b5 and (if (earFlipped) 0x08 else 0x02)) != 0
        val inEarRight = (b5 and (if (earFlipped) 0x02 else 0x08)) != 0

        val b6 = slice[6].toInt() and 0xFF
        val upper6 = (b6 ushr 4) and 0x0F
        val lower6 = b6 and 0x0F
        val leftRaw = if (isFlipped) upper6 else lower6
        val rightRaw = if (isFlipped) lower6 else upper6

        val isLeftMic = isPrimaryLeft xor isThisPodInCase
        val activeMicSide = when {
            leftRaw !in 0..10 && rightRaw !in 0..10 -> MicSide.NONE
            isLeftMic && leftRaw in 0..10 -> MicSide.LEFT
            !isLeftMic && rightRaw in 0..10 -> MicSide.RIGHT
            else -> MicSide.NONE
        }

        val b7 = slice[7].toInt() and 0xFF
        val chargeNibble = (b7 ushr 4) and 0x0F
        val chargeLeft = (chargeNibble and (if (isFlipped) 0x02 else 0x01)) != 0
        val chargeRight = (chargeNibble and (if (isFlipped) 0x01 else 0x02)) != 0
        val chargeCase = (chargeNibble and 0x04) != 0
        val caseRaw = b7 and 0x0F

        val b8 = slice[8].toInt() and 0xFF
        val rawLidOpen = (b8 and 0x08) == 0

        // CAPod phantom lid-open fix: bit 4 alone means the out-of-case pod is broadcasting
        // a stale lid byte; only trust lid byte when broadcasting pod is in case (bit 6) or both are (bit 2).
        val hasCaseContext = isThisPodInCase || isOnePodInCase || areBothPodsInCase
        val lidReadingReliable = isThisPodInCase || areBothPodsInCase
        val lidState = when {
            !hasCaseContext -> LidState.NOT_IN_CASE
            !lidReadingReliable -> LidState.UNKNOWN
            rawLidOpen -> LidState.OPEN
            else -> LidState.CLOSED
        }
        val isLidOpen = when (lidState) {
            LidState.OPEN -> true
            LidState.CLOSED, LidState.UNKNOWN -> false
            LidState.NOT_IN_CASE -> rawLidOpen && caseRaw in 0..10
        }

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
            rawHex = toHexString(manufacturerData),
            lidState = lidState,
            activeMicSide = activeMicSide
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
