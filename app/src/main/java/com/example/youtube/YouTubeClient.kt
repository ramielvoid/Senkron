package com.example.youtube

import android.content.Context
import com.example.Net
import com.example.data.MediaUrlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import com.example.youtube.YouTubeSubtitleCandidate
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

    private data class ResolveCacheEntry(val playback: YouTubePlayback, val cachedAtMs: Long)
    @Volatile
    private var resolveCache: ResolveCacheEntry? = null
    @Volatile
    private var resolveCacheVideoId: String? = null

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
            val cached = loadTrendingCache()
            val today = todayKey()
            val lastDate = trendingPrefs()?.getString("date", null)
            val needFetch = lastDate != today || cached.isEmpty()
            if (!needFetch) {
                return@runCatching cached
            }
            val fresh = runCatching { fetchTrendingFromNewPipe() }.getOrNull()
            if (fresh.isNullOrEmpty()) {
                if (cached.isNotEmpty()) {
                    android.util.Log.w("YouTubeTrending", "fresh list empty, using cache")
                    return@runCatching cached
                }
                throw IllegalStateException("Trend videolar yüklenemedi.")
            }
            val merged = mergeTrendingDaily(cached, fresh)
            saveTrendingCache(merged, today)
            warmUpAsync(fresh.firstOrNull()?.videoId)
            return@runCatching merged
        }.recoverCatching { err ->
            val cached = loadTrendingCache()
            if (cached.isNotEmpty()) {
                android.util.Log.w("YouTubeTrending", "fallback to cached list", err)
                return@recoverCatching cached
            }
            throw IllegalStateException("Trend videolar yüklenemedi.", err)
        }
    }

    fun isTrendingStale(): Boolean {
        val prefs = trendingPrefs() ?: return true
        val today = todayKey()
        return prefs.getString("date", null) != today
    }

    fun warmUpAsync(videoId: String?) {
        if (videoId.isNullOrBlank()) return
        val ctx = appContext ?: return
        kotlinx.coroutines.GlobalScope.launch(Dispatchers.IO) {
            runCatching { resolve(videoId, ctx) }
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

    private fun saveTrendingCache(list: List<YouTubeSearchResult>, date: String = todayKey()) {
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
        prefs.edit()
            .putString("list", arr.toString())
            .putString("date", date)
            .apply()
    }

    private fun todayKey(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
            .format(java.util.Date())

    private fun mergeTrendingDaily(existing: List<YouTubeSearchResult>, fresh: List<YouTubeSearchResult>): List<YouTubeSearchResult> {
        val seen = linkedSetOf<String>()
        val result = mutableListOf<YouTubeSearchResult>()
        for (item in fresh) if (seen.add(item.videoId)) result.add(item)
        for (item in existing) if (seen.add(item.videoId)) result.add(item)
        return if (result.size > 200) result.take(200) else result
    }

    private fun fetchTrendingFromNewPipe(): List<YouTubeSearchResult> {
        val ctx = appContext
        if (ctx != null) init(ctx)
        val service = ServiceList.YouTube
        val kioskList = service.kioskList
        kioskList.forceContentCountry(org.schabi.newpipe.extractor.localization.ContentCountry("TR"))
        kioskList.forceLocalization(org.schabi.newpipe.extractor.localization.Localization("tr"))
        val extractor = kioskList.getExtractorById("trending_gaming", null)
        extractor.fetchPage()
        val items = extractor.initialPage.items
        val seen = mutableSetOf<String>()
        return items.mapNotNull { item ->
            val streamItem = item as? org.schabi.newpipe.extractor.stream.StreamInfoItem ?: return@mapNotNull null
            val id = runCatching { service.streamLHFactory.getId(streamItem.url) }.getOrNull()
                ?: return@mapNotNull null
            if (!MediaUrlParser.isSafeYouTubeId(id)) return@mapNotNull null
            if (!seen.add(id)) return@mapNotNull null
            YouTubeSearchResult(
                videoId = id,
                title = streamItem.name.ifBlank { FALLBACK_VIDEO_TITLE },
                channel = streamItem.uploaderName?.toString()?.trim()?.ifBlank { "YouTube" } ?: "YouTube",
                durationSeconds = streamItem.duration,
                thumbnailUrl = streamItem.thumbnails.bestUrl() ?: MediaUrlParser.youtubeThumbnailUrl(id),
                url = "https://www.youtube.com/watch?v=$id",
                isLive = streamItem.streamType == org.schabi.newpipe.extractor.stream.StreamType.LIVE_STREAM
            )
        }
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
        if (!forceRefresh) {
            val cached = resolveCache
            if (cached != null && resolveCacheVideoId == videoId &&
                System.currentTimeMillis() - cached.cachedAtMs < 30_000L) {
                return@withContext Result.success(cached.playback)
            }
        }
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

            // Subtitles: pick Turkish if available, otherwise original language.
            val subtitles = info.subtitles.orEmpty()
            android.util.Log.d("YouTubeSubs", "videoId=$videoId subtitleCount=${subtitles.size} langs=${subtitles.map { it.languageTag }}")
            val baseSub: SubtitlesStream? = subtitles.firstOrNull { it.languageTag.startsWith("tr", ignoreCase = true) }
                ?: subtitles.firstOrNull()

            fun withFmt(url: String, fmt: String): String =
                if (url.contains("fmt=")) url.replace(Regex("fmt=[^&]*"), "fmt=$fmt") else "$url&fmt=$fmt"

            fun withTlang(url: String, tlang: String): String =
                if (url.contains("tlang=")) url.replace(Regex("tlang=[^&]*"), "tlang=$tlang") else "$url&tlang=$tlang"

            fun detectMime(body: String): String = when {
                body.trimStart().startsWith("WEBVTT") -> "text/vtt"
                body.contains("<tt") -> "application/ttml+xml"
                else -> "application/ttml+xml"
            }

            fun downloadSubtitle(url: String, lang: String, label: String): YouTubeSubtitleCandidate? {
                return try {
                    val safeLang = lang.replace(Regex("[^a-zA-Z0-9_-]"), "")
                    val dir = java.io.File(context.cacheDir, "yt_subs")
                    dir.mkdirs()
                    // Try TTML first (ExoPlayer stable), then VTT.
                    for (fmt in listOf("ttml", "vtt")) {
                        val targetUrl = withFmt(url, fmt)
                        val ext = if (fmt == "vtt") "vtt" else "ttml"
                        val file = java.io.File(dir, "${videoId}_${safeLang}.$ext")
                        var body = ""
                        if (file.exists() && file.length() > 0L) {
                            body = file.readText()
                            val cachedMime = detectMime(body)
                            val cachedValid = (cachedMime == "application/ttml+xml" && body.contains("<tt")) ||
                                (cachedMime == "text/vtt" && body.trimStart().startsWith("WEBVTT"))
                            if (!cachedValid) {
                                file.delete()
                                body = ""
                            }
                        }
                        if (body.isBlank()) {
                            val request = okhttp3.Request.Builder()
                                .url(targetUrl)
                                .header("User-Agent", USER_AGENT)
                                .build()
                            okHttpClient.newCall(request).execute().use { response ->
                                if (!response.isSuccessful) return@use
                                body = response.body?.string().orEmpty()
                                if (body.isNotBlank()) {
                                    val mime = detectMime(body)
                                    val valid = (mime == "application/ttml+xml" && body.contains("<tt")) ||
                                        (mime == "text/vtt" && body.trimStart().startsWith("WEBVTT"))
                                    if (!valid) return@use
                                    file.writeText(body)
                                }
                            }
                        }
                        if (body.isNotBlank()) {
                            val mime = detectMime(body)
                            android.util.Log.d("YouTubeSubs", "downloaded lang=$lang fmt=$fmt size=${body.length} mime=$mime preview=${body.take(120).replace('\n', ' ')}")
                            return YouTubeSubtitleCandidate(
                                languageCode = lang,
                                label = label,
                                path = file.absolutePath,
                                url = targetUrl,
                                mimeType = mime
                            )
                        }
                    }
                    null
                } catch (e: Exception) {
                    android.util.Log.w("YouTubeSubs", "download failed lang=$lang", e)
                    null
                }
            }

            val subtitleCandidates = mutableListOf<YouTubeSubtitleCandidate>()
            baseSub?.let { sub ->
                val isTurkish = sub.languageTag.startsWith("tr", ignoreCase = true)
                if (isTurkish) {
                    downloadSubtitle(sub.content, sub.languageTag, sub.displayLanguageName)
                        ?.let { subtitleCandidates.add(it) }
                } else {
                    // translated Turkish version
                    downloadSubtitle(withTlang(sub.content, "tr"), "tr", "Türkçe (çeviri)")
                        ?.let { subtitleCandidates.add(0, it) }
                    // original language
                    downloadSubtitle(sub.content, sub.languageTag, sub.displayLanguageName)
                        ?.let { subtitleCandidates.add(it) }
                }
            }
            // Also include any other explicit Turkish subtitle if present and not base
            subtitles.filter { it.languageTag.startsWith("tr", ignoreCase = true) && it !== baseSub }
                .forEach { sub ->
                    downloadSubtitle(sub.content, sub.languageTag, sub.displayLanguageName)
                        ?.let { subtitleCandidates.add(0, it) }
                }

            // Fallback: YouTube timedtext API (may be empty without PO token, but try)
            if (subtitleCandidates.isEmpty()) {
                for (lang in listOf("tr", "en")) {
                    val tlang = if (lang == "tr") null else "tr"
                    val urlBase = "https://www.youtube.com/api/timedtext?v=$videoId&lang=$lang" +
                        (if (tlang != null) "&tlang=$tlang" else "")
                    downloadSubtitle(urlBase, if (tlang == null) "tr" else "tr", if (tlang == null) "Türkçe" else "Türkçe (çeviri)")
                        ?.let { subtitleCandidates.add(0, it) }
                }
            }

            val selectedSubtitle = subtitleCandidates.firstOrNull { it.languageCode.startsWith("tr", ignoreCase = true) }
                ?: subtitleCandidates.firstOrNull()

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
                subtitlePath = selectedSubtitle?.path,
                subtitleLanguage = selectedSubtitle?.languageCode,
                subtitleLabel = selectedSubtitle?.label,
                subtitleCandidates = subtitleCandidates,
                mediaHeaders = emptyMap(),
                isLive = info.streamType == org.schabi.newpipe.extractor.stream.StreamType.LIVE_STREAM,
                videoManifestXml = videoManifest,
                audioManifestXml = audioManifest
            )
        }.recoverCatching { err ->
            if (err is kotlinx.coroutines.CancellationException) throw err
            throw IllegalStateException("Video şu an açılamıyor, tekrar dene", err)
        }.onSuccess { playback ->
            resolveCacheVideoId = videoId
            resolveCache = ResolveCacheEntry(playback, System.currentTimeMillis())
        }
    }

}

private fun List<org.schabi.newpipe.extractor.Image>.bestUrl(): String? =
    if (isEmpty()) null else
        filter { it.width > 0 }.minByOrNull { kotlin.math.abs(it.width - 720) }?.url ?: firstOrNull()?.url