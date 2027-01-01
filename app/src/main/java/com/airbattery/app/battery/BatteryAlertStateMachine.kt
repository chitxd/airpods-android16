package com.airbattery.app.battery

enum class BatteryAlertSlot(val label: String) {
    LEFT("Tai trái"),
    RIGHT("Tai phải"),
    CASE("Hộp sạc")
}

sealed class BatteryAlertEvent {
    data class LowBattery(val slot: BatteryAlertSlot, val percent: Int) : BatteryAlertEvent()
    data class FullyCharged(val slot: BatteryAlertSlot) : BatteryAlertEvent()
}

/**
 * Pure-Kotlin state machine inspired by CAPod's CaseLowReminderStateMachine & ChargingSessionStateMachine.
 *  - Low battery: fires once per slot when not charging and level <= threshold (20%); resets when charging or >= 30%.
 *  - Full charge: fires once per slot after observing charging < 100% and reaching 100% while still charging;
 *    resets when unplugged and < 90%.
 */
class BatteryAlertStateMachine(
    private val lowThresholdPercent: Int = 20,
    private val lowResetPercent: Int = 30,
    private val fullResetPercent: Int = 90
) {
    private class SlotState {
        var lowAlertFired: Boolean = false
        var sawChargingBelowFull: Boolean = false
        var fullAlertFired: Boolean = false
    }

    private val states = BatteryAlertSlot.entries.associateWith { SlotState() }

    @Synchronized
    fun onUpdate(
        leftPercent: Int?,
        leftCharging: Boolean,
        rightPercent: Int?,
        rightCharging: Boolean,
        casePercent: Int?,
        caseCharging: Boolean,
        lowBatteryEnabled: Boolean,
        fullChargeEnabled: Boolean
    ): List<BatteryAlertEvent> {
        val events = mutableListOf<BatteryAlertEvent>()
        checkSlot(BatteryAlertSlot.LEFT, leftPercent, leftCharging, lowBatteryEnabled, fullChargeEnabled, events)
        checkSlot(BatteryAlertSlot.RIGHT, rightPercent, rightCharging, lowBatteryEnabled, fullChargeEnabled, events)
        checkSlot(BatteryAlertSlot.CASE, casePercent, caseCharging, lowBatteryEnabled, fullChargeEnabled, events)
        return events
    }

    @Synchronized
    fun reset() {
        states.values.forEach {
            it.lowAlertFired = false
            it.sawChargingBelowFull = false
            it.fullAlertFired = false
        }
    }

    private fun checkSlot(
        slot: BatteryAlertSlot,
        percent: Int?,
        isCharging: Boolean,
        lowBatteryEnabled: Boolean,
        fullChargeEnabled: Boolean,
        out: MutableList<BatteryAlertEvent>
    ) {
        if (percent == null || percent !in 0..100) return
        val st = states[slot] ?: return

        // Low battery hysteresis
        if (isCharging || percent >= lowResetPercent) {
            st.lowAlertFired = false
        } else if (lowBatteryEnabled && !st.lowAlertFired && percent <= lowThresholdPercent) {
            st.lowAlertFired = true
            out.add(BatteryAlertEvent.LowBattery(slot, percent))
        }

        // Full charge tracking
        if (isCharging) {
            if (percent < 100) {
                st.sawChargingBelowFull = true
            } else if (fullChargeEnabled && st.sawChargingBelowFull && !st.fullAlertFired) {
                st.fullAlertFired = true
                out.add(BatteryAlertEvent.FullyCharged(slot))
            }
        } else if (percent < fullResetPercent) {
            st.sawChargingBelowFull = false
            st.fullAlertFired = false
        }
    }
}
