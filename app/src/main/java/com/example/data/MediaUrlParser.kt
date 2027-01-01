package com.example.data

import android.net.Uri
import java.util.Locale

data class ParsedMedia(
    val sourceType: VideoSourceType,
    val canonicalUrl: String,
    val title: String,
    val youtubeId: String? = null,
    val channel: String? = null,
    val durationSeconds: Long = 0L,
    val description: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val isLive: Boolean = false,
    val backdropUrl: String? = null,
    val posterUrl: String? = null
)

object MediaUrlParser {

    private val YOUTUBE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")
    private val YOUTUBE_WATCH_PATH_REGEX = Regex("^/(?:embed|shorts|live|v)/([a-zA-Z0-9_-]{11})")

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
            val safeTitle = customTitle.trim().ifBlank { "YouTube videosu" }.take(160)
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
                IllegalArgumentException("Geçerli bir video bağlantısı girin.")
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

    private val ROOM_CODE_EXACT_REGEX = Regex("^[A-Za-z0-9]{6}$")
    private val INVITE_LINK_REGEX = Regex(
        """(?:senkron://oda/|https?://(?:www\.)?senkron\.watch/oda/)([A-Za-z0-9]{6})""",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_CODE_REGEX = Regex("""(?:^|[/=?&:\s])([A-Za-z0-9]{6})(?:$|[/#?\s])""")

    fun buildInviteLink(roomCode: String): String {
        val clean = roomCode.trim().uppercase(Locale.ROOT).filter { it.isLetterOrDigit() }.take(6)
        return "https://senkron.watch/oda/$clean"
    }

    fun extractRoomCode(rawInput: String?): String? {
        val trimmed = rawInput?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        INVITE_LINK_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { code ->
            return code.uppercase(Locale.ROOT)
        }

        val alphaNumOnly = trimmed.filter { it.isLetterOrDigit() }
        if (ROOM_CODE_EXACT_REGEX.matches(trimmed)) {
            return trimmed.uppercase(Locale.ROOT)
        }

        val parsedUri = runCatching { Uri.parse(trimmed) }.getOrNull()
        val queryCode = parsedUri?.getQueryParameter("code")
            ?: parsedUri?.getQueryParameter("oda")
        if (queryCode != null && ROOM_CODE_EXACT_REGEX.matches(queryCode.trim())) {
            return queryCode.trim().uppercase(Locale.ROOT)
        }

        val lastSegment = parsedUri?.lastPathSegment?.trim()
        if (lastSegment != null && ROOM_CODE_EXACT_REGEX.matches(lastSegment)) {
            return lastSegment.uppercase(Locale.ROOT)
        }

        if (alphaNumOnly.length == 6) {
            return alphaNumOnly.uppercase(Locale.ROOT)
        }

        return TRAILING_CODE_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
    }
}

