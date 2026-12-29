package com.example.data

import android.net.Uri
import java.util.Locale

data class ParsedMedia(
    val sourceType: VideoSourceType,
    val canonicalUrl: String,
    val title: String,
    val youtubeId: String? = null
)

data class SampleStream(
    val title: String,
    val url: String,
    val sourceType: VideoSourceType,
    val badge: String,
    val youtubeId: String? = null
)

object MediaUrlParser {

    private val YOUTUBE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")
    private val YOUTUBE_WATCH_PATH_REGEX = Regex("^/(?:embed|shorts|live|v)/([a-zA-Z0-9_-]{11})")

    /**
     * Real open-license public test videos (Blender Foundation & Google sample streams)
     * plus a YouTube stream so users can immediately try synchronized playback.
     */
    val quickSamples: List<SampleStream> = listOf(
        SampleStream(
            title = "Big Buck Bunny (MP4)",
            url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
            sourceType = VideoSourceType.DIRECT,
            badge = "MP4"
        ),
        SampleStream(
            title = "Sintel (MP4)",
            url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4",
            sourceType = VideoSourceType.DIRECT,
            badge = "MP4"
        ),
        SampleStream(
            title = "Tears of Steel (HLS)",
            url = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            sourceType = VideoSourceType.DIRECT,
            badge = "HLS"
        ),
        SampleStream(
            title = "Me at the zoo (YouTube)",
            url = "https://www.youtube.com/watch?v=jNQXAC9IVRw",
            sourceType = VideoSourceType.YOUTUBE,
            badge = "YT",
            youtubeId = "jNQXAC9IVRw"
        )
    )

    fun extractYouTubeId(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (YOUTUBE_ID_REGEX.matches(trimmed)) return trimmed

        val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }

        val uri = runCatching { Uri.parse(normalized) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.")?.removePrefix("m.")
            ?: return null

        return when (host) {
            "youtu.be" -> {
                val id = uri.pathSegments.firstOrNull()
                id?.takeIf { YOUTUBE_ID_REGEX.matches(it) }
            }
            "youtube.com", "youtube-nocookie.com", "music.youtube.com" -> {
                val vParam = uri.getQueryParameter("v")
                if (vParam != null && YOUTUBE_ID_REGEX.matches(vParam)) {
                    vParam
                } else {
                    val path = uri.encodedPath ?: return null
                    YOUTUBE_WATCH_PATH_REGEX.find(path)?.groupValues?.getOrNull(1)
                }
            }
            else -> null
        }
    }

    fun parse(rawUrl: String, customTitle: String = ""): Result<ParsedMedia> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Lütfen bir video bağlantısı girin."))
        }

        val ytId = extractYouTubeId(trimmed)
        if (ytId != null) {
            val safeTitle = customTitle.trim().ifBlank { "YouTube Videosu ($ytId)" }.take(160)
            return Result.success(
                ParsedMedia(
                    sourceType = VideoSourceType.YOUTUBE,
                    canonicalUrl = "https://www.youtube.com/watch?v=$ytId",
                    title = safeTitle,
                    youtubeId = ytId
                )
            )
        }

        val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val uri = runCatching { Uri.parse(normalized) }.getOrNull()
        val scheme = uri?.scheme?.lowercase(Locale.ROOT)
        val host = uri?.host
        if (uri == null || (scheme != "http" && scheme != "https") || host.isNullOrBlank() || !host.contains(".")) {
            return Result.failure(
                IllegalArgumentException("Geçerli bir YouTube veya direkt video (MP4/HLS) bağlantısı girin.")
            )
        }

        if (normalized.length > 2000) {
            return Result.failure(IllegalArgumentException("Video bağlantısı çok uzun."))
        }

        val guessedName = uri.lastPathSegment
            ?.substringBefore("?")
            ?.takeIf { it.isNotBlank() }
            ?: host
        val safeTitle = customTitle.trim().ifBlank { guessedName }.take(160)

        return Result.success(
            ParsedMedia(
                sourceType = VideoSourceType.DIRECT,
                canonicalUrl = normalized,
                title = safeTitle,
                youtubeId = null
            )
        )
    }

    fun isSafeYouTubeId(id: String?): Boolean {
        return id != null && YOUTUBE_ID_REGEX.matches(id)
    }

    fun youtubeThumbnailUrl(youtubeId: String?): String? {
        return youtubeId?.takeIf { YOUTUBE_ID_REGEX.matches(it) }
            ?.let { "https://img.youtube.com/vi/$it/hqdefault.jpg" }
    }

    fun formatDuration(positionMs: Long): String {
        val totalSeconds = (positionMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
        }
    }
}
