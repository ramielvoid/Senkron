package com.example.ui.screens

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.youtube.YouTubeClient
import com.example.youtube.YouTubeSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Stable
class YouTubeSearchController(
    private val scope: CoroutineScope,
    private val trendingProvider: suspend () -> Result<List<YouTubeSearchResult>> = {
        YouTubeClient.trending()
    },
    private val searchProvider: suspend (String) -> Result<List<YouTubeSearchResult>> = { q ->
        YouTubeClient.search(q)
    }
) {
    var query by mutableStateOf("")
    var isSearching by mutableStateOf(false)
        private set
    var isTrending by mutableStateOf(false)
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    var results by mutableStateOf<List<YouTubeSearchResult>>(emptyList())
        private set
    var selected by mutableStateOf<YouTubeSearchResult?>(null)
        private set

    private var searchJob: Job? = null
    private var searchToken = 0
    private var trendingCache: List<YouTubeSearchResult> = emptyList()
    private var trendingLoaded = false

    fun select(item: YouTubeSearchResult) {
        selected = item
    }

    fun clearSelection() {
        selected = null
    }

    /** Loads trending videos the first time the YouTube tab is opened. */
    fun ensureTrendingLoaded() {
        if (isSearching || query.isNotBlank() || selected != null) return
        if (trendingCache.isEmpty()) {
            val cached = com.example.youtube.YouTubeClient.cachedTrending()
            if (cached.isNotEmpty()) {
                trendingCache = cached
                results = cached
                com.example.youtube.YouTubeClient.warmUpAsync(cached.firstOrNull()?.videoId)
            }
        }
        if (trendingCache.isNotEmpty()) {
            showTrending()
            if (com.example.youtube.YouTubeClient.isTrendingStale()) {
                // background daily refresh; do not block the cached list
                refreshTrendingSilently()
            }
            return
        }
        if (trendingLoaded) {
            showTrending()
            return
        }
        loadTrending(force = false)
    }

    fun onQueryChanged(newQuery: String) {
        query = newQuery
        if (newQuery.isBlank() && selected == null) {
            if (trendingLoaded) showTrending() else ensureTrendingLoaded()
        }
    }

    fun search() {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) {
            loadTrending(force = false)
            return
        }
        branchStart(isTrending = false)
        val token = searchToken
        searchJob = scope.launch {
            try {
                val outcome = try {
                    searchProvider(cleaned)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Result.failure(e)
                }
                if (token != searchToken) return@launch
                outcome
                    .onSuccess { list ->
                        results = list.distinctBy { it.videoId }
                        searchError = if (list.isEmpty()) "Sonuç bulunamadı." else null
                        com.example.youtube.YouTubeClient.warmUpAsync(list.firstOrNull()?.videoId)
                    }
                    .onFailure { err ->
                        results = emptyList()
                        searchError = err.message?.takeIf { it.isNotBlank() }
                            ?: "YouTube araması başarısız."
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (token == searchToken) {
                    results = emptyList()
                    searchError = e.message?.takeIf { it.isNotBlank() }
                        ?: "YouTube araması başarısız."
                }
            } finally {
                if (token == searchToken) {
                    isSearching = false
                    searchJob = null
                }
            }
        }
    }

    fun refresh() {
        if (isTrending && query.isBlank()) loadTrending(force = true) else search()
    }

    fun refreshTrendingSilently() {
        val token = ++searchToken
        scope.launch {
            try {
                val outcome = try {
                    trendingProvider()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Result.failure(e)
                }
                if (token != searchToken) return@launch
                outcome.onSuccess { list ->
                    val unique = list.distinctBy { it.videoId }
                    trendingCache = unique
                    trendingLoaded = true
                    results = unique
                    searchError = if (unique.isEmpty()) "Trend video bulunamadı." else null
                    com.example.youtube.YouTubeClient.warmUpAsync(unique.firstOrNull()?.videoId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // keep cached list on failure
            }
        }
    }

    fun loadTrending(force: Boolean = false) {
        branchStart(isTrending = true)
        if (!force && trendingLoaded) {
            results = trendingCache
            isSearching = false
            searchError = if (trendingCache.isEmpty()) "Trend video bulunamadı." else null
            return
        }
        val token = searchToken
        searchJob = scope.launch {
            try {
                val outcome = try {
                    trendingProvider()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Result.failure(e)
                }
                if (token != searchToken) return@launch
                outcome
                    .onSuccess { list ->
                        val unique = list.distinctBy { it.videoId }
                        trendingCache = unique
                        trendingLoaded = true
                        results = unique
                        searchError = if (unique.isEmpty()) "Trend video bulunamadı." else null
                        com.example.youtube.YouTubeClient.warmUpAsync(unique.firstOrNull()?.videoId)
                    }
                    .onFailure { err ->
                        if (trendingCache.isNotEmpty()) {
                            results = trendingCache
                            searchError = null
                        } else {
                            results = emptyList()
                            searchError = err.message?.takeIf { it.isNotBlank() }
                                ?: "Trend videolar yüklenemedi."
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (token == searchToken) {
                    results = emptyList()
                    searchError = e.message?.takeIf { it.isNotBlank() }
                        ?: "Trend videolar yüklenemedi."
                }
            } finally {
                if (token == searchToken) {
                    isSearching = false
                    searchJob = null
                }
            }
        }
    }

    private fun showTrending() {
        branchStart(isTrending = true)
        results = trendingCache
        isSearching = false
        searchError = if (trendingCache.isEmpty()) "Trend video bulunamadı." else null
    }

    private fun branchStart(isTrending: Boolean) {
        searchToken += 1
        searchJob?.cancel()
        searchJob = null
        this.isTrending = isTrending
        selected = null
        isSearching = true
        searchError = null
    }
}
