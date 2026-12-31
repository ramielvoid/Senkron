package com.example.ui.player

import android.content.Context
import com.example.data.MediaUrlParser
import com.example.data.Room
import com.example.data.VideoSourceType

/**
 * Per-video local resume positions. Keys are derived from the media identity so a new video
 * always starts at 0:00 and returning to a previously watched video continues from its own spot.
 */
object PlaybackProgressStore {
    private const val PREFS_NAME = "senkron_playback_progress"
    private const val MIN_RESUME_MS = 3_000L
    private const val END_SKIP_MS = 3_000L

    private val YOUTUBE_URL_REGEX = Regex(
        "(?:youtube\\.com/(?:watch\\?(?:.*&)?v=|shorts/|embed/|live/|v/)|youtu\\.be/)([A-Za-z0-9_-]{11})",
        RegexOption.IGNORE_CASE
    )

    private fun extractYoutubeIdFromUrl(url: String): String? =
        YOUTUBE_URL_REGEX.find(url)?.groupValues?.getOrNull(1)

    fun keyFor(room: Room): String {
        val urlYoutubeId = MediaUrlParser.extractYouTubeId(room.mediaUrl)
            ?: extractYoutubeIdFromUrl(room.mediaUrl)
        val youtubeId = urlYoutubeId
            ?: room.youtubeId?.takeIf { MediaUrlParser.isSafeYouTubeId(it) }
        if (youtubeId != null) return "yt:$youtubeId"
        val title = room.mediaTitle.trim()
        if (title.isNotEmpty()) {
            return "media:${room.sourceTypeEnum.name}:$title"
        }
        return "url:${room.mediaUrl.trim()}"
    }

    /**
     * Uses the live room position when the room already carries one (joined mid-play, remote seek).
     * Otherwise falls back to the saved spot of this exact media key, and 0:00 for unseen media.
     */
    fun resumePositionMs(context: Context, room: Room, key: String): Long {
        val roomPos = room.estimatedPositionMs().coerceAtLeast(0L)
        if (roomPos >= MIN_RESUME_MS) return roomPos
        val saved = savedPositionMs(context, key)
        return if (saved >= MIN_RESUME_MS) saved else 0L
    }

    fun savedPositionMs(context: Context, key: String): Long {
        if (key.isBlank()) return 0L
        return runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(key, 0L)
        }.getOrDefault(0L)
    }

    fun savePosition(context: Context, key: String, positionMs: Long, durationMs: Long) {
        if (key.isBlank() || positionMs < 0L) return
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (durationMs > 0L && positionMs >= durationMs - END_SKIP_MS) {
                prefs.edit().remove(key).apply()
            } else {
                prefs.edit().putLong(key, positionMs).apply()
            }
        }
    }

    fun clear(context: Context, key: String) {
        if (key.isBlank()) return
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().remove(key).apply()
        }
    }
}
