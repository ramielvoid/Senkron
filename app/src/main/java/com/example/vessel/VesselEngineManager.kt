package com.example.vessel

import android.content.Context
import android.util.Log
import dev.falsis.vessel.VesselApp
import dev.falsis.vessel.data.AndroidSecretBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import uniffi.vessel_ffi.EngineEventListener
import uniffi.vessel_ffi.VesselMobileCore
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class VesselEngineManager(
    private val context: Context,
    val repoClient: VesselRepositoryClient = VesselRepositoryClient(context)
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initMutex = Mutex()
    private val searchLock = Any()
    private val pluginNameCache = ConcurrentHashMap<String, String>()

    @Volatile
    private var core: VesselMobileCore? = null

    @Volatile
    var isNativeEngineReady: Boolean = false
        private set

    @Volatile
    var engineInitError: String? = null
        private set

    private val engineLogs = mutableListOf<String>()

    private class PendingSearch {
        val items = mutableListOf<VesselMediaItem>()
        val seen = mutableSetOf<String>()
        val completed = CompletableDeferred<Unit>()

        fun add(item: VesselMediaItem) {
            val key = "${item.pluginId}:${item.id}"
            if (seen.add(key)) items.add(item)
        }
    }

    private class BufferedEvents {
        val items = mutableListOf<VesselMediaItem>()
        var completed = false
    }

    private val pendingSearches = mutableMapOf<String, PendingSearch>()
    private val bufferedEvents = LinkedHashMap<String, BufferedEvents>()

    private data class EnginePluginInfo(
        val id: String,
        val name: String,
        val enabled: Boolean
    )

    init {
        scope.launch {
            initializeEngine()
        }
    }

    private fun log(message: String) {
        synchronized(engineLogs) {
            if (engineLogs.size > 200) engineLogs.removeAt(0)
            engineLogs.add("[Vessel] $message")
        }
        Log.i("VesselEngineManager", message)
    }

    fun getLogs(): List<String> = synchronized(engineLogs) {
        engineLogs.toList()
    }

    suspend fun initializeEngine(): Boolean = initMutex.withLock {
        if (isNativeEngineReady && core != null) return true
        try {
            log("Initializing Vessel native platform TLS verifier...")
            VesselApp.initNativeTls(context)

            val rootDir = File(context.filesDir, "vessel_root").apply { mkdirs() }
            val dataDir = File(context.filesDir, "vessel_data").apply { mkdirs() }
            val secretBridge = AndroidSecretBridge(context)

            val listener = object : EngineEventListener {
                override fun onEventJson(eventJson: String) {
                    handleEngineEvent(eventJson)
                }
            }

            log("Opening VesselMobileCore (rootDir=${rootDir.absolutePath})...")
            val instance = VesselMobileCore.open(
                rootDir = rootDir.absolutePath,
                dataDir = dataDir.absolutePath,
                listener = listener,
                secretBridge = secretBridge
            )

            // Memory configuration
            runCatching {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                val memInfo = android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
                val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
                instance.configureDeviceMemory(totalRamMb.toULong(), false)
            }

            core = instance
            isNativeEngineReady = true
            engineInitError = null
            log("Vessel native core opened successfully! Proxy: ${instance.proxyBaseUrl()}")

            // Ensure Anthology-Vessel repository is resolved in core
            runCatching {
                instance.resolveSourceJson(VesselRepositoryClient.ANTHOLOGY_REPO_URL)
            }.onFailure { err ->
                log("Repository resolve failed: ${err.message}")
            }

            // Install missing default plugins into the Rust plugin directory and sync state
            syncDefaultPlugins(instance)
            true
        } catch (err: UnsatisfiedLinkError) {
            engineInitError = "Vessel native engine kütüphanesi bu platformda yüklenemedi: ${err.message}"
            log("Native library not loaded (running under JVM or unsupported ABI): ${err.message}")
            isNativeEngineReady = false
            false
        } catch (err: Throwable) {
            engineInitError = err.message ?: err.toString()
            log("Engine initialization error: ${err.message}")
            isNativeEngineReady = false
            false
        }
    }

    private fun handleEngineEvent(eventJson: String) {
        val obj = runCatching { JSONObject(eventJson) }.getOrNull() ?: return
        when (obj.optString("type")) {
            "search_partial_result" -> {
                val searchId = obj.optString("searchId")
                if (searchId.isBlank()) return
                val pluginId = obj.optString("pluginId")
                val pluginName = pluginNameCache[pluginId]?.takeIf { it.isNotBlank() } ?: pluginId
                val items = parseEventItems(obj.optJSONArray("items"), pluginId, pluginName)
                if (items.isEmpty()) return
                synchronized(searchLock) {
                    val pending = pendingSearches[searchId]
                    if (pending != null) {
                        items.forEach { pending.add(it) }
                    } else {
                        val buf = bufferedEvents.getOrPut(searchId) { BufferedEvents() }
                        items.forEach { buf.items.add(it) }
                        while (bufferedEvents.size > 16) {
                            val oldest = bufferedEvents.keys.firstOrNull() ?: break
                            bufferedEvents.remove(oldest)
                        }
                    }
                }
                log("Search partial: $searchId plugin=$pluginId items=${items.size}")
            }
            "search_completed" -> {
                val searchId = obj.optString("searchId")
                if (searchId.isBlank()) return
                synchronized(searchLock) {
                    val pending = pendingSearches[searchId]
                    if (pending != null) {
                        pending.completed.complete(Unit)
                    } else {
                        bufferedEvents.getOrPut(searchId) { BufferedEvents() }.completed = true
                    }
                }
                log("Search completed: $searchId")
            }
            "plugin_log" -> {
                val level = obj.optString("level")
                if (level.equals("error", ignoreCase = true) || level.equals("warn", ignoreCase = true)) {
                    log("Plugin ${obj.optString("pluginId")} [$level]: ${obj.optString("message")}")
                }
            }
        }
    }

    private fun parseEventItems(array: JSONArray?, eventPluginId: String, eventPluginName: String): List<VesselMediaItem> {
        if (array == null) return emptyList()
        val list = mutableListOf<VesselMediaItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val pluginId = obj.optString("pluginId").takeIf { it.isNotBlank() } ?: eventPluginId
            val pluginName = pluginNameCache[pluginId]?.takeIf { it.isNotBlank() } ?: eventPluginName
            val id = obj.optString("nativeId", "").ifBlank { obj.optString("id", "") }
            val title = obj.optString("title", "")
            if (title.isBlank()) continue
            list.add(
                VesselMediaItem(
                    id = id,
                    title = title,
                    type = obj.optString("type", "movie"),
                    isAnime = obj.optBoolean("isAnime", false),
                    year = obj.optInt("year", 0).takeIf { it > 0 },
                    poster = obj.optString("poster", "").takeIf { it.isNotBlank() },
                    backdrop = obj.optString("backdrop", "").takeIf { it.isNotBlank() },
                    rating = obj.optDouble("rating").takeIf { !it.isNaN() }?.toFloat()?.takeIf { it > 0f },
                    pluginId = pluginId,
                    pluginName = pluginName
                )
            )
        }
        return list
    }

    private fun readEnginePlugins(instance: VesselMobileCore): List<EnginePluginInfo> {
        val raw = instance.listPluginsJson()
        if (raw.isBlank()) return emptyList()
        val array = JSONArray(raw)
        val list = mutableListOf<EnginePluginInfo>()
        for (i in 0 until array.length()) {
            val entry = array.optJSONObject(i) ?: continue
            val manifest = entry.optJSONObject("manifest") ?: continue
            val id = manifest.optString("id", "").trim()
            if (id.isEmpty()) continue
            val name = manifest.optString("name", "").ifBlank { id }
            list.add(EnginePluginInfo(id = id, name = name, enabled = entry.optBoolean("enabled", true)))
        }
        return list
    }

    private suspend fun syncDefaultPlugins(instance: VesselMobileCore) {
        val enginePlugins = runCatching { readEnginePlugins(instance) }.getOrElse { err ->
            log("Plugin listesi okunamadı: ${err.message}")
            emptyList()
        }
        enginePlugins.forEach { pluginNameCache[it.id] = it.name }
        val engineIds = enginePlugins.map { it.id }.toMutableSet()

        val repo = repoClient.fetchAnthologyRepo().getOrNull()
        if (repo != null) {
            repo.plugins.forEach { pluginNameCache[it.id] = it.name }
        } else {
            log("Anthology repository alınamadı; varsayılan eklentiler kurulamayabilir.")
        }

        val missingDefaults = VesselRepositoryClient.DEFAULT_INSTALLED.filterNot { it in engineIds }
        for (id in missingDefaults) {
            val sourcePath = repo?.plugins?.firstOrNull { it.id == id }?.sourcePath?.takeIf { it.isNotBlank() }
                ?: defaultSourcePath(id)
            runCatching {
                val result = instance.installSourceJson(sourcePath, "anthology-vessel")
                log("Default plugin installed: $id -> $result")
                engineIds.add(id)
            }.onFailure { err ->
                log("Default plugin install failed ($id): ${err.message}")
            }
        }

        val finalPlugins = runCatching { readEnginePlugins(instance) }.getOrElse { enginePlugins }
        finalPlugins.forEach { pluginNameCache[it.id] = it.name }
        val finalIds = finalPlugins.map { it.id }.toSet()
        repoClient.setInstalledPluginIds(finalIds)

        val disabled = repoClient.getDisabledPluginIds()
        finalPlugins.forEach { plugin ->
            val shouldEnable = !disabled.contains(plugin.id)
            if (plugin.enabled != shouldEnable) {
                runCatching { instance.setPluginEnabled(plugin.id, shouldEnable) }
                    .onFailure { err -> log("Plugin enable sync failed (${plugin.id}): ${err.message}") }
            }
        }
        log("Vessel plugins synced: ${finalIds.size} (${finalIds.joinToString()})")
    }

    private fun defaultSourcePath(pluginId: String): String {
        val base = VesselRepositoryClient.ANTHOLOGY_REPO_URL.substringBefore("/repo.json")
        return "$base/plugins/$pluginId/manifest.json"
    }

    suspend fun getInstalledPlugins(): List<VesselPluginItem> = withContext(Dispatchers.IO) {
        val repo = repoClient.fetchAnthologyRepo().getOrNull()
        val allPlugins = repo?.plugins.orEmpty()
        val installedIds = repoClient.getInstalledPluginIds()
        val disabledIds = repoClient.getDisabledPluginIds()
        allPlugins.forEach { pluginNameCache[it.id] = it.name }

        allPlugins.map { p ->
            val installed = installedIds.contains(p.id)
            val enabled = installed && !disabledIds.contains(p.id)
            p.copy(isInstalled = installed, isEnabled = enabled)
        }
    }

    suspend fun installPlugin(pluginId: String): Boolean = withContext(Dispatchers.IO) {
        if (!isNativeEngineReady || core == null) initializeEngine()
        val c = core
        if (c == null || !isNativeEngineReady) {
            log("Plugin install failed ($pluginId): engine not ready")
            return@withContext false
        }
        val repo = repoClient.fetchAnthologyRepo().getOrNull()
        val sourcePath = repo?.plugins?.firstOrNull { it.id == pluginId }?.sourcePath?.takeIf { it.isNotBlank() }
            ?: defaultSourcePath(pluginId)
        val installResult = runCatching { c.installSourceJson(sourcePath, "anthology-vessel") }
        if (installResult.isFailure) {
            log("Plugin install failed ($pluginId): ${installResult.exceptionOrNull()?.message}")
            return@withContext false
        }
        repoClient.setPluginInstalled(pluginId, true)
        repoClient.setPluginEnabled(pluginId, true)
        runCatching { c.setPluginEnabled(pluginId, true) }
            .onFailure { err -> log("Plugin enable failed ($pluginId): ${err.message}") }
        log("Plugin installed: $pluginId -> ${installResult.getOrNull()}")
        true
    }

    suspend fun uninstallPlugin(pluginId: String): Boolean = withContext(Dispatchers.IO) {
        val c = core
        if (c != null && isNativeEngineReady) {
            val result = runCatching { c.uninstallPlugin(pluginId) }
            if (result.isFailure) {
                log("Plugin uninstall failed ($pluginId): ${result.exceptionOrNull()?.message}")
                return@withContext false
            }
        }
        repoClient.setPluginInstalled(pluginId, false)
        log("Plugin uninstalled: $pluginId")
        true
    }

    suspend fun setPluginEnabled(pluginId: String, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        val c = core
        if (c == null || !isNativeEngineReady) {
            log("Plugin enable change failed ($pluginId): engine not ready")
            return@withContext false
        }
        val result = runCatching { c.setPluginEnabled(pluginId, enabled) }
        if (result.isFailure) {
            log("Plugin enable change failed ($pluginId): ${result.exceptionOrNull()?.message}")
            return@withContext false
        }
        repoClient.setPluginEnabled(pluginId, enabled)
        log("Plugin enabled changed: $pluginId -> $enabled")
        true
    }

    suspend fun fetchHomeFeed(): List<VesselHomeShelf> = withContext(Dispatchers.IO) {
        if (!isNativeEngineReady || core == null) initializeEngine()
        val c = core
        if (c == null || !isNativeEngineReady) {
            throw IllegalStateException(
                engineInitError?.let { "Vessel motoru başlatılamadı: $it" }
                    ?: "Vessel motoru hazır değil. Lütfen tekrar deneyin."
            )
        }
        val enginePlugins = readEnginePlugins(c)
        var activePlugins = enginePlugins.filter { it.enabled }.map { it.id }
        if (activePlugins.isEmpty()) {
            syncDefaultPlugins(c)
            activePlugins = readEnginePlugins(c).filter { it.enabled }.map { it.id }
        }
        if (activePlugins.isEmpty()) {
            throw IllegalStateException("Etkin Vessel eklentisi yok. Eklentiler sekmesinden bir eklenti etkinleştirin.")
        }

        val jsonResult = try {
            c.getHomeFeedsJson(activePlugins)
        } catch (err: Throwable) {
            throw IllegalStateException("Katalog yüklenemedi: ${err.message ?: err.toString()}", err)
        }
        if (jsonResult.isBlank()) return@withContext emptyList()
        parseHomeFeedsJson(jsonResult)
            ?: throw IllegalStateException("Katalog verisi okunamadı.")
    }

    private fun parseHomeFeedsJson(rawJson: String): List<VesselHomeShelf>? = runCatching {
        val array = JSONArray(rawJson)
        val shelves = mutableListOf<VesselHomeShelf>()
        for (i in 0 until array.length()) {
            val pObj = array.optJSONObject(i) ?: continue
            val pluginId = pObj.optString("pluginId", "")
            val pluginName = pObj.optString("pluginName", pluginId)
            val secArr = pObj.optJSONArray("sections") ?: continue
            for (j in 0 until secArr.length()) {
                val secObj = secArr.optJSONObject(j) ?: continue
                val secId = secObj.optString("id", "$pluginId-$j")
                val secTitle = secObj.optString("title", "Bölüm")
                val itemArr = secObj.optJSONArray("items") ?: continue
                val items = mutableListOf<VesselMediaItem>()
                for (k in 0 until itemArr.length()) {
                    val itObj = itemArr.optJSONObject(k) ?: continue
                    val title = itObj.optString("title", "")
                    if (title.isBlank()) continue
                    items.add(
                        VesselMediaItem(
                            id = itObj.optString("nativeId", "").ifBlank { itObj.optString("id", "") },
                            title = title,
                            type = itObj.optString("type", "movie"),
                            isAnime = itObj.optBoolean("isAnime", false),
                            year = itObj.optInt("year", 0).takeIf { it > 0 },
                            poster = itObj.optString("poster", "").takeIf { it.isNotBlank() },
                            backdrop = itObj.optString("backdrop", "").takeIf { it.isNotBlank() },
                            rating = itObj.optDouble("rating").takeIf { !it.isNaN() }?.toFloat()?.takeIf { it > 0f },
                            pluginId = itObj.optString("pluginId").takeIf { it.isNotBlank() } ?: pluginId,
                            pluginName = pluginName
                        )
                    )
                }
                if (items.isNotEmpty()) {
                    shelves.add(VesselHomeShelf(id = secId, title = secTitle, pluginId = pluginId, pluginName = pluginName, items = items))
                }
            }
        }
        shelves
    }.getOrNull()

    suspend fun search(query: String, filterType: String? = null): List<VesselMediaItem> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()

        if (!isNativeEngineReady || core == null) initializeEngine()
        val c = core
        if (c == null || !isNativeEngineReady) {
            throw IllegalStateException(
                engineInitError?.let { "Vessel motoru başlatılamadı: $it" }
                    ?: "Vessel motoru hazır değil. Lütfen tekrar deneyin."
            )
        }

        var enginePlugins = readEnginePlugins(c)
        var activePlugins = enginePlugins.filter { it.enabled }.map { it.id }
        if (activePlugins.isEmpty()) {
            syncDefaultPlugins(c)
            enginePlugins = readEnginePlugins(c)
            activePlugins = enginePlugins.filter { it.enabled }.map { it.id }
        }
        if (activePlugins.isEmpty()) {
            throw IllegalStateException("Etkin Vessel eklentisi yok. Eklentiler sekmesinden bir eklenti etkinleştirin.")
        }

        val engineQuery = VesselSearchNormalizer.toEngineQuery(q)
        val searchId = try {
            c.searchStreams(engineQuery, null, 1u, activePlugins)
        } catch (err: Throwable) {
            throw IllegalStateException("Arama başlatılamadı: ${err.message ?: err.toString()}", err)
        }
        if (searchId.isBlank()) {
            throw IllegalStateException("Arama kimliği alınamadı.")
        }

        val pending = registerPendingSearch(searchId)
        val completed = withTimeoutOrNull(SEARCH_TIMEOUT_MS) { pending.completed.await() } != null
        unregisterPendingSearch(searchId)

        val rawItems = synchronized(searchLock) { pending.items.toList() }
        if (!completed && rawItems.isEmpty()) {
            throw IllegalStateException(
                "Arama zaman aşımına uğradı (${SEARCH_TIMEOUT_MS / 1000} sn). İnternet bağlantınızı ve eklentileri kontrol edin."
            )
        }

        val matched = rawItems
            .filter { VesselSearchNormalizer.matches(q, it.title) }
            .distinctBy { "${it.pluginId}:${it.id}" }

        if (filterType != null && filterType != "all") {
            matched.filter {
                when (filterType) {
                    "movie" -> it.type == "movie" && !it.isAnime
                    "series" -> it.type == "series" && !it.isAnime
                    "anime" -> it.isAnime || it.type == "anime"
                    else -> true
                }
            }
        } else {
            matched
        }
    }

    private fun registerPendingSearch(searchId: String): PendingSearch {
        val pending = PendingSearch()
        synchronized(searchLock) {
            bufferedEvents.remove(searchId)?.let { buf ->
                buf.items.forEach { pending.add(it) }
                if (buf.completed) pending.completed.complete(Unit)
            }
            pendingSearches[searchId] = pending
        }
        return pending
    }

    private fun unregisterPendingSearch(searchId: String) {
        synchronized(searchLock) {
            pendingSearches.remove(searchId)
        }
    }

    suspend fun getDetails(pluginId: String, nativeId: String): Result<VesselContentDetail> = withContext(Dispatchers.IO) {
        runCatching {
            if (!isNativeEngineReady || core == null) initializeEngine()
            val c = core
            if (c == null || !isNativeEngineReady) {
                throw IllegalStateException(
                    engineInitError?.let { "Vessel motoru başlatılamadı: $it" }
                        ?: "Vessel motoru hazır değil. Lütfen tekrar deneyin."
                )
            }
            val json = try {
                c.getDetailsJson(pluginId, nativeId, "tr")
            } catch (err: Throwable) {
                throw IllegalStateException("İçerik detayı alınamadı: ${err.message ?: err.toString()}", err)
            }
            if (json.isBlank()) throw IllegalStateException("İçerik detayı bulunamadı.")
            parseDetailJson(json, pluginId)
                ?: throw IllegalStateException("İçerik detayı okunamadı.")
        }
    }

    private fun parseDetailJson(raw: String, pluginId: String): VesselContentDetail? = runCatching {
        val root = JSONObject(raw)
        val seasons = mutableListOf<VesselSeason>()
        root.optJSONArray("seasons")?.let { sArr ->
            for (i in 0 until sArr.length()) {
                val sObj = sArr.optJSONObject(i) ?: continue
                seasons.add(VesselSeason(season = sObj.optInt("season", 1), title = sObj.optString("title", null), episodeCount = sObj.optInt("episodeCount").takeIf { it > 0 }))
            }
        }
        val episodes = mutableListOf<VesselEpisode>()
        root.optJSONArray("episodes")?.let { eArr ->
            for (i in 0 until eArr.length()) {
                val eObj = eArr.optJSONObject(i) ?: continue
                episodes.add(
                    VesselEpisode(
                        streamId = eObj.optString("streamId", eObj.optString("id", "")),
                        season = eObj.optInt("season", 1),
                        episode = eObj.optInt("episode", i + 1),
                        title = eObj.optString("title", null),
                        thumbnail = eObj.optString("thumbnail", null),
                        overview = eObj.optString("overview", null)
                    )
                )
            }
        }
        VesselContentDetail(
            nativeId = root.optString("nativeId", ""),
            pluginId = pluginId,
            pluginName = pluginNameCache[pluginId] ?: pluginId,
            title = root.optString("title", ""),
            type = root.optString("type", "movie"),
            isAnime = root.optBoolean("isAnime", false),
            year = root.optInt("year", 0).takeIf { it > 0 },
            synopsis = root.optString("synopsis", null),
            poster = root.optString("poster", null),
            backdrop = root.optString("backdrop", null),
            rating = root.optDouble("rating").takeIf { !it.isNaN() }?.toFloat()?.takeIf { it > 0f },
            genres = emptyList(),
            seasons = seasons,
            episodes = episodes
        )
    }.getOrNull()

    suspend fun getStreams(pluginId: String, streamId: String): Result<List<VesselStreamLink>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!isNativeEngineReady || core == null) initializeEngine()
            val c = core
            if (c == null || !isNativeEngineReady) {
                throw IllegalStateException(
                    engineInitError?.let { "Vessel motoru başlatılamadı: $it" }
                        ?: "Vessel motoru hazır değil. Lütfen tekrar deneyin."
                )
            }
            val json = try {
                c.getStreamsJson(pluginId, streamId)
            } catch (err: Throwable) {
                throw IllegalStateException("Yayın akışları alınamadı: ${err.message ?: err.toString()}", err)
            }
            val parsed = if (json.isBlank()) emptyList() else parseStreamsJson(json, pluginId)
            if (parsed.isEmpty()) {
                throw IllegalStateException("Bu içerik için oynatılabilir yayın akışı bulunamadı.")
            }
            parsed
        }
    }

    private fun parseStreamsJson(raw: String, pluginId: String): List<VesselStreamLink> = runCatching {
        val root = JSONObject(raw)
        val streamsArr = root.optJSONArray("streams") ?: JSONArray()
        val subsArr = root.optJSONArray("subtitles") ?: JSONArray()
        val subtitles = mutableListOf<VesselSubtitle>()
        for (i in 0 until subsArr.length()) {
            val subObj = subsArr.optJSONObject(i) ?: continue
            val src = subObj.optJSONObject("source")
            val subUrl = src?.optString("url", "").orEmpty()
            if (subUrl.isNotBlank()) {
                subtitles.add(
                    VesselSubtitle(
                        lang = subObj.optString("lang", "tr"),
                        label = subObj.optString("label", "Türkçe"),
                        url = subUrl
                    )
                )
            }
        }

        val list = mutableListOf<VesselStreamLink>()
        for (i in 0 until streamsArr.length()) {
            val sObj = streamsArr.optJSONObject(i) ?: continue
            val url = sObj.optString("url", "")
            if (url.isBlank()) continue
            val label = sObj.optString("label", "Kaynak ${i + 1}")
            val quality = sObj.optString("quality", null)
            val lang = sObj.optString("language", "tr")
            val kind = sObj.optString("kind", "auto")

            val headers = mutableMapOf<String, String>()
            sObj.optJSONObject("headers")?.let { hObj ->
                for (k in hObj.keys()) {
                    headers[k] = hObj.optString(k)
                }
            }

            list.add(
                VesselStreamLink(
                    url = url,
                    quality = quality,
                    label = label,
                    kind = kind,
                    language = lang,
                    headers = headers,
                    subtitles = subtitles,
                    pluginId = pluginId
                )
            )
        }
        list
    }.getOrDefault(emptyList())

    suspend fun fetchLiveTv(): Result<List<VesselLiveCategory>> = withContext(Dispatchers.IO) {
        repoClient.fetchLiveTvChannels().map { channels ->
            val byGroup = channels.groupBy { it.group }
            byGroup.map { (group, chs) ->
                VesselLiveCategory(
                    title = group,
                    count = chs.size,
                    channels = chs
                )
            }
        }
    }

    companion object {
        private const val SEARCH_TIMEOUT_MS = 20_000L
    }
}
