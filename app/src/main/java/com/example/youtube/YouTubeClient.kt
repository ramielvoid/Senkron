package com.example.youtube

import android.content.Context
import com.example.data.MediaUrlParser
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.PlayableStream
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.Json
import com.metrolist.innertubex.extraction.potoken.WebViewTokenProvider
import com.example.ui.player.SabrSession
import com.metrolist.innertubex.models.YouTubeLocale
import com.metrolist.innertubex.youtube.YouTubeSearchFilter
import com.metrolist.innertubex.youtube.YouTubePages
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object YouTubePlaybackDiagnostics {
    @Volatile
    var line: String = ""
}

object YouTubeClient {

    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private const val FALLBACK_VIDEO_TITLE = "YouTube videosu"

    private val ktorClient = HttpClient(OkHttp)
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val primaryLocale: YouTubeLocale = run {
        val cls = Class.forName("com.metrolist.innertubex.models.YouTubeLanguagesKt")
        val m = cls.getMethod("youTubeLocale", List::class.java)
        m.invoke(null, listOf("tr-TR")) as YouTubeLocale
    }
    private val fallbackLocale = YouTubeLocale("en", "US")
    private val innerTube = InnerTube(ktorClient).apply {
        locale = primaryLocale
    }

    private val youtubePages = YouTubePages(innerTube)

    @Volatile
    private var appContext: Context? = null

    suspend fun prewarm(context: Context) {
        init(context)
        android.util.Log.d("YouTubePrewarm", "start context=${context.applicationContext}")
        if (prewarmed.compareAndSet(false, true)) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val hints = ContentHints(wantVideo = true, sabrFirst = false, maxVideoHeight = 1080).withStreamCapabilities(
                        true, false, true, true, true
                    )
                    streams.prewarm(hints)
                    android.util.Log.d("YouTubePrewarm", "done")
                }.onFailure { android.util.Log.w("YouTubePrewarm", "failed", it) }
            }
        } else {
            android.util.Log.d("YouTubePrewarm", "already prewarmed")
        }
    }

    private val tokenProvider by lazy {
        WebViewTokenProvider(appContext ?: throw IllegalStateException("YouTubeClient not initialized"))
    }

    private val streams by lazy {
        com.metrolist.innertubex.extraction.YouTubeStreams(innerTube, tokenProvider = tokenProvider)
    }

    private val prewarmed = java.util.concurrent.atomic.AtomicBoolean(false)

    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    suspend fun search(query: String): Result<List<YouTubeSearchResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val page = searchPage(query)
            page.items.filterIsInstance<com.metrolist.innertubex.youtube.VideoItem>()
                .filter { MediaUrlParser.isSafeYouTubeId(it.id) }
                .map { item ->
                YouTubeSearchResult(
                    videoId = item.id,
                    title = item.title.ifBlank { FALLBACK_VIDEO_TITLE },
                    channel = item.channelName?.toString()?.trim()?.ifBlank { "YouTube" } ?: "YouTube",
                    durationSeconds = item.durationSeconds?.toLong() ?: 0L,
                    thumbnailUrl = item.thumbnail?.takeIf { it.isNotBlank() }
                        ?: MediaUrlParser.youtubeThumbnailUrl(item.id),
                    url = "https://www.youtube.com/watch?v=${item.id}",
                    isLive = item.isLive
                )
            }
        }.recoverCatching { err ->
            throw IllegalStateException("YouTube araması başarısız.", err)
        }
    }

    private suspend fun searchPage(query: String): com.metrolist.innertubex.youtube.FeedPage {
        var last: Throwable? = null
        for (locale in listOf(primaryLocale, fallbackLocale)) {
            try {
                innerTube.locale = locale
                return youtubePages.search(query, YouTubeSearchFilter.VIDEOS)
            } catch (e: Throwable) {
                last = e
            }
        }
        throw last ?: IllegalStateException("YouTube araması başarısız.")
    }

    suspend fun trending(): Result<List<YouTubeSearchResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val errors = mutableListOf<String>()
            // Fast, stable fallback first.
            val ytop = runCatching {
                kotlinx.coroutines.withTimeout(8000L) { trendingFromYtop() }
            }.getOrElse { e ->
                errors += "ytop: ${e.message}"
                null
            }
            if (!ytop.isNullOrEmpty()) {
                saveTrendingCache(ytop)
                return@runCatching ytop
            }
            // InnerTube Gaming trend as second source.
            val page = runCatching {
                kotlinx.coroutines.withTimeout(10000L) { trendingPage() }
            }.getOrElse { e ->
                errors += "innertube: ${e.message}"
                null
            }
            val items = page?.items?.filterIsInstance<com.metrolist.innertubex.youtube.VideoItem>()
                ?.filter { MediaUrlParser.isSafeYouTubeId(it.id) }
            if (!items.isNullOrEmpty()) {
                val mapped = items.map { item ->
                    YouTubeSearchResult(
                        videoId = item.id,
                        title = item.title.ifBlank { FALLBACK_VIDEO_TITLE },
                        channel = item.channelName?.toString()?.trim()?.ifBlank { "YouTube" } ?: "YouTube",
                        durationSeconds = item.durationSeconds?.toLong() ?: 0L,
                        thumbnailUrl = item.thumbnail?.takeIf { it.isNotBlank() }
                            ?: MediaUrlParser.youtubeThumbnailUrl(item.id),
                        url = "https://www.youtube.com/watch?v=${item.id}",
                        isLive = item.isLive
                    )
                }
                saveTrendingCache(mapped)
                return@runCatching mapped
            }
            errors += "innertube: boş sayfa"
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

    private suspend fun trendingPage(): com.metrolist.innertubex.youtube.FeedPage {
        val outerClass = Class.forName("com.metrolist.innertubex.models.YouTubeClient")
        val companion = outerClass.getDeclaredField("Companion").apply { isAccessible = true }.get(null)
        val companionClass = companion.javaClass
        val webClient = companionClass.getMethod("getWEB").invoke(companion) as com.metrolist.innertubex.models.YouTubeClient
        val mwebClient = companionClass.getMethod("getMWEB").invoke(companion) as com.metrolist.innertubex.models.YouTubeClient

        val gamingParams = "4gIcGhpnYW1pbmdfY29ycHVzX21vc3RfcG9wdWxhcg%3D%3D"
        val attempts = listOf(
            Triple(webClient, "FEtrending", gamingParams),
            Triple(mwebClient, "FEtrending", gamingParams)
        )

        val errors = mutableListOf<String>()
        for ((client, browseId, params) in attempts) {
            for (locale in listOf(primaryLocale, fallbackLocale)) {
                innerTube.locale = locale
                try {
                    val response = innerTube.browse(
                        client = client,
                        browseId = browseId,
                        params = params,
                        setLogin = false
                    )
                    val json = Json.parseToJsonElement(response.bodyAsText())
                    val feedParserClass = Class.forName("com.metrolist.innertubex.youtube.FeedParser")
                    val feedParser = feedParserClass.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null)
                    val page = feedParserClass.getMethod("parse", kotlinx.serialization.json.JsonElement::class.java)
                        .invoke(feedParser, json) as com.metrolist.innertubex.youtube.FeedPage
                    if (page.items.filterIsInstance<com.metrolist.innertubex.youtube.VideoItem>().isNotEmpty()) {
                        return page
                    }
                    errors += "${browseId}: boş sayfa (params=$params)"
                } catch (e: Throwable) {
                    errors += "${browseId}: ${e.message} (params=$params)"
                }
            }
        }
        throw IllegalStateException("Trend videolar yüklenemedi: ${errors.joinToString("; ")}")
    }

    private val youtubeClientsToTry = listOf(
        "ANDROID_KIDS",
        "VISIONOS",
        "ANDROID_VR_NO_AUTH",
        "ANDROID_VR_1_61_48",
        "TVHTML5_DOWNGRADED",
        "WEB_REMIX"
    )

    private fun clientHints(clientId: String): ContentHints {
        return ContentHints(
            wantVideo = true,
            playbackClientOverrideId = clientId,
            sabrFirst = false,
            maxVideoHeight = 1080
        ).withStreamCapabilities(
            true,   // allowHls
            false,  // allowSabr
            true,   // allowBoundedRange
            true,   // allowProgressive
            true    // allowWebmVideo
        )
    }

    private fun clientHeaders(clientId: String, base: Map<String, String>): Map<String, String> {
        val out = base.toMutableMap()
        if (out.keys.none { it.equals("User-Agent", true) }) {
            out["User-Agent"] = USER_AGENT
        }
        val isTv = clientId.startsWith("TV") || clientId.contains("TVHTML5")
        if (isTv) {
            out.putIfAbsent("Origin", "https://www.youtube.com")
            out.putIfAbsent("Referer", "https://www.youtube.com/")
            out.putIfAbsent("Sec-Fetch-Mode", "navigate")
            out.putIfAbsent("Sec-Fetch-Dest", "document")
        }
        return out
    }

    private fun codecScore(codecs: String?): Int {
        val c = codecs?.lowercase().orEmpty()
        return when {
            c.contains("avc1") || c.contains("avc") -> 3
            c.contains("vp09") || c.contains("vp9") -> 2
            c.contains("av01") || c.contains("av1") -> 1
            else -> 0
        }
    }

    private fun probeUrl(url: String, headers: Map<String, String>): Int {
        return runCatching {
            val builder = Request.Builder().url(url).header("Range", "bytes=0-1")
            headers.forEach { (k, v) -> if (k.isNotBlank()) builder.header(k, v) }
            okHttpClient.newCall(builder.build()).execute().use { it.code }
        }.getOrDefault(0)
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
            if (prewarmed.compareAndSet(false, true)) {
                try {
                    kotlinx.coroutines.runBlocking { streams.prewarm(clientHints(youtubeClientsToTry.first())) }
                } catch (e: Throwable) {
                    android.util.Log.w("YouTubeResolve", "prewarm failed", e)
                }
            }
            data class Candidate(
                val clientId: String,
                val playable: PlayableStream.Direct,
                val headers: Map<String, String>
            )
            val candidates = mutableListOf<Candidate>()
            var bestProgressive: PlayableStream.Direct? = null
            var bestProgressiveClient: String = ""
            var bestHls: PlayableStream.Hls? = null
            var bestHlsClient: String = ""
            for (clientId in youtubeClientsToTry) {
                try {
                    val playable = streams.resolve(videoId = videoId, hints = clientHints(clientId))
                    when (playable) {
                        is PlayableStream.Direct -> {
                            val videoUrl = playable.videoUrl
                            val audioUrl = playable.audioUrl
                            val heightRaw = playable.stream.videoHeight ?: 0
                            val headers = clientHeaders(clientId, playable.stream.headers)
                            val code = if (!videoUrl.isNullOrBlank()) probeUrl(videoUrl!!, headers) else 0
                            val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: USER_AGENT
                            android.util.Log.d(
                                "YouTubeResolve",
                                "videoId=$videoId client=$clientId height=${heightRaw.coerceAtMost(1080)}p http=$code ua=$ua videoUrl=${!videoUrl.isNullOrBlank()} audioUrl=${!audioUrl.isNullOrBlank()}"
                            )
                            if (heightRaw > 1080) {
                                // 1080p cap: skip representations above 1080p.
                            } else if (!videoUrl.isNullOrBlank() && !audioUrl.isNullOrBlank() && code in 200..299) {
                                candidates += Candidate(clientId, playable, headers)
                            } else if (!videoUrl.isNullOrBlank() && bestProgressive == null) {
                                bestProgressive = playable
                                bestProgressiveClient = clientId
                            }
                        }
                        is PlayableStream.Hls -> {
                            android.util.Log.d(
                                "YouTubeResolve",
                                "videoId=$videoId client=$clientId height=${playable.stream.videoHeight}p http=0 hls=true"
                            )
                            if (bestHls == null) {
                                bestHls = playable
                                bestHlsClient = clientId
                            }
                        }
                        else -> {
                            android.util.Log.d("YouTubeResolve", "videoId=$videoId client=$clientId type=other")
                        }
                    }
                } catch (e: Throwable) {
                    android.util.Log.w("YouTubeResolve", "videoId=$videoId client=$clientId failed: ${e.message}")
                }
            }
            // Pick best candidate by codec priority avc1 > vp09 > av01, client order on tie.
            var chosen: Candidate? = null
            var bestScore = -1
            for (c in candidates) {
                val s = codecScore(c.playable.stream.videoCodecs)
                if (s > bestScore) {
                    bestScore = s
                    chosen = c
                }
            }
            val subtitlePath = writeSubtitleFile(context, videoId)
            when {
                chosen != null -> {
                    val playable = chosen!!.playable
                    val headers = chosen!!.headers
                    val videoUrl = playable.videoUrl!!
                    val audioUrl = playable.audioUrl!!
                    val height = (playable.stream.videoHeight ?: 1080).coerceAtMost(1080).let { if (it <= 0) 1080 else it }
                    YouTubePlaybackDiagnostics.line = "Direct · ${chosen!!.clientId} · ${height}p"
                    YouTubePlayback(
                        videoId = videoId,
                        title = FALLBACK_VIDEO_TITLE,
                        durationMs = 0L,
                        expiresAtMs = System.currentTimeMillis() + 3600_000L,
                        userAgent = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: USER_AGENT,
                        height = height,
                        mpdPath = null,
                        fallbackUrl = videoUrl,
                        fallbackMime = playable.stream.videoMimeType ?: "video/mp4",
                        audioUrl = audioUrl,
                        subtitlePath = subtitlePath,
                        subtitleLanguage = "tr",
                        subtitleLabel = "Türkçe",
                        mediaHeaders = headers,
                        isLive = false
                    )
                }
                bestProgressive != null -> {
                    val playable = bestProgressive!!
                    val headers = clientHeaders(bestProgressiveClient, playable.stream.headers)
                    val videoUrl = playable.videoUrl!!
                    val height = (playable.stream.videoHeight ?: 0).coerceAtMost(1080).let { if (it <= 0) 720 else it }
                    YouTubePlaybackDiagnostics.line = "Progressive · $bestProgressiveClient · ${height}p"
                    YouTubePlayback(
                        videoId = videoId,
                        title = FALLBACK_VIDEO_TITLE,
                        durationMs = 0L,
                        expiresAtMs = System.currentTimeMillis() + 3600_000L,
                        userAgent = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: USER_AGENT,
                        height = height,
                        mpdPath = null,
                        fallbackUrl = videoUrl,
                        fallbackMime = playable.stream.videoMimeType ?: "video/mp4",
                        audioUrl = null,
                        subtitlePath = subtitlePath,
                        subtitleLanguage = "tr",
                        subtitleLabel = "Türkçe",
                        mediaHeaders = headers,
                        isLive = false
                    )
                }
                bestHls != null -> {
                    val playable = bestHls!!
                    val headers = clientHeaders(bestHlsClient, playable.stream.headers)
                    YouTubePlaybackDiagnostics.line = "Hls · $bestHlsClient"
                    YouTubePlayback(
                        videoId = videoId,
                        title = FALLBACK_VIDEO_TITLE,
                        durationMs = 0L,
                        expiresAtMs = System.currentTimeMillis() + 3600_000L,
                        userAgent = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: USER_AGENT,
                        height = 0,
                        mpdPath = null,
                        fallbackUrl = playable.url,
                        fallbackMime = "application/x-mpegURL",
                        subtitlePath = subtitlePath,
                        subtitleLanguage = "tr",
                        subtitleLabel = "Türkçe",
                        mediaHeaders = headers,
                        isLive = true
                    )
                }
                else -> throw IllegalStateException("Video şu an açılamıyor, tekrar dene")
            }
        }.recoverCatching { err ->
            if (err is kotlinx.coroutines.CancellationException) throw err
            throw IllegalStateException("Video şu an açılamıyor, tekrar dene", err)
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

    private suspend fun writeSubtitleFile(context: Context, videoId: String): String? {
        return try {
            val ytClientClass = Class.forName("com.metrolist.innertubex.models.YouTubeClient")
            val ytClient = ytClientClass.getField("WEB").get(null)
            val captionsClass = Class.forName("com.metrolist.innertubex.CaptionsKt")
            val method = captionsClass.getMethod(
                "transcriptCues",
                com.metrolist.innertubex.InnerTube::class.java,
                ytClientClass,
                String::class.java,
                kotlin.coroutines.Continuation::class.java
            )
            val cues = kotlin.coroutines.suspendCoroutine<List<Any>> { cont ->
                method.invoke(null, innerTube, ytClient, videoId, cont)
            }
            if (cues.isEmpty()) return null
            val file = java.io.File(context.cacheDir, "yt_subs_$videoId.vtt")
            file.bufferedWriter().use { w ->
                w.write("WEBVTT\n\n")
                cues.forEach { cue ->
                    val start = cue.javaClass.getMethod("getStartMs").invoke(cue) as Long
                    val duration = cue.javaClass.getMethod("getDurationMs").invoke(cue) as Long
                    val text = cue.javaClass.getMethod("getText").invoke(cue) as String
                    val end = start + duration
                    w.write("${formatVttTime(start)} --> ${formatVttTime(end)}\n")
                    w.write("$text\n\n")
                }
            }
            file.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    private fun formatVttTime(ms: Long): String {
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        val millis = ms % 1000
        return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d.%03d", hours, minutes, seconds, millis)
    }
}
