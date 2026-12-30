package com.example.data

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class WatchBuddyPrefs(
    private val prefs: SharedPreferences?
) {
    private val inMemoryFallback = linkedMapOf<String, DeletedPluginRecord>()
    private var inMemoryStremioAddonUrl: String = ""
    private var inMemoryHdFilmBaseUrl: String = ""
    private var inMemoryFullHdBaseUrl: String = ""

    fun getStremioAddonUrl(): String =
        prefs?.getString(KEY_STREMIO_ADDON_URL, null)?.trim().orEmpty()
            .ifEmpty { if (prefs == null) inMemoryStremioAddonUrl else "" }

    fun setStremioAddonUrl(url: String) {
        val clean = url.trim()
        if (prefs == null) {
            inMemoryStremioAddonUrl = clean
            return
        }
        prefs.edit().putString(KEY_STREMIO_ADDON_URL, clean).apply()
    }

    fun getHdFilmBaseUrl(defaultUrl: String = HdFilmCehennemiDirectClient.BASE_URL): String {
        val stored = prefs?.getString(KEY_HDFILM_BASE_URL, null)?.trim().orEmpty()
            .ifEmpty { if (prefs == null) inMemoryHdFilmBaseUrl else "" }
        return normalizeSiteOrigin(stored).ifEmpty { defaultUrl }
    }

    fun setHdFilmBaseUrl(url: String) {
        val normalized = normalizeSiteOrigin(url)
        if (prefs == null) {
            inMemoryHdFilmBaseUrl = normalized
            return
        }
        prefs.edit().putString(KEY_HDFILM_BASE_URL, normalized).apply()
    }

    fun getFullHdBaseUrl(defaultUrl: String = FullHdFilmizleseneDirectClient.BASE_URL): String {
        val stored = prefs?.getString(KEY_FULLHD_BASE_URL, null)?.trim().orEmpty()
            .ifEmpty { if (prefs == null) inMemoryFullHdBaseUrl else "" }
        return normalizeSiteOrigin(stored).ifEmpty { defaultUrl }
    }

    fun setFullHdBaseUrl(url: String) {
        val normalized = normalizeSiteOrigin(url)
        if (prefs == null) {
            inMemoryFullHdBaseUrl = normalized
            return
        }
        prefs.edit().putString(KEY_FULLHD_BASE_URL, normalized).apply()
    }

    fun getDeletedPlugins(): List<DeletedPluginRecord> {
        val raw = prefs?.getString(KEY_DELETED_PLUGINS, null)
        if (raw.isNullOrBlank()) {
            return if (prefs == null) {
                inMemoryFallback.values.sortedByDescending { it.deletedAtMs }
            } else {
                emptyList()
            }
        }
        return parseDeletedRecords(raw).sortedByDescending { it.deletedAtMs }
    }

    fun isDeleted(pluginName: String): Boolean {
        val key = normalizeKey(pluginName)
        if (key.isEmpty()) return false
        return getDeletedPlugins().any { normalizeKey(it.name) == key }
    }

    fun deletePlugin(plugin: WatchBuddyPlugin) {
        val key = normalizeKey(plugin.name)
        if (key.isEmpty()) return
        val current = getDeletedPlugins().associateBy { normalizeKey(it.name) }.toMutableMap()
        current[key] = DeletedPluginRecord(
            name = plugin.name.trim(),
            language = plugin.language.trim().uppercase(Locale.ROOT),
            description = plugin.description.trim(),
            favicon = plugin.favicon?.takeIf { it.isNotBlank() },
            deletedAtMs = current[key]?.deletedAtMs ?: System.currentTimeMillis()
        )
        saveDeletedRecords(current.values.toList())
    }

    fun restorePlugin(pluginName: String) {
        val key = normalizeKey(pluginName)
        if (key.isEmpty()) return
        val remaining = getDeletedPlugins().filterNot { normalizeKey(it.name) == key }
        saveDeletedRecords(remaining)
    }

    fun restoreAll() {
        saveDeletedRecords(emptyList())
    }

    fun filterActivePlugins(remotePlugins: List<WatchBuddyPlugin>): List<WatchBuddyPlugin> {
        val deletedKeys = getDeletedPlugins().map { normalizeKey(it.name) }.toSet()
        if (deletedKeys.isEmpty()) return remotePlugins
        return remotePlugins.filterNot { normalizeKey(it.name) in deletedKeys }
    }

    fun buildDeletedListWithRemoteMetadata(remotePlugins: List<WatchBuddyPlugin>): List<DeletedPluginRecord> {
        val remoteByKey = remotePlugins.associateBy { normalizeKey(it.name) }
        return getDeletedPlugins().map { record ->
            val remote = remoteByKey[normalizeKey(record.name)]
            if (remote != null) {
                record.copy(
                    language = remote.language.ifBlank { record.language },
                    description = remote.description.ifBlank { record.description },
                    favicon = remote.favicon ?: record.favicon
                )
            } else {
                record
            }
        }
    }

    private fun saveDeletedRecords(records: List<DeletedPluginRecord>) {
        if (prefs == null) {
            inMemoryFallback.clear()
            records.forEach { inMemoryFallback[normalizeKey(it.name)] = it }
            return
        }
        val array = JSONArray()
        records.forEach { rec ->
            val obj = JSONObject()
                .put("name", rec.name)
                .put("language", rec.language)
                .put("description", rec.description)
                .put("favicon", rec.favicon ?: "")
                .put("deletedAtMs", rec.deletedAtMs)
            array.put(obj)
        }
        prefs.edit().putString(KEY_DELETED_PLUGINS, array.toString()).apply()
    }

    private fun parseDeletedRecords(raw: String): List<DeletedPluginRecord> {
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").trim()
                    if (name.isEmpty()) continue
                    add(
                        DeletedPluginRecord(
                            name = name,
                            language = obj.optString("language", "").trim().uppercase(Locale.ROOT),
                            description = obj.optString("description", "").trim(),
                            favicon = obj.optString("favicon", "").trim().takeIf { it.isNotEmpty() },
                            deletedAtMs = obj.optLong("deletedAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        const val PREFS_NAME = "senkron_watchbuddy_prefs"
        private const val KEY_DELETED_PLUGINS = "deleted_plugins_v1"
        private const val KEY_STREMIO_ADDON_URL = "stremio_addon_url_v1"
        private const val KEY_HDFILM_BASE_URL = "hdfilm_base_url_v1"
        private const val KEY_FULLHD_BASE_URL = "fullhd_base_url_v1"

        fun normalizeKey(name: String): String =
            name.trim().lowercase(Locale.ROOT)

        fun normalizeSiteOrigin(raw: String?): String {
            var value = raw?.trim().orEmpty()
            if (value.isEmpty() || value.contains(' ')) return ""
            if (!value.startsWith("http://", ignoreCase = true) && !value.startsWith("https://", ignoreCase = true)) {
                value = "https://$value"
            }
            val parsed = runCatching { java.net.URL(value) }.getOrNull() ?: return ""
            val host = parsed.host?.lowercase(Locale.ROOT).orEmpty()
            if (host.isBlank() || (!host.contains('.') && host != "localhost")) return ""
            val portPart = if (parsed.port != -1 && parsed.port != parsed.defaultPort) ":${parsed.port}" else ""
            return "${parsed.protocol.lowercase(Locale.ROOT)}://$host$portPart"
        }
    }
}
