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
    private val searchProvider: suspend (String) -> Result<List<YouTubeSearchResult>> = { q ->
        YouTubeClient.search(q)
    }
) {
    var query by mutableStateOf("")
    var isSearching by mutableStateOf(false)
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    var results by mutableStateOf<List<YouTubeSearchResult>>(emptyList())
        private set
    var selected by mutableStateOf<YouTubeSearchResult?>(null)
        private set

    private var searchJob: Job? = null
    private var searchToken = 0

    fun select(item: YouTubeSearchResult) {
        selected = item
    }

    fun clearSelection() {
        selected = null
    }

    fun search() {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        val token = ++searchToken
        searchJob?.cancel()
        selected = null
        isSearching = true
        searchError = null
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
                    }
                    .onFailure { err ->
                        results = emptyList()
                        searchError = err.message?.takeIf { it.isNotBlank() }
                            ?: "YouTube araması başarısız."
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Any unexpected failure becomes a visible error state instead of a crash.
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
}
