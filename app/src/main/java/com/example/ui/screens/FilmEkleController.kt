package com.example.ui.screens

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.nuvio.NuvioManifest
import com.example.nuvio.NuvioManifestClient
import com.example.nuvio.NuvioPluginStore
import com.example.nuvio.NuvioRuntime
import com.example.nuvio.NuvioScraper
import com.example.nuvio.NuvioStream
import com.example.nuvio.TmdbSearchItem
import com.example.nuvio.NuvioSearchService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    var streamsError by mutableStateOf<String?>(null)
        private set
    val streams = mutableStateListOf<Pair<NuvioScraper, NuvioStream>>()

    var mediaTypeFilter by mutableStateOf("all") // all, movie, tv

    init {
        loadManifest()
    }

    fun loadManifest(force: Boolean = false) {
        scope.launch {
            isLoadingManifest = true
            manifestError = null
            try {
                val m = withContext(Dispatchers.IO) { NuvioManifestClient.fetchManifest() }
                manifest = m
                // download all enabled scrapers in background
                withContext(Dispatchers.IO) {
                    m.scrapers.filter { it.enabled }.forEach { s ->
                        runCatching { store.download(s) }
                    }
                }
            } catch (e: Exception) {
                manifestError = e.message ?: "Manifest yüklenemedi"
            } finally {
                isLoadingManifest = false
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
            selected = null
            streams.clear()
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
        selected = item
        streams.clear()
        streamsError = null
        scope.launch {
            isLoadingStreams = true
            try {
                val res = withContext(Dispatchers.IO) { searchService.streamsFor(item, manifest?.scrapers ?: emptyList()) }
                streams.addAll(res)
                if (res.isEmpty()) streamsError = "Kaynak bulunamadı"
            } catch (e: Exception) {
                streamsError = e.message ?: "Kaynak hatası"
            } finally {
                isLoadingStreams = false
            }
        }
    }

    fun clearSelection() {
        selected = null
        streams.clear()
        streamsError = null
    }
}