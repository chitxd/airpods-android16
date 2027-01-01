package com.airbattery.app

import com.airbattery.app.battery.BatteryDrainEstimator
import com.airbattery.app.model.BatterySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryDrainEstimatorTest {

    @Test
    fun baselineEstimate_usesAirPodsPro1DrainRateBeforeLearning() {
        val estimator = BatteryDrainEstimator()
        val res = estimator.update(
            leftPercent = 88,
            leftCharging = false,
            rightPercent = 44,
            rightCharging = false,
            source = BatterySource.BLE_BEACON,
            timestampMs = 0L
        )
        assertFalse(res.isCharging)
        assertNotNull(res.leftMinutes)
        assertNotNull(res.rightMinutes)
        // 0.88 / 0.22 * 60 = 240 min; 0.44 / 0.22 * 60 = 120 min
        assertEquals(240, res.leftMinutes)
        assertEquals(120, res.rightMinutes)
        assertEquals("~4g", BatteryDrainEstimator.formatVietnameseDuration(res.leftMinutes!!))
        assertEquals("~2g", BatteryDrainEstimator.formatVietnameseDuration(res.rightMinutes!!))
    }

    @Test
    fun learnsFasterDrainRateAfter15Minutes() {
        val estimator = BatteryDrainEstimator()
        val t0 = 0L
        // Drain 10% in 15 minutes => 0.40/hr
        estimator.update(100, false, 100, false, BatterySource.AAP_L2CAP, t0)
        estimator.update(95, false, 95, false, BatterySource.AAP_L2CAP, t0 + 7 * 60_000L)
        val res = estimator.update(90, false, 90, false, BatterySource.AAP_L2CAP, t0 + 15 * 60_000L)

        assertNotNull(res.learnedLeftDrainRate)
        assertTrue(res.learnedLeftDrainRate!! in 0.35f..0.45f)
        // First learned step pulls EMA sharply down from 273 min baseline toward ~135 min (221 min with alpha=0.35)
        assertTrue(res.leftMinutes!! < 230)
        // Follow-up sample continues converging smoothly toward true ~135 min remaining
        val converged = estimator.update(88, false, 88, false, BatterySource.AAP_L2CAP, t0 + 18 * 60_000L)
        assertTrue(converged.leftMinutes!! < res.leftMinutes!!)
        assertTrue(converged.leftMinutes!! < 200)
    }

    @Test
    fun transportChangeResetsSampleWindowAndChargingSuppressesNearFull() {
        val estimator = BatteryDrainEstimator()
        estimator.update(80, false, 80, false, BatterySource.BLE_BEACON, 0L)
        estimator.update(70, false, 70, false, BatterySource.BLE_BEACON, 10 * 60_000L)
        // Switch transport to AAP: should not learn bogus slope from granularity jump
        val switched = estimator.update(62, false, 62, false, BatterySource.AAP_L2CAP, 11 * 60_000L)
        assertNull(switched.learnedLeftDrainRate)

        val charging = estimator.update(50, true, 99, true, BatterySource.AAP_L2CAP, 12 * 60_000L)
        assertTrue(charging.isCharging)
        assertNotNull(charging.leftMinutes)
        assertNull(charging.rightMinutes) // >= 98% suppresses charging ETA
    }

    @Test
    fun formatVietnameseDuration_handlesHoursAndMinutes() {
        assertEquals("~45p", BatteryDrainEstimator.formatVietnameseDuration(45))
        assertEquals("~2g", BatteryDrainEstimator.formatVietnameseDuration(120))
        assertEquals("~3g 20p", BatteryDrainEstimator.formatVietnameseDuration(200))
    }
}
