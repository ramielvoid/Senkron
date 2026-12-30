package com.example.ui.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Generates a cached single crisp chime WAV in app cache and plays it via MediaPlayer
 * on USAGE_MEDIA so notification sounds are always reliably audible on speakers,
 * headphones, and Bluetooth — even when the device ringer is on silent or vibrate.
 */
class WaterDropSoundPlayer(private val context: Context) {

    private val sampleRate = 44_100
    private val activePlayers = Collections.synchronizedSet(mutableSetOf<MediaPlayer>())

    private val chimeFile: File? by lazy {
        runCatching {
            val file = File(context.cacheDir, "senkron_chime_v2.wav")
            if (!file.exists() || file.length() < 1000L) {
                val wavBytes = buildChimeWavBytes()
                FileOutputStream(file).use { out -> out.write(wavBytes) }
            }
            file
        }.getOrNull()
    }

    private fun buildChimeWavBytes(): ByteArray {
        val durationSec = 0.30
        val numSamples = (sampleRate * durationSec).toInt()
        val pcmBytes = ByteArray(numSamples * 2)
        val pcmBuffer = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)

        var phaseMain = 0.0
        var phaseFifth = 0.0
        var phaseOctave = 0.0

        for (i in 0 until numSamples) {
            val t = i.toDouble() / numSamples.toDouble()

            // Crisp single liquid chime settling immediately into C6 (1046.5 Hz)
            val onset = (i.toDouble() / (sampleRate * 0.015)).coerceIn(0.0, 1.0)
            val glide = onset * onset
            val mainFreq = 860.0 + (1046.5 - 860.0) * glide
            val fifthFreq = 1567.98
            val octaveFreq = 2093.0

            phaseMain += (2.0 * PI * mainFreq) / sampleRate
            phaseFifth += (2.0 * PI * fifthFreq) / sampleRate
            phaseOctave += (2.0 * PI * octaveFreq) / sampleRate

            val attack = (i.toDouble() / (sampleRate * 0.004)).coerceIn(0.0, 1.0)
            val tailFade = if (t > 0.85) ((1.0 - t) / 0.15).coerceIn(0.0, 1.0) else 1.0

            val mainWave = sin(phaseMain) * exp(-t * 3.8) * 0.72
            val fifthWave = sin(phaseFifth) * exp(-t * 6.4) * 0.18
            val octaveWave = sin(phaseOctave) * exp(-t * 9.5) * 0.10

            val sample = (mainWave + fifthWave + octaveWave) * attack * tailFade * 0.96
            val pcmSample = (sample * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            pcmBuffer.putShort(pcmSample)
        }

        val dataSize = pcmBytes.size
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // AudioFormat PCM
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2) // ByteRate
            putShort(2) // BlockAlign
            putShort(16) // BitsPerSample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        return ByteArrayOutputStream(44 + dataSize).apply {
            write(header)
            write(pcmBytes)
        }.toByteArray()
    }

    suspend fun play() {
        withContext(Dispatchers.IO) {
            val file = chimeFile
            val playedWithMediaPlayer = if (file != null && file.exists()) {
                runCatching {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()

                    val mp = MediaPlayer()
                    activePlayers.add(mp)
                    mp.setAudioAttributes(attrs)
                    mp.setDataSource(file.absolutePath)
                    mp.setVolume(1.0f, 1.0f)
                    mp.isLooping = false
                    mp.setOnCompletionListener { player ->
                        activePlayers.remove(player)
                        runCatching { player.release() }
                    }
                    mp.setOnErrorListener { player, _, _ ->
                        activePlayers.remove(player)
                        runCatching { player.release() }
                        true
                    }
                    mp.prepare()
                    mp.start()
                    true
                }.getOrDefault(false)
            } else {
                false
            }

            if (!playedWithMediaPlayer) {
                playFallbackTone()
            }
        }
    }

    private suspend fun playFallbackTone() {
        var tg: ToneGenerator? = null
        try {
            tg = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 180)
            delay(260L)
        } catch (_: Throwable) {
            // Ignore audio device errors cleanly
        } finally {
            runCatching { tg?.release() }
        }
    }
}
