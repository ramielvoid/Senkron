package com.example.data

import java.util.Locale

/**
 * Marks webpage URLs that should be opened directly inside the room's embedded
 * [com.example.ui.player.WebVideoSyncPlayer] rather than ExoPlayer or a stream proxy.
 * Uses a URL fragment so Firestore security rules (`YOUTUBE` | `DIRECT`) remain unchanged.
 */
object WebEmbedHelper {
    const val WEB_PLAYER_FRAGMENT = "senkron_web=1"

    fun wrapWebPlayerUrl(rawUrl: String): String {
        val clean = rawUrl.trim()
        if (clean.isEmpty()) return ""
        val normalized = if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            clean
        } else {
            "https://$clean"
        }
        if (isWebPlayerUrl(normalized)) return normalized
        val withoutFragment = normalized.substringBefore("#")
        return "$withoutFragment#$WEB_PLAYER_FRAGMENT"
    }

    fun isWebPlayerUrl(rawUrl: String?): Boolean {
        val value = rawUrl?.trim()?.lowercase(Locale.ROOT) ?: return false
        val fragmentIndex = value.indexOf('#')
        if (fragmentIndex < 0) return false
        val fragment = value.substring(fragmentIndex + 1)
        return fragment.split('&').any { it == WEB_PLAYER_FRAGMENT }
    }

    fun unwrapWebPlayerUrl(rawUrl: String): String {
        val clean = rawUrl.trim()
        val fragmentIndex = clean.indexOf('#')
        if (fragmentIndex < 0) return clean
        val base = clean.substring(0, fragmentIndex)
        val remaining = clean.substring(fragmentIndex + 1)
            .split('&')
            .filter { !it.equals(WEB_PLAYER_FRAGMENT, ignoreCase = true) && it.isNotBlank() }
        return if (remaining.isEmpty()) base else "$base#${remaining.joinToString("&")}"
    }
}
