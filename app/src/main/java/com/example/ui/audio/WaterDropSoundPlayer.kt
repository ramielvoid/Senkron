package com.example.ui.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Synthesizes a single, crisp, pleasant chime/ping notification sound
 * on-device without bundled audio files or extra permissions.
 */
class WaterDropSoundPlayer(private val context: Context) {

    private val sampleRate = 44_100
    private val pcmSamples: ShortArray by lazy { synthesizeSingleChime() }

    private fun synthesizeSingleChime(): ShortArray {
        val durationSec = 0.24
        val totalSamples = (sampleRate * durationSec).toInt()
        val output = ShortArray(totalSamples)
        var phaseMain = 0.0
        var phaseFifth = 0.0
        var phaseOctave = 0.0

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / totalSamples.toDouble()

            // Slight liquid pop at onset settling immediately into a clean C6 chime (1046.5 Hz)
            val onsetGlide = (i.toDouble() / (sampleRate * 0.018)).coerceIn(0.0, 1.0)
            val glideCurve = onsetGlide * onsetGlide
            val mainFreq = 860.0 + (1046.5 - 860.0) * glideCurve
            val fifthFreq = 1567.98
            val octaveFreq = 2093.0

            phaseMain += (2.0 * PI * mainFreq) / sampleRate
            phaseFifth += (2.0 * PI * fifthFreq) / sampleRate
            phaseOctave += (2.0 * PI * octaveFreq) / sampleRate

            val attack = (i.toDouble() / (sampleRate * 0.004)).coerceIn(0.0, 1.0)
            val tailFade = if (t > 0.85) ((1.0 - t) / 0.15).coerceIn(0.0, 1.0) else 1.0

            val mainWave = sin(phaseMain) * exp(-t * 5.0) * 0.72
            val fifthWave = sin(phaseFifth) * exp(-t * 7.8) * 0.18
            val octaveWave = sin(phaseOctave) * exp(-t * 11.0) * 0.10

            val sample = (mainWave + fifthWave + octaveWave) * attack * tailFade * 0.82
            output[i] = (sample * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }

        return output
    }

    suspend fun play() {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager?.ringerMode == AudioManager.RINGER_MODE_SILENT) return

        withContext(Dispatchers.IO) {
            var track: AudioTrack? = null
            try {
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

                track = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(byteSize)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(samples, 0, samples.size)
                track.play()
                delay(300L)
            } catch (_: Throwable) {
                // Ignore audio output errors cleanly
            } finally {
                runCatching {
                    track?.stop()
                    track?.release()
                }
            }
        }
    }
}
