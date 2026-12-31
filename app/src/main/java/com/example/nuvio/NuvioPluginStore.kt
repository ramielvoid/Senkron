package com.example.nuvio

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

class NuvioPluginStore(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val root: File = File(context.filesDir, "nuvio_plugins").apply { mkdirs() }

    fun pluginFile(id: String): File = File(root, "$id.js")

    fun isDownloaded(scraper: NuvioScraper): Boolean {
        val f = pluginFile(scraper.id)
        return f.exists() && f.length() > 0
    }

    fun readCode(scraper: NuvioScraper): String? {
        val f = pluginFile(scraper.id)
        return if (f.exists()) f.readText() else null
    }

    fun download(scraper: NuvioScraper, force: Boolean = false): String {
        val f = pluginFile(scraper.id)
        if (f.exists() && !force) return f.readText()
        val req = Request.Builder().url(scraper.filename).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Plugin download HTTP ${resp.code} for ${scraper.id}")
            val code = resp.body?.string() ?: throw IllegalStateException("Empty plugin body for ${scraper.id}")
            if (code.isBlank()) throw IllegalStateException("Blank plugin for ${scraper.id}")
            f.writeText(code)
            return code
        }
    }

    fun deleteAll() {
        root.deleteRecursively()
        root.mkdirs()
    }
}