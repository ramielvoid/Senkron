package com.example.nuvio

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class NuvioPluginStore(private val context: Context) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val root: File = File(context.filesDir, "nuvio_plugins").apply { mkdirs() }
    private val manifestFile: File = File(context.filesDir, "nuvio_manifest.json")
    private val codeCache = ConcurrentHashMap<String, String>()
    private val locks = ConcurrentHashMap<String, Any>()

    companion object {
        const val MANIFEST_TTL_MS = 24L * 60L * 60L * 1000L
    }

    // ---- Manifest cache ----

    fun hasCachedManifest(): Boolean = manifestFile.exists() && manifestFile.length() > 0L

    fun isManifestStale(): Boolean {
        if (!hasCachedManifest()) return true
        return System.currentTimeMillis() - manifestFile.lastModified() > MANIFEST_TTL_MS
    }

    fun readCachedManifest(): NuvioManifest? {
        if (!hasCachedManifest()) return null
        return try {
            val m = parseNuvioManifest(manifestFile.readText())
            if (m.scrapers.isEmpty()) null else m
        } catch (e: Exception) {
            null
        }
    }

    fun saveManifestRaw(raw: String) {
        try {
            manifestFile.writeText(raw)
        } catch (_: Exception) {
        }
    }

    // ---- Plugin code cache ----

    fun pluginFile(id: String): File = File(root, "$id.js")

    fun isDownloaded(scraper: NuvioScraper): Boolean {
        val f = pluginFile(scraper.id)
        return codeCache.containsKey(scraper.id) || (f.exists() && f.length() > 0)
    }

    fun readCode(scraper: NuvioScraper): String? {
        codeCache[scraper.id]?.let { return it }
        val f = pluginFile(scraper.id)
        if (!f.exists() || f.length() == 0L) return null
        return try {
            val code = f.readText()
            if (code.isBlank()) null else {
                codeCache[scraper.id] = code
                code
            }
        } catch (e: Exception) {
            null
        }
    }

    fun download(scraper: NuvioScraper, force: Boolean = false): String {
        if (!force) {
            readCode(scraper)?.let { return it }
        }
        val lock = locks.computeIfAbsent(scraper.id) { Any() }
        synchronized(lock) {
            if (!force) {
                readCode(scraper)?.let { return it }
            }
            val f = pluginFile(scraper.id)
            val req = Request.Builder().url(scraper.filename).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Plugin download HTTP ${resp.code} for ${scraper.id}")
                val code = resp.body?.string() ?: throw IllegalStateException("Empty plugin body for ${scraper.id}")
                if (code.isBlank()) throw IllegalStateException("Blank plugin for ${scraper.id}")
                f.writeText(code)
                codeCache[scraper.id] = code
                return code
            }
        }
    }

    fun deleteAll() {
        codeCache.clear()
        root.deleteRecursively()
        root.mkdirs()
    }
}
