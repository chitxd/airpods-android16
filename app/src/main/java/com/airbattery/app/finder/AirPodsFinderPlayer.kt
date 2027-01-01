package com.airbattery.app.finder

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.airbattery.app.model.FinderChannel
import kotlin.math.PI
import kotlin.math.sin

/**
 * Generates a high-visibility stereo Find My chime panned strictly to the
 * Left earbud, Right earbud, or both earbuds.
 */
class AirPodsFinderPlayer {
    @Volatile
    private var playingThread: Thread? = null

    @Volatile
    private var isPlaying: Boolean = false

    fun start(channel: FinderChannel) {
        stop()
        isPlaying = true
        val samples = buildChimeStereoPcm(channel)
        val thread = Thread({
            val minBuffer = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(samples.size * 2)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuffer)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: run {
                isPlaying = false
                return@Thread
            }

            try {
                track.play()
                while (isPlaying) {
                    val written = track.write(samples, 0, samples.size)
                    if (written < 0) break
                }
            } finally {
                runCatching {
                    track.pause()
                    track.flush()
                    track.release()
                }
                isPlaying = false
            }
        }, "AirPodsFinderPlayer")
        playingThread = thread
        thread.start()
    }

    fun stop() {
        isPlaying = false
        val t = playingThread
        playingThread = null
        if (t != null && t !== Thread.currentThread()) {
            t.interrupt()
            runCatching { t.join(250L) }
        }
    }

    private fun buildChimeStereoPcm(channel: FinderChannel): ShortArray {
        val totalFrames = (SAMPLE_RATE * 1.1).toInt()
        val stereo = ShortArray(totalFrames * 2)
        val leftGain = if (channel == FinderChannel.RIGHT) 0.0 else 0.85
        val rightGain = if (channel == FinderChannel.LEFT) 0.0 else 0.85

        for (i in 0 until totalFrames) {
            val t = i.toDouble() / SAMPLE_RATE
            val wave = when {
                t in 0.00..0.14 -> pulsedTone(t, 0.14, 2400.0)
                t in 0.19..0.33 -> pulsedTone(t - 0.19, 0.14, 3200.0)
                t in 0.38..0.52 -> pulsedTone(t - 0.38, 0.14, 2800.0)
                else -> 0.0
            }
            val sampleL = (wave * leftGain * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
            val sampleR = (wave * rightGain * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
            stereo[i * 2] = sampleL
            stereo[i * 2 + 1] = sampleR
        }
        return stereo
    }

    private fun pulsedTone(localT: Double, duration: Double, freqHz: Double): Double {
        val fade = 0.015
        val env = when {
            localT < fade -> localT / fade
            localT > duration - fade -> ((duration - localT) / fade).coerceAtLeast(0.0)
            else -> 1.0
        }
        return sin(2.0 * PI * freqHz * localT) * env
    }

    companion object {
        private const val SAMPLE_RATE = 44_100
    }
}
