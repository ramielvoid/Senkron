package com.example.ui.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Synthesizes a distinctive, pleasant double water-drop ("blup-blup") notification chime
 * completely on-device without requiring bundled audio files or extra permissions.
 */
class WaterDropSoundPlayer(private val context: Context) {

    private val sampleRate = 44_100
    private val pcmSamples: ShortArray by lazy { synthesizeDoubleBlup() }

    private fun synthesizeDoubleBlup(): ShortArray {
        val totalDurationSec = 0.285
        val totalSamples = (sampleRate * totalDurationSec).toInt()
        val output = ShortArray(totalSamples)

        // Droplet 1: warm upward bubble chirp (0 ms - 95 ms)
        addDroplet(
            buffer = output,
            startSec = 0.004,
            durationSec = 0.095,
            startFreqHz = 460.0,
            endFreqHz = 1120.0,
            amplitude = 0.72
        )

        // Droplet 2: brighter second "blup" echo (128 ms - 245 ms)
        addDroplet(
            buffer = output,
            startSec = 0.128,
            durationSec = 0.118,
            startFreqHz = 620.0,
            endFreqHz = 1480.0,
            amplitude = 0.58
        )

        return output
    }

    private fun addDroplet(
        buffer: ShortArray,
        startSec: Double,
        durationSec: Double,
        startFreqHz: Double,
        endFreqHz: Double,
        amplitude: Double
    ) {
        val startIdx = (startSec * sampleRate).toInt()
        val length = (durationSec * sampleRate).toInt()
        var phase = 0.0

        for (i in 0 until length) {
            val idx = startIdx + i
            if (idx >= buffer.size) break

            val t = i.toDouble() / length.toDouble()
            // Curved upward pitch sweep creates the characteristic liquid "blup" resonance
            val freq = startFreqHz + (endFreqHz - startFreqHz) * (t * t * 0.75 + t * 0.25)
            phase += (2.0 * PI * freq) / sampleRate

            // Smooth fast attack + natural bubble exponential decay
            val attack = (i.toDouble() / (sampleRate * 0.006)).coerceIn(0.0, 1.0)
            val decay = exp(-t * 4.4)
            val tailFade = if (t > 0.88) ((1.0 - t) / 0.12).coerceIn(0.0, 1.0) else 1.0
            val env = attack * decay * tailFade

            // Fundamental sine + subtle soft 2nd harmonic for glossy water tone
            val wave = sin(phase) * 0.84 + sin(phase * 2.0) * 0.16
            val sampleVal = (wave * env * amplitude * Short.MAX_VALUE).toInt()
            val mixed = (buffer[idx].toInt() + sampleVal).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            buffer[idx] = mixed.toShort()
        }
    }

    suspend fun play() {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager?.ringerMode == AudioManager.RINGER_MODE_SILENT) return

        withContext(Dispatchers.IO) {
            runCatching {
                val samples = pcmSamples
                val byteSize = samples.size * 2
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()

                val track = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(byteSize)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(samples, 0, samples.size)
                track.play()
                // Hold briefly until static buffer finishes playback, then release cleanly
                Thread.sleep(360L)
                track.stop()
                track.release()
            }
        }
    }
}
