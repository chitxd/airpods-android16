package com.airbattery.app

import com.airbattery.app.bluetooth.AirPodsPacketParser
import com.airbattery.app.model.LidState
import com.airbattery.app.model.MicSide
import com.airbattery.app.ui.LidPopupTrigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapodProtocolAccuracyTest {

    private fun buildPacket(
        byte5: Int,
        byte6: Int = 0x85,
        byte7: Int = 0x07,
        byte8: Int = 0x00
    ): ByteArray {
        val bytes = ByteArray(27)
        bytes[0] = 0x07
        bytes[1] = 0x19
        bytes[2] = 0x01
        bytes[3] = 0x0E
        bytes[4] = 0x20
        bytes[5] = byte5.toByte()
        bytes[6] = byte6.toByte()
        bytes[7] = byte7.toByte()
        bytes[8] = byte8.toByte()
        return bytes
    }

    @Test
    fun bit4OnlyFrame_reportsUnknownLidStateAndSuppressesPhantomOpen() {
        // b5 = 0x30 -> primary left (0x20) + one pod in case (0x10), this pod NOT in case (0x40=0), both NOT in case (0x04=0)
        // b8 = 0x00 -> raw lid bit claims open, which CAPod proved is stale/phantom on AirPods Pro 1
        val status = AirPodsPacketParser.parse(buildPacket(byte5 = 0x30, byte8 = 0x00), rssi = -52)
        assertNotNull(status)
        status!!
        assertEquals(LidState.UNKNOWN, status.lidState)
        assertFalse(status.isLidOpen)
    }

    @Test
    fun thisPodInCaseFrame_trustsLidOpenAndClosedAndFlipsInEarAndMic() {
        // b5 = 0x62 -> thisPodInCase (0x40) + primaryLeft (0x20) + bit 0x02
        // Because isThisPodInCase=true, earFlipped = false xor true = true -> bit 0x02 maps to RIGHT in ear!
        // Mic side: isPrimaryLeft (true) xor isThisPodInCase (true) = false -> RIGHT mic!
        val openStatus = AirPodsPacketParser.parse(buildPacket(byte5 = 0x62, byte8 = 0x00), rssi = -50)!!
        assertEquals(LidState.OPEN, openStatus.lidState)
        assertTrue(openStatus.isLidOpen)
        assertFalse(openStatus.left.isInEar)
        assertTrue(openStatus.right.isInEar)
        assertEquals(MicSide.RIGHT, openStatus.activeMicSide)

        val closedStatus = AirPodsPacketParser.parse(buildPacket(byte5 = 0x62, byte8 = 0x08), rssi = -50)!!
        assertEquals(LidState.CLOSED, closedStatus.lidState)
        assertFalse(closedStatus.isLidOpen)
    }

    @Test
    fun bothPodsInCaseFrame_trustsLidByte() {
        // b5 = 0x24 -> primaryLeft (0x20) + areBothPodsInCase (0x04)
        val open = AirPodsPacketParser.parse(buildPacket(byte5 = 0x24, byte8 = 0x00), rssi = -48)!!
        assertEquals(LidState.OPEN, open.lidState)
        assertTrue(open.isLidOpen)
        assertEquals(MicSide.LEFT, open.activeMicSide)

        val closed = AirPodsPacketParser.parse(buildPacket(byte5 = 0x24, byte8 = 0x08), rssi = -48)!!
        assertEquals(LidState.CLOSED, closed.lidState)
        assertFalse(closed.isLidOpen)
    }

    @Test
    fun lidPopupTrigger_ignoresUnknownFramesWithoutResettingState() {
        val trigger = LidPopupTrigger(cooldownMs = 5_000L)
        assertFalse(trigger.shouldShowPopup(LidState.CLOSED, isClassicConnected = true, nowMs = 1_000L))
        // Phantom UNKNOWN frame must not trigger popup
        assertFalse(trigger.shouldShowPopup(LidState.UNKNOWN, isClassicConnected = true, nowMs = 2_000L))
        // True OPEN triggers once
        assertTrue(trigger.shouldShowPopup(LidState.OPEN, isClassicConnected = true, nowMs = 3_000L))
        // UNKNOWN frame after OPEN must not reset lastLidOpen to false (no double popup when real OPEN resumes)
        assertFalse(trigger.shouldShowPopup(LidState.UNKNOWN, isClassicConnected = true, nowMs = 10_000L))
        assertFalse(trigger.shouldShowPopup(LidState.OPEN, isClassicConnected = true, nowMs = 11_000L))
    }
}
