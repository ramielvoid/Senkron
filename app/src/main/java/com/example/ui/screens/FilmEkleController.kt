package com.example.ui.screens

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.nuvio.NuvioLanguageFilter
import com.example.nuvio.NuvioLanguageTier
import com.example.nuvio.NuvioManifest
import com.example.nuvio.NuvioManifestClient
import com.example.nuvio.NuvioPluginStore
import com.example.nuvio.NuvioRuntime
import com.example.nuvio.NuvioScraper
import com.example.nuvio.NuvioSearchService
import com.example.nuvio.NuvioStream
import com.example.nuvio.TmdbSearchItem
import com.example.nuvio.parseNuvioManifest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class AutoPickAction { PLAY, QUEUE }

@Stable
class FilmEkleController(
    private val context: Context,
    private val scope: CoroutineScope
) {
    val store = NuvioPluginStore(context.applicationContext)
    private val runtime = NuvioRuntime()
    private val searchService = NuvioSearchService(context.applicationContext, store, runtime, scope)

    private class BestSourceFound(val entry: Pair<NuvioScraper, NuvioStream>) : Exception()

    var manifest by mutableStateOf<NuvioManifest?>(null)
        private set
    var isLoadingManifest by mutableStateOf(false)
        private set
    var manifestError by mutableStateOf<String?>(null)
        private set

    var query by mutableStateOf("")
    var isSearching by mutableStateOf(false)
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    val searchResults = mutableStateListOf<TmdbSearchItem>()

    var selected by mutableStateOf<TmdbSearchItem?>(null)
        private set
    val selectedGenres = mutableStateListOf<String>()

    var isFindingSource by mutableStateOf(false)
        private set
    var sourceError by mutableStateOf<String?>(null)
        private set
    var lastAction by mutableStateOf<AutoPickAction?>(null)
        private set

    var mediaTypeFilter by mutableStateOf("all") // all, movie, tv

    private var autoPickJob: Job? = null
    private var autoPickToken = 0
    private var genresJob: Job? = null
    private val collected = mutableListOf<Pair<NuvioScraper, NuvioStream>>()

    companion object {
        const val TOTAL_SEARCH_TIMEOUT_MS = 20_000L
        const val INSTANT_PLAY_QUALITY = 1080
        const val NOT_FOUND_MESSAGE = "Bu içerik için oynatılabilir kaynak bulunamadı"
    }

    init {
        loadManifest()
    }

    fun loadManifest(force: Boolean = false) {
        val cached = store.readCachedManifest()
        if (cached != null && !force) {
            manifest = cached
            manifestError = null
        }
        val needsFetch = force || cached == null || store.isManifestStale()
        if (!needsFetch) return

        scope.launch {
            if (manifest == null) isLoadingManifest = true
            manifestError = null
            try {
                val raw = withContext(Dispatchers.IO) { NuvioManifestClient.fetchManifestRaw() }
                withContext(Dispatchers.IO) { store.saveManifestRaw(raw) }
                val m = withContext(Dispatchers.Default) { parseNuvioManifest(raw) }
                if (m.scrapers.isNotEmpty()) {
                    manifest = m
                } else if (manifest == null) {
                    manifestError = "Manifest içinde eklenti yok"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep a cached manifest if we have one; only report when nothing is available.
                if (manifest == null) manifestError = e.message ?: "Manifest yüklenemedi"
            } finally {
                if (manifest != null || manifestError != null) isLoadingManifest = false
            }
        }
    }

    fun search() {
        val q = query.trim()
        if (q.isBlank()) return
        scope.launch {
            isSearching = true
            searchError = null
            searchResults.clear()
            cancelAutoPick()
            selected = null
            selectedGenres.clear()
            lastAction = null
            try {
                val items = withContext(Dispatchers.IO) { searchService.search(q, mediaTypeFilter) }
                searchResults.addAll(items)
                if (items.isEmpty()) searchError = "Sonuç bulunamadı"
            } catch (e: Exception) {
                searchError = e.message ?: "Arama hatası"
            } finally {
                isSearching = false
            }
        }
    }

    fun select(item: TmdbSearchItem) {
        cancelAutoPick()
        selected = item
        sourceError = null
        lastAction = null
        selectedGenres.clear()
        genresJob?.cancel()
        genresJob = scope.launch {
            val genres = try {
                withContext(Dispatchers.IO) { searchService.fetchGenres(item) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (selected == item) selectedGenres.addAll(genres)
        }
    }

    fun clearSelection() {
        selected = null
        selectedGenres.clear()
        genresJob?.cancel()
        lastAction = null
        cancelAutoPick()
    }

    fun pickAndPlay(onPlayNow: (url: String, title: String) -> Unit) {
        startAutoPick(AutoPickAction.PLAY, onPlayNow)
    }

    fun pickAndQueue(onAddToQueue: (url: String, title: String) -> Unit) {
        startAutoPick(AutoPickAction.QUEUE, onAddToQueue)
    }

    fun retryPick(
        onPlayNow: (url: String, title: String) -> Unit,
        onAddToQueue: (url: String, title: String) -> Unit
    ) {
        when (lastAction) {
            AutoPickAction.QUEUE -> pickAndQueue(onAddToQueue)
            else -> pickAndPlay(onPlayNow)
        }
    }

    private fun startAutoPick(action: AutoPickAction, deliver: (url: String, title: String) -> Unit) {
        val item = selected ?: return
        val scrapers = manifest?.scrapers.orEmpty()
        cancelAutoPick()
        lastAction = action
        if (scrapers.isEmpty()) {
            sourceError = "Manifest yükleniyor, lütfen tekrar dene"
            loadManifest()
            return
        }

        val token = autoPickToken
        isFindingSource = true

        fun deliverBest(best: Pair<NuvioScraper, NuvioStream>) {
            if (token != autoPickToken || selected != item) return
            val stream = best.second
            val title = stream.title ?: stream.name ?: item.title
            isFindingSource = false
            sourceError = null
            deliver(stream.url, title)
        }

        autoPickJob = scope.launch {
            try {
                withTimeoutOrNull(TOTAL_SEARCH_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) {
                        searchService.streamsFor(
                            item = item,
                            scrapers = scrapers,
                            onBatch = { batch ->
                                if (token != autoPickToken) return@streamsFor
                                val best = synchronized(collected) {
                                    collected.addAll(batch)
                                    NuvioLanguageFilter.pickBest(collected)
                                } ?: return@streamsFor
                                // The best reachable result arrived (Türkçe dublaj in 1080p or better):
                                // stop waiting for the remaining plugins and open the player now.
                                val tier = NuvioLanguageFilter.classify(best.second)
                                val quality = NuvioLanguageFilter.qualityScore(best.second)
                                if (tier == NuvioLanguageTier.TURKCE_DUBLAJ && quality >= INSTANT_PLAY_QUALITY) {
                                    throw BestSourceFound(best)
                                }
                            }
                        )
                    }
                }
                if (token != autoPickToken || selected != item) return@launch
                val best = synchronized(collected) { NuvioLanguageFilter.pickBest(collected) }
                if (best != null) {
                    deliverBest(best)
                } else {
                    isFindingSource = false
                    sourceError = NOT_FOUND_MESSAGE
                }
            } catch (e: BestSourceFound) {
                deliverBest(e.entry)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == autoPickToken) {
                    val best = synchronized(collected) { NuvioLanguageFilter.pickBest(collected) }
                    if (best != null) {
                        deliverBest(best)
                    } else {
                        isFindingSource = false
                        sourceError = e.message ?: "Kaynak araması başarısız"
                    }
                }
            } finally {
                if (token == autoPickToken) isFindingSource = false
            }
        }
    }

    private fun cancelAutoPick() {
        autoPickJob?.cancel()
        autoPickJob = null
        autoPickToken++
        isFindingSource = false
        sourceError = null
        synchronized(collected) { collected.clear() }
    }
}
