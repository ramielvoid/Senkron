package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

data class StremioHttpResponse(
    val finalUrl: String,
    val statusCode: Int,
    val body: String
)

class StremioHttpException(
    val statusCode: Int,
    val url: String,
    override val message: String
) : IOException(message)

data class StremioCatalogDef(
    val type: String,
    val id: String,
    val name: String,
    val supportsSearch: Boolean
)

data class StremioResourceDef(
    val name: String,
    val types: List<String> = emptyList(),
    val idPrefixes: List<String> = emptyList()
)

data class StremioAddonEndpoint(
    val baseUrl: String,
    val queryString: String = ""
) {
    val manifestUrl: String
        get() = buildUrl("manifest.json")

    fun buildUrl(relativePath: String): String {
        val cleanBase = baseUrl.trimEnd('/')
        val cleanPath = relativePath.trimStart('/')
        val core = "$cleanBase/$cleanPath"
        return if (queryString.isNotBlank()) "$core?$queryString" else core
    }
}

data class StremioManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val logo: String?,
    val baseUrl: String,
    val manifestUrl: String,
    val queryString: String = "",
    val types: List<String>,
    val idPrefixes: List<String> = emptyList(),
    val resources: List<StremioResourceDef>,
    val catalogs: List<StremioCatalogDef>,
    val fallbackEndpoint: StremioAddonEndpoint? = null,
    val configurationRequired: Boolean = false
) {
    val endpoint: StremioAddonEndpoint
        get() = StremioAddonEndpoint(baseUrl = baseUrl, queryString = queryString)

    fun streamEndpoints(): List<StremioAddonEndpoint> =
        listOfNotNull(endpoint, fallbackEndpoint)
            .distinctBy { "${it.baseUrl.lowercase(Locale.ROOT)}|${it.queryString}" }

    val streamResource: StremioResourceDef?
        get() = resources.firstOrNull { it.name.equals("stream", ignoreCase = true) }

    val metaResource: StremioResourceDef?
        get() = resources.firstOrNull { it.name.equals("meta", ignoreCase = true) }

    val supportsStreams: Boolean
        get() = streamResource != null

    val hasSearchCatalog: Boolean
        get() = catalogs.any { it.supportsSearch }

    fun streamIdPrefixes(): List<String> =
        streamResource?.idPrefixes?.takeIf { it.isNotEmpty() } ?: idPrefixes

    fun supportedStreamTypes(): List<String> =
        streamResource?.types?.takeIf { it.isNotEmpty() } ?: types
}

data class StremioMetaContext(
    val detail: WatchBuddyContentDetail,
    val imdbId: String?,
    val tmdbId: String?,
    val cleanTitle: String,
    val year: String?,
    val mediaType: String,
    val addonNativeId: String? = null
)

/**
 * Stremio addon client supporting `manifest.json`, catalog search, metadata lookup,
 * and stream resolution with automatic 404 resilience:
 * - Preserves query tokens & follows manifest HTTP redirects before resolving `/stream/...`
 * - Validates `"stream"` resource & type compatibility (`series` ↔ `tv`)
 * - Automatically falls back across `tt...`, `tmdb:<id>` (Cinemeta + Wikidata), literal `:` vs `%3A`,
 *   and addon-native catalog search IDs when an endpoint returns HTTP 404.
 */
class StremioAddonClient(
    private val httpFetch: (String) -> StremioHttpResponse = ::defaultHttpFetch
) {
    suspend fun fetchManifest(rawUrl: String): Result<StremioManifest> =
        withContext(Dispatchers.IO) {
            runCatching {
                val initialEndpoint = normalizeEndpoint(rawUrl)
                    ?: throw IllegalArgumentException("Geçerli bir Stremio eklenti (manifest.json) adresi girin.")
                var activeInitial = initialEndpoint
                var res = httpFetch(activeInitial.manifestUrl)

                // If user pasted a webpage URL (not ending with manifest.json) and subpath/manifest.json 404s, try host root
                if (res.statusCode == 404 && !rawUrl.trim().contains("manifest.json", ignoreCase = true)) {
                    val rootEndpoint = stripPathToRoot(activeInitial)
                    if (rootEndpoint != null) {
                        val rootRes = httpFetch(rootEndpoint.manifestUrl)
                        if (rootRes.statusCode in 200..299 && rootRes.body.isNotBlank()) {
                            activeInitial = rootEndpoint
                            res = rootRes
                        }
                    }
                }

                if (res.statusCode !in 200..299) {
                    throw StremioHttpException(
                        statusCode = res.statusCode,
                        url = res.finalUrl,
                        message = "Eklenti yanıt vermedi (HTTP ${res.statusCode})."
                    )
                }
                if (res.body.isBlank()) {
                    throw IOException("Eklentiden boş yanıt alındı.")
                }
                val resolvedEndpoint = normalizeEndpoint(res.finalUrl) ?: activeInitial
                val fallbackEp = activeInitial.takeIf {
                    !urlsShareBase(it.baseUrl, resolvedEndpoint.baseUrl) || it.queryString != resolvedEndpoint.queryString
                }
                parseManifest(res.body, resolvedEndpoint, fallbackEndpoint = fallbackEp)
            }
        }

    suspend fun searchCatalog(
        manifest: StremioManifest?,
        query: String
    ): Result<List<WatchBuddyMediaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@runCatching emptyList()
            val encoded = encodePathSegment(trimmed)
            val collected = linkedMapOf<String, WatchBuddyMediaItem>()

            // 1. Query addon's own searchable catalogs first when present
            val addonSearchCatalogs = manifest?.catalogs?.filter { it.supportsSearch }.orEmpty()
            if (manifest != null && addonSearchCatalogs.isNotEmpty()) {
                val responses = coroutineScope {
                    addonSearchCatalogs.take(4).map { cat ->
                        async {
                            val typeSeg = encodePathSegment(cat.type)
                            val idSeg = encodePathSegment(cat.id)
                            val catalogUrl = manifest.endpoint.buildUrl("catalog/$typeSeg/$idSeg/search=$encoded.json")
                            val raw = runCatching { getJsonOrNull(catalogUrl) }.getOrNull()
                            cat to raw
                        }
                    }.awaitAll()
                }
                responses.forEach { (cat, rawJson) ->
                    if (!rawJson.isNullOrBlank()) {
                        parseCatalog(
                            rawJson = rawJson,
                            fallbackType = cat.type,
                            addonEndpoint = manifest.endpoint
                        ).forEach { item ->
                            collected.putIfAbsent(item.url, item)
                        }
                    }
                }
            }

            // 2. Fallback / supplement via Cinemeta if addon had no searchable catalogs or returned nothing
            if (collected.isEmpty()) {
                val cinemetaEndpoint = StremioAddonEndpoint(CINEMETA_BASE_URL)
                val (movieBody, seriesBody) = coroutineScope {
                    val m = async {
                        runCatching {
                            getJsonOrNull("$CINEMETA_BASE_URL/catalog/movie/top/search=$encoded.json")
                        }.getOrNull()
                    }
                    val s = async {
                        runCatching {
                            getJsonOrNull("$CINEMETA_BASE_URL/catalog/series/top/search=$encoded.json")
                        }.getOrNull()
                    }
                    m.await() to s.await()
                }
                if (!movieBody.isNullOrBlank()) {
                    parseCatalog(movieBody, "movie", cinemetaEndpoint).forEach {
                        collected.putIfAbsent(it.url, it)
                    }
                }
                if (!seriesBody.isNullOrBlank()) {
                    parseCatalog(seriesBody, "series", cinemetaEndpoint).forEach {
                        collected.putIfAbsent(it.url, it)
                    }
                }
            }

            collected.values.toList()
        }
    }

    suspend fun loadMeta(
        itemUri: String,
        manifest: StremioManifest?,
        fallbackTitle: String = ""
    ): Result<StremioMetaContext> = withContext(Dispatchers.IO) {
        runCatching {
            val parsed = parseStremioUri(itemUri)
                ?: throw IllegalArgumentException("Geçersiz Stremio içerik adresi.")
            val (type, id, sourceBaseUrl) = parsed
            val addonSupportsMeta = manifest?.metaResource != null
            val isFromAddonCatalog = sourceBaseUrl != null &&
                manifest != null &&
                urlsShareBase(sourceBaseUrl, manifest.baseUrl)

            val candidateEndpoints = buildList {
                if (sourceBaseUrl != null && !sourceBaseUrl.equals(CINEMETA_BASE_URL, ignoreCase = true)) {
                    if (!isFromAddonCatalog || addonSupportsMeta) {
                        val query = if (isFromAddonCatalog) manifest?.queryString.orEmpty() else ""
                        add(StremioAddonEndpoint(sourceBaseUrl, query))
                    }
                }
                if (manifest != null && addonSupportsMeta && !urlsShareBase(manifest.baseUrl, sourceBaseUrl)) {
                    add(manifest.endpoint)
                }
                if (id.startsWith("tt", ignoreCase = true)) {
                    add(StremioAddonEndpoint(CINEMETA_BASE_URL))
                }
            }

            var metaContext: StremioMetaContext? = null
            for (ep in candidateEndpoints) {
                val metaType = if (type.equals("tv", true) && ep.baseUrl == CINEMETA_BASE_URL) "series" else type
                val metaUrl = ep.buildUrl("meta/${encodePathSegment(metaType)}/${encodeStremioIdPath(id)}.json")
                val res = runCatching { httpFetch(metaUrl) }.getOrNull() ?: continue
                if (res.statusCode in 200..299 && res.body.isNotBlank()) {
                    val isFromAddon = manifest != null && urlsShareBase(ep.baseUrl, manifest.baseUrl)
                    val parsedMeta = parseMetaContext(
                        rawJson = res.body,
                        fallbackType = type,
                        fallbackId = id,
                        fallbackTitle = fallbackTitle,
                        isFromAddon = isFromAddon
                    )
                    if (parsedMeta != null) {
                        metaContext = parsedMeta
                        break
                    }
                }
            }

            val cleanFallbackTitle = cleanDisplayTitle(fallbackTitle)
            val fallbackYear = extractYearFromTitle(fallbackTitle)

            // If meta fetch failed or endpoint wasn't available, try resolving via Cinemeta title search
            if (metaContext == null && cleanFallbackTitle.length >= 2) {
                val cinemetaMatch = runCatching {
                    findCinemetaMatchByTitle(cleanFallbackTitle, fallbackYear, type)
                }.getOrNull()
                if (cinemetaMatch != null) {
                    val (matchedType, matchedImdbId) = cinemetaMatch
                    val cinemetaMetaRes = runCatching {
                        httpFetch("$CINEMETA_BASE_URL/meta/${encodePathSegment(matchedType)}/${encodeStremioIdPath(matchedImdbId)}.json")
                    }.getOrNull()
                    if (cinemetaMetaRes != null && cinemetaMetaRes.statusCode in 200..299 && cinemetaMetaRes.body.isNotBlank()) {
                        metaContext = parseMetaContext(
                            rawJson = cinemetaMetaRes.body,
                            fallbackType = matchedType,
                            fallbackId = matchedImdbId,
                            fallbackTitle = cleanFallbackTitle,
                            isFromAddon = false
                        )?.let { parsedMeta ->
                            if (isFromAddonCatalog) parsedMeta.copy(addonNativeId = id) else parsedMeta
                        }
                    }
                }
            }

            val resolved = metaContext ?: buildFallbackMetaContext(
                type = type,
                id = id,
                cleanTitle = cleanFallbackTitle.ifBlank { id },
                year = fallbackYear,
                isFromAddonCatalog = isFromAddonCatalog
            )

            // If item came from a non-IMDb addon catalog (e.g. tmdb:/hdf:/slug) and lacks tt..., resolve IMDb via Cinemeta
            var imdb = resolved.imdbId?.takeIf { it.startsWith("tt", ignoreCase = true) }
            if (imdb == null && resolved.cleanTitle.length >= 2) {
                imdb = runCatching {
                    findCinemetaMatchByTitle(resolved.cleanTitle, resolved.year, resolved.mediaType)?.second
                }.getOrNull()
            }

            val tmdbFromId = extractNumericTmdbId(id)
            val resolvedTmdb = resolved.tmdbId
                ?: tmdbFromId
                ?: imdb?.let { runCatching { resolveTmdbIdFromWikidata(it, resolved.mediaType) }.getOrNull() }

            resolved.copy(
                imdbId = imdb ?: resolved.imdbId,
                tmdbId = resolvedTmdb
            )
        }
    }

    suspend fun loadStreams(
        manifest: StremioManifest?,
        targetUri: String,
        metaContext: StremioMetaContext? = null
    ): Result<List<WatchBuddyVideoLink>> = withContext(Dispatchers.IO) {
        runCatching {
            val activeManifest = manifest
                ?: throw IOException("Önce geçerli bir Stremio eklentisi (manifest.json) bağlayın.")

            if (!activeManifest.supportsStreams) {
                throw IOException("'${activeManifest.name}' eklentisi akış (stream) kaynağı sağlamıyor; yalnızca katalog veya altyazı eklentisi olabilir.")
            }

            val parsed = parseStremioUri(targetUri)
                ?: throw IllegalArgumentException("Geçersiz akış kimliği.")
            val rawType = parsed.first
            val rawId = parsed.second
            val isEpisodeUri = rawId.count { it == ':' } >= 2 &&
                rawId.substringAfter(':').substringBefore(':').toIntOrNull() != null

            val candidateTypes = resolveCandidateTypes(rawType, activeManifest.supportedStreamTypes(), isEpisodeUri)
            val candidateIds = buildCandidateIds(
                rawId = rawId,
                manifest = activeManifest,
                metaContext = metaContext
            )
            val endpoints = activeManifest.streamEndpoints()

            var hadSuccessResponse = false
            var torrentOnlyCount = 0
            var lastHttpError: StremioHttpException? = null
            var lastOtherError: Throwable? = null
            val collected = linkedMapOf<String, WatchBuddyVideoLink>()

            // 1. Try direct ID candidates across allowed types + colon encoding variants + fallback endpoints
            for (ep in endpoints) {
                for (streamType in candidateTypes) {
                    for (candidateId in candidateIds) {
                        val encodedPaths = buildIdPathVariants(candidateId)
                        for (idPath in encodedPaths) {
                            val url = ep.buildUrl("stream/${encodePathSegment(streamType)}/$idPath.json")
                            when (val attempt = fetchStreamsSingle(url, activeManifest.name, ep.baseUrl)) {
                                is StreamAttempt.Success -> {
                                    hadSuccessResponse = true
                                    torrentOnlyCount += attempt.torrentOnlyCount
                                    attempt.links.forEach { link -> collected.putIfAbsent(link.url, link) }
                                    if (collected.isNotEmpty()) {
                                        return@runCatching collected.values.toList()
                                    }
                                }
                                is StreamAttempt.HttpError -> lastHttpError = attempt.error
                                is StreamAttempt.Failure -> lastOtherError = attempt.error
                            }
                        }
                    }
                }
            }

            // 2. Fallback: if tt/tmdb returned 404 or empty and addon has catalogs,
            //    query addon's catalog by clean title to discover its native item ID
            val cleanTitle = metaContext?.cleanTitle?.trim().orEmpty()
            if (cleanTitle.length >= 2 && activeManifest.catalogs.isNotEmpty()) {
                for (ep in endpoints) {
                    val nativeMatches = findNativeAddonItemsByTitle(
                        endpoint = ep,
                        catalogs = activeManifest.catalogs,
                        title = cleanTitle,
                        year = metaContext?.year,
                        imdbId = metaContext?.imdbId,
                        targetType = rawType
                    )
                    val seasonEpSuffix = extractSeasonEpisodeSuffix(rawId)
                    for ((matchType, matchId) in nativeMatches) {
                        val effectiveId = if (seasonEpSuffix != null && !matchId.endsWith(seasonEpSuffix)) {
                            "$matchId$seasonEpSuffix"
                        } else {
                            matchId
                        }
                        for (streamType in resolveCandidateTypes(matchType, activeManifest.supportedStreamTypes(), isEpisodeUri)) {
                            for (idPath in buildIdPathVariants(effectiveId)) {
                                val url = ep.buildUrl("stream/${encodePathSegment(streamType)}/$idPath.json")
                                when (val attempt = fetchStreamsSingle(url, activeManifest.name, ep.baseUrl)) {
                                    is StreamAttempt.Success -> {
                                        hadSuccessResponse = true
                                        torrentOnlyCount += attempt.torrentOnlyCount
                                        attempt.links.forEach { link -> collected.putIfAbsent(link.url, link) }
                                        if (collected.isNotEmpty()) {
                                            return@runCatching collected.values.toList()
                                        }
                                    }
                                    is StreamAttempt.HttpError -> lastHttpError = attempt.error
                                    is StreamAttempt.Failure -> lastOtherError = attempt.error
                                }
                            }
                        }
                    }
                }
            }

            if (collected.isNotEmpty()) {
                return@runCatching collected.values.toList()
            }

            if (hadSuccessResponse && torrentOnlyCount > 0) {
                throw IOException(
                    "Eklenti (${activeManifest.name}) yalnızca P2P torrent (infoHash) akışları döndürdü. " +
                        "Doğrudan oynatılabilir HTTP/HLS/MP4 akışı için Debrid veya HTTP akış eklentisi kullanın."
                )
            }

            if (hadSuccessResponse) {
                return@runCatching emptyList()
            }

            val httpErr = lastHttpError
            if (httpErr != null) {
                if (httpErr.statusCode == 404) {
                    if (activeManifest.configurationRequired) {
                        throw StremioHttpException(
                            statusCode = 404,
                            url = httpErr.url,
                            message = "Eklenti (${activeManifest.name}) yapılandırma gerektiriyor (HTTP 404). " +
                                "Eklentinin /configure sayfasından aldığınız kişisel kurulum bağlantısını girin."
                        )
                    }
                    val prefixes = activeManifest.streamIdPrefixes()
                    val prefixHint = if (prefixes.isNotEmpty()) {
                        " Desteklenen kimlikler: ${prefixes.joinToString(", ")}."
                    } else {
                        ""
                    }
                    throw StremioHttpException(
                        statusCode = 404,
                        url = httpErr.url,
                        message = "Eklenti (${activeManifest.name}) bu içerik için kaynak döndürmedi (HTTP 404).$prefixHint"
                    )
                }
                throw httpErr
            }

            throw (lastOtherError ?: IOException("Eklentiden video kaynağı alınamadı."))
        }
    }

    private sealed interface StreamAttempt {
        data class Success(
            val links: List<WatchBuddyVideoLink>,
            val torrentOnlyCount: Int = 0
        ) : StreamAttempt
        data class HttpError(val error: StremioHttpException) : StreamAttempt
        data class Failure(val error: Throwable) : StreamAttempt
    }

    private fun fetchStreamsSingle(
        url: String,
        addonName: String,
        addonBaseUrl: String
    ): StreamAttempt {
        return try {
            val res = httpFetch(url)
            val hasJsonStreamsOn404 = res.statusCode == 404 && hasStreamsArrayJson(res.body)
            if (res.statusCode in 200..299 || hasJsonStreamsOn404) {
                val parsed = if (res.body.isBlank()) {
                    ParsedStreamResult(emptyList(), 0)
                } else {
                    parseStreamsDetailed(res.body, addonName, addonBaseUrl)
                }
                StreamAttempt.Success(parsed.links, parsed.torrentOnlyCount)
            } else {
                StreamAttempt.HttpError(
                    StremioHttpException(
                        statusCode = res.statusCode,
                        url = res.finalUrl,
                        message = "Eklenti yanıt vermedi (HTTP ${res.statusCode})."
                    )
                )
            }
        } catch (err: StremioHttpException) {
            StreamAttempt.HttpError(err)
        } catch (err: Throwable) {
            StreamAttempt.Failure(err)
        }
    }

    private suspend fun findCinemetaMatchByTitle(
        title: String,
        year: String?,
        targetType: String
    ): Pair<String, String>? {
        val encoded = encodePathSegment(title)
        val types = if (targetType.equals("series", true) || targetType.equals("tv", true)) {
            listOf("series", "movie")
        } else {
            listOf("movie", "series")
        }
        val responses = coroutineScope {
            types.map { catType ->
                async {
                    val url = "$CINEMETA_BASE_URL/catalog/$catType/top/search=$encoded.json"
                    catType to runCatching { getJsonOrNull(url) }.getOrNull()
                }
            }.awaitAll()
        }
        val normalizedQuery = normalizeTitle(title)
        val queryYear = year?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
        var bestScore = 0
        var bestMatch: Pair<String, String>? = null
        for ((catType, rawJson) in responses) {
            if (rawJson.isNullOrBlank()) continue
            val metas = runCatching { JSONObject(rawJson).optJSONArray("metas") }.getOrNull() ?: continue
            for (i in 0 until metas.length()) {
                val m = metas.optJSONObject(i) ?: continue
                val id = m.optString("id", "").trim()
                val name = m.optString("name", "").trim()
                if (!id.startsWith("tt", ignoreCase = true) || name.isEmpty()) continue
                val metaYear = m.optString("releaseInfo", "").trim().take(4)
                val normName = normalizeTitle(name)
                var score = 0
                if (normName == normalizedQuery) score += 60
                else if (normName.contains(normalizedQuery) || normalizedQuery.contains(normName)) score += 30
                if (queryYear != null && metaYear == queryYear) score += 20
                if (catType.equals(targetType, true)) score += 5
                if (score > bestScore && score >= 30) {
                    bestScore = score
                    bestMatch = catType to id
                }
            }
        }
        return bestMatch
    }

    private suspend fun findNativeAddonItemsByTitle(
        endpoint: StremioAddonEndpoint,
        catalogs: List<StremioCatalogDef>,
        title: String,
        year: String?,
        imdbId: String?,
        targetType: String
    ): List<Pair<String, String>> {
        val searchCatalogs = catalogs.filter { it.supportsSearch }
            .ifEmpty {
                // Fallback for manifests that omit extra=[{name:"search"}] metadata
                catalogs.sortedBy { cat ->
                    if (cat.id.contains("search", true) || cat.name.contains("search", true) || cat.name.contains("ara", true)) 0 else 1
                }.take(2)
            }
        if (searchCatalogs.isEmpty()) return emptyList()
        val encoded = encodePathSegment(title)
        val prioritized = searchCatalogs.sortedBy { cat ->
            if (cat.type.equals(targetType, true) ||
                (targetType.equals("series", true) && cat.type.equals("tv", true))
            ) 0 else 1
        }

        val candidates = mutableListOf<Triple<Int, String, String>>()
        val normalizedQuery = normalizeTitle(title)
        val queryYear = year?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }

        val responses = coroutineScope {
            prioritized.take(3).map { cat ->
                async {
                    val catalogUrl = endpoint.buildUrl(
                        "catalog/${encodePathSegment(cat.type)}/${encodePathSegment(cat.id)}/search=$encoded.json"
                    )
                    cat to runCatching { getJsonOrNull(catalogUrl) }.getOrNull()
                }
            }.awaitAll()
        }

        for ((cat, rawJson) in responses) {
            if (rawJson.isNullOrBlank()) continue
            val metas = runCatching { JSONObject(rawJson).optJSONArray("metas") }.getOrNull() ?: continue
            for (i in 0 until metas.length()) {
                val m = metas.optJSONObject(i) ?: continue
                val id = m.optString("id", "").trim()
                val name = m.optString("name", "").trim()
                if (id.isEmpty() || name.isEmpty()) continue
                val itemType = m.optString("type", cat.type).trim().ifBlank { cat.type }
                val metaImdb = m.optString("imdb_id", "").trim()
                val metaYear = m.optString("releaseInfo", "").trim().take(4)

                var score = 0
                if (!imdbId.isNullOrBlank() && (id.equals(imdbId, true) || metaImdb.equals(imdbId, true))) {
                    score += 100
                }
                val normName = normalizeTitle(name)
                if (normName == normalizedQuery) score += 50
                else if (normName.contains(normalizedQuery) || normalizedQuery.contains(normName)) score += 25
                if (queryYear != null && metaYear == queryYear) score += 15

                if (score >= 25) {
                    candidates.add(Triple(score, itemType, id))
                }
            }
        }

        return candidates
            .sortedByDescending { it.first }
            .map { it.second to it.third }
            .distinctBy { "${it.first}|${it.second}" }
            .take(3)
    }

    private fun resolveTmdbIdFromWikidata(imdbId: String, mediaType: String): String? {
        if (!imdbId.startsWith("tt", ignoreCase = true)) return null
        val safeImdb = imdbId.filter { it.isLetterOrDigit() }
        val prop = if (mediaType.equals("series", true) || mediaType.equals("tv", true)) "P4983" else "P4947"
        val sparql = "SELECT ?tmdb WHERE { ?item wdt:P345 \"$safeImdb\"; wdt:$prop ?tmdb. } LIMIT 1"
        val sparqlUrl = "https://query.wikidata.org/sparql?format=json&query=${URLEncoder.encode(sparql, "UTF-8")}"
        val res = runCatching { httpFetch(sparqlUrl) }.getOrNull() ?: return null
        if (res.statusCode !in 200..299 || res.body.isBlank()) return null
        return parseWikidataTmdbId(res.body)
    }

    private fun getJsonOrNull(url: String): String? {
        val res = httpFetch(url)
        return if (res.statusCode in 200..299 && res.body.isNotBlank()) res.body else null
    }

    companion object {
        const val PLUGIN_NAME = "Stremio Eklentisi"
        const val CINEMETA_BASE_URL = "https://v3-cinemeta.strem.io"
        const val STREMIO_URI_PREFIX = "stremio://"

        fun createPlugin(manifest: StremioManifest? = null): WatchBuddyPlugin = WatchBuddyPlugin(
            name = PLUGIN_NAME,
            language = "TR",
            description = manifest?.name ?: "Stremio eklentisi",
            favicon = manifest?.logo,
            mainUrl = manifest?.manifestUrl,
            mainPage = emptyList()
        )

        fun isStremioPlugin(pluginName: String): Boolean =
            WatchBuddyPrefs.normalizeKey(pluginName) == WatchBuddyPrefs.normalizeKey(PLUGIN_NAME)

        fun isStremioUri(rawUrl: String?): Boolean =
            rawUrl?.trim()?.startsWith(STREMIO_URI_PREFIX, ignoreCase = true) == true

        fun buildStremioUri(
            type: String,
            id: String,
            sourceBaseUrl: String = CINEMETA_BASE_URL
        ): String {
            val cleanBase = sourceBaseUrl.trim().trimEnd('/')
            val encodedBase = encodePathSegment(cleanBase)
            return "$STREMIO_URI_PREFIX$encodedBase/${type.trim().lowercase(Locale.ROOT)}/${id.trim()}"
        }

        fun parseStremioUri(rawUrl: String): Triple<String, String, String?>? {
            val clean = rawUrl.trim()
            if (!clean.startsWith(STREMIO_URI_PREFIX, ignoreCase = true)) return null
            val rest = clean.substring(STREMIO_URI_PREFIX.length).trim('/')
            val parts = rest.split('/', limit = 3)
            if (parts.size == 2) {
                val type = parts[0].lowercase(Locale.ROOT)
                val id = parts[1]
                if (type.isBlank() || id.isBlank()) return null
                return Triple(type, id, null)
            }
            if (parts.size == 3) {
                val sourceBase = runCatching {
                    java.net.URLDecoder.decode(parts[0], "UTF-8")
                }.getOrDefault(parts[0]).trimEnd('/').takeIf {
                    it.startsWith("http://", true) || it.startsWith("https://", true)
                }
                val type = parts[1].lowercase(Locale.ROOT)
                val id = parts[2]
                if (type.isBlank() || id.isBlank()) return null
                return Triple(type, id, sourceBase)
            }
            return null
        }

        fun normalizeManifestUrl(raw: String?): String? = normalizeEndpoint(raw)?.manifestUrl

        fun normalizeEndpoint(raw: String?): StremioAddonEndpoint? {
            var value = raw?.trim().orEmpty()
            if (value.isEmpty() || value.contains(' ')) return null

            // Support Stremio Web share/install links like https://web.stremio.com/#/addons?addon=https%3A%2F%2F...
            val embeddedAddon = extractEmbeddedAddonParam(value)
            if (embeddedAddon != null) {
                value = embeddedAddon
            }

            value = value.substringBefore('#').trim()

            if (value.startsWith("stremio://", ignoreCase = true)) {
                val afterScheme = value.substring("stremio://".length).trimStart('/')
                value = if (afterScheme.startsWith("http://", ignoreCase = true) || afterScheme.startsWith("https://", ignoreCase = true)) {
                    afterScheme
                } else {
                    (if (looksLikeLocalAuthority(afterScheme)) "http://" else "https://") + afterScheme
                }
            } else if (!value.startsWith("http://", ignoreCase = true) && !value.startsWith("https://", ignoreCase = true)) {
                value = (if (looksLikeLocalAuthority(value)) "http://" else "https://") + value
            }

            val qIdx = value.indexOf('?')
            var pathPart = (if (qIdx >= 0) value.substring(0, qIdx) else value).trim().trimEnd('/')
            val queryPart = if (qIdx >= 0) value.substring(qIdx + 1).trim() else ""

            val parsedUrl = runCatching { URL(pathPart) }.getOrNull() ?: return null
            val host = parsedUrl.host?.lowercase(Locale.ROOT).orEmpty()
            if (host.isBlank() || (!host.contains('.') && host != "localhost")) {
                return null
            }

            // Strip common Stremio HTML landing suffixes so /configure or /install resolves to manifest.json
            val lowerPath = pathPart.lowercase(Locale.ROOT)
            pathPart = when {
                lowerPath.endsWith("/configure") -> pathPart.dropLast("/configure".length)
                lowerPath.endsWith("/install") -> pathPart.dropLast("/install".length)
                lowerPath.endsWith("/index.html") -> pathPart.dropLast("/index.html".length)
                else -> pathPart
            }.trimEnd('/')

            val baseUrl = when {
                pathPart.endsWith("/manifest.json", ignoreCase = true) ->
                    pathPart.dropLast("/manifest.json".length)
                pathPart.endsWith("manifest.json", ignoreCase = true) ->
                    pathPart.substringBeforeLast('/').ifBlank { pathPart }
                else -> pathPart
            }.trimEnd('/')

            return StremioAddonEndpoint(baseUrl = baseUrl, queryString = queryPart)
        }

        private fun extractEmbeddedAddonParam(raw: String): String? {
            val match = Regex("""[?&#]addon=([^&#]+)""", RegexOption.IGNORE_CASE).find(raw) ?: return null
            val encoded = match.groupValues[1]
            return runCatching {
                java.net.URLDecoder.decode(encoded, "UTF-8").trim()
            }.getOrNull()?.takeIf { it.isNotBlank() }
        }

        private fun stripPathToRoot(endpoint: StremioAddonEndpoint): StremioAddonEndpoint? {
            val parsed = runCatching { URL(endpoint.baseUrl) }.getOrNull() ?: return null
            if (parsed.path.isNullOrBlank() || parsed.path == "/") return null
            val portPart = if (parsed.port != -1 && parsed.port != parsed.defaultPort) ":${parsed.port}" else ""
            val root = "${parsed.protocol}://${parsed.host}$portPart"
            return if (root.equals(endpoint.baseUrl, ignoreCase = true)) null
            else StremioAddonEndpoint(baseUrl = root, queryString = endpoint.queryString)
        }

        private fun looksLikeLocalAuthority(authorityAndPath: String): Boolean {
            val lower = authorityAndPath.lowercase(Locale.ROOT)
            return lower.startsWith("localhost") ||
                lower.startsWith("127.") ||
                lower.startsWith("192.168.") ||
                lower.startsWith("10.")
        }

        private fun urlsShareBase(a: String?, b: String?): Boolean {
            if (a.isNullOrBlank() || b.isNullOrBlank()) return false
            return a.trim().trimEnd('/').equals(b.trim().trimEnd('/'), ignoreCase = true)
        }

        fun parseManifest(
            rawJson: String,
            endpoint: StremioAddonEndpoint,
            fallbackEndpoint: StremioAddonEndpoint? = null
        ): StremioManifest {
            val trimmed = rawJson.trim()
            if (!trimmed.startsWith("{")) {
                throw IOException("Hedef adres geçerli bir Stremio manifest.json dosyası döndürmedi.")
            }
            val obj = runCatching { JSONObject(trimmed) }
                .getOrElse { throw IOException("manifest.json okunamadı (geçersiz JSON).") }

            val id = obj.optString("id", "").trim()
            val name = obj.optString("name", "").trim()
            if (id.isEmpty() || name.isEmpty()) {
                throw IOException("Geçerli bir Stremio eklenti manifest.json dosyası değil ('id' veya 'name' eksik).")
            }

            val topTypes = parseStringArray(obj.optJSONArray("types"))
                .ifEmpty { listOf("movie", "series") }
            val topIdPrefixes = parseStringArray(obj.optJSONArray("idPrefixes"))
            val configurationRequired = obj.optJSONObject("behaviorHints")
                ?.optBoolean("configurationRequired", false) == true

            val resources = mutableListOf<StremioResourceDef>()
            val resArr = obj.optJSONArray("resources")
            if (resArr != null) {
                for (i in 0 until resArr.length()) {
                    when (val entry = resArr.opt(i)) {
                        is String -> {
                            val rName = entry.trim()
                            if (rName.isNotEmpty()) {
                                resources.add(StremioResourceDef(name = rName))
                            }
                        }
                        is JSONObject -> {
                            val rName = entry.optString("name", "").trim()
                            if (rName.isNotEmpty()) {
                                resources.add(
                                    StremioResourceDef(
                                        name = rName,
                                        types = parseStringArray(entry.optJSONArray("types")),
                                        idPrefixes = parseStringArray(entry.optJSONArray("idPrefixes"))
                                    )
                                )
                            }
                        }
                    }
                }
            }

            val catalogs = mutableListOf<StremioCatalogDef>()
            val catArr = obj.optJSONArray("catalogs")
            if (catArr != null) {
                for (i in 0 until catArr.length()) {
                    val c = catArr.optJSONObject(i) ?: continue
                    val catType = c.optString("type", "").trim()
                    val catId = c.optString("id", "").trim()
                    if (catType.isEmpty() || catId.isEmpty()) continue
                    val catName = c.optString("name", catId).trim().ifBlank { catId }
                    val supportsSearch = catalogSupportsSearch(c)
                    catalogs.add(
                        StremioCatalogDef(
                            type = catType,
                            id = catId,
                            name = catName,
                            supportsSearch = supportsSearch
                        )
                    )
                }
            }

            return StremioManifest(
                id = id,
                name = name,
                version = obj.optString("version", "1.0.0").trim().ifBlank { "1.0.0" },
                description = obj.optString("description", "").trim(),
                logo = obj.optString("logo", "").trim().takeIf { it.startsWith("http", true) },
                baseUrl = endpoint.baseUrl,
                manifestUrl = endpoint.manifestUrl,
                queryString = endpoint.queryString,
                types = topTypes,
                idPrefixes = topIdPrefixes,
                resources = resources,
                catalogs = catalogs,
                fallbackEndpoint = fallbackEndpoint,
                configurationRequired = configurationRequired
            )
        }

        private fun catalogSupportsSearch(catalogObj: JSONObject): Boolean {
            val extraArr = catalogObj.optJSONArray("extra")
            if (extraArr != null) {
                for (j in 0 until extraArr.length()) {
                    when (val ex = extraArr.opt(j)) {
                        is JSONObject -> if (ex.optString("name", "").equals("search", true)) return true
                        is String -> if (ex.equals("search", true)) return true
                    }
                }
            }
            val extraSupported = catalogObj.optJSONArray("extraSupported")
            if (extraSupported != null) {
                for (j in 0 until extraSupported.length()) {
                    if (extraSupported.optString(j, "").equals("search", true)) return true
                }
            }
            return false
        }

        fun parseCatalog(
            rawJson: String,
            fallbackType: String,
            addonEndpoint: StremioAddonEndpoint
        ): List<WatchBuddyMediaItem> {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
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
                        url = buildStremioUri(type = type, id = id, sourceBaseUrl = addonEndpoint.baseUrl),
                        poster = poster,
                        pluginName = PLUGIN_NAME
                    )
                )
            }
            return out
        }

        fun parseMetaContext(
            rawJson: String,
            fallbackType: String,
            fallbackId: String,
            fallbackTitle: String = "",
            isFromAddon: Boolean = false
        ): StremioMetaContext? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val meta = root.optJSONObject("meta") ?: return null
            val id = meta.optString("id", fallbackId).trim().ifBlank { fallbackId }
            val type = meta.optString("type", fallbackType).trim().ifBlank { fallbackType }
            val cleanTitle = meta.optString("name", "").trim().ifBlank {
                fallbackTitle.replace(Regex("""\s*\(\d{4}\)\s*$"""), "").trim()
            }
            if (cleanTitle.isEmpty()) return null

            val poster = meta.optString("poster", "").trim().takeIf { it.startsWith("http", true) }
            val cover = meta.optString("background", "").trim().takeIf { it.startsWith("http", true) } ?: poster
            val description = meta.optString("description", "").trim().takeIf { it.isNotEmpty() && it != "null" }
            val year = meta.optString("releaseInfo", "").trim().takeIf { it.isNotEmpty() && it != "null" }
            val rating = meta.optString("imdbRating", "").trim().takeIf { it.isNotEmpty() && it != "null" }
            val duration = meta.optString("runtime", "").trim().takeIf { it.isNotEmpty() && it != "null" }
            val genres = parseStringArray(meta.optJSONArray("genres"))
            val cast = parseStringArray(meta.optJSONArray("cast")).take(6).joinToString(", ").takeIf { it.isNotEmpty() }

            val imdbId = listOf(id, meta.optString("imdb_id", "").trim())
                .firstOrNull { it.startsWith("tt", ignoreCase = true) }
            val tmdbId = listOf("moviedb_id", "tmdb_id", "tmdbId")
                .firstNotNullOfOrNull { key ->
                    val strVal = meta.opt(key)?.toString()?.trim().orEmpty()
                    strVal.takeIf { it.isNotEmpty() && it != "null" && it != "0" }
                }

            val episodes = mutableListOf<WatchBuddyEpisode>()
            if (type.equals("series", true) || type.equals("tv", true)) {
                val vids = meta.optJSONArray("videos")
                if (vids != null) {
                    for (i in 0 until vids.length()) {
                        val v = vids.optJSONObject(i) ?: continue
                        val season = v.optInt("season", 1)
                        val epNum = v.optInt("episode", v.optInt("number", i + 1))
                        if (season <= 0 || epNum <= 0) continue
                        val epId = v.optString("id", "").trim().ifBlank { "$id:$season:$epNum" }
                        val epTitle = v.optString("name", "")
                            .ifBlank { v.optString("title", "") }
                            .trim()
                            .ifBlank { "$season. Sezon $epNum. Bölüm" }
                        episodes.add(
                            WatchBuddyEpisode(
                                season = season,
                                episode = epNum,
                                title = epTitle,
                                url = buildStremioUri(type = type, id = epId)
                            )
                        )
                    }
                }
            }

            val detail = WatchBuddyContentDetail(
                title = cleanTitle,
                url = buildStremioUri(type = type, id = id),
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

            return StremioMetaContext(
                detail = detail,
                imdbId = imdbId,
                tmdbId = tmdbId,
                cleanTitle = cleanTitle,
                year = year,
                mediaType = type,
                addonNativeId = if (isFromAddon) id else null
            )
        }

        fun resolveCandidateTypes(
            rawType: String,
            supportedTypes: List<String>,
            isEpisode: Boolean
        ): List<String> {
            val normalizedSupported = supportedTypes.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
            val preferred = when {
                isEpisode || rawType.equals("series", true) -> listOf("series", "tv")
                rawType.equals("tv", true) -> listOf("tv", "series")
                else -> listOf(rawType.lowercase(Locale.ROOT))
            }
            if (normalizedSupported.isEmpty()) return preferred.distinct()
            val matching = preferred.filter { it in normalizedSupported }
            return if (matching.isNotEmpty()) matching else preferred.distinct()
        }

        fun buildCandidateIds(
            rawId: String,
            manifest: StremioManifest,
            metaContext: StremioMetaContext?
        ): List<String> {
            val prefixes = manifest.streamIdPrefixes()
            val seasonEpSuffix = extractSeasonEpisodeSuffix(rawId)
            val baseImdb = metaContext?.imdbId?.takeIf { it.startsWith("tt", true) }
                ?: rawId.substringBefore(':').takeIf { it.startsWith("tt", true) }
            val baseTmdb = metaContext?.tmdbId?.takeIf { it.isNotBlank() }

            val ordered = linkedSetOf<String>()

            // Native addon ID from addon's own catalog/meta always goes first
            metaContext?.addonNativeId?.takeIf { it.isNotBlank() }?.let { nativeBase ->
                val fullNative = if (seasonEpSuffix != null && !nativeBase.endsWith(seasonEpSuffix)) {
                    "$nativeBase$seasonEpSuffix"
                } else {
                    nativeBase
                }
                ordered.add(fullNative)
            }

            if (prefixes.isNotEmpty()) {
                val prefersTmdb = prefixes.any { it.startsWith("tmdb", ignoreCase = true) }
                val allowsTt = prefixes.any { it.equals("tt", ignoreCase = true) }
                val allowsImdbPrefix = prefixes.any { it.equals("imdb:", ignoreCase = true) || it.equals("imdb", ignoreCase = true) }

                if (prefersTmdb && !allowsTt && baseTmdb != null) {
                    ordered.add("tmdb:$baseTmdb${seasonEpSuffix.orEmpty()}")
                }
                if (allowsTt || rawIdMatchesPrefix(rawId, prefixes)) {
                    ordered.add(rawId)
                    if (baseImdb != null) {
                        ordered.add("$baseImdb${seasonEpSuffix.orEmpty()}")
                    }
                }
                if (allowsImdbPrefix && baseImdb != null) {
                    ordered.add("imdb:$baseImdb${seasonEpSuffix.orEmpty()}")
                }
                if (baseTmdb != null) {
                    ordered.add("tmdb:$baseTmdb${seasonEpSuffix.orEmpty()}")
                }
                ordered.add(rawId)
            } else {
                ordered.add(rawId)
                if (baseImdb != null) {
                    ordered.add("$baseImdb${seasonEpSuffix.orEmpty()}")
                }
                if (baseTmdb != null) {
                    ordered.add("tmdb:$baseTmdb${seasonEpSuffix.orEmpty()}")
                }
            }

            return ordered.toList()
        }

        private fun rawIdMatchesPrefix(rawId: String, prefixes: List<String>): Boolean =
            prefixes.any { prefix -> prefix.isNotBlank() && rawId.startsWith(prefix, ignoreCase = true) }

        private fun extractSeasonEpisodeSuffix(rawId: String): String? {
            val parts = rawId.split(':')
            if (parts.size < 3) return null
            val season = parts[parts.size - 2].toIntOrNull() ?: return null
            val episode = parts[parts.size - 1].toIntOrNull() ?: return null
            if (season <= 0 || episode <= 0) return null
            return ":$season:$episode"
        }

        private fun extractNumericTmdbId(rawId: String): String? = when {
            rawId.startsWith("tmdb:", ignoreCase = true) ->
                rawId.substringAfter(':').substringBefore(':').takeWhile(Char::isDigit).takeIf { it.isNotEmpty() }
            rawId.all(Char::isDigit) && rawId.isNotEmpty() -> rawId
            else -> null
        }

        private fun cleanDisplayTitle(raw: String): String =
            raw.replace(Regex("""\s*\(\d{4}\)\s*$"""), "").trim()

        private fun extractYearFromTitle(raw: String): String? =
            Regex("""\((\d{4})\)\s*$""").find(raw.trim())?.groupValues?.getOrNull(1)

        private fun buildFallbackMetaContext(
            type: String,
            id: String,
            cleanTitle: String,
            year: String?,
            isFromAddonCatalog: Boolean
        ): StremioMetaContext {
            val imdbId = id.substringBefore(':').takeIf { it.startsWith("tt", ignoreCase = true) }
            val tmdbId = extractNumericTmdbId(id)
            return StremioMetaContext(
                detail = WatchBuddyContentDetail(
                    title = cleanTitle,
                    url = buildStremioUri(type = type, id = id),
                    poster = null,
                    cover = null,
                    description = null,
                    year = year,
                    rating = null,
                    duration = null,
                    tags = emptyList(),
                    actors = null,
                    episodes = emptyList()
                ),
                imdbId = imdbId,
                tmdbId = tmdbId,
                cleanTitle = cleanTitle,
                year = year,
                mediaType = type,
                addonNativeId = id.takeIf { isFromAddonCatalog }
            )
        }

        fun buildIdPathVariants(candidateId: String): List<String> {
            val colonLiteral = encodeStremioIdPath(candidateId)
            val colonEncoded = encodePathSegment(candidateId)
            return if (colonLiteral == colonEncoded) {
                listOf(colonLiteral)
            } else {
                listOf(colonLiteral, colonEncoded)
            }
        }

        private data class ParsedStreamResult(
            val links: List<WatchBuddyVideoLink>,
            val torrentOnlyCount: Int
        )

        private fun hasStreamsArrayJson(rawJson: String): Boolean = runCatching {
            JSONObject(rawJson).optJSONArray("streams") != null
        }.getOrDefault(false)

        fun parseStreams(
            rawJson: String,
            addonName: String,
            addonBaseUrl: String = ""
        ): List<WatchBuddyVideoLink> = parseStreamsDetailed(rawJson, addonName, addonBaseUrl).links

        private fun parseStreamsDetailed(
            rawJson: String,
            addonName: String,
            addonBaseUrl: String = ""
        ): ParsedStreamResult {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return ParsedStreamResult(emptyList(), 0)
            val streamsArr = root.optJSONArray("streams") ?: return ParsedStreamResult(emptyList(), 0)
            val out = mutableListOf<WatchBuddyVideoLink>()
            var torrentOnlyCount = 0

            for (i in 0 until streamsArr.length()) {
                val s = streamsArr.optJSONObject(i) ?: continue
                val rawStreamUrl = s.optString("url", "").trim()
                val ytId = s.optString("ytId", "").trim()
                val infoHash = s.optString("infoHash", "").trim()

                val streamUrl = when {
                    rawStreamUrl.isNotEmpty() -> resolveAgainstBase(rawStreamUrl, addonBaseUrl)
                    ytId.isNotEmpty() -> "https://www.youtube.com/watch?v=$ytId"
                    else -> null
                }

                if (streamUrl == null) {
                    if (infoHash.isNotEmpty()) torrentOnlyCount++
                    continue
                }

                val namePart = s.optString("name", "").replace("\n", " ").trim()
                val titlePart = s.optString("title", "")
                    .ifBlank { s.optString("description", "") }
                    .lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.isNotEmpty() }
                    .orEmpty()
                val label = listOfNotNull(
                    namePart.takeIf { it.isNotBlank() },
                    titlePart.takeIf { it.isNotBlank() && !namePart.equals(it, true) }
                ).joinToString(" • ").ifBlank { addonName }.take(72)

                var referer = ""
                var userAgent = ""
                val extraHeaders = linkedMapOf<String, String>()
                val reqHeaders = s.optJSONObject("behaviorHints")
                    ?.optJSONObject("proxyHeaders")
                    ?.optJSONObject("request")
                    ?: s.optJSONObject("headers")
                if (reqHeaders != null) {
                    val keys = reqHeaders.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = reqHeaders.optString(k, "").trim()
                        if (k.isBlank() || v.isBlank()) continue
                        when {
                            k.equals("referer", true) || k.equals("referrer", true) -> referer = v
                            k.equals("user-agent", true) -> userAgent = v
                            else -> extraHeaders[k] = v
                        }
                    }
                }

                val subtitles = mutableListOf<WatchBuddySubtitle>()
                val subsArr = s.optJSONArray("subtitles")
                if (subsArr != null) {
                    for (j in 0 until subsArr.length()) {
                        val sub = subsArr.optJSONObject(j) ?: continue
                        val rawSubUrl = sub.optString("url", "").trim()
                        val subUrl = resolveAgainstBase(rawSubUrl, addonBaseUrl) ?: continue
                        val subName = sub.optString("lang", "")
                            .ifBlank { sub.optString("label", "Altyazı") }
                            .trim()
                            .ifBlank { "Altyazı" }
                        subtitles.add(WatchBuddySubtitle(name = subName, url = subUrl))
                    }
                }

                out.add(
                    WatchBuddyVideoLink(
                        name = label,
                        url = streamUrl,
                        referer = referer,
                        userAgent = userAgent,
                        extraHeaders = extraHeaders,
                        subtitles = subtitles
                    )
                )
            }
            return ParsedStreamResult(
                links = out.distinctBy { it.url },
                torrentOnlyCount = torrentOnlyCount
            )
        }

        private fun resolveAgainstBase(rawUrl: String, baseUrl: String): String? {
            val clean = rawUrl.trim()
            if (clean.isEmpty()) return null
            if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
                return clean
            }
            if (clean.startsWith("//")) {
                return "https:$clean"
            }
            val cleanBase = baseUrl.trim().trimEnd('/')
            if (!cleanBase.startsWith("http://", ignoreCase = true) && !cleanBase.startsWith("https://", ignoreCase = true)) {
                return null
            }
            return runCatching {
                URL(URL("$cleanBase/"), clean).toString()
            }.getOrNull()?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
        }

        private fun normalizeTitle(raw: String): String =
            raw.lowercase(Locale.ROOT)
                .replace(Regex("""\(\d{4}\)"""), " ")
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()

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

        private fun encodeStremioIdPath(rawId: String): String =
            rawId.split(':').joinToString(":") { encodePathSegment(it) }

        fun parseWikidataTmdbId(rawJson: String): String? = runCatching {
            val bindings = JSONObject(rawJson)
                .optJSONObject("results")
                ?.optJSONArray("bindings")
                ?: return@runCatching null
            if (bindings.length() == 0) return@runCatching null
            bindings.optJSONObject(0)
                ?.optJSONObject("tmdb")
                ?.optString("value", "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }.getOrNull()

        private val defaultOkHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        fun defaultHttpFetch(urlStr: String): StremioHttpResponse {
            val isWikidata = urlStr.contains("query.wikidata.org", ignoreCase = true)
            val request = Request.Builder()
                .url(urlStr)
                .header(
                    "Accept",
                    if (isWikidata) "application/sparql-results+json" else "application/json, text/plain, */*"
                )
                .header(
                    "User-Agent",
                    if (isWikidata) "Senkron/1.0 (Android)" else WatchBuddyClient.ANDROID_CHROME_UA
                )
                .get()
                .build()
            defaultOkHttpClient.newCall(request).execute().use { resp ->
                val finalUrl = resp.request.url.toString().takeIf { it.isNotBlank() } ?: urlStr
                val body = resp.body?.string().orEmpty()
                return StremioHttpResponse(
                    finalUrl = finalUrl,
                    statusCode = resp.code,
                    body = body
                )
            }
        }
    }
}
