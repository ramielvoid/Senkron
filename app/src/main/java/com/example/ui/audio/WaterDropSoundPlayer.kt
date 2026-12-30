package com.example.ui.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Synthesizes a single, crisp, pleasant chime/ping notification sound
 * on-device and plays it via the media audio stream so users hear it clearly
 * while watching videos even when the phone ringer is on silent or vibrate.
 */
class WaterDropSoundPlayer(
    @Suppress("UNUSED_PARAMETER") private val context: Context
) {

    private val sampleRate = 44_100
    private val pcmSamples: ShortArray by lazy { synthesizeSingleChime() }

    private fun synthesizeSingleChime(): ShortArray {
        val durationSec = 0.28
        val totalSamples = (sampleRate * durationSec).toInt()
        val output = ShortArray(totalSamples)
        var phaseMain = 0.0
        var phaseFifth = 0.0
        var phaseOctave = 0.0

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / totalSamples.toDouble()

            // Crisp single glass/bubble chime settling cleanly into B5 (987.77 Hz)
            val onsetGlide = (i.toDouble() / (sampleRate * 0.014)).coerceIn(0.0, 1.0)
            val glideCurve = onsetGlide * onsetGlide
            val mainFreq = 820.0 + (987.77 - 820.0) * glideCurve
            val fifthFreq = 1479.98
            val octaveFreq = 1975.53

            phaseMain += (2.0 * PI * mainFreq) / sampleRate
            phaseFifth += (2.0 * PI * fifthFreq) / sampleRate
            phaseOctave += (2.0 * PI * octaveFreq) / sampleRate

            val attack = (i.toDouble() / (sampleRate * 0.004)).coerceIn(0.0, 1.0)
            val tailFade = if (t > 0.86) ((1.0 - t) / 0.14).coerceIn(0.0, 1.0) else 1.0

            val mainWave = sin(phaseMain) * exp(-t * 4.2) * 0.72
            val fifthWave = sin(phaseFifth) * exp(-t * 6.8) * 0.18
            val octaveWave = sin(phaseOctave) * exp(-t * 10.0) * 0.10

            val sample = (mainWave + fifthWave + octaveWave) * attack * tailFade * 0.95
            output[i] = (sample * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }

        return output
    }

    suspend fun play() {
        withContext(Dispatchers.IO) {
            var track: AudioTrack? = null
            try {
                val samples = pcmSamples
                val byteSize = samples.size * 2
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(byteSize)

                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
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
                    .setBufferSizeInBytes(maxOf(byteSize, minBuf))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                if (track.state != AudioTrack.STATE_INITIALIZED) return@withContext
                track.write(samples, 0, samples.size)
                track.setVolume(1.0f)
                track.play()
                delay(360L)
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
