package com.example.nuvio

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object NuvioManifestClient {
    const val DEFAULT_MANIFEST_URL = "https://repo.bigbullapp.com/nuvio/manifest.json"
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun fetchManifestRaw(url: String = DEFAULT_MANIFEST_URL): String {
        val req = Request.Builder().url(url).header("Accept", "application/json").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Manifest HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("Empty manifest body")
            if (body.isBlank()) throw IllegalStateException("Empty manifest body")
            return body
        }
    }

    fun fetchManifest(url: String = DEFAULT_MANIFEST_URL): NuvioManifest {
        val manifest = parseNuvioManifest(fetchManifestRaw(url))
        if (manifest.scrapers.isEmpty()) throw IllegalStateException("Manifest contains no scrapers")
        return manifest
    }
}
