package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class WatchBuddyRateLimitException(
    val statusCode: Int,
    message: String,
    val requiresVerification: Boolean = false
) : IOException(message)

class WatchBuddyProviderBlockedException(
    val statusCode: Int,
    val pluginName: String,
    val targetUrl: String?,
    message: String,
    val requiresVerification: Boolean = false
) : IOException(message)

class WatchBuddyClient(
    private val baseUrl: String = WatchBuddyStreamResolver.BASE_URL,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    val webBridge: WatchBuddyWebBridge? = null,
    private val directFallback: DirectSiteFallback? = null,
    private val hdDirectClient: HdFilmCehennemiDirectClient = HdFilmCehennemiDirectClient(directFallback),
    private val fullHdDirectClient: FullHdFilmizleseneDirectClient = FullHdFilmizleseneDirectClient(directFallback)
) {
    private val cleanBase = baseUrl.trim().trimEnd('/')

    fun updateDirectSiteDomains(hdFilmUrl: String, fullHdUrl: String) {
        hdDirectClient.setConfiguredBaseUrl(hdFilmUrl)
        fullHdDirectClient.setConfiguredBaseUrl(fullHdUrl)
    }

    private data class CacheEntry<T>(val value: T, val expiresAtMs: Long)

    @Volatile
    private var pluginsCache: CacheEntry<List<WatchBuddyPlugin>>? = null
    private val pluginDetailCache = ConcurrentHashMap<String, CacheEntry<WatchBuddyPlugin>>()
    private val pluginMainUrlCache = ConcurrentHashMap<String, String>()
    private val mainPageCache = ConcurrentHashMap<String, CacheEntry<List<WatchBuddyMediaItem>>>()
    private val itemDetailCache = ConcurrentHashMap<String, CacheEntry<WatchBuddyContentDetail>>()
    private val paceMutex = Mutex()

    @Volatile
    private var lastApiRequestMs = 0L

    private fun effectiveUserAgent(): String =
        webBridge?.cachedUserAgent?.takeIf { it.isNotBlank() } ?: ANDROID_CHROME_UA

    private suspend fun awaitApiPace(minGapMs: Long = 240L) {
        if (minGapMs <= 0L) return
        paceMutex.withLock {
            val now = System.currentTimeMillis()
            val waitMs = (lastApiRequestMs + minGapMs) - now
            if (waitMs > 0L) {
                delay(waitMs)
            }
            lastApiRequestMs = System.currentTimeMillis()
        }
    }

    suspend fun getAllPlugins(forceRefresh: Boolean = false): Result<List<WatchBuddyPlugin>> {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            pluginsCache?.takeIf { it.expiresAtMs > now }?.let { return Result.success(it.value) }
        }
        return runCatchingApi {
            val allPlugins = runCatching {
                val url = "$cleanBase/api/v1/get_all_plugins".toHttpUrl()
                val root = getJson(url, allowEmptyOn404 = true)
                val result = extractResultArray(root)
                parsePluginsCollection(result)
            }.getOrElse { err ->
                if (err is WatchBuddyRateLimitException) throw err
                emptyList()
            }

            val plugins = if (allPlugins.isNotEmpty()) {
                allPlugins
            } else {
                // Fallback to the documented /api/v1/get_plugin_names endpoint in WatchBuddy-tv/Stream
                val namesUrl = "$cleanBase/api/v1/get_plugin_names".toHttpUrl()
                val namesRoot = getJson(namesUrl, allowEmptyOn404 = false)
                val namesArray = extractResultArray(namesRoot)
                buildList {
                    for (i in 0 until namesArray.length()) {
                        val raw = namesArray.opt(i)
                        when (raw) {
                            is String -> {
                                val name = raw.trim()
                                if (name.isNotEmpty()) {
                                    add(
                                        WatchBuddyPlugin(
                                            name = name,
                                            language = "",
                                            description = "",
                                            favicon = null,
                                            mainUrl = null,
                                            mainPage = emptyList()
                                        )
                                    )
                                }
                            }
                            is JSONObject -> parsePlugin(raw)?.let(::add)
                        }
                    }
                }
            }

            if (plugins.isEmpty()) {
                throw IOException("Sağlayıcı listesi şu anda alınamadı. Tekrar deneyin.")
            }

            val sorted = plugins
                .distinctBy { WatchBuddyPrefs.normalizeKey(it.name) }
                .sortedBy { it.name.lowercase(Locale.ROOT) }
            sorted.forEach { p ->
                val urlHint = p.mainUrl ?: p.mainPage.firstOrNull()?.encodedUrl?.let(::decodeUrlComponent)
                if (!urlHint.isNullOrBlank()) {
                    pluginMainUrlCache[WatchBuddyPrefs.normalizeKey(p.name)] = urlHint
                }
            }
            val directFirst = HdFilmCehennemiDirectClient.createPlugin()
            val fullHdSecond = FullHdFilmizleseneDirectClient.createPlugin()
            val combined = listOf(directFirst, fullHdSecond) + sorted.filterNot {
                HdFilmCehennemiDirectClient.isDirectPlugin(it.name) ||
                    FullHdFilmizleseneDirectClient.isFullHdPlugin(it.name)
            }
            pluginsCache = CacheEntry(combined, now + PLUGINS_TTL_MS)
            combined
        }
    }

    suspend fun getPlugin(pluginName: String): Result<WatchBuddyPlugin> {
        if (HdFilmCehennemiDirectClient.isDirectPlugin(pluginName)) {
            return Result.success(HdFilmCehennemiDirectClient.createPlugin())
        }
        if (FullHdFilmizleseneDirectClient.isFullHdPlugin(pluginName)) {
            return Result.success(FullHdFilmizleseneDirectClient.createPlugin())
        }
        val now = System.currentTimeMillis()
        pluginDetailCache[pluginName]?.takeIf { it.expiresAtMs > now }?.let {
            return Result.success(it.value)
        }
        return runCatchingApi {
            val url = "$cleanBase/api/v1/get_plugin".toHttpUrl().newBuilder()
                .addQueryParameter("plugin", pluginName)
                .build()
            val root = getJson(url)
            val obj = root.optJSONObject("result") ?: root.optJSONObject("plugin") ?: root
            val parsed = parsePlugin(obj)
                ?: throw IOException("Eklenti bilgileri okunamadı: $pluginName")
            val urlHint = parsed.mainUrl ?: parsed.mainPage.firstOrNull()?.encodedUrl?.let(::decodeUrlComponent)
            if (!urlHint.isNullOrBlank()) {
                pluginMainUrlCache[WatchBuddyPrefs.normalizeKey(parsed.name)] = urlHint
            }
            pluginDetailCache[pluginName] = CacheEntry(parsed, now + DETAIL_TTL_MS)
            parsed
        }
    }

    suspend fun getMainPage(
        pluginName: String,
        encodedUrl: String,
        encodedCategory: String,
        page: Int = 1
    ): Result<List<WatchBuddyMediaItem>> {
        if (HdFilmCehennemiDirectClient.isDirectPlugin(pluginName)) {
            return hdDirectClient.getMainPage(encodedUrl, page)
        }
        if (FullHdFilmizleseneDirectClient.isFullHdPlugin(pluginName)) {
            return fullHdDirectClient.getMainPage(encodedUrl, page)
        }
        val cacheKey = "$pluginName|$encodedUrl|$encodedCategory|$page"
        val now = System.currentTimeMillis()
        mainPageCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let {
            return Result.success(it.value)
        }
        return runCatchingApi {
            val decodedCategoryUrl = decodeUrlComponent(encodedUrl)
            val root = fetchMainPageJson(pluginName, encodedUrl, encodedCategory, page, forceRaw = false)
            val providerErr = extractProviderError(root)
            val finalRoot = if (providerErr != null && providerErr.status in setOf(400, 403, 404, 429, 503)) {
                delay(750L)
                // First retry using decoded raw parameters (handles double-encoding & burst WAF 403s)
                val decodedCatName = decodeUrlComponent(encodedCategory)
                val retryRoot = runCatching {
                    fetchMainPageJson(
                        pluginName = pluginName,
                        encodedUrl = if (providerErr.status in setOf(400, 403, 404)) decodedCategoryUrl else encodedUrl,
                        encodedCategory = if (providerErr.status in setOf(400, 403, 404)) decodedCatName else encodedCategory,
                        page = page,
                        forceRaw = providerErr.status in setOf(400, 403, 404)
                    )
                }.getOrNull()
                if (retryRoot != null && extractProviderError(retryRoot) == null && extractResultArray(retryRoot).length() > 0) {
                    retryRoot
                } else {
                    root
                }
            } else {
                root
            }

            val finalErr = extractProviderError(finalRoot)
            if (finalErr != null && (finalErr.status == 403 || finalErr.status == 429 || finalErr.status == 503)) {
                val fb = directFallback
                if (fb != null) {
                    val pagedUrl = DirectSiteFallback.buildPagedUrl(decodedCategoryUrl, page)
                    val fetch = fb.fetchHtml(pagedUrl)
                    val parsedItems = if (!fetch.isChallenge && fetch.html.isNotBlank()) {
                        DirectSiteFallback.parseCatalogItems(fetch.html, fetch.finalUrl.ifBlank { pagedUrl }, pluginName)
                    } else {
                        emptyList()
                    }
                    if (parsedItems.isNotEmpty()) {
                        mainPageCache[cacheKey] = CacheEntry(parsedItems, now + MAIN_PAGE_TTL_MS)
                        return@runCatchingApi parsedItems
                    }
                    throw WatchBuddyProviderBlockedException(
                        statusCode = finalErr.status,
                        pluginName = pluginName,
                        targetUrl = pagedUrl,
                        message = if (fetch.isChallenge) {
                            "$pluginName doğrulama istiyor (403)."
                        } else {
                            "$pluginName kaynağı erişim engeli verdi (${finalErr.status})."
                        },
                        requiresVerification = fetch.isChallenge
                    )
                }
            }

            throwIfProviderError(finalRoot, pluginName, decodedCategoryUrl)
            val array = extractResultArray(finalRoot)
            val items = parseMediaItems(array, pluginName)
            mainPageCache[cacheKey] = CacheEntry(items, now + MAIN_PAGE_TTL_MS)
            items
        }
    }

    private suspend fun fetchMainPageJson(
        pluginName: String,
        encodedUrl: String,
        encodedCategory: String,
        page: Int,
        forceRaw: Boolean
    ): JSONObject {
        val builder = "$cleanBase/api/v1/get_main_page".toHttpUrl().newBuilder()
            .addQueryParameter("plugin", pluginName)
            .addQueryParameter("page", page.toString())
        if (forceRaw) {
            builder.addQueryParameter("encoded_url", encodedUrl.trim())
            builder.addQueryParameter("encoded_category", encodedCategory.trim())
        } else {
            addSmartQueryParam(builder, "encoded_url", encodedUrl)
            addSmartQueryParam(builder, "encoded_category", encodedCategory)
        }
        return getJson(builder.build())
    }

    suspend fun searchInPlugin(
        pluginName: String,
        query: String,
        page: Int = 1
    ): Result<List<WatchBuddyMediaItem>> {
        if (HdFilmCehennemiDirectClient.isDirectPlugin(pluginName)) {
            return hdDirectClient.search(query)
        }
        if (FullHdFilmizleseneDirectClient.isFullHdPlugin(pluginName)) {
            return fullHdDirectClient.search(query)
        }
        return runCatchingApi {
            val firstRoot = fetchSearchJson(pluginName, query, page)
            var root = firstRoot
            var providerErr = extractProviderError(root)
            if (providerErr != null && (providerErr.status == 403 || providerErr.status == 429 || providerErr.status == 503)) {
                delay(700L)
                val retryRoot = runCatching { fetchSearchJson(pluginName, query, page) }.getOrNull()
                if (retryRoot != null && extractProviderError(retryRoot) == null) {
                    root = retryRoot
                    providerErr = null
                }
            }

            if (providerErr != null && (providerErr.status == 403 || providerErr.status == 429 || providerErr.status == 503)) {
                val fb = directFallback
                val cachedMain = pluginMainUrlCache[WatchBuddyPrefs.normalizeKey(pluginName)]
                    ?: runCatching {
                        getPlugin(pluginName).getOrNull()?.let { p ->
                            p.mainUrl ?: p.mainPage.firstOrNull()?.encodedUrl?.let(::decodeUrlComponent)
                        }
                    }.getOrNull()
                val searchUrl = DirectSiteFallback.buildSearchUrl(cachedMain, null, query)
                if (fb != null && !searchUrl.isNullOrBlank()) {
                    val fetch = fb.fetchHtml(searchUrl)
                    val items = if (!fetch.isChallenge && fetch.html.isNotBlank()) {
                        DirectSiteFallback.parseCatalogItems(fetch.html, fetch.finalUrl.ifBlank { searchUrl }, pluginName)
                    } else {
                        emptyList()
                    }
                    if (items.isNotEmpty()) {
                        return@runCatchingApi items
                    }
                    throw WatchBuddyProviderBlockedException(
                        statusCode = providerErr.status,
                        pluginName = pluginName,
                        targetUrl = cachedMain ?: searchUrl,
                        message = if (fetch.isChallenge) {
                            "$pluginName araması doğrulama istiyor (403)."
                        } else {
                            "$pluginName kaynağı erişim engeli verdi (${providerErr.status})."
                        },
                        requiresVerification = fetch.isChallenge
                    )
                }
            }
            throwIfProviderError(root, pluginName, pluginMainUrlCache[WatchBuddyPrefs.normalizeKey(pluginName)])
            val primaryItems = parseMediaItems(extractResultArray(root), pluginName)
            if (primaryItems.isNotEmpty()) return@runCatchingApi primaryItems

            // Many Turkish providers miss results when query contains diacritics (e.g. "örümcek adam" -> "orumcek adam")
            val asciiQuery = foldTurkish(query)
            if (asciiQuery != query.trim() && asciiQuery.length >= 2) {
                val asciiRoot = runCatching { fetchSearchJson(pluginName, asciiQuery, page) }.getOrNull()
                if (asciiRoot != null && extractProviderError(asciiRoot) == null) {
                    val asciiItems = parseMediaItems(extractResultArray(asciiRoot), pluginName)
                    if (asciiItems.isNotEmpty()) return@runCatchingApi asciiItems
                }
            }
            emptyList()
        }
    }

    private suspend fun fetchSearchJson(pluginName: String, query: String, page: Int): JSONObject {
        val url = "$cleanBase/api/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query.trim())
            .addQueryParameter("plugin", pluginName)
            .addQueryParameter("page", page.toString())
            .build()
        return getJson(url)
    }

    suspend fun loadItem(
        pluginName: String,
        itemUrl: String
    ): Result<WatchBuddyContentDetail> {
        if (HdFilmCehennemiDirectClient.isDirectPlugin(pluginName)) {
            return hdDirectClient.loadItem(itemUrl)
        }
        if (FullHdFilmizleseneDirectClient.isFullHdPlugin(pluginName)) {
            return fullHdDirectClient.loadItem(itemUrl)
        }
        val cacheKey = "$pluginName|$itemUrl"
        val now = System.currentTimeMillis()
        itemDetailCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let {
            return Result.success(it.value)
        }
        return runCatchingApi {
            val builder = "$cleanBase/api/v1/load_item".toHttpUrl().newBuilder()
                .addQueryParameter("plugin", pluginName)
            addSmartQueryParam(builder, "encoded_url", itemUrl)

            val root = getJson(builder.build())
            val providerErr = extractProviderError(root)
            if (providerErr != null && (providerErr.status == 403 || providerErr.status == 429 || providerErr.status == 503)) {
                val fb = directFallback
                val decodedItemUrl = decodeUrlComponent(itemUrl)
                if (fb != null) {
                    val fetch = fb.fetchHtml(decodedItemUrl)
                    if (!fetch.isChallenge && fetch.html.length > 200) {
                        val detail = DirectSiteFallback.parseDetail(fetch.html, fetch.finalUrl.ifBlank { decodedItemUrl })
                        itemDetailCache[cacheKey] = CacheEntry(detail, now + DETAIL_TTL_MS)
                        return@runCatchingApi detail
                    }
                    throw WatchBuddyProviderBlockedException(
                        statusCode = providerErr.status,
                        pluginName = pluginName,
                        targetUrl = decodedItemUrl,
                        message = if (fetch.isChallenge) {
                            "$pluginName içeriği doğrulama istiyor (403)."
                        } else {
                            "$pluginName kaynağı erişim engeli verdi (${providerErr.status})."
                        },
                        requiresVerification = fetch.isChallenge
                    )
                }
            }
            throwIfProviderError(root, pluginName, itemUrl)
            val obj = root.optJSONObject("result") ?: root.optJSONObject("data") ?: root
            val detail = parseContentDetail(obj, itemUrl)
            itemDetailCache[cacheKey] = CacheEntry(detail, now + DETAIL_TTL_MS)
            detail
        }
    }

    suspend fun loadLinks(
        pluginName: String,
        targetUrl: String
    ): Result<List<WatchBuddyVideoLink>> {
        if (HdFilmCehennemiDirectClient.isDirectPlugin(pluginName)) {
            return hdDirectClient.loadLinks(targetUrl)
        }
        if (FullHdFilmizleseneDirectClient.isFullHdPlugin(pluginName)) {
            return fullHdDirectClient.loadLinks(targetUrl)
        }
        return runCatchingApi {
            val builder = "$cleanBase/api/v1/load_links".toHttpUrl().newBuilder()
                .addQueryParameter("plugin", pluginName)
            addSmartQueryParam(builder, "encoded_url", targetUrl)
            val reqUrl = builder.build()

            var root = getJson(reqUrl)
            var providerErr = extractProviderError(root)
            if (providerErr != null && (providerErr.status == 403 || providerErr.status == 429 || providerErr.status == 503)) {
                delay(650L)
                val retryRoot = runCatching { getJson(reqUrl) }.getOrNull()
                if (retryRoot != null && extractProviderError(retryRoot) == null) {
                    root = retryRoot
                    providerErr = null
                }
            }

            val decodedTarget = decodeUrlComponent(targetUrl)
            if (providerErr != null && (providerErr.status == 403 || providerErr.status == 429 || providerErr.status == 503)) {
                val fb = directFallback
                if (fb != null) {
                    val fetch = fb.fetchHtml(decodedTarget)
                    val links = if (!fetch.isChallenge && fetch.html.isNotBlank()) {
                        DirectSiteFallback.parseVideoLinks(fetch.html, fetch.finalUrl.ifBlank { decodedTarget })
                    } else {
                        emptyList()
                    }
                    if (links.isNotEmpty()) {
                        return@runCatchingApi links
                    }
                    throw WatchBuddyProviderBlockedException(
                        statusCode = providerErr.status,
                        pluginName = pluginName,
                        targetUrl = decodedTarget,
                        message = if (fetch.isChallenge) {
                            "$pluginName video bağlantısı doğrulama istiyor (403)."
                        } else {
                            "$pluginName kaynağı erişim engeli verdi (${providerErr.status})."
                        },
                        requiresVerification = fetch.isChallenge
                    )
                }
            }
            throwIfProviderError(root, pluginName, decodedTarget)
            val array = extractLinksArray(root)
            val parsed = parseVideoLinks(array)
            if (parsed.isNotEmpty()) return@runCatchingApi parsed

            // Last-chance direct HTML scan when API returns empty without error
            val fb = directFallback
            if (fb != null && decodedTarget.startsWith("http", ignoreCase = true)) {
                val fetch = fb.fetchHtml(decodedTarget)
                if (!fetch.isChallenge && fetch.html.isNotBlank()) {
                    val directLinks = DirectSiteFallback.parseVideoLinks(fetch.html, fetch.finalUrl.ifBlank { decodedTarget })
                    if (directLinks.isNotEmpty()) return@runCatchingApi directLinks
                }
            }
            emptyList()
        }
    }

    private fun extractLinksArray(root: JSONObject): JSONArray {
        root.optJSONArray("result")?.let { return it }
        root.optJSONArray("links")?.let { return it }
        root.optJSONArray("streams")?.let { return it }
        root.optJSONArray("data")?.let { return it }
        return extractResultArray(root)
    }

    private fun parseVideoLinks(array: JSONArray): List<WatchBuddyVideoLink> {
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val rawStreamUrl = obj.optString("url", "").trim()
                    .ifBlank { obj.optString("file", "").trim() }
                    .ifBlank { obj.optString("src", "").trim() }
                val streamUrl = WatchBuddyStreamResolver.normalizeAssetUrl(rawStreamUrl, cleanBase) ?: continue
                val name = obj.optString("name", "").trim()
                    .ifBlank { obj.optString("label", "").trim() }
                    .ifEmpty { "Kaynak ${i + 1}" }
                val referer = obj.optString("referer", "").trim()
                    .ifBlank { obj.optString("referrer", "").trim() }
                val userAgent = obj.optString("user_agent", "").trim()
                    .ifBlank { obj.optString("userAgent", "").trim() }

                val extraHeaders = linkedMapOf<String, String>()
                listOf("extra_headers", "headers", "http_headers").forEach { key ->
                    obj.optJSONObject(key)?.let { hdrObj ->
                        val keys = hdrObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = hdrObj.optString(k, "").trim()
                            if (v.isNotEmpty() && !extraHeaders.containsKey(k)) extraHeaders[k] = v
                        }
                    }
                }

                val subtitles = buildList {
                    val subArray = obj.optJSONArray("subtitles")
                    if (subArray != null) {
                        for (j in 0 until subArray.length()) {
                            val subObj = subArray.optJSONObject(j) ?: continue
                            val sUrl = WatchBuddyStreamResolver.normalizeAssetUrl(
                                subObj.optString("url", ""),
                                cleanBase
                            ) ?: continue
                            val sName = subObj.optString("name", "").trim()
                                .ifEmpty { "Altyazı ${j + 1}" }
                            add(WatchBuddySubtitle(name = sName, url = sUrl))
                        }
                    }
                }

                add(
                    WatchBuddyVideoLink(
                        name = name,
                        url = streamUrl,
                        referer = referer,
                        userAgent = userAgent,
                        extraHeaders = extraHeaders,
                        subtitles = subtitles
                    )
                )
            }
        }
    }

    private suspend fun <T> runCatchingApi(block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            runCatching { block() }
        }

    /**
     * Fetches JSON from WatchBuddy Stream API cleanly via OkHttp first.
     * Notice: Do NOT manually set `Accept-Encoding` so OkHttp transparently decodes gzip!
     * Also avoid contradictory Sec-Ch-Ua / Sec-Fetch headers that trigger Cloudflare 403.
     * If OkHttp receives a 403 / Cloudflare challenge / HTML interstitial, automatically
     * falls back to the real Android Chromium WebView bridge (with shared CookieManager).
     */
    private suspend fun getJson(
        url: HttpUrl,
        allowEmptyOn404: Boolean = false,
        retryOn429: Boolean = true
    ): JSONObject {
        awaitApiPace()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", effectiveUserAgent())
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Referer", "$cleanBase/")
            .get()
            .build()

        val httpOutcome = httpClient.newCall(request).execute().use { response ->
            val code = response.code
            val cfMitigated = response.header("cf-mitigated")
            val retryAfterSec = response.header("Retry-After")?.toLongOrNull()
            val bodyStr = response.body?.string().orEmpty()
            HttpOutcome(code, bodyStr, cfMitigated, retryAfterSec)
        }

        val isChallenge = httpOutcome.cfMitigated.equals("challenge", ignoreCase = true) ||
            WatchBuddyWebBridge.isCloudflareChallengeBody(httpOutcome.body)

        if (httpOutcome.code == 404 && allowEmptyOn404 && !isChallenge) {
            return JSONObject().put("result", JSONArray())
        }

        // If Cloudflare / bot WAF returns 403 or HTML challenge, route through real WebView
        if ((httpOutcome.code == 403 || isChallenge || looksLikeUnexpectedHtml(httpOutcome.body)) && webBridge != null) {
            val bridgeResp = webBridge.fetchJson(url.toString())
            if (bridgeResp.statusCode in 200..299 && !bridgeResp.isChallenge) {
                return parseJsonObjectOrWrapArray(bridgeResp.body)
                    ?: throw IOException("Sunucudan geçersiz yanıt alındı.")
            }
            if (bridgeResp.isChallenge || bridgeResp.statusCode == 403) {
                throw WatchBuddyRateLimitException(
                    statusCode = 403,
                    message = "Erişim doğrulaması gerekiyor (403). Doğrula butonuna dokunup devam edebilirsin.",
                    requiresVerification = true
                )
            }
            if (bridgeResp.statusCode == 429) {
                throw WatchBuddyRateLimitException(
                    statusCode = 429,
                    message = "Çok fazla istek gönderildi (429). Biraz bekleyip tekrar deneyin."
                )
            }
            if (bridgeResp.statusCode == 404 && allowEmptyOn404) {
                return JSONObject().put("result", JSONArray())
            }
            throw IOException(bridgeResp.error ?: "Sunucu hatası (${bridgeResp.statusCode}).")
        }

        if (httpOutcome.code == 429) {
            if (retryOn429) {
                val waitMs = ((httpOutcome.retryAfterSec ?: 2L).coerceIn(1L, 5L)) * 1000L
                delay(waitMs)
                return getJson(url, allowEmptyOn404 = allowEmptyOn404, retryOn429 = false)
            }
            throw WatchBuddyRateLimitException(
                statusCode = 429,
                message = "Çok fazla istek gönderildi (429). Lütfen birkaç saniye bekleyip tekrar deneyin."
            )
        }

        if (httpOutcome.code == 403 || isChallenge) {
            throw WatchBuddyRateLimitException(
                statusCode = 403,
                message = "Erişim engeli (403). Doğrulama gerekiyor veya sağlayıcı geçici olarak engelli.",
                requiresVerification = isChallenge || webBridge != null
            )
        }

        if (httpOutcome.code !in 200..299) {
            throw IOException("Sunucu yanıt vermedi (HTTP ${httpOutcome.code}).")
        }

        return parseJsonObjectOrWrapArray(httpOutcome.body)
            ?: throw IOException("API yanıtı okunamadı.")
    }

    private data class ProviderErrorInfo(val status: Int, val detail: String)

    private fun extractProviderError(root: JSONObject): ProviderErrorInfo? {
        val errObj = root.optJSONObject("provider_error") ?: return null
        val status = errObj.optInt("status_code", 0)
        val detail = errObj.optString("detail", "").ifBlank {
            errObj.optString("message", "")
        }
        return ProviderErrorInfo(status, detail)
    }

    private fun throwIfProviderError(root: JSONObject, pluginName: String, targetUrl: String? = null) {
        val err = extractProviderError(root) ?: return
        val detail = err.detail.ifBlank { "Sağlayıcı geçici olarak yanıt vermiyor ($pluginName)." }
        if (err.status == 403 || err.status == 429 || err.status == 503) {
            throw WatchBuddyProviderBlockedException(
                statusCode = err.status,
                pluginName = pluginName,
                targetUrl = targetUrl,
                message = "$pluginName kaynağı erişim engeli verdi (${err.status}).",
                requiresVerification = directFallback != null && !targetUrl.isNullOrBlank()
            )
        }
        if (err.status >= 400 || err.detail.isNotBlank()) {
            throw IOException(detail)
        }
    }

    private fun parseJsonObjectOrWrapArray(raw: String): JSONObject? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("[")) {
            return runCatching { JSONObject().put("result", JSONArray(trimmed)) }.getOrNull()
        }
        if (!trimmed.startsWith("{")) return null
        return runCatching { JSONObject(trimmed) }.getOrNull()
    }

    private fun looksLikeUnexpectedHtml(body: String): Boolean {
        val start = body.trimStart().take(64).lowercase(Locale.ROOT)
        return start.startsWith("<!doctype html") || start.startsWith("<html")
    }

    private data class HttpOutcome(
        val code: Int,
        val body: String,
        val cfMitigated: String?,
        val retryAfterSec: Long?
    )

    private fun extractResultArray(root: JSONObject): JSONArray {
        root.optJSONArray("result")?.let { return it }
        root.optJSONArray("plugins")?.let { return it }
        root.optJSONArray("data")?.let { return it }
        // Some KekikStreamAPI builds return {"result": {"PluginA": {...}, "PluginB": {...}}}
        val resObj = root.optJSONObject("result")
        if (resObj != null) {
            val arr = JSONArray()
            val keys = resObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val child = resObj.optJSONObject(key)
                if (child != null) {
                    if (!child.has("name")) child.put("name", key)
                    arr.put(child)
                }
            }
            if (arr.length() > 0) return arr
        }
        return JSONArray()
    }

    private fun parsePluginsCollection(array: JSONArray): List<WatchBuddyPlugin> {
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                parsePlugin(obj)?.let(::add)
            }
        }
    }

    internal fun parsePlugin(obj: JSONObject): WatchBuddyPlugin? {
        val name = obj.optString("name", "").trim()
        if (name.isEmpty()) return null
        val language = obj.optString("language", "").trim().uppercase(Locale.ROOT)
            .takeUnless { it == "NULL" }.orEmpty()
        val description = obj.optString("description", "").trim()
            .takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()
        val rawFavicon = obj.optString("favicon", "").trim()
            .ifBlank { obj.optString("icon", "").trim() }
        val favicon = WatchBuddyStreamResolver.normalizeAssetUrl(rawFavicon, cleanBase)
        val rawMainUrl = obj.optString("main_url", "").trim()
            .ifBlank { obj.optString("url", "").trim() }
        val mainUrl = WatchBuddyStreamResolver.normalizeAssetUrl(rawMainUrl, cleanBase)

        val categories = buildList {
            val mainPageObj = obj.optJSONObject("main_page")
            if (mainPageObj != null) {
                val keys = mainPageObj.keys()
                while (keys.hasNext()) {
                    val encodedUrl = keys.next()
                    val encodedName = mainPageObj.optString(encodedUrl, "").trim()
                    if (encodedUrl.isNotBlank() && encodedName.isNotBlank()) {
                        add(
                            WatchBuddyCategory(
                                encodedUrl = encodedUrl,
                                encodedName = encodedName,
                                displayName = decodeUrlComponent(encodedName)
                            )
                        )
                    }
                }
            } else {
                val mainPageArr = obj.optJSONArray("main_page")
                if (mainPageArr != null) {
                    for (i in 0 until mainPageArr.length()) {
                        val cObj = mainPageArr.optJSONObject(i) ?: continue
                        val cUrl = cObj.optString("url", "").trim()
                            .ifBlank { cObj.optString("encoded_url", "").trim() }
                        val cName = cObj.optString("name", "").trim()
                            .ifBlank { cObj.optString("category", "").trim() }
                        if (cUrl.isNotBlank() && cName.isNotBlank()) {
                            add(
                                WatchBuddyCategory(
                                    encodedUrl = cUrl,
                                    encodedName = cName,
                                    displayName = decodeUrlComponent(cName)
                                )
                            )
                        }
                    }
                }
            }
        }

        return WatchBuddyPlugin(
            name = name,
            language = language,
            description = description,
            favicon = favicon,
            mainUrl = mainUrl,
            mainPage = categories
        )
    }

    private fun parseMediaItems(array: JSONArray, pluginName: String): List<WatchBuddyMediaItem> {
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val itemUrl = obj.optString("url", "").trim()
                val title = obj.optString("title", "").trim()
                if (itemUrl.isEmpty() || title.isEmpty()) continue
                val poster = WatchBuddyStreamResolver.normalizeAssetUrl(
                    obj.optString("poster", ""),
                    cleanBase
                )
                add(
                    WatchBuddyMediaItem(
                        title = title,
                        url = itemUrl,
                        poster = poster,
                        pluginName = pluginName
                    )
                )
            }
        }
    }

    internal fun parseContentDetail(obj: JSONObject, fallbackUrl: String): WatchBuddyContentDetail {
        val title = obj.optString("title", "").trim().ifEmpty { "İçerik" }
        val url = obj.optString("url", "").trim().ifEmpty { fallbackUrl }
        val poster = WatchBuddyStreamResolver.normalizeAssetUrl(obj.optString("poster", ""), cleanBase)
        val cover = WatchBuddyStreamResolver.normalizeAssetUrl(obj.optString("cover", ""), cleanBase)
        val description = obj.optString("description", "").trim().takeIf { it.isNotEmpty() && it != "null" }
        val year = optNonBlankString(obj, "year")
        val rating = optNonBlankString(obj, "rating")
        val duration = optNonBlankString(obj, "duration")

        val tags = buildList {
            val arr = obj.optJSONArray("tags")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val t = arr.optString(i, "").trim()
                    if (t.isNotEmpty() && t != "null") add(t)
                }
            } else {
                val raw = obj.optString("tags", "").trim()
                if (raw.isNotEmpty() && raw != "null") {
                    raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach(::add)
                }
            }
        }

        val actors = run {
            val arr = obj.optJSONArray("actors")
            if (arr != null) {
                buildList {
                    for (i in 0 until arr.length()) {
                        val a = arr.optString(i, "").trim()
                        if (a.isNotEmpty() && a != "null") add(a)
                    }
                }.joinToString(", ").takeIf { it.isNotEmpty() }
            } else {
                obj.optString("actors", "").trim().takeIf { it.isNotEmpty() && it != "null" }
            }
        }

        val episodes = buildList {
            val epArray = obj.optJSONArray("episodes")
            if (epArray != null) {
                var fallbackIdx = 1
                for (i in 0 until epArray.length()) {
                    val epObj = epArray.optJSONObject(i) ?: continue
                    val epUrl = epObj.optString("url", "").trim()
                    if (epUrl.isEmpty()) continue
                    val seasonNum = epObj.optInt("season", 1).let { if (it <= 0) 1 else it }
                    val epNum = epObj.optInt("episode", fallbackIdx).let { if (it <= 0) fallbackIdx else it }
                    val epTitle = epObj.optString("title", "").trim()
                        .takeIf { it.isNotEmpty() && it != "null" }
                        ?: "$seasonNum. Sezon $epNum. Bölüm"
                    add(
                        WatchBuddyEpisode(
                            season = seasonNum,
                            episode = epNum,
                            title = epTitle,
                            url = epUrl
                        )
                    )
                    fallbackIdx++
                }
            }
        }.sortedWith(compareBy({ it.season }, { it.episode }))

        return WatchBuddyContentDetail(
            title = title,
            url = url,
            poster = poster,
            cover = cover,
            description = description,
            year = year,
            rating = rating,
            duration = duration,
            tags = tags,
            actors = actors,
            episodes = episodes
        )
    }

    private fun optNonBlankString(obj: JSONObject, key: String): String? {
        if (obj.isNull(key)) return null
        val raw = obj.opt(key)?.toString()?.trim().orEmpty()
        return raw.takeIf { it.isNotEmpty() && it != "null" && it != "0" && it != "0.0" }
    }

    private fun addSmartQueryParam(builder: HttpUrl.Builder, key: String, value: String) {
        val trimmed = value.trim()
        val hasReservedRaw = trimmed.contains("://") ||
            trimmed.contains(" ") ||
            trimmed.contains("?") ||
            trimmed.contains("&") ||
            trimmed.startsWith("{")
        val looksPreEncoded = !hasReservedRaw &&
            (trimmed.contains("%") || trimmed.contains("+")) &&
            SAFE_ENCODED_CHARS.matches(trimmed)

        if (looksPreEncoded) {
            builder.addEncodedQueryParameter(key, trimmed)
        } else {
            builder.addQueryParameter(key, trimmed)
        }
    }

    companion object {
        private const val PLUGINS_TTL_MS = 15 * 60 * 1000L
        private const val MAIN_PAGE_TTL_MS = 10 * 60 * 1000L
        private const val DETAIL_TTL_MS = 20 * 60 * 1000L
        private val SAFE_ENCODED_CHARS = Regex("^[A-Za-z0-9\\-._~%+/=:]+$")

        const val ANDROID_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .cookieJar(WatchBuddyCookieJar())
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        fun decodeUrlComponent(raw: String): String {
            return runCatching {
                URLDecoder.decode(raw.replace("+", " "), "UTF-8")
            }.getOrDefault(raw)
        }

        fun foldTurkish(input: String): String = input.trim()
            .replace('ç', 'c').replace('Ç', 'C')
            .replace('ğ', 'g').replace('Ğ', 'G')
            .replace('ı', 'i').replace('İ', 'I')
            .replace('ö', 'o').replace('Ö', 'O')
            .replace('ş', 's').replace('Ş', 'S')
            .replace('ü', 'u').replace('Ü', 'U')
    }
}

object WatchBuddyProvider {
    @Volatile
    private var contextClient: WatchBuddyClient? = null

    val client: WatchBuddyClient by lazy { WatchBuddyClient() }

    fun getClient(context: Context): WatchBuddyClient {
        contextClient?.let { return it }
        synchronized(this) {
            contextClient?.let { return it }
            val appCtx = context.applicationContext
            val bridge = WatchBuddyWebBridge(appCtx)
            val fallback = DirectSiteFallback(appCtx)
            return WatchBuddyClient(
                webBridge = bridge,
                directFallback = fallback
            ).also { contextClient = it }
        }
    }
}
