package com.example.ui.screens

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.nuvio.NuvioLanguageFilter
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

@Stable
class FilmEkleController(
    private val context: Context,
    private val scope: CoroutineScope
) {
    val store = NuvioPluginStore(context.applicationContext)
    private val runtime = NuvioRuntime()
    private val searchService = NuvioSearchService(context.applicationContext, store, runtime, scope)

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
    var isLoadingStreams by mutableStateOf(false)
        private set
    var isStillSearching by mutableStateOf(false)
        private set
    var streamsError by mutableStateOf<String?>(null)
        private set
    val streams = mutableStateListOf<Pair<NuvioScraper, NuvioStream>>()

    var mediaTypeFilter by mutableStateOf("all") // all, movie, tv

    private var streamsJob: Job? = null
    private var streamsToken = 0
    private val collected = mutableListOf<Pair<NuvioScraper, NuvioStream>>()

    companion object {
        const val TOTAL_SEARCH_TIMEOUT_MS = 20_000L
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
            cancelStreams()
            selected = null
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
        streamsJob?.cancel()
        streamsToken++
        val token = streamsToken
        selected = item
        streams.clear()
        synchronized(collected) { collected.clear() }
        streamsError = null
        isStillSearching = false
        isLoadingStreams = true

        val scrapers = manifest?.scrapers.orEmpty()
        if (scrapers.isEmpty()) {
            isLoadingStreams = false
            streamsError = "Manifest yükleniyor, lütfen tekrar dene"
            loadManifest()
            return
        }

        streamsJob = scope.launch {
            try {
                val finished = withTimeoutOrNull(TOTAL_SEARCH_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) {
                        searchService.streamsFor(
                            item = item,
                            scrapers = scrapers,
                            onBatch = { batch ->
                                if (token == streamsToken) {
                                    val snapshot: List<Pair<NuvioScraper, NuvioStream>> = synchronized(collected) {
                                        collected.addAll(batch)
                                        NuvioLanguageFilter.filterAndSort(collected)
                                    }
                                    withContext(Dispatchers.Main) {
                                        if (token == streamsToken && selected == item) {
                                            streams.clear()
                                            streams.addAll(snapshot)
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
                if (token != streamsToken) return@launch
                if (finished == null) {
                    // Total cap reached: keep what arrived and mark the rest as still searching.
                    isStillSearching = true
                    if (streams.isEmpty()) streamsError = "Hâlâ aranıyor, uygun Türkçe kaynak henüz gelmedi"
                } else {
                    isStillSearching = false
                    if (streams.isEmpty()) streamsError = "Uygun Türkçe kaynak bulunamadı"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == streamsToken) {
                    streamsError = e.message ?: "Kaynak hatası"
                }
            } finally {
                if (token == streamsToken) {
                    isLoadingStreams = false
                }
            }
        }
    }

    private fun cancelStreams() {
        streamsJob?.cancel()
        streamsJob = null
        streamsToken++
        streams.clear()
        synchronized(collected) { collected.clear() }
        isLoadingStreams = false
        isStillSearching = false
        streamsError = null
    }

    fun clearSelection() {
        selected = null
        cancelStreams()
    }
}
