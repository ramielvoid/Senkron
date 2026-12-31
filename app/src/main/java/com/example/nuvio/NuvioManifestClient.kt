package com.example.nuvio

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object NuvioManifestClient {
    const val DEFAULT_MANIFEST_URL = "https://repo.bigbullapp.com/nuvio/manifest.json"
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun fetchManifest(url: String = DEFAULT_MANIFEST_URL): NuvioManifest {
        val req = Request.Builder().url(url).header("Accept", "application/json").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Manifest HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IllegalStateException("Empty manifest body")
            val manifest = parseNuvioManifest(body)
            if (manifest.scrapers.isEmpty()) throw IllegalStateException("Manifest contains no scrapers")
            return manifest
        }
    }
}