package com.airbattery.app.ui

import com.airbattery.app.model.LidState

/**
 * Determines when to display the iPhone-style AirPods popup overlay without spamming.
 * Triggers on lid-closed -> lid-open or disconnected -> connected transitions, respecting cooldown.
 * Ignores [LidState.UNKNOWN] frames (stale out-of-case broadcasts) so they never cause phantom popups.
 */
class LidPopupTrigger(
    private val cooldownMs: Long = 5_000L
) {
    private var lastLidOpen: Boolean? = null
    private var lastClassicConnected: Boolean? = null
    private var lastShownAtMs: Long = Long.MIN_VALUE

    fun shouldShowPopup(
        isLidOpen: Boolean,
        isClassicConnected: Boolean,
        nowMs: Long
    ): Boolean {
        val state = if (isLidOpen) LidState.OPEN else LidState.CLOSED
        return shouldShowPopup(state, isClassicConnected, nowMs)
    }

    fun shouldShowPopup(
        lidState: LidState,
        isClassicConnected: Boolean,
        nowMs: Long
    ): Boolean {
        val prevLid = lastLidOpen
        val prevConnected = lastClassicConnected

        lastClassicConnected = isClassicConnected

        val lidJustOpened = when (lidState) {
            LidState.OPEN -> {
                lastLidOpen = true
                prevLid == false
            }
            LidState.CLOSED, LidState.NOT_IN_CASE -> {
                lastLidOpen = false
                false
            }
            LidState.UNKNOWN -> {
                // Keep lastLidOpen untouched so a stale bit4-only frame cannot reset lid state.
                false
            }
        }

        val justConnected = prevConnected == false && isClassicConnected

        if (!lidJustOpened && !justConnected) {
            return false
        }

        val cooldownElapsed = lastShownAtMs == Long.MIN_VALUE || (nowMs - lastShownAtMs) >= cooldownMs
        if (!cooldownElapsed) {
            return false
        }

        lastShownAtMs = nowMs
        return true
    }

    fun reset() {
        lastLidOpen = null
        lastClassicConnected = null
        lastShownAtMs = Long.MIN_VALUE
    }
}
