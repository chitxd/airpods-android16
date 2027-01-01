package com.airbattery.app.notification

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

/**
 * Announces notifications and incoming callers through AirPods using Text-to-Speech
 * with transient audio ducking so music lowers smoothly while speaking.
 */
class SpeechAnnouncer(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    private var tts: TextToSpeech? = null
    private var isReady: Boolean = false
    private var pendingText: String? = null
    private var activeFocusRequest: AudioFocusRequest? = null

    private val speechAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private fun ensureInitialized() {
        if (tts != null) return
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val viLocale = Locale("vi", "VN")
                val result = engine.setLanguage(viLocale)
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.language = Locale.getDefault()
                }
                engine.setAudioAttributes(speechAttributes)
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        abandonFocus()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        abandonFocus()
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        abandonFocus()
                    }
                })
                isReady = true
                pendingText?.let { queued ->
                    pendingText = null
                    speakInternal(queued)
                }
            }
        }
    }

    fun speak(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        ensureInitialized()
        if (!isReady) {
            pendingText = cleaned
            return
        }
        speakInternal(cleaned)
    }

    fun shutdown() {
        abandonFocus()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        isReady = false
        pendingText = null
    }

    private fun speakInternal(text: String) {
        requestDuckingFocus()
        val utteranceId = UUID.randomUUID().toString()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    private fun requestDuckingFocus() {
        val manager = audioManager ?: return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(speechAttributes)
            .setOnAudioFocusChangeListener { }
            .build()
        activeFocusRequest = request
        manager.requestAudioFocus(request)
    }

    private fun abandonFocus() {
        val manager = audioManager ?: return
        val request = activeFocusRequest ?: return
        manager.abandonAudioFocusRequest(request)
        activeFocusRequest = null
    }
}
