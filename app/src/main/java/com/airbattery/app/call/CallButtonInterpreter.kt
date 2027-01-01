package com.airbattery.app.call

import com.airbattery.app.model.CallStateKind
import com.airbattery.app.model.RingingSinglePressAction

enum class CallControlAction {
    NONE,
    ANSWER,
    REJECT,
    END_CALL
}

enum class StemButtonEvent {
    SINGLE_OR_HOOK,
    DOUBLE_OR_NEXT,
    EXPLICIT_CALL,
    EXPLICIT_END
}

/**
 * Translates AirPods Left/Right stem button events into call control actions.
 *
 * - IDLE: ignored (NONE)
 * - OFFHOOK (active call): any stem press hangs up (END_CALL)
 * - RINGING:
 *   - EXPLICIT_END or DOUBLE_OR_NEXT -> REJECT
 *   - EXPLICIT_CALL -> ANSWER
 *   - Two SINGLE_OR_HOOK presses within [doublePressWindowMs] -> REJECT
 *   - One SINGLE_OR_HOOK after [doublePressWindowMs] -> ANSWER or REJECT per [singlePressAction]
 */
class CallButtonInterpreter(
    private val doublePressWindowMs: Long = 600L
) {
    private var pendingSinglePressAtMs: Long? = null
    private var pendingSinglePressAction: RingingSinglePressAction? = null

    fun onButtonEvent(
        event: StemButtonEvent,
        callState: CallStateKind,
        singlePressAction: RingingSinglePressAction,
        nowMs: Long
    ): CallControlAction {
        return when (callState) {
            CallStateKind.IDLE -> {
                clearPending()
                CallControlAction.NONE
            }

            CallStateKind.OFFHOOK -> {
                clearPending()
                when (event) {
                    StemButtonEvent.SINGLE_OR_HOOK,
                    StemButtonEvent.DOUBLE_OR_NEXT,
                    StemButtonEvent.EXPLICIT_END -> CallControlAction.END_CALL
                    StemButtonEvent.EXPLICIT_CALL -> CallControlAction.NONE
                }
            }

            CallStateKind.RINGING -> {
                when (event) {
                    StemButtonEvent.EXPLICIT_END,
                    StemButtonEvent.DOUBLE_OR_NEXT -> {
                        clearPending()
                        CallControlAction.REJECT
                    }

                    StemButtonEvent.EXPLICIT_CALL -> {
                        clearPending()
                        CallControlAction.ANSWER
                    }

                    StemButtonEvent.SINGLE_OR_HOOK -> {
                        val firstAt = pendingSinglePressAtMs
                        if (firstAt != null && (nowMs - firstAt) <= doublePressWindowMs) {
                            clearPending()
                            CallControlAction.REJECT
                        } else {
                            pendingSinglePressAtMs = nowMs
                            pendingSinglePressAction = singlePressAction
                            CallControlAction.NONE
                        }
                    }
                }
            }
        }
    }

    /**
     * Resolves a pending single press once the double-press window has elapsed.
     */
    fun resolvePendingSinglePress(
        callState: CallStateKind,
        nowMs: Long
    ): CallControlAction {
        val firstAt = pendingSinglePressAtMs ?: return CallControlAction.NONE
        val action = pendingSinglePressAction ?: return CallControlAction.NONE

        if (callState != CallStateKind.RINGING) {
            clearPending()
            return CallControlAction.NONE
        }

        if (nowMs - firstAt < doublePressWindowMs) {
            return CallControlAction.NONE
        }

        clearPending()
        return when (action) {
            RingingSinglePressAction.ANSWER_CALL -> CallControlAction.ANSWER
            RingingSinglePressAction.REJECT_CALL -> CallControlAction.REJECT
        }
    }

    fun hasPendingSinglePress(): Boolean = pendingSinglePressAtMs != null

    fun clearPending() {
        pendingSinglePressAtMs = null
        pendingSinglePressAction = null
    }
}
