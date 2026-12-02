package com.genjur.stokityrobot

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.sin

/**
 * Locally generated alert tones. AudioTrack with alarm/sonification attributes
 * avoids relying on ToneGenerator's device-specific tone routing.
 */
object SignalSound {
    const val PREFS = "genjur_signal_sound"
    const val KEY_ENABLED = "enabled"
    const val KEY_VOLUME = "volume"

    private const val SAMPLE_RATE = 22050
    private val handler = Handler(Looper.getMainLooper())
    private var audioTrack: AudioTrack? = null

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun volume(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_VOLUME, 80).coerceIn(0, 100)

    fun play(context: Context, direction: String) {
        if (!isEnabled(context)) return
        playTone(volume(context), direction)
    }

    /** Returns true only when Android accepted and started playback. */
    fun preview(context: Context, direction: String): Boolean =
        playTone(volume(context), direction)

    private fun playTone(level: Int, direction: String): Boolean {
        if (level <= 0) return false
        val normalized = direction.uppercase()
        if (normalized != "BUY" && normalized != "SELL") return false

        return try {
            release()
            val segments = if (normalized == "BUY") {
                listOf(Triple(880.0, 180, 0), Triple(0.0, 90, 0), Triple(1046.5, 240, 0))
            } else {
                listOf(Triple(440.0, 520, 0))
            }
            val totalSamples = segments.sumOf { it.second } * SAMPLE_RATE / 1000
            val samples = ShortArray(totalSamples)
            var offset = 0
            for ((frequency, durationMs, _) in segments) {
                val count = durationMs * SAMPLE_RATE / 1000
                if (frequency > 0.0) {
                    val amplitude = (Short.MAX_VALUE * (level / 100.0) * 0.72).toInt()
                    for (i in 0 until count) {
                        val fadeIn = (i / (SAMPLE_RATE * 0.012)).coerceIn(0.0, 1.0)
                        val fadeOut = ((count - i) / (SAMPLE_RATE * 0.018)).coerceIn(0.0, 1.0)
                        val envelope = minOf(fadeIn, fadeOut)
                        val wave = sin(2.0 * PI * frequency * i / SAMPLE_RATE)
                        samples[offset + i] = (amplitude * envelope * wave).toInt().toShort()
                    }
                }
                offset += count
            }

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(samples.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            val written = track.write(samples, 0, samples.size)
            if (written <= 0) {
                track.release()
                return false
            }
            audioTrack = track
            track.play()
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                release()
                return false
            }
            handler.postDelayed({ if (audioTrack === track) release() }, segments.sumOf { it.second }.toLong() + 250L)
            true
        } catch (_: Exception) {
            release()
            false
        }
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        audioTrack?.let { track ->
            runCatching { if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop() }
            runCatching { track.release() }
        }
        audioTrack = null
    }
}
