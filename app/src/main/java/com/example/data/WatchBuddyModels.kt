package com.example.data

import android.net.Uri
import java.net.URLEncoder

data class WatchBuddyCategory(
    val encodedUrl: String,
    val encodedName: String,
    val displayName: String
)

data class WatchBuddyPlugin(
    val name: String,
    val language: String,
    val description: String,
    val favicon: String?,
    val mainUrl: String?,
    val mainPage: List<WatchBuddyCategory> = emptyList()
)

data class DeletedPluginRecord(
    val name: String,
    val language: String,
    val description: String,
    val favicon: String?,
    val deletedAtMs: Long
)

data class WatchBuddyMediaItem(
    val title: String,
    val url: String,
    val poster: String?,
    val pluginName: String = ""
)

data class WatchBuddyEpisode(
    val season: Int,
    val episode: Int,
    val title: String,
    val url: String
)

data class WatchBuddyContentDetail(
    val title: String,
    val url: String,
    val poster: String?,
    val cover: String?,
    val description: String?,
    val year: String?,
    val rating: String?,
    val duration: String?,
    val tags: List<String>,
    val actors: String?,
    val episodes: List<WatchBuddyEpisode>
)

data class WatchBuddySubtitle(
    val name: String,
    val url: String
)

data class WatchBuddyVideoLink(
    val name: String,
    val url: String,
    val referer: String = "",
    val userAgent: String = "",
    val extraHeaders: Map<String, String> = emptyMap(),
    val subtitles: List<WatchBuddySubtitle> = emptyList()
)

object WatchBuddyStreamResolver {
    const val BASE_URL = "https://stream.watchbuddy.tv"
    const val SUBTITLE_FRAGMENT_KEY = "senkron_sub="
    private const val MAX_FIRESTORE_URL_LEN = 1960

    private val PROTECTION_PARAMS = listOf(
        "md5=", "expires=", "expire=", "token=", "hmac=", "hash=",
        "auth=", "sign=", "key=", "st=", "e=", "t=", "h=", "s="
    )

    fun isIpPinnedUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (
            lower.contains("vmnow.online") ||
            lower.contains("cloudwindow-route.com") ||
            lower.contains("uk-traffic-") ||
            lower.contains("delivery-node-") ||
            lower.contains("voe-network") ||
            lower.contains("v-acctoken=")
        ) {
            return true
        }
        if (Regex("[?&]asn=\\d+").containsMatchIn(lower)) return true
        if (Regex("[?&]i=\\d+\\.\\d+").containsMatchIn(lower)) return true
        if (Regex("[?&](client_ip|user_ip)=\\d+\\.\\d+").containsMatchIn(lower)) return true
        return false
    }

    private fun looksLikeDirectMedia(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains(".m3u8") ||
            lower.contains(".m3u") ||
            lower.contains("/hls/") ||
            lower.contains("/m3u8/") ||
            lower.contains("master.txt") ||
            lower.contains("/manifests/") ||
            lower.contains("playlist.m3u8") ||
            lower.contains(".mp4") ||
            lower.contains(".webm") ||
            lower.contains(".mkv") ||
            lower.contains(".mov")
    }

    fun pickPreferredSubtitle(subtitles: List<WatchBuddySubtitle>): WatchBuddySubtitle? {
        if (subtitles.isEmpty()) return null
        return subtitles.firstOrNull { sub ->
            val n = sub.name.lowercase()
            n.contains("türk") || n.contains("turk") || n == "tr" || n.startsWith("tr ") || n.contains("[tr]")
        } ?: subtitles.firstOrNull { sub ->
            val n = sub.name.lowercase()
            n.contains("eng") || n.contains("ing") || n == "en" || n.startsWith("en ")
        } ?: subtitles.firstOrNull()
    }

    fun buildPlayableRoomUrl(
        link: WatchBuddyVideoLink,
        baseUrl: String = BASE_URL
    ): String {
        val rawUrl = link.url.trim()
        if (rawUrl.isBlank()) return ""

        val cleanBase = baseUrl.trimEnd('/')
        val hasHeaders = link.referer.isNotBlank() ||
            link.userAgent.isNotBlank() ||
            link.extraHeaders.isNotEmpty()
        val ipPinned = isIpPinnedUrl(rawUrl)
        val lower = rawUrl.lowercase()
        val hasProtection = PROTECTION_PARAMS.any { lower.contains(it) }

        val needsProxy = when {
            rawUrl.startsWith("http://", ignoreCase = true) -> true
            hasHeaders -> true
            ipPinned -> false
            hasProtection -> true
            !looksLikeDirectMedia(rawUrl) -> true
            else -> false
        }

        val streamUrl = if (needsProxy) {
            val builder = Uri.parse("$cleanBase/proxy/video").buildUpon()
                .appendQueryParameter("url", rawUrl)
            if (link.userAgent.isNotBlank()) {
                builder.appendQueryParameter("user_agent", link.userAgent)
            }
            if (link.referer.isNotBlank()) {
                builder.appendQueryParameter("referer", link.referer)
            }
            if (link.extraHeaders.isNotEmpty()) {
                val json = org.json.JSONObject(link.extraHeaders).toString()
                builder.appendQueryParameter("extra_headers", json)
            }
            val candidate = builder.build().toString()
            if (candidate.length <= MAX_FIRESTORE_URL_LEN) candidate else rawUrl
        } else {
            rawUrl
        }

        val subtitle = pickPreferredSubtitle(link.subtitles)
        if (subtitle != null && subtitle.url.isNotBlank()) {
            val subBuilder = Uri.parse("$cleanBase/proxy/subtitle").buildUpon()
                .appendQueryParameter("url", subtitle.url.trim())
            if (link.referer.isNotBlank()) {
                subBuilder.appendQueryParameter("referer", link.referer)
            }
            if (link.userAgent.isNotBlank()) {
                subBuilder.appendQueryParameter("user_agent", link.userAgent)
            }
            val subProxyUrl = subBuilder.build().toString()
            val encodedFragment = runCatching {
                URLEncoder.encode(subProxyUrl, "UTF-8")
            }.getOrNull()
            if (!encodedFragment.isNullOrBlank()) {
                val withSub = "$streamUrl#$SUBTITLE_FRAGMENT_KEY$encodedFragment"
                if (withSub.length <= MAX_FIRESTORE_URL_LEN) {
                    return withSub
                }
            }
        }

        return streamUrl.take(2000)
    }
}
