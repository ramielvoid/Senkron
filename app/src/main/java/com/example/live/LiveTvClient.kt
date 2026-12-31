package com.example.live

import com.example.nuvio.NuvioManifestClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * BigBull Canlı TV Nuvio addon client.
 *
 * Uses the existing Nuvio manifest HTTP layer and the addon files under
 * nuvio/addon-live/ (catalog/tv/canlitv.json, stream/tv/{id}.json and
 * live-resolvers.json). Direct HLS streams carry User-Agent/Referer headers;
 * channels with an empty stream list are resolved through live-resolvers.json
 * by fetching the resolver page and extracting the m3u8 with Regex1.
 */
object LiveTvClient {
    const val ADDON_BASE_URL =
        "https://raw.githubusercontent.com/F0Rextasy/bigbullapp-cs/master/nuvio/addon-live"
    const val MANIFEST_URL = "$ADDON_BASE_URL/manifest.json"
    const val ALL_CATALOG_URL = "$ADDON_BASE_URL/catalog/tv/canlitv.json"
    const val RESOLVERS_URL = "$ADDON_BASE_URL/live-resolvers.json"

    @Volatile
    private var resolversCache: Map<String, List<LiveTvResolver>>? = null

    suspend fun loadChannels(force: Boolean = false): Result<List<LiveChannel>> = withContext(Dispatchers.IO) {
        try {
            // Manifest is fetched first through the shared Nuvio client and validated.
            val manifestRaw = NuvioManifestClient.fetchLiveTvManifestRaw()
            val manifest = JSONObject(manifestRaw)
            val manifestId = manifest.optString("id").trim()
            if (manifestId != "org.bigbull.canlitv") {
                throw IOException("Canlı TV manifest kimliği beklenenden farklı: $manifestId")
            }
            val catalogRaw = NuvioManifestClient.fetchText(ALL_CATALOG_URL)
            val channels = parseCatalog(catalogRaw)
            if (channels.isEmpty()) throw IOException("Canlı TV kanal listesi boş")
            if (force) resolversCache = null
            Result.success(channels)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun resolveStream(channel: LiveChannel): Result<LiveTvStream> = withContext(Dispatchers.IO) {
        try {
            val direct = fetchDirectStream(channel.id)
            if (direct != null) return@withContext Result.success(direct)

            val resolvers = resolversFor(channel.id)
            if (resolvers.isNullOrEmpty()) {
                return@withContext Result.failure(IOException("Bu kanal için oynatılabilir akış bulunamadı."))
            }
            var sawWebMode = false
            for (resolver in resolvers) {
                val resolved = runCatching { resolveWith(resolver, channel) }.getOrNull()
                if (resolved != null) return@withContext Result.success(resolved)
                if (resolver.type == "web_mode") sawWebMode = true
            }
            val message = if (sawWebMode) {
                "Bu kanal web/YouTube embed üzerinden yayın yapıyor; uygulama içi oynatma desteklenmiyor."
            } else {
                "Kanal akışı çözülemedi. Lütfen tekrar dene."
            }
            Result.failure(IOException(message))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchDirectStream(channelId: String): LiveTvStream? {
        val raw = runCatching {
            NuvioManifestClient.fetchText("$ADDON_BASE_URL/stream/tv/$channelId.json")
        }.getOrNull() ?: return null
        return parseStreamResponse(raw, channelId)
    }

    private fun resolversFor(channelId: String): List<LiveTvResolver>? {
        val cached = resolversCache ?: synchronized(this) {
            resolversCache ?: runCatching {
                parseResolvers(NuvioManifestClient.fetchText(RESOLVERS_URL))
            }.getOrNull()?.also { resolversCache = it }
        } ?: return null
        return cached[channelId]
    }

    private fun resolveWith(resolver: LiveTvResolver, channel: LiveChannel): LiveTvStream? {
        if (resolver.url.isBlank()) return null
        val body = NuvioManifestClient.fetchText(resolver.url, resolver.headers)
        val url = extractResolverUrl(resolver, body) ?: return null
        return LiveTvStream(
            url = url,
            title = channel.name,
            headers = resolver.headers,
            isLive = true
        )
    }

    /** Extracts the playable m3u8 URL from a resolver page response using the addon's Regex1. */
    internal fun extractResolverUrl(resolver: LiveTvResolver, body: String): String? {
        val extractedUrl: String? = when (resolver.type) {
            "tekli_regex_mode", "tekli_regex_replace_mode" -> {
                val pattern = resolver.params["Regex1"] ?: resolver.params["regex1"] ?: return null
                val match = runCatching { Regex(pattern).find(body) }.getOrNull() ?: return null
                val raw = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: match.value.takeIf { it.isNotBlank() }
                raw?.let { unescapeExtractedUrl(it) }
            }
            "web_mode" -> {
                // Some pages embed the HLS URL directly even though the addon tag is web_mode.
                val match = Regex("""https?://[^"'\s\\]+?\.m3u8[^"'\s\\]*""").find(body)
                match?.value?.let { unescapeExtractedUrl(it) }
            }
            else -> null
        }
        return extractedUrl?.trim()?.takeIf {
            it.startsWith("http://", true) || it.startsWith("https://", true)
        }
    }

    internal fun parseCatalog(raw: String): List<LiveChannel> {
        val root = JSONObject(raw)
        val metas = root.optJSONArray("metas") ?: return emptyList()
        val out = mutableListOf<LiveChannel>()
        for (i in 0 until metas.length()) {
            val o = metas.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val name = o.optString("name").trim()
            if (id.isEmpty() || name.isEmpty()) continue
            val poster = o.optString("poster").trim().takeIf { it.isNotBlank() }
            val background = o.optString("background").trim().takeIf { it.isNotBlank() }
            val genresArr = o.optJSONArray("genres") ?: JSONArray()
            val genres = mutableListOf<String>()
            for (j in 0 until genresArr.length()) {
                val g = genresArr.optString(j).trim()
                if (g.isNotEmpty()) genres.add(g)
            }
            out.add(
                LiveChannel(
                    id = id,
                    name = name,
                    logoUrl = poster ?: background,
                    description = o.optString("description", "").trim(),
                    genres = genres
                )
            )
        }
        return out
    }

    internal fun parseStreamResponse(raw: String, channelId: String = ""): LiveTvStream? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val arr = root.optJSONArray("streams") ?: return null
        var fallback: LiveTvStream? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) continue
            val headers = mutableMapOf<String, String>()
            o.optJSONObject("headers")?.let { h ->
                val keys = h.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = h.optString(key)
                    if (key.isNotBlank() && value.isNotBlank()) headers[key] = value
                }
            }
            val hints = o.optJSONObject("behaviorHints")
            val isLive = hints?.optBoolean("isLive", true) ?: true
            val title = o.optString("title").trim().takeIf { it.isNotBlank() }
                ?: o.optString("name").trim().takeIf { it.isNotBlank() }
                ?: channelId
            val stream = LiveTvStream(url = url, title = title, headers = headers, isLive = isLive)
            val looksHls = url.contains(".m3u8", ignoreCase = true)
            if (looksHls) return stream
            if (fallback == null) fallback = stream
        }
        return fallback
    }

    internal fun parseResolvers(raw: String): Map<String, List<LiveTvResolver>> {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val out = mutableMapOf<String, List<LiveTvResolver>>()
        val ids = root.keys()
        while (ids.hasNext()) {
            val id = ids.next()
            val o = root.optJSONObject(id) ?: continue
            val arr = o.optJSONArray("resolvers") ?: continue
            val list = mutableListOf<LiveTvResolver>()
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                val type = r.optString("type").trim()
                val url = r.optString("url").trim()
                if (type.isEmpty() || url.isEmpty()) continue
                val headers = mutableMapOf<String, String>()
                r.optJSONObject("headers")?.let { h ->
                    val keys = h.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = h.optString(key)
                        if (key.isNotBlank() && value.isNotBlank()) headers[key] = value
                    }
                }
                val params = mutableMapOf<String, String>()
                r.optJSONObject("params")?.let { p ->
                    val keys = p.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        params[key] = p.optString(key)
                    }
                }
                list.add(
                    LiveTvResolver(
                        type = type,
                        url = url,
                        headers = headers,
                        params = params,
                        label = r.optString("label", "")
                    )
                )
            }
            if (list.isNotEmpty()) out[id] = list
        }
        return out
    }

    internal fun unescapeExtractedUrl(raw: String): String {
        var text = raw.trim()
        text = text.replace("\\/", "/")
        val unicodeRegex = Regex("""\\u([0-9a-fA-F]{4})""")
        text = unicodeRegex.replace(text) { match ->
            val code = match.groupValues[1].toInt(16)
            code.toChar().toString()
        }
        text = text.replace("\\/", "/").replace("\\&", "&")
        if (text.startsWith("//")) text = "https:$text"
        return text
    }
}
