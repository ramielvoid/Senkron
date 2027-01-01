package com.example.ui.screens

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.nuvio.NuvioEpisode
import com.example.nuvio.NuvioLanguageFilter
import com.example.nuvio.NuvioLanguageTier
import com.example.nuvio.NuvioManifest
import com.example.nuvio.NuvioManifestClient
import com.example.nuvio.NuvioPluginStore
import com.example.nuvio.NuvioRuntime
import com.example.nuvio.NuvioScraper
import com.example.nuvio.NuvioSeason
import com.example.nuvio.NuvioSearchService
import com.example.nuvio.NuvioStream
import com.example.nuvio.TmdbSearchItem
import com.example.nuvio.episodeFallbackTitle
import com.example.nuvio.parseNuvioManifest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    private val progressPrefs = context.applicationContext
        .getSharedPreferences("nuvio_progress", Context.MODE_PRIVATE)

    private class BestSourceFound(val entry: Pair<NuvioScraper, NuvioStream>) : Exception()
    private class ProbeComplete : Exception()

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
    var selectedRuntime by mutableStateOf<String?>(null)
    var selectedLanguage by mutableStateOf<String?>(null)
    var selectedTrailerUrl by mutableStateOf<String?>(null)
    var selectedBackdropUrl by mutableStateOf<String?>(null)
    private var selectedItemBackdropUrl: String? = null

    // Series season/episode state. Only filled from reported metadata; never invented.
    val seasons = mutableStateListOf<NuvioSeason>()
    var selectedSeason by mutableStateOf<Int?>(null)
        private set
    val episodes = mutableStateListOf<NuvioEpisode>()

    // All Turkish-language sources found for the last auto-pick; exposed for the player source panel.
    val availableSources = mutableStateListOf<Pair<NuvioScraper, NuvioStream>>()
    var selectedEpisode by mutableStateOf<NuvioEpisode?>(null)
        private set
    var isLoadingEpisodes by mutableStateOf(false)
        private set
    var episodesError by mutableStateOf<String?>(null)
        private set

    var isFindingSource by mutableStateOf(false)
        private set
    var sourceError by mutableStateOf<String?>(null)
        private set
    var lastAction by mutableStateOf<AutoPickAction?>(null)
        private set

    var mediaTypeFilter by mutableStateOf("all") // all, movie, tv

    var isTrending by mutableStateOf(false)
        private set

    // Provider-derived tags (Türkçe Dublaj / Altyazılı) per TMDB item; absent = no data yet.
    private val languageTags = mutableStateMapOf<String, NuvioLanguageFilter.TurkishAvailability>()
    private val probeStarted = mutableSetOf<String>()
    private val probeJobs = mutableMapOf<String, Job>()
    private val probeSemaphore = Semaphore(3)

    private var searchJob: Job? = null
    private var searchToken = 0
    private val trendingCache = mutableListOf<TmdbSearchItem>()
    private val trendingPrefs = context.applicationContext
        .getSharedPreferences("film_trending_cache", Context.MODE_PRIVATE)

    private var autoPickJob: Job? = null
    private var autoPickToken = 0
    private var genresJob: Job? = null
    private var episodesJob: Job? = null
    private var episodesToken = 0
    private val collected = mutableListOf<Pair<NuvioScraper, NuvioStream>>()

    companion object {
        const val TOTAL_SEARCH_TIMEOUT_MS = 20_000L
        const val INSTANT_PLAY_QUALITY = 1080
        const val NOT_FOUND_MESSAGE = "Bu içerik için oynatılabilir kaynak bulunamadı"
        const val NO_EPISODES_MESSAGE = "Bu dizi için bölüm listesi bulunamadı"
    }

    init {
        loadManifest()
        loadTrending()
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
        if (q.isBlank()) {
            loadTrending()
            return
        }
        beginListLoad(isTrending = false)
        val token = searchToken
        searchJob = scope.launch {
            try {
                val items = withContext(Dispatchers.IO) { searchService.search(q, mediaTypeFilter) }
                if (token != searchToken) return@launch
                searchResults.addAll(items)
                if (items.isEmpty()) searchError = "Sonuç bulunamadı"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (token == searchToken) searchError = e.message ?: "Arama hatası"
            } finally {
                if (token == searchToken) isSearching = false
            }
        }
    }

    /** Loads TMDB trending movies (tr-TR); shows the disk cache instantly, refreshes in background. */
    fun loadTrending(force: Boolean = false) {
        val diskCache = loadTrendingCache()
        val cache = if (trendingCache.isNotEmpty()) trendingCache else diskCache
        if (!force && cache.isNotEmpty()) {
            searchJob?.cancel()
            searchJob = null
            searchToken += 1
            isTrending = true
            isSearching = false
            searchError = null
            searchResults.clear()
            trendingCache.clear()
            trendingCache.addAll(cache)
            searchResults.addAll(cache)
            selected = null
            selectedGenres.clear()
            lastAction = null
            availableSources.clear()
            cancelAutoPick()
            cancelEpisodes()
            if (isTrendingStale()) {
                refreshTrendingSilently()
            }
            return
        }
        beginListLoad(isTrending = true)
        val token = searchToken
        searchJob = scope.launch {
            try {
                val items = withContext(Dispatchers.IO) { searchService.trendingMovies() }
                if (token != searchToken) return@launch
                trendingCache.clear()
                trendingCache.addAll(items)
                searchResults.addAll(items)
                saveTrendingCache(items)
                if (items.isEmpty()) searchError = "Trend film bulunamadı"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (token == searchToken) searchError = e.message ?: "Trend filmler yüklenemedi"
            } finally {
                if (token == searchToken) isSearching = false
            }
        }
    }

    /** Silently refreshes the trending list in the background, keeping the cached list on failure. */
    fun refreshTrendingSilently() {
        val token = ++searchToken
        searchJob?.cancel()
        searchJob = null
        scope.launch {
            try {
                val items = withContext(Dispatchers.IO) { searchService.trendingMovies() }
                if (token != searchToken) return@launch
                if (items.isEmpty()) return@launch
                trendingCache.clear()
                trendingCache.addAll(items)
                searchResults.clear()
                searchResults.addAll(items)
                saveTrendingCache(items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // keep cached list on failure
            }
        }
    }

    fun isTrendingStale(): Boolean = trendingPrefs.getString("date", null) != todayKey()

    private fun loadTrendingCache(): List<TmdbSearchItem> {
        val raw = trendingPrefs.getString("list", null) ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                TmdbSearchItem(
                    id = o.getInt("id"),
                    title = o.optString("title"),
                    originalTitle = o.optString("originalTitle").takeIf { it.isNotBlank() },
                    overview = o.optString("overview").takeIf { it.isNotBlank() },
                    posterPath = o.optString("posterPath").takeIf { it.isNotBlank() },
                    backdropPath = o.optString("backdropPath").takeIf { it.isNotBlank() },
                    releaseDate = o.optString("releaseDate").takeIf { it.isNotBlank() },
                    mediaType = o.optString("mediaType", "movie"),
                    voteAverage = o.optDouble("voteAverage", 0.0),
                    originalLanguage = o.optString("originalLanguage").takeIf { it.isNotBlank() },
                    genreIds = (o.optJSONArray("genreIds") ?: org.json.JSONArray()).let { a ->
                        (0 until a.length()).mapNotNull { a.optInt(it).takeIf { id -> id > 0 } }
                    },
                    genreNames = (o.optJSONArray("genreNames") ?: org.json.JSONArray()).let { a ->
                        (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
                    }
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveTrendingCache(list: List<TmdbSearchItem>) {
        val arr = org.json.JSONArray()
        list.forEach { item ->
            val o = org.json.JSONObject()
            o.put("id", item.id)
            o.put("title", item.title)
            o.put("originalTitle", item.originalTitle ?: "")
            o.put("overview", item.overview ?: "")
            o.put("posterPath", item.posterPath ?: "")
            o.put("backdropPath", item.backdropPath ?: "")
            o.put("releaseDate", item.releaseDate ?: "")
            o.put("mediaType", item.mediaType)
            o.put("voteAverage", item.voteAverage)
            o.put("originalLanguage", item.originalLanguage ?: "")
            val gids = org.json.JSONArray(); item.genreIds.forEach { gids.put(it) }; o.put("genreIds", gids)
            val gnames = org.json.JSONArray(); item.genreNames.forEach { gnames.put(it) }; o.put("genreNames", gnames)
            arr.put(o)
        }
        trendingPrefs.edit()
            .putString("list", arr.toString())
            .putString("date", todayKey())
            .apply()
    }

    private fun todayKey(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
            .format(java.util.Date())

    fun refresh() {
        if (query.isBlank()) loadTrending(force = true) else search()
    }

    fun onQueryCleared() {
        query = ""
        loadTrending()
    }

    private fun beginListLoad(isTrending: Boolean) {
        searchToken += 1
        searchJob?.cancel()
        searchJob = null
        this.isTrending = isTrending
        isSearching = true
        searchError = null
        searchResults.clear()
        cancelAutoPick()
        cancelEpisodes()
        selected = null
        selectedGenres.clear()
        lastAction = null
        availableSources.clear()
    }

    fun select(item: TmdbSearchItem) {
        cancelAutoPick()
        cancelEpisodes()
        selected = item
        sourceError = null
        lastAction = null
        availableSources.clear()
        selectedGenres.clear()
        selectedRuntime = null
        selectedLanguage = null
        selectedTrailerUrl = null
        selectedBackdropUrl = null
        genresJob?.cancel()
        genresJob = scope.launch {
            try {
                val details = withContext(Dispatchers.IO) { searchService.fetchDetails(item) }
                if (selected == item) {
                    selectedGenres.clear()
                    selectedGenres.addAll(details.genres)
                    selectedRuntime = details.runtimeText
                    selectedLanguage = details.language
                    selectedTrailerUrl = details.trailerUrl
                    selectedBackdropUrl = details.backdropUrl
                    selectedItemBackdropUrl = details.backdropUrl
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }
        }
        if (item.mediaType == "tv") {
            loadSeasons(item)
        }
    }

    fun clearSelection() {
        selected = null
        selectedGenres.clear()
        selectedRuntime = null
        selectedLanguage = null
        selectedTrailerUrl = null
        selectedBackdropUrl = null
        genresJob?.cancel()
        cancelEpisodes()
        lastAction = null
        cancelAutoPick()
    }

    private fun itemKey(item: TmdbSearchItem): String = "${item.mediaType}_${item.id}"

    fun languageAvailabilityFor(item: TmdbSearchItem): NuvioLanguageFilter.TurkishAvailability? =
        languageTags[itemKey(item)]

    /**
     * Probes the configured Nuvio scrapers for this title and records which Turkish options
     * their streams actually advertise. Results are cached per item; no tags are invented.
     */
    fun probeLanguageTags(item: TmdbSearchItem) {
        val key = itemKey(item)
        if (languageTags.containsKey(key) || key in probeStarted) return
        val scrapers = manifest?.scrapers.orEmpty()
        if (scrapers.isEmpty()) return
        probeStarted.add(key)
        val season = if (item.mediaType == "tv") 1 else null
        val episode = if (item.mediaType == "tv") 1 else null
        val job = scope.launch {
            val found = mutableListOf<NuvioStream>()
            var acquired = false
            try {
                probeSemaphore.withPermit {
                    acquired = true
                    try {
                        withTimeoutOrNull(6000L) {
                            withContext(Dispatchers.IO) {
                                searchService.streamsFor(
                                    item = item,
                                    scrapers = scrapers,
                                    season = season,
                                    episode = episode,
                                    perPluginTimeoutMs = 5_000L,
                                    onBatch = { batch ->
                                        val done = synchronized(found) {
                                            found.addAll(batch.map { it.second })
                                            val av = NuvioLanguageFilter.availability(found)
                                            av.hasTurkishDub && av.hasTurkishSubtitle
                                        }
                                        if (done) throw ProbeComplete()
                                    }
                                )
                            }
                        }
                    } catch (e: ProbeComplete) {
                        // Both tags are already confirmed; no need to wait for slower plugins.
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Probe failure simply means no tag data.
            } finally {
                if (acquired) {
                    val snapshot = synchronized(found) { found.toList() }
                    languageTags[key] = NuvioLanguageFilter.availability(snapshot)
                }
                probeStarted.remove(key)
                probeJobs.remove(key)
            }
        }
        probeJobs[key] = job
    }

    /** Loads the season list and then the last watched (or first) season's episodes. */
    fun retryEpisodes() {
        val item = selected ?: return
        if (item.mediaType != "tv") return
        loadSeasons(item)
    }

    private fun cancelEpisodes() {
        episodesJob?.cancel()
        episodesJob = null
        episodesToken++
        seasons.clear()
        selectedSeason = null
        episodes.clear()
        selectedEpisode = null
        isLoadingEpisodes = false
        episodesError = null
    }

    private fun loadSeasons(item: TmdbSearchItem) {
        episodesJob?.cancel()
        episodesToken++
        val token = episodesToken
        seasons.clear()
        episodes.clear()
        selectedSeason = null
        selectedEpisode = null
        episodesError = null
        isLoadingEpisodes = true
        episodesJob = scope.launch {
            val loaded = try {
                withContext(Dispatchers.IO) { searchService.fetchSeasons(item) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (token != episodesToken || selected != item) return@launch
            seasons.addAll(loaded)
            if (loaded.isEmpty()) {
                isLoadingEpisodes = false
                episodesError = NO_EPISODES_MESSAGE
                return@launch
            }
            val lastSeason = progressPrefs.getInt(progressKey(item.id, "season"), -1)
            val lastEpisode = progressPrefs.getInt(progressKey(item.id, "episode"), -1)
            val startSeason = loaded.firstOrNull { it.seasonNumber == lastSeason }?.seasonNumber
                ?: loaded.first().seasonNumber
            loadEpisodes(item, startSeason, preferredEpisode = if (lastSeason == startSeason) lastEpisode else -1)
        }
    }

    fun selectSeason(seasonNumber: Int) {
        val item = selected ?: return
        if (item.mediaType != "tv") return
        if (seasonNumber == selectedSeason && episodes.isNotEmpty()) return
        cancelAutoPick()
        lastAction = null
        loadEpisodes(item, seasonNumber, preferredEpisode = -1)
    }

    private fun loadEpisodes(item: TmdbSearchItem, seasonNumber: Int, preferredEpisode: Int) {
        episodesJob?.cancel()
        episodesToken++
        val token = episodesToken
        selectedSeason = seasonNumber
        episodes.clear()
        selectedEpisode = null
        episodesError = null
        isLoadingEpisodes = true
        episodesJob = scope.launch {
            val loaded = try {
                withContext(Dispatchers.IO) { searchService.fetchEpisodes(item, seasonNumber) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (token != episodesToken || selected != item || selectedSeason != seasonNumber) return@launch
            episodes.addAll(loaded)
            selectedEpisode = loaded.firstOrNull { it.episode == preferredEpisode } ?: loaded.firstOrNull()
            if (loaded.isEmpty()) episodesError = NO_EPISODES_MESSAGE
            isLoadingEpisodes = false
        }
    }

    fun selectEpisode(episode: NuvioEpisode) {
        val item = selected ?: return
        if (item.mediaType != "tv") return
        if (episode.season != selectedSeason) return
        if (selectedEpisode == episode) return
        cancelAutoPick()
        lastAction = null
        selectedEpisode = episode
        selectedBackdropUrl = episode.stillPath?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w780$it" }
            ?: selectedItemBackdropUrl
    }

    fun playEpisode(
        episode: NuvioEpisode,
        onPlayNow: (url: String, title: String) -> Unit
    ) {
        val item = selected ?: return
        if (item.mediaType != "tv") return
        if (episode.season != selectedSeason) return
        if (selectedEpisode != episode) {
            cancelAutoPick()
            lastAction = null
            selectedEpisode = episode
        }
        startAutoPick(AutoPickAction.PLAY, onPlayNow)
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

    private fun progressKey(seriesId: Int, field: String): String = "series_${seriesId}_$field"

    private fun startAutoPick(action: AutoPickAction, deliver: (url: String, title: String) -> Unit) {
        val item = selected ?: return
        val scrapers = manifest?.scrapers.orEmpty()
        val isSeries = item.mediaType == "tv"
        val targetEpisode: NuvioEpisode? = if (isSeries) {
            if (isLoadingEpisodes) {
                sourceError = "Bölümler yükleniyor, lütfen tekrar dene"
                return
            }
            selectedEpisode ?: episodes.firstOrNull()
        } else {
            null
        }
        if (isSeries && targetEpisode == null) {
            sourceError = episodesError ?: NO_EPISODES_MESSAGE
            return
        }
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
            if (isSeries && selectedEpisode != targetEpisode) return
            val stream = best.second
            val fallbackTitle = if (targetEpisode != null) {
                episodeFallbackTitle(item.title, targetEpisode.season, targetEpisode.episode)
            } else {
                item.title
            }
            val baseTitle = if (targetEpisode != null) fallbackTitle else item.title
            val tier = NuvioLanguageFilter.classify(stream)
            val languageLabel = when (tier) {
                NuvioLanguageTier.TURKCE_ALTYAZI -> "Alt Yazılı"
                else -> tier?.label ?: ""
            }
            val title = if (languageLabel.isNotBlank()) {
                "$baseTitle - $languageLabel"
            } else {
                stream.title ?: stream.name ?: baseTitle
            }
            // Publish the full sorted source list for the player source panel.
            val sortedSources = synchronized(collected) {
                collected.toList()
            }.filter { NuvioLanguageFilter.classify(it.second) != null }
                .sortedWith(
                    compareBy<Pair<NuvioScraper, NuvioStream>>(
                        { NuvioLanguageFilter.classify(it.second)?.ordinal ?: Int.MAX_VALUE },
                        { -NuvioLanguageFilter.qualityScore(it.second) },
                        { it.first.name.lowercase(java.util.Locale.ROOT) }
                    )
                )
            availableSources.clear()
            availableSources.addAll(sortedSources)
            FilmSourceCache.sources.clear()
            FilmSourceCache.sources.addAll(sortedSources)
            FilmSourceCache.currentUrl = stream.url
            FilmSourceCache.baseTitle = baseTitle
            FilmSourceCache.backdropUrl = selectedBackdropUrl
            FilmSourceCache.posterUrl = item.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
            if (targetEpisode != null) {
                progressPrefs.edit()
                    .putInt(progressKey(item.id, "season"), targetEpisode.season)
                    .putInt(progressKey(item.id, "episode"), targetEpisode.episode)
                    .apply()
            }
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
                            season = targetEpisode?.season,
                            episode = targetEpisode?.episode,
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
        availableSources.clear()
        FilmSourceCache.clear()
    }
}

object FilmSourceCache {
    val sources = mutableListOf<Pair<NuvioScraper, NuvioStream>>()
    var currentUrl: String = ""
    var baseTitle: String = ""
    var backdropUrl: String? = null
    var posterUrl: String? = null

    fun clear() {
        sources.clear()
        currentUrl = ""
        baseTitle = ""
        backdropUrl = null
        posterUrl = null
    }
}
