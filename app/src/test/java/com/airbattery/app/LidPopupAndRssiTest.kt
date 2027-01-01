package com.airbattery.app

import com.airbattery.app.finder.RssiDistanceEstimator
import com.airbattery.app.ui.LidPopupTrigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LidPopupAndRssiTest {

    @Test
    fun lidPopupTrigger_firesOnTransitionAndRespectsCooldown() {
        val trigger = LidPopupTrigger(cooldownMs = 15_000L)

        // Initial closed sample does not trigger
        assertFalse(trigger.shouldShowPopup(isLidOpen = false, isClassicConnected = true, nowMs = 1_000L))

        // Closed -> Open triggers
        assertTrue(trigger.shouldShowPopup(isLidOpen = true, isClassicConnected = true, nowMs = 2_000L))

        // Staying open does not spam
        assertFalse(trigger.shouldShowPopup(isLidOpen = true, isClassicConnected = true, nowMs = 3_000L))

        // Close & reopen inside cooldown does NOT trigger
        assertFalse(trigger.shouldShowPopup(isLidOpen = false, isClassicConnected = true, nowMs = 5_000L))
        assertFalse(trigger.shouldShowPopup(isLidOpen = true, isClassicConnected = true, nowMs = 8_000L))

        // After cooldown elapsed, reopening triggers again
        assertFalse(trigger.shouldShowPopup(isLidOpen = false, isClassicConnected = true, nowMs = 16_000L))
        assertTrue(trigger.shouldShowPopup(isLidOpen = true, isClassicConnected = true, nowMs = 18_000L))
    }

    @Test
    fun lidPopupTrigger_firesOnClassicReconnect() {
        val trigger = LidPopupTrigger(cooldownMs = 10_000L)
        assertFalse(trigger.shouldShowPopup(isLidOpen = false, isClassicConnected = false, nowMs = 1_000L))
        assertTrue(trigger.shouldShowPopup(isLidOpen = false, isClassicConnected = true, nowMs = 2_000L))
    }

    @Test
    fun rssiDistanceEstimator_smoothsAndMapsLabels() {
        val estimator = RssiDistanceEstimator(alpha = 0.5f)
        val first = estimator.addSample(-50)
        assertEquals(-50, first.smoothedRssi)
        assertEquals("Rất gần (< 0.5m)", first.label)
        assertTrue(first.percent > 65)

        val second = estimator.addSample(-70)
        assertEquals(-60, second.smoothedRssi)
        assertEquals("Gần (0.5 – 2m)", second.label)

        assertEquals("Trung bình (2 – 5m)", RssiDistanceEstimator.rssiToLabel(-70))
        assertEquals("Xa (> 5m)", RssiDistanceEstimator.rssiToLabel(-85))
        assertEquals(0, RssiDistanceEstimator.rssiToPercent(-110))
        assertEquals(100, RssiDistanceEstimator.rssiToPercent(-20))
    }
}
