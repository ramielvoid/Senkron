package com.example.ui.screens

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.live.LiveChannel
import com.example.live.LiveTvCategories
import com.example.live.LiveTvCategory
import com.example.live.LiveTvClient
import com.example.live.LiveTvStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class LiveTvAction { PLAY, QUEUE }

@Stable
class LiveTvController(
    private val scope: CoroutineScope
) {
    val channels = mutableStateListOf<LiveChannel>()
    var isLoading by mutableStateOf(false)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var hasLoaded by mutableStateOf(false)
        private set

    var selectedCategory by mutableStateOf<LiveTvCategory?>(null)
        private set
    var selectedChannel by mutableStateOf<LiveChannel?>(null)
        private set

    var query by mutableStateOf("")
    var submittedQuery by mutableStateOf("")
        private set

    var isResolving by mutableStateOf(false)
        private set
    var sourceError by mutableStateOf<String?>(null)
        private set
    var lastAction by mutableStateOf<LiveTvAction?>(null)
        private set

    private var loadJob: Job? = null
    private var resolveJob: Job? = null
    private var resolveToken = 0
    private var started = false

    fun ensureLoaded() {
        if (started) return
        started = true
        load()
    }

    fun load(force: Boolean = false) {
        if (isLoading) return
        loadJob?.cancel()
        isLoading = true
        loadError = null
        loadJob = scope.launch {
            val result = LiveTvClient.loadChannels(force = force)
            result.onSuccess { list ->
                channels.clear()
                channels.addAll(list)
                hasLoaded = true
                loadError = null
            }.onFailure { err ->
                if (err is CancellationException) throw err
                if (channels.isEmpty()) {
                    loadError = err.message ?: "Canlı TV kanalları yüklenemedi"
                }
            }
            isLoading = false
        }
    }

    fun search() {
        submittedQuery = query.trim()
    }

    fun clearSearch() {
        query = ""
        submittedQuery = ""
    }

    fun openCategory(category: LiveTvCategory) {
        cancelResolve()
        selectedCategory = category
        selectedChannel = null
        query = ""
        submittedQuery = ""
    }

    fun backToCategories() {
        cancelResolve()
        selectedChannel = null
        selectedCategory = null
        query = ""
        submittedQuery = ""
    }

    fun backToList() {
        cancelResolve()
        selectedChannel = null
        query = ""
        submittedQuery = ""
    }

    fun select(channel: LiveChannel) {
        cancelResolve()
        selectedChannel = channel
        sourceError = null
        lastAction = null
    }

    fun clearSelection() {
        cancelResolve()
        selectedChannel = null
        sourceError = null
        lastAction = null
    }

    fun countFor(category: LiveTvCategory): Int =
        LiveTvCategories.inCategory(channels, category).size

    /** Channels on the category screen search result (searches all channels). */
    fun allSearchResults(): List<LiveChannel> =
        LiveTvCategories.search(channels, submittedQuery)

    /** Channels on a category list screen after applying the search query. */
    fun visibleChannels(): List<LiveChannel> {
        val category = selectedCategory ?: return allSearchResults()
        val base = LiveTvCategories.inCategory(channels, category)
        return LiveTvCategories.search(base, submittedQuery)
    }

    fun playSelected(onReady: (LiveChannel, LiveTvStream) -> Unit) {
        startResolve(LiveTvAction.PLAY) { channel, stream -> onReady(channel, stream) }
    }

    fun queueSelected(onReady: (LiveChannel, LiveTvStream) -> Unit) {
        startResolve(LiveTvAction.QUEUE) { channel, stream -> onReady(channel, stream) }
    }

    fun retryLastAction(onReady: (LiveChannel, LiveTvStream) -> Unit) {
        when (lastAction) {
            LiveTvAction.QUEUE -> queueSelected(onReady)
            else -> playSelected(onReady)
        }
    }

    private fun startResolve(action: LiveTvAction, deliver: (LiveChannel, LiveTvStream) -> Unit) {
        val channel = selectedChannel ?: return
        cancelResolve()
        lastAction = action
        isResolving = true
        sourceError = null
        val token = resolveToken
        resolveJob = scope.launch {
            val result = LiveTvClient.resolveStream(channel)
            if (token != resolveToken || selectedChannel != channel) return@launch
            isResolving = false
            result.onSuccess { stream ->
                sourceError = null
                deliver(channel, stream)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                sourceError = err.message ?: "Kanal akışı çözülemedi."
            }
        }
    }

    private fun cancelResolve() {
        resolveToken += 1
        resolveJob?.cancel()
        resolveJob = null
        isResolving = false
        sourceError = null
    }
}
