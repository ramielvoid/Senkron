package com.example.youtube

import android.content.Context
import com.example.Net
import com.example.data.MediaUrlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object YouTubePlaybackDiagnostics {
    @Volatile
    var line: String = ""
}

object YouTubeClient {

    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private const val FALLBACK_VIDEO_TITLE = "YouTube videosu"

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    suspend fun prewarm(context: Context) {
        init(context)
    }

    suspend fun search(query: String): Result<List<YouTubeSearchResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = appContext
            if (ctx != null) init(ctx)
            val service = ServiceList.YouTube
            val handler = service.searchQHFactory.fromQuery(query, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
            val info = org.schabi.newpipe.extractor.search.SearchInfo.getInfo(service, handler)
            info.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { item ->
                val id = runCatching { service.streamLHFactory.getId(item.url) }.getOrNull() ?: return@mapNotNull null
                if (!MediaUrlParser.isSafeYouTubeId(id)) return@mapNotNull null
                YouTubeSearchResult(
                    videoId = id,
                    title = item.name.ifBlank { FALLBACK_VIDEO_TITLE },
                    channel = item.uploaderName?.toString()?.trim()?.ifBlank { "YouTube" } ?: "YouTube",
                    durationSeconds = item.duration,
                    thumbnailUrl = item.thumbnails.bestUrl() ?: MediaUrlParser.youtubeThumbnailUrl(id),
                    url = "https://www.youtube.com/watch?v=$id",
                    isLive = item.streamType == org.schabi.newpipe.extractor.stream.StreamType.LIVE_STREAM
                )
            }
        }.recoverCatching { err ->
            throw IllegalStateException("YouTube araması başarısız.", err)
        }
    }

    suspend fun trending(): Result<List<YouTubeSearchResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val errors = mutableListOf<String>()
            val ytop = runCatching { kotlinx.coroutines.withTimeout(8000L) { trendingFromYtop() } }
                .getOrElse { e -> errors += "ytop: ${e.message}"; null }
            if (!ytop.isNullOrEmpty()) {
                saveTrendingCache(ytop)
                return@runCatching ytop
            }
            errors += "ytop: boş sayfa"
            val cached = loadTrendingCache()
            if (cached.isNotEmpty()) {
                android.util.Log.w("YouTubeTrending", "using cached list: ${errors.joinToString("; ")}")
                return@runCatching cached
            }
            throw IllegalStateException("Trend videolar yüklenemedi: ${errors.joinToString("; ")}")
        }.recoverCatching { err ->
            val cached = loadTrendingCache()
            if (cached.isNotEmpty()) {
                android.util.Log.w("YouTubeTrending", "fallback to cached list", err)
                return@recoverCatching cached
            }
            throw IllegalStateException("Trend videolar yüklenemedi.", err)
        }
    }

    fun cachedTrending(): List<YouTubeSearchResult> = loadTrendingCache()

    private fun trendingPrefs(): android.content.SharedPreferences? {
        val ctx = appContext ?: return null
        return ctx.getSharedPreferences("yt_trending_cache", Context.MODE_PRIVATE)
    }

    private fun loadTrendingCache(): List<YouTubeSearchResult> {
        val prefs = trendingPrefs() ?: return emptyList()
        val raw = prefs.getString("list", null) ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                YouTubeSearchResult(
                    videoId = o.getString("id"),
                    title = o.optString("title", FALLBACK_VIDEO_TITLE),
                    channel = o.optString("channel", "YouTube"),
                    durationSeconds = o.optLong("dur", 0L),
                    thumbnailUrl = o.optString("thumb", "").ifBlank { null },
                    url = "https://www.youtube.com/watch?v=${o.getString("id")}",
                    isLive = o.optBoolean("live", false)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveTrendingCache(list: List<YouTubeSearchResult>) {
        val prefs = trendingPrefs() ?: return
        val arr = org.json.JSONArray()
        list.forEach { item ->
            val o = org.json.JSONObject()
            o.put("id", item.videoId)
            o.put("title", item.title)
            o.put("channel", item.channel)
            o.put("dur", item.durationSeconds)
            o.put("thumb", item.thumbnailUrl)
            o.put("live", item.isLive)
            arr.put(o)
        }
        prefs.edit().putString("list", arr.toString()).apply()
    }

    private fun trendingFromYtop(): List<YouTubeSearchResult> {
        val request = Request.Builder()
            .url("https://www.ytop.lt/trending/tr")
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
            .build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("ytop trend sayfası açılamadı (${response.code}).")
            val body = response.body?.string().orEmpty()
            val results = parseYtopTrending(body)
            if (results.isEmpty()) throw IllegalStateException("Gaming videosu bulunamadı.")
            return results
        }
    }

    internal fun parseYtopTrending(html: String): List<YouTubeSearchResult> {
        val sectionStart = html.indexOf("<h3>Most Popular Gaming</h3>")
        if (sectionStart < 0) throw IllegalStateException("Gaming bölümü bulunamadı.")
        val nextHeading = html.indexOf("<h3>", sectionStart + 1)
        val sectionEnd = if (nextHeading >= 0) nextHeading else html.length
        val section = html.substring(sectionStart, sectionEnd)
        val entryRegex = Regex(
            """<a class="yt-video" href="https://www\.youtube\.com/watch\?v=([A-Za-z0-9_-]{11})">\s*<strong>\s*([^<]+?)\s*</strong></a><br\s*/?>\s*<a class="yt-video" href="https://www\.youtube\.com/watch\?v=\1">([^<]+)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val seen = mutableSetOf<String>()
        return entryRegex.findAll(section).mapNotNull { match ->
            val videoId = match.groupValues[1]
            if (!MediaUrlParser.isSafeYouTubeId(videoId)) return@mapNotNull null
            val channel = match.groupValues[2].trim().ifBlank { "YouTube" }
            val title = match.groupValues[3].trim().ifBlank { FALLBACK_VIDEO_TITLE }
            if (!seen.add(videoId)) return@mapNotNull null
            YouTubeSearchResult(
                videoId = videoId,
                title = title,
                channel = channel,
                durationSeconds = 0L,
                thumbnailUrl = MediaUrlParser.youtubeThumbnailUrl(videoId),
                url = "https://www.youtube.com/watch?v=$videoId",
                isLive = false
            )
        }.toList()
    }

    suspend fun fetchLinkPreview(videoId: String, force: Boolean = false): Result<YouTubeSearchResult> =
        withContext(Dispatchers.IO) {
            if (!MediaUrlParser.isSafeYouTubeId(videoId)) {
                return@withContext Result.failure(IllegalArgumentException("Geçersiz YouTube video kimliği."))
            }
            runCatching {
                val encoded = URLEncoder.encode("https://www.youtube.com/watch?v=$videoId", "UTF-8")
                val request = Request.Builder()
                    .url("https://www.youtube.com/oembed?url=$encoded&format=json")
                    .header("User-Agent", USER_AGENT)
                    .header("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
                    .build()
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("Video bilgisi alınamadı.")
                    val json = JSONObject(response.body?.string().orEmpty())
                    YouTubeSearchResult(
                        videoId = videoId,
                        title = json.optString("title").trim().ifBlank { FALLBACK_VIDEO_TITLE }.take(160),
                        channel = json.optString("author_name").trim().take(100),
                        durationSeconds = 0L,
                        thumbnailUrl = json.optString("thumbnail_url").trim().takeIf { it.isNotBlank() }
                            ?: MediaUrlParser.youtubeThumbnailUrl(videoId),
                        url = "https://www.youtube.com/watch?v=$videoId",
                        isLive = false
                    )
                }
            }
        }

    suspend fun resolve(
        videoId: String,
        context: Context,
        forceRefresh: Boolean = false
    ): Result<YouTubePlayback> = withContext(Dispatchers.IO) {
        init(context)
        runCatching {
            if (!MediaUrlParser.isSafeYouTubeId(videoId)) {
                throw IllegalArgumentException("Geçersiz YouTube video kimliği.")
            }
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")

            // Video candidates ≤1080p
            val videoStreams = (if (info.videoOnlyStreams.isNotEmpty()) info.videoOnlyStreams else info.videoStreams)
                .filter { it.height in 1..1080 }
            if (videoStreams.isEmpty()) throw IllegalStateException("Video şu an açılamıyor, tekrar dene")

            fun codecScore(c: String?): Int {
                val s = c?.lowercase().orEmpty()
                return when {
                    s.contains("avc1") || s.contains("avc") -> 3
                    s.contains("vp09") || s.contains("vp9") -> 2
                    s.contains("av01") || s.contains("av1") -> 1
                    else -> 0
                }
            }
            val chosenVideo = videoStreams.maxWithOrNull(
                compareBy<org.schabi.newpipe.extractor.stream.VideoStream> { codecScore(it.codec) }
                    .thenBy { it.height }
            ) ?: videoStreams.first()

            // Audio: original track first, then highest bitrate
            val audioStreams = info.audioStreams
            val originalAudios = audioStreams.filter { it.audioTrackType == org.schabi.newpipe.extractor.stream.AudioTrackType.ORIGINAL }
            val audioPool = if (originalAudios.isNotEmpty()) originalAudios else audioStreams
            val chosenAudio = audioPool.maxByOrNull { it.averageBitrate } ?: audioStreams.firstOrNull()

            val height = chosenVideo.height.takeIf { it > 0 } ?: 1080
            val durationSec = info.duration.takeIf { it > 0 } ?: 0L

            // Generate DASH manifests
            val videoManifest = runCatching {
                if (durationSec > 0 && chosenVideo.itagItem != null) {
                    org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
                        .fromProgressiveStreamingUrl(chosenVideo.content, chosenVideo.itagItem!!, durationSec)
                } else null
            }.getOrNull()

            val audioManifest = if (chosenAudio != null) runCatching {
                if (durationSec > 0 && chosenAudio.itagItem != null) {
                    org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
                        .fromProgressiveStreamingUrl(chosenAudio.content, chosenAudio.itagItem!!, durationSec)
                } else null
            }.getOrNull() else null

            val videoUrl = chosenVideo.content
            val audioUrl = chosenAudio?.content

            YouTubePlaybackDiagnostics.line = "NewPipe · ${height}p"

            YouTubePlayback(
                videoId = videoId,
                title = info.name.ifBlank { FALLBACK_VIDEO_TITLE },
                durationMs = info.duration * 1000L,
                expiresAtMs = System.currentTimeMillis() + 3600_000L,
                userAgent = Net.USER_AGENT,
                height = height.coerceAtMost(1080),
                mpdPath = null,
                fallbackUrl = videoUrl,
                fallbackMime = chosenVideo.format?.mimeType ?: "video/mp4",
                audioUrl = audioUrl,
                subtitlePath = null,
                subtitleLanguage = null,
                subtitleLabel = null,
                mediaHeaders = emptyMap(),
                isLive = info.streamType == org.schabi.newpipe.extractor.stream.StreamType.LIVE_STREAM,
                videoManifestXml = videoManifest,
                audioManifestXml = audioManifest
            )
        }.recoverCatching { err ->
            if (err is kotlinx.coroutines.CancellationException) throw err
            throw IllegalStateException("Video şu an açılamıyor, tekrar dene", err)
        }
    }

}

private fun List<org.schabi.newpipe.extractor.Image>.bestUrl(): String? =
    if (isEmpty()) null else
        filter { it.width > 0 }.minByOrNull { kotlin.math.abs(it.width - 720) }?.url ?: firstOrNull()?.url