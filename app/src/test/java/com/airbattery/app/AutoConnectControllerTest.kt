package com.airbattery.app

import com.airbattery.app.bluetooth.AutoConnectController
import com.airbattery.app.bluetooth.NudgeOutcome
import com.airbattery.app.model.AirPodsModel
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.AutoConnectMode
import com.airbattery.app.model.CaseBattery
import com.airbattery.app.model.LidState
import com.airbattery.app.model.PodBattery
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoConnectControllerTest {

    private fun status(
        lidState: LidState = LidState.OPEN,
        inEarLeft: Boolean = false,
        inEarRight: Boolean = false,
        ts: Long = 1_000L
    ) = AirPodsStatus(
        model = AirPodsModel.AIRPODS_PRO_1,
        rawModelId = 0x0E20,
        left = PodBattery(80, false, inEarLeft),
        right = PodBattery(80, false, inEarRight),
        caseBattery = CaseBattery(70, false, false),
        isFlipped = false,
        isLidOpen = lidState == LidState.OPEN,
        rssi = -52,
        bleAddress = "AA:BB:CC:DD:EE:FF",
        timestampMs = ts,
        rawHex = "",
        lidState = lidState
    )

    @Test
    fun respectsModesAndAcceptedBackoff() {
        val controller = AutoConnectController(acceptedBackoffMs = 15_000L, rejectedBackoffMs = 60_000L)
        val addr = "08:25:73:16:98:74"

        assertFalse(controller.evaluate(addr, AutoConnectMode.OFF, false, status(), 1_000L).shouldNudge)
        assertFalse(controller.evaluate(addr, AutoConnectMode.WHEN_LID_OPEN, false, status(LidState.CLOSED), 1_000L).shouldNudge)
        assertFalse(controller.evaluate(addr, AutoConnectMode.WHEN_LID_OPEN, false, status(LidState.UNKNOWN), 1_000L).shouldNudge)

        assertTrue(controller.evaluate(addr, AutoConnectMode.WHEN_LID_OPEN, false, status(LidState.OPEN), 2_000L).shouldNudge)
        controller.recordAttempt(addr, NudgeOutcome.ACCEPTED, 2_000L)

        // Within 15s backoff
        assertFalse(controller.evaluate(addr, AutoConnectMode.WHEN_LID_OPEN, false, status(LidState.OPEN), 10_000L).shouldNudge)
        // After 15s backoff
        assertTrue(controller.evaluate(addr, AutoConnectMode.WHEN_LID_OPEN, false, status(LidState.OPEN), 18_000L).shouldNudge)

        // Condition resets when lid closes -> reopening immediately permits nudge
        controller.recordAttempt(addr, NudgeOutcome.ACCEPTED, 18_000L)
        assertFalse(controller.evaluate(addr, AutoConnectMode.WHEN_LID_OPEN, false, status(LidState.CLOSED), 19_000L).shouldNudge)
        assertTrue(controller.evaluate(addr, AutoConnectMode.WHEN_LID_OPEN, false, status(LidState.OPEN), 20_000L).shouldNudge)
    }

    @Test
    fun reconnectHoldPreventsStealingBackFromOtherDevice() {
        val controller = AutoConnectController(disconnectGraceMs = 30_000L)
        val addr = "08:25:73:16:98:74"

        // Connected first
        assertFalse(controller.evaluate(addr, AutoConnectMode.WHEN_SEEN, true, status(), 1_000L).shouldNudge)
        // Disconnected while still visible -> HELD, must NOT nudge
        assertFalse(controller.evaluate(addr, AutoConnectMode.WHEN_SEEN, false, status(), 2_000L).shouldNudge)
        assertFalse(controller.evaluate(addr, AutoConnectMode.WHEN_SEEN, false, status(), 5_000L).shouldNudge)
        // Disappears from BLE -> hold clears
        assertFalse(controller.evaluate(addr, AutoConnectMode.WHEN_SEEN, false, null, 6_000L).shouldNudge)
        // Reappears later -> allowed to nudge again
        assertTrue(controller.evaluate(addr, AutoConnectMode.WHEN_SEEN, false, status(), 7_000L).shouldNudge)
    }

    @Test
    fun unavailableHiddenApiDisablesFutureNudges() {
        val controller = AutoConnectController()
        val addr = "08:25:73:16:98:74"

        assertTrue(controller.evaluate(addr, AutoConnectMode.WHEN_IN_EAR, false, status(inEarLeft = true), 1_000L).shouldNudge)
        controller.recordAttempt(addr, NudgeOutcome.UNAVAILABLE_HIDDEN_API, 1_000L)
        assertTrue(controller.isHiddenApiUnavailable)
        assertFalse(controller.evaluate(addr, AutoConnectMode.WHEN_IN_EAR, false, status(inEarLeft = true), 100_000L).shouldNudge)
    }
}
