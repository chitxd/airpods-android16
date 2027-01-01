package com.airbattery.app

import com.airbattery.app.bluetooth.aap.AapBatteryReading
import com.airbattery.app.bluetooth.aap.AapConnectionState
import com.airbattery.app.bluetooth.aap.AapPodPlacement
import com.airbattery.app.bluetooth.aap.AapSessionSnapshot
import com.airbattery.app.bluetooth.aap.AirPodsStatusMerger
import com.airbattery.app.model.AirPodsModel
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.BatterySource
import com.airbattery.app.model.CaseBattery
import com.airbattery.app.model.PodBattery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryMergeSimulationTest {

    @Test
    fun aapAlone_providesExactOnePercentBatteryWithoutAnyBlePacket() {
        // Exact user scenario: Classic BT connected, BLE has 0 AirPods packets (only distant iPhones)
        val aap = AapSessionSnapshot(
            connectionState = AapConnectionState.CONNECTED,
            leftBattery = AapBatteryReading(levelPercent = 83, isCharging = false, isDisconnected = false),
            rightBattery = AapBatteryReading(levelPercent = 79, isCharging = false, isDisconnected = false),
            caseBattery = AapBatteryReading(levelPercent = 62, isCharging = true, isDisconnected = false),
            caseCached = false,
            leftPlacement = AapPodPlacement.IN_EAR,
            rightPlacement = AapPodPlacement.IN_EAR,
            lastUpdatedMs = 10_000L
        )

        val merged = AirPodsStatusMerger.merge(
            aapSnapshot = aap,
            bleStatus = null,
            connectedAddress = "08:25:73:16:98:74"
        )
        assertNotNull(merged)
        merged!!

        assertEquals(BatterySource.AAP_L2CAP, merged.batterySource)
        assertEquals(83, merged.left.levelPercent)
        assertEquals(79, merged.right.levelPercent)
        assertEquals(62, merged.caseBattery.levelPercent)
        assertTrue(merged.caseBattery.isCharging)
        assertTrue(merged.left.isInEar)
        assertTrue(merged.right.isInEar)
        assertEquals("08:25:73:16:98:74", merged.bleAddress)
    }

    @Test
    fun bleFallback_usedWhenAapHasNoBatteryData() {
        val ble = AirPodsStatus(
            model = AirPodsModel.AIRPODS_PRO_1,
            rawModelId = 0x0E20,
            left = PodBattery(90, false, true),
            right = PodBattery(80, false, false),
            caseBattery = CaseBattery(70, false, false),
            isFlipped = false,
            isLidOpen = true,
            rssi = -52,
            bleAddress = "AA:BB:CC:DD:EE:FF",
            timestampMs = 12_000L,
            rawHex = "0719010E2022980700"
        )

        val merged = AirPodsStatusMerger.merge(
            aapSnapshot = AapSessionSnapshot(connectionState = AapConnectionState.DISCONNECTED),
            bleStatus = ble,
            connectedAddress = "08:25:73:16:98:74"
        )
        assertNotNull(merged)
        merged!!

        assertEquals(BatterySource.BLE_BEACON, merged.batterySource)
        assertEquals(90, merged.left.levelPercent)
        assertEquals(80, merged.right.levelPercent)
        assertEquals(70, merged.caseBattery.levelPercent)
        assertFalse(merged.caseBattery.isCached)
    }

    @Test
    fun neitherSourceAvailable_returnsNull() {
        assertNull(
            AirPodsStatusMerger.merge(
                aapSnapshot = null,
                bleStatus = null,
                connectedAddress = "08:25:73:16:98:74"
            )
        )
    }
}
