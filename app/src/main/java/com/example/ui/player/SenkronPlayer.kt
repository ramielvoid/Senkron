package com.example.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.data.Room
import com.example.data.VideoSourceType
import com.example.data.WebEmbedHelper

/**
 * Single entry point for all media playback in Senkron.
 *
 * Stage 3 (intermediate): dispatches to the specialized players based on the room's
 * source type. Each specialized player keeps its own ExoPlayer for now; inlining
 * into one ExoPlayer happens in later stages. Old player files stay until Stage 6.
 */
@Composable
fun SenkronPlayer(
    room: Room,
    canControl: Boolean = true,
    isFullscreen: Boolean = false,
    subtitlesEnabled: Boolean = false,
    fullscreenLocked: Boolean = false,
    trailerMode: Boolean = false,
    persistProgress: Boolean = true,
    onToggleSubtitles: () -> Unit = {},
    onToggleFullscreen: () -> Unit = {},
    onTogglePlayPause: (positionMs: Long) -> Unit = {},
    onSeekTo: (positionMs: Long) -> Unit = {},
    onProgress: (positionMs: Long, durationMs: Long) -> Unit = { _, _ -> },
    onOpenSources: (() -> Unit)? = null,
    onPlaybackFailed: (() -> Unit)? = null,
    onControlsVisibilityChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    when {
        room.sourceTypeEnum == VideoSourceType.YOUTUBE -> {
            YouTubeDashPlayer(
                room = room,
                canControl = canControl,
                isFullscreen = isFullscreen,
                subtitlesEnabled = subtitlesEnabled,
                trailerMode = trailerMode,
                fullscreenLocked = fullscreenLocked,
                onToggleSubtitles = onToggleSubtitles,
                onToggleFullscreen = onToggleFullscreen,
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onProgress = onProgress,
                persistProgress = persistProgress,
                onControlsVisibilityChanged = onControlsVisibilityChanged,
                modifier = modifier
            )
        }
        WebEmbedHelper.isWebPlayerUrl(room.mediaUrl) -> {
            WebVideoSyncPlayer(
                room = room,
                isFullscreen = isFullscreen,
                fullscreenLocked = fullscreenLocked,
                onToggleFullscreen = onToggleFullscreen,
                modifier = modifier
            )
        }
        else -> {
            DirectVideoPlayer(
                room = room,
                canControl = canControl,
                isFullscreen = isFullscreen,
                subtitlesEnabled = subtitlesEnabled,
                fullscreenLocked = fullscreenLocked,
                onToggleSubtitles = onToggleSubtitles,
                onToggleFullscreen = onToggleFullscreen,
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onProgress = onProgress,
                onOpenSources = onOpenSources,
                onPlaybackFailed = onPlaybackFailed,
                onControlsVisibilityChanged = onControlsVisibilityChanged,
                modifier = modifier
            )
        }
    }
}
