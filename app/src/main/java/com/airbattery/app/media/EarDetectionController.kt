package com.airbattery.app.media

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.EarDetectionMode
import com.airbattery.app.notification.AirPodsNotificationListener

/**
 * Applies Automatic Ear Detection with LibrePods-inspired ultra-fast media control:
 *  - Fast path: direct MediaSessionManager transportControls.pause()/play() (when Notification Listener is enabled)
 *  - Fallback: AudioManager.dispatchMediaKeyEvent()
 *  - Tracks AudioPlaybackCallback + 800ms self-action window so manual Play actions are respected.
 */
class EarDetectionController(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager: AudioManager? =
        appContext.getSystemService(AudioManager::class.java)
    private val mediaSessionManager: MediaSessionManager? =
        appContext.getSystemService(MediaSessionManager::class.java)
    private val listenerComponent = ComponentName(appContext, AirPodsNotificationListener::class.java)
    private val stateMachine = EarDetectionStateMachine()

    @Volatile
    private var lastSelfActionElapsedMs: Long = 0L

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastSelfActionElapsedMs < SELF_ACTION_IGNORE_MS) return
            if (audioManager?.isMusicActive == true) {
                stateMachine.onUserManualPlay()
            }
        }
    }

    init {
        runCatching {
            audioManager?.registerAudioPlaybackCallback(
                playbackCallback,
                Handler(Looper.getMainLooper())
            )
        }
    }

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
            EarMediaAction.PAUSE -> {
                lastSelfActionElapsedMs = SystemClock.elapsedRealtime()
                if (!tryDirectMediaSessionControl(pause = true)) {
                    dispatchMediaKey(manager, KeyEvent.KEYCODE_MEDIA_PAUSE)
                }
            }
            EarMediaAction.PLAY -> {
                lastSelfActionElapsedMs = SystemClock.elapsedRealtime()
                if (!tryDirectMediaSessionControl(pause = false)) {
                    dispatchMediaKey(manager, KeyEvent.KEYCODE_MEDIA_PLAY)
                }
            }
            EarMediaAction.NONE -> Unit
        }
        return action
    }

    fun reset() {
        stateMachine.reset()
    }

    fun release() {
        runCatching {
            audioManager?.unregisterAudioPlaybackCallback(playbackCallback)
        }
    }

    private fun tryDirectMediaSessionControl(pause: Boolean): Boolean {
        val sessionManager = mediaSessionManager ?: return false
        return try {
            val sessions = sessionManager.getActiveSessions(listenerComponent)
            if (sessions.isEmpty()) return false
            val target = if (pause) {
                sessions.firstOrNull {
                    it.playbackState?.state == PlaybackState.STATE_PLAYING ||
                        it.playbackState?.state == PlaybackState.STATE_BUFFERING
                }
            } else {
                sessions.firstOrNull {
                    it.playbackState?.state == PlaybackState.STATE_PAUSED ||
                        it.playbackState?.state == PlaybackState.STATE_STOPPED
                } ?: sessions.firstOrNull()
            } ?: return false

            if (pause) {
                target.transportControls.pause()
            } else {
                target.transportControls.play()
            }
            true
        } catch (_: SecurityException) {
            // Notification Listener permission not enabled; fall back to media key dispatch.
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun dispatchMediaKey(manager: AudioManager, keyCode: Int) {
        val eventTime = SystemClock.uptimeMillis()
        val down = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0)
        val up = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0)
        manager.dispatchMediaKeyEvent(down)
        manager.dispatchMediaKeyEvent(up)
    }

    companion object {
        private const val SELF_ACTION_IGNORE_MS = 800L
    }
}
