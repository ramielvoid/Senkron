package com.example.nuvio

import androidx.compose.runtime.Immutable
import org.json.JSONObject

data class NuvioScraper(
    val id: String,
    val name: String,
    val description: String = "",
    val version: String = "",
    val author: String = "",
    val filename: String,
    val supportedTypes: List<String> = listOf("movie", "tv"),
    val enabled: Boolean = true,
    val formats: List<String> = emptyList(),
    val contentLanguage: List<String> = emptyList(),
    val logo: String? = null
)

data class NuvioManifest(
    val name: String,
    val version: String,
    val description: String = "",
    val author: String = "",
    val scrapers: List<NuvioScraper>
)

data class NuvioStream(
    val title: String? = null,
    val name: String? = null,
    val description: String? = null,
    val url: String,
    val quality: String? = null,
    val size: String? = null,
    val language: String? = null,
    val provider: String? = null,
    val type: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<NuvioSubtitle> = emptyList()
)

data class NuvioSubtitle(
    val url: String,
    val language: String = "Unknown",
    val name: String? = null,
    val headers: Map<String, String> = emptyMap()
)

data class NuvioSeason(
    val seasonNumber: Int,
    val name: String? = null,
    val episodeCount: Int? = null
)

data class NuvioEpisode(
    val season: Int,
    val episode: Int,
    val title: String? = null,
    val overview: String? = null,
    val stillPath: String? = null,
    val airDate: String? = null
)

fun episodeFallbackTitle(seriesTitle: String, season: Int, episode: Int): String =
    "$seriesTitle S${season}B$episode"

@Immutable
data class TmdbSearchItem(
    val id: Int,
    val title: String,
    val originalTitle: String? = null,
    val overview: String? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val releaseDate: String? = null,
    val mediaType: String, // "movie" or "tv"
    val voteAverage: Double = 0.0,
    val originalLanguage: String? = null,
    val genreIds: List<Int> = emptyList(),
    val genreNames: List<String> = emptyList()
)

data class TmdbDetail(
    val runtimeText: String? = null,
    val language: String? = null,
    val genres: List<String> = emptyList(),
    val trailerUrl: String? = null,
    val backdropUrl: String? = null
)

fun parseNuvioManifest(json: String): NuvioManifest {
    val root = JSONObject(json)
    val scrapersArr = root.optJSONArray("scrapers") ?: org.json.JSONArray()
    val scrapers = mutableListOf<NuvioScraper>()
    for (i in 0 until scrapersArr.length()) {
        val o = scrapersArr.optJSONObject(i) ?: continue
        val id = o.optString("id").trim()
        val name = o.optString("name").trim()
        val filename = o.optString("filename").trim()
        if (id.isEmpty() || name.isEmpty() || filename.isEmpty()) continue
        val enabled = o.optBoolean("enabled", true)
        val typesArr = o.optJSONArray("supportedTypes")
        val types = mutableListOf<String>()
        if (typesArr != null) for (j in 0 until typesArr.length()) types.add(typesArr.optString(j))
        if (types.isEmpty()) types.addAll(listOf("movie", "tv"))
        val formatsArr = o.optJSONArray("formats")
        val formats = mutableListOf<String>()
        if (formatsArr != null) for (j in 0 until formatsArr.length()) formats.add(formatsArr.optString(j))
        val langsArr = o.optJSONArray("contentLanguage")
        val langs = mutableListOf<String>()
        if (langsArr != null) for (j in 0 until langsArr.length()) langs.add(langsArr.optString(j))
        scrapers.add(
            NuvioScraper(
                id = id,
                name = name,
                description = o.optString("description", ""),
                version = o.optString("version", ""),
                author = o.optString("author", ""),
                filename = filename,
                supportedTypes = types,
                enabled = enabled,
                formats = formats,
                contentLanguage = langs,
                logo = o.optString("logo").takeIf { it.isNotBlank() }
            )
        )
    }
    return NuvioManifest(
        name = root.optString("name", "Nuvio"),
        version = root.optString("version", ""),
        description = root.optString("description", ""),
        author = root.optString("author", ""),
        scrapers = scrapers
    )
}