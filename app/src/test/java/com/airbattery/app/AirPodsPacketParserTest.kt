package com.airbattery.app

import com.airbattery.app.bluetooth.AirPodsPacketParser
import com.airbattery.app.model.AirPodsModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AirPodsPacketParserTest {

    private fun buildPacket(
        type: Int = 0x07,
        length: Int = 0x19,
        prefix: Int = 0x01,
        modelId: Int = 0x0E20,
        byte5: Int = 0x20,
        byte6: Int = 0x85,
        byte7: Int = 0x07,
        byte8: Int = 0x00
    ): ByteArray {
        val bytes = ByteArray(27)
        bytes[0] = type.toByte()
        bytes[1] = length.toByte()
        bytes[2] = prefix.toByte()
        bytes[3] = ((modelId ushr 8) and 0xFF).toByte()
        bytes[4] = (modelId and 0xFF).toByte()
        bytes[5] = byte5.toByte()
        bytes[6] = byte6.toByte()
        bytes[7] = byte7.toByte()
        bytes[8] = byte8.toByte()
        return bytes
    }

    @Test
    fun parseAirPodsPro1_notFlipped_readsLevelsChargingInEarAndLid() {
        // b5 = 0x22 -> upper nibble 0x2 (bit 1 set => isFlipped = false), lower nibble 0x2 (left in-ear)
        // b6 = 0x85 -> lower = 5 (left 50%), upper = 8 (right 80%)
        // b7 = 0x57 -> charge nibble 0x5 (0x01 left + 0x04 case), case raw = 7 (70%)
        // b8 = 0x00 -> bit 3 == 0 => lid open
        val packet = buildPacket(
            modelId = 0x0E20,
            byte5 = 0x22,
            byte6 = 0x85,
            byte7 = 0x57,
            byte8 = 0x00
        )

        val status = AirPodsPacketParser.parse(packet, rssi = -55, bleAddress = "AA:BB:CC:DD:EE:FF")
        assertNotNull(status)
        status!!

        assertEquals(AirPodsModel.AIRPODS_PRO_1, status.model)
        assertEquals(0x0E20, status.rawModelId)
        assertFalse(status.isFlipped)
        assertTrue(status.isLidOpen)
        assertEquals(50, status.left.levelPercent)
        assertTrue(status.left.isCharging)
        assertTrue(status.left.isInEar)
        assertEquals(80, status.right.levelPercent)
        assertFalse(status.right.isCharging)
        assertFalse(status.right.isInEar)
        assertEquals(70, status.caseBattery.levelPercent)
        assertTrue(status.caseBattery.isCharging)
        assertFalse(status.caseBattery.isCached)
        assertEquals(-55, status.rssi)
    }

    @Test
    fun parseAirPodsPro1_flipped_swapsLeftAndRightFields() {
        // b5 = 0x08 -> upper nibble 0x0 (bit 1 clear => isFlipped = true), lower nibble 0x8 (left in-ear when flipped)
        // b6 = 0x94 -> upper = 9 (left 90%), lower = 4 (right 40%)
        // b7 = 0x2A -> charge nibble 0x2 (left charging when flipped), case raw = 10 (100%)
        // b8 = 0x08 -> bit 3 set => lid closed
        val packet = buildPacket(
            modelId = 0x0E20,
            byte5 = 0x08,
            byte6 = 0x94,
            byte7 = 0x2A,
            byte8 = 0x08
        )

        val status = AirPodsPacketParser.parse(packet, rssi = -60)
        assertNotNull(status)
        status!!

        assertTrue(status.isFlipped)
        assertFalse(status.isLidOpen)
        assertEquals(90, status.left.levelPercent)
        assertTrue(status.left.isCharging)
        assertTrue(status.left.isInEar)
        assertEquals(40, status.right.levelPercent)
        assertFalse(status.right.isCharging)
        assertFalse(status.right.isInEar)
        assertEquals(100, status.caseBattery.levelPercent)
        assertFalse(status.caseBattery.isCharging)
    }

    @Test
    fun parseDisconnectedNibbles_returnsNullPercentages() {
        // b6 = 0xFF -> both pods disconnected; b7 = 0x0F -> case unavailable
        val packet = buildPacket(byte5 = 0x20, byte6 = 0xFF, byte7 = 0x0F)
        val status = AirPodsPacketParser.parse(packet, rssi = -62)
        assertNotNull(status)
        status!!

        assertNull(status.left.levelPercent)
        assertNull(status.right.levelPercent)
        assertNull(status.caseBattery.levelPercent)
    }

    @Test
    fun parseZeroBattery_returnsZeroPercent() {
        val packet = buildPacket(byte5 = 0x20, byte6 = 0x00, byte7 = 0x00)
        val status = AirPodsPacketParser.parse(packet, rssi = -50)
        assertNotNull(status)
        status!!

        assertEquals(0, status.left.levelPercent)
        assertEquals(0, status.right.levelPercent)
        assertEquals(0, status.caseBattery.levelPercent)
    }

    @Test
    fun parseRightInEarAndCharging_notFlipped() {
        // b5 = 0x28 -> not flipped, bit 0x08 => right in ear
        // b7 = 0x23 -> charge nibble 0x2 => right charging, case 30%
        val packet = buildPacket(byte5 = 0x28, byte6 = 0x67, byte7 = 0x23)
        val status = AirPodsPacketParser.parse(packet, rssi = -58)
        assertNotNull(status)
        status!!

        assertFalse(status.left.isInEar)
        assertTrue(status.right.isInEar)
        assertFalse(status.left.isCharging)
        assertTrue(status.right.isCharging)
        assertFalse(status.caseBattery.isCharging)
        assertEquals(30, status.caseBattery.levelPercent)
    }

    @Test
    fun parseSupportedModelIds_mapsAllModels() {
        val cases = listOf(
            0x0E20 to AirPodsModel.AIRPODS_PRO_1,
            0x0220 to AirPodsModel.AIRPODS_1,
            0x0F20 to AirPodsModel.AIRPODS_2,
            0x1320 to AirPodsModel.AIRPODS_3,
            0x1420 to AirPodsModel.AIRPODS_PRO_2_LIGHTNING,
            0x2420 to AirPodsModel.AIRPODS_PRO_2_USBC,
            0x1920 to AirPodsModel.AIRPODS_4,
            0x1B20 to AirPodsModel.AIRPODS_4_ANC,
            0x0A20 to AirPodsModel.AIRPODS_MAX,
            0x1F20 to AirPodsModel.AIRPODS_MAX_USBC,
            0x9999 to AirPodsModel.UNKNOWN
        )

        for ((id, expectedModel) in cases) {
            val status = AirPodsPacketParser.parse(buildPacket(modelId = id), rssi = -50)
            assertNotNull(status)
            assertEquals(expectedModel, status!!.model)
        }
    }

    @Test
    fun parseInvalidPackets_returnsNull() {
        assertNull(AirPodsPacketParser.parse(ByteArray(8), rssi = -50))
        assertNull(AirPodsPacketParser.parse(ByteArray(28), rssi = -50))
        assertNull(AirPodsPacketParser.parse(buildPacket(type = 0x06), rssi = -50))
        assertNull(AirPodsPacketParser.parse(buildPacket(length = 0x05), rssi = -50))
        assertNull(AirPodsPacketParser.parse(buildPacket(length = 0x20), rssi = -50))
        // Non-0x01 prefix with unknown model (garbage 0x07 identity-address frame) must be rejected
        assertNull(AirPodsPacketParser.parse(buildPacket(modelId = 0x0000, prefix = 0x07), rssi = -50))
    }

    @Test
    fun parseNon01Prefix_withValidKnownModelAndBattery_succeeds() {
        val status = AirPodsPacketParser.parse(
            buildPacket(modelId = 0x0E20, prefix = 0x02, byte5 = 0x20, byte6 = 0x86, byte7 = 0x07),
            rssi = -54
        )
        assertNotNull(status)
        status!!
        assertEquals(AirPodsModel.AIRPODS_PRO_1, status.model)
        assertEquals(60, status.left.levelPercent)
        assertEquals(80, status.right.levelPercent)
        assertEquals(70, status.caseBattery.levelPercent)
    }

    @Test
    fun extractAllAppleManufacturerData_extractsBothAdvAndScanRspBlocks() {
        // AD1: Nearby Info (0x10 0x03 0xAA 0xBB 0xCC) -> len = 1(adType) + 2(id) + 5(payload) = 8
        val ad1 = byteArrayOf(0x08, 0xFF.toByte(), 0x4C, 0x00, 0x10, 0x03, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        // AD2: AirPods Pro Gen 1 Proximity Pairing (27 bytes payload) -> len = 1 + 2 + 27 = 30
        val pp = buildPacket(modelId = 0x0E20, byte5 = 0x22, byte6 = 0x97, byte7 = 0x46, byte8 = 0x00)
        val ad2 = byteArrayOf(30, 0xFF.toByte(), 0x4C, 0x00) + pp

        val rawScanRecord = ad1 + ad2
        val blocks = AirPodsPacketParser.extractAllAppleManufacturerData(rawScanRecord)
        assertEquals(2, blocks.size)
        assertEquals(0x10, blocks[0][0].toInt() and 0xFF)
        assertEquals(0x07, blocks[1][0].toInt() and 0xFF)

        val parsed = AirPodsPacketParser.parse(blocks[1], rssi = -48)
        assertNotNull(parsed)
        parsed!!
        assertEquals(70, parsed.left.levelPercent)
        assertEquals(90, parsed.right.levelPercent)
        assertEquals(60, parsed.caseBattery.levelPercent)
    }

    @Test
    fun parseMultiTlv_nearbyInfoBeforeProximityPairing_succeeds() {
        val nearbyInfo = byteArrayOf(0x10, 0x05, 0x01, 0x02, 0x03, 0x04, 0x05)
        val pp = buildPacket(modelId = 0x0E20, byte5 = 0x22, byte6 = 0x97, byte7 = 0x46, byte8 = 0x00)
        val combined = nearbyInfo + pp

        val status = AirPodsPacketParser.parse(combined, rssi = -54)
        assertNotNull(status)
        status!!
        assertEquals(AirPodsModel.AIRPODS_PRO_1, status.model)
        assertEquals(70, status.left.levelPercent)
        assertEquals(90, status.right.levelPercent)
        assertEquals(60, status.caseBattery.levelPercent)
        assertTrue(status.caseBattery.isCharging)
    }

    @Test
    fun parseMultiTlv_trailingBytesAfterProximityPairing_succeeds() {
        val pp = buildPacket(modelId = 0x0E20, byte5 = 0x20, byte6 = 0x85, byte7 = 0x07, byte8 = 0x00)
        val trailing = byteArrayOf(0x10, 0x02, 0xAA.toByte(), 0xBB.toByte())
        val combined = pp + trailing

        val status = AirPodsPacketParser.parse(combined, rssi = -57)
        assertNotNull(status)
        status!!
        assertEquals(50, status.left.levelPercent)
        assertEquals(80, status.right.levelPercent)
        assertEquals(70, status.caseBattery.levelPercent)
    }

    @Test
    fun parseShorterProximityPairingVariant_succeeds() {
        // 0x07 0x13 (remaining length 19 => 21-byte TLV)
        val shortPacket = ByteArray(21)
        shortPacket[0] = 0x07
        shortPacket[1] = 0x13
        shortPacket[2] = 0x01
        shortPacket[3] = 0x0E
        shortPacket[4] = 0x20
        shortPacket[5] = 0x20
        shortPacket[6] = 0x86.toByte()
        shortPacket[7] = 0x05
        shortPacket[8] = 0x00

        val status = AirPodsPacketParser.parse(shortPacket, rssi = -59)
        assertNotNull(status)
        status!!
        assertEquals(AirPodsModel.AIRPODS_PRO_1, status.model)
        assertEquals(60, status.left.levelPercent)
        assertEquals(80, status.right.levelPercent)
        assertEquals(50, status.caseBattery.levelPercent)
    }

    @Test
    fun toHexString_formatsUnsignedBytesCorrectly() {
        val bytes = byteArrayOf(0x07, 0x19, 0xFF.toByte(), 0x80.toByte())
        assertEquals("0719FF80", AirPodsPacketParser.toHexString(bytes))
    }
}
