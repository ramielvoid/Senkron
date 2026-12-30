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
 * Direct native Kotlin provider for FullHDFilmizlesene (without any external JS runtime).
 * Supports runtime-configurable domain URLs, `/arama/` + AJAX + WebView search,
 * detail/episode parsing, `scx` Base64/ROT player decoding, packed JS unpacking,
 * and passive WebView stream sniffing.
 */
class FullHdFilmizleseneDirectClient(
    private val fetcher: DirectSiteFallback? = null
) {
    private val effectiveFetcher: DirectSiteFallback
        get() = fetcher ?: DirectSiteFallback()

    @Volatile
    private var liveBaseUrl: String = BASE_URL

    fun activeBaseUrl(): String = liveBaseUrl

    fun setConfiguredBaseUrl(rawUrl: String) {
        val clean = rawUrl.trim().trimEnd('/')
        liveBaseUrl = if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            clean
        } else {
            BASE_URL
        }
    }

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
                val pagedUrl = HdFilmCehennemiDirectClient.buildPagedUrl(base, page)
                val fetch = effectiveFetcher.fetchHtml(pagedUrl, referer = "$liveBaseUrl/")
                updateLiveOrigin(fetch.finalUrl)
                if (fetch.isChallenge || fetch.statusCode == 403) {
                    throw WatchBuddyProviderBlockedException(
                        statusCode = 403,
                        pluginName = PLUGIN_NAME,
                        targetUrl = fetch.finalUrl.ifBlank { pagedUrl },
                        message = "FullHDFilmizlesene erişim engeli verdi (403).",
                        requiresVerification = true
                    )
                }
                if (fetch.html.isBlank()) {
                    throw IOException("FullHDFilmizlesene yanıt vermedi.")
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
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val encodedPath = encodedQuery.replace("+", "%20")
        var sawChallenge = false

        // 1. Primary FullHDFilmizlesene HTML search endpoints (/arama/<query> and /?s=<query>)
        val htmlCandidates = listOf(
            "$base/arama/$encodedPath",
            "$base/arama/$encodedPath/",
            "$base/?s=$encodedQuery"
        )
        var discoveredForm: HdFilmCehennemiDirectClient.Companion.SearchFormInfo? = null
        for (candidate in htmlCandidates) {
            val fetch = effectiveFetcher.fetchHtml(candidate, referer = "$liveBaseUrl/")
            updateLiveOrigin(fetch.finalUrl)
            if (fetch.isChallenge || fetch.statusCode == 403) {
                sawChallenge = true
                continue
            }
            if (fetch.html.isNotBlank() && fetch.statusCode in 200..299) {
                val origin = DirectSiteFallback.extractOrigin(fetch.finalUrl.ifBlank { candidate }) ?: liveBaseUrl
                if (discoveredForm == null) {
                    discoveredForm = HdFilmCehennemiDirectClient.extractSearchFormInfo(fetch.html, origin)
                }
                val parsed = HdFilmCehennemiDirectClient.filterMatchingItems(
                    parseCards(fetch.html, origin),
                    query
                )
                if (parsed.isNotEmpty()) return parsed
            }
        }

        // 2. Autocomplete / AJAX JSON endpoints
        val ajaxCandidates = listOf(
            "$liveBaseUrl/autocomplete/q.php?q=$encodedQuery",
            "$liveBaseUrl/search/?q=$encodedQuery"
        )
        for (url in ajaxCandidates) {
            val resp = effectiveFetcher.fetchText(
                url = url,
                referer = "$liveBaseUrl/",
                accept = "application/json, text/plain, */*",
                extraHeaders = mapOf("X-Requested-With" to "XMLHttpRequest")
            )
            updateLiveOrigin(resp.finalUrl)
            if (resp.isChallenge || resp.statusCode == 403) {
                sawChallenge = true
                continue
            }
            if (resp.statusCode in 200..299 && !resp.isChallenge && resp.html.isNotBlank()) {
                val origin = DirectSiteFallback.extractOrigin(resp.finalUrl) ?: liveBaseUrl
                val items = parseSearchJson(resp.html, origin)
                    .ifEmpty { HdFilmCehennemiDirectClient.filterMatchingItems(parseCards(resp.html, origin), query) }
                if (items.isNotEmpty()) return items
            }
        }

        // 3. Discovered live search <form>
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
                    url = "${form.actionUrl}$sep${form.queryParam}=$encodedQuery",
                    referer = "$liveBaseUrl/"
                )
            }
            updateLiveOrigin(formResp.finalUrl)
            if (formResp.isChallenge || formResp.statusCode == 403) sawChallenge = true
            if (formResp.statusCode in 200..299 && !formResp.isChallenge && formResp.html.isNotBlank()) {
                val origin = DirectSiteFallback.extractOrigin(formResp.finalUrl) ?: liveBaseUrl
                val items = parseSearchJson(formResp.html, origin)
                    .ifEmpty { HdFilmCehennemiDirectClient.filterMatchingItems(parseCards(formResp.html, origin), query) }
                if (items.isNotEmpty()) return items
            }
        }

        // 4. Offscreen Chromium WebView fallback (inherits cookies & mirror redirects)
        if (effectiveFetcher.hasWebContext) {
            val wvResp = effectiveFetcher.searchOnSiteViaWebView(liveBaseUrl, query)
            updateLiveOrigin(wvResp.finalUrl)
            if (wvResp.isChallenge || wvResp.statusCode == 403) {
                sawChallenge = true
            } else if (wvResp.html.isNotBlank()) {
                val origin = DirectSiteFallback.extractOrigin(wvResp.finalUrl) ?: liveBaseUrl
                val wvItems = parseSearchJson(wvResp.html, origin)
                    .ifEmpty { HdFilmCehennemiDirectClient.filterMatchingItems(parseCards(wvResp.html, origin), query) }
                if (wvItems.isNotEmpty()) return wvItems
            }
        }

        if (sawChallenge) {
            throw WatchBuddyProviderBlockedException(
                statusCode = 403,
                pluginName = PLUGIN_NAME,
                targetUrl = liveBaseUrl,
                message = "FullHDFilmizlesene araması doğrulama istiyor (403).",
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
                        message = "FullHDFilmizlesene içeriği doğrulama istiyor (403).",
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
                        message = "FullHDFilmizlesene video bağlantısı doğrulama istiyor (403).",
                        requiresVerification = true
                    )
                }
                if (fetch.html.isBlank()) {
                    throw IOException("Video sayfası açılamadı.")
                }

                val collected = linkedMapOf<String, WatchBuddyVideoLink>()
                val pageUrl = fetch.finalUrl.ifBlank { targetUrl }

                // 1. Direct links from page HTML / packed JS
                HdFilmCehennemiDirectClient.extractStreamLinks(fetch.html, pageUrl).forEach { link ->
                    collected.putIfAbsent(link.url, link)
                }

                // 2. Gather embedded player URLs from scx payload, iframes, and part links
                val playerUrls = (extractScxEmbedUrls(fetch.html, pageUrl) +
                    HdFilmCehennemiDirectClient.extractPlayerIframes(fetch.html, pageUrl))
                    .distinct()

                for (iframeUrl in playerUrls.take(5)) {
                    val iframeFetch = effectiveFetcher.fetchHtml(iframeUrl, referer = pageUrl)
                    if (!iframeFetch.isChallenge && iframeFetch.html.isNotBlank()) {
                        val iframeBase = iframeFetch.finalUrl.ifBlank { iframeUrl }
                        val origin = DirectSiteFallback.extractOrigin(iframeBase)
                        val cookie = WatchBuddyCookieJar.getCookieHeader(iframeBase).orEmpty()
                        HdFilmCehennemiDirectClient.extractStreamLinks(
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

                // 3. Passive WebView sniffer for JS-initialized players (RapidVid, VidMoxy, ClosePlayer, etc.)
                val ctx = effectiveFetcher.androidContext
                val hasPlayable = collected.values.any { DirectStreamSniffer.looksLikePlayableStream(it.url) }
                if (!hasPlayable && ctx != null) {
                    val sniffTargets = if (playerUrls.isNotEmpty()) {
                        playerUrls.take(3) + pageUrl
                    } else {
                        listOf(pageUrl)
                    }
                    for (sniffUrl in sniffTargets) {
                        val ref = if (sniffUrl == pageUrl) "$liveBaseUrl/" else pageUrl
                        val sniffed = DirectStreamSniffer.sniffStreamUrls(ctx, sniffUrl, referer = ref, timeoutMs = 10_000L)
                        sniffed.forEach { link -> collected.putIfAbsent(link.url, link) }
                        if (collected.values.any { DirectStreamSniffer.looksLikePlayableStream(it.url) }) break
                    }
                }

                HdFilmCehennemiDirectClient.renumberVideoLinks(collected.values.toList())
            }
        }

    companion object {
        const val PLUGIN_NAME = "FullHDFilmizlesene (Direkt)"
        const val BASE_URL = "https://www.fullhdfilmizlesene.so"

        private val SKIP_HREF_HINTS = listOf(
            "/tur/", "/yil/", "/dil/", "/ulke/", "/oyuncu/", "/yonetmen/", "/yapim/",
            "/seri/", "/kategori/", "/iletisim", "/gizlilik", "/dmca", "/hakkimizda",
            "/giris", "/kayit", "/uye", "/profil", "/istek", "/liste",
            "/en-cok-", "/imdb-puanina-", "/yeni-eklenenler"
        )

        fun isFullHdPlugin(pluginName: String): Boolean =
            WatchBuddyPrefs.normalizeKey(pluginName) == WatchBuddyPrefs.normalizeKey(PLUGIN_NAME)

        fun createPlugin(baseUrl: String = BASE_URL): WatchBuddyPlugin {
            val clean = baseUrl.trim().trimEnd('/').ifEmpty { BASE_URL }
            return WatchBuddyPlugin(
                name = PLUGIN_NAME,
                language = "TR",
                description = "Doğrudan FullHDFilmizlesene",
                favicon = "$clean/favicon.ico",
                mainUrl = clean,
                mainPage = emptyList()
            )
        }

        fun stripSidebars(html: String): String {
            return html.replace(
                Regex("""<aside\b[^>]*>.*?</aside>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
                " "
            )
        }

        fun parseSearchJson(raw: String, origin: String): List<WatchBuddyMediaItem> {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return emptyList()
            val items = linkedMapOf<String, WatchBuddyMediaItem>()
            runCatching {
                val root = if (trimmed.startsWith("{")) JSONObject(trimmed) else null
                root?.optString("html", "")?.takeIf { it.contains("<a", true) }?.let { snippet ->
                    parseCards(snippet, origin).forEach { items.putIfAbsent(it.url, it) }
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
                                    .ifBlank { entry.optString("slug", "").let { if (it.isNotBlank()) "/film/$it" else "" } }
                                    .ifBlank { entry.optString("href", "") }
                                val fullUrl = DirectSiteFallback.resolveUrl(rawUrl, origin) ?: continue
                                val title = DirectSiteFallback.stripTags(
                                    entry.optString("title", "").ifBlank { entry.optString("name", "") }
                                ).ifBlank { continue }
                                val rawPoster = listOf("poster_hd", "poster_full", "poster", "image", "img", "thumb")
                                    .firstNotNullOfOrNull { key ->
                                        entry.optString(key, "").trim().takeIf { it.isNotEmpty() && it != "null" }
                                    }
                                val poster = rawPoster
                                    ?.takeUnless { it.startsWith("data:image", ignoreCase = true) }
                                    ?.let { DirectSiteFallback.resolveUrl(DirectSiteFallback.decodeHtmlEntities(it), origin) }
                                    ?.let(HdFilmCehennemiDirectClient::upgradePosterUrl)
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
            val cleanedHtml = stripSidebars(html)
            val items = linkedMapOf<String, WatchBuddyMediaItem>()
            val anchorRegex = Regex(
                """<a\b[^>]*href=["']([^"'#][^"']*)["'][^>]*>(.*?)</a>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            val liBlockRegex = Regex(
                """<li\b[^>]*class=["'][^"']*film[^"']*["'][^>]*>(.*?)</li>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            val imgRegex = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
            val srcRegex = Regex("""(?:data-lazy-src|data-src|data-original|src)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val srcsetRegex = Regex("""(?:data-srcset|srcset)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val altRegex = Regex("""(?:alt|title)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val titleTagRegex = Regex(
                """<(?:span|h[1-6]|div|strong)\b[^>]*class=["'][^"']*(?:film-title|title|name|caption|tt)[^"']*["'][^>]*>(.*?)</(?:span|h[1-6]|div|strong)>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )

            fun addCard(hrefRaw: String, blockHtml: String) {
                val rawHref = DirectSiteFallback.decodeHtmlEntities(hrefRaw.trim())
                val imgTag = imgRegex.find(blockHtml)?.value ?: return
                val fullUrl = DirectSiteFallback.resolveUrl(rawHref, origin) ?: return
                val lowerUrl = fullUrl.lowercase(Locale.ROOT)
                if (!lowerUrl.startsWith(origin.lowercase(Locale.ROOT))) return
                if (fullUrl.trimEnd('/') == origin.trimEnd('/')) return
                if (SKIP_HREF_HINTS.any { lowerUrl.contains(it) }) return

                val bestSrcset = srcsetRegex.find(imgTag)?.groupValues?.get(1)?.let(::pickLargestFromSrcset)
                val rawPoster = bestSrcset
                    ?: srcRegex.find(imgTag)?.groupValues?.get(1)?.trim()
                        ?.takeUnless { it.startsWith("data:image", true) || it.contains("blank.", true) || it.contains("loading.", true) }
                val poster = rawPoster
                    ?.let { DirectSiteFallback.resolveUrl(DirectSiteFallback.decodeHtmlEntities(it), origin) }
                    ?.let(HdFilmCehennemiDirectClient::upgradePosterUrl)

                val title = titleTagRegex.find(blockHtml)?.groupValues?.get(1)?.let(DirectSiteFallback::stripTags)?.takeIf { it.length >= 2 }
                    ?: altRegex.find(imgTag)?.groupValues?.get(1)?.let(DirectSiteFallback::decodeHtmlEntities)?.trim()?.takeIf { it.length >= 2 }
                    ?: DirectSiteFallback.stripTags(blockHtml).takeIf { it.length in 2..120 }
                    ?: return

                val cleanTitle = title.replace(Regex("""\s+"""), " ").trim()
                if (cleanTitle.length > 140) return

                if (!items.containsKey(fullUrl)) {
                    items[fullUrl] = WatchBuddyMediaItem(
                        title = cleanTitle,
                        url = fullUrl,
                        poster = poster,
                        pluginName = PLUGIN_NAME
                    )
                }
            }

            // 1. Prefer structured <li class="film"> cards first
            for (liMatch in liBlockRegex.findAll(cleanedHtml)) {
                val liBody = liMatch.groupValues[1]
                val aMatch = anchorRegex.find(liBody) ?: continue
                addCard(aMatch.groupValues[1], liBody)
                if (items.size >= 40) break
            }

            // 2. Fallback to generic <a href><img ...></a> blocks
            if (items.isEmpty()) {
                for (m in anchorRegex.findAll(cleanedHtml)) {
                    addCard(m.groupValues[1], m.groupValues[2])
                    if (items.size >= 40) break
                }
            }

            return if (items.isNotEmpty()) {
                items.values.toList()
            } else {
                DirectSiteFallback.parseCatalogItems(cleanedHtml, origin, PLUGIN_NAME)
            }
        }

        fun parseDetail(html: String, pageUrl: String): WatchBuddyContentDetail {
            val baseDetail = DirectSiteFallback.parseDetail(html, pageUrl)
            val origin = DirectSiteFallback.extractOrigin(pageUrl) ?: BASE_URL
            val cleanedTitle = baseDetail.title
                .replace(Regex("""(?i)\s*\|\s*fullhdfilmizlesene.*$"""), "")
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

            val ozet = Regex(
                """<div\b[^>]*class=["'][^"']*(?:ozet-ic|film-ozet|ozet)[^"']*["'][^>]*>(.*?)</div>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            ).find(html)?.groupValues?.get(1)?.let(DirectSiteFallback::stripTags)?.takeIf { it.length >= 20 }

            val ogSecure = Regex("""<meta\b[^>]*property=["']og:image:secure_url["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
            val twitterImg = Regex("""<meta\b[^>]*(?:name|property)=["']twitter:image["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
            val posterImgTag = Regex("""<img\b[^>]*class=["'][^"']*poster[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE)
                .find(html)?.value
            val posterFromImg = posterImgTag?.let { tag ->
                Regex("""(?:data-lazy-src|data-src|data-original|src)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(tag)?.groupValues?.get(1)
            }
            val bestPoster = listOfNotNull(ogSecure, baseDetail.poster, twitterImg, posterFromImg)
                .mapNotNull { DirectSiteFallback.resolveUrl(DirectSiteFallback.decodeHtmlEntities(it.trim()), origin) }
                .firstOrNull { !it.startsWith("data:image", ignoreCase = true) }
                ?.let(HdFilmCehennemiDirectClient::upgradePosterUrl)

            return baseDetail.copy(
                title = cleanedTitle,
                poster = bestPoster ?: baseDetail.poster,
                cover = bestPoster ?: baseDetail.cover,
                description = ozet ?: baseDetail.description,
                rating = rating,
                tags = if (tags.isNotEmpty()) tags else baseDetail.tags
            )
        }

        /**
         * Decodes FullHDFilmizlesene's `scx = {...}` script payload which commonly embeds
         * RapidVid / VidMoxy / ClosePlayer / TRs iframe URLs inside Base64 (or ROT13/reversed Base64) strings.
         */
        fun extractScxEmbedUrls(html: String, pageUrl: String): List<String> {
            val origin = DirectSiteFallback.extractOrigin(pageUrl) ?: BASE_URL
            val scxMatch = Regex(
                """(?:var|let|const)?\s*scx\s*=\s*(\{.*?\})\s*;""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            ).find(html) ?: return emptyList()

            val found = linkedSetOf<String>()
            val quotedTokens = Regex("""["']([A-Za-z0-9+/=_-]{16,})["']""").findAll(scxMatch.groupValues[1])
            val iframeSrcRegex = Regex("""src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)

            for (m in quotedTokens) {
                val rawToken = m.groupValues[1].trim()
                val candidates = listOf(
                    rawToken,
                    rawToken.reversed(),
                    rot13(rawToken),
                    rot13(rawToken).reversed()
                )
                for (cand in candidates) {
                    val decoded = decodeBase64Safe(cand) ?: continue
                    val directIframe = iframeSrcRegex.find(decoded)?.groupValues?.get(1)
                    val urlCandidate = (directIframe ?: decoded).trim()
                    if (
                        urlCandidate.startsWith("http://", true) ||
                        urlCandidate.startsWith("https://", true) ||
                        urlCandidate.startsWith("//")
                    ) {
                        DirectSiteFallback.resolveUrl(DirectSiteFallback.decodeHtmlEntities(urlCandidate), origin)
                            ?.let { found.add(it) }
                        break
                    }
                }
            }
            return found.toList()
        }

        private fun decodeBase64Safe(input: String): String? = runCatching {
            val padded = input.replace('-', '+').replace('_', '/').let { s ->
                val mod = s.length % 4
                if (mod == 0) s else s + "=".repeat(4 - mod)
            }
            val bytes = Base64.decode(padded, Base64.DEFAULT)
            val str = String(bytes, Charsets.UTF_8)
            if (str.any { it.code < 9 }) null else str
        }.getOrNull()

        private fun rot13(input: String): String = buildString(input.length) {
            for (ch in input) {
                append(
                    when (ch) {
                        in 'a'..'z' -> ('a' + (ch - 'a' + 13) % 26)
                        in 'A'..'Z' -> ('A' + (ch - 'A' + 13) % 26)
                        else -> ch
                    }
                )
            }
        }

        private fun pickLargestFromSrcset(srcset: String): String? {
            return srcset.split(",")
                .mapNotNull { entry ->
                    val parts = entry.trim().split(Regex("""\s+"""))
                    val url = parts.firstOrNull()?.takeIf { it.isNotBlank() && !it.startsWith("data:image", true) } ?: return@mapNotNull null
                    val descriptor = parts.getOrNull(1).orEmpty().lowercase(Locale.ROOT)
                    val score = when {
                        descriptor.endsWith("w") -> descriptor.dropLast(1).toFloatOrNull() ?: 1f
                        descriptor.endsWith("x") -> (descriptor.dropLast(1).toFloatOrNull() ?: 1f) * 1000f
                        else -> 1f
                    }
                    url to score
                }
                .maxByOrNull { it.second }
                ?.first
        }
    }
}
