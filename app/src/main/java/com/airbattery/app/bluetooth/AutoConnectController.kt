package com.airbattery.app.bluetooth

import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.AutoConnectMode
import com.airbattery.app.model.LidState

enum class NudgeOutcome {
    ACCEPTED,
    REJECTED,
    UNAVAILABLE_HIDDEN_API
}

data class AutoConnectDecision(
    val shouldNudge: Boolean,
    val reason: String
)

/**
 * Pure-Kotlin port of CAPod's AutoConnect controller (AutoConnect.kt):
 *  - Supports WHEN_LID_OPEN, WHEN_IN_EAR, and WHEN_SEEN conditions
 *  - NudgeBackoff: 15s after accepted nudge, 60s after rejected nudge; resets when condition becomes unmet
 *  - ReconnectHold: 30s grace window after disconnect while pods stay visible in BLE,
 *    so moving AirPods to an iPhone/Mac won't cause Android to steal them back
 *  - Auto-disables hidden API nudges on dual SecurityException
 */
class AutoConnectController(
    private val acceptedBackoffMs: Long = 15_000L,
    private val rejectedBackoffMs: Long = 60_000L,
    private val disconnectGraceMs: Long = 30_000L
) {
    private var hiddenApiUnavailable: Boolean = false
    private var isConditionMet: Boolean = false
    private val nextAttemptAtMs = mutableMapOf<String, Long>()

    private var heldAddress: String? = null
    private var holdState: HoldState = HoldState.NONE
    private var lostUnseenAtMs: Long = 0L

    val isHiddenApiUnavailable: Boolean
        get() = hiddenApiUnavailable

    @Synchronized
    fun evaluate(
        address: String?,
        mode: AutoConnectMode,
        isAlreadyConnected: Boolean,
        status: AirPodsStatus?,
        nowMs: Long
    ): AutoConnectDecision {
        if (mode == AutoConnectMode.OFF) {
            isConditionMet = false
            return AutoConnectDecision(false, "Tự động kết nối đang tắt")
        }
        if (address.isNullOrBlank()) {
            resetHold()
            isConditionMet = false
            return AutoConnectDecision(false, "Chưa chọn thiết bị AirPods")
        }
        if (hiddenApiUnavailable) {
            return AutoConnectDecision(false, "ROM chặn lệnh tự kết nối Bluetooth ẩn")
        }

        follow(address)

        if (isAlreadyConnected) {
            holdState = HoldState.CONNECTED
            isConditionMet = false
            return AutoConnectDecision(false, "Đã kết nối AirPods")
        }

        if (status == null) {
            isConditionMet = false
            when (holdState) {
                HoldState.CONNECTED -> {
                    holdState = HoldState.LOST_UNSEEN
                    lostUnseenAtMs = nowMs
                }
                HoldState.HELD -> holdState = HoldState.NONE
                else -> Unit
            }
            return AutoConnectDecision(false, "Chưa thấy tín hiệu BLE")
        }

        // Pods are disconnected and visible over BLE.
        val conditionMet = when (mode) {
            AutoConnectMode.OFF -> false
            AutoConnectMode.WHEN_SEEN -> true
            AutoConnectMode.WHEN_LID_OPEN -> status.lidState == LidState.OPEN ||
                (status.lidState == LidState.NOT_IN_CASE && status.isLidOpen)
            AutoConnectMode.WHEN_IN_EAR -> status.left.isInEar || status.right.isInEar
        }

        if (!conditionMet) {
            isConditionMet = false
            if (holdState == HoldState.HELD) {
                holdState = HoldState.NONE
            }
            return AutoConnectDecision(false, "Chưa đạt điều kiện ${mode.label}")
        }

        // Check ReconnectHold so switching AirPods to another device won't fight the user.
        when (holdState) {
            HoldState.CONNECTED -> {
                holdState = HoldState.HELD
                return AutoConnectDecision(false, "Giữ yên sau khi ngắt kết nối")
            }
            HoldState.LOST_UNSEEN -> {
                if (nowMs - lostUnseenAtMs <= disconnectGraceMs) {
                    holdState = HoldState.HELD
                    return AutoConnectDecision(false, "Giữ yên sau khi chuyển thiết bị")
                } else {
                    holdState = HoldState.NONE
                }
            }
            HoldState.HELD -> {
                return AutoConnectDecision(false, "Đang tạm giữ (đã ngắt thủ công/chuyển máy)")
            }
            HoldState.NONE -> Unit
        }

        // Edge-triggered backoff reset when condition transitions unmet -> met.
        if (!isConditionMet) {
            isConditionMet = true
            nextAttemptAtMs.clear()
        }

        val allowedAt = nextAttemptAtMs[address] ?: Long.MIN_VALUE
        if (nowMs < allowedAt) {
            return AutoConnectDecision(false, "Đang chờ giãn cách tự kết nối")
        }

        return AutoConnectDecision(true, "Đạt điều kiện: ${mode.label}")
    }

    @Synchronized
    fun recordAttempt(address: String, outcome: NudgeOutcome, nowMs: Long) {
        when (outcome) {
            NudgeOutcome.ACCEPTED -> {
                nextAttemptAtMs[address] = nowMs + acceptedBackoffMs
            }
            NudgeOutcome.REJECTED -> {
                nextAttemptAtMs[address] = nowMs + rejectedBackoffMs
            }
            NudgeOutcome.UNAVAILABLE_HIDDEN_API -> {
                hiddenApiUnavailable = true
                nextAttemptAtMs[address] = nowMs + rejectedBackoffMs
            }
        }
    }

    @Synchronized
    fun reset() {
        isConditionMet = false
        nextAttemptAtMs.clear()
        resetHold()
    }

    private fun follow(address: String) {
        if (heldAddress == address) return
        heldAddress = address
        holdState = HoldState.NONE
        lostUnseenAtMs = 0L
    }

    private fun resetHold() {
        heldAddress = null
        holdState = HoldState.NONE
        lostUnseenAtMs = 0L
    }

    private enum class HoldState {
        NONE,
        CONNECTED,
        LOST_UNSEEN,
        HELD
    }
}
