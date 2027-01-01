package com.example.ui.player

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.BorderStroke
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
import android.graphics.Color as AndroidColor
import android.util.TypedValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionOff
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.AspectRatio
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.MediaUrlParser
import com.example.data.Room
import com.example.data.WatchBuddyClient
import com.example.data.WatchBuddyCookieJar
import com.example.data.WatchBuddyProvider
import com.example.data.WatchBuddyStreamResolver
import java.net.URLDecoder
import com.example.ui.components.SenkronSeekBar
import com.example.ui.player.PipController
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianOverlay
import com.example.ui.theme.TealSync
import kotlinx.coroutines.delay
import kotlin.math.abs

@OptIn(UnstableApi::class)
@Composable
fun DirectVideoPlayer(
    room: Room,
    canControl: Boolean,
    isFullscreen: Boolean,
    subtitlesEnabled: Boolean,
    fullscreenLocked: Boolean = false,
    onToggleSubtitles: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: (positionMs: Long) -> Unit,
    onSeekTo: (positionMs: Long) -> Unit,
    onProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onOpenSources: (() -> Unit)? = null,
    onPlaybackFailed: (() -> Unit)? = null,
    onControlsVisibilityChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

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
    var lastLoadedUrl by remember { mutableStateOf("") }
    var lastValidPosMs by remember { mutableLongStateOf(0L) }
    var retryCount by remember { mutableIntStateOf(0) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    var isVideoEnded by remember { mutableStateOf(false) }
    var doubleTapSide by remember { mutableStateOf<DoubleTapSeekSide?>(null) }
    var doubleTapKey by remember { mutableIntStateOf(0) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var lastSyncMediaKey by remember { mutableStateOf("") }
    val inPip by PipController.inPip
    val progressKey = remember(room.mediaUrl, room.mediaTitle, room.sourceType) {
        PlaybackProgressStore.keyFor(room)
    }

    val latestRoom by rememberUpdatedState(room)
    val isLiveStream = room.isLive

    var lastErrorCode by remember { mutableStateOf<Int?>(null) }

    val exoPlayer = remember(context) {
        val defaultUa = WatchBuddyProvider.getClient(context).webBridge?.cachedUserAgent
            ?.takeIf { it.isNotBlank() } ?: WatchBuddyClient.ANDROID_CHROME_UA
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(25_000)
            .setUserAgent(defaultUa)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .apply {
                playWhenReady = false
                setSeekParameters(SeekParameters.EXACT)
            }
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                when (playbackState) {
                    Player.STATE_READY -> {
                        playbackError = null
                        lastErrorCode = null
                        retryCount = 0
                        isVideoEnded = false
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
                if (isVideoEnded || lastLoadedUrl.isBlank()) return
                val httpErr = findHttpStatusException(error)
                lastErrorCode = httpErr?.responseCode
                val savedPos = exoPlayer.currentPosition.coerceAtLeast(lastValidPosMs)
                lastValidPosMs = savedPos
                val planSize = buildPlaybackPlanSize(lastLoadedUrl)
                val maxRetryIndex = (planSize - 1).coerceAtLeast(0)
                if (retryCount < maxRetryIndex) {
                    retryCount += 1
                    retryTrigger += 1
                } else {
                    playbackError = when (lastErrorCode) {
                        403 -> "Video kaynağı erişim engeli verdi (403). Detaydan başka bir kaynak seç."
                        404 -> "Bu video kaynağı şu an açılamıyor (404). Detaydan başka bir kaynak seç."
                        429 -> "Kaynak yoğun (429). Biraz bekleyip tekrar deneyin."
                        else -> "Video akışı açılamadı. Başka bir kaynak veya bağlantıyı deneyin."
                    }
                    onPlaybackFailed?.invoke()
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
                if (!latestRoom.isLive) {
                    val target = latestRoom.estimatedPositionMs()
                    val keepLocalResume = target <= 0L && exoPlayer.currentPosition > 2000L
                    if (!keepLocalResume && abs(exoPlayer.currentPosition - target) > 2000L) {
                        exoPlayer.seekTo(target)
                    }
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

    // Silent auto-recovery switching cleanly between Direct (user IP + headers) ↔ Proxy ↔ No-Subtitle ↔ Forced HLS
    LaunchedEffect(retryTrigger) {
        if (retryTrigger == 0 || lastLoadedUrl.isBlank() || isVideoEnded) return@LaunchedEffect
        val fastSwitch = lastErrorCode in setOf(403, 404, 410, 500, 502, 503)
        delay(if (fastSwitch) 150L else 700L)
        isBuffering = true
        playbackError = null
        val fallbackUa = WatchBuddyProvider.getClient(context).webBridge?.cachedUserAgent
        val mediaSource = buildSenkronMediaSource(
            originalRoomUrl = lastLoadedUrl,
            attempt = retryCount,
            fallbackUserAgent = fallbackUa,
            explicitHeaders = latestRoom.mediaHeaders,
            isLive = latestRoom.isLive
        )
        exoPlayer.setMediaSource(mediaSource, lastValidPosMs.coerceAtLeast(0L))
        exoPlayer.prepare()
        exoPlayer.setPlaybackSpeed(latestRoom.playbackRate.toFloat().coerceIn(0.25f, 4f))
        exoPlayer.playWhenReady = latestRoom.playing
    }

    // Load media only when the room actually switches to a new valid URL
    LaunchedEffect(room.mediaUrl, room.mediaHeaders, room.isLive) {
        val nextUrl = room.mediaUrl.trim()
        if (nextUrl.isNotBlank()) {
            if (nextUrl == lastLoadedUrl && !isVideoEnded) {
                return@LaunchedEffect
            }
            lastLoadedUrl = nextUrl
            lastValidPosMs = 0L
            retryCount = 0
            lastErrorCode = null
            isVideoEnded = false
            playbackError = null
            isBuffering = true
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            val fallbackUa = WatchBuddyProvider.getClient(context).webBridge?.cachedUserAgent
            val mediaSource = buildSenkronMediaSource(
                originalRoomUrl = nextUrl,
                attempt = 0,
                fallbackUserAgent = fallbackUa,
                explicitHeaders = room.mediaHeaders,
                isLive = room.isLive
            )
            val targetPos = if (room.isLive) 0L else PlaybackProgressStore.resumePositionMs(context, room, progressKey)
            exoPlayer.setMediaSource(mediaSource, targetPos)
            exoPlayer.prepare()
            if (targetPos > 0L) {
                lastValidPosMs = targetPos
            }
            exoPlayer.setPlaybackSpeed(room.playbackRate.toFloat().coerceIn(0.25f, 4f))
            exoPlayer.playWhenReady = room.playing
        } else {
            lastLoadedUrl = ""
            isVideoEnded = false
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }
    }

    // Sync play/pause/seek/speed from Firestore
    LaunchedEffect(room.syncNonce, room.playing, room.positionMs, room.playbackRate, room.updatedAt) {
        if (room.mediaUrl.isBlank()) return@LaunchedEffect
        if (isVideoEnded && !room.playing) return@LaunchedEffect
        exoPlayer.setPlaybackSpeed(room.playbackRate.toFloat().coerceIn(0.25f, 4f))
        val targetPos = room.estimatedPositionMs()
        val mediaChanged = progressKey != lastSyncMediaKey
        lastSyncMediaKey = progressKey
        val drift = abs(exoPlayer.currentPosition - targetPos)
        val keepLocalResume = !mediaChanged && targetPos <= 0L && exoPlayer.currentPosition > 2000L
        // Live HLS streams stay at the live edge; room timeline sync only drives play/pause.
        if (!room.isLive && drift > 1800L && !keepLocalResume) {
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

    // Apply subtitle / closed captions toggle cleanly via Media3 TrackSelectionParameters
    LaunchedEffect(exoPlayer, subtitlesEnabled) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesEnabled)
        if (subtitlesEnabled) {
            builder.setPreferredTextLanguages("tr", "en")
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    // Periodic progress reporting & gentle drift check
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
            if (!latestRoom.isLive && pos > 0L && progressKey.isNotBlank() && abs(pos - lastSavedPos) >= 1000L) {
                lastSavedPos = pos
                PlaybackProgressStore.savePosition(context, progressKey, pos, effectiveDur)
            }
            onProgress(pos, effectiveDur)
            delay(500L)
        }
    }

    // Auto-hide controls while playing
    LaunchedEffect(controlsVisible, room.playing, isDraggingSlider) {
        if (controlsVisible && room.playing && !isDraggingSlider) {
            delay(3600L)
            controlsVisible = false
        }
    }
    LaunchedEffect(controlsVisible) { onControlsVisibilityChanged(controlsVisible) }

    fun seekToPosition(targetMs: Long) {
        if (isLiveStream) return
        val target = targetMs.coerceAtLeast(0L)
        localPosMs = target
        lastValidPosMs = target
        val dur = if (localDurMs > 0L) localDurMs else room.durationMs
        if (dur > 0L) {
            sliderPosition = (target.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        }
        seekLockUntilMs = System.currentTimeMillis() + 1200L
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
        DirectExoPlayerHost(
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
                if (!isLiveStream) {
                    val effectiveDurMs = if (localDurMs > 0L) localDurMs else room.durationMs
                    val rawTarget = (localPosMs + deltaMs).coerceAtLeast(0L)
                    val target = if (effectiveDurMs > 0L) rawTarget.coerceAtMost(effectiveDurMs) else rawTarget
                    seekToPosition(target)
                    doubleTapSide = side
                    doubleTapKey += 1
                }
            },
            onDoubleTapCenter = { onTogglePlayPause(localPosMs) }
        )
        }

        if (isBuffering && playbackError == null) {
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
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Surface(
                        color = CoralPrimary,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                playbackError = null
                                lastErrorCode = null
                                retryCount = 0
                                isVideoEnded = false
                                isBuffering = true
                                val fallbackUa = WatchBuddyProvider.getClient(context).webBridge?.cachedUserAgent
                                val mediaSource = buildSenkronMediaSource(
                                    originalRoomUrl = lastLoadedUrl.ifBlank { room.mediaUrl },
                                    attempt = 0,
                                    fallbackUserAgent = fallbackUa,
                                    explicitHeaders = latestRoom.mediaHeaders,
                                    isLive = latestRoom.isLive
                                )
                                exoPlayer.setMediaSource(
                                    mediaSource,
                                    if (latestRoom.isLive) 0L else lastValidPosMs.coerceAtLeast(room.estimatedPositionMs())
                                )
                                exoPlayer.prepare()
                                exoPlayer.playWhenReady = room.playing
                            }
                    ) {
                        Text(
                            text = stringResource(R.string.action_retry),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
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
                if (onOpenSources != null) {
                    Surface(
                        color = Color(0xAA161B26),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenSources() }
                    ) {
                        Text(
                            text = "Kaynak",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                // Top-right badge: DIRECT (hidden in fullscreen to keep top-right buttons unobstructed)
                if (!isFullscreen) {
                    Surface(
                        color = Color(0xAA161B26),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(TealSync)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "EXO • ${room.playbackRate}x",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }

                // Center play/pause control (±10s handled via double-tap on left/right sides)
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

                // Bottom seekbar & utilities (isolated scrub state so dragging never recomposes PlayerView)
                DirectBottomControlBar(
                    sliderPosition = sliderPosition,
                    localPosMs = localPosMs,
                    effectiveDurMs = effectiveDurMs,
                    isLive = isLiveStream,
                    canControl = canControl,
                    subtitlesEnabled = subtitlesEnabled,
                    isMuted = isMuted,
                    isFullscreen = isFullscreen,
                    resizeMode = resizeMode,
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
                    onToggleSubtitles = {
                        onToggleSubtitles()
                        controlsVisible = true
                    },
                    onMoreClick = { showMorePanel = true; controlsVisible = true },
                    onResync = {
                        if (isLiveStream) {
                            exoPlayer.seekToDefaultPosition()
                        } else {
                            val target = room.estimatedPositionMs()
                            if (target > exoPlayer.bufferedPosition || exoPlayer.playbackState != Player.STATE_READY) {
                                isBuffering = true
                            }
                            exoPlayer.seekTo(target)
                            lastValidPosMs = target
                        }
                    },
                    onToggleMute = { isMuted = !isMuted },
                    onToggleFullscreen = onToggleFullscreen,
                    fullscreenLocked = fullscreenLocked,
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
                            Text(
                                text = if (subtitlesEnabled) "Açık" else "Kapalı",
                                color = TealSync,
                                modifier = Modifier.clickable { onToggleSubtitles() }
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (isMuted) "Ses aç" else "Sessize al", color = Color.White, modifier = Modifier.weight(1f))
                            Text(
                                text = if (isMuted) "Aç" else "Kapat",
                                color = TealSync,
                                modifier = Modifier.clickable { isMuted = !isMuted }
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.FitScreen, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Ekran modu", color = Color.White, modifier = Modifier.weight(1f))
                            Text(
                                text = when (resizeMode) {
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Doldur"
                                    AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Esnet"
                                    else -> "Sığdır"
                                },
                                color = TealSync,
                                modifier = Modifier.clickable { resizeMode = nextResizeMode(resizeMode); controlsVisible = true }
                            )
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

@OptIn(UnstableApi::class)
@Composable
private fun DirectExoPlayerHost(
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
private fun DirectBottomControlBar(
    sliderPosition: Float,
    localPosMs: Long,
    effectiveDurMs: Long,
    isLive: Boolean,
    canControl: Boolean,
    subtitlesEnabled: Boolean,
    isMuted: Boolean,
    isFullscreen: Boolean,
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

            IconButton(
                onClick = { if (!fullscreenLocked) onToggleFullscreen() },
                enabled = !fullscreenLocked,
                modifier = Modifier.testTag("player_fullscreen_button")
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

private fun splitRoomMediaUrl(originalRoomUrl: String): Pair<String, String?> {
    val trimmed = originalRoomUrl.trim()
    val fragmentMarker = "#${WatchBuddyStreamResolver.SUBTITLE_FRAGMENT_KEY}"
    val markerIdx = trimmed.indexOf(fragmentMarker)
    val baseVideoUrl = if (markerIdx >= 0) trimmed.substring(0, markerIdx) else trimmed
    val subtitleUrl = if (markerIdx >= 0) {
        val encoded = trimmed.substring(markerIdx + fragmentMarker.length)
        runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()?.takeIf { it.isNotBlank() }
    } else {
        null
    }
    return baseVideoUrl to subtitleUrl
}

private fun buildPlaybackPlanSize(originalRoomUrl: String): Int {
    val (baseVideoUrl, subtitleUrl) = splitRoomMediaUrl(originalRoomUrl)
    return WatchBuddyStreamResolver.buildPlaybackPlan(baseVideoUrl, hasSubtitle = subtitleUrl != null).size
}

@OptIn(UnstableApi::class)
private fun buildSenkronMediaSource(
    originalRoomUrl: String,
    attempt: Int,
    fallbackUserAgent: String?,
    explicitHeaders: Map<String, String> = emptyMap(),
    isLive: Boolean = false
): MediaSource {
    val (baseVideoUrl, subtitleUrl) = splitRoomMediaUrl(originalRoomUrl)
    val extractedHeaders = WatchBuddyStreamResolver.extractStreamHeaders(baseVideoUrl)
    val plan = WatchBuddyStreamResolver.buildPlaybackPlan(
        baseVideoUrl = baseVideoUrl,
        hasSubtitle = subtitleUrl != null && !isLive
    )
    val step = plan.getOrElse(attempt) { plan.last() }
    val liveHeaders = explicitHeaders.filter { it.key.isNotBlank() && it.value.isNotBlank() }

    val effectiveUa = liveHeaders.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
        ?: (if (step.useDirectHeaders) extractedHeaders.userAgent else null)
        ?: fallbackUserAgent?.takeIf { it.isNotBlank() }
        ?: WatchBuddyClient.ANDROID_CHROME_UA

    val streamCookie = if (liveHeaders.isEmpty()) WatchBuddyCookieJar.getCookieHeader(step.url) else null
    val cookieHeader = if (!streamCookie.isNullOrBlank()) {
        streamCookie
    } else if (liveHeaders.isEmpty() && step.useDirectHeaders && !extractedHeaders.referer.isNullOrBlank() &&
        sameRegistrableHost(step.url, extractedHeaders.referer)
    ) {
        WatchBuddyCookieJar.getCookieHeader(extractedHeaders.referer)
    } else {
        null
    }
    val requestProps = if (liveHeaders.isNotEmpty()) {
        // Live TV addon streams carry their own User-Agent/Referer headers; send them as-is.
        liveHeaders
    } else if (step.useDirectHeaders) {
        extractedHeaders.toRequestPropertyMap(
            cookieHeader = cookieHeader,
            headerMode = step.headerMode
        )
    } else {
        buildMap {
            if (!cookieHeader.isNullOrBlank()) put("Cookie", cookieHeader)
            if (step.url.startsWith(WatchBuddyStreamResolver.BASE_URL, ignoreCase = true)) {
                put("Referer", "${WatchBuddyStreamResolver.BASE_URL}/")
            } else if (step.headerMode == WatchBuddyStreamResolver.StreamHeaderMode.STREAM_ORIGIN) {
                extractedHeaders.streamOriginUrl()?.let { put("Referer", it) }
            }
        }
    }

    val httpFactory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(25_000)
        .setUserAgent(effectiveUa)
        .apply {
            if (requestProps.isNotEmpty()) {
                setDefaultRequestProperties(requestProps)
            }
        }

    val mediaItemBuilder = MediaItem.Builder().setUri(step.url)
    val looksHls = isLive || com.example.data.DirectStreamSniffer.isHlsUrl(step.url)
    if (step.forceHlsMime || looksHls) {
        mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
    }
    if (!isLive && step.includeSubtitle && subtitleUrl != null) {
        val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitleUrl))
            .setMimeType(MimeTypes.TEXT_VTT)
            .setLanguage("tr")
            .setLabel("Türkçe")
            .build()
        mediaItemBuilder.setSubtitleConfigurations(listOf(subConfig))
    }

    return DefaultMediaSourceFactory(httpFactory).createMediaSource(mediaItemBuilder.build())
}

private fun sameRegistrableHost(urlA: String, urlB: String): Boolean {
    val hostA = runCatching { Uri.parse(urlA).host?.lowercase()?.trim('.') }.getOrNull().orEmpty()
    val hostB = runCatching { Uri.parse(urlB).host?.lowercase()?.trim('.') }.getOrNull().orEmpty()
    if (hostA.isEmpty() || hostB.isEmpty()) return false
    if (hostA == hostB) return true
    val partsA = hostA.split('.')
    val partsB = hostB.split('.')
    if (partsA.size < 2 || partsB.size < 2) return false
    return partsA.takeLast(2) == partsB.takeLast(2)
}

