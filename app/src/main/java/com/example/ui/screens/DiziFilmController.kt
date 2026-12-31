package com.example.ui.screens

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.data.DeletedPluginRecord
import com.example.data.FullHdFilmizleseneDirectClient
import com.example.data.HdFilmCehennemiDirectClient
import com.example.data.StremioAddonClient
import com.example.data.StremioManifest
import com.example.data.StremioMetaContext
import com.example.data.WatchBuddyCategory
import com.example.data.WatchBuddyClient
import com.example.data.WatchBuddyContentDetail
import com.example.data.WatchBuddyEpisode
import com.example.data.WatchBuddyMediaItem
import com.example.data.WatchBuddyPlugin
import com.example.data.WatchBuddyPrefs
import com.example.data.WatchBuddyProviderBlockedException
import com.example.data.WatchBuddyRateLimitException
import com.example.data.WatchBuddyStreamResolver
import com.example.data.WatchBuddyVideoLink
import com.example.data.WebEmbedHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Locale

enum class DiziFilmSourceMode {
    FULLHD,
    VESSEL,
    DIRECT,
    STREMIO
}

sealed interface DiziFilmRoute {
    data object Home : DiziFilmRoute
    data object Deleted : DiziFilmRoute
    data class PluginCatalog(val plugin: WatchBuddyPlugin) : DiziFilmRoute
    data class CategoryGrid(val plugin: WatchBuddyPlugin, val category: WatchBuddyCategory) : DiziFilmRoute
    data class ContentDetail(val plugin: WatchBuddyPlugin, val item: WatchBuddyMediaItem) : DiziFilmRoute
}

sealed interface CategoryRowState {
    data object Idle : CategoryRowState
    data object Loading : CategoryRowState
    data class Ready(val items: List<WatchBuddyMediaItem>) : CategoryRowState
    data class Error(val message: String, val verifyUrl: String? = null) : CategoryRowState
}

@Stable
class DiziFilmController(
    private val client: WatchBuddyClient,
    private val prefs: WatchBuddyPrefs,
    private val scope: CoroutineScope,
    context: android.content.Context? = null
) {
    var vesselController by mutableStateOf(context?.let { ctx ->
        com.example.vessel.VesselController(com.example.vessel.VesselEngineManager.getInstance(ctx.applicationContext), scope)
    })
        private set

    fun ensureContext(ctx: android.content.Context) {
        if (vesselController == null) {
            vesselController = com.example.vessel.VesselController(
                com.example.vessel.VesselEngineManager.getInstance(ctx.applicationContext),
                scope
            )
        }
    }

    var backStack by mutableStateOf<List<DiziFilmRoute>>(listOf(DiziFilmRoute.Home))
        private set

    val currentRoute: DiziFilmRoute get() = backStack.last()
    val canNavigateBack: Boolean get() = backStack.size > 1

    private val stremioClient = StremioAddonClient()

    var directPlugin by mutableStateOf(HdFilmCehennemiDirectClient.createPlugin())
        private set

    var fullHdPlugin by mutableStateOf(FullHdFilmizleseneDirectClient.createPlugin())
        private set

    var stremioPlugin by mutableStateOf(StremioAddonClient.createPlugin())
        private set

    // Source mode: FULLHD (default), VESSEL (Anthology plugins), DIRECT (hdfilmcehennemi), or STREMIO
    var sourceMode by mutableStateOf(DiziFilmSourceMode.FULLHD)
        private set
    val useStremioMode: Boolean get() = sourceMode == DiziFilmSourceMode.STREMIO
    val useFullHdMode: Boolean get() = sourceMode == DiziFilmSourceMode.FULLHD
    val useVesselMode: Boolean get() = sourceMode == DiziFilmSourceMode.VESSEL

    var savedHdFilmDomain by mutableStateOf(prefs.getHdFilmBaseUrl())
        private set
    var hdFilmDomainInput by mutableStateOf(savedHdFilmDomain)
    var savedFullHdDomain by mutableStateOf(prefs.getFullHdBaseUrl())
        private set
    var fullHdDomainInput by mutableStateOf(savedFullHdDomain)
    var showDirectDomainEditor by mutableStateOf(false)
    var directDomainError by mutableStateOf<String?>(null)
        private set

    var stremioUrlInput by mutableStateOf(prefs.getStremioAddonUrl())
    var savedStremioUrl by mutableStateOf(prefs.getStremioAddonUrl())
        private set
    var connectedStremioManifest by mutableStateOf<StremioManifest?>(null)
        private set
    var isConnectingStremio by mutableStateOf(false)
        private set
    var stremioConnectionError by mutableStateOf<String?>(null)
        private set
    var showStremioUrlEditor by mutableStateOf(prefs.getStremioAddonUrl().isBlank())
    var resolvedStremioMetaContext by mutableStateOf<StremioMetaContext?>(null)
        private set

    // Two native Turkish direct sources (without external JS runtime)
    private var remotePlugins by mutableStateOf<List<WatchBuddyPlugin>>(listOf(directPlugin, fullHdPlugin))
    var activePlugins by mutableStateOf<List<WatchBuddyPlugin>>(listOf(directPlugin, fullHdPlugin))
        private set
    var deletedPlugins by mutableStateOf<List<DeletedPluginRecord>>(emptyList())
        private set
    var isLoadingPlugins by mutableStateOf(false)
        private set
    var pluginsError by mutableStateOf<String?>(null)
        private set
    var pluginsNeedsVerification by mutableStateOf(false)
        private set
    var showVerificationDialog by mutableStateOf(false)
        private set
    var verificationUrl by mutableStateOf(HdFilmCehennemiDirectClient.BASE_URL)
        private set
    var lastDeletedPlugin by mutableStateOf<WatchBuddyPlugin?>(null)
        private set

    // Home filters & Direct site search
    var deletedSearchQuery by mutableStateOf("")
    var globalSearchInput by mutableStateOf("")
    var activeGlobalQuery by mutableStateOf<String?>(null)
        private set
    var isGlobalSearching by mutableStateOf(false)
        private set
    var globalSearchCompleted by mutableIntStateOf(0)
        private set
    var globalSearchTotal by mutableIntStateOf(0)
        private set
    var globalSearchError by mutableStateOf<String?>(null)
        private set
    var globalBlockedCount by mutableIntStateOf(0)
        private set
    var globalResults by mutableStateOf<List<WatchBuddyMediaItem>>(emptyList())
        private set
    var globalSelectedPluginFilter by mutableStateOf<String?>(null)

    // Plugin Catalog & In-plugin search
    var activePluginDetail by mutableStateOf<WatchBuddyPlugin?>(directPlugin)
        private set
    var isLoadingPluginDetail by mutableStateOf(false)
        private set
    var pluginSearchInput by mutableStateOf("")
    var activePluginSearchQuery by mutableStateOf<String?>(null)
        private set
    var isPluginSearching by mutableStateOf(false)
        private set
    var pluginSearchResults by mutableStateOf<List<WatchBuddyMediaItem>>(emptyList())
        private set
    var pluginSearchError by mutableStateOf<String?>(null)
        private set
    var pluginSearchNeedsVerification by mutableStateOf(false)
        private set
    var pluginSearchVerifyUrl by mutableStateOf<String?>(null)
        private set
    val categoryRows = mutableStateMapOf<String, CategoryRowState>()

    // Category Grid pagination
    var gridItems by mutableStateOf<List<WatchBuddyMediaItem>>(emptyList())
        private set
    var gridPage by mutableIntStateOf(1)
        private set
    var isGridLoading by mutableStateOf(false)
        private set
    var gridHasMore by mutableStateOf(true)
        private set
    var gridError by mutableStateOf<String?>(null)
        private set

    // Content Detail & Stream Links
    var contentDetail by mutableStateOf<WatchBuddyContentDetail?>(null)
        private set
    var isLoadingContent by mutableStateOf(false)
        private set
    var contentError by mutableStateOf<String?>(null)
        private set
    var contentNeedsVerification by mutableStateOf(false)
        private set
    var contentVerifyUrl by mutableStateOf<String?>(null)
        private set
    var selectedSeason by mutableIntStateOf(1)

    var selectedEpisode by mutableStateOf<WatchBuddyEpisode?>(null)
        private set
    var videoLinks by mutableStateOf<List<WatchBuddyVideoLink>>(emptyList())
        private set
    var selectedLinkIndex by mutableIntStateOf(0)
    var isLoadingLinks by mutableStateOf(false)
        private set
    var linksError by mutableStateOf<String?>(null)
        private set
    var linksNeedsVerification by mutableStateOf(false)
        private set
    var linksVerifyUrl by mutableStateOf<String?>(null)
        private set

    private var stremioConnectJob: Job? = null
    private var globalSearchJob: Job? = null
    private var pluginSearchJob: Job? = null
    private var detailJob: Job? = null
    private var linksJob: Job? = null
    private val categorySemaphore = Semaphore(1)

    val filteredActivePlugins: List<WatchBuddyPlugin>
        get() = activePlugins

    val filteredDeletedPlugins: List<DeletedPluginRecord>
        get() = emptyList()

    val filteredGlobalResults: List<WatchBuddyMediaItem>
        get() = globalResults

    val globalResultPluginCounts: List<Pair<String, Int>>
        get() = emptyList()

    fun currentDirectBaseUrl(): String =
        if (useFullHdMode) savedFullHdDomain else savedHdFilmDomain

    fun currentDirectDomainLabel(): String =
        currentDirectBaseUrl()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")

    fun currentDirectDomainInput(): String =
        if (useFullHdMode) fullHdDomainInput else hdFilmDomainInput

    fun updateCurrentDirectDomainInput(value: String) {
        directDomainError = null
        if (useFullHdMode) {
            fullHdDomainInput = value
        } else {
            hdFilmDomainInput = value
        }
    }

    fun saveCurrentDirectDomain(rawUrl: String = currentDirectDomainInput()) {
        val normalized = WatchBuddyPrefs.normalizeSiteOrigin(rawUrl)
        if (normalized.isEmpty()) {
            directDomainError = "Geçerli bir site adresi girin (ör. https://www.fullhdfilmizlesene.so)."
            return
        }
        directDomainError = null
        if (useFullHdMode) {
            prefs.setFullHdBaseUrl(normalized)
            savedFullHdDomain = normalized
            fullHdDomainInput = normalized
        } else {
            prefs.setHdFilmBaseUrl(normalized)
            savedHdFilmDomain = normalized
            hdFilmDomainInput = normalized
        }
        client.updateDirectSiteDomains(savedHdFilmDomain, savedFullHdDomain)
        showDirectDomainEditor = false
        activeGlobalQuery?.let { runGlobalSearch(it) }
    }

    fun resetCurrentDirectDomain() {
        directDomainError = null
        if (useFullHdMode) {
            val def = FullHdFilmizleseneDirectClient.BASE_URL
            prefs.setFullHdBaseUrl(def)
            savedFullHdDomain = def
            fullHdDomainInput = def
        } else {
            val def = HdFilmCehennemiDirectClient.BASE_URL
            prefs.setHdFilmBaseUrl(def)
            savedHdFilmDomain = def
            hdFilmDomainInput = def
        }
        client.updateDirectSiteDomains(savedHdFilmDomain, savedFullHdDomain)
        showDirectDomainEditor = false
        activeGlobalQuery?.let { runGlobalSearch(it) }
    }

    fun ensureLoaded() {
        client.updateDirectSiteDomains(savedHdFilmDomain, savedFullHdDomain)
        activePluginDetail = when (sourceMode) {
            DiziFilmSourceMode.STREMIO -> stremioPlugin
            DiziFilmSourceMode.DIRECT -> directPlugin
            DiziFilmSourceMode.FULLHD -> fullHdPlugin
            DiziFilmSourceMode.VESSEL -> fullHdPlugin
        }
        if (savedStremioUrl.isNotBlank() && connectedStremioManifest == null && !isConnectingStremio) {
            connectStremioAddon(savedStremioUrl, silent = true)
        }
    }

    fun selectSourceMode(mode: DiziFilmSourceMode) {
        if (sourceMode == mode) return
        sourceMode = mode
        showDirectDomainEditor = false
        directDomainError = null
        clearGlobalSearch()
        activePluginDetail = when (mode) {
            DiziFilmSourceMode.STREMIO -> stremioPlugin
            DiziFilmSourceMode.DIRECT -> directPlugin
            DiziFilmSourceMode.FULLHD -> fullHdPlugin
            DiziFilmSourceMode.VESSEL -> fullHdPlugin
        }
    }

    fun searchInDirectFromDetail(rawTitle: String, targetMode: DiziFilmSourceMode = DiziFilmSourceMode.DIRECT) {
        val cleanTitle = rawTitle
            .replace(Regex("""\s*\(\d{4}\)\s*$"""), "")
            .trim()
        val effectiveMode = if (targetMode == DiziFilmSourceMode.STREMIO) DiziFilmSourceMode.DIRECT else targetMode
        detailJob?.cancel()
        linksJob?.cancel()
        contentDetail = null
        resolvedStremioMetaContext = null
        contentError = null
        linksError = null
        videoLinks = emptyList()
        selectedEpisode = null
        backStack = listOf(DiziFilmRoute.Home)
        sourceMode = effectiveMode
        showDirectDomainEditor = false
        directDomainError = null
        activePluginDetail = if (effectiveMode == DiziFilmSourceMode.FULLHD) fullHdPlugin else directPlugin
        if (cleanTitle.length >= 2) {
            globalSearchInput = cleanTitle
            runGlobalSearch(cleanTitle)
        } else {
            clearGlobalSearch()
        }
    }

    private suspend fun resolveConnectedStremioManifest(): StremioManifest? {
        connectedStremioManifest?.let { return it }
        val candidateUrl = savedStremioUrl.trim().ifBlank { stremioUrlInput.trim() }
        if (candidateUrl.isBlank() || StremioAddonClient.normalizeManifestUrl(candidateUrl) == null) {
            return null
        }
        return stremioClient.fetchManifest(candidateUrl).getOrNull()?.also { m ->
            connectedStremioManifest = m
            savedStremioUrl = m.manifestUrl
            stremioUrlInput = m.manifestUrl
            stremioPlugin = StremioAddonClient.createPlugin(m)
            prefs.setStremioAddonUrl(m.manifestUrl)
            stremioConnectionError = null
            showStremioUrlEditor = false
            if (useStremioMode) activePluginDetail = stremioPlugin
        }
    }

    fun connectStremioAddon(rawUrl: String = stremioUrlInput, silent: Boolean = false) {
        stremioUrlInput = rawUrl.trim()
        val normalized = StremioAddonClient.normalizeManifestUrl(rawUrl)
        if (normalized == null) {
            stremioConnectionError = "Geçerli bir Stremio eklenti (manifest.json) adresi girin."
            if (!silent) showStremioUrlEditor = true
            return
        }
        stremioConnectJob?.cancel()
        isConnectingStremio = true
        stremioConnectionError = null
        stremioConnectJob = scope.launch {
            val res = stremioClient.fetchManifest(rawUrl)
            isConnectingStremio = false
            res.onSuccess { manifest ->
                connectedStremioManifest = manifest
                savedStremioUrl = manifest.manifestUrl
                stremioUrlInput = manifest.manifestUrl
                stremioPlugin = StremioAddonClient.createPlugin(manifest)
                prefs.setStremioAddonUrl(manifest.manifestUrl)
                stremioConnectionError = null
                showStremioUrlEditor = false
                if (useStremioMode) activePluginDetail = stremioPlugin
            }.onFailure { err ->
                connectedStremioManifest = null
                stremioConnectionError = err.message ?: "Stremio eklentisine bağlanılamadı."
                showStremioUrlEditor = true
            }
        }
    }

    fun clearStremioAddon() {
        stremioConnectJob?.cancel()
        isConnectingStremio = false
        savedStremioUrl = ""
        stremioUrlInput = ""
        connectedStremioManifest = null
        stremioConnectionError = null
        stremioPlugin = StremioAddonClient.createPlugin()
        prefs.setStremioAddonUrl("")
        showStremioUrlEditor = true
    }

    fun refreshDirectHome() {
        pluginsError = null
        pluginsNeedsVerification = false
        val activeQ = activeGlobalQuery
        if (activeQ != null) {
            runGlobalSearch(activeQ)
        }
    }

    fun openVerificationDialog(targetUrl: String? = null) {
        verificationUrl = targetUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: currentDirectBaseUrl()
        showVerificationDialog = true
    }

    fun dismissVerificationDialog() {
        showVerificationDialog = false
    }

    fun onVerificationCompleted() {
        showVerificationDialog = false
        client.webBridge?.markVerificationComplete()
        pluginsNeedsVerification = false
        pluginSearchNeedsVerification = false
        pluginSearchVerifyUrl = null
        contentNeedsVerification = false
        contentVerifyUrl = null
        linksNeedsVerification = false
        linksVerifyUrl = null
        when (val route = currentRoute) {
            DiziFilmRoute.Home -> {
                if (activeGlobalQuery != null) {
                    runGlobalSearch(activeGlobalQuery!!)
                }
            }
            is DiziFilmRoute.PluginCatalog -> {
                if (activePluginSearchQuery != null) {
                    runPluginSearch(route.plugin.name, activePluginSearchQuery!!)
                }
            }
            is DiziFilmRoute.ContentDetail -> {
                if (contentDetail == null) {
                    openContentRetry(route.plugin, route.item)
                } else {
                    retryFetchLinks(route.plugin.name)
                }
            }
            else -> Unit
        }
    }

    fun loadPlugins(forceRefresh: Boolean = false) {
        if (forceRefresh) {
            refreshDirectHome()
        }
    }

    fun deletePlugin(plugin: WatchBuddyPlugin) = Unit
    fun undoLastDelete() = Unit
    fun dismissUndoBanner() {
        lastDeletedPlugin = null
    }
    fun restorePlugin(pluginName: String) = Unit
    fun restoreAllDeleted() = Unit
    fun openDeletedView() = Unit

    fun navigateBack(): Boolean {
        if (backStack.size <= 1) return false
        val popped = backStack.last()
        backStack = backStack.dropLast(1)
        when (popped) {
            DiziFilmRoute.Deleted -> {
                deletedSearchQuery = ""
            }
            is DiziFilmRoute.ContentDetail -> {
                detailJob?.cancel()
                linksJob?.cancel()
                contentDetail = null
                resolvedStremioMetaContext = null
                videoLinks = emptyList()
                selectedEpisode = null
            }
            is DiziFilmRoute.PluginCatalog -> {
                pluginSearchJob?.cancel()
                activePluginSearchQuery = null
                pluginSearchInput = ""
                pluginSearchResults = emptyList()
            }
            else -> Unit
        }
        return true
    }

    fun runGlobalSearch(rawQuery: String = globalSearchInput) {
        val query = rawQuery.trim()
        if (query.length < 2) {
            globalSearchError = "Arama için en az 2 karakter girin."
            return
        }
        globalSearchJob?.cancel()
        activeGlobalQuery = query
        globalSelectedPluginFilter = null
        globalResults = emptyList()
        globalSearchError = null
        pluginsNeedsVerification = false
        globalSearchCompleted = 0
        globalSearchTotal = 1
        globalBlockedCount = 0
        isGlobalSearching = true

        globalSearchJob = scope.launch {
            if (useStremioMode) {
                val manifest = resolveConnectedStremioManifest()
                val res = stremioClient.searchCatalog(manifest, query)
                globalSearchCompleted = 1
                isGlobalSearching = false
                res.onSuccess { items ->
                    globalResults = rankResults(items, query)
                }.onFailure { err ->
                    globalSearchError = err.message ?: "Arama başarısız oldu. Tekrar deneyin."
                }
                return@launch
            }

            val targetPluginName = if (useFullHdMode) {
                FullHdFilmizleseneDirectClient.PLUGIN_NAME
            } else {
                HdFilmCehennemiDirectClient.PLUGIN_NAME
            }
            val siteLabel = currentDirectDomainLabel()
            val siteOrigin = currentDirectBaseUrl()
            client.updateDirectSiteDomains(savedHdFilmDomain, savedFullHdDomain)

            val res = client.searchInPlugin(targetPluginName, query, page = 1)
            globalSearchCompleted = 1
            isGlobalSearching = false
            res.onSuccess { items ->
                globalResults = rankResults(items, query)
            }.onFailure { err ->
                when (err) {
                    is WatchBuddyProviderBlockedException -> {
                        globalSearchError = err.message ?: "$siteLabel erişim engeli verdi (403)."
                        globalBlockedCount = 1
                        if (err.requiresVerification) {
                            pluginsNeedsVerification = true
                            verificationUrl = err.targetUrl ?: siteOrigin
                        }
                    }
                    is WatchBuddyRateLimitException -> {
                        globalSearchError = err.message ?: "$siteLabel şu an yoğun."
                        if (err.requiresVerification) {
                            pluginsNeedsVerification = true
                            verificationUrl = siteOrigin
                        }
                    }
                    else -> {
                        globalSearchError = err.message ?: "Arama başarısız oldu. Tekrar deneyin."
                    }
                }
            }
        }
    }

    fun clearGlobalSearch() {
        globalSearchJob?.cancel()
        activeGlobalQuery = null
        globalSearchInput = ""
        globalResults = emptyList()
        globalSelectedPluginFilter = null
        globalSearchError = null
        pluginsNeedsVerification = false
        globalBlockedCount = 0
        isGlobalSearching = false
    }

    fun openPlugin(plugin: WatchBuddyPlugin) {
        pluginSearchJob?.cancel()
        pluginSearchInput = ""
        activePluginSearchQuery = null
        pluginSearchResults = emptyList()
        pluginSearchError = null
        categoryRows.clear()
        activePluginDetail = plugin
        backStack = backStack + DiziFilmRoute.PluginCatalog(plugin)

        if (plugin.mainPage.isEmpty()) {
            scope.launch {
                isLoadingPluginDetail = true
                client.getPlugin(plugin.name).onSuccess { full ->
                    activePluginDetail = full
                }
                isLoadingPluginDetail = false
            }
        }
    }

    fun ensureCategoryRowLoaded(pluginName: String, category: WatchBuddyCategory) {
        if (HdFilmCehennemiDirectClient.isDirectPlugin(pluginName) ||
            FullHdFilmizleseneDirectClient.isFullHdPlugin(pluginName)
        ) return
        val key = categoryKey(pluginName, category)
        val existing = categoryRows[key]
        if (existing != null && existing !is CategoryRowState.Idle) return
        categoryRows[key] = CategoryRowState.Loading
        scope.launch {
            categorySemaphore.withPermit {
                val res = client.getMainPage(
                    pluginName = pluginName,
                    encodedUrl = category.encodedUrl,
                    encodedCategory = category.encodedName,
                    page = 1
                )
                categoryRows[key] = res.fold(
                    onSuccess = { CategoryRowState.Ready(it) },
                    onFailure = { err ->
                        val blocked = err as? WatchBuddyProviderBlockedException
                        val verifyUrl = if (blocked != null && blocked.requiresVerification) {
                            blocked.targetUrl
                        } else if ((err as? WatchBuddyRateLimitException)?.requiresVerification == true) {
                            WatchBuddyStreamResolver.BASE_URL
                        } else {
                            null
                        }
                        CategoryRowState.Error(
                            message = err.message ?: "Yüklenemedi",
                            verifyUrl = verifyUrl
                        )
                    }
                )
                delay(360L)
            }
        }
    }

    fun retryCategoryRow(pluginName: String, category: WatchBuddyCategory) {
        categoryRows[categoryKey(pluginName, category)] = CategoryRowState.Idle
        ensureCategoryRowLoaded(pluginName, category)
    }

    fun runPluginSearch(pluginName: String, rawQuery: String = pluginSearchInput) {
        val query = rawQuery.trim()
        if (query.length < 2) {
            pluginSearchError = "En az 2 karakter girin."
            return
        }
        pluginSearchJob?.cancel()
        activePluginSearchQuery = query
        isPluginSearching = true
        pluginSearchError = null
        pluginSearchResults = emptyList()

        pluginSearchJob = scope.launch {
            pluginSearchNeedsVerification = false
            pluginSearchVerifyUrl = null
            val res = client.searchInPlugin(pluginName, query, page = 1)
            isPluginSearching = false
            res.onSuccess { items ->
                pluginSearchResults = rankResults(items, query)
            }.onFailure { err ->
                pluginSearchError = err.message ?: "Arama başarısız."
                val blocked = err as? WatchBuddyProviderBlockedException
                val rate = err as? WatchBuddyRateLimitException
                when {
                    blocked?.requiresVerification == true -> {
                        pluginSearchNeedsVerification = true
                        pluginSearchVerifyUrl = blocked.targetUrl
                    }
                    rate?.requiresVerification == true -> {
                        pluginSearchNeedsVerification = true
                        pluginSearchVerifyUrl = WatchBuddyStreamResolver.BASE_URL
                    }
                }
            }
        }
    }

    fun clearPluginSearch() {
        pluginSearchJob?.cancel()
        pluginSearchInput = ""
        activePluginSearchQuery = null
        pluginSearchResults = emptyList()
        pluginSearchError = null
        isPluginSearching = false
    }

    fun openCategoryGrid(plugin: WatchBuddyPlugin, category: WatchBuddyCategory) {
        val cached = (categoryRows[categoryKey(plugin.name, category)] as? CategoryRowState.Ready)?.items
        gridItems = cached ?: emptyList()
        gridPage = 1
        gridHasMore = cached == null || cached.size >= 12
        gridError = null
        isGridLoading = false
        backStack = backStack + DiziFilmRoute.CategoryGrid(plugin, category)
        if (cached == null) {
            loadNextGridPage(plugin.name, category, page = 1)
        }
    }

    fun loadNextGridPage(pluginName: String, category: WatchBuddyCategory, page: Int = gridPage + 1) {
        if (isGridLoading) return
        scope.launch {
            isGridLoading = true
            gridError = null
            val res = client.getMainPage(
                pluginName = pluginName,
                encodedUrl = category.encodedUrl,
                encodedCategory = category.encodedName,
                page = page
            )
            isGridLoading = false
            res.onSuccess { items ->
                if (page == 1) {
                    gridItems = items
                } else {
                    val existingUrls = gridItems.mapTo(hashSetOf()) { it.url }
                    gridItems = gridItems + items.filterNot { it.url in existingUrls }
                }
                gridPage = page
                gridHasMore = items.size >= 12
            }.onFailure { err ->
                gridError = err.message ?: "Sayfa yüklenemedi."
            }
        }
    }

    fun openContent(plugin: WatchBuddyPlugin, item: WatchBuddyMediaItem) {
        backStack = backStack + DiziFilmRoute.ContentDetail(plugin, item)
        openContentRetry(plugin, item)
    }

    fun openContentRetry(plugin: WatchBuddyPlugin, item: WatchBuddyMediaItem) {
        detailJob?.cancel()
        linksJob?.cancel()
        contentDetail = null
        resolvedStremioMetaContext = null
        contentError = null
        contentNeedsVerification = false
        contentVerifyUrl = null
        selectedEpisode = null
        videoLinks = emptyList()
        selectedLinkIndex = 0
        linksError = null
        linksNeedsVerification = false
        linksVerifyUrl = null
        isLoadingContent = true

        detailJob = scope.launch {
            if (StremioAddonClient.isStremioPlugin(plugin.name) || StremioAddonClient.isStremioUri(item.url)) {
                val manifest = resolveConnectedStremioManifest()
                val res = stremioClient.loadMeta(
                    itemUri = item.url,
                    manifest = manifest,
                    fallbackTitle = item.title
                )
                isLoadingContent = false
                res.onSuccess { meta ->
                    resolvedStremioMetaContext = meta
                    contentDetail = meta.detail
                    if (meta.detail.episodes.isNotEmpty()) {
                        selectedSeason = meta.detail.episodes.minOf { it.season }
                    } else {
                        fetchLinks(plugin.name, meta.detail.url, episode = null)
                    }
                }.onFailure { err ->
                    contentError = err.message ?: "İçerik detayı alınamadı."
                }
                return@launch
            }

            val res = client.loadItem(plugin.name, item.url)
            isLoadingContent = false
            res.onSuccess { detail ->
                contentDetail = detail
                if (detail.episodes.isNotEmpty()) {
                    val firstSeason = detail.episodes.minOf { it.season }
                    selectedSeason = firstSeason
                } else {
                    fetchLinks(plugin.name, detail.url, episode = null)
                }
            }.onFailure { err ->
                contentError = err.message ?: "İçerik detayı alınamadı."
                val blocked = err as? WatchBuddyProviderBlockedException
                val rate = err as? WatchBuddyRateLimitException
                when {
                    blocked?.requiresVerification == true -> {
                        contentNeedsVerification = true
                        contentVerifyUrl = blocked.targetUrl
                    }
                    rate?.requiresVerification == true -> {
                        contentNeedsVerification = true
                        contentVerifyUrl = WatchBuddyStreamResolver.BASE_URL
                    }
                }
            }
        }
    }

    fun selectEpisodeAndFetchLinks(pluginName: String, episode: WatchBuddyEpisode) {
        selectedEpisode = episode
        fetchLinks(pluginName, episode.url, episode = episode)
    }

    fun retryFetchLinks(pluginName: String) {
        val ep = selectedEpisode
        val targetUrl = ep?.url ?: contentDetail?.url ?: return
        fetchLinks(pluginName, targetUrl, episode = ep)
    }

    private fun fetchLinks(pluginName: String, targetUrl: String, episode: WatchBuddyEpisode?) {
        linksJob?.cancel()
        selectedEpisode = episode
        selectedLinkIndex = 0
        linksError = null
        linksNeedsVerification = false
        linksVerifyUrl = null

        // For Stremio addons: resolve streams with manifest idPrefix/TMDB/catalog fallback
        if (StremioAddonClient.isStremioPlugin(pluginName) || StremioAddonClient.isStremioUri(targetUrl)) {
            val addonUrl = savedStremioUrl.trim().ifBlank { stremioUrlInput.trim() }
            if (addonUrl.isEmpty() && connectedStremioManifest == null) {
                isLoadingLinks = false
                videoLinks = emptyList()
                linksError = "Kaynakları çekmek için önce geçerli bir Stremio eklenti (manifest.json) adresi bağlayın."
                return
            }
            videoLinks = emptyList()
            isLoadingLinks = true
            linksJob = scope.launch {
                val manifest = resolveConnectedStremioManifest()
                val res = stremioClient.loadStreams(
                    manifest = manifest,
                    targetUri = targetUrl,
                    metaContext = resolvedStremioMetaContext
                )
                isLoadingLinks = false
                res.onSuccess { links ->
                    videoLinks = links
                    if (links.isEmpty()) {
                        linksError = "Bağlı Stremio eklentisi bu içerik için oynatılabilir kaynak döndürmedi."
                    }
                }.onFailure { err ->
                    linksError = err.message ?: "Stremio eklentisinden kaynak alınamadı."
                }
            }
            return
        }

        // For direct Turkish sites (hdfilmcehennemi & fullhdfilmizlesene),
        // expose the site's player immediately and probe direct HLS/MP4 links in the background.
        if (HdFilmCehennemiDirectClient.isDirectPlugin(pluginName) ||
            FullHdFilmizleseneDirectClient.isFullHdPlugin(pluginName)
        ) {
            isLoadingLinks = false
            val webUrl = WebEmbedHelper.wrapWebPlayerUrl(targetUrl)
            val webPlayerLink = WatchBuddyVideoLink(
                name = "Web Oynatıcı (Sitedeki)",
                url = webUrl
            )
            videoLinks = listOf(webPlayerLink)

            linksJob = scope.launch {
                val extracted = client.loadLinks(pluginName, targetUrl).getOrNull().orEmpty()
                val directOnly = extracted
                    .filter { it.url.isNotBlank() && it.url != webUrl && !WebEmbedHelper.isWebPlayerUrl(it.url) }
                    .distinctBy { it.url }
                if (directOnly.isNotEmpty()) {
                    videoLinks = listOf(webPlayerLink) + directOnly
                }
            }
            return
        }

        videoLinks = emptyList()
        isLoadingLinks = true

        linksJob = scope.launch {
            val res = client.loadLinks(pluginName, targetUrl)
            isLoadingLinks = false
            res.onSuccess { links ->
                videoLinks = links
                if (links.isEmpty()) {
                    linksError = "Bu sayfada doğrudan oynatılabilir HLS/MP4 akışı bulunamadı. Oynatıcı doğrulama veya kullanıcı etkileşimi arkasında olabilir."
                    linksNeedsVerification = true
                    linksVerifyUrl = targetUrl
                }
            }.onFailure { err ->
                linksError = err.message ?: "Video kaynakları alınamadı."
                val blocked = err as? WatchBuddyProviderBlockedException
                val rate = err as? WatchBuddyRateLimitException
                when {
                    blocked?.requiresVerification == true -> {
                        linksNeedsVerification = true
                        linksVerifyUrl = blocked.targetUrl
                    }
                    rate?.requiresVerification == true -> {
                        linksNeedsVerification = true
                        linksVerifyUrl = WatchBuddyStreamResolver.BASE_URL
                    }
                }
            }
        }
    }

    fun buildSelectionPayload(): Pair<String, String>? {
        val link = videoLinks.getOrNull(selectedLinkIndex) ?: videoLinks.firstOrNull() ?: return null
        val playableUrl = if (WebEmbedHelper.isWebPlayerUrl(link.url)) {
            link.url
        } else {
            WatchBuddyStreamResolver.buildPlayableRoomUrl(link)
        }
        if (playableUrl.isBlank()) return null

        val detailTitle = contentDetail?.title?.trim().orEmpty().ifBlank { "Video" }
        val ep = selectedEpisode
        val title = if (ep != null) {
            val base = "$detailTitle • S${ep.season} B${ep.episode}"
            val epName = ep.title.trim()
            if (epName.isNotEmpty() && !epName.contains("${ep.season}. Sezon", ignoreCase = true)) {
                "$base - $epName".take(160)
            } else {
                base.take(160)
            }
        } else {
            detailTitle.take(160)
        }
        return playableUrl to title
    }

    private fun categoryKey(pluginName: String, category: WatchBuddyCategory): String =
        "$pluginName|${category.encodedUrl}"

    private fun rankResults(items: List<WatchBuddyMediaItem>, query: String): List<WatchBuddyMediaItem> {
        val q = query.trim().lowercase(Locale.ROOT)
        return items.sortedWith(
            compareBy<WatchBuddyMediaItem>(
                {
                    val t = it.title.lowercase(Locale.ROOT)
                    when {
                        t == q -> 0
                        t.startsWith(q) -> 1
                        t.contains(q) -> 2
                        else -> 3
                    }
                },
                { it.title.lowercase(Locale.ROOT) }
            )
        )
    }
}
