package com.airbattery.app.media

import com.airbattery.app.model.EarDetectionMode

enum class EarMediaAction {
    NONE,
    PAUSE,
    PLAY
}

/**
 * Pure-Kotlin state machine for iPhone-style Automatic Ear Detection (Play/Pause on remove/insert).
 * Includes debounce to avoid accidental pauses from transient BLE packet flips.
 */
class EarDetectionStateMachine(
    private val defaultDebounceMs: Long = 1_200L,
    private val resumeWindowMs: Long = 300_000L
) {
    private var lastInEarCount: Int? = null
    private var pendingConditionStartMs: Long? = null
    private var pendingAction: EarMediaAction = EarMediaAction.NONE
    private var pausedByApp: Boolean = false
    private var pausedAtMs: Long = 0L
    private var minCountWhenPaused: Int = 0

    fun onSample(
        inEarLeft: Boolean,
        inEarRight: Boolean,
        mode: EarDetectionMode,
        isMusicActive: Boolean,
        isCallActive: Boolean,
        nowMs: Long,
        debounceMs: Long = defaultDebounceMs
    ): EarMediaAction {
        if (mode == EarDetectionMode.OFF || isCallActive) {
            resetPending()
            lastInEarCount = (if (inEarLeft) 1 else 0) + (if (inEarRight) 1 else 0)
            return EarMediaAction.NONE
        }

        val currentCount = (if (inEarLeft) 1 else 0) + (if (inEarRight) 1 else 0)
        val prevCount = lastInEarCount
        if (prevCount == null) {
            lastInEarCount = currentCount
            return EarMediaAction.NONE
        }

        val shouldPause = when (mode) {
            EarDetectionMode.PAUSE_ON_ONE_REMOVED -> currentCount < prevCount && isMusicActive
            EarDetectionMode.PAUSE_ON_BOTH_REMOVED -> currentCount == 0 && prevCount > 0 && isMusicActive
            EarDetectionMode.OFF -> false
        }

        val withinResumeWindow = pausedByApp && (nowMs - pausedAtMs) <= resumeWindowMs
        val shouldResume = when (mode) {
            EarDetectionMode.PAUSE_ON_ONE_REMOVED ->
                withinResumeWindow && currentCount > minCountWhenPaused && !isMusicActive
            EarDetectionMode.PAUSE_ON_BOTH_REMOVED ->
                withinResumeWindow && currentCount > 0 && !isMusicActive
            EarDetectionMode.OFF -> false
        }

        val desiredAction = when {
            shouldPause -> EarMediaAction.PAUSE
            shouldResume -> EarMediaAction.PLAY
            else -> EarMediaAction.NONE
        }

        if (desiredAction == EarMediaAction.NONE) {
            resetPending()
            // Keep lastInEarCount updated whenever steady state holds, except while waiting for resume.
            if (currentCount > prevCount || !pausedByApp) {
                lastInEarCount = currentCount
            }
            if (pausedByApp && (nowMs - pausedAtMs) > resumeWindowMs) {
                pausedByApp = false
            }
            return EarMediaAction.NONE
        }

        if (pendingAction != desiredAction) {
            pendingAction = desiredAction
            pendingConditionStartMs = nowMs
            return EarMediaAction.NONE
        }

        val startedAt = pendingConditionStartMs ?: nowMs
        if (nowMs - startedAt < debounceMs) {
            return EarMediaAction.NONE
        }

        // Action debounced and ready to emit.
        resetPending()
        return when (desiredAction) {
            EarMediaAction.PAUSE -> {
                pausedByApp = true
                pausedAtMs = nowMs
                minCountWhenPaused = currentCount
                lastInEarCount = currentCount
                EarMediaAction.PAUSE
            }
            EarMediaAction.PLAY -> {
                pausedByApp = false
                pausedAtMs = 0L
                lastInEarCount = currentCount
                EarMediaAction.PLAY
            }
            EarMediaAction.NONE -> EarMediaAction.NONE
        }
    }

    fun onUserManualPlay() {
        resetPending()
        pausedByApp = false
        pausedAtMs = 0L
    }

    fun reset() {
        lastInEarCount = null
        resetPending()
        pausedByApp = false
        pausedAtMs = 0L
        minCountWhenPaused = 0
    }

    private fun resetPending() {
        pendingAction = EarMediaAction.NONE
        pendingConditionStartMs = null
    }
}
