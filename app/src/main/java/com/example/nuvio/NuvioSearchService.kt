package com.example.nuvio

import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

class NuvioSearchService(
    private val context: Context,
    private val store: NuvioPluginStore,
    private val runtime: NuvioRuntime,
    private val scope: kotlinx.coroutines.CoroutineScope
) {
    private val tmdbKey = "4e44d9029b1270a757cddc766a1bcb63"
    private val http = okhttp3.OkHttpClient.Builder()
        .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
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

    suspend fun streamsFor(item: TmdbSearchItem, scrapers: List<NuvioScraper>): List<Pair<NuvioScraper, NuvioStream>> {
        val enabled = scrapers.filter { it.enabled && it.supportedTypes.contains(item.mediaType) }
        val sem = Semaphore(8)
        return coroutineScope {
            enabled.map { scraper ->
                async {
                    sem.withPermit {
                        try {
                            val code = store.readCode(scraper) ?: store.download(scraper)
                            val streams = runtime.execute(scraper, code, item.id.toString(), item.mediaType, null, null)
                            streams.map { scraper to it }
                        } catch (e: Exception) {
                            emptyList()
                        }
                    }
                }
            }.awaitAll().flatten()
        }
    }
}