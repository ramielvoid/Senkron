package com.example.nuvio

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object NuvioManifestClient {
    const val DEFAULT_MANIFEST_URL = "https://repo.bigbullapp.com/nuvio/manifest.json"
    const val LIVE_TV_MANIFEST_URL =
        "https://raw.githubusercontent.com/F0Rextasy/bigbullapp-cs/master/nuvio/addon-live/manifest.json"
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Shared JSON/text GET used by the Nuvio manifest and the Live TV addon catalogs. */
    fun fetchText(url: String, headers: Map<String, String> = emptyMap()): String {
        val builder = Request.Builder().url(url)
        if (headers.keys.none { it.equals("Accept", ignoreCase = true) }) {
            builder.header("Accept", "application/json")
        }
        headers.forEach { (name, value) ->
            if (name.isNotBlank() && value.isNotBlank()) {
                builder.header(name, value)
            }
        }
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("Empty body")
            if (body.isBlank()) throw IllegalStateException("Empty body")
            return body
        }
    }

    fun fetchManifestRaw(url: String = DEFAULT_MANIFEST_URL): String = fetchText(url)

    fun fetchLiveTvManifestRaw(): String = fetchText(LIVE_TV_MANIFEST_URL)

    fun fetchManifest(url: String = DEFAULT_MANIFEST_URL): NuvioManifest {
        val manifest = parseNuvioManifest(fetchManifestRaw(url))
        if (manifest.scrapers.isEmpty()) throw IllegalStateException("Manifest contains no scrapers")
        return manifest
    }
}
