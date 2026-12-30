package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONTokener
import java.net.URLEncoder
import java.util.Locale

data class DirectFetchResult(
    val statusCode: Int,
    val html: String,
    val isChallenge: Boolean = false,
    val finalUrl: String = ""
)

/**
 * Last-resort on-device fallback invoked ONLY when stream.watchbuddy.tv returns
 * `provider_error` (403/429/503) because the remote WatchBuddy server IP was blocked
 * by the target site (e.g. Turkish geo-block on filmmirasim.ktb.gov.tr or WAF/Cloudflare).
 *
 * Step 1: Fetches directly from the user's real residential/mobile IP via OkHttp.
 * Step 2: If OkHttp still hits a JS check, renders silently in an offscreen WebView.
 * Step 3: Parses catalog cards, details, and real m3u8/mp4 video links directly.
 */
class DirectSiteFallback(
    context: Context? = null,
    private val httpClient: OkHttpClient = WatchBuddyClient.defaultHttpClient()
) {
    private val appContext = context?.applicationContext
    private val webMutex = Mutex()

    suspend fun fetchHtml(url: String, referer: String? = null): DirectFetchResult =
        withContext(Dispatchers.IO) {
            val cleanUrl = sanitizeHttpUrl(url) ?: return@withContext DirectFetchResult(0, "")
            val origin = extractOrigin(cleanUrl)
            val request = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", WatchBuddyClient.ANDROID_CHROME_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
                .apply {
                    if (!referer.isNullOrBlank()) {
                        header("Referer", referer)
                    } else if (origin != null) {
                        header("Referer", "$origin/")
                    }
                }
                .get()
                .build()

            val okOutcome = runCatching {
                httpClient.newCall(request).execute().use { resp ->
                    val code = resp.code
                    val cfMit = resp.header("cf-mitigated")
                    val body = resp.body?.string().orEmpty()
                    val final = resp.request.url.toString()
                    val chl = cfMit.equals("challenge", ignoreCase = true) ||
                        WatchBuddyWebBridge.isCloudflareChallengeBody(body)
                    DirectFetchResult(code, body, chl, final)
                }
            }.getOrElse {
                DirectFetchResult(0, "", false, cleanUrl)
            }

            if (okOutcome.statusCode in 200..299 && !okOutcome.isChallenge && okOutcome.html.length > 200) {
                return@withContext okOutcome
            }

            // Try silent offscreen WebView when OkHttp hits 403 / JS challenge
            if ((okOutcome.statusCode == 403 || okOutcome.isChallenge || okOutcome.statusCode == 503) && appContext != null) {
                val wvOutcome = fetchHtmlViaOffscreenWebView(cleanUrl)
                if (wvOutcome.html.length > 200 && !wvOutcome.isChallenge) {
                    return@withContext wvOutcome
                }
                return@withContext wvOutcome.copy(
                    statusCode = if (wvOutcome.statusCode > 0) wvOutcome.statusCode else okOutcome.statusCode,
                    isChallenge = wvOutcome.isChallenge || okOutcome.isChallenge
                )
            }

            okOutcome
        }

    suspend fun fetchText(
        url: String,
        referer: String? = null,
        accept: String = "application/json, text/plain, */*",
        extraHeaders: Map<String, String> = emptyMap()
    ): DirectFetchResult = withContext(Dispatchers.IO) {
        val cleanUrl = sanitizeHttpUrl(url) ?: return@withContext DirectFetchResult(0, "")
        val origin = extractOrigin(cleanUrl)
        val request = Request.Builder()
            .url(cleanUrl)
            .header("User-Agent", WatchBuddyClient.ANDROID_CHROME_UA)
            .header("Accept", accept)
            .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
            .apply {
                if (!referer.isNullOrBlank()) {
                    header("Referer", referer)
                } else if (origin != null) {
                    header("Referer", "$origin/")
                }
                extraHeaders.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) header(k, v)
                }
            }
            .get()
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { resp ->
                val code = resp.code
                val cfMit = resp.header("cf-mitigated")
                val body = resp.body?.string().orEmpty()
                val final = resp.request.url.toString()
                val chl = cfMit.equals("challenge", ignoreCase = true) ||
                    WatchBuddyWebBridge.isCloudflareChallengeBody(body)
                DirectFetchResult(code, body, chl, final)
            }
        }.getOrElse {
            DirectFetchResult(0, "", false, cleanUrl)
        }
    }

    suspend fun postForm(
        url: String,
        formFields: Map<String, String>,
        referer: String? = null,
        accept: String = "application/json, text/javascript, */*; q=0.01",
        extraHeaders: Map<String, String> = emptyMap()
    ): DirectFetchResult = withContext(Dispatchers.IO) {
        val cleanUrl = sanitizeHttpUrl(url) ?: return@withContext DirectFetchResult(0, "")
        val origin = extractOrigin(cleanUrl)
        val body = FormBody.Builder().apply {
            formFields.forEach { (k, v) -> add(k, v) }
        }.build()
        val request = Request.Builder()
            .url(cleanUrl)
            .header("User-Agent", WatchBuddyClient.ANDROID_CHROME_UA)
            .header("Accept", accept)
            .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
            .apply {
                if (!referer.isNullOrBlank()) {
                    header("Referer", referer)
                } else if (origin != null) {
                    header("Referer", "$origin/")
                }
                if (origin != null) {
                    header("Origin", origin)
                }
                extraHeaders.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) header(k, v)
                }
            }
            .post(body)
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { resp ->
                val code = resp.code
                val cfMit = resp.header("cf-mitigated")
                val respBody = resp.body?.string().orEmpty()
                val final = resp.request.url.toString()
                val chl = cfMit.equals("challenge", ignoreCase = true) ||
                    WatchBuddyWebBridge.isCloudflareChallengeBody(respBody)
                DirectFetchResult(code, respBody, chl, final)
            }
        }.getOrElse {
            DirectFetchResult(0, "", false, cleanUrl)
        }
    }

    val hasWebContext: Boolean get() = appContext != null
    val androidContext: Context? get() = appContext

    /**
     * Runs a search directly inside an offscreen Chromium WebView loaded on [baseUrl] so it
     * inherits live mirror redirects, real cookies, and same-origin JS session state.
     * Returns raw JSON/HTML from the site's actual search endpoint or live search dropdown.
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun searchOnSiteViaWebView(baseUrl: String, query: String): DirectFetchResult =
        webMutex.withLock {
            withContext(Dispatchers.Main) {
                val ctx = appContext ?: return@withContext DirectFetchResult(0, "")
                val cleanBase = sanitizeHttpUrl(baseUrl) ?: return@withContext DirectFetchResult(0, "")
                val cm = runCatching { CookieManager.getInstance() }.getOrNull()
                cm?.setAcceptCookie(true)
                val loaded = CompletableDeferred<Unit>()
                var wv: WebView? = null
                try {
                    wv = WebView(ctx).apply {
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            blockNetworkImage = true
                            mediaPlaybackRequiresUserGesture = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        }
                        cm?.setAcceptThirdPartyCookies(this, true)
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!loaded.isCompleted) loaded.complete(Unit)
                            }

                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val scheme = request?.url?.scheme?.lowercase().orEmpty()
                                return scheme != "http" && scheme != "https"
                            }

                            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                handler?.cancel()
                                if (!loaded.isCompleted) loaded.complete(Unit)
                            }
                        }
                        loadUrl("${cleanBase.trimEnd('/')}/")
                    }

                    withTimeoutOrNull(8_500L) { loaded.await() }

                    // Wait briefly for any quick JS check/redirect to settle
                    var finalOrigin = cleanBase.trimEnd('/')
                    var isChl = false
                    val waitStart = System.currentTimeMillis()
                    while (System.currentTimeMillis() - waitStart < 9_000L) {
                        val title = unquoteJs(evalJs(wv, "document.title || ''")).lowercase(Locale.ROOT)
                        val bodyLen = unquoteJs(evalJs(wv, "String((document.body && document.body.innerHTML ? document.body.innerHTML.length : 0))"))
                            .toIntOrNull() ?: 0
                        val href = unquoteJs(evalJs(wv, "location.href || ''"))
                        extractOrigin(href)?.let { finalOrigin = it }
                        val rawHtml = unquoteJs(evalJs(wv, "document.documentElement ? document.documentElement.outerHTML : ''"))
                        isChl = title.contains("just a moment") ||
                            title.contains("attention required") ||
                            title.contains("bir dakika") ||
                            WatchBuddyWebBridge.isCloudflareChallengeBody(rawHtml)
                        if (!isChl && bodyLen > 300) break
                        delay(550L)
                    }

                    if (isChl) {
                        runCatching { cm?.flush() }
                        return@withContext DirectFetchResult(403, "", true, finalOrigin)
                    }

                    val encodedQ = org.json.JSONObject.quote(query)
                    // 1. Run same-origin async search probes using discovered search <form> + known endpoints
                    val triggerJs = """
                        (function() {
                            window.__senkronSearchDone = false;
                            window.__senkronSearchBody = '';
                            window.__senkronSearchStatus = 0;
                            window.__senkronSearchUrl = location.origin;
                            (async function() {
                                var q = $encodedQ;
                                var enc = encodeURIComponent(q);
                                var candidates = [];
                                try {
                                    var forms = document.querySelectorAll('form');
                                    for (var i = 0; i < forms.length; i++) {
                                        var f = forms[i];
                                        var inp = f.querySelector('input[type="search"], input[name="q"], input[name="query"], input[name="s"], input[name="search"], input[placeholder*="ara" i], input[placeholder*="film" i]');
                                        if (inp) {
                                            var act = f.getAttribute('action') || '/search/';
                                            var mth = (f.getAttribute('method') || 'GET').toUpperCase();
                                            var nm = inp.getAttribute('name') || 'q';
                                            candidates.push({ url: act, method: mth, param: nm });
                                        }
                                    }
                                } catch (e) {}
                                candidates.push({ url: '/search/', method: 'POST', param: 'query' });
                                candidates.push({ url: '/search', method: 'GET', param: 'q' });
                                candidates.push({ url: '/search/', method: 'GET', param: 'q' });
                                candidates.push({ url: '/arama/' + enc + '/', method: 'GET', param: '' });
                                candidates.push({ url: '/', method: 'GET', param: 's' });

                                function looksUseful(text) {
                                    if (!text || text.length < 40) return false;
                                    var low = text.toLowerCase();
                                    if (low.indexOf('just a moment') >= 0 || low.indexOf('cf-challenge') >= 0) return false;
                                    var trimmed = text.trim();
                                    if (trimmed.startsWith('{') || trimmed.startsWith('[')) {
                                        return trimmed.indexOf('"title"') >= 0 || trimmed.indexOf('"slug"') >= 0 ||
                                            trimmed.indexOf('"results"') >= 0 || trimmed.indexOf('"result"') >= 0 ||
                                            trimmed.indexOf('"html"') >= 0;
                                    }
                                    return low.indexOf('<a ') >= 0 && low.indexOf('<img') >= 0;
                                }

                                for (var j = 0; j < candidates.length; j++) {
                                    var c = candidates[j];
                                    try {
                                        var full = new URL(c.url, location.origin);
                                        var opts = { credentials: 'include', headers: { 'X-Requested-With': 'XMLHttpRequest' } };
                                        if (c.method === 'POST') {
                                            opts.method = 'POST';
                                            opts.headers['Content-Type'] = 'application/x-www-form-urlencoded; charset=UTF-8';
                                            opts.body = encodeURIComponent(c.param || 'query') + '=' + enc;
                                        } else {
                                            opts.method = 'GET';
                                            if (c.param) full.searchParams.set(c.param, q);
                                        }
                                        var resp = await fetch(full.toString(), opts);
                                        window.__senkronSearchStatus = resp.status;
                                        if (resp.ok) {
                                            var txt = await resp.text();
                                            if (looksUseful(txt)) {
                                                window.__senkronSearchBody = txt;
                                                window.__senkronSearchUrl = resp.url || full.toString();
                                                window.__senkronSearchDone = true;
                                                return;
                                            }
                                        }
                                    } catch (e) {}
                                }

                                // 2. Fallback: drive the real search <input> and inspect live autocomplete results
                                try {
                                    var box = document.querySelector('input[type="search"], input[name="q"], input[name="query"], input[name="s"], input[placeholder*="ara" i], input[placeholder*="film" i]');
                                    if (box) {
                                        box.focus();
                                        box.value = q;
                                        box.dispatchEvent(new Event('input', { bubbles: true }));
                                        box.dispatchEvent(new Event('keyup', { bubbles: true }));
                                        box.dispatchEvent(new Event('change', { bubbles: true }));
                                        await new Promise(function(r) { setTimeout(r, 1500); });
                                        var container = document.querySelector('.search-results, .live-search, .autocomplete, .ajax-search, .search-dropdown, [class*="search-result" i], [id*="search-result" i]');
                                        if (container && container.innerHTML && container.innerHTML.indexOf('<a') >= 0) {
                                            window.__senkronSearchBody = container.innerHTML;
                                            window.__senkronSearchStatus = 200;
                                            window.__senkronSearchDone = true;
                                            return;
                                        }
                                        // Check form submit fallback by returning full DOM of updated page
                                        var linksHtml = '';
                                        var parentForm = box.closest('form') || box.parentElement;
                                        if (parentForm && parentForm.parentElement) {
                                            var nearby = parentForm.parentElement.innerHTML || '';
                                            if (nearby.indexOf('<a') >= 0 && nearby.indexOf('<img') >= 0) {
                                                linksHtml = nearby;
                                            }
                                        }
                                        if (linksHtml) {
                                            window.__senkronSearchBody = linksHtml;
                                            window.__senkronSearchStatus = 200;
                                        }
                                    }
                                } catch (e) {}
                                window.__senkronSearchDone = true;
                            })();
                            return 'STARTED';
                        })();
                    """.trimIndent()
                    evalJs(wv, triggerJs)

                    val pollStart = System.currentTimeMillis()
                    while (System.currentTimeMillis() - pollStart < 10_000L) {
                        val done = unquoteJs(evalJs(wv, "String(window.__senkronSearchDone)"))
                        if (done == "true") break
                        delay(350L)
                    }

                    val body = unquoteJs(evalJs(wv, "window.__senkronSearchBody || ''"))
                    val status = unquoteJs(evalJs(wv, "String(window.__senkronSearchStatus || 0)")).toIntOrNull() ?: 0
                    val resUrl = unquoteJs(evalJs(wv, "window.__senkronSearchUrl || location.origin")).ifBlank { finalOrigin }
                    val chlBody = WatchBuddyWebBridge.isCloudflareChallengeBody(body)
                    runCatching { cm?.flush() }
                    DirectFetchResult(
                        statusCode = when {
                            body.isNotBlank() && !chlBody -> 200
                            chlBody -> 403
                            status > 0 -> status
                            else -> 0
                        },
                        html = if (chlBody) "" else body,
                        isChallenge = chlBody,
                        finalUrl = resUrl
                    )
                } catch (_: Throwable) {
                    DirectFetchResult(0, "", false, cleanBase)
                } finally {
                    runCatching { wv?.destroy() }
                }
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun fetchHtmlViaOffscreenWebView(targetUrl: String): DirectFetchResult =
        webMutex.withLock {
            withContext(Dispatchers.Main) {
                val ctx = appContext ?: return@withContext DirectFetchResult(0, "")
                val allowedHost = runCatching { Uri.parse(targetUrl).host?.lowercase() }.getOrNull().orEmpty()
                val cm = runCatching { CookieManager.getInstance() }.getOrNull()
                cm?.setAcceptCookie(true)
                val loaded = CompletableDeferred<Unit>()
                var wv: WebView? = null
                try {
                    wv = WebView(ctx).apply {
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            blockNetworkImage = true
                            mediaPlaybackRequiresUserGesture = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        }
                        cm?.setAcceptThirdPartyCookies(this, true)
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!loaded.isCompleted) loaded.complete(Unit)
                            }

                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val scheme = request?.url?.scheme?.lowercase().orEmpty()
                                // Allow http/https redirects (Turkish sites rotate mirror domains frequently); block non-web schemes
                                return scheme != "http" && scheme != "https"
                            }

                            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                handler?.cancel()
                                if (!loaded.isCompleted) loaded.complete(Unit)
                            }
                        }
                        loadUrl(targetUrl)
                    }

                    withTimeoutOrNull(8_000L) { loaded.await() }

                    val start = System.currentTimeMillis()
                    var lastHtml = ""
                    var stillChallenge = false
                    var finalUrl = targetUrl
                    var settledPolls = 0
                    while (System.currentTimeMillis() - start < 11_000L) {
                        val rawTitle = evalJs(wv, "document.title || ''")
                        val title = unquoteJs(rawTitle).lowercase(Locale.ROOT)
                        val hasContentRaw = evalJs(
                            wv,
                            "(function(){return String((document.querySelectorAll('a img, article, .film, .movie, .card, video source, iframe').length));})()"
                        )
                        val contentCount = unquoteJs(hasContentRaw).toIntOrNull() ?: 0
                        val rawHtml = evalJs(wv, "document.documentElement ? document.documentElement.outerHTML : ''")
                        val html = unquoteJs(rawHtml)
                        finalUrl = unquoteJs(evalJs(wv, "location.href || ''")).ifBlank { targetUrl }
                        val isChl = title.contains("just a moment") ||
                            title.contains("attention required") ||
                            title.contains("bir dakika") ||
                            WatchBuddyWebBridge.isCloudflareChallengeBody(html)

                        lastHtml = html
                        stillChallenge = isChl
                        if (!isChl && html.length > 400) {
                            if (contentCount > 0) {
                                runCatching { cm?.flush() }
                                return@withContext DirectFetchResult(200, html, false, finalUrl)
                            }
                            settledPolls++
                            // Give SPAs/JS hydration up to ~3 seconds after page finish before settling
                            if (settledPolls >= 5) {
                                runCatching { cm?.flush() }
                                return@withContext DirectFetchResult(200, html, false, finalUrl)
                            }
                        }
                        delay(550L)
                    }
                    runCatching { cm?.flush() }
                    DirectFetchResult(if (stillChallenge) 403 else 200, lastHtml, stillChallenge, finalUrl)
                } catch (_: Throwable) {
                    DirectFetchResult(0, "", false, targetUrl)
                } finally {
                    runCatching { wv?.destroy() }
                }
            }
        }

    private suspend fun evalJs(wv: WebView, script: String): String {
        val d = CompletableDeferred<String>()
        wv.evaluateJavascript(script) { res -> d.complete(res.orEmpty()) }
        return withTimeoutOrNull(3_500L) { d.await() }.orEmpty()
    }

    private fun unquoteJs(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return ""
        return runCatching {
            if (trimmed.startsWith("\"")) JSONTokener(trimmed).nextValue()?.toString().orEmpty()
            else trimmed
        }.getOrDefault("")
    }

    companion object {
        private val SKIP_PATH_HINTS = listOf(
            "/login", "/signin", "/register", "/uye", "/giris", "/kayit",
            "/iletisim", "/contact", "/hakkimizda", "/about", "/gizlilik", "/privacy",
            "/kvkk", "/cerez", "/cookie", "/terms", "/dmca", "/rss", "/feed",
            "/facebook", "/twitter", "/instagram", "/youtube", "/telegram"
        )

        private val TITLE_SKIP_EXACT = setOf(
            "anasayfa", "ana sayfa", "home", "giriş", "giris", "iletişim", "iletisim",
            "hakkımızda", "hakkimizda", "oynat", "izle", "devam", "tümü", "tumu",
            "next", "prev", "önceki", "onceki", "sonraki"
        )

        fun buildSearchUrl(pluginMainUrl: String?, categoryBaseUrl: String?, query: String): String? {
            val base = (pluginMainUrl ?: categoryBaseUrl)?.let(::extractOrigin) ?: return null
            val q = URLEncoder.encode(query.trim(), "UTF-8")
            val host = runCatching { Uri.parse(base).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
            return when {
                host.contains("filmmirasim.ktb.gov.tr") -> "$base/tr/search?q=$q"
                host.contains("hdfilmcehennemi") -> "$base/arama/$q/"
                else -> "$base/?s=$q"
            }
        }

        fun buildPagedUrl(rawUrl: String, page: Int): String {
            val clean = sanitizeHttpUrl(rawUrl) ?: return rawUrl
            if (page <= 1) return clean
            val host = runCatching { Uri.parse(clean).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
            return when {
                host.contains("filmmirasim.ktb.gov.tr") -> {
                    val sep = if (clean.contains("?")) "&" else "?"
                    "$clean${sep}page=$page"
                }
                clean.endsWith("/") -> "${clean}page/$page/"
                else -> "$clean/page/$page/"
            }
        }

        fun parseCatalogItems(html: String, baseUrl: String, pluginName: String): List<WatchBuddyMediaItem> {
            if (html.isBlank()) return emptyList()
            val origin = extractOrigin(baseUrl) ?: return emptyList()
            val host = runCatching { Uri.parse(origin).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()

            // First try dedicated clean parser for filmmirasim.ktb.gov.tr
            if (host.contains("filmmirasim.ktb.gov.tr")) {
                val fmItems = parseFilmMirasimCards(html, origin, pluginName)
                if (fmItems.isNotEmpty()) return fmItems
            }

            // Generic card parser: <a href="...">...<img ... src/data-src="...">...</a>
            val items = linkedMapOf<String, WatchBuddyMediaItem>()
            val anchorRegex = Regex("<a\\b[^>]*href=[\"']([^\"'#][^\"']*)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val imgRegex = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
            val attrSrcRegex = Regex("(?:data-lazy-src|data-src|data-original|data-image|src)=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            val srcsetRegex = Regex("srcset=[\"']([^\"',\\s]+)", RegexOption.IGNORE_CASE)
            val bgRegex = Regex("background(?:-image)?\\s*:[^;\"']*url\\([\"']?([^\"')]+)[\"']?\\)", RegexOption.IGNORE_CASE)
            val attrAltRegex = Regex("(?:alt|title)=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            val headingRegex = Regex("<(?:h[1-6]|span|div)\\b[^>]*class=[\"'][^\"']*(?:title|name|caption|baslik|tt)[^\"']*[\"'][^>]*>(.*?)</(?:h[1-6]|span|div)>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

            for (m in anchorRegex.findAll(html)) {
                val rawHref = decodeHtmlEntities(m.groupValues[1].trim())
                val inner = m.groupValues[2]
                val imgTag = imgRegex.find(inner)?.value
                val bgMatch = if (imgTag == null) bgRegex.find(inner)?.groupValues?.get(1)?.trim() else null
                if (imgTag == null && bgMatch.isNullOrBlank()) continue

                val fullUrl = resolveUrl(rawHref, origin) ?: continue
                val linkHost = runCatching { Uri.parse(fullUrl).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
                if (linkHost != host) continue
                val lowerUrl = fullUrl.lowercase(Locale.ROOT)
                if (SKIP_PATH_HINTS.any { lowerUrl.contains(it) }) continue
                if (fullUrl.trimEnd('/') == origin.trimEnd('/')) continue

                val rawPoster = imgTag?.let { tag ->
                    attrSrcRegex.find(tag)?.groupValues?.get(1)?.trim()
                        ?.takeUnless { it.startsWith("data:image", ignoreCase = true) || it.contains("blank.", true) || it.contains("loading.", true) }
                        ?: srcsetRegex.find(tag)?.groupValues?.get(1)?.trim()
                } ?: bgMatch
                val poster = rawPoster?.takeUnless { it.startsWith("data:image", ignoreCase = true) }
                    ?.let { resolveUrl(decodeHtmlEntities(it), origin) }

                val title = headingRegex.find(inner)?.groupValues?.get(1)?.let(::stripTags)?.takeIf { it.length >= 2 }
                    ?: imgTag?.let { attrAltRegex.find(it)?.groupValues?.get(1) }?.let(::decodeHtmlEntities)?.trim()?.takeIf { it.length >= 2 }
                    ?: stripTags(inner).takeIf { it.length in 2..120 }
                    ?: continue

                val cleanTitle = title.replace(Regex("\\s+"), " ").trim()
                if (cleanTitle.lowercase(Locale.ROOT) in TITLE_SKIP_EXACT) continue
                if (cleanTitle.length > 140) continue

                if (!items.containsKey(fullUrl)) {
                    items[fullUrl] = WatchBuddyMediaItem(
                        title = cleanTitle,
                        url = fullUrl,
                        poster = poster,
                        pluginName = pluginName
                    )
                }
                if (items.size >= 40) break
            }
            return items.values.toList()
        }

        private fun parseFilmMirasimCards(html: String, origin: String, pluginName: String): List<WatchBuddyMediaItem> {
            val items = linkedMapOf<String, WatchBuddyMediaItem>()
            val anchorRegex = Regex("<a\\b[^>]*href=[\"']([^\"']*/(?:tr|en)/film/[^\"']*)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val imgSrcRegex = Regex("(?:data-src|src)=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            val bgRegex = Regex("url\\([\"']?([^\"')]+)[\"']?\\)", RegexOption.IGNORE_CASE)
            val altRegex = Regex("alt=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            val titleTagRegex = Regex("<h[2-6][^>]*>(.*?)</h[2-6]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

            for (m in anchorRegex.findAll(html)) {
                val rawHref = decodeHtmlEntities(m.groupValues[1].trim())
                val inner = m.groupValues[2]
                val fullUrl = resolveUrl(rawHref, origin) ?: continue

                val rawPoster = imgSrcRegex.find(inner)?.groupValues?.get(1)
                    ?: bgRegex.find(inner)?.groupValues?.get(1)
                val poster = rawPoster?.takeUnless { it.startsWith("data:image", ignoreCase = true) }
                    ?.let { resolveUrl(decodeHtmlEntities(it.trim()), origin) }

                val rawTitle = titleTagRegex.find(inner)?.groupValues?.get(1)?.let(::stripTags)?.takeIf { it.length >= 2 }
                    ?: altRegex.find(inner)?.groupValues?.get(1)?.let(::decodeHtmlEntities)?.trim()?.takeIf { it.length >= 2 }
                    ?: stripTags(inner).replace(Regex("(?i)\\bOYNAT\\b"), "").trim().takeIf { it.length >= 2 }
                    ?: fullUrl.trimEnd('/').substringAfterLast('/').replace("-", " ")

                val cleanTitle = rawTitle.replace(Regex("\\s+"), " ").trim()
                if (cleanTitle.lowercase(Locale.ROOT) in TITLE_SKIP_EXACT) continue

                val existing = items[fullUrl]
                if (existing == null || (existing.poster.isNullOrBlank() && !poster.isNullOrBlank())) {
                    items[fullUrl] = WatchBuddyMediaItem(
                        title = cleanTitle,
                        url = fullUrl,
                        poster = poster ?: existing?.poster,
                        pluginName = pluginName
                    )
                }
            }
            return items.values.toList()
        }

        fun parseDetail(html: String, pageUrl: String): WatchBuddyContentDetail {
            val origin = extractOrigin(pageUrl).orEmpty()
            val title = findMeta(html, "og:title")
                ?: Regex("<h1[^>]*>(.*?)</h1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(html)?.groupValues?.get(1)?.let(::stripTags)
                ?: Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(html)?.groupValues?.get(1)?.let(::stripTags)?.substringBefore("|")?.substringBefore("-")
                ?: "İçerik"
            val poster = findMeta(html, "og:image")?.let { resolveUrl(it, origin) }
            val description = findMeta(html, "og:description")
                ?: findMeta(html, "description")
            val year = Regex("\\b(189\\d|19\\d\\d|20\\d\\d)\\b").find(title + " " + description.orEmpty())?.groupValues?.get(1)

            val episodes = mutableListOf<WatchBuddyEpisode>()
            val epRegex = Regex("<a\\b[^>]*href=[\"']([^\"']+)[\"'][^>]*>([^<]*(?:\\d+\\.?\\s*Sezon|\\d+\\.?\\s*B[öo]l[üu]m|S\\d+E\\d+)[^<]*)</a>", RegexOption.IGNORE_CASE)
            val seenEpUrls = hashSetOf<String>()
            var idx = 1
            for (em in epRegex.findAll(html)) {
                val epUrl = resolveUrl(decodeHtmlEntities(em.groupValues[1].trim()), origin) ?: continue
                if (!seenEpUrls.add(epUrl)) continue
                val epLabel = decodeHtmlEntities(em.groupValues[2]).replace(Regex("\\s+"), " ").trim()
                val sNum = Regex("(\\d+)\\.?\\s*Sezon|S(\\d+)E", RegexOption.IGNORE_CASE).find(epLabel)
                    ?.let { (it.groupValues[1].ifEmpty { it.groupValues[2] }).toIntOrNull() } ?: 1
                val eNum = Regex("(\\d+)\\.?\\s*B[öo]l[üu]m|S\\d+E(\\d+)", RegexOption.IGNORE_CASE).find(epLabel)
                    ?.let { (it.groupValues[1].ifEmpty { it.groupValues[2] }).toIntOrNull() } ?: idx
                episodes.add(WatchBuddyEpisode(season = sNum, episode = eNum, title = epLabel, url = epUrl))
                idx++
            }

            return WatchBuddyContentDetail(
                title = title.trim(),
                url = pageUrl,
                poster = poster,
                cover = poster,
                description = description?.trim()?.takeIf { it.isNotBlank() },
                year = year,
                rating = null,
                duration = null,
                tags = emptyList(),
                actors = null,
                episodes = episodes.sortedWith(compareBy({ it.season }, { it.episode }))
            )
        }

        fun parseVideoLinks(html: String, pageUrl: String): List<WatchBuddyVideoLink> {
            val origin = extractOrigin(pageUrl).orEmpty()
            val found = linkedMapOf<String, WatchBuddyVideoLink>()
            val ua = WatchBuddyClient.ANDROID_CHROME_UA

            // Direct m3u8 / HLS / mp4 URLs inside <source>, <video>, or JS player configs
            val normalizedHtml = html.replace("\\/", "/")
            val streamRegex = Regex(
                """(?:https?:)?//[^"'\s<>()]+?(?:\.(?:m3u8|m3u|mp4|webm)|master\.txt|/hls/[^"'\s<>()]*|/manifests/[^"'\s<>()]*)(?:\?[^"'\s<>()]*)?|/[^"'\s<>()]+?(?:\.(?:m3u8|m3u|mp4|webm)|master\.txt)(?:\?[^"'\s<>()]*)?""",
                RegexOption.IGNORE_CASE
            )
            val skipHints = listOf(
                "preview", "trailer", "sample", "teaser", "promo", "banner",
                "doubleclick", "googlesyndication", "ads.", "/ads/", "adserver",
                "logo.", "favicon", "intro."
            )
            val rawUrls = mutableListOf<String>()
            for (m in streamRegex.findAll(normalizedHtml)) {
                val raw = decodeHtmlEntities(m.value.trim())
                val resolved = resolveUrl(raw, origin) ?: continue
                val lower = resolved.lowercase(Locale.ROOT)
                if (skipHints.any { lower.contains(it) }) continue
                // Skip tiny static theme/background webm loops
                if (lower.contains(".webm") && (lower.contains("/assets/") || lower.contains("/theme/") || lower.contains("/static/"))) continue
                rawUrls.add(resolved)
                if (rawUrls.size >= 24) break
            }

            // Sort HLS (.m3u8 / master.txt / /hls/) first, then .mp4, then .webm
            val sortedUrls = rawUrls.distinct().sortedBy { u ->
                val l = u.lowercase(Locale.ROOT)
                when {
                    l.contains(".m3u8") || l.contains(".m3u") || l.contains("master.txt") || l.contains("/hls/") || l.contains("/manifests/") -> 0
                    l.contains(".mp4") -> 1
                    else -> 2
                }
            }

            var hlsCount = 0
            var mp4Count = 0
            var otherCount = 0
            for (resolved in sortedUrls) {
                val lower = resolved.lowercase(Locale.ROOT)
                val label = when {
                    lower.contains(".m3u8") || lower.contains(".m3u") || lower.contains("master.txt") || lower.contains("/hls/") || lower.contains("/manifests/") -> {
                        hlsCount += 1
                        "HLS Akış $hlsCount"
                    }
                    lower.contains(".mp4") -> {
                        mp4Count += 1
                        "MP4 Akış $mp4Count"
                    }
                    else -> {
                        otherCount += 1
                        "Video Akış $otherCount"
                    }
                }
                found[resolved] = WatchBuddyVideoLink(
                    name = label,
                    url = resolved,
                    referer = pageUrl,
                    userAgent = ua
                )
                if (found.size >= 8) break
            }
            return found.values.toList()
        }

        private fun findMeta(html: String, propertyName: String): String? {
            val escaped = Regex.escape(propertyName)
            val r1 = Regex("<meta\\b[^>]*(?:property|name)=[\"']$escaped[\"'][^>]*content=[\"']([^\"']+)[\"'][^>]*>", RegexOption.IGNORE_CASE)
            val r2 = Regex("<meta\\b[^>]*content=[\"']([^\"']+)[\"'][^>]*(?:property|name)=[\"']$escaped[\"'][^>]*>", RegexOption.IGNORE_CASE)
            return (r1.find(html) ?: r2.find(html))?.groupValues?.get(1)?.let(::decodeHtmlEntities)?.trim()?.takeIf { it.isNotEmpty() }
        }

        internal fun stripTags(raw: String): String =
            decodeHtmlEntities(raw.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()

        internal fun decodeHtmlEntities(raw: String): String {
            if (!raw.contains('&')) return raw
            var out = raw
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
            // Decode named Turkish, Latin-1, and common typography entities
            out = NAMED_ENTITY_REGEX.replace(out) { m ->
                NAMED_HTML_ENTITIES[m.groupValues[1]] ?: m.value
            }
            // Decode numeric decimal entities (e.g. &#214; -> Ö)
            out = DECIMAL_ENTITY_REGEX.replace(out) { m ->
                val code = m.groupValues[1].toIntOrNull()
                if (code != null && code in 1..0x10FFFF) {
                    runCatching { String(Character.toChars(code)) }.getOrDefault(m.value)
                } else {
                    m.value
                }
            }
            // Decode numeric hex entities (e.g. &#xD6; -> Ö)
            out = HEX_ENTITY_REGEX.replace(out) { m ->
                val code = m.groupValues[1].toIntOrNull(16)
                if (code != null && code in 1..0x10FFFF) {
                    runCatching { String(Character.toChars(code)) }.getOrDefault(m.value)
                } else {
                    m.value
                }
            }
            return out
        }

        private val NAMED_ENTITY_REGEX = Regex("""&([A-Za-z]{2,10});""")
        private val DECIMAL_ENTITY_REGEX = Regex("""&#(\d{1,7});""")
        private val HEX_ENTITY_REGEX = Regex("""&#[xX]([0-9A-Fa-f]{1,6});""")

        private val NAMED_HTML_ENTITIES = mapOf(
            "Ouml" to "Ö", "ouml" to "ö",
            "Uuml" to "Ü", "uuml" to "ü",
            "Ccedil" to "Ç", "ccedil" to "ç",
            "Iuml" to "Ï", "iuml" to "ï",
            "Euml" to "Ë", "euml" to "ë",
            "Auml" to "Ä", "auml" to "ä",
            "Yuml" to "Ÿ", "yuml" to "ÿ",
            "Scaron" to "Š", "scaron" to "š",
            "Gbreve" to "Ğ", "gbreve" to "ğ",
            "Idot" to "İ", "inodot" to "ı",
            "Scedil" to "Ş", "scedil" to "ş",
            "Aacute" to "Á", "aacute" to "á",
            "Eacute" to "É", "eacute" to "é",
            "Iacute" to "Í", "iacute" to "í",
            "Oacute" to "Ó", "oacute" to "ó",
            "Uacute" to "Ú", "uacute" to "ú",
            "Yacute" to "Ý", "yacute" to "ý",
            "Agrave" to "À", "agrave" to "à",
            "Egrave" to "È", "egrave" to "è",
            "Igrave" to "Ì", "igrave" to "ì",
            "Ograve" to "Ò", "ograve" to "ò",
            "Ugrave" to "Ù", "ugrave" to "ù",
            "Acirc" to "Â", "acirc" to "â",
            "Ecirc" to "Ê", "ecirc" to "ê",
            "Icirc" to "Î", "icirc" to "î",
            "Ocirc" to "Ô", "ocirc" to "ô",
            "Ucirc" to "Û", "ucirc" to "û",
            "Atilde" to "Ã", "atilde" to "ã",
            "Otilde" to "Õ", "otilde" to "õ",
            "Ntilde" to "Ñ", "ntilde" to "ñ",
            "szlig" to "ß",
            "rsquo" to "’", "lsquo" to "‘",
            "rdquo" to "”", "ldquo" to "“",
            "hellip" to "…",
            "ndash" to "–", "mdash" to "—",
            "copy" to "©", "reg" to "®", "trade" to "™",
            "middot" to "·", "bull" to "•", "times" to "×",
            "laquo" to "«", "raquo" to "»"
        )

        fun sanitizeHttpUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
            val scheme = parsed.scheme?.lowercase(Locale.ROOT)
            return if ((scheme == "http" || scheme == "https") && !parsed.host.isNullOrBlank()) trimmed else null
        }

        fun resolveUrl(raw: String, origin: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("javascript:", true) || trimmed.startsWith("mailto:", true)) {
                return null
            }
            return when {
                trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
                trimmed.startsWith("//") -> "https:$trimmed"
                trimmed.startsWith("/") -> "${origin.trimEnd('/')}$trimmed"
                origin.isNotBlank() -> "${origin.trimEnd('/')}/${trimmed.trimStart('/')}"
                else -> null
            }
        }

        fun extractOrigin(url: String): String? {
            val u = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return null
            val scheme = u.scheme?.lowercase(Locale.ROOT) ?: return null
            val host = u.host ?: return null
            if (scheme != "http" && scheme != "https") return null
            return "$scheme://$host"
        }
    }
}
