package com.example.youtube

import java.util.Locale

enum class YouTubeCodecFamily { AVC, VP9, AV1, OTHER }

data class YouTubeVideoCandidate(
    val url: String,
    val width: Int,
    val height: Int,
    val bitrate: Int,
    val mimeType: String,
    val codecs: String,
    val codecFamily: YouTubeCodecFamily,
    val initStart: Int = 0,
    val initEnd: Int = 0,
    val indexStart: Int = 0,
    val indexEnd: Int = 0
) {
    val hasByteIndex: Boolean
        get() = initStart >= 0 && initEnd > initStart && indexStart > 0 && indexEnd > indexStart
}

data class YouTubeAudioCandidate(
    val url: String,
    val bitrate: Int,
    val mimeType: String,
    val codecs: String,
    val initStart: Int = 0,
    val initEnd: Int = 0,
    val indexStart: Int = 0,
    val indexEnd: Int = 0
) {
    val hasByteIndex: Boolean
        get() = initStart >= 0 && initEnd > initStart && indexStart > 0 && indexEnd > indexStart
}

data class YouTubeMuxedCandidate(
    val url: String,
    val mimeType: String,
    val height: Int
)

data class YouTubeStreamSelection(
    val video: YouTubeVideoCandidate?,
    val audio: YouTubeAudioCandidate?,
    val muxed: YouTubeMuxedCandidate?
) {
    val hasDashPair: Boolean get() = video != null && audio != null
}

object YouTubeDashManifest {

    const val MAX_TARGET_HEIGHT = 1080
    const val DEFAULT_TTL_MS = 60L * 60L * 1000L

    /** Picks the best video-only stream: at most 1080p, AVC > VP9 > AV1, then highest bitrate. */
    fun selectVideo(candidates: List<YouTubeVideoCandidate>): YouTubeVideoCandidate? {
        if (candidates.isEmpty()) return null
        val withinCap = candidates.filter { it.height in 1..MAX_TARGET_HEIGHT }
        val pool = if (withinCap.isNotEmpty()) {
            withinCap
        } else {
            val minHeight = candidates.map { it.height }.filter { it > 0 }.minOrNull()
            candidates.filter { it.height == minHeight }
        }
        val indexed = pool.filter { it.hasByteIndex }
        val rankedPool = indexed.ifEmpty { pool }
        return rankedPool.sortedWith(
            compareByDescending<YouTubeVideoCandidate> { it.height }
                .thenBy { codecRank(it.codecFamily) }
                .thenByDescending { it.bitrate }
        ).firstOrNull()
    }

    private fun codecRank(family: YouTubeCodecFamily): Int = when (family) {
        YouTubeCodecFamily.AVC -> 0
        YouTubeCodecFamily.VP9 -> 1
        YouTubeCodecFamily.AV1 -> 2
        YouTubeCodecFamily.OTHER -> 3
    }

    /** Picks the audio-only stream with the highest bitrate; MP4/AAC wins ties. */
    fun selectAudio(candidates: List<YouTubeAudioCandidate>): YouTubeAudioCandidate? {
        if (candidates.isEmpty()) return null
        val indexed = candidates.filter { it.hasByteIndex }
        val pool = indexed.ifEmpty { candidates }
        return pool.sortedWith(
            compareByDescending<YouTubeAudioCandidate> { it.bitrate }
                .thenBy { if (it.mimeType == "audio/mp4") 0 else 1 }
        ).firstOrNull()
    }

    /** Picks the highest quality progressive (muxed) stream up to 1080p as a fallback. */
    fun selectMuxed(candidates: List<YouTubeMuxedCandidate>): YouTubeMuxedCandidate? {
        if (candidates.isEmpty()) return null
        val withinCap = candidates.filter { it.height in 1..MAX_TARGET_HEIGHT }
        val pool = withinCap.ifEmpty { candidates }
        return pool.sortedByDescending { it.height }.firstOrNull()
    }

    fun selectStreams(
        videos: List<YouTubeVideoCandidate>,
        audios: List<YouTubeAudioCandidate>,
        muxed: List<YouTubeMuxedCandidate>
    ): YouTubeStreamSelection = YouTubeStreamSelection(
        video = selectVideo(videos),
        audio = selectAudio(audios),
        muxed = selectMuxed(muxed)
    )

    /** Builds a static DASH MPD XML for one video + one audio stream. Returns null if either is missing. */
    fun buildDashMpd(selection: YouTubeStreamSelection, durationMs: Long): String? {
        val video = selection.video ?: return null
        val audio = selection.audio ?: return null
        val safeDurationMs = durationMs.coerceAtLeast(1L)
        val duration = formatIsoDuration(safeDurationMs)
        val videoMime = xmlEscape(video.mimeType.ifBlank { "video/mp4" })
        val audioMime = xmlEscape(audio.mimeType.ifBlank { "audio/mp4" })
        val videoCodecs = xmlEscape(video.codecs.ifBlank { "avc1.640028" })
        val audioCodecs = xmlEscape(audio.codecs.ifBlank { "mp4a.40.2" })
        val widthAttr = if (video.width > 0) " width=\"${video.width}\"" else ""
        val videoBandwidth = video.bitrate.coerceAtLeast(1_000)
        val audioBandwidth = audio.bitrate.coerceAtLeast(1_000)
        val height = if (video.height > 0) video.height else 1080
        val videoUrl = xmlEscape(stripRangeParam(video.url))
        val audioUrl = xmlEscape(stripRangeParam(audio.url))

        val videoSegmentBase = if (video.hasByteIndex) {
            "        <SegmentBase indexRange=\"${video.indexStart}-${video.indexEnd}\" timescale=\"1000\">\n" +
                "          <Initialization range=\"${video.initStart}-${video.initEnd}\"/>\n" +
                "        </SegmentBase>\n"
        } else {
            "        <SegmentBase timescale=\"1000\" duration=\"$safeDurationMs\"/>\n"
        }
        val audioSegmentBase = if (audio.hasByteIndex) {
            "        <SegmentBase indexRange=\"${audio.indexStart}-${audio.indexEnd}\" timescale=\"1000\">\n" +
                "          <Initialization range=\"${audio.initStart}-${audio.initEnd}\"/>\n" +
                "        </SegmentBase>\n"
        } else {
            "        <SegmentBase timescale=\"1000\" duration=\"$safeDurationMs\"/>\n"
        }

        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" type=\"static\"")
            append(" mediaPresentationDuration=\"$duration\"")
            append(" minBufferTime=\"PT2S\"")
            append(" profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\">\n")
            append("  <Period id=\"0\" start=\"PT0S\">\n")
            append("    <AdaptationSet id=\"0\" contentType=\"video\" mimeType=\"$videoMime\"")
            append(" segmentAlignment=\"true\" startWithSAP=\"1\">\n")
            append("      <Representation id=\"video\" bandwidth=\"$videoBandwidth\"$widthAttr")
            append(" height=\"$height\" codecs=\"$videoCodecs\">\n")
            append("        <BaseURL>$videoUrl</BaseURL>\n")
            append(videoSegmentBase)
            append("      </Representation>\n")
            append("    </AdaptationSet>\n")
            append("    <AdaptationSet id=\"1\" contentType=\"audio\" mimeType=\"$audioMime\"")
            append(" segmentAlignment=\"true\" startWithSAP=\"1\">\n")
            append("      <Representation id=\"audio\" bandwidth=\"$audioBandwidth\"")
            append(" codecs=\"$audioCodecs\">\n")
            append("        <BaseURL>$audioUrl</BaseURL>\n")
            append(audioSegmentBase)
            append("      </Representation>\n")
            append("    </AdaptationSet>\n")
            append("  </Period>\n")
            append("</MPD>\n")
        }
    }

    fun formatIsoDuration(durationMs: Long): String {
        val ms = durationMs.coerceAtLeast(0L)
        val totalSeconds = ms / 1000L
        val millis = ms % 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return buildString {
            append("PT")
            if (hours > 0L) append(hours).append("H")
            if (minutes > 0L) append(minutes).append("M")
            append(String.format(Locale.ROOT, "%d.%03dS", seconds, millis))
        }
    }

    /** Reads the `expire` query parameter (epoch seconds) from stream URLs. Returns the earliest expiry. */
    fun extractExpiresAtMs(urls: List<String>, nowMs: Long = System.currentTimeMillis()): Long {
        val expiries = urls.mapNotNull { parseExpireEpochMs(it) }
        return expiries.minOrNull() ?: (nowMs + DEFAULT_TTL_MS)
    }

    fun parseExpireEpochMs(url: String): Long? {
        val match = Regex("[?&]expire=(\\d+)").find(url) ?: return null
        val seconds = match.groupValues.getOrNull(1)?.toLongOrNull() ?: return null
        if (seconds <= 0L) return null
        return seconds * 1000L
    }

    fun isExpired(expiresAtMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs >= expiresAtMs

    /** Removes a `range` query parameter so the full stream is served instead of one byte chunk. */
    fun stripRangeParam(url: String): String {
        if (!url.contains("range=")) return url
        val queryStart = url.indexOf('?')
        if (queryStart < 0) return url
        val base = url.substring(0, queryStart)
        val fragmentIdx = url.indexOf('#', queryStart).let { if (it < 0) url.length else it }
        val query = url.substring(queryStart + 1, fragmentIdx)
        val fragment = if (fragmentIdx < url.length) url.substring(fragmentIdx) else ""
        val kept = query.split('&').filter { part ->
            part.isNotEmpty() && !part.startsWith("range=")
        }
        val rebuiltQuery = kept.joinToString("&")
        return if (rebuiltQuery.isEmpty()) base + fragment else "$base?$rebuiltQuery$fragment"
    }

    fun xmlEscape(raw: String): String = buildString(raw.length + 16) {
        raw.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    fun qualityLabel(height: Int): String? = if (height > 0) "${height}p" else null
}
