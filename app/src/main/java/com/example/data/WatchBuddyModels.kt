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

    fun looksLikeDirectMedia(url: String): Boolean {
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
                val safeExtras = link.extraHeaders.filterKeys { k ->
                    k.isNotBlank() && k.lowercase() !in RESTRICTED_EXTRA_HEADERS
                }
                if (safeExtras.isNotEmpty()) {
                    val json = org.json.JSONObject(safeExtras).toString()
                    builder.appendQueryParameter("extra_headers", json)
                }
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

    private val RESTRICTED_EXTRA_HEADERS = setOf(
        "host", "content-length", "accept-encoding", "connection", "transfer-encoding"
    )

    data class StreamRequestHeaders(
        val targetUrl: String,
        val userAgent: String?,
        val referer: String?,
        val origin: String?,
        val extraHeaders: Map<String, String>
    ) {
        fun toRequestPropertyMap(cookieHeader: String? = null): Map<String, String> {
            val map = linkedMapOf<String, String>()
            if (!referer.isNullOrBlank()) map["Referer"] = referer
            if (!origin.isNullOrBlank()) map["Origin"] = origin
            extraHeaders.forEach { (k, v) ->
                val lower = k.lowercase()
                if (
                    k.isNotBlank() &&
                    v.isNotBlank() &&
                    lower !in RESTRICTED_EXTRA_HEADERS &&
                    lower != "user-agent" &&
                    lower != "cookie" &&
                    !(lower == "referer" && map.containsKey("Referer")) &&
                    !(lower == "origin" && map.containsKey("Origin"))
                ) {
                    map[k] = v
                }
            }
            if (!cookieHeader.isNullOrBlank()) {
                map["Cookie"] = cookieHeader
            }
            return map
        }
    }

    data class PlaybackPlanStep(
        val url: String,
        val useDirectHeaders: Boolean,
        val includeSubtitle: Boolean,
        val forceHlsMime: Boolean = false
    )

    /**
     * Builds an ordered recovery ladder for native ExoPlayer.
     * Native ExoPlayer has no browser CORS restriction and can send Referer/Origin/User-Agent
     * directly from the user's residential IP, bypassing datacenter 403/404 blocks on /proxy/video.
     * If a token is IP-pinned to WatchBuddy's server, the next step immediately flips to /proxy/video.
     * Later steps drop external subtitles so a 404 on /proxy/subtitle never kills video playback.
     */
    fun buildPlaybackPlan(
        baseVideoUrl: String,
        hasSubtitle: Boolean
    ): List<PlaybackPlanStep> {
        val extracted = extractStreamHeaders(baseVideoUrl)
        val isProxied = baseVideoUrl.contains("/proxy/video")
        if (!isProxied) {
            val steps = mutableListOf<PlaybackPlanStep>()
            val proxyUrl = Uri.parse("$BASE_URL/proxy/video").buildUpon()
                .appendQueryParameter("url", baseVideoUrl)
                .build()
                .toString()
            steps.add(PlaybackPlanStep(baseVideoUrl, useDirectHeaders = false, includeSubtitle = hasSubtitle))
            steps.add(PlaybackPlanStep(proxyUrl, useDirectHeaders = false, includeSubtitle = false))
            if (hasSubtitle) {
                steps.add(PlaybackPlanStep(baseVideoUrl, useDirectHeaders = false, includeSubtitle = false))
            }
            steps.add(PlaybackPlanStep(baseVideoUrl, useDirectHeaders = false, includeSubtitle = false, forceHlsMime = true))
            return steps
        }

        val directUrl = extracted.targetUrl
        val canTryDirectFirst = directUrl.startsWith("https://", ignoreCase = true) &&
            (looksLikeDirectMedia(directUrl) || isIpPinnedUrl(directUrl))

        val steps = mutableListOf<PlaybackPlanStep>()
        if (canTryDirectFirst) {
            // 1. Direct from user's device IP with full extracted headers (fastest, avoids datacenter 403/404)
            steps.add(PlaybackPlanStep(directUrl, useDirectHeaders = true, includeSubtitle = hasSubtitle))
            // 2. Fallback to WatchBuddy proxy (handles tokens IP-locked to WatchBuddy server)
            steps.add(PlaybackPlanStep(baseVideoUrl, useDirectHeaders = false, includeSubtitle = hasSubtitle))
            // 3. Direct without external subtitle (prevents /proxy/subtitle 404 from breaking video)
            steps.add(PlaybackPlanStep(directUrl, useDirectHeaders = true, includeSubtitle = false))
            // 4. Proxy without external subtitle
            steps.add(PlaybackPlanStep(baseVideoUrl, useDirectHeaders = false, includeSubtitle = false))
            // 5. Direct forced as HLS (handles disguised .txt / extensionless playlists)
            steps.add(PlaybackPlanStep(directUrl, useDirectHeaders = true, includeSubtitle = false, forceHlsMime = true))
        } else {
            // 1. Proxy first (e.g. plain http:// or unknown non-media URL)
            steps.add(PlaybackPlanStep(baseVideoUrl, useDirectHeaders = false, includeSubtitle = hasSubtitle))
            // 2. Direct with full headers
            steps.add(PlaybackPlanStep(directUrl, useDirectHeaders = true, includeSubtitle = hasSubtitle))
            // 3. Proxy without external subtitle
            steps.add(PlaybackPlanStep(baseVideoUrl, useDirectHeaders = false, includeSubtitle = false))
            // 4. Direct without external subtitle
            steps.add(PlaybackPlanStep(directUrl, useDirectHeaders = true, includeSubtitle = false))
            // 5. Direct forced as HLS
            steps.add(PlaybackPlanStep(directUrl, useDirectHeaders = true, includeSubtitle = false, forceHlsMime = true))
        }
        return steps.distinct()
    }

    /**
     * Extracts inner stream URL and forwarding headers from a WatchBuddy /proxy/video URL
     * so ExoPlayer can attach exact headers on both direct fallback and segment requests.
     */
    fun extractStreamHeaders(rawVideoUrl: String): StreamRequestHeaders {
        val trimmed = rawVideoUrl.trim()
        val parsed = runCatching { Uri.parse(trimmed) }.getOrNull()
        val isProxy = trimmed.contains("/proxy/video")
        if (parsed == null || !isProxy) {
            return StreamRequestHeaders(
                targetUrl = trimmed,
                userAgent = null,
                referer = null,
                origin = null,
                extraHeaders = emptyMap()
            )
        }

        val innerUrl = parsed.getQueryParameter("url")?.trim().takeUnless { it.isNullOrBlank() } ?: trimmed
        val ua = parsed.getQueryParameter("user_agent")?.trim().takeUnless { it.isNullOrBlank() }
        val referer = parsed.getQueryParameter("referer")?.trim().takeUnless { it.isNullOrBlank() }
        val origin = referer?.let { ref ->
            runCatching {
                val u = Uri.parse(ref)
                if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}" else null
            }.getOrNull()
        }
        val extraMap = linkedMapOf<String, String>()
        parsed.getQueryParameter("extra_headers")?.trim()?.takeIf { it.startsWith("{") }?.let { rawJson ->
            runCatching {
                val obj = org.json.JSONObject(rawJson)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k, "").trim()
                    if (v.isNotEmpty()) extraMap[k] = v
                }
            }
        }
        val effectiveOrigin = extraMap.entries.firstOrNull { it.key.equals("Origin", ignoreCase = true) }?.value ?: origin
        return StreamRequestHeaders(
            targetUrl = innerUrl,
            userAgent = ua,
            referer = referer,
            origin = effectiveOrigin,
            extraHeaders = extraMap
        )
    }

    /**
     * Normalizes protocol-relative URLs (//example.com/...) and relative paths against baseUrl.
     */
    fun normalizeAssetUrl(raw: String?, baseUrl: String = BASE_URL): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "null") return null
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "${baseUrl.trimEnd('/')}$trimmed"
            else -> trimmed
        }
    }
}

