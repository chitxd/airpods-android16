package com.airbattery.app

import com.airbattery.app.battery.BatteryAlertEvent
import com.airbattery.app.battery.BatteryAlertSlot
import com.airbattery.app.battery.BatteryAlertStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryAlertStateMachineTest {

    @Test
    fun lowBatteryAlert_firesOnceAndRespectsHysteresisAndCharging() {
        val sm = BatteryAlertStateMachine(lowThresholdPercent = 20, lowResetPercent = 30)

        // Drops to 20% while discharging -> fires once for LEFT
        val first = sm.onUpdate(
            leftPercent = 20, leftCharging = false,
            rightPercent = 60, rightCharging = false,
            casePercent = 80, caseCharging = false,
            lowBatteryEnabled = true, fullChargeEnabled = true
        )
        assertEquals(listOf(BatteryAlertEvent.LowBattery(BatteryAlertSlot.LEFT, 20)), first)

        // Still at 20% -> does NOT spam
        val second = sm.onUpdate(20, false, 60, false, 80, false, true, true)
        assertTrue(second.isEmpty())

        // Flicker to 25% (< 30% reset threshold) -> still suppressed
        val flicker = sm.onUpdate(25, false, 60, false, 80, false, true, true)
        assertTrue(flicker.isEmpty())
        val backLow = sm.onUpdate(20, false, 60, false, 80, false, true, true)
        assertTrue(backLow.isEmpty())

        // Placed on charger -> resets alert
        sm.onUpdate(20, true, 60, false, 80, false, true, true)
        val afterUnplugLow = sm.onUpdate(20, false, 60, false, 80, false, true, true)
        assertEquals(listOf(BatteryAlertEvent.LowBattery(BatteryAlertSlot.LEFT, 20)), afterUnplugLow)
    }

    @Test
    fun fullChargeAlert_firesOnlyAfterChargingBelowFullAndReaching100() {
        val sm = BatteryAlertStateMachine()

        // Already 100% on charger without seeing < 100% -> must NOT fire
        val alreadyFull = sm.onUpdate(100, true, 50, false, 70, false, true, true)
        assertTrue(alreadyFull.isEmpty())

        // Charging from 80% -> 100% -> fires once
        assertTrue(sm.onUpdate(80, true, 50, false, 70, false, true, true).isEmpty())
        val reachedFull = sm.onUpdate(100, true, 50, false, 70, false, true, true)
        assertEquals(listOf(BatteryAlertEvent.FullyCharged(BatteryAlertSlot.LEFT)), reachedFull)

        // Repeated 100% -> no spam
        assertTrue(sm.onUpdate(100, true, 50, false, 70, false, true, true).isEmpty())

        // Unplug and drop below 90% -> resets for next charge cycle
        assertTrue(sm.onUpdate(85, false, 50, false, 70, false, true, true).isEmpty())
        assertTrue(sm.onUpdate(85, true, 50, false, 70, false, true, true).isEmpty())
        val secondFull = sm.onUpdate(100, true, 50, false, 70, false, true, true)
        assertEquals(listOf(BatteryAlertEvent.FullyCharged(BatteryAlertSlot.LEFT)), secondFull)
    }
}
