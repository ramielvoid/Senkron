package com.example.ui.player

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionOff
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.MediaUrlParser
import com.example.data.Room
import com.example.ui.components.SenkronSeekBar
import com.example.ui.player.PipController
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralOnPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianOverlay
import com.example.ui.theme.TealSync
import com.example.youtube.YouTubeClient
import com.example.youtube.YouTubePlayback
import com.example.youtube.YouTubeSubtitleCandidate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs

/**
 * Single-ExoPlayer YouTube player. Plays a NewPipeExtractor DASH manifest (or a muxed
 * progressive fallback) and keeps the same room sync contract as DirectVideoPlayer.
 */
@OptIn(UnstableApi::class)
@Composable
fun YouTubeDashPlayer(
    room: Room,
    canControl: Boolean,
    isFullscreen: Boolean,
    subtitlesEnabled: Boolean,
    trailerMode: Boolean = false,
    fullscreenLocked: Boolean = false,
    onToggleSubtitles: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: (positionMs: Long) -> Unit,
    onSeekTo: (positionMs: Long) -> Unit,
    onProgress: (positionMs: Long, durationMs: Long) -> Unit,
    persistProgress: Boolean = true,
    onControlsVisibilityChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val playerScope = rememberCoroutineScope()
    val latestRoom by rememberUpdatedState(room)

    val incomingVideoId = room.youtubeId?.takeIf { MediaUrlParser.isSafeYouTubeId(it) }
        ?: MediaUrlParser.extractYouTubeId(room.mediaUrl)
        ?: ""
    var lastValidVideoId by remember { mutableStateOf(incomingVideoId) }
    LaunchedEffect(incomingVideoId) {
        if (incomingVideoId.isNotEmpty()) lastValidVideoId = incomingVideoId
    }
    val safeVideoId = incomingVideoId.ifEmpty { lastValidVideoId }

    var isPreparing by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var isMuted by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var showMorePanel by remember { mutableStateOf(false) }
    var localPosMs by remember { mutableLongStateOf(0L) }
    var localDurMs by remember { mutableLongStateOf(0L) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    var seekLockUntilMs by remember { mutableLongStateOf(0L) }
    var lastLoadedVideoId by remember { mutableStateOf("") }
    var lastValidPosMs by remember { mutableLongStateOf(0L) }
    var loadRequest by remember { mutableIntStateOf(0) }
    var forceRefresh by remember { mutableStateOf(false) }
    var silentRetryUsed by remember { mutableStateOf(false) }
    var autoRetryCount by remember { mutableIntStateOf(0) }
    var isVideoEnded by remember { mutableStateOf(false) }
    var currentPlayback by remember { mutableStateOf<YouTubePlayback?>(null) }
    var currentHeight by remember { mutableIntStateOf(0) }
    var doubleTapSide by remember { mutableStateOf<DoubleTapSeekSide?>(null) }
    var doubleTapKey by remember { mutableIntStateOf(0) }
    var playbackExpiredFlag by remember { mutableStateOf(false) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var lastSyncMediaKey by remember { mutableStateOf("") }
    var pendingLocalSeekMs by remember { mutableLongStateOf(-1L) }
    var pendingLocalSeekUntilMs by remember { mutableLongStateOf(0L) }
    val inPip by PipController.inPip
    val progressKey = remember(room.mediaUrl, room.youtubeId, room.mediaTitle, room.sourceType) {
        PlaybackProgressStore.keyFor(room)
    }

    fun requestReload(force: Boolean) {
        forceRefresh = force
        loadRequest += 1
    }

    val exoPlayer = remember(context) {
        // Buffer aggressively ahead (seek target + ~90s) but start playback after ~1s of media.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 8_000,
                /* maxBufferMs = */ 30_000,
                /* bufferForPlaybackMs = */ 500,
                /* bufferForPlaybackAfterRebufferMs = */ 1_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .build()
            .apply {
                playWhenReady = false
                setSeekParameters(SeekParameters.EXACT)
                trackSelectionParameters = androidx.media3.common.TrackSelectionParameters.Builder()
                    .setForceHighestSupportedBitrate(true)
                    .setMaxVideoSize(1080, 1920)
                    .build()
            }
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                when (playbackState) {
                    Player.STATE_READY -> {
                        playbackError = null
                        autoRetryCount = 0
                        silentRetryUsed = false
                        isVideoEnded = false
                        lastValidPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                        val d = exoPlayer.duration.coerceAtLeast(0L)
                        if (d > 0L) localDurMs = d
                    }
                    Player.STATE_ENDED -> {
                        isVideoEnded = true
                        playbackError = null
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                if (isVideoEnded || lastLoadedVideoId.isBlank()) return
                val savedPos = exoPlayer.currentPosition.coerceAtLeast(lastValidPosMs)
                lastValidPosMs = savedPos.coerceAtLeast(0L)
                if (autoRetryCount < MAX_AUTO_RETRIES) {
                    autoRetryCount += 1
                    playerScope.launch {
                        kotlinx.coroutines.delay(2000L)
                        com.example.youtube.YouTubeClient.prewarm(context)
                        requestReload(true)
                    }
                } else {
                    playbackError = "Video şu an açılamıyor, tekrar dene"
                }
            }
        }
        exoPlayer.addListener(listener)

        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                if (!context.isInPipWindow()) {
                    exoPlayer.pause()
                }
            } else if (event == Lifecycle.Event.ON_RESUME && latestRoom.playing && !isVideoEnded) {
                val target = latestRoom.estimatedPositionMs()
                val keepLocalResume = target <= 0L && exoPlayer.currentPosition > 2000L
                if (!keepLocalResume && abs(exoPlayer.currentPosition - target) > 2000L) {
                    exoPlayer.seekTo(target)
                }
                exoPlayer.playWhenReady = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        PipController.pauseActivePlayback = {
            exoPlayer.playWhenReady = false
            exoPlayer.pause()
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.removeListener(listener)
            if (PipController.pauseActivePlayback != null) PipController.pauseActivePlayback = null
            exoPlayer.release()
        }
    }

    // Resolve the best streams for the current video and attach a single DASH/muxed media source.
    LaunchedEffect(safeVideoId, loadRequest) {
        if (safeVideoId.isBlank()) return@LaunchedEffect
        val isNewVideo = safeVideoId != lastLoadedVideoId
        if (isNewVideo) {
            lastLoadedVideoId = safeVideoId
            lastValidPosMs = 0L
            autoRetryCount = 0
            silentRetryUsed = false
            isVideoEnded = false
            playbackExpiredFlag = false
            playbackError = null
            currentPlayback = null
            currentHeight = 0
            localPosMs = 0L
            localDurMs = 0L
            sliderPosition = 0f
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }
        val force = forceRefresh
        forceRefresh = false
        isPreparing = true
        isBuffering = true
        playbackError = null

        val resumePos = if (isNewVideo) {
            if (persistProgress) PlaybackProgressStore.resumePositionMs(context, room, progressKey) else 0L
        } else {
            lastValidPosMs.coerceAtLeast(localPosMs).coerceAtLeast(0L)
        }
        lastValidPosMs = resumePos

        val result = YouTubeClient.resolve(
            videoId = safeVideoId,
            context = context,
            forceRefresh = force
        )
        if (safeVideoId != lastLoadedVideoId) return@LaunchedEffect
        suspend fun handleLoadFailure(err: Throwable) {
            if (err is CancellationException) throw err
            if (autoRetryCount < MAX_AUTO_RETRIES) {
                autoRetryCount += 1
                kotlinx.coroutines.delay(2000L)
                com.example.youtube.YouTubeClient.prewarm(context)
                requestReload(true)
            } else {
                isPreparing = false
                isBuffering = false
                android.util.Log.e("YouTubeDash", "load failed video=$safeVideoId", err)
                playbackError = "Video şu an açılamıyor, tekrar dene"
            }
        }
        result.onSuccess { playback ->
            android.util.Log.d(
                "YouTubeDash",
                "loaded video=$safeVideoId height=${playback.height} directUrl=${!playback.fallbackUrl.isNullOrBlank()} audioUrl=${!playback.audioUrl.isNullOrBlank()}"
            )
            try {
                currentPlayback = playback
                currentHeight = playback.height
                isPreparing = false
                playbackExpiredFlag = false
                playbackError = null
                val source = buildYouTubeMediaSource(context, playback)
                exoPlayer.setMediaSource(source, resumePos)
                exoPlayer.prepare()
                exoPlayer.setPlaybackSpeed(latestRoom.playbackRate.toFloat().coerceIn(0.25f, 4f))
                exoPlayer.playWhenReady = latestRoom.playing
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                currentPlayback = null
                currentHeight = 0
                handleLoadFailure(err)
            }
        }.onFailure { err ->
            handleLoadFailure(err)
        }
    }

    // Watchdog: if the first frame has not arrived within 10s, retry once with a fresh resolve.
    // Only retry after the resolve has actually finished (currentPlayback != null) so an
    // in-flight resolve is never cancelled and restarted.
    LaunchedEffect(loadRequest, safeVideoId) {
        kotlinx.coroutines.delay(10000L)
        if (!isPreparing && isBuffering && playbackError == null && currentPlayback != null) {
            if (!silentRetryUsed) {
                silentRetryUsed = true
                android.util.Log.w("YouTubeDash", "watchdog timeout video=$safeVideoId, retrying")
                requestReload(true)
            }
        }
    }

    // When links are about to expire mid-playback, silently refresh before the next failure.
    LaunchedEffect(exoPlayer, currentPlayback, isVideoEnded) {
        while (true) {
            delay(1500L)
            val playback = currentPlayback ?: continue
            if (isPreparing || isVideoEnded || playbackError != null) continue
            if (!playbackExpiredFlag && playback.isExpired(System.currentTimeMillis() + EXPIRY_SAFETY_MS)) {
                playbackExpiredFlag = true
                lastValidPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                requestReload(true)
            }
        }
    }

    // Sync play/pause/seek/speed from the room document.
    LaunchedEffect(room.syncNonce, room.playing, room.positionMs, room.playbackRate, room.updatedAt) {
        if (room.mediaUrl.isBlank()) return@LaunchedEffect
        if (isVideoEnded && !room.playing) return@LaunchedEffect
        exoPlayer.setPlaybackSpeed(room.playbackRate.toFloat().coerceIn(0.25f, 4f))
        val targetPos = room.estimatedPositionMs()
        val mediaChanged = progressKey != lastSyncMediaKey
        lastSyncMediaKey = progressKey
        val drift = abs(exoPlayer.currentPosition - targetPos)
        val keepLocalResume = !mediaChanged && targetPos <= 0L && exoPlayer.currentPosition > 2000L
        val nowMs = System.currentTimeMillis()
        // Firestore echoes our own seek back; avoid seeking a second time to the estimated position
        // while the first seek is still fetching its target segment.
        val localSeekEcho = pendingLocalSeekMs >= 0L && nowMs <= pendingLocalSeekUntilMs &&
            abs(targetPos - pendingLocalSeekMs) <= 4000L
        if (localSeekEcho) {
            pendingLocalSeekMs = -1L
            pendingLocalSeekUntilMs = 0L
            lastValidPosMs = targetPos
        } else if (drift > 1800L && !keepLocalResume) {
            if (targetPos > exoPlayer.bufferedPosition || exoPlayer.playbackState != Player.STATE_READY) {
                isBuffering = true
            }
            exoPlayer.seekTo(targetPos)
            lastValidPosMs = targetPos
            if (targetPos < localDurMs - 1500L) {
                isVideoEnded = false
            }
        }
        exoPlayer.playWhenReady = room.playing
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    var selectedSubtitleLanguage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentPlayback) {
        selectedSubtitleLanguage = currentPlayback?.subtitleLanguage
    }

    // Subtitle toggle drives the Media3 text track selection.
    LaunchedEffect(exoPlayer, subtitlesEnabled, currentPlayback?.subtitleCandidates, selectedSubtitleLanguage) {
        val hasSubtitle = !currentPlayback?.subtitleCandidates.isNullOrEmpty() || currentPlayback?.subtitlePath != null
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !(subtitlesEnabled && hasSubtitle))
        if (subtitlesEnabled && hasSubtitle) {
            val lang = selectedSubtitleLanguage ?: currentPlayback?.subtitleLanguage ?: "tr"
            builder.setPreferredTextLanguages(lang, "tr", "en")
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    // Periodic progress reporting, same cadence as DirectVideoPlayer.
    LaunchedEffect(exoPlayer, progressKey) {
        var lastSavedPos = -1L
        while (true) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            if (dur > 0L) localDurMs = dur
            val effectiveDur = if (dur > 0L) dur else latestRoom.durationMs
            if (!isDraggingSlider && System.currentTimeMillis() >= seekLockUntilMs) {
                localPosMs = pos
                if (pos > 0L) lastValidPosMs = pos
                if (effectiveDur > 0L) {
                    sliderPosition = (pos.toFloat() / effectiveDur.toFloat()).coerceIn(0f, 1f)
                }
            }
            if (persistProgress && pos > 0L && progressKey.isNotBlank() && abs(pos - lastSavedPos) >= 1000L) {
                lastSavedPos = pos
                PlaybackProgressStore.savePosition(context, progressKey, pos, effectiveDur)
            }
            onProgress(pos, effectiveDur)
            delay(500L)
        }
    }

    LaunchedEffect(controlsVisible, room.playing, isDraggingSlider) {
        if (controlsVisible && room.playing && !isDraggingSlider) {
            delay(3600L)
            controlsVisible = false
        }
    }
    LaunchedEffect(controlsVisible) { onControlsVisibilityChanged(controlsVisible) }

    fun seekToPosition(targetMs: Long) {
        val target = targetMs.coerceAtLeast(0L)
        localPosMs = target
        lastValidPosMs = target
        val dur = if (localDurMs > 0L) localDurMs else room.durationMs
        if (dur > 0L) {
            sliderPosition = (target.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        }
        seekLockUntilMs = System.currentTimeMillis() + 1200L
        pendingLocalSeekMs = target
        pendingLocalSeekUntilMs = System.currentTimeMillis() + 5000L
        if (target > exoPlayer.bufferedPosition || exoPlayer.playbackState != Player.STATE_READY) {
            isBuffering = true
        }
        exoPlayer.seekTo(target)
        onSeekTo(target)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        YouTubeExoPlayerHost(
            exoPlayer = exoPlayer,
            isFullscreen = isFullscreen,
            controlsVisible = controlsVisible,
            resizeMode = resizeMode,
            modifier = Modifier.fillMaxSize()
        )

        if (!inPip) {
        PlayerTouchShield(
            canControl = canControl,
            onSingleTap = { controlsVisible = !controlsVisible },
            onDoubleTapSeek = { deltaMs, side ->
                val effectiveDurMs = if (localDurMs > 0L) localDurMs else room.durationMs
                val rawTarget = (localPosMs + deltaMs).coerceAtLeast(0L)
                val target = if (effectiveDurMs > 0L) rawTarget.coerceAtMost(effectiveDurMs) else rawTarget
                seekToPosition(target)
                doubleTapSide = side
                doubleTapKey += 1
            },
            onDoubleTapCenter = { onTogglePlayPause(localPosMs) }
        )
        }

        if ((isBuffering || isPreparing) && playbackError == null) {
            CircularProgressIndicator(
                color = TealSync,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(40.dp)
            )
        }

        if (!inPip) playbackError?.let { errorMsg ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianOverlay)
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = errorMsg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(modifier = Modifier.size(10.dp))
                    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        Surface(
                            color = CoralPrimary,
                            shape = RoundedCornerShape(percent = 50),
                            modifier = Modifier
                                .clip(RoundedCornerShape(percent = 50))
                                .clickable {
                                    playbackError = null
                                    autoRetryCount = 0
                                    silentRetryUsed = false
                                    isVideoEnded = false
                                    isBuffering = true
                                    isPreparing = true
                                    requestReload(true)
                                }
                                .testTag("player_retry_button")
                        ) {
                            Text(
                                text = stringResource(R.string.action_retry),
                                style = MaterialTheme.typography.labelLarge,
                                color = CoralOnPrimary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(percent = 50),
                            modifier = Modifier
                                .clip(RoundedCornerShape(percent = 50))
                                .clickable {
                                    runCatching {
                                        val intent = Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://www.youtube.com/watch?v=$safeVideoId")
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        context.startActivity(intent)
                                    }
                                }
                                .testTag("player_open_youtube_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.action_open_youtube),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && playbackError == null && !inPip,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xAA0B0E14),
                                Color(0x330B0E14),
                                Color(0xCC0B0E14)
                            )
                        )
                    )
            ) {
                if (!isFullscreen && !trailerMode) {
                    val heightLabel = if (currentHeight > 0) "$currentHeight" else "1080"
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(percent = 50),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(TealSync)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "YOUTUBE • ${heightLabel}p",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                PlayPauseButton(
                    isPlaying = room.playing,
                    canControl = canControl,
                    onClick = { onTogglePlayPause(localPosMs) },
                    modifier = Modifier.align(Alignment.Center).testTag("player_play_pause_button"),
                    size = 58.dp,
                    iconSize = 34.dp
                )

                if (isDraggingSlider) {
                    val dragDurMs = if (localDurMs > 0L) localDurMs else room.durationMs
                    val dragPosMs = scrubFraction?.let { (it * dragDurMs).toLong() } ?: localPosMs
                    SeekTimeIndicator(
                        text = MediaUrlParser.formatDuration(dragPosMs),
                        modifier = Modifier.align(Alignment.Center).offset(y = (-24).dp)
                    )
                }

                val effectiveDurMs = if (localDurMs > 0L) localDurMs else room.durationMs

                YouTubeBottomControlBar(
                    sliderPosition = sliderPosition,
                    localPosMs = localPosMs,
                    effectiveDurMs = effectiveDurMs,
                    canControl = canControl,
                    subtitlesEnabled = subtitlesEnabled,
                    isMuted = isMuted,
                    isFullscreen = isFullscreen,
                    resizeMode = resizeMode,
                    trailerMode = trailerMode,
                    fullscreenLocked = fullscreenLocked,
                    onCycleResize = {
                        resizeMode = nextResizeMode(resizeMode)
                        controlsVisible = true
                    },
                    onDraggingChanged = { dragging ->
                        if (isDraggingSlider != dragging) {
                            isDraggingSlider = dragging
                        }
                        if (dragging) controlsVisible = true
                        if (!dragging) scrubFraction = null
                    },
                    onScrubFractionChanged = { fraction -> scrubFraction = fraction },
                    onSeekCommitted = { fraction ->
                        if (canControl && effectiveDurMs > 0L) {
                            val target = (fraction * effectiveDurMs).toLong().coerceIn(0L, effectiveDurMs)
                            seekToPosition(target)
                        }
                    },
                    onMoreClick = { showMorePanel = true; controlsVisible = true },
                    onToggleSubtitles = {
                        onToggleSubtitles()
                        controlsVisible = true
                    },
                    onResync = {
                        val target = room.estimatedPositionMs()
                        if (target > exoPlayer.bufferedPosition || exoPlayer.playbackState != Player.STATE_READY) {
                            isBuffering = true
                        }
                        exoPlayer.seekTo(target)
                        lastValidPosMs = target
                    },
                    onToggleMute = { isMuted = !isMuted },
                    onToggleFullscreen = onToggleFullscreen,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, bottom = 0.dp)
                )
            }
        }

        if (!inPip) {
            DoubleTapSeekFeedbackOverlay(
                side = doubleTapSide,
                triggerKey = doubleTapKey,
                onDismiss = { doubleTapSide = null }
            )
        }

        if (showMorePanel && controlsVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { showMorePanel = false }
            ) {
                Surface(
                    color = Color(0xE60D1017),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .width(220.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ClosedCaption, contentDescription = null, tint = if (subtitlesEnabled) TealSync else Color.White, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Altyazı", color = Color.White, modifier = Modifier.weight(1f))
                            val hasSub = !currentPlayback?.subtitleCandidates.isNullOrEmpty() || currentPlayback?.subtitlePath != null
                            Text(
                                text = if (!hasSub) "Yok" else if (subtitlesEnabled) "Açık" else "Kapalı",
                                color = if (hasSub) TealSync else Color.Gray,
                                modifier = if (hasSub) Modifier.clickable { onToggleSubtitles() } else Modifier
                            )
                        }
                        val candidates = currentPlayback?.subtitleCandidates.orEmpty()
                        if (candidates.size > 1) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                candidates.forEach { c ->
                                    Text(
                                        text = c.label,
                                        color = if (c.languageCode == selectedSubtitleLanguage) TealSync else Color.White,
                                        modifier = Modifier.clickable {
                                            selectedSubtitleLanguage = c.languageCode
                                            if (!subtitlesEnabled) onToggleSubtitles()
                                        }
                                    )
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (isMuted) "Ses aç" else "Sessize al", color = Color.White, modifier = Modifier.weight(1f))
                            IconButton(onClick = { isMuted = !isMuted }) {
                                Icon(if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, contentDescription = null, tint = Color.White)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.FitScreen, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Ekran modu", color = Color.White, modifier = Modifier.weight(1f))
                            IconButton(onClick = { resizeMode = nextResizeMode(resizeMode); controlsVisible = true }) {
                                Icon(
                                    imageVector = when (resizeMode) {
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> Icons.Rounded.CropFree
                                        AspectRatioFrameLayout.RESIZE_MODE_FILL -> Icons.Rounded.AspectRatio
                                        else -> Icons.Rounded.FitScreen
                                    },
                                    contentDescription = null,
                                    tint = if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIT) Color.White else TealSync
                                )
                            }
                        }
                        Text(
                            text = "Kapat",
                            color = TealSync,
                            modifier = Modifier.clickable { showMorePanel = false }
                        )
                    }
                }
            }
        }
    }
}

private const val MAX_AUTO_RETRIES = 3
private const val EXPIRY_SAFETY_MS = 60_000L

@OptIn(UnstableApi::class)
private fun buildYouTubeMediaSource(context: android.content.Context, playback: YouTubePlayback): MediaSource {
    val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(playback.userAgent)
        .setConnectTimeoutMs(15000)
        .setReadTimeoutMs(20000)
        .apply {
            setDefaultRequestProperties(playback.mediaHeaders.filterKeys { it.isNotBlank() })
        }
    val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
    val extractors = DefaultExtractorsFactory()

    fun subtitleConfigs(builder: MediaItem.Builder) {
        val candidates = playback.subtitleCandidates.ifEmpty {
            playback.subtitlePath?.let { p ->
                listOf(YouTubeSubtitleCandidate(playback.subtitleLanguage ?: "tr", playback.subtitleLabel ?: "Türkçe", p))
            } ?: emptyList()
        }
        if (candidates.isEmpty()) return
        val configs = candidates.map { c ->
            MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(File(c.path)))
                .setMimeType(c.mimeType)
                .setLanguage(c.languageCode)
                .setLabel(c.label)
                .build()
        }
        builder.setSubtitleConfigurations(configs)
    }

    // DASH manifest generated by NewPipe-style creator: seekable, throttling-resistant.
    val videoManifestXml = playback.videoManifestXml
    if (!videoManifestXml.isNullOrBlank()) {
        val baseUri = Uri.parse(playback.fallbackUrl ?: "https://www.youtube.com")
        val videoManifest = androidx.media3.exoplayer.dash.manifest.DashManifestParser()
            .parse(baseUri, java.io.ByteArrayInputStream(videoManifestXml.toByteArray()))
        val videoBuilder = MediaItem.Builder().setUri(baseUri)
        subtitleConfigs(videoBuilder)
        val videoItem = videoBuilder.build()
        val videoSource = androidx.media3.exoplayer.dash.DashMediaSource.Factory(dataSourceFactory)
            .setLoadErrorHandlingPolicy(androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy())
            .createMediaSource(videoManifest, videoItem)
        val audioManifestXml = playback.audioManifestXml
        if (!audioManifestXml.isNullOrBlank() && !playback.audioUrl.isNullOrBlank()) {
            val audioUri = Uri.parse(playback.audioUrl!!)
            val audioManifest = androidx.media3.exoplayer.dash.manifest.DashManifestParser()
                .parse(audioUri, java.io.ByteArrayInputStream(audioManifestXml.toByteArray()))
            val audioItem = MediaItem.Builder().setUri(audioUri).setMimeType(MimeTypes.AUDIO_MP4).build()
            val audioSource = androidx.media3.exoplayer.dash.DashMediaSource.Factory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy())
                .createMediaSource(audioManifest, audioItem)
            return MergingMediaSource(true, true, videoSource, audioSource)
        }
        return videoSource
    }

    val isHls = playback.fallbackMime?.contains("mpegURL", ignoreCase = true) == true ||
        (playback.fallbackUrl?.contains(".m3u8", ignoreCase = true) == true)
    if (isHls) {
        val url = playback.fallbackUrl ?: throw IllegalStateException("Video şu an açılamıyor, tekrar dene")
        val builder = MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8)
        subtitleConfigs(builder)
        return androidx.media3.exoplayer.hls.HlsMediaSource.Factory(dataSourceFactory).createMediaSource(builder.build())
    }

    val videoUrl = playback.fallbackUrl ?: throw IllegalStateException("Video şu an açılamıyor, tekrar dene")
    if (!playback.audioUrl.isNullOrBlank()) {
        val audioUrl = playback.audioUrl!!
        val audioItem = MediaItem.Builder().setUri(audioUrl).setMimeType(MimeTypes.AUDIO_MP4).build()
        val videoBuilder = MediaItem.Builder().setUri(videoUrl).setMimeType(playback.fallbackMime ?: "video/mp4")
        subtitleConfigs(videoBuilder)
        val videoItem = videoBuilder.build()
        val audioSource = ProgressiveMediaSource.Factory(dataSourceFactory, extractors).createMediaSource(audioItem)
        val videoSource = ProgressiveMediaSource.Factory(dataSourceFactory, extractors).createMediaSource(videoItem)
        return MergingMediaSource(true, true, videoSource, audioSource)
    }

    val builder = MediaItem.Builder().setUri(videoUrl).setMimeType(playback.fallbackMime ?: "video/mp4")
    subtitleConfigs(builder)
    return ProgressiveMediaSource.Factory(dataSourceFactory, extractors).createMediaSource(builder.build())
}
@OptIn(UnstableApi::class)
@Composable
private fun YouTubeExoPlayerHost(
    exoPlayer: ExoPlayer,
    isFullscreen: Boolean,
    controlsVisible: Boolean,
    resizeMode: Int,
    modifier: Modifier = Modifier
) {
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    LaunchedEffect(playerViewRef, isFullscreen, controlsVisible) {
        playerViewRef?.subtitleView?.apply {
            setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, if (isFullscreen) 18f else 13f)
            setBottomPaddingFraction(if (controlsVisible) 0.22f else 0.06f)
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                player = exoPlayer
                subtitleView?.apply {
                    setStyle(
                        CaptionStyleCompat(
                            AndroidColor.WHITE,
                            AndroidColor.argb(175, 11, 14, 20),
                            AndroidColor.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                            AndroidColor.BLACK,
                            null
                        )
                    )
                    setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, if (isFullscreen) 18f else 13f)
                    setBottomPaddingFraction(if (controlsVisible) 0.22f else 0.06f)
                }
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                playerViewRef = this
            }
        },
        update = { view ->
            if (view.player != exoPlayer) {
                view.player = exoPlayer
            }
            if (view.resizeMode != resizeMode) {
                view.resizeMode = resizeMode
            }
        },
        onRelease = { view ->
            if (playerViewRef === view) {
                playerViewRef = null
            }
        },
        modifier = modifier
    )
}

@Composable
private fun YouTubeBottomControlBar(
    sliderPosition: Float,
    localPosMs: Long,
    effectiveDurMs: Long,
    canControl: Boolean,
    subtitlesEnabled: Boolean,
    isMuted: Boolean,
    isFullscreen: Boolean,
    trailerMode: Boolean = false,
    fullscreenLocked: Boolean = false,
    resizeMode: Int,
    onCycleResize: () -> Unit,
    onDraggingChanged: (Boolean) -> Unit,
    onScrubFractionChanged: (Float?) -> Unit = {},
    onSeekCommitted: (Float) -> Unit,
    onToggleSubtitles: () -> Unit,
    onMoreClick: () -> Unit,
    onResync: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    val displayPos = scrubFraction?.let { (it * effectiveDurMs).toLong() } ?: localPosMs

    Column(modifier = modifier) {
        SenkronSeekBar(
            value = sliderPosition,
            enabled = canControl && effectiveDurMs > 0L,
            activeColor = if (canControl) CoralPrimary else TealSync.copy(alpha = 0.72f),
            onScrubChanged = { fraction ->
                val wasDragging = scrubFraction != null
                val nowDragging = fraction != null
                scrubFraction = fraction
                onScrubFractionChanged(fraction)
                if (wasDragging != nowDragging) {
                    onDraggingChanged(nowDragging)
                }
            },
            onSeekCommitted = onSeekCommitted,
            modifier = Modifier.testTag("player_seek_slider")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${MediaUrlParser.formatDuration(displayPos)} / ${MediaUrlParser.formatDuration(effectiveDurMs)}",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = Color.White
            )

            Spacer(modifier = Modifier.weight(1f))

            if (!trailerMode) {
            IconButton(
                onClick = onResync,
                modifier = Modifier.testTag("player_resync_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = stringResource(R.string.action_resync),
                    tint = TealSync,
                    modifier = Modifier.size(20.dp)
                )
            }

            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.testTag("player_more_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Daha fazla",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            }

            IconButton(
                onClick = { if (!fullscreenLocked && !trailerMode) onToggleFullscreen() },
                enabled = !trailerMode && !fullscreenLocked,
                modifier = Modifier
                    .testTag("player_fullscreen_button")
                    .alpha(if (trailerMode) 0f else if (fullscreenLocked) 0.4f else 1f)
            ) {
                Icon(
                    imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = stringResource(R.string.cd_fullscreen),
                    tint = Color.White.copy(alpha = if (fullscreenLocked) 0.4f else 1f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

private fun findHttpStatusException(error: Throwable?): HttpDataSource.InvalidResponseCodeException? {
    var cursor = error
    var depth = 0
    while (cursor != null && depth < 6) {
        if (cursor is HttpDataSource.InvalidResponseCodeException) return cursor
        cursor = cursor.cause
        depth++
    }
    return null
}
