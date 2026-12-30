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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * Result returned by the offscreen Chromium WebView fetch bridge.
 */
data class WebBridgeResponse(
    val statusCode: Int,
    val body: String,
    val isChallenge: Boolean = false,
    val error: String? = null
)

/**
 * OkHttp CookieJar backed by Android's global CookieManager so cf_clearance
 * and session cookies obtained in WebView are automatically shared with
 * OkHttp, Coil, and ExoPlayer. Safe on JVM/Robolectric unit tests.
 */
class WatchBuddyCookieJar : CookieJar {

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        runCatching {
            val manager = CookieManager.getInstance() ?: return
            val urlString = url.toString()
            cookies.forEach { cookie ->
                manager.setCookie(urlString, cookie.toString())
            }
            manager.flush()
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val raw = runCatching {
            CookieManager.getInstance()?.getCookie(url.toString())
        }.getOrNull().orEmpty()
        if (raw.isBlank()) return emptyList()

        return raw.split(";")
            .mapNotNull { part ->
                val trimmed = part.trim()
                if (trimmed.isEmpty()) return@mapNotNull null
                Cookie.parse(url, trimmed)
            }
    }

    companion object {
        fun getCookieHeader(url: String): String? {
            return runCatching {
                CookieManager.getInstance()?.getCookie(url)?.takeIf { it.isNotBlank() }
            }.getOrNull()
        }
    }
}

/**
 * Headless Chromium bridge anchored strictly to the configured WatchBuddy origin.
 * Only invoked when OkHttp encounters HTTP 403 / Cloudflare JS challenges / bot checks.
 * Uses Android's real WebView TLS/HTTP2 stack and shares cookies with CookieManager.
 */
class WatchBuddyWebBridge(
    context: Context,
    baseUrl: String = WatchBuddyStreamResolver.BASE_URL
) {
    private val appContext = context.applicationContext
    private val cleanBase = baseUrl.trim().trimEnd('/')
    private val allowedHost = runCatching { Uri.parse(cleanBase).host?.lowercase() }.getOrNull().orEmpty()

    private val mutex = Mutex()
    private val callbackSeq = AtomicInteger(0)

    private var webView: WebView? = null
    private var baseReady = false

    @Volatile
    var cachedUserAgent: String? = null
        private set

    private val _challengeRequired = MutableStateFlow(false)
    val challengeRequired: StateFlow<Boolean> = _challengeRequired.asStateFlow()

    fun clearChallengeFlag() {
        _challengeRequired.value = false
        baseReady = false
    }

    fun markVerificationComplete() {
        _challengeRequired.value = false
        baseReady = true
        runCatching { CookieManager.getInstance()?.flush() }
    }

    /**
     * Fetches a JSON API URL using Chromium's native fetch() inside the base origin.
     * Automatically solves non-interactive Cloudflare JS challenges when possible.
     */
    suspend fun fetchJson(targetUrl: String, timeoutMs: Long = 25_000L): WebBridgeResponse {
        val targetHost = runCatching { Uri.parse(targetUrl).host?.lowercase() }.getOrNull().orEmpty()
        if (allowedHost.isNotEmpty() && targetHost != allowedHost) {
            return WebBridgeResponse(0, "", error = "İzin verilmeyen alan adı: $targetHost")
        }

        return mutex.withLock {
            withContext(Dispatchers.Main) {
                runCatching {
                    val wv = ensureWebView()
                    if (!baseReady) {
                        val loaded = loadBaseOriginAndWaitForChallenge(wv, maxWaitMs = 14_000L)
                        if (!loaded) {
                            _challengeRequired.value = true
                            return@withContext WebBridgeResponse(
                                statusCode = 403,
                                body = "",
                                isChallenge = true,
                                error = "Cloudflare doğrulaması gerekiyor."
                            )
                        }
                        baseReady = true
                        _challengeRequired.value = false
                    }

                    val resp = executeFetchInPage(wv, targetUrl, timeoutMs = timeoutMs)
                    if (resp.isChallenge || resp.statusCode == 403) {
                        // Retry once after reloading base origin in case cf_clearance expired
                        baseReady = false
                        val reloaded = loadBaseOriginAndWaitForChallenge(wv, maxWaitMs = 14_000L)
                        if (!reloaded) {
                            _challengeRequired.value = true
                            return@withContext resp.copy(isChallenge = true)
                        }
                        baseReady = true
                        val secondResp = executeFetchInPage(wv, targetUrl, timeoutMs = timeoutMs)
                        if (secondResp.isChallenge || secondResp.statusCode == 403) {
                            _challengeRequired.value = true
                        } else {
                            _challengeRequired.value = false
                        }
                        secondResp
                    } else {
                        _challengeRequired.value = false
                        resp
                    }
                }.getOrElse { err ->
                    WebBridgeResponse(0, "", error = err.message ?: "Tarayıcı köprüsü hatası")
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): WebView {
        webView?.let { return it }
        val cm = runCatching { CookieManager.getInstance() }.getOrNull()
        cm?.setAcceptCookie(true)

        val wv = WebView(appContext).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                mediaPlaybackRequiresUserGesture = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            cachedUserAgent = settings.userAgentString
            cm?.setAcceptThirdPartyCookies(this, true)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val reqHost = request?.url?.host?.lowercase().orEmpty()
                    return allowedHost.isNotEmpty() &&
                        reqHost != allowedHost &&
                        !reqHost.endsWith(".cloudflare.com") &&
                        !reqHost.endsWith(".challenges.cloudflare.com")
                }

                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                    // Strictly reject invalid SSL certificates
                    handler?.cancel()
                }
            }
        }
        webView = wv
        return wv
    }

    private suspend fun loadBaseOriginAndWaitForChallenge(wv: WebView, maxWaitMs: Long): Boolean {
        val pageLoaded = CompletableDeferred<Unit>()
        val previousClient = wv.webViewClient
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                if (!pageLoaded.isCompleted) pageLoaded.complete(Unit)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val reqHost = request?.url?.host?.lowercase().orEmpty()
                return allowedHost.isNotEmpty() &&
                    reqHost != allowedHost &&
                    !reqHost.endsWith(".cloudflare.com") &&
                    !reqHost.endsWith(".challenges.cloudflare.com")
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                if (!pageLoaded.isCompleted) pageLoaded.complete(Unit)
            }
        }

        wv.loadUrl("$cleanBase/")
        withTimeoutOrNull(8_000L) { pageLoaded.await() }
        wv.webViewClient = previousClient

        val startMs = System.currentTimeMillis()
        while (System.currentTimeMillis() - startMs < maxWaitMs) {
            val stateJson = evalJs(
                wv,
                """
                (function() {
                  var t = (document.title || '').toLowerCase();
                  var h = (document.documentElement ? document.documentElement.innerText : '').toLowerCase();
                  var isChl = t.indexOf('just a moment') >= 0
                    || t.indexOf('attention required') >= 0
                    || t.indexOf('bir dakika') >= 0
                    || !!window._cf_chl_opt
                    || h.indexOf('verify you are human') >= 0
                    || h.indexOf('checking your browser') >= 0;
                  return JSON.stringify({
                    ready: document.readyState === 'complete',
                    host: location.host,
                    chl: isChl
                  });
                })();
                """.trimIndent()
            )
            val parsed = parseJsJsonString(stateJson)?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (parsed != null && parsed.optBoolean("ready") && !parsed.optBoolean("chl")) {
                runCatching { CookieManager.getInstance()?.flush() }
                return true
            }
            delay(450L)
        }
        runCatching { CookieManager.getInstance()?.flush() }
        return false
    }

    private suspend fun executeFetchInPage(
        wv: WebView,
        targetUrl: String,
        timeoutMs: Long
    ): WebBridgeResponse {
        val id = callbackSeq.incrementAndGet()
        val key = "__wb_res_$id"
        val escapedUrl = JSONObject.quote(targetUrl)

        val kickOffJs = """
            (function() {
              window['$key'] = null;
              fetch($escapedUrl, {
                method: 'GET',
                credentials: 'include',
                headers: { 'Accept': 'application/json, text/plain, */*' }
              }).then(function(r) {
                return r.text().then(function(txt) {
                  window['$key'] = JSON.stringify({
                    status: r.status,
                    body: txt,
                    chl: r.headers.get('cf-mitigated') === 'challenge'
                  });
                });
              }).catch(function(e) {
                window['$key'] = JSON.stringify({
                  status: 0,
                  body: '',
                  error: String(e)
                });
              });
              return 'started';
            })();
        """.trimIndent()

        evalJs(wv, kickOffJs)

        val startMs = System.currentTimeMillis()
        while (System.currentTimeMillis() - startMs < timeoutMs) {
            delay(180L)
            val raw = evalJs(wv, "window['$key'] || ''")
            val payload = parseJsJsonString(raw).orEmpty()
            if (payload.isNotEmpty()) {
                evalJs(wv, "try { delete window['$key']; } catch(e) {}")
                val obj = runCatching { JSONObject(payload) }.getOrNull()
                    ?: return WebBridgeResponse(0, "", error = "Geçersiz köprü yanıtı")
                val status = obj.optInt("status", 0)
                val body = obj.optString("body", "")
                val chl = obj.optBoolean("chl", false) || isCloudflareChallengeBody(body)
                val err = obj.optString("error", "").takeIf { it.isNotBlank() }
                runCatching { CookieManager.getInstance()?.flush() }
                return WebBridgeResponse(statusCode = status, body = body, isChallenge = chl, error = err)
            }
        }
        evalJs(wv, "try { delete window['$key']; } catch(e) {}")
        return WebBridgeResponse(0, "", error = "İstek zaman aşımına uğradı.")
    }

    private suspend fun evalJs(wv: WebView, script: String): String {
        val deferred = CompletableDeferred<String>()
        wv.evaluateJavascript(script) { result ->
            deferred.complete(result.orEmpty())
        }
        return withTimeoutOrNull(4_000L) { deferred.await() }.orEmpty()
    }

    /**
     * WebView.evaluateJavascript wraps returned strings as JSON string literals.
     */
    private fun parseJsJsonString(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return null
        return runCatching {
            if (trimmed.startsWith("\"")) {
                org.json.JSONTokener(trimmed).nextValue()?.toString()
            } else {
                trimmed
            }
        }.getOrNull()
    }

    companion object {
        fun isCloudflareChallengeBody(body: String): Boolean {
            if (body.isBlank()) return false
            val head = body.take(4096).lowercase()
            return head.contains("just a moment...") ||
                head.contains("_cf_chl_opt") ||
                head.contains("cf-browser-verification") ||
                head.contains("attention required! | cloudflare") ||
                head.contains("challenges.cloudflare.com") ||
                head.contains("verify you are human") ||
                head.contains("bir dakika lütfen")
        }
    }
}
