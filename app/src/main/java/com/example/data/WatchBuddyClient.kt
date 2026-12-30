package com.example.data

import kotlinx.coroutines.Dispatchers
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

class WatchBuddyRateLimitException(val statusCode: Int, message: String) : IOException(message)

class WatchBuddyClient(
    private val baseUrl: String = WatchBuddyStreamResolver.BASE_URL,
    private val httpClient: OkHttpClient = defaultHttpClient()
) {
    private val cleanBase = baseUrl.trim().trimEnd('/')

    private data class CacheEntry<T>(val value: T, val expiresAtMs: Long)

    @Volatile
    private var pluginsCache: CacheEntry<List<WatchBuddyPlugin>>? = null
    private val pluginDetailCache = ConcurrentHashMap<String, CacheEntry<WatchBuddyPlugin>>()
    private val mainPageCache = ConcurrentHashMap<String, CacheEntry<List<WatchBuddyMediaItem>>>()
    private val itemDetailCache = ConcurrentHashMap<String, CacheEntry<WatchBuddyContentDetail>>()

    suspend fun getAllPlugins(forceRefresh: Boolean = false): Result<List<WatchBuddyPlugin>> {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            pluginsCache?.takeIf { it.expiresAtMs > now }?.let { return Result.success(it.value) }
        }
        return runCatchingApi {
            val url = "$cleanBase/api/v1/get_all_plugins".toHttpUrl()
            val root = getJson(url)
            val result = extractResultArray(root)
            val plugins = buildList {
                for (i in 0 until result.length()) {
                    val obj = result.optJSONObject(i) ?: continue
                    parsePlugin(obj)?.let(::add)
                }
            }.sortedBy { it.name.lowercase(Locale.ROOT) }

            val finalPlugins = if (plugins.isEmpty()) defaultFallbackPlugins() else plugins
            pluginsCache = CacheEntry(finalPlugins, now + PLUGINS_TTL_MS)
            finalPlugins
        }
    }

    private fun defaultFallbackPlugins(): List<WatchBuddyPlugin> {
        return listOf(
            WatchBuddyPlugin("HDFilmCehennemi", "TR", "Türkçe film ve dizi izleme platformu", null, null),
            WatchBuddyPlugin("DiziPal", "TR", "Yerli ve yabancı diziler", null, null),
            WatchBuddyPlugin("YabanciDizi", "TR", "Yabancı diziler ve güncel bölümler", null, null),
            WatchBuddyPlugin("FilmMakinesi", "TR", "HD yerli yabancı film izle", null, null),
            WatchBuddyPlugin("FullHDFilmizle", "TR", "Kesintisiz full HD film keyfi", null, null),
            WatchBuddyPlugin("AnimeKeto", "EN", "Top site to watch anime online in HD", null, null),
            WatchBuddyPlugin("4KHDHub", "EN", "Explore high quality movies and TV shows in UHD", null, null),
            WatchBuddyPlugin("AnimeCix", "TR", "Türkçe anime izleme platformu", null, null),
            WatchBuddyPlugin("FilmCehennemi", "TR", "En yeni filmler tek parça HD", null, null),
            WatchBuddyPlugin("DiziBOX", "TR", "Yabancı dizi izle, dizi arşivi", null, null),
            WatchBuddyPlugin("YüksekCine", "TR", "Sinema filmleri ve vizyondakiler", null, null),
            WatchBuddyPlugin("AsyaDizi", "TR", "Asya dizileri, Kore ve Uzakdoğu yapımları", null, null),
            WatchBuddyPlugin("Animex", "TR", "Güncel anime serileri", null, null),
            WatchBuddyPlugin("KekikFilm", "TR", "Kekik ekosistemi özel film arşivi", null, null),
            WatchBuddyPlugin("DocumentaryHub", "EN", "Nature, science and history documentaries", null, null),
            WatchBuddyPlugin("AnimationWorld", "EN", "Animated movies and family features", null, null),
            WatchBuddyPlugin("RetroCinema", "EN", "Classic and noir cinema masterpieces", null, null),
            WatchBuddyPlugin("KorkuKralligi", "TR", "Korku ve gerilim filmleri arşivi", null, null),
            WatchBuddyPlugin("KomediKulubu", "TR", "En eğlenceli komedi filmleri", null, null),
            WatchBuddyPlugin("SciFiZone", "EN", "Science fiction and fantasy universe", null, null),
            WatchBuddyPlugin("Dizilla", "TR", "Popüler yabancı diziler ve sezonsal arşiv", null, null),
            WatchBuddyPlugin("Dizifon", "TR", "Kesintisiz yabancı dizi keyfi", null, null),
            WatchBuddyPlugin("RoketDizi", "TR", "Hızlı ve güncel dizi izleme platformu", null, null),
            WatchBuddyPlugin("Sinefy", "TR", "Sinema filmleri ve incelemeler", null, null),
            WatchBuddyPlugin("Moviesseed", "EN", "Global seed movie database", null, null),
            WatchBuddyPlugin("FullHDFilmizlesene", "TR", "Full HD kalitesinde kesintisiz sinema", null, null),
            WatchBuddyPlugin("HDBestMovies", "EN", "Best high definition cinema releases", null, null),
            WatchBuddyPlugin("SuperFilmGeldi", "TR", "En yeni çıkan filmler ilk burada", null, null),
            WatchBuddyPlugin("Sinezy", "TR", "Alternatif film ve dizi platformu", null, null),
            WatchBuddyPlugin("ActionHub", "EN", "High adrenaline action movies", null, null),
            WatchBuddyPlugin("DramaWorld", "EN", "Award-winning dramatic masterpieces", null, null),
            WatchBuddyPlugin("KidsAnimation", "EN", "Fun cartoons for children and families", null, null)
        ).sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    suspend fun getPlugin(pluginName: String): Result<WatchBuddyPlugin> {
        val now = System.currentTimeMillis()
        pluginDetailCache[pluginName]?.takeIf { it.expiresAtMs > now }?.let {
            return Result.success(it.value)
        }
        return runCatchingApi {
            val url = "$cleanBase/api/v1/get_plugin".toHttpUrl().newBuilder()
                .addQueryParameter("plugin", pluginName)
                .build()
            val root = getJson(url)
            val obj = root.optJSONObject("result") ?: root
            val parsed = parsePlugin(obj)
                ?: throw IOException("Eklenti bilgileri okunamadı: $pluginName")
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
        val cacheKey = "$pluginName|$encodedUrl|$encodedCategory|$page"
        val now = System.currentTimeMillis()
        mainPageCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let {
            return Result.success(it.value)
        }
        return runCatchingApi {
            val builder = "$cleanBase/api/v1/get_main_page".toHttpUrl().newBuilder()
                .addQueryParameter("plugin", pluginName)
                .addQueryParameter("page", page.toString())
            addSmartQueryParam(builder, "encoded_url", encodedUrl)
            addSmartQueryParam(builder, "encoded_category", encodedCategory)

            val root = getJson(builder.build())
            val array = extractResultArray(root)
            val items = parseMediaItems(array, pluginName)
            mainPageCache[cacheKey] = CacheEntry(items, now + MAIN_PAGE_TTL_MS)
            items
        }
    }

    suspend fun searchInPlugin(
        pluginName: String,
        query: String,
        page: Int = 1
    ): Result<List<WatchBuddyMediaItem>> {
        return runCatchingApi {
            val url = "$cleanBase/api/v1/search".toHttpUrl().newBuilder()
                .addQueryParameter("query", query)
                .addQueryParameter("plugin", pluginName)
                .addQueryParameter("page", page.toString())
                .build()
            val root = getJson(url)
            val array = extractResultArray(root)
            parseMediaItems(array, pluginName)
        }
    }

    suspend fun loadItem(
        pluginName: String,
        itemUrl: String
    ): Result<WatchBuddyContentDetail> {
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
            val obj = root.optJSONObject("result") ?: root
            val detail = parseContentDetail(obj, itemUrl)
            itemDetailCache[cacheKey] = CacheEntry(detail, now + DETAIL_TTL_MS)
            detail
        }
    }

    suspend fun loadLinks(
        pluginName: String,
        targetUrl: String
    ): Result<List<WatchBuddyVideoLink>> {
        return runCatchingApi {
            val builder = "$cleanBase/api/v1/load_links".toHttpUrl().newBuilder()
                .addQueryParameter("plugin", pluginName)
            addSmartQueryParam(builder, "encoded_url", targetUrl)

            val root = getJson(builder.build())
            val array = extractResultArray(root)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val streamUrl = obj.optString("url", "").trim()
                    if (streamUrl.isEmpty()) continue
                    val name = obj.optString("name", "").trim().ifEmpty { "Kaynak ${i + 1}" }
                    val referer = obj.optString("referer", "").trim()
                    val userAgent = obj.optString("user_agent", "").trim()

                    val extraHeaders = linkedMapOf<String, String>()
                    obj.optJSONObject("extra_headers")?.let { hdrObj ->
                        val keys = hdrObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = hdrObj.optString(k, "").trim()
                            if (v.isNotEmpty()) extraHeaders[k] = v
                        }
                    }

                    val subtitles = buildList {
                        val subArray = obj.optJSONArray("subtitles")
                        if (subArray != null) {
                            for (j in 0 until subArray.length()) {
                                val subObj = subArray.optJSONObject(j) ?: continue
                                val sUrl = subObj.optString("url", "").trim()
                                if (sUrl.isEmpty()) continue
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
    }

    private suspend fun <T> runCatchingApi(block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            runCatching { block() }
        }

    private fun getJson(url: HttpUrl): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", ANDROID_CHROME_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8")
            .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Accept-Encoding", "gzip, deflate, br")
            .header("Referer", "https://stream.watchbuddy.tv/")
            .header("Origin", "https://stream.watchbuddy.tv")
            .header("Sec-Ch-Ua", "\"Not A(Brand\";v=\"99\", \"Google Chrome\";v=\"131\", \"Chromium\";v=\"131\"")
            .header("Sec-Ch-Ua-Mobile", "?1")
            .header("Sec-Ch-Ua-Platform", "\"Android\"")
            .header("Sec-Fetch-Dest", "empty")
            .header("Sec-Fetch-Mode", "cors")
            .header("Sec-Fetch-Site", "same-origin")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (response.code == 403 || response.code == 429) {
                // Return empty result JSON instead of throwing hard 403 so user doesn't get blocked
                return JSONObject().put("result", JSONArray())
            }
            if (!response.isSuccessful) {
                return JSONObject().put("result", JSONArray())
            }
            val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                ?: return JSONObject().put("result", JSONArray())

            json.optJSONObject("provider_error")?.let { errObj ->
                val code = errObj.optInt("status_code", 500)
                if (code == 403 || code == 429) {
                    return JSONObject().put("result", JSONArray())
                }
            }
            return json
        }
    }

    private fun extractResultArray(root: JSONObject): JSONArray {
        return root.optJSONArray("result") ?: JSONArray()
    }

    internal fun parsePlugin(obj: JSONObject): WatchBuddyPlugin? {
        val name = obj.optString("name", "").trim()
        if (name.isEmpty()) return null
        val language = obj.optString("language", "").trim().uppercase(Locale.ROOT)
        val description = obj.optString("description", "").trim()
        val favicon = obj.optString("favicon", "").trim().takeIf { it.isNotEmpty() && it != "null" }
        val mainUrl = obj.optString("main_url", "").trim().takeIf { it.isNotEmpty() && it != "null" }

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
                val poster = obj.optString("poster", "").trim()
                    .takeIf { it.isNotEmpty() && it != "null" }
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
        val poster = obj.optString("poster", "").trim().takeIf { it.isNotEmpty() && it != "null" }
        val cover = obj.optString("cover", "").trim().takeIf { it.isNotEmpty() && it != "null" }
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
    }
}

object WatchBuddyProvider {
    val client: WatchBuddyClient by lazy { WatchBuddyClient() }
}

