package com.example.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale

/**
 * Direct experimental provider for hdfilmcehennemi.nl that never calls WatchBuddy.
 * - Search: Uses POST /search/ (query=... + X-Requested-With: XMLHttpRequest), GET /search/?q=...,
 *   and strictly filtered HTML fallbacks so homepage "latest movies" never pollute search results.
 * - Playback: Extracts direct .m3u8/.mp4 links (with Origin/Referer/Cookie headers) from the page
 *   and embedded players, falling back to passive WebView stream capture when players load via JS.
 */
class HdFilmCehennemiDirectClient(
    private val fetcher: DirectSiteFallback? = null
) {
    private val effectiveFetcher: DirectSiteFallback
        get() = fetcher ?: DirectSiteFallback()

    @Volatile
    private var liveBaseUrl: String = BASE_URL

    private fun updateLiveOrigin(finalUrl: String?) {
        val origin = finalUrl?.let(DirectSiteFallback::extractOrigin) ?: return
        if (origin.startsWith("https://", ignoreCase = true) || origin.startsWith("http://", ignoreCase = true)) {
            liveBaseUrl = origin.trimEnd('/')
        }
    }

    suspend fun getMainPage(rawUrl: String, page: Int = 1): Result<List<WatchBuddyMediaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val decoded = WatchBuddyClient.decodeUrlComponent(rawUrl).ifBlank { liveBaseUrl }
                val base = if (decoded.startsWith(BASE_URL, ignoreCase = true) && liveBaseUrl != BASE_URL) {
                    liveBaseUrl + decoded.removePrefix(BASE_URL)
                } else {
                    decoded
                }
                val pagedUrl = buildPagedUrl(base, page)
                val fetch = effectiveFetcher.fetchHtml(pagedUrl, referer = "$liveBaseUrl/")
                updateLiveOrigin(fetch.finalUrl)
                if (fetch.isChallenge || fetch.statusCode == 403) {
                    throw WatchBuddyProviderBlockedException(
                        statusCode = 403,
                        pluginName = PLUGIN_NAME,
                        targetUrl = fetch.finalUrl.ifBlank { pagedUrl },
                        message = "hdfilmcehennemi.nl erişim engeli verdi (403).",
                        requiresVerification = true
                    )
                }
                if (fetch.html.isBlank()) {
                    throw IOException("hdfilmcehennemi.nl yanıt vermedi.")
                }
                val origin = DirectSiteFallback.extractOrigin(fetch.finalUrl.ifBlank { pagedUrl }) ?: liveBaseUrl
                parseCards(fetch.html, origin)
            }
        }

    suspend fun search(query: String): Result<List<WatchBuddyMediaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val trimmed = query.trim()
                if (trimmed.isEmpty()) return@runCatching emptyList()

                val firstItems = runSearchQueries(trimmed)
                if (firstItems.isNotEmpty()) return@runCatching firstItems

                // Retry with ASCII-folded query for Turkish diacritics (e.g. "örümcek adam" -> "orumcek adam")
                val ascii = WatchBuddyClient.foldTurkish(trimmed)
                if (ascii != trimmed && ascii.length >= 2) {
                    val asciiItems = runSearchQueries(ascii)
                    if (asciiItems.isNotEmpty()) return@runCatching asciiItems
                }
                emptyList()
            }
        }

    private suspend fun runSearchQueries(query: String): List<WatchBuddyMediaItem> {
        val base = liveBaseUrl
        val encoded = URLEncoder.encode(query, "UTF-8")
        var sawChallenge = false

        // 1. Primary AJAX POST search endpoint (standard HDFilmCehennemi search API)
        val postResp = effectiveFetcher.postForm(
            url = "$base/search/",
            formFields = mapOf("query" to query),
            referer = "$base/",
            extraHeaders = mapOf("X-Requested-With" to "XMLHttpRequest")
        )
        updateLiveOrigin(postResp.finalUrl)
        if (postResp.isChallenge || postResp.statusCode == 403) sawChallenge = true
        if (postResp.statusCode in 200..299 && !postResp.isChallenge && postResp.html.isNotBlank()) {
            val origin = DirectSiteFallback.extractOrigin(postResp.finalUrl) ?: liveBaseUrl
            val postItems = parseSearchJson(postResp.html, origin)
                .ifEmpty { filterMatchingItems(parseCards(postResp.html, origin), query) }
            if (postItems.isNotEmpty()) return postItems
        }

        // 2. Alternate GET AJAX search endpoints (/search?q= and /search/?q=)
        val ajaxGetCandidates = listOf(
            "$liveBaseUrl/search?q=$encoded" to "XMLHttpRequest",
            "$liveBaseUrl/search/?q=$encoded" to "fetch"
        )
        for ((url, xhrHeader) in ajaxGetCandidates) {
            val getJsonResp = effectiveFetcher.fetchText(
                url = url,
                referer = "$liveBaseUrl/",
                accept = "application/json, text/plain, */*",
                extraHeaders = mapOf("X-Requested-With" to xhrHeader)
            )
            updateLiveOrigin(getJsonResp.finalUrl)
            if (getJsonResp.isChallenge || getJsonResp.statusCode == 403) {
                sawChallenge = true
                continue
            }
            if (getJsonResp.statusCode in 200..299 && !getJsonResp.isChallenge && getJsonResp.html.isNotBlank()) {
                val origin = DirectSiteFallback.extractOrigin(getJsonResp.finalUrl) ?: liveBaseUrl
                val jsonItems = parseSearchJson(getJsonResp.html, origin)
                    .ifEmpty { filterMatchingItems(parseCards(getJsonResp.html, origin), query) }
                if (jsonItems.isNotEmpty()) return jsonItems
            }
        }

        // 3. HTML search fallbacks — strictly filter against query tokens so homepage latest cards never leak in
        val htmlCandidates = listOf(
            "$liveBaseUrl/search?q=$encoded",
            "$liveBaseUrl/arama/$encoded/",
            "$liveBaseUrl/?s=$encoded"
        )
        var discoveredForm: SearchFormInfo? = null
        for (candidate in htmlCandidates) {
            val fetch = effectiveFetcher.fetchHtml(candidate, referer = "$liveBaseUrl/")
            updateLiveOrigin(fetch.finalUrl)
            if (fetch.isChallenge || fetch.statusCode == 403) {
                sawChallenge = true
                continue
            }
            if (fetch.html.isNotBlank()) {
                val origin = DirectSiteFallback.extractOrigin(fetch.finalUrl.ifBlank { candidate }) ?: liveBaseUrl
                if (discoveredForm == null) {
                    discoveredForm = extractSearchFormInfo(fetch.html, origin)
                }
                val matched = filterMatchingItems(parseCards(fetch.html, origin), query)
                if (matched.isNotEmpty()) return matched
            }
        }

        // 4. Query the live HTML <form> search action discovered on the site if distinct
        discoveredForm?.let { form ->
            val formResp = if (form.method.equals("POST", ignoreCase = true)) {
                effectiveFetcher.postForm(
                    url = form.actionUrl,
                    formFields = mapOf(form.queryParam to query),
                    referer = "$liveBaseUrl/",
                    extraHeaders = mapOf("X-Requested-With" to "XMLHttpRequest")
                )
            } else {
                val sep = if (form.actionUrl.contains("?")) "&" else "?"
                effectiveFetcher.fetchHtml(
                    url = "${form.actionUrl}$sep${form.queryParam}=$encoded",
                    referer = "$liveBaseUrl/"
                )
            }
            updateLiveOrigin(formResp.finalUrl)
            if (formResp.isChallenge || formResp.statusCode == 403) sawChallenge = true
            if (formResp.statusCode in 200..299 && !formResp.isChallenge && formResp.html.isNotBlank()) {
                val origin = DirectSiteFallback.extractOrigin(formResp.finalUrl) ?: liveBaseUrl
                val parsed = parseSearchJson(formResp.html, origin)
                    .ifEmpty { filterMatchingItems(parseCards(formResp.html, origin), query) }
                if (parsed.isNotEmpty()) return parsed
            }
        }

        // 5. Run the real site search inside an offscreen Chromium WebView (inherits cookies, redirects & live dropdown)
        if (effectiveFetcher.hasWebContext) {
            val wvResp = effectiveFetcher.searchOnSiteViaWebView(liveBaseUrl, query)
            updateLiveOrigin(wvResp.finalUrl)
            if (wvResp.isChallenge || wvResp.statusCode == 403) {
                sawChallenge = true
            } else if (wvResp.html.isNotBlank()) {
                val origin = DirectSiteFallback.extractOrigin(wvResp.finalUrl) ?: liveBaseUrl
                val wvItems = parseSearchJson(wvResp.html, origin)
                    .ifEmpty { filterMatchingItems(parseCards(wvResp.html, origin), query) }
                if (wvItems.isNotEmpty()) return wvItems
            }
        }

        if (sawChallenge) {
            throw WatchBuddyProviderBlockedException(
                statusCode = 403,
                pluginName = PLUGIN_NAME,
                targetUrl = liveBaseUrl,
                message = "hdfilmcehennemi.nl araması doğrulama istiyor (403).",
                requiresVerification = true
            )
        }
        return emptyList()
    }

    suspend fun loadItem(rawUrl: String): Result<WatchBuddyContentDetail> =
        withContext(Dispatchers.IO) {
            runCatching {
                val targetUrl = WatchBuddyClient.decodeUrlComponent(rawUrl)
                val fetch = effectiveFetcher.fetchHtml(targetUrl, referer = "$liveBaseUrl/")
                updateLiveOrigin(fetch.finalUrl)
                if (fetch.isChallenge) {
                    throw WatchBuddyProviderBlockedException(
                        statusCode = 403,
                        pluginName = PLUGIN_NAME,
                        targetUrl = targetUrl,
                        message = "HDFilmCehennemi içeriği doğrulama istiyor (403).",
                        requiresVerification = true
                    )
                }
                if (fetch.html.isBlank()) {
                    throw IOException("İçerik sayfası yüklenemedi.")
                }
                parseDetail(fetch.html, fetch.finalUrl.ifBlank { targetUrl })
            }
        }

    suspend fun loadLinks(rawUrl: String): Result<List<WatchBuddyVideoLink>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val targetUrl = WatchBuddyClient.decodeUrlComponent(rawUrl)
                val fetch = effectiveFetcher.fetchHtml(targetUrl, referer = "$liveBaseUrl/")
                updateLiveOrigin(fetch.finalUrl)
                if (fetch.isChallenge) {
                    throw WatchBuddyProviderBlockedException(
                        statusCode = 403,
                        pluginName = PLUGIN_NAME,
                        targetUrl = targetUrl,
                        message = "HDFilmCehennemi video bağlantısı doğrulama istiyor (403).",
                        requiresVerification = true
                    )
                }
                if (fetch.html.isBlank()) {
                    throw IOException("Video sayfası açılamadı.")
                }

                val collected = linkedMapOf<String, WatchBuddyVideoLink>()
                val pageUrl = fetch.finalUrl.ifBlank { targetUrl }

                // 1. Direct m3u8/mp4 links right inside the main HTML
                extractStreamLinks(fetch.html, pageUrl).forEach { link ->
                    collected.putIfAbsent(link.url, link)
                }

                // 2. Follow embedded player iframes & alternate video links statically
                val iframeUrls = extractPlayerIframes(fetch.html, pageUrl)
                for (iframeUrl in iframeUrls.take(4)) {
                    val iframeFetch = effectiveFetcher.fetchHtml(iframeUrl, referer = pageUrl)
                    if (!iframeFetch.isChallenge && iframeFetch.html.isNotBlank()) {
                        val iframeBase = iframeFetch.finalUrl.ifBlank { iframeUrl }
                        val origin = DirectSiteFallback.extractOrigin(iframeBase)
                        val cookie = WatchBuddyCookieJar.getCookieHeader(iframeBase).orEmpty()
                        extractStreamLinks(
                            html = iframeFetch.html,
                            pageUrl = iframeBase,
                            refererOverride = iframeBase,
                            originOverride = origin,
                            cookieOverride = cookie
                        ).forEach { link ->
                            collected.putIfAbsent(link.url, link)
                        }
                    }
                    if (collected.size >= 6) break
                }

                // 3. Passive WebView stream sniffer for JS-initialized players (e.g. dynamic HLS / rapidrame)
                val ctx = effectiveFetcher.androidContext
                if (collected.isEmpty() && ctx != null) {
                    val sniffTargets = if (iframeUrls.isNotEmpty()) {
                        iframeUrls.take(2) + pageUrl
                    } else {
                        listOf(pageUrl)
                    }
                    for (sniffUrl in sniffTargets) {
                        val ref = if (sniffUrl == pageUrl) "$liveBaseUrl/" else pageUrl
                        val sniffed = DirectStreamSniffer.sniffStreamUrls(ctx, sniffUrl, referer = ref, timeoutMs = 9_500L)
                        sniffed.forEach { link -> collected.putIfAbsent(link.url, link) }
                        if (collected.isNotEmpty()) break
                    }
                }

                collected.values.toList()
            }
        }

    companion object {
        const val PLUGIN_NAME = "HDFilmCehennemi (Direkt)"
        const val BASE_URL = "https://www.hdfilmcehennemi.nl"

        private val SKIP_IFRAME_HINTS = listOf(
            "youtube.com", "youtu.be", "google", "facebook", "twitter", "telegram",
            "discord", "yandex", "disqus", "doubleclick", "analytics", "recaptcha",
            "cloudflare", "hcaptcha", "ads.", "adserver"
        )

        private val SKIP_HREF_HINTS = listOf(
            "/tur/", "/yil/", "/dil/", "/ulke/", "/oyuncu/", "/yonetmen/", "/seri/",
            "/kategori/", "/iletisim", "/gizlilik", "/dmca", "/hakkimizda", "/giris",
            "/kayit", "/uye", "/profil", "/istek", "/liste"
        )

        private val STOP_WORDS = setOf("ve", "ile", "bir", "the", "of", "in", "on", "a", "an", "izle")

        fun isDirectPlugin(pluginName: String): Boolean =
            WatchBuddyPrefs.normalizeKey(pluginName) == WatchBuddyPrefs.normalizeKey(PLUGIN_NAME)

        data class SearchFormInfo(
            val actionUrl: String,
            val method: String,
            val queryParam: String
        )

        fun extractSearchFormInfo(html: String, origin: String): SearchFormInfo? {
            val formRegex = Regex(
                """<form\b([^>]*)>(.*?)</form>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            val actionRegex = Regex("""action=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val methodRegex = Regex("""method=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val inputRegex = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE)
            val nameRegex = Regex("""name=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val typeRegex = Regex("""type=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val placeholderRegex = Regex("""placeholder=["']([^"']+)["']""", RegexOption.IGNORE_CASE)

            for (fm in formRegex.findAll(html)) {
                val attrs = fm.groupValues[1]
                val body = fm.groupValues[2]
                val rawAction = actionRegex.find(attrs)?.groupValues?.get(1)?.trim()
                val method = methodRegex.find(attrs)?.groupValues?.get(1)?.trim()?.uppercase(Locale.ROOT) ?: "GET"

                var matchedParam: String? = null
                for (im in inputRegex.findAll(body)) {
                    val tag = im.value
                    val type = typeRegex.find(tag)?.groupValues?.get(1)?.lowercase(Locale.ROOT).orEmpty()
                    val name = nameRegex.find(tag)?.groupValues?.get(1)?.trim().orEmpty()
                    val placeholder = placeholderRegex.find(tag)?.groupValues?.get(1)?.lowercase(Locale.ROOT).orEmpty()
                    val isSearchInput = type == "search" ||
                        name.lowercase(Locale.ROOT) in setOf("q", "query", "s", "search", "arama", "kelime") ||
                        placeholder.contains("ara") ||
                        placeholder.contains("film")
                    if (isSearchInput && name.isNotEmpty()) {
                        matchedParam = name
                        break
                    }
                }
                if (matchedParam != null) {
                    val resolvedAction = if (!rawAction.isNullOrBlank()) {
                        DirectSiteFallback.resolveUrl(DirectSiteFallback.decodeHtmlEntities(rawAction), origin)
                    } else {
                        "${origin.trimEnd('/')}/search/"
                    } ?: continue
                    return SearchFormInfo(
                        actionUrl = resolvedAction,
                        method = method,
                        queryParam = matchedParam
                    )
                }
            }
            return null
        }

        fun createPlugin(): WatchBuddyPlugin = WatchBuddyPlugin(
            name = PLUGIN_NAME,
            language = "TR",
            description = "Doğrudan hdfilmcehennemi.nl",
            favicon = "$BASE_URL/favicon.ico",
            mainUrl = BASE_URL,
            mainPage = listOf(
                WatchBuddyCategory(
                    encodedUrl = "$BASE_URL/",
                    encodedName = "Yeni Eklenenler",
                    displayName = "Yeni Eklenenler"
                ),
                WatchBuddyCategory(
                    encodedUrl = "$BASE_URL/filmler/",
                    encodedName = "Filmler",
                    displayName = "Filmler"
                ),
                WatchBuddyCategory(
                    encodedUrl = "$BASE_URL/diziler/",
                    encodedName = "Diziler",
                    displayName = "Diziler"
                ),
                WatchBuddyCategory(
                    encodedUrl = "$BASE_URL/tur/aksiyon/",
                    encodedName = "Aksiyon",
                    displayName = "Aksiyon"
                ),
                WatchBuddyCategory(
                    encodedUrl = "$BASE_URL/tur/komedi/",
                    encodedName = "Komedi",
                    displayName = "Komedi"
                )
            )
        )

        fun buildPagedUrl(rawUrl: String, page: Int): String {
            val clean = DirectSiteFallback.sanitizeHttpUrl(rawUrl) ?: "$BASE_URL/"
            if (page <= 1) return clean
            return "${clean.trimEnd('/')}/page/$page/"
        }

        fun filterMatchingItems(items: List<WatchBuddyMediaItem>, query: String): List<WatchBuddyMediaItem> {
            val tokens = WatchBuddyClient.foldTurkish(query.lowercase(Locale.ROOT))
                .split(Regex("""\s+"""))
                .map { it.filter(Char::isLetterOrDigit) }
                .filter { it.length >= 2 && it !in STOP_WORDS }
            if (tokens.isEmpty()) return items
            return items.filter { item ->
                val foldedTitle = WatchBuddyClient.foldTurkish(item.title.lowercase(Locale.ROOT))
                val foldedSlug = WatchBuddyClient.foldTurkish(item.url.lowercase(Locale.ROOT))
                tokens.all { tok -> foldedTitle.contains(tok) || foldedSlug.contains(tok) }
            }
        }

        fun parseSearchJson(raw: String, origin: String): List<WatchBuddyMediaItem> {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return emptyList()
            val items = linkedMapOf<String, WatchBuddyMediaItem>()
            runCatching {
                val root = if (trimmed.startsWith("{")) JSONObject(trimmed) else null
                // Some responses return {"html": "<a ...>...</a>"}
                root?.optString("html", "")?.takeIf { it.contains("<a", true) }?.let { htmlSnippet ->
                    parseCards(htmlSnippet, origin).forEach { items.putIfAbsent(it.url, it) }
                }
                val array: JSONArray? = when {
                    trimmed.startsWith("[") -> JSONArray(trimmed)
                    root != null -> root.optJSONArray("results")
                        ?: root.optJSONArray("result")
                        ?: root.optJSONArray("data")
                        ?: root.optJSONArray("items")
                    else -> null
                }
                if (array != null) {
                    for (i in 0 until array.length()) {
                        val entry = array.opt(i)
                        when (entry) {
                            is String -> parseCards(entry, origin).forEach { items.putIfAbsent(it.url, it) }
                            is JSONObject -> {
                                val rawUrl = entry.optString("url", "")
                                    .ifBlank { entry.optString("slug", "").let { if (it.isNotBlank()) "/$it/" else "" } }
                                    .ifBlank { entry.optString("href", "") }
                                val fullUrl = DirectSiteFallback.resolveUrl(rawUrl, origin) ?: continue
                                val title = DirectSiteFallback.stripTags(
                                    entry.optString("title", "").ifBlank { entry.optString("name", "") }
                                ).ifBlank { continue }
                                val rawPoster = entry.optString("poster", "")
                                    .ifBlank { entry.optString("image", "") }
                                    .ifBlank { entry.optString("thumb", "") }
                                val poster = rawPoster.takeIf { it.isNotBlank() }
                                    ?.let { DirectSiteFallback.resolveUrl(it, origin) }
                                items.putIfAbsent(
                                    fullUrl,
                                    WatchBuddyMediaItem(
                                        title = title,
                                        url = fullUrl,
                                        poster = poster,
                                        pluginName = PLUGIN_NAME
                                    )
                                )
                            }
                        }
                    }
                }
            }
            return items.values.toList()
        }

        fun parseCards(html: String, origin: String): List<WatchBuddyMediaItem> {
            val items = linkedMapOf<String, WatchBuddyMediaItem>()
            val anchorRegex = Regex(
                """<a\b[^>]*href=["']([^"'#][^"']*)["'][^>]*>(.*?)</a>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            val imgRegex = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
            val srcRegex = Regex("""(?:data-lazy-src|data-src|data-original|src)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val altRegex = Regex("""(?:alt|title)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val titleTagRegex = Regex("""<(?:strong|h[1-6]|span|div)\b[^>]*class=["'][^"']*(?:title|poster-title|name|caption)[^"']*["'][^>]*>(.*?)</(?:strong|h[1-6]|span|div)>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val strongRegex = Regex("""<strong\b[^>]*>(.*?)</strong>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

            for (m in anchorRegex.findAll(html)) {
                val rawHref = DirectSiteFallback.decodeHtmlEntities(m.groupValues[1].trim())
                val inner = m.groupValues[2]
                val imgTag = imgRegex.find(inner)?.value ?: continue

                val fullUrl = DirectSiteFallback.resolveUrl(rawHref, origin) ?: continue
                val lowerUrl = fullUrl.lowercase(Locale.ROOT)
                if (!lowerUrl.startsWith(origin.lowercase(Locale.ROOT))) continue
                if (fullUrl.trimEnd('/') == origin.trimEnd('/')) continue
                if (SKIP_HREF_HINTS.any { lowerUrl.contains(it) }) continue

                val rawPoster = srcRegex.find(imgTag)?.groupValues?.get(1)?.trim()
                    ?.takeUnless { it.startsWith("data:image", true) || it.contains("blank.", true) }
                val poster = rawPoster?.let { DirectSiteFallback.resolveUrl(DirectSiteFallback.decodeHtmlEntities(it), origin) }

                val title = titleTagRegex.find(inner)?.groupValues?.get(1)?.let(DirectSiteFallback::stripTags)?.takeIf { it.length >= 2 }
                    ?: strongRegex.find(inner)?.groupValues?.get(1)?.let(DirectSiteFallback::stripTags)?.takeIf { it.length >= 2 }
                    ?: altRegex.find(imgTag)?.groupValues?.get(1)?.let(DirectSiteFallback::decodeHtmlEntities)?.trim()?.takeIf { it.length >= 2 }
                    ?: DirectSiteFallback.stripTags(inner).takeIf { it.length in 2..120 }
                    ?: continue

                val cleanTitle = title.replace(Regex("""\s+"""), " ").trim()
                if (cleanTitle.length > 140) continue

                if (!items.containsKey(fullUrl)) {
                    items[fullUrl] = WatchBuddyMediaItem(
                        title = cleanTitle,
                        url = fullUrl,
                        poster = poster,
                        pluginName = PLUGIN_NAME
                    )
                }
                if (items.size >= 40) break
            }

            return if (items.isNotEmpty()) {
                items.values.toList()
            } else {
                DirectSiteFallback.parseCatalogItems(html, origin, PLUGIN_NAME)
            }
        }

        fun parseDetail(html: String, pageUrl: String): WatchBuddyContentDetail {
            val baseDetail = DirectSiteFallback.parseDetail(html, pageUrl)
            val origin = DirectSiteFallback.extractOrigin(pageUrl) ?: BASE_URL
            val cleanedTitle = baseDetail.title
                .replace(Regex("""(?i)\s*\|\s*hdfilmcehennemi.*$"""), "")
                .replace(Regex("""(?i)\s+(?:full\s*hd|hd|türkçe\s*dublaj|türkçe\s*altyazılı|izle)+\s*$"""), "")
                .trim()
                .ifBlank { baseDetail.title }

            val rating = Regex("""(?:imdb|rating)[^>]{0,40}(\d[.,]\d)""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)?.replace(',', '.')
                ?: baseDetail.rating

            val tags = Regex("""<a\b[^>]*href=["'][^"']*/tur/[^"']+["'][^>]*>([^<]+)</a>""", RegexOption.IGNORE_CASE)
                .findAll(html)
                .map { DirectSiteFallback.stripTags(it.groupValues[1]) }
                .filter { it.length in 2..28 }
                .distinct()
                .take(6)
                .toList()

            val episodes = baseDetail.episodes.toMutableList()
            if (episodes.isEmpty()) {
                val seen = hashSetOf<String>()
                val epRegex = Regex(
                    """<a\b[^>]*href=["']([^"']*sezon-(\d+)-bolum-(\d+)[^"']*)["'][^>]*>(.*?)</a>""",
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                )
                for (em in epRegex.findAll(html)) {
                    val epUrl = DirectSiteFallback.resolveUrl(DirectSiteFallback.decodeHtmlEntities(em.groupValues[1].trim()), origin) ?: continue
                    if (!seen.add(epUrl)) continue
                    val season = em.groupValues[2].toIntOrNull() ?: 1
                    val epNum = em.groupValues[3].toIntOrNull() ?: 1
                    val label = DirectSiteFallback.stripTags(em.groupValues[4])
                        .takeIf { it.isNotBlank() } ?: "$season. Sezon $epNum. Bölüm"
                    episodes.add(WatchBuddyEpisode(season = season, episode = epNum, title = label, url = epUrl))
                }
            }

            return baseDetail.copy(
                title = cleanedTitle,
                rating = rating,
                tags = if (tags.isNotEmpty()) tags else baseDetail.tags,
                episodes = episodes.sortedWith(compareBy({ it.season }, { it.episode }))
            )
        }

        fun extractPlayerIframes(html: String, pageUrl: String): List<String> {
            val origin = DirectSiteFallback.extractOrigin(pageUrl) ?: BASE_URL
            val found = linkedSetOf<String>()
            val iframeRegex = Regex(
                """<iframe\b[^>]*(?:data-src|src)=["']([^"']+)["'][^>]*>""",
                RegexOption.IGNORE_CASE
            )
            val dataVideoRegex = Regex(
                """data-(?:video|embed|player)=["']([^"']+)["']""",
                RegexOption.IGNORE_CASE
            )
            val addCandidate: (String) -> Unit = { raw ->
                val clean = DirectSiteFallback.decodeHtmlEntities(raw.trim())
                val resolved = DirectSiteFallback.resolveUrl(clean, origin)
                if (resolved != null) {
                    val lower = resolved.lowercase(Locale.ROOT)
                    if (
                        (lower.startsWith("http://") || lower.startsWith("https://")) &&
                        SKIP_IFRAME_HINTS.none { lower.contains(it) }
                    ) {
                        found.add(resolved)
                    }
                }
            }

            for (m in iframeRegex.findAll(html)) {
                addCandidate(m.groupValues[1])
                if (found.size >= 6) break
            }
            for (m in dataVideoRegex.findAll(html)) {
                addCandidate(m.groupValues[1])
                if (found.size >= 6) break
            }
            return found.toList()
        }

        fun extractStreamLinks(
            html: String,
            pageUrl: String,
            refererOverride: String? = null,
            originOverride: String? = null,
            cookieOverride: String? = null
        ): List<WatchBuddyVideoLink> {
            val ref = refererOverride ?: pageUrl
            val origin = originOverride ?: DirectSiteFallback.extractOrigin(ref)
            val extras = linkedMapOf<String, String>().apply {
                if (!origin.isNullOrBlank()) put("Origin", origin)
                if (!cookieOverride.isNullOrBlank()) put("Cookie", cookieOverride)
            }
            val results = linkedMapOf<String, WatchBuddyVideoLink>()

            DirectSiteFallback.parseVideoLinks(html, pageUrl).forEach { link ->
                if (DirectStreamSniffer.looksLikePlayableStream(link.url)) {
                    results.putIfAbsent(
                        link.url,
                        link.copy(
                            referer = ref,
                            userAgent = WatchBuddyClient.ANDROID_CHROME_UA,
                            extraHeaders = extras
                        )
                    )
                }
            }

            val atobRegex = Regex("""atob\(\s*["']([A-Za-z0-9+/=]{24,})["']\s*\)""")
            for (m in atobRegex.findAll(html)) {
                val decoded = runCatching {
                    String(Base64.decode(m.groupValues[1], Base64.DEFAULT), Charsets.UTF_8)
                }.getOrNull().orEmpty()
                if (decoded.contains(".m3u8", true) || decoded.contains(".mp4", true)) {
                    DirectSiteFallback.parseVideoLinks(decoded, pageUrl).forEach { link ->
                        if (DirectStreamSniffer.looksLikePlayableStream(link.url)) {
                            results.putIfAbsent(
                                link.url,
                                link.copy(
                                    referer = ref,
                                    userAgent = WatchBuddyClient.ANDROID_CHROME_UA,
                                    extraHeaders = extras
                                )
                            )
                        }
                    }
                }
            }
            return results.values.toList()
        }
    }
}
