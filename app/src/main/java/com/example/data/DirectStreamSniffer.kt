package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Passively captures playable HLS/MP4 stream URLs and their real request headers
 * when a provider's video player initializes dynamically via JavaScript.
 * Enforces strict SSL cancellation and disables file/content access.
 */
object DirectStreamSniffer {
    private val mutex = Mutex()

    private val SKIP_URL_HINTS = listOf(
        "doubleclick", "googlesyndication", "google-analytics", "googletagmanager",
        "facebook.com", "adservice", "adsystem", "ads.", "/ads/", "banner",
        "preview", "trailer", "sample", "teaser", "logo.", "favicon", "analytics",
        "/assets/", "/static/", "/theme/"
    )

    fun isHlsUrl(rawUrl: String): Boolean {
        val lower = rawUrl.trim().lowercase(Locale.ROOT)
        return lower.contains(".m3u8") ||
            lower.contains(".m3u") ||
            lower.contains("master.txt") ||
            lower.contains("playlist.txt") ||
            lower.contains("/hls/") ||
            lower.contains("/manifests/") ||
            lower.contains("playlist.m3u8")
    }

    fun isMp4Url(rawUrl: String): Boolean {
        val lower = rawUrl.trim().lowercase(Locale.ROOT)
        val path = lower.substringBefore("?").substringBefore("#")
        return path.endsWith(".mp4") ||
            path.endsWith(".m4v") ||
            path.endsWith(".mov") ||
            lower.contains(".mp4?") ||
            lower.contains(".m4v?")
    }

    fun looksLikePlayableStream(rawUrl: String): Boolean {
        val lower = rawUrl.trim().lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (SKIP_URL_HINTS.any { lower.contains(it) }) return false
        val path = lower.substringBefore("?").substringBefore("#")
        return path.endsWith(".m3u8") ||
            path.endsWith(".mp4") ||
            path.endsWith(".m4v") ||
            path.endsWith(".mov") ||
            path.endsWith(".m3u") ||
            lower.contains(".m3u8?") ||
            lower.contains(".mp4?") ||
            lower.contains(".m4v?") ||
            (lower.contains("/hls/") && (lower.contains("master") || lower.contains("playlist") || lower.contains("index") || lower.contains("chunklist"))) ||
            lower.contains("master.txt") ||
            lower.contains("playlist.txt") ||
            lower.contains("/manifests/")
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun sniffStreamUrls(
        context: Context,
        targetUrl: String,
        referer: String? = null,
        timeoutMs: Long = 10_000L
    ): List<WatchBuddyVideoLink> = mutex.withLock {
        withContext(Dispatchers.Main) {
            val captured = linkedMapOf<String, WatchBuddyVideoLink>()
            val firstStreamHit = CompletableDeferred<Unit>()
            val cm = runCatching { CookieManager.getInstance() }.getOrNull()
            cm?.setAcceptCookie(true)
            var wv: WebView? = null
            var ua = WatchBuddyClient.ANDROID_CHROME_UA

            fun recordCandidate(reqUrl: String, reqHeaders: Map<String, String>) {
                val clean = reqUrl.trim()
                if (!looksLikePlayableStream(clean) || captured.containsKey(clean)) return
                val reqReferer = reqHeaders.entries
                    .firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
                    ?.takeIf { it.isNotBlank() }
                    ?: referer
                    ?: targetUrl
                val reqOrigin = reqHeaders.entries
                    .firstOrNull { it.key.equals("Origin", ignoreCase = true) }?.value
                    ?.takeIf { it.isNotBlank() }
                    ?: DirectSiteFallback.extractOrigin(reqReferer)
                val cookie = runCatching { cm?.getCookie(clean) }.getOrNull().orEmpty()

                val extras = linkedMapOf<String, String>()
                if (!reqOrigin.isNullOrBlank()) extras["Origin"] = reqOrigin
                if (cookie.isNotBlank()) extras["Cookie"] = cookie

                val isHls = isHlsUrl(clean)
                val label = if (isHls) "HLS Akış ${captured.size + 1}" else "MP4 Akış ${captured.size + 1}"
                captured[clean] = WatchBuddyVideoLink(
                    name = label,
                    url = clean,
                    referer = reqReferer,
                    userAgent = ua,
                    extraHeaders = extras
                )
                if (!firstStreamHit.isCompleted) {
                    firstStreamHit.complete(Unit)
                }
            }

            try {
                wv = WebView(context.applicationContext).apply {
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = false
                        allowFileAccess = false
                        allowContentAccess = false
                        blockNetworkImage = true
                        mediaPlaybackRequiresUserGesture = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    ua = settings.userAgentString?.takeIf { it.isNotBlank() }
                        ?: WatchBuddyClient.ANDROID_CHROME_UA
                    cm?.setAcceptThirdPartyCookies(this, true)
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val reqUrl = request?.url?.toString().orEmpty()
                            if (reqUrl.isNotEmpty()) {
                                recordCandidate(reqUrl, request?.requestHeaders.orEmpty())
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val scheme = request?.url?.scheme?.lowercase(Locale.ROOT).orEmpty()
                            return scheme != "http" && scheme != "https"
                        }

                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                            handler?.cancel()
                            if (!firstStreamHit.isCompleted) firstStreamHit.complete(Unit)
                        }
                    }

                    val initialHeaders = buildMap {
                        if (!referer.isNullOrBlank()) put("Referer", referer)
                    }
                    loadUrl(targetUrl, initialHeaders)
                }

                // Poll DOM <video>/<source> elements passively alongside network interception
                val startedAt = System.currentTimeMillis()
                while (!firstStreamHit.isCompleted && System.currentTimeMillis() - startedAt < timeoutMs) {
                    val eval = CompletableDeferred<String>()
                    wv.evaluateJavascript(
                        """
                        (function(){
                            var urls = [];
                            try {
                                var vids = document.querySelectorAll('video, video source');
                                for (var i = 0; i < vids.length; i++) {
                                    var s = vids[i].currentSrc || vids[i].src || vids[i].getAttribute('src') || '';
                                    if (s && s.indexOf('http') === 0) urls.push(s);
                                }
                                var metas = document.querySelectorAll('meta[property="og:video"], meta[property="og:video:secure_url"]');
                                for (var j = 0; j < metas.length; j++) {
                                    var c = metas[j].getAttribute('content') || '';
                                    if (c && c.indexOf('http') === 0) urls.push(c);
                                }
                            } catch(e) {}
                            return urls.join('\n');
                        })();
                        """.trimIndent()
                    ) { res -> eval.complete(res.orEmpty()) }
                    val rawUrls = withTimeoutOrNull(1_500L) { eval.await() }.orEmpty()
                        .trim()
                        .removeSurrounding("\"")
                        .replace("\\n", "\n")
                        .replace("\\/", "/")
                    rawUrls.lineSequence().map { it.trim() }.filter { it.startsWith("http") }.forEach { u ->
                        recordCandidate(u, mapOf("Referer" to targetUrl))
                    }
                    if (!firstStreamHit.isCompleted) {
                        kotlinx.coroutines.delay(900L)
                    }
                }

                if (firstStreamHit.isCompleted) {
                    // Brief grace period to capture alternate quality/dub or companion MP4/HLS streams
                    kotlinx.coroutines.delay(1_000L)
                }
                runCatching { cm?.flush() }
            } catch (_: Throwable) {
                // Ignore WebView errors and return whatever was captured
            } finally {
                runCatching { wv?.destroy() }
            }
            captured.values.sortedBy {
                when {
                    isHlsUrl(it.url) -> 0
                    isMp4Url(it.url) -> 1
                    else -> 2
                }
            }
        }
    }
}
