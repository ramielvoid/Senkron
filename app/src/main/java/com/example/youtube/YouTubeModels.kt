package com.example.youtube


data class YouTubeSearchResult(
    val videoId: String,
    val title: String,
    val channel: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    val url: String,
    val description: String = "",
    val isLive: Boolean = false
) {
    val durationLabel: String
        get() {
            if (durationSeconds <= 0L) return ""
            val total = durationSeconds
            val h = total / 3600L
            val m = (total % 3600L) / 60L
            val s = total % 60L
            return if (h > 0L) {
                String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s)
            } else {
                String.format(java.util.Locale.ROOT, "%d:%02d", m, s)
            }
        }
}

data class YouTubeSubtitleCandidate(
    val languageCode: String,
    val label: String,
    val path: String,
    val url: String = "",
    val mimeType: String = "application/ttml+xml"
)

data class YouTubePlayback(
    val videoId: String,
    val title: String,
    val durationMs: Long,
    val expiresAtMs: Long,
    val userAgent: String,
    val height: Int,
    val mpdPath: String?,
    val fallbackUrl: String?,
    val fallbackMime: String?,
    val subtitlePath: String?,
    val subtitleLanguage: String?,
    val subtitleLabel: String?,
    val subtitleCandidates: List<YouTubeSubtitleCandidate> = emptyList(),
    val audioUrl: String? = null,
    val mediaHeaders: Map<String, String> = emptyMap(),
    val isLive: Boolean = false,
    val videoManifestXml: String? = null,
    val audioManifestXml: String? = null
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs <= nowMs
}

data class YouTubeCacheMeta(
    val videoId: String,
    val title: String,
    val durationMs: Long,
    val expiresAtMs: Long,
    val userAgent: String,
    val height: Int,
    val mpdPath: String?,
    val fallbackUrl: String?,
    val fallbackMime: String?,
    val subtitlePath: String?,
    val subtitleLanguage: String?,
    val subtitleLabel: String?
)
