package com.airbattery.app

import com.airbattery.app.media.EarDetectionStateMachine
import com.airbattery.app.media.EarMediaAction
import com.airbattery.app.model.EarDetectionMode
import org.junit.Assert.assertEquals
import org.junit.Test

class EarDetectionStateMachineTest {

    @Test
    fun pauseOnOneRemoved_debouncesAndResumesWhenPutBack() {
        val sm = EarDetectionStateMachine(defaultDebounceMs = 1_200L, resumeWindowMs = 60_000L)

        // Initial wearing both pods
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(true, true, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, false, 1_000L)
        )

        // One pod removed: not enough debounce yet
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(true, false, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, false, 2_000L)
        )
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(true, false, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, false, 2_800L)
        )

        // Past debounce -> PAUSE
        assertEquals(
            EarMediaAction.PAUSE,
            sm.onSample(true, false, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, false, 3_300L)
        )

        // Pod placed back in ear while music is paused -> wait debounce -> PLAY
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(true, true, EarDetectionMode.PAUSE_ON_ONE_REMOVED, false, false, 5_000L)
        )
        assertEquals(
            EarMediaAction.PLAY,
            sm.onSample(true, true, EarDetectionMode.PAUSE_ON_ONE_REMOVED, false, false, 6_300L)
        )
    }

    @Test
    fun pauseOnBothRemoved_ignoresSingleRemoval() {
        val sm = EarDetectionStateMachine(defaultDebounceMs = 1_000L, resumeWindowMs = 60_000L)
        sm.onSample(true, true, EarDetectionMode.PAUSE_ON_BOTH_REMOVED, true, false, 0L)

        // Removing only one pod must NOT pause
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(true, false, EarDetectionMode.PAUSE_ON_BOTH_REMOVED, true, false, 500L)
        )
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(true, false, EarDetectionMode.PAUSE_ON_BOTH_REMOVED, true, false, 2_000L)
        )

        // Removing both pods pauses after debounce
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(false, false, EarDetectionMode.PAUSE_ON_BOTH_REMOVED, true, false, 3_000L)
        )
        assertEquals(
            EarMediaAction.PAUSE,
            sm.onSample(false, false, EarDetectionMode.PAUSE_ON_BOTH_REMOVED, true, false, 4_100L)
        )

        // Putting one pod back resumes after debounce
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(false, true, EarDetectionMode.PAUSE_ON_BOTH_REMOVED, false, false, 6_000L)
        )
        assertEquals(
            EarMediaAction.PLAY,
            sm.onSample(false, true, EarDetectionMode.PAUSE_ON_BOTH_REMOVED, false, false, 7_100L)
        )
    }

    @Test
    fun ignoresChangesDuringActiveCallOrOffMode() {
        val sm = EarDetectionStateMachine(defaultDebounceMs = 500L)
        sm.onSample(true, true, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, true, 0L)
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(false, false, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, true, 2_000L)
        )

        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(false, false, EarDetectionMode.OFF, true, false, 5_000L)
        )
    }

    @Test
    fun fastDebounceMode_reactsWithin350ms() {
        val sm = EarDetectionStateMachine(defaultDebounceMs = 1_200L)
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(true, true, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, false, 1_000L, debounceMs = 350L)
        )
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(true, false, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, false, 1_200L, debounceMs = 350L)
        )
        assertEquals(
            EarMediaAction.PAUSE,
            sm.onSample(true, false, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, false, 1_560L, debounceMs = 350L)
        )
    }

    @Test
    fun instantDebounceAndManualPlayOverride_workCorrectly() {
        val sm = EarDetectionStateMachine(defaultDebounceMs = 1_200L)
        sm.onSample(true, true, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, false, 1_000L, debounceMs = 150L)
        sm.onSample(true, false, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, false, 1_050L, debounceMs = 150L)
        assertEquals(
            EarMediaAction.PAUSE,
            sm.onSample(true, false, EarDetectionMode.PAUSE_ON_ONE_REMOVED, true, false, 1_210L, debounceMs = 150L)
        )

        // User manually presses Play while 1 bud is still out -> clears pausedByApp so putting bud back doesn't double-play
        sm.onUserManualPlay()
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(true, true, EarDetectionMode.PAUSE_ON_ONE_REMOVED, false, false, 2_000L, debounceMs = 150L)
        )
        assertEquals(
            EarMediaAction.NONE,
            sm.onSample(true, true, EarDetectionMode.PAUSE_ON_ONE_REMOVED, false, false, 2_500L, debounceMs = 150L)
        )
    }
}
