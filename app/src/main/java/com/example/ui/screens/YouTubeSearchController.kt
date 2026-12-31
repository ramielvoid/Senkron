package com.example.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.youtube.YouTubeClient
import com.example.youtube.YouTubeSearchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class YouTubeSearchController(private val scope: CoroutineScope) {
    var query by mutableStateOf("")
    var isSearching by mutableStateOf(false)
    var searchError by mutableStateOf<String?>(null)
    var results by mutableStateOf<List<YouTubeSearchResult>>(emptyList())
    var selected by mutableStateOf<YouTubeSearchResult?>(null)

    private var searchJob: Job? = null

    fun select(item: YouTubeSearchResult) {
        selected = item
    }

    fun clearSelection() {
        selected = null
    }

    fun search() {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        searchJob?.cancel()
        searchJob = scope.launch {
            selected = null
            isSearching = true
            searchError = null
            YouTubeClient.search(cleaned)
                .onSuccess { list ->
                    results = list
                    searchError = null
                }
                .onFailure { err ->
                    searchError = err.message?.takeIf { it.isNotBlank() }
                        ?: "YouTube araması başarısız."
                }
            isSearching = false
        }
    }
}
