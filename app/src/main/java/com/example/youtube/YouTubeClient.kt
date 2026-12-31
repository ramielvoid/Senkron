package com.example.youtube

import com.example.data.MediaUrlParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request as OkRequest
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import org.schabi.newpipe.extractor.stream.VideoStream
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Single entry point for YouTube extraction (NewPipeExtractor) and search.
 * NewPipe is initialized once; the OkHttp client and cache stores are lazily reused.
 */
object YouTubeClient {

    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    @Volatile
    private var newPipeInitialized = false
    private val initLock = Any()
    private val stores = ConcurrentHashMap<String, YouTubeCacheStore>()
    private val linkPreviewCache = ConcurrentHashMap<String, YouTubeSearchResult>()

    internal const val MAX_SEARCH_RESULTS = 40
    internal const val TRENDING_KIOSK_ID = "Trending"
    internal const val FALLBACK_VIDEO_TITLE = "YouTube videosu"

    // YouTube search must ask YouTube for Turkish UI/content; the service default is en-GB.
    private val SEARCH_LOCALIZATION = Localization("tr", "TR")
    private val SEARCH_COUNTRY = ContentCountry("TR")

    private fun ensureNewPipe() {
        if (newPipeInitialized) return
        synchronized(initLock) {
            if (!newPipeInitialized) {
                NewPipe.init(
                    SenkronDownloader(),
                    Localization("tr", "TR"),
                    ContentCountry("TR")
                )
                newPipeInitialized = true
            }
        }
    }

    fun cacheStore(cacheDir: File?): YouTubeCacheStore {
        val dir = cacheDir?.let { File(it, "youtube") }
        val key = dir?.absolutePath ?: "memory"
        return stores.getOrPut(key) { YouTubeCacheStore(dir) }
    }

    suspend fun resolve(
        videoId: String,
        cacheDir: File?,
        forceRefresh: Boolean = false
    ): Result<YouTubePlayback> = withContext(Dispatchers.IO) {
        runCatching {
            if (!MediaUrlParser.isSafeYouTubeId(videoId)) {
                throw IllegalArgumentException("Geçersiz YouTube video kimliği.")
            }
            val store = cacheStore(cacheDir)
            if (forceRefresh) store.remove(videoId)
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                store.get(videoId)?.let { cached ->
                    if (!cached.isExpired(now)) return@runCatching cached
                }
            }
            ensureNewPipe()

            val info = try {
                StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            } catch (e: ExtractionException) {
                throw IOException(e.message ?: "YouTube bilgisi alınamadı.", e)
            }

            val videoCandidates = info.videoOnlyStreams.orEmpty().mapNotNull { it.toVideoCandidate() }
            val audioCandidates = info.audioStreams.orEmpty()
                .filter { isUsableDelivery(it.deliveryMethod) && it.content.isHttpUrl() }
                .filter {
                    val trackType = it.audioTrackType
                    trackType == null || trackType == AudioTrackType.ORIGINAL
                }
                .mapNotNull { it.toAudioCandidate() }
            val muxedCandidates = info.videoStreams.orEmpty()
                .filter { isUsableDelivery(it.deliveryMethod) && it.content.isHttpUrl() }
                .mapNotNull { it.toMuxedCandidate() }

            val selection = YouTubeDashManifest.selectStreams(
                videos = videoCandidates,
                audios = audioCandidates,
                muxed = muxedCandidates
            )
            val fallback = selection.muxed
            val dashMpd = YouTubeDashManifest.buildDashMpd(selection, info.duration * 1000L)
            if (dashMpd == null && fallback == null) {
                throw IOException("Bu video için oynatılabilir akış bulunamadı.")
            }

            val dir = cacheDir?.let { File(it, "youtube") }
            var mpdPath: String? = null
            if (dashMpd != null && dir != null) {
                runCatching {
                    dir.mkdirs()
                    val file = File(dir, "$videoId.mpd")
                    file.writeText(dashMpd)
                    mpdPath = file.absolutePath
                }
            }

            val selectedUrls = buildList {
                selection.video?.url?.let { add(it) }
                selection.audio?.url?.let { add(it) }
                if (mpdPath == null) fallback?.url?.let { add(it) }
            }
            val expiresAtMs = YouTubeDashManifest.extractExpiresAtMs(selectedUrls, now)

            val subtitle = pickAndCacheSubtitle(info.subtitles.orEmpty(), info.duration * 1000L, dir, videoId)

            val height = selection.video?.height?.takeIf { it > 0 }
                ?: fallback?.height?.takeIf { it > 0 }
                ?: 1080

            val playback = YouTubePlayback(
                videoId = videoId,
                title = info.name.orEmpty().ifBlank { "YouTube Videosu ($videoId)" },
                durationMs = (info.duration * 1000L).coerceAtLeast(0L),
                expiresAtMs = expiresAtMs,
                userAgent = USER_AGENT,
                height = height,
                mpdPath = mpdPath,
                fallbackUrl = if (mpdPath == null) fallback?.url else null,
                fallbackMime = if (mpdPath == null) fallback?.mimeType else null,
                subtitlePath = subtitle?.first,
                subtitleLanguage = subtitle?.second?.first,
                subtitleLabel = subtitle?.second?.second
            )
            store.put(playback)
            playback
        }
    }

    suspend fun search(query: String): Result<List<YouTubeSearchResult>> = withContext(Dispatchers.IO) {
        try {
            val cleaned = query.trim()
            if (cleaned.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Arama sorgusu boş."))
            }
            ensureNewPipe()
            val qh = try {
                ServiceList.YouTube.searchQHFactory.fromQuery(cleaned)
            } catch (e: ExtractionException) {
                throw IOException(e.message ?: "Arama başlatılamadı.", e)
            }
            val searchExtractor = ServiceList.YouTube.getSearchExtractor(qh)
            searchExtractor.forceLocalization(SEARCH_LOCALIZATION)
            searchExtractor.forceContentCountry(SEARCH_COUNTRY)
            val info = try {
                searchExtractor.fetchPage()
                SearchInfo.getInfo(searchExtractor)
            } catch (e: ExtractionException) {
                throw IOException(e.message ?: "YouTube araması başarısız.", e)
            }
            val mapped = info.relatedItems.orEmpty()
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { item ->
                    // One malformed item must never break the whole result list.
                    runCatching {
                        buildSearchResult(
                            rawUrl = item.url,
                            rawTitle = item.name,
                            rawChannel = item.uploaderName,
                            durationSeconds = item.duration,
                            thumbnailUrl = item.thumbnails.orEmpty()
                                .maxByOrNull { it.width.toLong() * it.height.toLong() }
                                ?.url,
                            description = item.shortDescription.orEmpty(),
                            isLive = item.isLiveStream()
                        )
                    }.getOrNull()
                }
                .distinctBy { it.videoId }
                .take(MAX_SEARCH_RESULTS)
            Result.success(mapped)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Search must degrade into an error message, never crash the app.
            Result.failure(e)
        }
    }

    /**
     * Builds one search result from possibly missing/invalid NewPipe fields. Returns null when the
     * URL does not contain a safe YouTube video id.
     */
    internal fun buildSearchResult(
        rawUrl: String?,
        rawTitle: String?,
        rawChannel: String?,
        durationSeconds: Long,
        thumbnailUrl: String?,
        description: String = "",
        isLive: Boolean = false
    ): YouTubeSearchResult? {
        val videoId = MediaUrlParser.extractYouTubeId(rawUrl.orEmpty()) ?: return null
        if (!MediaUrlParser.isSafeYouTubeId(videoId)) return null
        return YouTubeSearchResult(
            videoId = videoId,
            title = rawTitle.orEmpty().trim().ifBlank { FALLBACK_VIDEO_TITLE }.take(160),
            channel = rawChannel.orEmpty().trim().take(100),
            durationSeconds = durationSeconds.coerceAtLeast(0L),
            thumbnailUrl = thumbnailUrl?.trim()?.takeIf { it.isNotBlank() },
            url = "https://www.youtube.com/watch?v=$videoId",
            description = cleanDescription(description),
            isLive = isLive
        )
    }

    private fun StreamInfoItem.isLiveStream(): Boolean =
        streamType == StreamType.LIVE_STREAM || streamType == StreamType.AUDIO_LIVE_STREAM

    private fun cleanDescription(raw: String?): String {
        val text = raw.orEmpty()
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]*>"), " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        return text.take(600)
    }

    /**
     * YouTube trending videos for the configured country/language (tr/TR by default).
     */
    suspend fun trending(): Result<List<YouTubeSearchResult>> = withContext(Dispatchers.IO) {
        try {
            ensureNewPipe()
            val kioskList = ServiceList.YouTube.kioskList
            kioskList.forceLocalization(SEARCH_LOCALIZATION)
            kioskList.forceContentCountry(SEARCH_COUNTRY)
            // NewPipe's YouTube default kiosk is "live"; trending must ask for "Trending" explicitly.
            val extractor = try {
                kioskList.getExtractorById(TRENDING_KIOSK_ID, null)
            } catch (e: ExtractionException) {
                throw IOException(e.message ?: "Trend videolar başlatılamadı.", e)
            }
            extractor.forceLocalization(SEARCH_LOCALIZATION)
            extractor.forceContentCountry(SEARCH_COUNTRY)
            val info = try {
                extractor.fetchPage()
                extractor.initialPage
            } catch (e: ExtractionException) {
                throw IOException(e.message ?: "Trend videolar alınamadı.", e)
            }
            val mapped = info.items.orEmpty()
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { item ->
                    runCatching {
                        buildSearchResult(
                            rawUrl = item.url,
                            rawTitle = item.name,
                            rawChannel = item.uploaderName,
                            durationSeconds = item.duration,
                            thumbnailUrl = item.thumbnails.orEmpty()
                                .maxByOrNull { it.width.toLong() * it.height.toLong() }
                                ?.url,
                            description = item.shortDescription.orEmpty(),
                            isLive = item.isLiveStream()
                        )
                    }.getOrNull()
                }
                .distinctBy { it.videoId }
                .take(MAX_SEARCH_RESULTS)
            Result.success(mapped)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Resolves title/channel/duration/thumbnail for a pasted YouTube link so Link Ekle can show a
     * real result card instead of the old placeholder title. NewPipe stream info is tried first,
     * then YouTube oEmbed as a lightweight fallback.
     */
    suspend fun fetchLinkPreview(videoId: String, force: Boolean = false): Result<YouTubeSearchResult> = withContext(Dispatchers.IO) {
        if (!MediaUrlParser.isSafeYouTubeId(videoId)) {
            return@withContext Result.failure(IllegalArgumentException("Geçersiz YouTube video kimliği."))
        }
        if (force) linkPreviewCache.remove(videoId)
        linkPreviewCache[videoId]?.let { cached ->
            return@withContext Result.success(cached)
        }
        try {
            ensureNewPipe()
            val info = try {
                StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            } catch (e: ExtractionException) {
                throw IOException(e.message ?: "YouTube bilgisi alınamadı.", e)
            }
            val title = info.name.orEmpty().trim().ifBlank { FALLBACK_VIDEO_TITLE }.take(160)
            val channel = info.uploaderName.orEmpty().trim().take(100)
            val thumbnail = info.thumbnails.orEmpty()
                .maxByOrNull { it.width.toLong() * it.height.toLong() }
                ?.url
                ?.takeIf { it.isNotBlank() }
                ?: MediaUrlParser.youtubeThumbnailUrl(videoId)
            val result = YouTubeSearchResult(
                videoId = videoId,
                title = title,
                channel = channel,
                durationSeconds = info.duration.coerceAtLeast(0L),
                thumbnailUrl = thumbnail,
                url = "https://www.youtube.com/watch?v=$videoId",
                description = cleanDescription(info.description?.content),
                isLive = info.streamType == StreamType.LIVE_STREAM ||
                    info.streamType == StreamType.AUDIO_LIVE_STREAM
            )
            linkPreviewCache[videoId] = result
            Result.success(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val fallback = fetchOEmbedPreview(videoId)
            if (fallback != null) {
                linkPreviewCache[videoId] = fallback
                Result.success(fallback)
            } else {
                Result.failure(e)
            }
        }
    }

    private fun fetchOEmbedPreview(videoId: String): YouTubeSearchResult? = runCatching {
        val encoded = URLEncoder.encode("https://www.youtube.com/watch?v=$videoId", "UTF-8")
        val url = "https://www.youtube.com/oembed?url=$encoded&format=json"
        val request = OkRequest.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            val json = JSONObject(response.body?.string().orEmpty())
            val title = json.optString("title").trim().ifBlank { FALLBACK_VIDEO_TITLE }.take(160)
            val channel = json.optString("author_name").trim().take(100)
            val thumbnail = json.optString("thumbnail_url").trim().takeIf { it.isNotBlank() }
                ?: MediaUrlParser.youtubeThumbnailUrl(videoId)
            YouTubeSearchResult(
                videoId = videoId,
                title = title,
                channel = channel,
                durationSeconds = 0L,
                thumbnailUrl = thumbnail,
                url = "https://www.youtube.com/watch?v=$videoId"
            )
        }
    }.getOrNull()

    private data class SubtitlePick(
        val languageCode: String,
        val label: String,
        val url: String,
        val format: MediaFormat?
    )

    private fun pickAndCacheSubtitle(
        subtitles: List<SubtitlesStream>,
        durationMs: Long,
        dir: File?,
        videoId: String
    ): Pair<String, Pair<String, String>>? {
        if (subtitles.isEmpty()) return null
        val candidates = subtitles.filter { it.content.isHttpUrl() }.map { stream ->
            val tag = stream.languageTag?.takeIf { it.isNotBlank() }
                ?: stream.locale?.language?.takeIf { it.isNotBlank() }
                ?: ""
            SubtitlePick(
                languageCode = tag,
                label = stream.displayLanguageName?.takeIf { it.isNotBlank() } ?: tag,
                url = stream.content.orEmpty(),
                format = stream.format
            )
        }
        fun code(c: SubtitlePick): String =
            c.languageCode.trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        val picked = candidates.firstOrNull { code(it) == "tr" }
            ?: candidates.firstOrNull { code(it) == "en" }
            ?: return null
        if (dir == null) return null
        return runCatching {
            val raw = fetchText(picked.url, USER_AGENT) ?: return@runCatching null
            val vtt = YouTubeSubtitleConverter.convertToVtt(raw, picked.format?.name) ?: return@runCatching null
            dir.mkdirs()
            val file = File(dir, "$videoId.vtt")
            file.writeText(vtt)
            val lang = code(picked).ifBlank { "tr" }
            file.absolutePath to (lang to picked.label.ifBlank { if (lang == "tr") "Türkçe" else "English" })
        }.getOrNull()
    }

    fun fetchText(url: String, userAgent: String): String? {
        return runCatching {
            val request = OkRequest.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string()
            }
        }.getOrNull()
    }

    private fun isUsableDelivery(method: DeliveryMethod?): Boolean =
        method == null || method == DeliveryMethod.DASH || method == DeliveryMethod.PROGRESSIVE_HTTP

    private fun String?.isHttpUrl(): Boolean =
        this != null && (startsWith("https://", ignoreCase = true) || startsWith("http://", ignoreCase = true))

    private fun VideoStream.toVideoCandidate(): YouTubeVideoCandidate? {
        val streamUrl = content
        if (!streamUrl.isHttpUrl()) return null
        if (deliveryMethod != null && deliveryMethod != DeliveryMethod.DASH &&
            deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP
        ) return null
        val resolvedHeight = when {
            height > 0 -> height
            else -> resolution?.removeSuffix("p")?.toIntOrNull() ?: 0
        }
        val resolvedWidth = if (width > 0) width else {
            if (resolvedHeight > 0) Math.round(resolvedHeight * 16.0 / 9.0).toInt() else 0
        }
        val family = codecFamilyOf(codec, format, resolvedHeight)
        val mime = if (format == MediaFormat.WEBM) "video/webm" else "video/mp4"
        val codecs = codec?.takeIf { it.isNotBlank() } ?: defaultVideoCodec(family)
        return YouTubeVideoCandidate(
            url = streamUrl!!,
            width = resolvedWidth,
            height = resolvedHeight,
            bitrate = bitrate,
            mimeType = mime,
            codecs = codecs,
            codecFamily = family,
            initStart = initStart,
            initEnd = initEnd,
            indexStart = indexStart,
            indexEnd = indexEnd
        )
    }

    private fun AudioStream.toAudioCandidate(): YouTubeAudioCandidate? {
        val streamUrl = content
        if (!streamUrl.isHttpUrl()) return null
        val resolvedBitrate = if (averageBitrate > 0) averageBitrate else bitrate
        val mime: String
        val codecs: String
        when (format) {
            MediaFormat.M4A -> {
                mime = "audio/mp4"
                codecs = codec?.takeIf { it.isNotBlank() } ?: "mp4a.40.2"
            }
            MediaFormat.WEBMA, MediaFormat.WEBMA_OPUS, MediaFormat.WEBM -> {
                mime = "audio/webm"
                codecs = codec?.takeIf { it.isNotBlank() } ?: "opus"
            }
            MediaFormat.OPUS, MediaFormat.OGG -> {
                mime = "audio/ogg"
                codecs = codec?.takeIf { it.isNotBlank() } ?: "opus"
            }
            else -> {
                mime = "audio/mp4"
                codecs = codec?.takeIf { it.isNotBlank() } ?: "mp4a.40.2"
            }
        }
        return YouTubeAudioCandidate(
            url = streamUrl!!,
            bitrate = resolvedBitrate.coerceAtLeast(1),
            mimeType = mime,
            codecs = codecs,
            initStart = initStart,
            initEnd = initEnd,
            indexStart = indexStart,
            indexEnd = indexEnd
        )
    }

    private fun VideoStream.toMuxedCandidate(): YouTubeMuxedCandidate? {
        val streamUrl = content
        if (!streamUrl.isHttpUrl()) return null
        val resolvedHeight = when {
            height > 0 -> height
            else -> resolution?.removeSuffix("p")?.toIntOrNull() ?: 0
        }
        val mime = if (format == MediaFormat.WEBM) "video/webm" else "video/mp4"
        return YouTubeMuxedCandidate(
            url = streamUrl!!,
            mimeType = mime,
            height = resolvedHeight
        )
    }

    private fun codecFamilyOf(codec: String?, format: MediaFormat?, height: Int): YouTubeCodecFamily {
        val lower = codec?.lowercase(Locale.ROOT).orEmpty()
        return when {
            lower.contains("avc") || lower.contains("h264") || lower.contains("h.264") ->
                YouTubeCodecFamily.AVC
            lower.contains("vp9") || lower.contains("vp09") -> YouTubeCodecFamily.VP9
            lower.contains("av01") || lower.contains("av1") -> YouTubeCodecFamily.AV1
            format == MediaFormat.MPEG_4 -> YouTubeCodecFamily.AVC
            format == MediaFormat.WEBM -> if (height >= 1440) YouTubeCodecFamily.VP9 else YouTubeCodecFamily.VP9
            else -> YouTubeCodecFamily.OTHER
        }
    }

    private fun defaultVideoCodec(family: YouTubeCodecFamily): String = when (family) {
        YouTubeCodecFamily.AVC -> "avc1.640028"
        YouTubeCodecFamily.VP9 -> "vp09.00.40.08"
        YouTubeCodecFamily.AV1 -> "av01.0.08M.08"
        YouTubeCodecFamily.OTHER -> "avc1.640028"
    }

    private class SenkronDownloader : Downloader() {
        override fun execute(request: NpRequest): NpResponse {
            val builder = OkRequest.Builder().url(request.url())
            var hasUserAgent = false
            request.headers()?.forEach { (name, values) ->
                if (name.equals("User-Agent", ignoreCase = true) && values.any { it.isNotBlank() }) {
                    hasUserAgent = true
                }
                values.forEach { value -> builder.addHeader(name, value) }
            }
            if (!hasUserAgent) builder.header("User-Agent", USER_AGENT)
            if (request.headers()?.keys?.none { it.equals("Accept-Language", ignoreCase = true) } == true ||
                request.headers().isNullOrEmpty()
            ) {
                builder.header("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
            }
            val method = request.httpMethod()?.uppercase(Locale.ROOT) ?: "GET"
            val bodyBytes = request.dataToSend()
            val contentType = request.headers()?.entries
                ?.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value?.firstOrNull()
                ?.toMediaTypeOrNull()
            when (method) {
                "POST" -> {
                    val body = (bodyBytes ?: ByteArray(0)).toRequestBody(contentType)
                    builder.post(body)
                }
                "HEAD" -> builder.head()
                else -> if (method != "GET") {
                    builder.method(method, bodyBytes?.toRequestBody(contentType))
                }
            }
            httpClient.newCall(builder.build()).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (response.code == 429 && bodyString.contains("RecaptchaRequired", ignoreCase = true)) {
                    throw ReCaptchaException("YouTube reCAPTCHA isteği", request.url())
                }
                return NpResponse(
                    response.code,
                    response.message,
                    response.headers.toMultimap(),
                    bodyString,
                    response.request.url.toString()
                )
            }
        }
    }
}

