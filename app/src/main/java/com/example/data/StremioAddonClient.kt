package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class StremioCatalogRef(
    val type: String,
    val id: String,
    val name: String,
    val supportsSearch: Boolean
)

data class StremioManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val logo: String?,
    val types: List<String>,
    val resources: Set<String>,
    val catalogs: List<StremioCatalogRef>,
    val baseUrl: String
)

/**
 * Standard Stremio Addon Protocol HTTP client (e.g. for self-hosted
 * Batuhan4/hdfilmcehennemi-stremio or any compatible HTTPS/LAN Stremio addon).
 * Uses Cinemeta (Stremio's open metadata catalog) for reliable IMDb ID lookup,
 * posters, synopses, and episode lists when the addon itself exposes only streams.
 */
class StremioAddonClient(
    private val httpGet: (String) -> String = ::defaultHttpGet
) {
    suspend fun fetchManifest(rawAddonUrl: String): Result<StremioManifest> =
        withContext(Dispatchers.IO) {
            runCatching {
                val baseUrl = normalizeAddonBaseUrl(rawAddonUrl)
                    ?: throw IllegalArgumentException("Geçerli bir eklenti adresi girin (ör. https://.../manifest.json).")
                val body = httpGet("$baseUrl/manifest.json")
                parseManifest(body, baseUrl)
            }
        }

    suspend fun searchCatalog(
        query: String,
        rawAddonUrl: String? = null,
        manifest: StremioManifest? = null
    ): Result<List<WatchBuddyMediaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@runCatching emptyList()
            val encoded = encodePathSegment(trimmed)
            val results = linkedMapOf<String, WatchBuddyMediaItem>()

            // 1. Try addon's own search-enabled catalogs first when available
            val baseUrl = rawAddonUrl?.let(::normalizeAddonBaseUrl)
            if (baseUrl != null && manifest != null) {
                for (cat in manifest.catalogs.filter { it.supportsSearch }.take(3)) {
                    val catUrl = "$baseUrl/catalog/${cat.type}/${cat.id}/search=$encoded.json"
                    val parsed = runCatching { parseCatalog(httpGet(catUrl), cat.type) }.getOrDefault(emptyList())
                    parsed.forEach { item -> results.putIfAbsent(item.url, item) }
                }
            }

            // 2. Always query Stremio's official public Cinemeta catalog for accurate IMDb IDs & HD posters
            val movieSearchUrl = "$CINEMETA_BASE_URL/catalog/movie/top/search=$encoded.json"
            val seriesSearchUrl = "$CINEMETA_BASE_URL/catalog/series/top/search=$encoded.json"
            val movies = runCatching { parseCatalog(httpGet(movieSearchUrl), "movie") }.getOrDefault(emptyList())
            val series = runCatching { parseCatalog(httpGet(seriesSearchUrl), "series") }.getOrDefault(emptyList())
            movies.forEach { item -> results.putIfAbsent(item.url, item) }
            series.forEach { item -> results.putIfAbsent(item.url, item) }

            results.values.toList()
        }
    }

    suspend fun loadMeta(
        stremioUri: String,
        rawAddonUrl: String? = null,
        manifest: StremioManifest? = null
    ): Result<WatchBuddyContentDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val (type, id) = parseStremioUri(stremioUri)
                ?: throw IllegalArgumentException("Geçersiz Stremio içerik kimliği.")
            val encodedId = encodePathSegment(id)
            val baseUrl = rawAddonUrl?.let(::normalizeAddonBaseUrl)

            if (baseUrl != null && manifest?.resources?.contains("meta") == true) {
                val addonMeta = runCatching {
                    parseMeta(httpGet("$baseUrl/meta/$type/$encodedId.json"), type, id)
                }.getOrNull()
                if (addonMeta != null) return@runCatching addonMeta
            }

            val cinemetaBody = httpGet("$CINEMETA_BASE_URL/meta/$type/$encodedId.json")
            parseMeta(cinemetaBody, type, id)
                ?: throw IOException("İçerik detayı bulunamadı.")
        }
    }

    suspend fun loadStreams(
        stremioUri: String,
        rawAddonUrl: String
    ): Result<List<WatchBuddyVideoLink>> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = normalizeAddonBaseUrl(rawAddonUrl)
                ?: throw IllegalArgumentException("Önce Stremio eklenti adresini (manifest.json) girip bağlanın.")
            val (type, id) = parseStremioUri(stremioUri)
                ?: throw IllegalArgumentException("Geçersiz Stremio içerik kimliği.")
            val encodedId = encodePathSegment(id)
            val streamUrl = "$baseUrl/stream/$type/$encodedId.json"
            val body = httpGet(streamUrl)
            parseStreams(body, baseUrl)
        }
    }

    companion object {
        const val PLUGIN_NAME = "Stremio Eklentisi"
        const val CINEMETA_BASE_URL = "https://v3-cinemeta.strem.io"
        const val STREMIO_SCHEME_PREFIX = "stremio://"

        fun createPlugin(manifest: StremioManifest? = null): WatchBuddyPlugin = WatchBuddyPlugin(
            name = PLUGIN_NAME,
            language = "TR",
            description = manifest?.description?.takeIf { it.isNotBlank() }
                ?: "Stremio eklenti bağlantısı (hdfilmcehennemi-stremio uyumlu)",
            favicon = manifest?.logo?.takeIf { it.isNotBlank() },
            mainUrl = manifest?.baseUrl,
            mainPage = emptyList()
        )

        fun isStremioPlugin(pluginName: String): Boolean =
            WatchBuddyPrefs.normalizeKey(pluginName) == WatchBuddyPrefs.normalizeKey(PLUGIN_NAME)

        fun isStremioUri(rawUrl: String?): Boolean =
            rawUrl?.trim()?.startsWith(STREMIO_SCHEME_PREFIX, ignoreCase = true) == true

        fun buildStremioUri(type: String, id: String): String =
            "$STREMIO_SCHEME_PREFIX${type.trim().lowercase(Locale.ROOT)}/${id.trim()}"

        fun parseStremioUri(rawUrl: String): Pair<String, String>? {
            val clean = rawUrl.trim()
            if (!clean.startsWith(STREMIO_SCHEME_PREFIX, ignoreCase = true)) return null
            val rest = clean.substring(STREMIO_SCHEME_PREFIX.length).trim('/')
            val slashIdx = rest.indexOf('/')
            if (slashIdx <= 0 || slashIdx >= rest.lastIndex) return null
            val type = rest.substring(0, slashIdx).lowercase(Locale.ROOT)
            val id = rest.substring(slashIdx + 1)
            if (type !in setOf("movie", "series", "tv", "channel")) return null
            if (id.isBlank()) return null
            return type to id
        }

        fun normalizeAddonBaseUrl(raw: String?): String? {
            var value = raw?.trim().orEmpty()
            if (value.isEmpty()) return null
            if (value.startsWith("stremio://", ignoreCase = true)) {
                value = "https://" + value.substring("stremio://".length)
            } else if (!value.startsWith("http://", ignoreCase = true) && !value.startsWith("https://", ignoreCase = true)) {
                val lower = value.lowercase(Locale.ROOT)
                val looksLocal = lower.startsWith("localhost") ||
                    lower.startsWith("127.") ||
                    lower.startsWith("192.168.") ||
                    lower.startsWith("10.")
                value = (if (looksLocal) "http://" else "https://") + value
            }
            val withoutQuery = value.substringBefore('#').substringBefore('?').trim().trimEnd('/')
            val strippedManifest = withoutQuery.replace(Regex("""/manifest\.json$""", RegexOption.IGNORE_CASE), "")
            val trimmed = strippedManifest.trimEnd('/')
            return if (trimmed.length > 8) trimmed else null
        }

        fun parseManifest(rawJson: String, baseUrl: String): StremioManifest {
            val obj = JSONObject(rawJson)
            val name = obj.optString("name", "").trim().ifBlank {
                throw IOException("manifest.json içinde geçerli bir eklenti adı bulunamadı.")
            }
            val id = obj.optString("id", "").trim().ifBlank { name.lowercase(Locale.ROOT) }
            val version = obj.optString("version", "1.0.0").trim()
            val description = obj.optString("description", "").trim()
            val logo = obj.optString("logo", "").trim().takeIf { it.isNotEmpty() && it != "null" }

            val types = parseStringArray(obj.optJSONArray("types"))
            val resources = linkedSetOf<String>()
            val resArr = obj.optJSONArray("resources")
            if (resArr != null) {
                for (i in 0 until resArr.length()) {
                    val entry = resArr.opt(i)
                    when (entry) {
                        is String -> resources.add(entry.lowercase(Locale.ROOT))
                        is JSONObject -> entry.optString("name", "").trim().lowercase(Locale.ROOT)
                            .takeIf { it.isNotEmpty() }?.let(resources::add)
                    }
                }
            }

            val catalogs = mutableListOf<StremioCatalogRef>()
            val catArr = obj.optJSONArray("catalogs")
            if (catArr != null) {
                for (i in 0 until catArr.length()) {
                    val c = catArr.optJSONObject(i) ?: continue
                    val catType = c.optString("type", "").trim().lowercase(Locale.ROOT)
                    val catId = c.optString("id", "").trim()
                    if (catType.isEmpty() || catId.isEmpty()) continue
                    val catName = c.optString("name", catId).trim()
                    var supportsSearch = false
                    val extraArr = c.optJSONArray("extra")
                    if (extraArr != null) {
                        for (j in 0 until extraArr.length()) {
                            val ex = extraArr.optJSONObject(j) ?: continue
                            if (ex.optString("name", "").equals("search", ignoreCase = true)) {
                                supportsSearch = true
                                break
                            }
                        }
                    }
                    val extraSupported = parseStringArray(c.optJSONArray("extraSupported"))
                    if (extraSupported.any { it.equals("search", ignoreCase = true) }) {
                        supportsSearch = true
                    }
                    catalogs.add(StremioCatalogRef(catType, catId, catName, supportsSearch))
                }
            }

            return StremioManifest(
                id = id,
                name = name,
                version = version,
                description = description,
                logo = logo,
                types = types,
                resources = resources,
                catalogs = catalogs,
                baseUrl = baseUrl
            )
        }

        fun parseCatalog(rawJson: String, fallbackType: String): List<WatchBuddyMediaItem> {
            val root = JSONObject(rawJson)
            val metas = root.optJSONArray("metas") ?: return emptyList()
            val out = mutableListOf<WatchBuddyMediaItem>()
            for (i in 0 until metas.length()) {
                val m = metas.optJSONObject(i) ?: continue
                val id = m.optString("id", "").trim()
                val title = m.optString("name", "").trim()
                if (id.isEmpty() || title.isEmpty()) continue
                val type = m.optString("type", fallbackType).trim().ifBlank { fallbackType }
                val poster = m.optString("poster", "").trim()
                    .takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                val year = m.optString("releaseInfo", "").trim()
                val displayTitle = if (year.isNotEmpty() && !title.contains(year.take(4))) {
                    "$title (${year.take(4)})"
                } else {
                    title
                }
                out.add(
                    WatchBuddyMediaItem(
                        title = displayTitle,
                        url = buildStremioUri(type, id),
                        poster = poster,
                        pluginName = PLUGIN_NAME
                    )
                )
            }
            return out
        }

        fun parseMeta(rawJson: String, fallbackType: String, fallbackId: String): WatchBuddyContentDetail? {
            val root = JSONObject(rawJson)
            val meta = root.optJSONObject("meta") ?: return null
            val id = meta.optString("id", fallbackId).trim().ifBlank { fallbackId }
            val type = meta.optString("type", fallbackType).trim().ifBlank { fallbackType }
            val title = meta.optString("name", "").trim().ifBlank { return null }
            val poster = meta.optString("poster", "").trim().takeIf { it.startsWith("http", true) }
            val cover = meta.optString("background", "").trim().takeIf { it.startsWith("http", true) } ?: poster
            val description = meta.optString("description", "").trim().takeIf { it.isNotEmpty() && it != "null" }
            val year = meta.optString("releaseInfo", "").trim().takeIf { it.isNotEmpty() && it != "null" }
            val rating = meta.optString("imdbRating", "").trim().takeIf { it.isNotEmpty() && it != "null" }
            val duration = meta.optString("runtime", "").trim().takeIf { it.isNotEmpty() && it != "null" }
            val genres = parseStringArray(meta.optJSONArray("genres"))
            val cast = parseStringArray(meta.optJSONArray("cast")).take(6).joinToString(", ").takeIf { it.isNotEmpty() }

            val episodes = mutableListOf<WatchBuddyEpisode>()
            if (type.equals("series", ignoreCase = true)) {
                val vids = meta.optJSONArray("videos")
                if (vids != null) {
                    for (i in 0 until vids.length()) {
                        val v = vids.optJSONObject(i) ?: continue
                        val vidId = v.optString("id", "").trim()
                        if (vidId.isEmpty()) continue
                        val season = v.optInt("season", 1)
                        val epNum = v.optInt("episode", v.optInt("number", i + 1))
                        if (season <= 0) continue
                        val epTitle = v.optString("name", "")
                            .ifBlank { v.optString("title", "") }
                            .trim()
                            .ifBlank { "$season. Sezon $epNum. Bölüm" }
                        episodes.add(
                            WatchBuddyEpisode(
                                season = season,
                                episode = epNum,
                                title = epTitle,
                                url = buildStremioUri("series", vidId)
                            )
                        )
                    }
                }
            }

            return WatchBuddyContentDetail(
                title = title,
                url = buildStremioUri(type, id),
                poster = poster,
                cover = cover,
                description = description,
                year = year,
                rating = rating,
                duration = duration,
                tags = genres,
                actors = cast,
                episodes = episodes.sortedWith(compareBy({ it.season }, { it.episode }))
            )
        }

        fun parseStreams(rawJson: String, addonBaseUrl: String): List<WatchBuddyVideoLink> {
            val root = JSONObject(rawJson)
            val arr = root.optJSONArray("streams") ?: return emptyList()
            val results = mutableListOf<WatchBuddyVideoLink>()

            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val rawUrl = s.optString("url", "").trim()
                // Skip torrent infoHash-only streams that ExoPlayer cannot play directly
                if (rawUrl.isEmpty()) continue
                val resolvedUrl = when {
                    rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true) -> rawUrl
                    rawUrl.startsWith("/") -> "${addonBaseUrl.trimEnd('/')}$rawUrl"
                    else -> continue
                }

                val namePart = s.optString("name", "").replace("\n", " ").trim()
                val titlePart = s.optString("title", "")
                    .ifBlank { s.optString("description", "") }
                    .lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.isNotEmpty() }
                    .orEmpty()
                val label = listOf(namePart, titlePart)
                    .filter { it.isNotEmpty() }
                    .joinToString(" • ")
                    .ifBlank { "Akış ${results.size + 1}" }
                    .take(80)

                var referer = ""
                var userAgent = ""
                val extraHeaders = linkedMapOf<String, String>()
                val reqHeaders = s.optJSONObject("behaviorHints")
                    ?.optJSONObject("proxyHeaders")
                    ?.optJSONObject("request")
                if (reqHeaders != null) {
                    val keys = reqHeaders.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = reqHeaders.optString(k, "").trim()
                        if (k.isBlank() || v.isBlank()) continue
                        when {
                            k.equals("referer", ignoreCase = true) -> referer = v
                            k.equals("user-agent", ignoreCase = true) -> userAgent = v
                            else -> extraHeaders[k] = v
                        }
                    }
                }

                val subtitles = mutableListOf<WatchBuddySubtitle>()
                val subsArr = s.optJSONArray("subtitles")
                if (subsArr != null) {
                    for (j in 0 until subsArr.length()) {
                        val sub = subsArr.optJSONObject(j) ?: continue
                        val subUrl = sub.optString("url", "").trim()
                        if (!subUrl.startsWith("http://", true) && !subUrl.startsWith("https://", true)) continue
                        val lang = sub.optString("lang", "Altyazı").trim().ifBlank { "Altyazı" }
                        subtitles.add(WatchBuddySubtitle(name = lang, url = subUrl))
                    }
                }

                results.add(
                    WatchBuddyVideoLink(
                        name = label,
                        url = resolvedUrl,
                        referer = referer,
                        userAgent = userAgent,
                        extraHeaders = extraHeaders,
                        subtitles = subtitles
                    )
                )
            }
            return results.distinctBy { it.url }
        }

        private fun parseStringArray(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val value = arr.optString(i, "").trim()
                if (value.isNotEmpty() && value != "null") out.add(value)
            }
            return out
        }

        private fun encodePathSegment(raw: String): String =
            URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

        private fun defaultHttpGet(urlStr: String): String {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 18_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json, */*")
                setRequestProperty("User-Agent", WatchBuddyClient.ANDROID_CHROME_UA)
            }
            return try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    throw IOException("Eklenti yanıt vermedi (HTTP $code).")
                }
                if (body.isBlank()) {
                    throw IOException("Eklentiden boş yanıt geldi.")
                }
                body
            } finally {
                conn.disconnect()
            }
        }
    }
}
