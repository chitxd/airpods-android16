package com.airbattery.app.media

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.EarDetectionMode

/**
 * Applies Automatic Ear Detection by sending Play/Pause media key events
 * when AirPods are removed from or placed back into the ears.
 */
class EarDetectionController(context: Context) {
    private val audioManager: AudioManager? =
        context.applicationContext.getSystemService(AudioManager::class.java)
    private val stateMachine = EarDetectionStateMachine()

    fun onStatusUpdate(
        status: AirPodsStatus,
        mode: EarDetectionMode,
        isCallActive: Boolean,
        debounceMs: Long = 350L,
        nowMs: Long = status.timestampMs
    ): EarMediaAction {
        val manager = audioManager ?: return EarMediaAction.NONE
        val action = stateMachine.onSample(
            inEarLeft = status.left.isInEar,
            inEarRight = status.right.isInEar,
            mode = mode,
            isMusicActive = manager.isMusicActive,
            isCallActive = isCallActive,
            nowMs = nowMs,
            debounceMs = debounceMs
        )

        when (action) {
            EarMediaAction.PAUSE -> dispatchMediaKey(manager, KeyEvent.KEYCODE_MEDIA_PAUSE)
            EarMediaAction.PLAY -> dispatchMediaKey(manager, KeyEvent.KEYCODE_MEDIA_PLAY)
            EarMediaAction.NONE -> Unit
        }
        return action
    }

    fun reset() {
        stateMachine.reset()
    }

    private fun dispatchMediaKey(manager: AudioManager, keyCode: Int) {
        val eventTime = SystemClock.uptimeMillis()
        val down = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0)
        val up = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0)
        manager.dispatchMediaKeyEvent(down)
        manager.dispatchMediaKeyEvent(up)
    }
}
