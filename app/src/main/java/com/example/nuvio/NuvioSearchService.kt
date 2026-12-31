package com.example.nuvio

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class NuvioSearchService(
    private val context: Context,
    private val store: NuvioPluginStore,
    private val runtime: NuvioRuntime,
    private val scope: kotlinx.coroutines.CoroutineScope
) {
    private val tmdbKey = "4e44d9029b1270a757cddc766a1bcb63"
    private val http = okhttp3.OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun search(query: String, filter: String = "all"): List<TmdbSearchItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = if (filter == "movie") {
            "https://api.themoviedb.org/3/search/movie?api_key=$tmdbKey&query=$encoded&language=tr-TR&page=1"
        } else if (filter == "tv") {
            "https://api.themoviedb.org/3/search/tv?api_key=$tmdbKey&query=$encoded&language=tr-TR&page=1"
        } else {
            "https://api.themoviedb.org/3/search/multi?api_key=$tmdbKey&query=$encoded&language=tr-TR&page=1"
        }
        val req = okhttp3.Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("TMDB HTTP ${resp.code}")
            val body = resp.body?.string() ?: return emptyList()
            val root = JSONObject(body)
            val arr = root.optJSONArray("results") ?: JSONArray()
            val out = mutableListOf<TmdbSearchItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val mediaType = o.optString("media_type", if (filter == "tv") "tv" else "movie")
                if (mediaType != "movie" && mediaType != "tv") continue
                val title = if (mediaType == "tv") o.optString("name") else o.optString("title")
                if (title.isBlank()) continue
                out.add(
                    TmdbSearchItem(
                        id = o.optInt("id"),
                        title = title,
                        originalTitle = if (mediaType == "tv") o.optString("original_name") else o.optString("original_title"),
                        overview = o.optString("overview"),
                        posterPath = o.optString("poster_path").takeIf { it.isNotBlank() },
                        backdropPath = o.optString("backdrop_path").takeIf { it.isNotBlank() },
                        releaseDate = if (mediaType == "tv") o.optString("first_air_date") else o.optString("release_date"),
                        mediaType = mediaType,
                        voteAverage = o.optDouble("vote_average", 0.0)
                    )
                )
            }
            return out
        }
    }

    suspend fun fetchGenres(item: TmdbSearchItem): List<String> {
        val url = "https://api.themoviedb.org/3/${item.mediaType}/${item.id}?api_key=$tmdbKey&language=tr-TR"
        val req = okhttp3.Request.Builder().url(url).build()
        return try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = JSONObject(resp.body?.string() ?: return emptyList())
                val arr = root.optJSONArray("genres") ?: return emptyList()
                val out = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val name = arr.optJSONObject(i)?.optString("name")?.trim().orEmpty()
                    if (name.isNotEmpty()) out.add(name)
                }
                out
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Runs all matching enabled scrapers in parallel and calls [onBatch] as soon as
     * any scraper returns streams. Each scraper has a short timeout and does not
     * block the others. The caller cancels this coroutine to enforce the total cap.
     */
    suspend fun streamsFor(
        item: TmdbSearchItem,
        scrapers: List<NuvioScraper>,
        concurrency: Int = 24,
        perPluginTimeoutMs: Long = 10_000L,
        onBatch: suspend (List<Pair<NuvioScraper, NuvioStream>>) -> Unit
    ) {
        val enabled = scrapers.filter { it.enabled && it.supportedTypes.contains(item.mediaType) }
        if (enabled.isEmpty()) return
        val sem = Semaphore(concurrency)
        coroutineScope {
            enabled.forEach { scraper ->
                launch {
                    sem.withPermit {
                        val streams = try {
                            withTimeoutOrNull(perPluginTimeoutMs) {
                                val code = store.readCode(scraper) ?: store.download(scraper)
                                runtime.execute(
                                    scraper = scraper,
                                    code = code,
                                    tmdbId = item.id.toString(),
                                    mediaType = item.mediaType,
                                    season = null,
                                    episode = null,
                                    timeoutMs = perPluginTimeoutMs
                                )
                            } ?: emptyList()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            emptyList()
                        }
                        if (streams.isNotEmpty()) {
                            onBatch(streams.map { scraper to it })
                        }
                    }
                }
            }
        }
    }
}
