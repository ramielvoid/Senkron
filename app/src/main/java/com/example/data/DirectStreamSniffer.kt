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
            lower.contains("/hls/") ||
            lower.contains("/manifests/") ||
            lower.contains("playlist.m3u8")
    }

    fun looksLikePlayableStream(rawUrl: String): Boolean {
        val lower = rawUrl.trim().lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (SKIP_URL_HINTS.any { lower.contains(it) }) return false
        val path = lower.substringBefore("?").substringBefore("#")
        return path.endsWith(".m3u8") ||
            path.endsWith(".mp4") ||
            path.endsWith(".m3u") ||
            lower.contains(".m3u8?") ||
            lower.contains(".mp4?") ||
            (lower.contains("/hls/") && (lower.contains("master") || lower.contains("playlist") || lower.contains("index") || lower.contains("chunklist"))) ||
            lower.contains("master.txt") ||
            lower.contains("/manifests/")
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun sniffStreamUrls(
        context: Context,
        targetUrl: String,
        referer: String? = null,
        timeoutMs: Long = 11_000L
    ): List<WatchBuddyVideoLink> = mutex.withLock {
        withContext(Dispatchers.Main) {
            val captured = linkedMapOf<String, WatchBuddyVideoLink>()
            val firstHlsHit = CompletableDeferred<Unit>()
            val pageFinished = CompletableDeferred<Unit>()
            val cm = runCatching { CookieManager.getInstance() }.getOrNull()
            cm?.setAcceptCookie(true)
            var wv: WebView? = null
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
                    val ua = settings.userAgentString?.takeIf { it.isNotBlank() }
                        ?: WatchBuddyClient.ANDROID_CHROME_UA
                    cm?.setAcceptThirdPartyCookies(this, true)
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!pageFinished.isCompleted) pageFinished.complete(Unit)
                            // Gently trigger lazy player start buttons (rapidrame/closeload/plyr/video.js)
                            view?.evaluateJavascript(
                                """
                                (function(){
                                    try {
                                        var selectors = [
                                            '.vjs-big-play-button', '.plyr__control--overlaid', '.jw-icon-display',
                                            '.play-btn', '.btn-play', '.play-button', '[data-play]',
                                            '.video-play', '#play', 'button[aria-label*="play" i]'
                                        ];
                                        for (var i = 0; i < selectors.length; i++) {
                                            var el = document.querySelector(selectors[i]);
                                            if (el) { el.click(); break; }
                                        }
                                        var v = document.querySelector('video');
                                        if (v && typeof v.play === 'function') { v.muted = true; v.play().catch(function(){}); }
                                    } catch(e) {}
                                })();
                                """.trimIndent(),
                                null
                            )
                        }

                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val reqUrl = request?.url?.toString().orEmpty()
                            if (looksLikePlayableStream(reqUrl) && !captured.containsKey(reqUrl)) {
                                val headers = request?.requestHeaders.orEmpty()
                                val reqReferer = headers.entries
                                    .firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
                                    ?.takeIf { it.isNotBlank() }
                                    ?: referer
                                    ?: targetUrl
                                val reqOrigin = headers.entries
                                    .firstOrNull { it.key.equals("Origin", ignoreCase = true) }?.value
                                    ?.takeIf { it.isNotBlank() }
                                    ?: DirectSiteFallback.extractOrigin(reqReferer)
                                val cookie = runCatching {
                                    cm?.getCookie(reqUrl)
                                }.getOrNull().orEmpty()

                                val extras = linkedMapOf<String, String>()
                                if (!reqOrigin.isNullOrBlank()) extras["Origin"] = reqOrigin
                                if (cookie.isNotBlank()) extras["Cookie"] = cookie

                                val isHls = isHlsUrl(reqUrl)
                                val label = if (isHls) "HLS Akış ${captured.size + 1}" else "MP4 Akış ${captured.size + 1}"
                                captured[reqUrl] = WatchBuddyVideoLink(
                                    name = label,
                                    url = reqUrl,
                                    referer = reqReferer,
                                    userAgent = ua,
                                    extraHeaders = extras
                                )
                                if (isHls && !firstHlsHit.isCompleted) {
                                    firstHlsHit.complete(Unit)
                                }
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val scheme = request?.url?.scheme?.lowercase(Locale.ROOT).orEmpty()
                            return scheme != "http" && scheme != "https"
                        }

                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                            handler?.cancel()
                            if (!firstHlsHit.isCompleted) firstHlsHit.complete(Unit)
                        }
                    }

                    val initialHeaders = buildMap {
                        if (!referer.isNullOrBlank()) put("Referer", referer)
                    }
                    loadUrl(targetUrl, initialHeaders)
                }

                withTimeoutOrNull(timeoutMs) { firstHlsHit.await() }
                if (firstHlsHit.isCompleted) {
                    // Brief grace period to catch secondary quality/dub playlists if requested together
                    kotlinx.coroutines.delay(750L)
                }
                runCatching { cm?.flush() }
            } catch (_: Throwable) {
                // Ignore WebView errors and return whatever was captured
            } finally {
                runCatching { wv?.destroy() }
            }
            captured.values.sortedBy { if (isHlsUrl(it.url)) 0 else 1 }
        }
    }
}
