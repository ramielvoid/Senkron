package com.example.nuvio

import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import com.dokar.quickjs.quickJs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class NuvioRuntime {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun execute(
        scraper: NuvioScraper,
        code: String,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        timeoutMs: Long = 10_000L
    ): List<NuvioStream> {
        val deferred = CompletableDeferred<String>()
        val callArgs = JSONObject().apply {
            put("tmdbId", tmdbId)
            put("mediaType", mediaType)
            put("season", if (season == null) JSONObject.NULL else season)
            put("episode", if (episode == null) JSONObject.NULL else episode)
        }.toString()

        val raw = try {
            withTimeoutOrNull(timeoutMs) {
                withContext(Dispatchers.IO) {
                    quickJs(Dispatchers.IO) {
                        evaluationTimeoutMillis = timeoutMs
                        asyncFunction("__fetch") { args ->
                            val url = args.getOrNull(0)?.toString() ?: ""
                            val opts = args.getOrNull(1)?.toString() ?: "{}"
                            fetchNative(url, opts)
                        }
                        function("__get_scraper_id") { _ -> scraper.id }
                        function("__get_scraper_settings") { _ -> "{}" }
                        function("__get_call_args") { _ -> callArgs }
                        function("__resolve_url") { args ->
                            val input = args.getOrNull(0)?.toString() ?: ""
                            val base = args.getOrNull(1)?.toString() ?: ""
                            resolveUrl(input, base)
                        }
                        function("__capture_result") { args ->
                            deferred.complete(args.getOrNull(0)?.toString() ?: "[]")
                            null
                        }
                        define("console") {
                            function("log") { _ -> null }
                            function("error") { _ -> null }
                            function("warn") { _ -> null }
                            function("info") { _ -> null }
                            function("debug") { _ -> null }
                        }
                        evaluate<Any?>(POLYFILL)
                        evaluate<Any?>(wrapModule(code))
                        evaluate<Any?>(CALL_CODE)
                        withTimeoutOrNull(timeoutMs) { deferred.await() } ?: "[]"
                    }
                }
            } ?: "[]"
        } catch (e: Exception) {
            if (!deferred.isCompleted) deferred.complete("[]")
            "[]"
        }
        return parseStreams(raw)
    }

    private suspend fun fetchNative(url: String, optsJson: String): String =
        suspendCancellableCoroutine { cont ->
            fun finish(value: String) {
                if (cont.isActive) cont.resume(value)
            }
            try {
                val opts = JSONObject(optsJson)
                val method = opts.optString("method", "GET").uppercase()
                val headersObj = opts.optJSONObject("headers")
                val bodyStr = if (opts.has("body") && !opts.isNull("body")) opts.optString("body") else null
                val builder = Request.Builder().url(url)
                if (headersObj != null) {
                    val it = headersObj.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        builder.header(k, headersObj.optString(k))
                    }
                }
                val mediaType = headersObj?.optString("Content-Type")?.toMediaTypeOrNull()
                val requestBody = if (bodyStr != null && method != "GET" && method != "HEAD") {
                    bodyStr.toRequestBody(mediaType)
                } else null
                val req = builder.method(method, requestBody).build()
                val call = client.newCall(req)
                cont.invokeOnCancellation { runCatching { call.cancel() } }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        finish(errorResponse(url, e.message ?: "fetch error"))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        try {
                            response.use { resp ->
                                val respBody = resp.body?.string() ?: ""
                                val h = JSONObject()
                                for (name in resp.headers.names()) h.put(name, resp.header(name))
                                finish(
                                    JSONObject().apply {
                                        put("status", resp.code)
                                        put("url", resp.request.url.toString())
                                        put("body", respBody)
                                        put("headers", h)
                                    }.toString()
                                )
                            }
                        } catch (e: Exception) {
                            finish(errorResponse(url, e.message ?: "fetch error"))
                        }
                    }
                })
            } catch (e: Exception) {
                finish(errorResponse(url, e.message ?: "fetch error"))
            }
        }

    private fun errorResponse(url: String, message: String): String =
        JSONObject().apply {
            put("status", 0)
            put("url", url)
            put("body", "")
            put("headers", JSONObject())
            put("error", message)
        }.toString()

    private fun resolveUrl(input: String, base: String): String {
        return try {
            if (base.isNotBlank()) java.net.URL(java.net.URL(base), input).toString()
            else java.net.URL(input).toString()
        } catch (e: Exception) {
            input
        }
    }

    private fun wrapModule(code: String): String = """
        var module = { exports: {} };
        var exports = module.exports;
        (function() {
            $code
        })();
    """.trimIndent()

    private fun parseStreams(raw: String): List<NuvioStream> {
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val list = mutableListOf<NuvioStream>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = when {
                o.opt("url") is JSONObject -> o.optJSONObject("url")?.optString("url")
                else -> o.optString("url")
            }?.trim().orEmpty()
            if (url.isBlank()) continue
            val headersObj = o.optJSONObject("headers")
            val headers = mutableMapOf<String, String>()
            if (headersObj != null) {
                val it = headersObj.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    headers[k] = headersObj.optString(k)
                }
            }
            val subsArr = o.optJSONArray("subtitles")
            val subs = mutableListOf<NuvioSubtitle>()
            if (subsArr != null) {
                for (j in 0 until subsArr.length()) {
                    val so = subsArr.optJSONObject(j) ?: continue
                    val su = so.optString("url").trim()
                    if (su.isBlank()) continue
                    val sh = so.optJSONObject("headers")
                    val sheaders = mutableMapOf<String, String>()
                    if (sh != null) {
                        val it = sh.keys()
                        while (it.hasNext()) {
                            val k = it.next()
                            sheaders[k] = sh.optString(k)
                        }
                    }
                    subs.add(NuvioSubtitle(url = su, language = so.optString("language", "Unknown"), name = so.optString("name").takeIf { it.isNotBlank() }, headers = sheaders))
                }
            }
            list.add(
                NuvioStream(
                    title = o.optString("title").takeIf { it.isNotBlank() },
                    name = o.optString("name").takeIf { it.isNotBlank() },
                    description = o.optString("description").takeIf { it.isNotBlank() },
                    url = url,
                    quality = o.optString("quality").takeIf { it.isNotBlank() },
                    size = o.optString("size").takeIf { it.isNotBlank() },
                    language = o.optString("language").takeIf { it.isNotBlank() },
                    provider = o.optString("provider").takeIf { it.isNotBlank() },
                    type = o.optString("type").takeIf { it.isNotBlank() },
                    headers = headers,
                    subtitles = subs
                )
            )
        }
        return list
    }

    companion object {
        private val POLYFILL = """
            if (typeof globalThis.URL === 'undefined') {
                globalThis.URL = function(input, base) {
                    this.href = (typeof __resolve_url === 'function') ? __resolve_url(String(input||''), base ? String(base) : '') : String(input||'');
                    this.toString = function(){ return this.href; };
                    this.toJSON = function(){ return this.href; };
                };
            }
            globalThis.fetch = async function(url, options) {
                options = options || {};
                var urlStr = (url && url.href) ? url.href : String(url);
                var method = options.method || 'GET';
                var headers = options.headers || {};
                var body = options.body;
                var raw = await __fetch(urlStr, JSON.stringify({ method: method, headers: headers, body: body }));
                var res;
                try { res = JSON.parse(raw); } catch (e) { res = { status: 0, body: '', headers: {} }; }
                var response = {
                    ok: res.status >= 200 && res.status < 300,
                    status: res.status || 0,
                    url: res.url || urlStr,
                    headers: {
                        get: function(k) {
                            if (!res.headers) return null;
                            var lk = String(k).toLowerCase();
                            var keys = Object.keys(res.headers);
                            for (var i = 0; i < keys.length; i++) {
                                if (keys[i].toLowerCase() === lk) return res.headers[keys[i]];
                            }
                            return null;
                        }
                    },
                    text: async function() { return res.body || ''; },
                    json: async function() { try { return JSON.parse(res.body || 'null'); } catch (e) { return null; } }
                };
                return response;
            };
        """.trimIndent()

        private val CALL_CODE = """
            (async function() {
                try {
                    var getStreams = (typeof module !== 'undefined' && module.exports && module.exports.getStreams) || globalThis.getStreams;
                    if (typeof getStreams !== 'function') { __capture_result('[]'); return; }
                    var args = JSON.parse(__get_call_args());
                    var season = args.season == null ? undefined : args.season;
                    var episode = args.episode == null ? undefined : args.episode;
                    var result = await getStreams(args.tmdbId, args.mediaType, season, episode);
                    __capture_result(JSON.stringify(result == null ? [] : result));
                } catch (e) {
                    try { console.error('getStreams error:', e && e.message ? e.message : e); } catch (x) {}
                    __capture_result('[]');
                }
            })();
        """.trimIndent()
    }
}
