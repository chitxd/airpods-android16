package com.airbattery.app.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.airbattery.app.model.CallStateKind
import com.airbattery.app.model.RingingSinglePressAction
import com.airbattery.app.notification.AirPodsNotificationListener

/**
 * Manages call audio routing to AirPods (Android 16 setCommunicationDevice API)
 * and translates Left/Right AirPods stem button presses into answering, rejecting,
 * or ending cellular and VoIP calls.
 */
class AirPodsCallManager(
    context: Context,
    private val shouldAutoRoute: () -> Boolean,
    private val shouldHandleStemButtons: () -> Boolean,
    private val getSinglePressAction: () -> RingingSinglePressAction,
    private val onCallStateChanged: (
        callState: CallStateKind,
        isRoutedToAirPods: Boolean,
        actionNote: String?
    ) -> Unit
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val telephonyManager = appContext.getSystemService(TelephonyManager::class.java)
    private val telecomManager = appContext.getSystemService(TelecomManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val interpreter = CallButtonInterpreter(DOUBLE_PRESS_WINDOW_MS)
    private var mediaSession: MediaSession? = null
    private var telephonyCallback: Any? = null
    private var isAudioCallbackRegistered = false
    private var currentCallState: CallStateKind = CallStateKind.IDLE
    private var isRoutedToAirPods: Boolean = false
    private var isRunningHfpTest: Boolean = false

    private val pendingSinglePressRunnable = Runnable {
        val action = interpreter.resolvePendingSinglePress(currentCallState, System.currentTimeMillis())
        if (action != CallControlAction.NONE) {
            executeCallAction(action)
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            if (currentCallState != CallStateKind.IDLE && shouldAutoRoute()) {
                routeCallAudioToAirPods()
            }
            notifyState(null)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshRoutingStatus()
            notifyState(null)
        }
    }

    fun start() {
        if (!isAudioCallbackRegistered && audioManager != null) {
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
            isAudioCallbackRegistered = true
        }
        registerTelephonyMonitorIfPermitted()
        refreshRoutingStatus()
    }

    fun stop() {
        mainHandler.removeCallbacks(pendingSinglePressRunnable)
        releaseMediaSession()
        unregisterTelephonyMonitor()
        if (isAudioCallbackRegistered && audioManager != null) {
            runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
            isAudioCallbackRegistered = false
        }
        clearCallAudioRouting()
    }

    fun hasPhonePermissions(): Boolean {
        val readPhone = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        val answerCalls = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ANSWER_PHONE_CALLS
        ) == PackageManager.PERMISSION_GRANTED
        return readPhone && answerCalls
    }

    fun hasReadPhoneState(): Boolean = ContextCompat.checkSelfPermission(
        appContext,
        Manifest.permission.READ_PHONE_STATE
    ) == PackageManager.PERMISSION_GRANTED

    fun hasAnswerPhoneCalls(): Boolean = ContextCompat.checkSelfPermission(
        appContext,
        Manifest.permission.ANSWER_PHONE_CALLS
    ) == PackageManager.PERMISSION_GRANTED

    fun refreshPermissions() {
        registerTelephonyMonitorIfPermitted()
        refreshRoutingStatus()
        notifyState(null)
    }

    /**
     * Routes voice call audio to AirPods via Bluetooth SCO (or BLE Headset fallback)
     * using Android 12+/16 AudioManager.setCommunicationDevice().
     */
    fun routeCallAudioToAirPods(): Boolean {
        val manager = audioManager ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val target = manager.availableCommunicationDevices.firstOrNull { device ->
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    device.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
            if (target != null) {
                val ok = runCatching { manager.setCommunicationDevice(target) }.getOrDefault(false)
                isRoutedToAirPods = ok
                return ok
            }
        }
        isRoutedToAirPods = false
        return false
    }

    fun clearCallAudioRouting() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { manager.clearCommunicationDevice() }
        }
        isRoutedToAirPods = false
    }

    /**
     * Performs a quick 2.5-second test routing a chime through AirPods HFP voice-call audio.
     */
    fun runHfpAudioTest() {
        if (isRunningHfpTest) return
        val manager = audioManager ?: return
        isRunningHfpTest = true

        val prevMode = manager.mode
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        val routed = routeCallAudioToAirPods()

        notifyState(
            if (routed) {
                "Đang kiểm tra loa thoại AirPods (HFP)…"
            } else {
                "Không tìm thấy thiết bị thoại Bluetooth SCO (hãy kiểm tra quyền Cuộc gọi trong Bluetooth)."
            }
        )

        if (routed) {
            mainHandler.postDelayed({
                runCatching {
                    val tone = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 80)
                    tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 450)
                    mainHandler.postDelayed({ runCatching { tone.release() } }, 600L)
                }
            }, 450L)
        }

        mainHandler.postDelayed({
            clearCallAudioRouting()
            manager.mode = if (currentCallState == CallStateKind.IDLE) AudioManager.MODE_NORMAL else prevMode
            isRunningHfpTest = false
            notifyState(
                if (routed) {
                    "Đã kiểm tra xong đường tiếng cuộc gọi HFP trên AirPods."
                } else {
                    "Kiểm tra thất bại: AirPods chưa kết nối cấu hình Cuộc gọi (HFP)."
                }
            )
        }, 2_600L)
    }

    fun triggerManualCallAction(accept: Boolean) {
        val action = if (accept) {
            CallControlAction.ANSWER
        } else {
            if (currentCallState == CallStateKind.RINGING) CallControlAction.REJECT else CallControlAction.END_CALL
        }
        executeCallAction(action)
    }

    private fun handleCallStateUpdate(newState: CallStateKind) {
        if (newState == currentCallState) return
        currentCallState = newState
        interpreter.clearPending()
        mainHandler.removeCallbacks(pendingSinglePressRunnable)

        when (newState) {
            CallStateKind.RINGING -> {
                if (shouldHandleStemButtons()) {
                    activateMediaSession()
                }
                if (shouldAutoRoute()) {
                    routeCallAudioToAirPods()
                }
                notifyState("Có cuộc gọi đến — Bóp thân tai nghe trái/phải để điều khiển.")
            }

            CallStateKind.OFFHOOK -> {
                if (shouldHandleStemButtons()) {
                    activateMediaSession()
                }
                if (shouldAutoRoute()) {
                    routeCallAudioToAirPods()
                }
                notifyState("Đang trong cuộc gọi — Bóp thân tai nghe để kết thúc.")
            }

            CallStateKind.IDLE -> {
                releaseMediaSession()
                if (!isRunningHfpTest) {
                    clearCallAudioRouting()
                }
                notifyState(null)
            }
        }
    }

    private fun activateMediaSession() {
        if (mediaSession != null) return
        val session = MediaSession(appContext, "AirPodsCallControl").apply {
            setPlaybackToLocal(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_PLAY or
                            PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT or
                            PlaybackState.ACTION_STOP
                    )
                    .setState(PlaybackState.STATE_PLAYING, 0L, 1.0f)
                    .build()
            )
            setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    val event = IntentCompat.getParcelableExtra(
                        mediaButtonIntent,
                        Intent.EXTRA_KEY_EVENT,
                        KeyEvent::class.java
                    ) ?: return super.onMediaButtonEvent(mediaButtonIntent)

                    if (event.action != KeyEvent.ACTION_DOWN) return true
                    val mapped = mapKeyCodeToStemEvent(event.keyCode) ?: return super.onMediaButtonEvent(mediaButtonIntent)
                    handleStemEvent(mapped)
                    return true
                }

                override fun onSkipToNext() {
                    handleStemEvent(StemButtonEvent.DOUBLE_OR_NEXT)
                }

                override fun onPause() {
                    handleStemEvent(StemButtonEvent.SINGLE_OR_HOOK)
                }

                override fun onStop() {
                    handleStemEvent(StemButtonEvent.EXPLICIT_END)
                }
            }, mainHandler)
            isActive = true
        }
        mediaSession = session
    }

    private fun releaseMediaSession() {
        mediaSession?.let { session ->
            runCatching {
                session.isActive = false
                session.release()
            }
        }
        mediaSession = null
    }

    private fun mapKeyCodeToStemEvent(keyCode: Int): StemButtonEvent? = when (keyCode) {
        KeyEvent.KEYCODE_HEADSETHOOK,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE -> StemButtonEvent.SINGLE_OR_HOOK
        KeyEvent.KEYCODE_MEDIA_NEXT -> StemButtonEvent.DOUBLE_OR_NEXT
        KeyEvent.KEYCODE_CALL -> StemButtonEvent.EXPLICIT_CALL
        KeyEvent.KEYCODE_ENDCALL,
        KeyEvent.KEYCODE_MEDIA_STOP -> StemButtonEvent.EXPLICIT_END
        else -> null
    }

    private fun handleStemEvent(event: StemButtonEvent) {
        if (!shouldHandleStemButtons()) return
        val now = System.currentTimeMillis()
        mainHandler.removeCallbacks(pendingSinglePressRunnable)

        val immediateAction = interpreter.onButtonEvent(
            event = event,
            callState = currentCallState,
            singlePressAction = getSinglePressAction(),
            nowMs = now
        )

        if (immediateAction != CallControlAction.NONE) {
            executeCallAction(immediateAction)
        } else if (interpreter.hasPendingSinglePress()) {
            mainHandler.postDelayed(pendingSinglePressRunnable, DOUBLE_PRESS_WINDOW_MS + 30L)
        }
    }

    @SuppressLint("MissingPermission")
    private fun executeCallAction(action: CallControlAction) {
        when (action) {
            CallControlAction.ANSWER -> {
                var handled = false
                if (hasAnswerPhoneCalls()) {
                    handled = runCatching {
                        @Suppress("DEPRECATION")
                        telecomManager?.acceptRingingCall()
                        true
                    }.getOrDefault(false)
                }
                val voipHandled = AirPodsNotificationListener.activeInstance
                    ?.triggerCallNotificationAction(accept = true) == true
                notifyState(
                    when {
                        handled || voipHandled -> "Đã gửi lệnh NHẬN cuộc gọi từ tai nghe."
                        else -> "Không thể nhận cuộc gọi (cần cấp quyền Điện thoại hoặc Truy cập thông báo cho VoIP)."
                    }
                )
            }

            CallControlAction.REJECT,
            CallControlAction.END_CALL -> {
                var handled = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && hasAnswerPhoneCalls()) {
                    handled = runCatching {
                        @Suppress("DEPRECATION")
                        telecomManager?.endCall() == true
                    }.getOrDefault(false)
                }
                val voipHandled = AirPodsNotificationListener.activeInstance
                    ?.triggerCallNotificationAction(accept = false) == true
                val label = if (action == CallControlAction.REJECT) "TỪ CHỐI" else "KẾT THÚC"
                notifyState(
                    when {
                        handled || voipHandled -> "Đã gửi lệnh $label cuộc gọi từ tai nghe."
                        else -> "Android 16/OEM chặn lệnh $label trực tiếp cho cuộc gọi thường. Hãy dùng nút bóp thân gốc của AirPods hoặc cấp Truy cập thông báo cho VoIP."
                    }
                )
            }

            CallControlAction.NONE -> Unit
        }
    }

    private fun refreshRoutingStatus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val active = manager.communicationDevice
            isRoutedToAirPods = active != null && (
                active.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    active.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                )
        }
    }

    private fun registerTelephonyMonitorIfPermitted() {
        if (!hasReadPhoneState() || telephonyManager == null) return
        if (telephonyCallback != null) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) {
                    val mapped = when (state) {
                        TelephonyManager.CALL_STATE_RINGING -> CallStateKind.RINGING
                        TelephonyManager.CALL_STATE_OFFHOOK -> CallStateKind.OFFHOOK
                        else -> CallStateKind.IDLE
                    }
                    handleCallStateUpdate(mapped)
                }
            }
            try {
                telephonyManager.registerTelephonyCallback(appContext.mainExecutor, cb)
                telephonyCallback = cb
            } catch (_: SecurityException) {
                telephonyCallback = null
            }
        }
    }

    private fun unregisterTelephonyMonitor() {
        val cb = telephonyCallback ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (cb is TelephonyCallback) {
                runCatching { telephonyManager?.unregisterTelephonyCallback(cb) }
            }
        }
        telephonyCallback = null
    }

    private fun notifyState(note: String?) {
        onCallStateChanged(currentCallState, isRoutedToAirPods, note)
    }

    companion object {
        private const val DOUBLE_PRESS_WINDOW_MS = 600L
    }
}
