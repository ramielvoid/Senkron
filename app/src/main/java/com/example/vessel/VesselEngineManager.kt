package com.example.vessel

import android.content.Context
import android.util.Log
import dev.falsis.vessel.VesselApp
import dev.falsis.vessel.data.AndroidSecretBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import uniffi.vessel_ffi.EngineEventListener
import uniffi.vessel_ffi.VesselMobileCore
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class VesselEngineManager(
    private val context: Context,
    val repoClient: VesselRepositoryClient = VesselRepositoryClient(context)
) {
    /**
     * All native (UniFFI/JNA) calls run on this dedicated pool, never on the main thread
     * and never on an arbitrary coroutine dispatcher thread. The pool also serializes
     * access to the engine enough to avoid concurrent initialization crashes.
     */
    private val engineDispatcher = Executors.newFixedThreadPool(4) { runnable ->
        Thread(runnable, "vessel-engine").apply { isDaemon = true }
    }.asCoroutineDispatcher()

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

    private class PendingSearch(private val expectedPlugins: Set<String>) {
        val items = mutableListOf<VesselMediaItem>()
        val seen = mutableSetOf<String>()
        val errors = mutableListOf<String>()
        val completedPlugins = mutableSetOf<String>()
        val completed = CompletableDeferred<Unit>()

        fun add(item: VesselMediaItem) {
            val key = "${item.pluginId}:${item.id}:${item.title}"
            if (seen.add(key)) items.add(item)
        }

        @Synchronized
        fun markCompleted(pluginId: String) {
            if (pluginId.isBlank() || expectedPlugins.isEmpty()) {
                completed.complete(Unit)
                return
            }
            completedPlugins.add(pluginId)
            if (completedPlugins.containsAll(expectedPlugins)) {
                completed.complete(Unit)
            }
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
        installCrashLogger()
        scope.launch {
            try {
                initializeEngine()
            } catch (err: Throwable) {
                log("Background engine initialization failed: ${err.message ?: err.toString()}")
            }
        }
    }

    private fun log(message: String) {
        synchronized(engineLogs) {
            if (engineLogs.size > 200) engineLogs.removeAt(0)
            engineLogs.add("[Vessel] $message")
        }
        runCatching { Log.i("VesselEngineManager", message) }
    }

    fun getLogs(): List<String> {
        val base = synchronized(engineLogs) { engineLogs.toList() }
        val crashes = crashLogs.toList()
        return if (crashes.isEmpty()) base else base + crashes
    }

    /**
     * Public entry point. Always runs on the dedicated engine dispatcher and
     * catches every failure so the UI shows a message instead of crashing.
     */
    suspend fun initializeEngine(): Boolean = withContext(engineDispatcher) {
        try {
            initMutex.withLock {
                initializeEngineLocked()
            }
        } catch (err: CancellationException) {
            throw err
        } catch (err: Throwable) {
            engineInitError = err.message ?: err.toString()
            log("Engine initialization error: ${engineInitError}")
            isNativeEngineReady = false
            false
        }
    }

    /** Must be called on [engineDispatcher] while holding [initMutex]. */
    private suspend fun initializeEngineLocked(): Boolean {
        if (isNativeEngineReady && core != null) return true
        try {
            log("Initializing Vessel native platform TLS verifier...")
            VesselApp.initNativeTls(context.applicationContext)

            val rootDir = File(context.filesDir, "vessel_root").apply { mkdirs() }
            val dataDir = File(context.filesDir, "vessel_data").apply { mkdirs() }
            val secretBridge = AndroidSecretBridge(context)

            val listener = object : EngineEventListener {
                override fun onEventJson(eventJson: String) {
                    // Never throw across the Rust/JNA callback boundary.
                    try {
                        handleEngineEvent(eventJson)
                    } catch (err: Throwable) {
                        runCatching { log("Event handler error: ${err.message ?: err.toString()}") }
                    }
                }
            }

            log("Opening VesselMobileCore (rootDir=${rootDir.absolutePath})...")
            val instance = VesselMobileCore.open(
                rootDir = rootDir.absolutePath,
                dataDir = dataDir.absolutePath,
                listener = listener,
                secretBridge = secretBridge
            )

            runCatching {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                val memInfo = android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
                val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
                instance.configureDeviceMemory(totalRamMb.toULong(), false)
            }.onFailure { err -> log("Memory configuration failed: ${err.message}") }

            core = instance
            isNativeEngineReady = true
            engineInitError = null
            runCatching { log("Vessel native core opened successfully! Proxy: ${instance.proxyBaseUrl()}") }

            // Ensure Anthology-Vessel repository is resolved in core
            runCatching {
                instance.resolveSourceJson(VesselRepositoryClient.ANTHOLOGY_REPO_URL)
            }.onFailure { err ->
                log("Repository resolve failed: ${err.message}")
            }

            // Install missing default plugins and sync enabled state
            try {
                syncDefaultPlugins(instance)
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                log("Default plugin sync failed: ${err.message ?: err.toString()}")
            }
            return true
        } catch (err: UnsatisfiedLinkError) {
            engineInitError = "Vessel native engine kütüphanesi bu platformda yüklenemedi: ${err.message}"
            log("Native library not loaded (unsupported ABI?): ${err.message}")
            isNativeEngineReady = false
            return false
        } catch (err: Throwable) {
            engineInitError = err.message ?: err.toString()
            log("Engine initialization error: ${err.message ?: err.toString()}")
            isNativeEngineReady = false
            return false
        }
    }

    private fun handleEngineEvent(eventJson: String) {
        val obj = runCatching { JSONObject(eventJson) }.getOrNull() ?: return
        val type = obj.safeString("type") ?: return
        when (type) {
            "search_partial_result" -> {
                val searchId = obj.safeString("searchId") ?: return
                val pluginId = obj.safeString("pluginId").orEmpty()
                val pluginName = pluginNameCache[pluginId]?.takeIf { it.isNotBlank() } ?: pluginId
                val items = parseEventItems(obj.optJSONArray("items"), pluginId, pluginName)
                val errorMsg = obj.safeString("errorMsg")
                val progress = obj.safeNumber("progress")
                synchronized(searchLock) {
                    val pending = pendingSearches[searchId]
                    if (pending != null) {
                        items.forEach { pending.add(it) }
                        if (errorMsg != null) pending.errors.add("$pluginId: $errorMsg")
                    } else {
                        val buf = bufferedEvents.getOrPut(searchId) { BufferedEvents() }
                        items.forEach { buf.items.add(it) }
                        while (bufferedEvents.size > 32) {
                            val oldest = bufferedEvents.keys.firstOrNull() ?: break
                            bufferedEvents.remove(oldest)
                        }
                    }
                }
                if (items.isNotEmpty() || errorMsg != null) {
                    log(
                        "Search partial: $searchId plugin=${pluginId.ifBlank { "?" }} items=${items.size}" +
                            (errorMsg?.let { " error=$it" } ?: "") +
                            (progress?.let { " progress=$it" } ?: "")
                    )
                }
            }
            "search_completed" -> {
                val searchId = obj.safeString("searchId") ?: return
                val pluginId = obj.safeString("pluginId").orEmpty()
                val errorMsg = obj.safeString("errorMsg")
                synchronized(searchLock) {
                    val pending = pendingSearches[searchId]
                    if (pending != null) {
                        if (errorMsg != null) pending.errors.add("${pluginId.ifBlank { "engine" }}: $errorMsg")
                        pending.markCompleted(pluginId)
                    } else {
                        val buf = bufferedEvents.getOrPut(searchId) { BufferedEvents() }
                        if (errorMsg != null) log("Search completed with error ($searchId): $errorMsg")
                        buf.completed = true
                    }
                }
                log("Search completed: $searchId" + (pluginId.takeIf { it.isNotBlank() }?.let { " plugin=$it" } ?: ""))
            }
            "plugin_log" -> {
                val level = obj.safeString("level").orEmpty()
                if (level.equals("error", ignoreCase = true) || level.equals("warn", ignoreCase = true)) {
                    log("Plugin ${obj.safeString("pluginId") ?: "?"} [$level]: ${obj.safeString("message") ?: ""}")
                }
            }
        }
    }

    private fun parseEventItems(array: JSONArray?, eventPluginId: String, eventPluginName: String): List<VesselMediaItem> {
        if (array == null) return emptyList()
        val list = mutableListOf<VesselMediaItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            parseMediaItem(obj, eventPluginId, eventPluginName)?.let { list.add(it) }
        }
        return list
    }

    private fun parseMediaItem(obj: JSONObject, defaultPluginId: String, defaultPluginName: String): VesselMediaItem? {
        val pluginId = obj.safeString("pluginId") ?: defaultPluginId
        val pluginName = pluginNameCache[pluginId]?.takeIf { it.isNotBlank() }
            ?: obj.safeString("pluginName")
            ?: defaultPluginName
        val title = obj.safeString("title") ?: return null
        val id = obj.safeString("nativeId") ?: obj.safeString("id") ?: obj.safeString("streamId") ?: ""
        val type = obj.safeString("type") ?: obj.safeString("mediaType") ?: "movie"
        val year = obj.safeInt("year")?.takeIf { it > 0 }
        val rating = obj.safeDouble("rating")?.takeIf { it > 0.0 }?.toFloat()
        return VesselMediaItem(
            id = id,
            title = title,
            type = type.lowercase(),
            isAnime = obj.optBoolean("isAnime", false) || type.equals("anime", ignoreCase = true),
            year = year,
            poster = obj.safeString("poster") ?: obj.safeString("posterUrl"),
            backdrop = obj.safeString("backdrop") ?: obj.safeString("backdropUrl"),
            rating = rating,
            pluginId = pluginId,
            pluginName = pluginName
        )
    }

    private fun readEnginePlugins(instance: VesselMobileCore): List<EnginePluginInfo> {
        val raw = try {
            instance.listPluginsJson()
        } catch (err: Throwable) {
            log("listPluginsJson failed: ${err.message ?: err.toString()}")
            return emptyList()
        }
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val list = mutableListOf<EnginePluginInfo>()
            for (i in 0 until array.length()) {
                val entry = array.optJSONObject(i) ?: continue
                val manifest = entry.optJSONObject("manifest") ?: entry
                val id = manifest.safeString("id")?.trim().orEmpty()
                if (id.isEmpty()) continue
                val name = manifest.safeString("name")?.ifBlank { id } ?: id
                list.add(EnginePluginInfo(id = id, name = name, enabled = entry.optBoolean("enabled", true)))
            }
            list
        }.getOrElse { err ->
            log("Plugin list parse error: ${err.message ?: err.toString()}")
            emptyList()
        }
    }

    private suspend fun syncDefaultPlugins(instance: VesselMobileCore) {
        val enginePlugins = readEnginePlugins(instance)
        enginePlugins.forEach { pluginNameCache[it.id] = it.name }
        val engineIds = enginePlugins.map { it.id }.toMutableSet()

        val repo = try {
            repoClient.fetchAnthologyRepo().getOrNull()
        } catch (err: Throwable) {
            log("Anthology repository alınamadı: ${err.message}")
            null
        }
        if (repo != null) {
            repo.plugins.forEach { pluginNameCache[it.id] = it.name }
        } else {
            log("Anthology repository alınamadı; varsayılan eklentiler kurulamayabilir.")
        }

        val missingDefaults = VesselRepositoryClient.DEFAULT_INSTALLED.filterNot { it in engineIds }
        for (id in missingDefaults) {
            val sourcePath = repo?.plugins?.firstOrNull { it.id == id }?.sourcePath?.takeIf { it.isNotBlank() }
                ?: defaultSourcePath(id)
            try {
                val result = instance.installSourceJson(sourcePath, "anthology-vessel")
                log("Default plugin installed: $id -> $result")
                engineIds.add(id)
            } catch (err: Throwable) {
                log("Default plugin install failed ($id): ${err.message ?: err.toString()}")
            }
        }

        val finalPlugins = readEnginePlugins(instance).ifEmpty { enginePlugins }
        finalPlugins.forEach { pluginNameCache[it.id] = it.name }
        val finalIds = finalPlugins.map { it.id }.toSet()
        runCatching { repoClient.setInstalledPluginIds(finalIds) }

        val disabled = repoClient.getDisabledPluginIds()
        finalPlugins.forEach { plugin ->
            val shouldEnable = !disabled.contains(plugin.id)
            if (plugin.enabled != shouldEnable) {
                try {
                    instance.setPluginEnabled(plugin.id, shouldEnable)
                } catch (err: Throwable) {
                    log("Plugin enable sync failed (${plugin.id}): ${err.message}")
                }
            }
        }
        log("Vessel plugins synced: ${finalIds.size} (${finalIds.joinToString()})")
    }

    private fun defaultSourcePath(pluginId: String): String {
        val base = VesselRepositoryClient.ANTHOLOGY_REPO_URL.substringBefore("/repo.json")
        return "$base/plugins/$pluginId/manifest.json"
    }

    /** Ensures the engine is ready and returns the core. Runs on [engineDispatcher]. */
    private suspend fun ensureReadyCore(): VesselMobileCore = withContext(engineDispatcher) {
        if (!isNativeEngineReady || core == null) {
            initMutex.withLock {
                if (!isNativeEngineReady || core == null) initializeEngineLocked()
            }
        }
        val c = core
        if (c == null || !isNativeEngineReady) {
            throw IllegalStateException(
                engineInitError?.let { "Vessel motoru başlatılamadı: $it" }
                    ?: "Vessel motoru hazır değil. Lütfen tekrar deneyin."
            )
        }
        c
    }

    private suspend fun ensureActivePlugins(c: VesselMobileCore): List<EnginePluginInfo> {
        var enginePlugins = withContext(engineDispatcher) { readEnginePlugins(c) }
        var active = enginePlugins.filter { it.enabled }
        if (active.isEmpty()) {
            try {
                withContext(engineDispatcher) { syncDefaultPlugins(c) }
            } catch (err: Throwable) {
                log("syncDefaultPlugins during use failed: ${err.message}")
            }
            enginePlugins = withContext(engineDispatcher) { readEnginePlugins(c) }
            active = enginePlugins.filter { it.enabled }
        }
        if (active.isEmpty()) {
            throw IllegalStateException("Etkin Vessel eklentisi yok. Eklentiler sekmesinden bir eklenti etkinleştirin.")
        }
        return active
    }

    suspend fun getInstalledPlugins(): List<VesselPluginItem> = withContext(Dispatchers.IO) {
        try {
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
        } catch (err: Throwable) {
            log("getInstalledPlugins failed: ${err.message ?: err.toString()}")
            emptyList()
        }
    }

    suspend fun installPlugin(pluginId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val c = ensureReadyCore()
            val repo = repoClient.fetchAnthologyRepo().getOrNull()
            val sourcePath = repo?.plugins?.firstOrNull { it.id == pluginId }?.sourcePath?.takeIf { it.isNotBlank() }
                ?: defaultSourcePath(pluginId)
            val installResult = runCatching {
                withContext(engineDispatcher) { c.installSourceJson(sourcePath, "anthology-vessel") }
            }
            if (installResult.isFailure) {
                log("Plugin install failed ($pluginId): ${installResult.exceptionOrNull()?.message}")
                return@withContext false
            }
            repoClient.setPluginInstalled(pluginId, true)
            repoClient.setPluginEnabled(pluginId, true)
            runCatching {
                withContext(engineDispatcher) { c.setPluginEnabled(pluginId, true) }
            }.onFailure { err -> log("Plugin enable failed ($pluginId): ${err.message}") }
            log("Plugin installed: $pluginId -> ${installResult.getOrNull()}")
            true
        } catch (err: CancellationException) {
            throw err
        } catch (err: Throwable) {
            log("Plugin install error ($pluginId): ${err.message ?: err.toString()}")
            false
        }
    }

    suspend fun uninstallPlugin(pluginId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val c = core
            if (c != null && isNativeEngineReady) {
                val result = runCatching {
                    withContext(engineDispatcher) { c.uninstallPlugin(pluginId) }
                }
                if (result.isFailure) {
                    log("Plugin uninstall failed ($pluginId): ${result.exceptionOrNull()?.message}")
                    return@withContext false
                }
            }
            repoClient.setPluginInstalled(pluginId, false)
            log("Plugin uninstalled: $pluginId")
            true
        } catch (err: CancellationException) {
            throw err
        } catch (err: Throwable) {
            log("Plugin uninstall error ($pluginId): ${err.message ?: err.toString()}")
            false
        }
    }

    suspend fun setPluginEnabled(pluginId: String, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        try {
            val c = core
            if (c == null || !isNativeEngineReady) {
                log("Plugin enable change failed ($pluginId): engine not ready")
                return@withContext false
            }
            val result = runCatching {
                withContext(engineDispatcher) { c.setPluginEnabled(pluginId, enabled) }
            }
            if (result.isFailure) {
                log("Plugin enable change failed ($pluginId): ${result.exceptionOrNull()?.message}")
                return@withContext false
            }
            repoClient.setPluginEnabled(pluginId, enabled)
            log("Plugin enabled changed: $pluginId -> $enabled")
            true
        } catch (err: CancellationException) {
            throw err
        } catch (err: Throwable) {
            log("Plugin enable change error ($pluginId): ${err.message ?: err.toString()}")
            false
        }
    }

    suspend fun fetchHomeFeed(): List<VesselHomeShelf> = withContext(Dispatchers.IO) {
        try {
            val c = ensureReadyCore()
            val activePlugins = ensureActivePlugins(c).map { it.id }
            val jsonResult = try {
                withContext(engineDispatcher) { c.getHomeFeedsJson(activePlugins) }
            } catch (err: Throwable) {
                throw IllegalStateException("Katalog yüklenemedi: ${err.message ?: err.toString()}", err)
            }
            if (jsonResult.isBlank()) return@withContext emptyList()
            parseHomeFeedsJson(jsonResult)
                ?: throw IllegalStateException("Katalog verisi okunamadı.")
        } catch (err: CancellationException) {
            throw err
        } catch (err: Throwable) {
            log("fetchHomeFeed failed: ${err.message ?: err.toString()}")
            throw err
        }
    }

    private fun parseHomeFeedsJson(rawJson: String): List<VesselHomeShelf>? = runCatching {
        val array = JSONArray(rawJson)
        val shelves = mutableListOf<VesselHomeShelf>()
        for (i in 0 until array.length()) {
            val pObj = array.optJSONObject(i) ?: continue
            val pluginId = pObj.safeString("pluginId").orEmpty()
            val pluginName = pObj.safeString("pluginName") ?: pluginId
            val secArr = pObj.optJSONArray("sections") ?: continue
            for (j in 0 until secArr.length()) {
                val secObj = secArr.optJSONObject(j) ?: continue
                val secId = secObj.safeString("id") ?: "$pluginId-$j"
                val secTitle = secObj.safeString("title") ?: "Bölüm"
                val itemArr = secObj.optJSONArray("items") ?: continue
                val items = mutableListOf<VesselMediaItem>()
                for (k in 0 until itemArr.length()) {
                    val itObj = itemArr.optJSONObject(k) ?: continue
                    parseMediaItem(itObj, pluginId, pluginName)?.let { items.add(it) }
                }
                if (items.isNotEmpty()) {
                    shelves.add(VesselHomeShelf(id = secId, title = secTitle, pluginId = pluginId, pluginName = pluginName, items = items))
                }
            }
        }
        shelves
    }.getOrElse { err ->
        log("parseHomeFeedsJson failed: ${err.message ?: err.toString()}")
        null
    }

    /**
     * Robust search: tries every active plugin's synchronous search endpoint with
     * multiple query variants (exact, Turkish-normalized, ASCII-folded, tokens),
     * merges and filters the results. Falls back to the engine's streaming search
     * events if the direct path returns nothing. When no result is found, throws an
     * error that names the sources and the errors collected, so the UI never shows a
     * silent empty list.
     */
    suspend fun search(query: String, filterType: String? = null): List<VesselMediaItem> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()

        try {
            val c = ensureReadyCore()
            val activePlugins = ensureActivePlugins(c)
            val activeIds = activePlugins.map { it.id }
            val pluginLabels = activePlugins.associate { it.id to (pluginNameCache[it.id]?.takeIf { n -> n.isNotBlank() } ?: it.name) }
            val variants = VesselSearchNormalizer.buildQueryVariants(q)
            val candidates = mutableListOf<Pair<String, VesselMediaItem>>()
            val sourceErrors = ConcurrentHashMap<String, String>()
            val syncOkCalls = AtomicInteger(0)
            val syncItemCount = AtomicInteger(0)

            log("Search start: query=\"$q\" variants=${variants.joinToString(" | ")} plugins=${activeIds.joinToString()}")

            // 1) Direct per-plugin synchronous search on the engine dispatcher.
            val syncPhase = withTimeoutOrNull(SYNC_PHASE_TIMEOUT_MS) {
                coroutineScope {
                    val jobs = variants.flatMap { variant ->
                        activePlugins.map { plugin ->
                            async(engineDispatcher) {
                                try {
                                    val json = c.searchPluginSyncJson(plugin.id, variant, 1u)
                                    val items = parseSyncSearchJson(json, plugin.id, pluginLabels[plugin.id] ?: plugin.name)
                                    syncOkCalls.incrementAndGet()
                                    if (items.isNotEmpty()) syncItemCount.addAndGet(items.size)
                                    items.map { variant to it }
                                } catch (err: Throwable) {
                                    if (err is CancellationException) throw err
                                    sourceErrors[plugin.id] = "plugin=${plugin.id}: ${err.message ?: err.toString()}"
                                    runCatching { log("Sync search failed plugin=${plugin.id} variant=\"$variant\": ${err.message ?: err.toString()}") }
                                    emptyList()
                                }
                            }
                        }
                    }
                    jobs.awaitAll().flatten()
                }
            }
            if (syncPhase == null) {
                sourceErrors["engine"] = "engine: senkron arama zaman aşımına uğradı (${SYNC_PHASE_TIMEOUT_MS / 1000} sn)"
                log("Sync search phase timed out")
            } else {
                candidates.addAll(syncPhase)
            }
            log("Sync search finished: calls=${syncOkCalls.get()} rawItems=${syncItemCount.get()} candidates=${candidates.size} errors=${sourceErrors.size}")

            // 2) Fallback to engine streaming search if the direct path returned nothing.
            if (candidates.isEmpty()) {
                log("Direct search returned no results; falling back to streaming search")
                val streamCandidates = searchViaStreaming(c, q, variants, activePlugins, pluginLabels, sourceErrors)
                candidates.addAll(streamCandidates)
            }

            val merged = VesselSearchMerger.merge(q, candidates)
            val filtered = if (filterType != null && filterType != "all") {
                merged.filter {
                    when (filterType) {
                        "movie" -> it.type == "movie" && !it.isAnime
                        "series" -> it.type == "series" && !it.isAnime
                        "anime" -> it.isAnime || it.type == "anime"
                        else -> true
                    }
                }
            } else {
                merged
            }

            if (filtered.isEmpty()) {
                val sources = pluginLabels.entries.joinToString(", ") { "${it.value} (${it.key})" }
                val errText = if (sourceErrors.isEmpty()) {
                    "Eklentiler sorgu için sonuç döndürmedi."
                } else {
                    "Kaynak hataları: " + sourceErrors.values.joinToString("; ")
                }
                val detail = "Arama sonucu bulunamadı: \"$q\". Denenen sorgular: ${variants.joinToString(", ")}. " +
                    "Kaynaklar: [$sources]. $errText"
                log("Search empty: $detail")
                throw IllegalStateException(detail)
            }
            log("Search done: query=\"$q\" results=${filtered.size}")
            filtered
        } catch (err: CancellationException) {
            throw err
        } catch (err: IllegalStateException) {
            throw err
        } catch (err: Throwable) {
            val message = "Arama sırasında hata: ${err.message ?: err.toString()}"
            log(message)
            throw IllegalStateException(message, err)
        }
    }

    private suspend fun searchViaStreaming(
        c: VesselMobileCore,
        query: String,
        variants: List<String>,
        activePlugins: List<EnginePluginInfo>,
        pluginLabels: Map<String, String>,
        sourceErrors: ConcurrentHashMap<String, String>
    ): List<Pair<String, VesselMediaItem>> {
        val collected = mutableListOf<Pair<String, VesselMediaItem>>()
        val activeIds = activePlugins.map { it.id }.toSet()
        for (variant in variants) {
            val searchId = try {
                withContext(engineDispatcher) { c.searchStreams(variant, null, 1u, activePlugins.map { it.id }) }
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
                sourceErrors["stream"] = "stream: ${err.message ?: err.toString()}"
                log("Streaming search start failed variant=\"$variant\": ${err.message ?: err.toString()}")
                continue
            }
            if (searchId.isBlank()) continue
            val pending = registerPendingSearch(searchId, activeIds)
            val completed = try {
                withTimeoutOrNull(STREAM_TIMEOUT_MS) { pending.completed.await() } != null
            } finally {
                unregisterPendingSearch(searchId)
            }
            val items = synchronized(searchLock) { pending.items.toList() }
            val errors = synchronized(searchLock) { pending.errors.toList() }
            errors.forEach { sourceErrors["stream:$variant:$it"] = "stream($variant): $it" }
            if (!completed && items.isEmpty()) {
                log("Streaming search timeout for variant=\"$variant\"")
            }
            if (items.isNotEmpty()) {
                log("Streaming search variant=\"$variant\" items=${items.size}")
                items.forEach { collected.add(variant to it) }
                break
            }
        }
        return collected
    }

    private fun registerPendingSearch(searchId: String, expectedPlugins: Set<String>): PendingSearch {
        val pending = PendingSearch(expectedPlugins)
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

    /**
     * Parses whatever JSON shape `searchPluginSyncJson` returns: a plain array of items,
     * an object with `items`/`results`/`streams`, or nested plugin result groups.
     */
    private fun parseSyncSearchJson(raw: String, pluginId: String, pluginName: String): List<VesselMediaItem> {
        if (raw.isBlank()) return emptyList()
        val out = mutableListOf<VesselMediaItem>()
        try {
            val tokenizer = JSONTokener(raw)
            val root = tokenizer.nextValue() ?: return emptyList()
            collectSearchItems(root, pluginId, pluginName, out, 0)
        } catch (err: Throwable) {
            log("parseSyncSearchJson failed plugin=$pluginId: ${err.message ?: err.toString()}")
        }
        return out
    }

    private fun collectSearchItems(
        node: Any?,
        defaultPluginId: String,
        defaultPluginName: String,
        out: MutableList<VesselMediaItem>,
        depth: Int
    ) {
        if (node == null || depth > 6) return
        when (node) {
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val child = node.opt(i)
                    if (child is JSONObject) {
                        val item = parseMediaItem(child, defaultPluginId, defaultPluginName)
                        if (item != null) {
                            out.add(item)
                        } else {
                            collectSearchItems(child, defaultPluginId, defaultPluginName, out, depth + 1)
                        }
                    } else if (child is JSONArray) {
                        collectSearchItems(child, defaultPluginId, defaultPluginName, out, depth + 1)
                    }
                }
            }
            is JSONObject -> {
                // Prefer known result arrays first, then walk every other value.
                listOf("items", "results", "streams", "data").forEach { key ->
                    val v = node.opt(key)
                    if (v is JSONArray || v is JSONObject) {
                        collectSearchItems(v, defaultPluginId, defaultPluginName, out, depth + 1)
                    }
                }
                val iterator = node.keys()
                while (iterator.hasNext()) {
                    val key = iterator.next()
                    if (key in listOf("items", "results", "streams", "data")) continue
                    val v = node.opt(key)
                    if (v is JSONArray || v is JSONObject) {
                        collectSearchItems(v, defaultPluginId, defaultPluginName, out, depth + 1)
                    }
                }
            }
        }
    }

    suspend fun getDetails(pluginId: String, nativeId: String): Result<VesselContentDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val c = ensureReadyCore()
            val json = try {
                withContext(engineDispatcher) { c.getDetailsJson(pluginId, nativeId, "tr") }
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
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
                seasons.add(
                    VesselSeason(
                        season = sObj.safeInt("season") ?: 1,
                        title = sObj.safeString("title"),
                        episodeCount = sObj.safeInt("episodeCount")?.takeIf { it > 0 }
                    )
                )
            }
        }
        val episodes = mutableListOf<VesselEpisode>()
        root.optJSONArray("episodes")?.let { eArr ->
            for (i in 0 until eArr.length()) {
                val eObj = eArr.optJSONObject(i) ?: continue
                episodes.add(
                    VesselEpisode(
                        streamId = eObj.safeString("streamId") ?: eObj.safeString("id") ?: "",
                        season = eObj.safeInt("season") ?: 1,
                        episode = eObj.safeInt("episode") ?: (i + 1),
                        title = eObj.safeString("title"),
                        thumbnail = eObj.safeString("thumbnail"),
                        overview = eObj.safeString("overview")
                    )
                )
            }
        }
        VesselContentDetail(
            nativeId = root.safeString("nativeId") ?: root.safeString("id") ?: "",
            pluginId = pluginId,
            pluginName = pluginNameCache[pluginId] ?: pluginId,
            title = root.safeString("title") ?: "",
            type = root.safeString("type") ?: "movie",
            isAnime = root.optBoolean("isAnime", false),
            year = root.safeInt("year")?.takeIf { it > 0 },
            synopsis = root.safeString("synopsis"),
            poster = root.safeString("poster") ?: root.safeString("posterUrl"),
            backdrop = root.safeString("backdrop") ?: root.safeString("backdropUrl"),
            rating = root.safeDouble("rating")?.takeIf { it > 0.0 }?.toFloat(),
            genres = emptyList(),
            seasons = seasons,
            episodes = episodes
        )
    }.getOrElse { err ->
        log("parseDetailJson failed ($pluginId): ${err.message ?: err.toString()}")
        null
    }

    suspend fun getStreams(pluginId: String, streamId: String): Result<List<VesselStreamLink>> = withContext(Dispatchers.IO) {
        runCatching {
            val c = ensureReadyCore()
            val json = try {
                withContext(engineDispatcher) { c.getStreamsJson(pluginId, streamId) }
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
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
            val subUrl = src?.safeString("url") ?: ""
            if (subUrl.isNotBlank()) {
                subtitles.add(
                    VesselSubtitle(
                        lang = subObj.safeString("lang") ?: "tr",
                        label = subObj.safeString("label") ?: "Türkçe",
                        url = subUrl
                    )
                )
            }
        }

        val list = mutableListOf<VesselStreamLink>()
        for (i in 0 until streamsArr.length()) {
            val sObj = streamsArr.optJSONObject(i) ?: continue
            val url = sObj.safeString("url") ?: continue
            val label = sObj.safeString("label") ?: "Kaynak ${i + 1}"
            val quality = sObj.safeString("quality")
            val lang = sObj.safeString("language") ?: "tr"
            val kind = sObj.safeString("kind") ?: "auto"

            val headers = mutableMapOf<String, String>()
            sObj.optJSONObject("headers")?.let { hObj ->
                val keys = hObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    hObj.safeString(k)?.let { headers[k] = it }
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
    }.getOrElse { err ->
        log("parseStreamsJson failed ($pluginId): ${err.message ?: err.toString()}")
        emptyList()
    }

    suspend fun fetchLiveTv(): Result<List<VesselLiveCategory>> = withContext(Dispatchers.IO) {
        try {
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
        } catch (err: Throwable) {
            if (err is CancellationException) throw err
            log("fetchLiveTv failed: ${err.message ?: err.toString()}")
            Result.failure(err)
        }
    }

    companion object {
        private const val SEARCH_TIMEOUT_MS = 20_000L
        private const val SYNC_PHASE_TIMEOUT_MS = 25_000L
        private const val STREAM_TIMEOUT_MS = 10_000L

        private val crashLogs = ConcurrentLinkedQueue<String>()
        private val crashHandlerInstalled = AtomicBoolean(false)

        @Volatile
        private var instance: VesselEngineManager? = null

        /** Shared engine instance: prevents opening several native cores / event listeners. */
        fun getInstance(context: Context): VesselEngineManager {
            val existing = instance
            if (existing != null) return existing
            synchronized(this) {
                val current = instance
                if (current != null) return current
                val created = VesselEngineManager(context.applicationContext)
                instance = created
                return created
            }
        }

        private fun installCrashLogger() {
            if (!crashHandlerInstalled.compareAndSet(false, true)) return
            runCatching {
                val previous = Thread.getDefaultUncaughtExceptionHandler()
                Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                    val line = "[Vessel][CRASH] ${thread.name}: ${throwable.javaClass.simpleName}: ${throwable.message}"
                    if (crashLogs.size > 100) crashLogs.poll()
                    crashLogs.add(line)
                    runCatching { Log.e("VesselEngineManager", line, throwable) }
                    if (previous != null && previous != Thread.getDefaultUncaughtExceptionHandler()) {
                        previous.uncaughtException(thread, throwable)
                    } else {
                        android.os.Process.killProcess(android.os.Process.myPid())
                    }
                }
            }
        }
    }
}

private fun JSONObject.safeString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val value = opt(key) ?: return null
    val text = value.toString().trim()
    if (text.isEmpty() || text == "null") return null
    return text
}

private fun JSONObject.safeInt(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    return runCatching {
        when (val v = opt(key)) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull()
            else -> null
        }
    }.getOrNull()
}

private fun JSONObject.safeDouble(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    return runCatching {
        when (val v = opt(key)) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> null
        }
    }.getOrNull()
}

private fun JSONObject.safeNumber(key: String): Number? {
    if (!has(key) || isNull(key)) return null
    val v = opt(key)
    return if (v is Number) v else null
}
