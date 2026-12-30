package com.example.vessel

data class VesselRepo(
    val id: String,
    val name: String,
    val description: String,
    val iconUrl: String? = null,
    val plugins: List<VesselPluginItem> = emptyList()
)

data class VesselPluginItem(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val capabilities: List<String> = emptyList(),
    val contentTypes: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val iconUrl: String? = null,
    val sourcePath: String? = null,
    val isInstalled: Boolean = false,
    val isEnabled: Boolean = true,
    val settings: Map<String, String> = emptyMap(),
    val lastError: String? = null
)

data class VesselMediaItem(
    val id: String,
    val title: String,
    val type: String = "movie",
    val isAnime: Boolean = false,
    val year: Int? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val rating: Float? = null,
    val pluginId: String = "",
    val pluginName: String = ""
)

data class VesselHomeShelf(
    val id: String,
    val title: String,
    val pluginId: String,
    val pluginName: String,
    val items: List<VesselMediaItem> = emptyList()
)

data class VesselSeason(
    val season: Int,
    val title: String? = null,
    val episodeCount: Int? = null
)

data class VesselEpisode(
    val streamId: String,
    val season: Int,
    val episode: Int,
    val title: String? = null,
    val thumbnail: String? = null,
    val overview: String? = null
)

data class VesselContentDetail(
    val nativeId: String,
    val pluginId: String,
    val pluginName: String = "",
    val type: String = "movie",
    val isAnime: Boolean = false,
    val title: String,
    val year: Int? = null,
    val synopsis: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val rating: Float? = null,
    val genres: List<String> = emptyList(),
    val seasons: List<VesselSeason> = emptyList(),
    val episodes: List<VesselEpisode> = emptyList()
)

data class VesselSubtitle(
    val lang: String,
    val label: String,
    val url: String
)

data class VesselStreamLink(
    val url: String,
    val quality: String? = null,
    val label: String,
    val kind: String = "auto",
    val language: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<VesselSubtitle> = emptyList(),
    val pluginId: String? = null
)

data class VesselLiveChannel(
    val id: String,
    val name: String,
    val group: String,
    val logo: String? = null,
    val streamUrl: String,
    val backupUrls: List<String> = emptyList()
)

data class VesselLiveCategory(
    val title: String,
    val count: Int,
    val channels: List<VesselLiveChannel>
)
