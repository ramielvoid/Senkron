package com.example.vessel

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

class VesselRepositoryClient(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("senkron_vessel_repo_prefs", Context.MODE_PRIVATE)

    suspend fun fetchAnthologyRepo(): Result<VesselRepo> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(ANTHOLOGY_REPO_URL)
                .header("User-Agent", "Vessel-Android/0.8.81")
                .header("Accept", "application/json")
                .build()

            val rawJson = try {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Anthology repository yanıt vermedi (HTTP ${resp.code})")
                    resp.body?.string().orEmpty()
                }
            } catch (e: Exception) {
                // If offline, attempt loading from persisted cache
                val cached = prefs.getString(KEY_CACHED_REPO_JSON, null)
                if (!cached.isNullOrBlank()) {
                    cached
                } else {
                    throw e
                }
            }

            if (rawJson.isBlank()) throw IOException("Repository verisi boş.")
            prefs.edit().putString(KEY_CACHED_REPO_JSON, rawJson).apply()
            parseRepoJson(rawJson)
        }
    }

    suspend fun fetchLiveTvChannels(): Result<List<VesselLiveChannel>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(ANTHOLOGY_CHANNELS_DATA_URL)
                .header("User-Agent", "Vessel-Android/0.8.81")
                .build()

            val rawContent = try {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Canlı TV kanalları yüklenemedi (HTTP ${resp.code})")
                    resp.body?.string().orEmpty()
                }
            } catch (e: Exception) {
                val cached = prefs.getString(KEY_CACHED_LIVE_CHANNELS, null)
                if (!cached.isNullOrBlank()) cached else throw e
            }

            if (rawContent.isBlank()) throw IOException("Canlı TV içeriği boş.")
            val parsed = parseLiveChannelsFromTs(rawContent)
            if (parsed.isNotEmpty()) {
                prefs.edit().putString(KEY_CACHED_LIVE_CHANNELS, rawContent).apply()
            }
            parsed
        }
    }

    fun parseRepoJson(jsonStr: String): VesselRepo {
        val root = JSONObject(jsonStr)
        val repoId = root.optString("id", "anthology-vessel")
        val name = root.optString("name", "Anthology (Vessel)")
        val desc = root.optString("description", "Vessel Türkçe eklenti deposu")
        val iconUrl = root.optString("iconUrl", "").takeIf { it.isNotBlank() }
        val pluginsArray = root.optJSONArray("plugins") ?: JSONArray()

        val installedSet = getInstalledPluginIds()
        val disabledSet = getDisabledPluginIds()

        val plugins = mutableListOf<VesselPluginItem>()
        for (i in 0 until pluginsArray.length()) {
            val pObj = pluginsArray.optJSONObject(i) ?: continue
            val id = pObj.optString("id", "").trim()
            if (id.isEmpty()) continue

            val pName = pObj.optString("name", id)
            val version = pObj.optString("version", "1.0.0")
            val pDesc = pObj.optString("description", "")
            val icon = pObj.optString("iconUrl", "").takeIf { it.isNotBlank() }
            val src = pObj.optString("sourcePath", "").takeIf { it.isNotBlank() }

            val caps = mutableListOf<String>()
            pObj.optJSONArray("capabilities")?.let { cArr ->
                for (j in 0 until cArr.length()) caps.add(cArr.optString(j))
            }

            val types = mutableListOf<String>()
            pObj.optJSONArray("contentTypes")?.let { tArr ->
                for (j in 0 until tArr.length()) types.add(tArr.optString(j))
            }

            val langs = mutableListOf<String>()
            pObj.optJSONArray("languages")?.let { lArr ->
                for (j in 0 until lArr.length()) langs.add(lArr.optString(j))
            }

            // By default, common plugins like anthology-tv, hdfilmcehennemi, animecix, puhutv are auto-enabled
            val isInstalled = installedSet.contains(id) || DEFAULT_INSTALLED.contains(id)
            val isEnabled = isInstalled && !disabledSet.contains(id)

            plugins.add(
                VesselPluginItem(
                    id = id,
                    name = pName,
                    version = version,
                    description = pDesc,
                    capabilities = caps,
                    contentTypes = types,
                    languages = langs,
                    iconUrl = icon,
                    sourcePath = src,
                    isInstalled = isInstalled,
                    isEnabled = isEnabled
                )
            )
        }
        return VesselRepo(
            id = repoId,
            name = name,
            description = desc,
            iconUrl = iconUrl,
            plugins = plugins
        )
    }

    fun parseLiveChannelsFromTs(tsCode: String): List<VesselLiveChannel> {
        val channels = mutableListOf<VesselLiveChannel>()
        // Parse the JSON array embedded in `export const EMBEDDED_CHANNELS: readonly EmbeddedChannel[] = [ ... ];`
        val equalsIndex = tsCode.indexOf('=')
        val startIndex = if (equalsIndex != -1) tsCode.indexOf('[', equalsIndex) else tsCode.indexOf('[')
        val endIndex = tsCode.lastIndexOf(']')
        if (startIndex == -1 || endIndex == -1 || endIndex <= startIndex) return emptyList()

        val jsonArrayStr = tsCode.substring(startIndex, endIndex + 1)
        return runCatching {
            val arr = JSONArray(jsonArrayStr)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                val name = obj.optString("name", "")
                val group = obj.optString("group", "Genel")
                val logo = obj.optString("logo", "").takeIf { it.isNotBlank() }
                val urls = mutableListOf<String>()
                obj.optJSONArray("urls")?.let { uArr ->
                    for (u in 0 until uArr.length()) {
                        val url = uArr.optString(u)
                        if (url.startsWith("http", ignoreCase = true)) {
                            urls.add(url)
                        }
                    }
                }
                if (id.isNotEmpty() && name.isNotEmpty() && urls.isNotEmpty()) {
                    channels.add(
                        VesselLiveChannel(
                            id = id,
                            name = name,
                            group = group,
                            logo = logo,
                            streamUrl = urls.first(),
                            backupUrls = if (urls.size > 1) urls.drop(1) else emptyList()
                        )
                    )
                }
            }
            channels
        }.getOrDefault(emptyList())
    }

    fun getInstalledPluginIds(): Set<String> {
        val set = prefs.getStringSet(KEY_INSTALLED_PLUGINS, null) ?: DEFAULT_INSTALLED
        return set.toSet()
    }

    fun setPluginInstalled(pluginId: String, installed: Boolean) {
        val current = getInstalledPluginIds().toMutableSet()
        if (installed) current.add(pluginId) else current.remove(pluginId)
        prefs.edit().putStringSet(KEY_INSTALLED_PLUGINS, current).apply()
    }

    fun setInstalledPluginIds(pluginIds: Set<String>) {
        prefs.edit().putStringSet(KEY_INSTALLED_PLUGINS, pluginIds.toSet()).apply()
    }

    fun getDisabledPluginIds(): Set<String> {
        return prefs.getStringSet(KEY_DISABLED_PLUGINS, emptySet())?.toSet() ?: emptySet()
    }

    fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        val current = getDisabledPluginIds().toMutableSet()
        if (enabled) current.remove(pluginId) else current.add(pluginId)
        prefs.edit().putStringSet(KEY_DISABLED_PLUGINS, current).apply()
    }

    fun getPluginSetting(pluginId: String, key: String, default: String = ""): String {
        return prefs.getString("vessel_setting_${pluginId}_$key", default) ?: default
    }

    fun setPluginSetting(pluginId: String, key: String, value: String) {
        prefs.edit().putString("vessel_setting_${pluginId}_$key", value).apply()
    }

    companion object {
        const val ANTHOLOGY_REPO_URL =
            "https://raw.githubusercontent.com/falsisdev/anthology-vessel/main/repo.json"
        const val ANTHOLOGY_CHANNELS_DATA_URL =
            "https://raw.githubusercontent.com/falsisdev/anthology-vessel/main/plugins/anthology-tv/channels-data.ts"

        private const val KEY_CACHED_REPO_JSON = "anthology_repo_json_cache"
        private const val KEY_CACHED_LIVE_CHANNELS = "anthology_live_channels_cache"
        private const val KEY_INSTALLED_PLUGINS = "anthology_installed_plugins"
        private const val KEY_DISABLED_PLUGINS = "anthology_disabled_plugins"

        val DEFAULT_INSTALLED = setOf(
            "anthology-tv",
            "hdfilmcehennemi",
            "animecix",
            "puhutv",
            "diziboxizle",
            "filmmodu"
        )
    }
}
