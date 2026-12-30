package com.example.ui.player

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.MediaUrlParser
import com.example.data.Room
import com.example.ui.components.SenkronSeekBar
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianOverlay
import com.example.ui.theme.TealSync
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val FULL_VIEWPORT_IFRAME_JS =
    """(function(){try{document.documentElement.style.cssText='margin:0;padding:0;width:100vw;height:100vh;overflow:hidden;background:#000;';document.body.style.cssText='margin:0;padding:0;width:100vw;height:100vh;overflow:hidden;background:#000;';var f=document.querySelector('iframe');if(f){f.style.position='fixed';f.style.top='0';f.style.left='0';f.style.width='100vw';f.style.height='100vh';f.style.maxWidth='none';f.style.maxHeight='none';f.style.border='0';}window.dispatchEvent(new Event('resize'));}catch(e){}})();"""

private fun buildCaptionsToggleJs(enable: Boolean): String = if (enable) {
    """(function(){try{if(typeof player!=='undefined'&&player&&typeof player.loadModule==='function'){player.loadModule('captions');var list=(typeof player.getOption==='function')?(player.getOption('captions','tracklist')||[]):[];if(!list||!list.length){player.loadModule('cc');list=(typeof player.getOption==='function')?(player.getOption('cc','tracklist')||[]):[];}var pick=null;for(var i=0;i<list.length;i++){if(list[i].languageCode==='tr'){pick=list[i];break;}}if(!pick){for(var j=0;j<list.length;j++){if(list[j].languageCode==='en'){pick=list[j];break;}}}if(!pick&&list.length>0){pick=list[0];}if(typeof player.setOption==='function'){var targetTrack=pick||{languageCode:'tr'};player.setOption('captions','track',targetTrack);player.setOption('cc','track',targetTrack);}return 'OK';}return 'UNSUPPORTED';}catch(e){return 'UNSUPPORTED';}})();"""
} else {
    """(function(){try{if(typeof player!=='undefined'&&player){if(typeof player.setOption==='function'){player.setOption('captions','track',{});player.setOption('cc','track',{});}if(typeof player.unloadModule==='function'){player.unloadModule('captions');player.unloadModule('cc');}return 'OK';}return 'UNSUPPORTED';}catch(e){return 'UNSUPPORTED';}})();"""
}

private const val ENFORCE_1080P_OR_HIGHEST_JS =
    """(function(){try{if(typeof player==='undefined'||!player)return 'NO_PLAYER';var order=['hd1080','hd720','large','medium','small','tiny'];var avail=(typeof player.getAvailableQualityLevels==='function')?(player.getAvailableQualityLevels()||[]):[];var pick='hd1080';if(avail.length>0){if(avail.indexOf('hd1080')>=0){pick='hd1080';}else{pick=null;for(var i=0;i<order.length;i++){if(avail.indexOf(order[i])>=0){pick=order[i];break;}}if(!pick){for(var k=0;k<avail.length;k++){if(avail[k]!=='auto'){pick=avail[k];break;}}if(!pick)pick='hd1080';}}}if(typeof player.setPlaybackQualityRange==='function'){player.setPlaybackQualityRange(pick,pick);}if(typeof player.setPlaybackQuality==='function'){player.setPlaybackQuality(pick);}return 'SET:'+pick;}catch(e){return 'ERR';}})();"""

internal fun formatYouTubeQualityLabel(raw: String?): String? = when (raw?.trim()?.lowercase()) {
    "hd2160" -> "2160p"
    "hd1440" -> "1440p"
    "hd1080" -> "1080p"
    "hd720" -> "720p"
    "large" -> "480p"
    "medium" -> "360p"
    "small" -> "240p"
    "tiny" -> "144p"
    else -> null
}

private fun mapPlaybackRate(rate: Double): PlayerConstants.PlaybackRate = when {
    rate <= 0.35 -> PlayerConstants.PlaybackRate.RATE_0_25
    rate <= 0.65 -> PlayerConstants.PlaybackRate.RATE_0_5
    rate <= 0.85 -> PlayerConstants.PlaybackRate.RATE_0_75
    rate <= 1.15 -> PlayerConstants.PlaybackRate.RATE_1
    rate <= 1.35 -> PlayerConstants.PlaybackRate.RATE_1_25
    rate <= 1.75 -> PlayerConstants.PlaybackRate.RATE_1_5
    else -> PlayerConstants.PlaybackRate.RATE_2
}

private fun findInnerWebView(view: View): WebView? {
    if (view is WebView) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            findInnerWebView(view.getChildAt(i))?.let { return it }
        }
    }
    return null
}

private fun forceChildrenMatchParent(view: View) {
    val lp = view.layoutParams
    if (lp != null && (lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.MATCH_PARENT)) {
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT
        lp.height = ViewGroup.LayoutParams.MATCH_PARENT
        view.layoutParams = lp
    }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            forceChildrenMatchParent(view.getChildAt(i))
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun configureHardwareAndSizing(playerView: YouTubePlayerView, forceJsResize: Boolean) {
    playerView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
    forceChildrenMatchParent(playerView)
    findInnerWebView(playerView)?.apply {
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            val rawUa = userAgentString
            if (!rawUa.isNullOrBlank()) {
                userAgentString = rawUa
                    .replace("; wv)", ")")
                    .replace("; wv;", ";")
                    .replace("Version/4.0 ", "")
            }
        }
        if (forceJsResize) {
            evaluateJavascript(FULL_VIEWPORT_IFRAME_JS, null)
        }
    }
    playerView.requestLayout()
}

@Composable
fun YouTubeSyncPlayer(
    room: Room,
    canControl: Boolean,
    isFullscreen: Boolean,
    subtitlesEnabled: Boolean,
    onToggleSubtitles: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: (positionMs: Long) -> Unit,
    onSeekTo: (positionMs: Long) -> Unit,
    onProgress: (positionMs: Long, durationMs: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val appHost = remember(context) {
        context.packageName.ifBlank { "com.aistudio.senkronwatch.krmvqt" }
    }

    val incomingVideoId = room.youtubeId?.takeIf { MediaUrlParser.isSafeYouTubeId(it) }
        ?: MediaUrlParser.extractYouTubeId(room.mediaUrl)
        ?: ""

    // Preserve the last valid video ID until the user changes it or playback finishes
    var lastValidVideoId by remember { mutableStateOf(incomingVideoId) }
    LaunchedEffect(incomingVideoId) {
        if (incomingVideoId.isNotEmpty()) {
            lastValidVideoId = incomingVideoId
        }
    }
    val safeVideoId = incomingVideoId.ifEmpty { lastValidVideoId }

    var playerRef by remember { mutableStateOf<YouTubePlayer?>(null) }
    var loadedVideoId by remember { mutableStateOf<String?>(null) }
    var isReady by remember { mutableStateOf(false) }
    var isVideoLoaded by remember { mutableStateOf(false) }
    var isVideoEnded by remember { mutableStateOf(false) }
    var errorMessage by remember(safeVideoId) { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var retryCount by remember(safeVideoId) { mutableIntStateOf(0) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    var pendingResumeMs by remember { mutableStateOf<Long?>(null) }
    var localPosMs by remember { mutableLongStateOf(0L) }
    var localDurMs by remember { mutableLongStateOf(0L) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    var seekLockUntilMs by remember { mutableLongStateOf(0L) }
    var isMuted by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var playerViewRef by remember { mutableStateOf<YouTubePlayerView?>(null) }
    var lastCaptionReloadState by remember { mutableStateOf<Boolean?>(null) }
    var appliedQualityLabel by remember(safeVideoId) { mutableStateOf<String?>(null) }
    var qualityEnforceAttempts by remember(safeVideoId) { mutableIntStateOf(0) }

    val latestRoom by rememberUpdatedState(room)
    val latestVideoId by rememberUpdatedState(safeVideoId)
    val latestOnProgress by rememberUpdatedState(onProgress)
    val latestIsDragging by rememberUpdatedState(isDraggingSlider)
    val latestSubtitlesEnabled by rememberUpdatedState(subtitlesEnabled)

    if (safeVideoId.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(ObsidianBg)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Geçerli bir video bağlantısı bulunamadı.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White
            )
        }
        return
    }

    // Re-fit internal iframe cleanly whenever orientation / fullscreen or readiness changes
    LaunchedEffect(isFullscreen, isReady, playerViewRef) {
        val pv = playerViewRef ?: return@LaunchedEffect
        configureHardwareAndSizing(pv, forceJsResize = isReady)
        delay(220L)
        configureHardwareAndSizing(pv, forceJsResize = isReady)
        delay(320L)
        configureHardwareAndSizing(pv, forceJsResize = isReady)
    }

    // Show controls briefly when entering fullscreen or pausing; auto-hide while playing
    LaunchedEffect(isFullscreen) {
        controlsVisible = true
    }

    LaunchedEffect(controlsVisible, room.playing, isDraggingSlider) {
        if (controlsVisible && room.playing && !isDraggingSlider) {
            delay(3500L)
            controlsVisible = false
        }
    }

    LaunchedEffect(playerRef, isReady, isMuted) {
        val player = playerRef ?: return@LaunchedEffect
        if (!isReady) return@LaunchedEffect
        if (isMuted) player.mute() else player.unMute()
    }

    // Enforce subtitles state on YouTube embed; force off automatically even if YouTube defaults them on
    LaunchedEffect(subtitlesEnabled, isReady, isVideoLoaded, safeVideoId, playerViewRef) {
        val pv = playerViewRef ?: return@LaunchedEffect
        if (!isReady || !isVideoLoaded) return@LaunchedEffect
        val webView = findInnerWebView(pv) ?: return@LaunchedEffect

        if (!subtitlesEnabled) {
            lastCaptionReloadState = false
            webView.evaluateJavascript(buildCaptionsToggleJs(false), null)
            delay(450L)
            if (!latestSubtitlesEnabled && isReady && isVideoLoaded) {
                webView.evaluateJavascript(buildCaptionsToggleJs(false), null)
            }
            delay(900L)
            if (!latestSubtitlesEnabled && isReady && isVideoLoaded) {
                webView.evaluateJavascript(buildCaptionsToggleJs(false), null)
            }
        } else {
            webView.evaluateJavascript(buildCaptionsToggleJs(true)) { result ->
                val ok = result?.contains("OK") == true
                if (ok) {
                    lastCaptionReloadState = true
                } else if (lastCaptionReloadState != true) {
                    lastCaptionReloadState = true
                    pendingResumeMs = localPosMs.coerceAtLeast(latestRoom.estimatedPositionMs())
                    isReady = false
                    isVideoLoaded = false
                    playerRef = null
                    loadedVideoId = null
                    errorMessage = null
                    reloadKey += 1
                }
            }
        }
    }

    // Automatically request 1080p (or highest available below 1080p) on every opened video
    LaunchedEffect(isReady, isVideoLoaded, safeVideoId, playerViewRef) {
        val pv = playerViewRef ?: return@LaunchedEffect
        if (!isReady || !isVideoLoaded) return@LaunchedEffect
        val webView = findInnerWebView(pv) ?: return@LaunchedEffect
        val applyQuality: () -> Unit = {
            webView.evaluateJavascript(ENFORCE_1080P_OR_HIGHEST_JS) { res ->
                val raw = res?.trim('"').orEmpty()
                if (raw.startsWith("SET:")) {
                    formatYouTubeQualityLabel(raw.removePrefix("SET:"))?.let { label ->
                        appliedQualityLabel = label
                    }
                }
            }
        }
        applyQuality()
        delay(650L)
        if (isReady && isVideoLoaded) applyQuality()
        delay(1600L)
        if (isReady && isVideoLoaded) applyQuality()
    }

    // Silent auto-recovery preserving the valid video ID & position on transient iframe errors
    LaunchedEffect(retryTrigger) {
        if (retryTrigger == 0 || isVideoEnded || safeVideoId.isEmpty()) return@LaunchedEffect
        delay(650L)
        val player = playerRef
        val resumeSec = (localPosMs.coerceAtLeast(latestRoom.estimatedPositionMs()) / 1000f)
            .coerceAtLeast(0f)
        errorMessage = null
        if (player != null && isReady) {
            loadedVideoId = safeVideoId
            isVideoLoaded = false
            if (latestRoom.playing) {
                player.loadVideo(safeVideoId, resumeSec)
            } else {
                player.cueVideo(safeVideoId, resumeSec)
            }
        } else {
            pendingResumeMs = (resumeSec * 1000f).toLong()
            isReady = false
            isVideoLoaded = false
            loadedVideoId = null
            reloadKey += 1
        }
    }

    // Load a new video seamlessly when room switches video without recreating the player view
    LaunchedEffect(playerRef, isReady, safeVideoId) {
        val player = playerRef ?: return@LaunchedEffect
        if (!isReady || safeVideoId.isEmpty()) return@LaunchedEffect
        if (loadedVideoId != safeVideoId) {
            loadedVideoId = safeVideoId
            isVideoLoaded = false
            isVideoEnded = false
            errorMessage = null
            retryCount = 0
            val resumeMs = pendingResumeMs ?: latestRoom.estimatedPositionMs()
            pendingResumeMs = null
            if (resumeMs <= 0L) {
                sliderPosition = 0f
                localPosMs = 0L
                localDurMs = 0L
            } else {
                localPosMs = resumeMs
            }
            val startSec = (resumeMs / 1000f).coerceAtLeast(0f)
            if (latestRoom.playing) {
                player.loadVideo(safeVideoId, startSec)
            } else {
                player.cueVideo(safeVideoId, startSec)
            }
        }
    }

    // Synchronize play / pause / seek / speed changes from Firestore ONLY after video has loaded
    LaunchedEffect(
        playerRef,
        isReady,
        isVideoLoaded,
        room.syncNonce,
        room.playing,
        room.positionMs,
        room.playbackRate,
        room.updatedAt,
        safeVideoId
    ) {
        val player = playerRef ?: return@LaunchedEffect
        if (!isReady || !isVideoLoaded || loadedVideoId != safeVideoId) return@LaunchedEffect
        if (isVideoEnded && !room.playing) return@LaunchedEffect
        val targetMs = room.estimatedPositionMs()
        val driftMs = abs(localPosMs - targetMs)
        if (driftMs > 1800L) {
            player.seekTo((targetMs / 1000f).coerceAtLeast(0f))
            if (localDurMs > 0L && targetMs < localDurMs - 1500L) {
                isVideoEnded = false
            }
        }
        player.setPlaybackRate(mapPlaybackRate(room.playbackRate))
        if (room.playing) {
            player.play()
        } else {
            player.pause()
        }
    }

    DisposableEffect(lifecycleOwner, playerViewRef) {
        val pv = playerViewRef
        if (pv != null) {
            lifecycleOwner.lifecycle.addObserver(pv)
        }
        onDispose {
            if (pv != null) {
                lifecycleOwner.lifecycle.removeObserver(pv)
            }
        }
    }

    val effectiveDurMs = if (localDurMs > 0L) localDurMs else room.durationMs

    val videoViewportContent: @Composable (Modifier) -> Unit = { boxModifier ->
        Box(modifier = boxModifier.background(Color.Black)) {
            YouTubeWebViewHost(
                reloadKey = reloadKey,
                appHost = appHost,
                initialSubtitlesEnabled = latestSubtitlesEnabled,
                onViewCreated = { pv ->
                    configureHardwareAndSizing(pv, forceJsResize = false)
                    playerViewRef = pv
                },
                onViewReleased = { pv ->
                    lifecycleOwner.lifecycle.removeObserver(pv)
                    pv.release()
                    if (playerViewRef === pv) {
                        playerViewRef = null
                        playerRef = null
                        loadedVideoId = null
                        isReady = false
                        isVideoLoaded = false
                    }
                },
                listener = remember {
                    object : AbstractYouTubePlayerListener() {
                        override fun onReady(youTubePlayer: YouTubePlayer) {
                            playerViewRef?.let { configureHardwareAndSizing(it, forceJsResize = true) }
                            playerRef = youTubePlayer
                            isReady = true
                            errorMessage = null
                            if (isMuted) youTubePlayer.mute() else youTubePlayer.unMute()
                            val vid = latestVideoId
                            if (vid.isNotEmpty()) {
                                loadedVideoId = vid
                                isVideoLoaded = false
                                isVideoEnded = false
                                val resumeMs = pendingResumeMs ?: latestRoom.estimatedPositionMs()
                                pendingResumeMs = null
                                val startSec = (resumeMs / 1000f).coerceAtLeast(0f)
                                if (latestRoom.playing) {
                                    youTubePlayer.loadVideo(vid, startSec)
                                } else {
                                    youTubePlayer.cueVideo(vid, startSec)
                                }
                            }
                        }

                        override fun onStateChange(
                            youTubePlayer: YouTubePlayer,
                            state: PlayerConstants.PlayerState
                        ) {
                            when (state) {
                                PlayerConstants.PlayerState.PLAYING -> {
                                    isVideoLoaded = true
                                    isVideoEnded = false
                                    retryCount = 0
                                    errorMessage = null
                                    youTubePlayer.setPlaybackRate(
                                        mapPlaybackRate(latestRoom.playbackRate)
                                    )
                                    playerViewRef?.let { pv ->
                                        configureHardwareAndSizing(pv, forceJsResize = true)
                                        findInnerWebView(pv)?.apply {
                                            evaluateJavascript(ENFORCE_1080P_OR_HIGHEST_JS) { res ->
                                                val raw = res?.trim('"').orEmpty()
                                                if (raw.startsWith("SET:")) {
                                                    formatYouTubeQualityLabel(raw.removePrefix("SET:"))?.let {
                                                        appliedQualityLabel = it
                                                    }
                                                }
                                            }
                                            if (!latestSubtitlesEnabled) {
                                                evaluateJavascript(buildCaptionsToggleJs(false), null)
                                            }
                                        }
                                    }
                                }
                                PlayerConstants.PlayerState.VIDEO_CUED,
                                PlayerConstants.PlayerState.PAUSED -> {
                                    isVideoLoaded = true
                                    isVideoEnded = false
                                    errorMessage = null
                                    playerViewRef?.let { pv ->
                                        findInnerWebView(pv)?.apply {
                                            evaluateJavascript(ENFORCE_1080P_OR_HIGHEST_JS, null)
                                            if (!latestSubtitlesEnabled) {
                                                evaluateJavascript(buildCaptionsToggleJs(false), null)
                                            }
                                        }
                                    }
                                }
                                PlayerConstants.PlayerState.BUFFERING -> {
                                    isVideoEnded = false
                                }
                                PlayerConstants.PlayerState.ENDED -> {
                                    isVideoEnded = true
                                    isVideoLoaded = false
                                }
                                else -> Unit
                            }
                        }

                        override fun onPlaybackQualityChange(
                            youTubePlayer: YouTubePlayer,
                            playbackQuality: PlayerConstants.PlaybackQuality
                        ) {
                            val qualityName = when (playbackQuality) {
                                PlayerConstants.PlaybackQuality.HIGH_RES -> "1080p+"
                                PlayerConstants.PlaybackQuality.HD1080 -> "1080p"
                                PlayerConstants.PlaybackQuality.HD720 -> "720p"
                                PlayerConstants.PlaybackQuality.LARGE -> "480p"
                                PlayerConstants.PlaybackQuality.MEDIUM -> "360p"
                                PlayerConstants.PlaybackQuality.SMALL -> "240p"
                                else -> null
                            }
                            if (qualityName != null) {
                                appliedQualityLabel = qualityName
                            }
                            // Re-enforce strict 1080p target (or highest below 1080p) up to 3 times per video
                            if (
                                playbackQuality != PlayerConstants.PlaybackQuality.HD1080 &&
                                qualityEnforceAttempts < 3
                            ) {
                                qualityEnforceAttempts += 1
                                playerViewRef?.let { pv ->
                                    findInnerWebView(pv)?.evaluateJavascript(ENFORCE_1080P_OR_HIGHEST_JS, null)
                                }
                            }
                        }

                        override fun onCurrentSecond(
                            youTubePlayer: YouTubePlayer,
                            second: Float
                        ) {
                            val pos = (second * 1000f).toLong().coerceAtLeast(0L)
                            val dur = if (localDurMs > 0L) localDurMs else latestRoom.durationMs
                            if (!latestIsDragging && System.currentTimeMillis() >= seekLockUntilMs) {
                                localPosMs = pos
                                if (dur > 0L) {
                                    sliderPosition = (pos.toFloat() / dur.toFloat())
                                        .coerceIn(0f, 1f)
                                }
                            }
                            latestOnProgress(pos, dur)
                        }

                        override fun onVideoDuration(
                            youTubePlayer: YouTubePlayer,
                            duration: Float
                        ) {
                            val dur = (duration * 1000f).toLong().coerceAtLeast(0L)
                            if (dur > 0L) {
                                localDurMs = dur
                                if (!latestIsDragging && System.currentTimeMillis() >= seekLockUntilMs) {
                                    sliderPosition = (localPosMs.toFloat() / dur.toFloat())
                                        .coerceIn(0f, 1f)
                                }
                                latestOnProgress(localPosMs, dur)
                            }
                        }

                        override fun onError(
                            youTubePlayer: YouTubePlayer,
                            error: PlayerConstants.PlayerError
                        ) {
                            if (isVideoEnded) return
                            when (error) {
                                PlayerConstants.PlayerError.INVALID_PARAMETER_IN_REQUEST,
                                PlayerConstants.PlayerError.UNKNOWN -> {
                                    if (MediaUrlParser.isSafeYouTubeId(latestVideoId)) {
                                        errorMessage = null
                                        if (retryCount < 3) {
                                            retryCount += 1
                                            retryTrigger += 1
                                        }
                                    } else {
                                        errorMessage = "Geçersiz video bağlantısı."
                                    }
                                }
                                PlayerConstants.PlayerError.VIDEO_NOT_PLAYABLE_IN_EMBEDDED_PLAYER ->
                                    errorMessage = "Bu video uygulama içinde gömülü oynatmaya izin vermiyor."
                                PlayerConstants.PlayerError.VIDEO_NOT_FOUND ->
                                    errorMessage = "Bu video bulunamadı veya silinmiş."
                                else -> {
                                    if (retryCount < 2 && MediaUrlParser.isSafeYouTubeId(latestVideoId)) {
                                        errorMessage = null
                                        retryCount += 1
                                        retryTrigger += 1
                                    } else {
                                        errorMessage = "YouTube oynatıcı yüklenemedi ($error)."
                                    }
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Tap shield over the iframe so tapping anywhere toggles auto-hiding controls
            if (errorMessage == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { controlsVisible = !controlsVisible }
                )
            }

            if (!isReady && errorMessage == null) {
                CircularProgressIndicator(
                    color = CoralPrimary,
                    strokeWidth = 3.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(36.dp)
                )
            }

            errorMessage?.let { msg ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianOverlay)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.size(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    pendingResumeMs = localPosMs.coerceAtLeast(latestRoom.estimatedPositionMs())
                                    errorMessage = null
                                    isReady = false
                                    isVideoLoaded = false
                                    isVideoEnded = false
                                    retryCount = 0
                                    playerRef = null
                                    loadedVideoId = null
                                    reloadKey += 1
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = TealSync),
                                modifier = Modifier.testTag("retry_yt_embed_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Sync,
                                    contentDescription = null,
                                    tint = ObsidianBg,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = "Tekrar Dene", color = ObsidianBg)
                            }

                            Button(
                                onClick = {
                                    val intent = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://www.youtube.com/watch?v=$safeVideoId")
                                    )
                                    runCatching { context.startActivity(intent) }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                                modifier = Modifier.testTag("open_in_youtube_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = stringResource(R.string.action_open_youtube))
                            }
                        }
                    }
                }
            }
        }
    }

    // Single persistent Box matching DirectVideoPlayer identically in both normal & fullscreen modes
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        videoViewportContent(Modifier.fillMaxSize())

        AnimatedVisibility(
            visible = controlsVisible && errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { controlsVisible = false }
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
                // Top-right badge: YT (hidden in fullscreen to keep top-right buttons unobstructed)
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
                                text = buildString {
                                    append("YT")
                                    appliedQualityLabel?.let { append(" • ").append(it) }
                                    append(" • ").append(room.playbackRate).append("x")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }

                // Center playback controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconButton(
                        onClick = {
                            onSeekTo((localPosMs - 10_000L).coerceAtLeast(0L))
                            controlsVisible = true
                        },
                        enabled = canControl,
                        modifier = Modifier.testTag("yt_seek_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Replay10,
                            contentDescription = stringResource(R.string.cd_seek_back),
                            tint = if (canControl) Color.White else Color.White.copy(alpha = 0.4f),
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    Surface(
                        color = if (canControl) CoralPrimary else Color.White.copy(alpha = 0.25f),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canControl) {
                                onTogglePlayPause(localPosMs)
                                controlsVisible = true
                            }
                            .testTag("yt_play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (room.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.cd_play_pause),
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            onSeekTo(localPosMs + 10_000L)
                            controlsVisible = true
                        },
                        enabled = canControl,
                        modifier = Modifier.testTag("yt_seek_forward_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Forward10,
                            contentDescription = stringResource(R.string.cd_seek_forward),
                            tint = if (canControl) Color.White else Color.White.copy(alpha = 0.4f),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                // Bottom seekbar & utilities (isolated scrub state so dragging never recomposes WebView)
                YouTubeBottomControlBar(
                    sliderPosition = sliderPosition,
                    localPosMs = localPosMs,
                    effectiveDurMs = effectiveDurMs,
                    canControl = canControl,
                    subtitlesEnabled = subtitlesEnabled,
                    isMuted = isMuted,
                    isFullscreen = isFullscreen,
                    onDraggingChanged = { dragging ->
                        if (isDraggingSlider != dragging) {
                            isDraggingSlider = dragging
                        }
                        if (dragging) controlsVisible = true
                    },
                    onSeekCommitted = { fraction ->
                        if (canControl && effectiveDurMs > 0L) {
                            val target = (fraction * effectiveDurMs).toLong().coerceIn(0L, effectiveDurMs)
                            localPosMs = target
                            sliderPosition = fraction
                            seekLockUntilMs = System.currentTimeMillis() + 1200L
                            playerRef?.seekTo((target / 1000f).coerceAtLeast(0f))
                            onSeekTo(target)
                        }
                    },
                    onToggleSubtitles = {
                        onToggleSubtitles()
                        controlsVisible = true
                    },
                    onResync = {
                        val targetSec = (room.estimatedPositionMs() / 1000f).coerceAtLeast(0f)
                        playerRef?.seekTo(targetSec)
                    },
                    onToggleMute = { isMuted = !isMuted },
                    onToggleFullscreen = onToggleFullscreen,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun YouTubeWebViewHost(
    reloadKey: Int,
    appHost: String,
    initialSubtitlesEnabled: Boolean,
    listener: AbstractYouTubePlayerListener,
    onViewCreated: (YouTubePlayerView) -> Unit,
    onViewReleased: (YouTubePlayerView) -> Unit,
    modifier: Modifier = Modifier
) {
    key(reloadKey) {
        AndroidView(
            factory = { ctx ->
                YouTubePlayerView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    enableAutomaticInitialization = false
                    val options = IFramePlayerOptions.Builder(ctx)
                        .controls(0)
                        .rel(0)
                        .ivLoadPolicy(3)
                        .ccLoadPolicy(if (initialSubtitlesEnabled) 1 else 0)
                        .langPref("tr")
                        .autoplay(0)
                        .origin("https://$appHost")
                        .build()

                    initialize(
                        listener,
                        handleNetworkEvents = true,
                        playerOptions = options
                    )
                    onViewCreated(this)
                }
            },
            update = { _ -> },
            onRelease = onViewReleased,
            modifier = modifier
        )
    }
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
    onDraggingChanged: (Boolean) -> Unit,
    onSeekCommitted: (Float) -> Unit,
    onToggleSubtitles: () -> Unit,
    onResync: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    val displayPosMs = scrubFraction?.let { (it * effectiveDurMs).toLong() } ?: localPosMs

    Column(modifier = modifier) {
        SenkronSeekBar(
            value = sliderPosition,
            enabled = canControl && effectiveDurMs > 0L,
            onScrubChanged = { fraction ->
                val wasDragging = scrubFraction != null
                val nowDragging = fraction != null
                scrubFraction = fraction
                if (wasDragging != nowDragging) {
                    onDraggingChanged(nowDragging)
                }
            },
            onSeekCommitted = onSeekCommitted,
            modifier = Modifier.testTag("yt_seek_slider")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${MediaUrlParser.formatDuration(displayPosMs)} / ${MediaUrlParser.formatDuration(effectiveDurMs)}",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = Color.White
            )

            Spacer(modifier = Modifier.weight(1f))

            IconButton(
                onClick = onToggleSubtitles,
                modifier = Modifier.testTag("yt_subtitles_button")
            ) {
                Icon(
                    imageVector = if (subtitlesEnabled) Icons.Rounded.ClosedCaption else Icons.Rounded.ClosedCaptionOff,
                    contentDescription = stringResource(R.string.cd_subtitles_toggle),
                    tint = if (subtitlesEnabled) TealSync else Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onResync,
                modifier = Modifier.testTag("yt_resync_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = stringResource(R.string.action_resync),
                    tint = TealSync,
                    modifier = Modifier.size(20.dp)
                )
            }

            IconButton(
                onClick = onToggleMute,
                modifier = Modifier.testTag("yt_mute_button")
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                    contentDescription = stringResource(R.string.cd_mute_toggle),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier.testTag("yt_fullscreen_button")
            ) {
                Icon(
                    imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = stringResource(R.string.cd_fullscreen),
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
