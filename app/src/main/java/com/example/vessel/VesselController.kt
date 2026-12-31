package com.example.vessel

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class VesselSubTab {
    CATALOG,
    SEARCH,
    LIVE_TV,
    PLUGINS
}

@Stable
class VesselController(
    val engineManager: VesselEngineManager,
    private val scope: CoroutineScope
) {
    var subTab by mutableStateOf(VesselSubTab.CATALOG)

    // Category filter: "all", "movie", "series", "anime"
    var selectedCategoryFilter by mutableStateOf("all")

    // Home Catalog
    var homeShelves by mutableStateOf<List<VesselHomeShelf>>(emptyList())
        private set
    var isLoadingHome by mutableStateOf(false)
        private set
    var homeError by mutableStateOf<String?>(null)
        private set

    // Search
    var searchInput by mutableStateOf("")
    var isSearching by mutableStateOf(false)
        private set
    var searchResults by mutableStateOf<List<VesselMediaItem>>(emptyList())
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    var searchHasRun by mutableStateOf(false)
        private set
    var lastSearchQuery by mutableStateOf("")
        private set
    private var searchJob: Job? = null
    private var searchGeneration = 0

    // Live TV
    var liveCategories by mutableStateOf<List<VesselLiveCategory>>(emptyList())
        private set
    var selectedLiveCategoryIndex by mutableIntStateOf(0)
    var liveSearchInput by mutableStateOf("")
    var isLoadingLiveTv by mutableStateOf(false)
        private set
    var liveTvError by mutableStateOf<String?>(null)
        private set
    var selectedLiveChannel by mutableStateOf<VesselLiveChannel?>(null)
        internal set

    // Plugins management
    var allRepoPlugins by mutableStateOf<List<VesselPluginItem>>(emptyList())
        private set
    var repoTitle by mutableStateOf("Anthology (Vessel)")
        private set
    var repoDesc by mutableStateOf("Vessel Türkçe eklenti deposu (34 eklenti)")
        private set
    var isLoadingPlugins by mutableStateOf(false)
        private set
    var pluginsError by mutableStateOf<String?>(null)
        private set
    var showLogsDialog by mutableStateOf(false)
    var selectedPluginForSetting by mutableStateOf<VesselPluginItem?>(null)

    // Detail & Playback
    var selectedDetail by mutableStateOf<VesselContentDetail?>(null)
        internal set
    var isLoadingDetail by mutableStateOf(false)
        private set
    var detailError by mutableStateOf<String?>(null)
        private set

    var selectedSeason by mutableIntStateOf(1)
    var selectedEpisode by mutableStateOf<VesselEpisode?>(null)
        private set

    var videoStreams by mutableStateOf<List<VesselStreamLink>>(emptyList())
        internal set
    var selectedStreamIndex by mutableIntStateOf(0)
    var isLoadingStreams by mutableStateOf(false)
        private set
    var streamsError by mutableStateOf<String?>(null)
        private set
    private var detailJob: Job? = null
    private var streamsJob: Job? = null

    init {
        loadInitialData()
    }

    fun loadInitialData() {
        loadHomeFeed()
        loadPlugins()
        loadLiveTv()
    }

    fun loadHomeFeed() {
        scope.launch {
            isLoadingHome = true
            homeError = null
            try {
                val shelves = engineManager.fetchHomeFeed()
                homeShelves = shelves
                if (shelves.isEmpty() && engineManager.engineInitError != null) {
                    homeError = engineManager.engineInitError
                }
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                homeShelves = emptyList()
                homeError = err.message ?: "Katalog yüklenemedi"
            } finally {
                isLoadingHome = false
            }
        }
    }

    fun loadPlugins() {
        scope.launch {
            isLoadingPlugins = true
            pluginsError = null
            try {
                val repo = engineManager.repoClient.fetchAnthologyRepo().getOrThrow()
                repoTitle = repo.name
                repoDesc = repo.description
                val installed = engineManager.getInstalledPlugins()
                allRepoPlugins = installed
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                pluginsError = err.message ?: "Eklenti deposu yüklenemedi"
            } finally {
                isLoadingPlugins = false
            }
        }
    }

    fun loadLiveTv() {
        scope.launch {
            isLoadingLiveTv = true
            liveTvError = null
            try {
                val cats = engineManager.fetchLiveTv().getOrThrow()
                liveCategories = cats
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                liveTvError = err.message ?: "Canlı TV kanalları alınamadı"
            } finally {
                isLoadingLiveTv = false
            }
        }
    }

    fun runSearch(query: String = searchInput) {
        searchJob?.cancel()
        val generation = ++searchGeneration
        val q = query.trim()
        lastSearchQuery = q
        searchHasRun = true
        searchResults = emptyList()
        searchError = null
        if (q.length < 2) {
            isSearching = false
            searchError = "Arama için en az 2 karakter girin"
            return
        }
        isSearching = true
        searchJob = scope.launch {
            try {
                val results = engineManager.search(q, selectedCategoryFilter)
                if (generation == searchGeneration) {
                    searchResults = results
                }
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                if (generation == searchGeneration) {
                    searchResults = emptyList()
                    searchError = err.message ?: "Arama sırasında bilinmeyen bir hata oluştu"
                }
            } finally {
                if (generation == searchGeneration) {
                    isSearching = false
                }
            }
        }
    }

    fun clearSearch() {
        searchGeneration++
        searchJob?.cancel()
        searchInput = ""
        searchResults = emptyList()
        searchError = null
        searchHasRun = false
        lastSearchQuery = ""
        isSearching = false
    }

    fun openDetail(item: VesselMediaItem) {
        detailJob?.cancel()
        streamsJob?.cancel()
        selectedDetail = null
        selectedEpisode = null
        videoStreams = emptyList()
        detailError = null
        streamsError = null
        isLoadingDetail = true

        detailJob = scope.launch {
            try {
                engineManager.getDetails(item.pluginId, item.id)
                    .onSuccess { detail ->
                        selectedDetail = detail
                        isLoadingDetail = false
                        if (detail.episodes.isNotEmpty()) {
                            selectedSeason = detail.seasons.firstOrNull()?.season ?: 1
                        } else {
                            fetchStreams(detail.pluginId, detail.nativeId)
                        }
                    }
                    .onFailure { err ->
                        isLoadingDetail = false
                        detailError = err.message ?: "İçerik detayı alınamadı"
                    }
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                isLoadingDetail = false
                detailError = err.message ?: "İçerik detayı alınamadı"
            }
        }
    }

    fun closeDetail() {
        detailJob?.cancel()
        streamsJob?.cancel()
        selectedDetail = null
        selectedEpisode = null
        videoStreams = emptyList()
        detailError = null
        streamsError = null
    }

    fun selectEpisode(episode: VesselEpisode) {
        selectedEpisode = episode
        val detail = selectedDetail ?: return
        fetchStreams(detail.pluginId, episode.streamId)
    }

    fun fetchStreams(pluginId: String, streamId: String) {
        streamsJob?.cancel()
        videoStreams = emptyList()
        selectedStreamIndex = 0
        streamsError = null
        isLoadingStreams = true

        streamsJob = scope.launch {
            try {
                engineManager.getStreams(pluginId, streamId)
                    .onSuccess { streams ->
                        videoStreams = streams
                        isLoadingStreams = false
                        if (streams.isEmpty()) {
                            streamsError = "Bu içerik için oynatılabilir yayın akışı bulunamadı."
                        }
                    }
                    .onFailure { err ->
                        isLoadingStreams = false
                        streamsError = err.message ?: "Yayın bağlantısı alınamadı"
                    }
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                isLoadingStreams = false
                streamsError = err.message ?: "Yayın bağlantısı alınamadı"
            }
        }
    }

    fun selectLiveChannel(channel: VesselLiveChannel) {
        selectedLiveChannel = channel
    }

    fun togglePlugin(pluginId: String, currentEnabled: Boolean) {
        scope.launch {
            try {
                engineManager.setPluginEnabled(pluginId, !currentEnabled)
                loadPlugins()
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                pluginsError = err.message ?: "Eklenti durumu değiştirilemedi"
            }
        }
    }

    fun installPlugin(pluginId: String) {
        scope.launch {
            try {
                engineManager.installPlugin(pluginId)
                loadPlugins()
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                pluginsError = err.message ?: "Eklenti kurulamadı"
            }
        }
    }

    fun uninstallPlugin(pluginId: String) {
        scope.launch {
            try {
                engineManager.uninstallPlugin(pluginId)
                loadPlugins()
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                pluginsError = err.message ?: "Eklenti kaldırılamadı"
            }
        }
    }

    fun savePluginSetting(pluginId: String, key: String, value: String) {
        try {
            engineManager.repoClient.setPluginSetting(pluginId, key, value)
            selectedPluginForSetting = null
        } catch (err: Throwable) {
            pluginsError = err.message ?: "Eklenti ayarı kaydedilemedi"
        }
    }

    fun buildSelectionPayload(): Pair<String, String>? {
        val detail = selectedDetail
        val channel = selectedLiveChannel

        if (channel != null) {
            return channel.streamUrl to channel.name
        }

        if (detail != null) {
            val link = videoStreams.getOrNull(selectedStreamIndex) ?: videoStreams.firstOrNull() ?: return null
            val ep = selectedEpisode
            val title = if (ep != null) {
                "${detail.title} • S${ep.season} B${ep.episode}${if (!ep.title.isNullOrBlank()) " - ${ep.title}" else ""}"
            } else {
                detail.title
            }
            return link.url to title
        }

        return null
    }
}
