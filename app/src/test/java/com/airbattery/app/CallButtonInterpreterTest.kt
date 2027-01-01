package com.airbattery.app

import com.airbattery.app.call.CallButtonInterpreter
import com.airbattery.app.call.CallControlAction
import com.airbattery.app.call.StemButtonEvent
import com.airbattery.app.model.CallStateKind
import com.airbattery.app.model.RingingSinglePressAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallButtonInterpreterTest {

    @Test
    fun idleState_ignoresAllEvents() {
        val interpreter = CallButtonInterpreter()
        assertEquals(
            CallControlAction.NONE,
            interpreter.onButtonEvent(
                StemButtonEvent.SINGLE_OR_HOOK,
                CallStateKind.IDLE,
                RingingSinglePressAction.ANSWER_CALL,
                1_000L
            )
        )
        assertFalse(interpreter.hasPendingSinglePress())
    }

    @Test
    fun offhookState_hangsUpImmediately() {
        val interpreter = CallButtonInterpreter()
        assertEquals(
            CallControlAction.END_CALL,
            interpreter.onButtonEvent(
                StemButtonEvent.SINGLE_OR_HOOK,
                CallStateKind.OFFHOOK,
                RingingSinglePressAction.ANSWER_CALL,
                1_000L
            )
        )
        assertEquals(
            CallControlAction.END_CALL,
            interpreter.onButtonEvent(
                StemButtonEvent.DOUBLE_OR_NEXT,
                CallStateKind.OFFHOOK,
                RingingSinglePressAction.ANSWER_CALL,
                2_000L
            )
        )
    }

    @Test
    fun ringing_singlePressResolvesAfterWindow_perSetting() {
        val interpreter = CallButtonInterpreter(doublePressWindowMs = 600L)

        // Default setting: ANSWER_CALL
        assertEquals(
            CallControlAction.NONE,
            interpreter.onButtonEvent(
                StemButtonEvent.SINGLE_OR_HOOK,
                CallStateKind.RINGING,
                RingingSinglePressAction.ANSWER_CALL,
                1_000L
            )
        )
        assertTrue(interpreter.hasPendingSinglePress())
        assertEquals(
            CallControlAction.NONE,
            interpreter.resolvePendingSinglePress(CallStateKind.RINGING, 1_400L)
        )
        assertEquals(
            CallControlAction.ANSWER,
            interpreter.resolvePendingSinglePress(CallStateKind.RINGING, 1_650L)
        )

        // Configured setting: REJECT_CALL
        interpreter.onButtonEvent(
            StemButtonEvent.SINGLE_OR_HOOK,
            CallStateKind.RINGING,
            RingingSinglePressAction.REJECT_CALL,
            3_000L
        )
        assertEquals(
            CallControlAction.REJECT,
            interpreter.resolvePendingSinglePress(CallStateKind.RINGING, 3_650L)
        )
    }

    @Test
    fun ringing_doublePressRejectsImmediately() {
        val interpreter = CallButtonInterpreter(doublePressWindowMs = 600L)
        assertEquals(
            CallControlAction.NONE,
            interpreter.onButtonEvent(
                StemButtonEvent.SINGLE_OR_HOOK,
                CallStateKind.RINGING,
                RingingSinglePressAction.ANSWER_CALL,
                1_000L
            )
        )
        assertEquals(
            CallControlAction.REJECT,
            interpreter.onButtonEvent(
                StemButtonEvent.SINGLE_OR_HOOK,
                CallStateKind.RINGING,
                RingingSinglePressAction.ANSWER_CALL,
                1_350L
            )
        )
        assertFalse(interpreter.hasPendingSinglePress())
    }

    @Test
    fun ringing_explicitEventsWorkImmediately() {
        val interpreter = CallButtonInterpreter()
        assertEquals(
            CallControlAction.REJECT,
            interpreter.onButtonEvent(
                StemButtonEvent.DOUBLE_OR_NEXT,
                CallStateKind.RINGING,
                RingingSinglePressAction.ANSWER_CALL,
                1_000L
            )
        )
        assertEquals(
            CallControlAction.ANSWER,
            interpreter.onButtonEvent(
                StemButtonEvent.EXPLICIT_CALL,
                CallStateKind.RINGING,
                RingingSinglePressAction.REJECT_CALL,
                2_000L
            )
        )
        assertEquals(
            CallControlAction.REJECT,
            interpreter.onButtonEvent(
                StemButtonEvent.EXPLICIT_END,
                CallStateKind.RINGING,
                RingingSinglePressAction.ANSWER_CALL,
                3_000L
            )
        )
    }
}
