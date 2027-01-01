package com.airbattery.app

import com.airbattery.app.bluetooth.BeaconSelector
import com.airbattery.app.model.AirPodsModel
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.CaseBattery
import com.airbattery.app.model.ModelFilterMode
import com.airbattery.app.model.PodBattery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BeaconSelectorTest {

    private fun status(
        model: AirPodsModel = AirPodsModel.AIRPODS_PRO_1,
        rssi: Int = -55,
        address: String = "00:11:22:33:44:55",
        caseLevel: Int? = 80,
        caseCharging: Boolean = false,
        timestampMs: Long = 10_000L
    ): AirPodsStatus = AirPodsStatus(
        model = model,
        rawModelId = model.modelId,
        left = PodBattery(levelPercent = 90, isCharging = false, isInEar = true),
        right = PodBattery(levelPercent = 80, isCharging = false, isInEar = true),
        caseBattery = CaseBattery(levelPercent = caseLevel, isCharging = caseCharging, isCached = false),
        isFlipped = false,
        isLidOpen = caseLevel != null,
        rssi = rssi,
        bleAddress = address,
        timestampMs = timestampMs,
        rawHex = ""
    )

    @Test
    fun strongestRssiWinsAmongMultipleBeacons() {
        val selector = BeaconSelector()
        selector.onBeaconReceived(status(rssi = -70, address = "AA:AA"), ModelFilterMode.ALL_AIRPODS, -80, 10_000L)
        val result = selector.onBeaconReceived(status(rssi = -48, address = "BB:BB"), ModelFilterMode.ALL_AIRPODS, -80, 11_000L)

        assertNotNull(result)
        assertEquals("BB:BB", result!!.bleAddress)
        assertEquals(-48, result.rssi)
    }

    @Test
    fun rssiThresholdFiltersWeakBeacons() {
        val selector = BeaconSelector()
        val result = selector.onBeaconReceived(
            status(rssi = -82),
            filterMode = ModelFilterMode.ALL_AIRPODS,
            minRssi = -75,
            nowMs = 10_000L
        )
        assertNull(result)
    }

    @Test
    fun modelFilterAllowsOnlyProGen1WhenSelected() {
        val selector = BeaconSelector()
        val pro2 = status(model = AirPodsModel.AIRPODS_PRO_2_USBC, address = "CC:CC", rssi = -50)

        assertNotNull(selector.onBeaconReceived(pro2, ModelFilterMode.ALL_AIRPODS, -75, 10_000L))
        assertNull(selector.selectCurrent(ModelFilterMode.AIRPODS_PRO_1_ONLY, -75, 10_500L))

        val pro1 = status(model = AirPodsModel.AIRPODS_PRO_1, address = "DD:DD", rssi = -60, timestampMs = 11_000L)
        val filtered = selector.onBeaconReceived(pro1, ModelFilterMode.AIRPODS_PRO_1_ONLY, -75, 11_000L)
        assertNotNull(filtered)
        assertEquals(AirPodsModel.AIRPODS_PRO_1, filtered!!.model)
    }

    @Test
    fun staleBeaconsExpireAfterTimeout() {
        val selector = BeaconSelector(staleTimeoutMs = 30_000L)
        selector.onBeaconReceived(status(timestampMs = 10_000L), ModelFilterMode.ALL_AIRPODS, -75, 10_000L)

        assertNotNull(selector.selectCurrent(ModelFilterMode.ALL_AIRPODS, -75, 39_000L))
        assertNull(selector.selectCurrent(ModelFilterMode.ALL_AIRPODS, -75, 41_000L))
    }

    @Test
    fun cachesCaseBatteryBrieflyWhenLidCloses() {
        val selector = BeaconSelector(staleTimeoutMs = 30_000L, caseCacheTimeoutMs = 120_000L)
        val live = selector.onBeaconReceived(
            status(caseLevel = 60, caseCharging = true, timestampMs = 10_000L),
            ModelFilterMode.ALL_AIRPODS,
            -75,
            10_000L
        )
        assertEquals(60, live!!.caseBattery.levelPercent)
        assertFalse(live.caseBattery.isCached)

        // Lid closed: case level drops to null, selector keeps cached value for up to 120s
        val cached = selector.onBeaconReceived(
            status(caseLevel = null, caseCharging = false, timestampMs = 20_000L),
            ModelFilterMode.ALL_AIRPODS,
            -75,
            20_000L
        )
        assertEquals(60, cached!!.caseBattery.levelPercent)
        assertTrue(cached.caseBattery.isCached)

        // After cache expires, case level becomes null
        val expired = selector.onBeaconReceived(
            status(caseLevel = null, caseCharging = false, timestampMs = 140_000L),
            ModelFilterMode.ALL_AIRPODS,
            -75,
            140_000L
        )
        assertNull(expired!!.caseBattery.levelPercent)
        assertFalse(expired.caseBattery.isCached)
    }
}
