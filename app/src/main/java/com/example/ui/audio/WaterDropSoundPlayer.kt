package com.example.ui.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Collections

/**
 * Plays the bundled notification chime (res/raw/notification_sound.mp3) via MediaPlayer
 * on USAGE_MEDIA so message notifications are reliably audible on speakers, headphones,
 * and Bluetooth even when the device ringer is on silent or vibrate.
 */
class WaterDropSoundPlayer(private val context: Context) {

    private val activePlayers = Collections.synchronizedSet(mutableSetOf<MediaPlayer>())

    suspend fun play() {
        withContext(Dispatchers.IO) {
            val playedWithMediaPlayer = runCatching {
                val afd = context.resources.openRawResourceFd(R.raw.notification_sound)
                    ?: return@runCatching false
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()

                val mp = MediaPlayer()
                activePlayers.add(mp)
                try {
                    mp.setAudioAttributes(attrs)
                    mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                } finally {
                    runCatching { afd.close() }
                }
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

            if (!playedWithMediaPlayer) {
                playFallbackTone()
            }
        }
    }

    fun release() {
        val snapshot = synchronized(activePlayers) {
            activePlayers.toList().also { activePlayers.clear() }
        }
        snapshot.forEach { player ->
            runCatching {
                if (player.isPlaying) {
                    player.stop()
                }
            }
            runCatching { player.release() }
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
