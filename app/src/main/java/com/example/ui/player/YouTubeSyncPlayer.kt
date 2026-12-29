package com.example.ui.player

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Sync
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.data.MediaUrlParser
import com.example.data.Room
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianOverlay
import com.example.ui.theme.TealSync
import kotlin.math.abs

private class SenkronYTBridge(
    private val mainHandler: Handler,
    private val onReady: () -> Unit,
    private val onProgress: (posMs: Long, durMs: Long) -> Unit,
    private val onError: (errorCode: Int) -> Unit
) {
    @JavascriptInterface
    fun onPlayerReady() {
        mainHandler.post { onReady() }
    }

    @JavascriptInterface
    fun onPlayerProgress(positionSeconds: Double, durationSeconds: Double) {
        val pos = (positionSeconds * 1000.0).toLong().coerceAtLeast(0L)
        val dur = (durationSeconds * 1000.0).toLong().coerceAtLeast(0L)
        mainHandler.post { onProgress(pos, dur) }
    }

    @JavascriptInterface
    fun onPlayerError(code: Int) {
        mainHandler.post { onError(code) }
    }
}

private fun buildYouTubeEmbedHtml(
    videoId: String,
    originHost: String,
    useNoCookie: Boolean
): String {
    val safeId = videoId.replace(Regex("[^a-zA-Z0-9_-]"), "")
    val safeOrigin = "https://$originHost"
    val embedHost = if (useNoCookie) "https://www.youtube-nocookie.com" else "https://www.youtube.com"
    val iframeSrc =
        "$embedHost/embed/$safeId?enablejsapi=1&playsinline=1&controls=0&rel=0&modestbranding=1&disablekb=1&iv_load_policy=3&origin=$safeOrigin&widget_referrer=$safeOrigin"
    return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
            <meta name="referrer" content="strict-origin-when-cross-origin">
            <style>
                html, body {
                    margin: 0;
                    padding: 0;
                    width: 100%;
                    height: 100%;
                    background-color: #0B0E14;
                    overflow: hidden;
                }
                #player {
                    position: absolute;
                    top: 0;
                    left: 0;
                    width: 100%;
                    height: 100%;
                    border: 0;
                }
            </style>
        </head>
        <body>
            <iframe
                id="player"
                src="$iframeSrc"
                referrerpolicy="strict-origin-when-cross-origin"
                allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share; fullscreen"
                allowfullscreen
                frameborder="0">
            </iframe>
            <script src="https://www.youtube.com/iframe_api"></script>
            <script>
                var player;
                var isReady = false;
                var pendingAction = null;
                var progressTimer = null;

                function attachPlayer() {
                    if (player || typeof YT === 'undefined' || !YT.Player) return;
                    player = new YT.Player('player', {
                        events: {
                            'onReady': function() {
                                isReady = true;
                                if (window.SenkronYT) window.SenkronYT.onPlayerReady();
                                if (pendingAction) {
                                    var a = pendingAction;
                                    pendingAction = null;
                                    syncState(a.playing, a.posSec, a.rate);
                                }
                                if (progressTimer) clearInterval(progressTimer);
                                progressTimer = setInterval(function() {
                                    if (player && isReady && typeof player.getCurrentTime === 'function') {
                                        var pos = player.getCurrentTime() || 0;
                                        var dur = player.getDuration() || 0;
                                        if (window.SenkronYT) window.SenkronYT.onPlayerProgress(pos, dur);
                                    }
                                }, 500);
                            },
                            'onError': function(e) {
                                if (window.SenkronYT) window.SenkronYT.onPlayerError(e && e.data ? e.data : -1);
                            }
                        }
                    });
                }

                function onYouTubeIframeAPIReady() {
                    attachPlayer();
                }

                function syncState(playing, posSec, rate) {
                    if (!isReady || !player) {
                        pendingAction = { playing: playing, posSec: posSec, rate: rate };
                        return;
                    }
                    try {
                        var current = (typeof player.getCurrentTime === 'function') ? player.getCurrentTime() : 0;
                        if (Math.abs(current - posSec) > 1.8) {
                            player.seekTo(posSec, true);
                        }
                        if (typeof player.setPlaybackRate === 'function' && rate > 0) {
                            player.setPlaybackRate(rate);
                        }
                        if (playing) {
                            player.playVideo();
                        } else {
                            player.pauseVideo();
                        }
                    } catch (err) {}
                }

                function forceSeek(posSec) {
                    if (isReady && player) {
                        try { player.seekTo(posSec, true); } catch (err) {}
                    }
                }
            </script>
        </body>
        </html>
    """.trimIndent()
}

private fun cleanWebViewUserAgent(rawUa: String?): String {
    val fallback =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    if (rawUa.isNullOrBlank()) return fallback
    // Strip the WebView '; wv' marker so YouTube embeds use the standard mobile browser flow
    return rawUa.replace("; wv)", ")").replace("; wv;", ";").replace("Version/4.0 ", "")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeSyncPlayer(
    room: Room,
    canControl: Boolean,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: (positionMs: Long) -> Unit,
    onSeekTo: (positionMs: Long) -> Unit,
    onProgress: (positionMs: Long, durationMs: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val appHost = remember(context) { context.packageName.ifBlank { "com.aistudio.senkronwatch.krmvqt" } }
    val baseUrl = remember(appHost) { "https://$appHost/" }

    val videoId = room.youtubeId?.takeIf { MediaUrlParser.isSafeYouTubeId(it) }
        ?: MediaUrlParser.extractYouTubeId(room.mediaUrl)

    var isReady by remember(videoId) { mutableStateOf(false) }
    var ytErrorCode by remember(videoId) { mutableIntStateOf(0) }
    var useNoCookie by remember(videoId) { mutableStateOf(false) }
    var autoTriedFallback by remember(videoId) { mutableStateOf(false) }
    var reloadKey by remember(videoId) { mutableIntStateOf(0) }
    var localPosMs by remember { mutableLongStateOf(0L) }
    var localDurMs by remember { mutableLongStateOf(0L) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val safeVideoId = videoId ?: ""
    val loadTag = "$safeVideoId|$useNoCookie|$reloadKey"

    if (safeVideoId.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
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

    // Apply synchronized state updates to YouTube IFrame API
    LaunchedEffect(isReady, room.syncNonce, room.playing, room.positionMs, room.playbackRate, room.updatedAt, safeVideoId) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (!isReady) return@LaunchedEffect
        val posSec = room.estimatedPositionMs() / 1000.0
        val playingFlag = if (room.playing) "true" else "false"
        wv.evaluateJavascript("syncState($playingFlag, $posSec, ${room.playbackRate});", null)
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                removeJavascriptInterface("SenkronYT")
                destroy()
            }
            webViewRef = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        setBackgroundColor(AndroidColor.parseColor("#0B0E14"))
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            cacheMode = WebSettings.LOAD_DEFAULT
                            userAgentString = cleanWebViewUserAgent(userAgentString)
                        }
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val host = request?.url?.host?.lowercase() ?: return true
                                val allowed = host.endsWith("youtube.com") ||
                                    host.endsWith("youtube-nocookie.com") ||
                                    host.endsWith("googlevideo.com") ||
                                    host.endsWith("ytimg.com") ||
                                    host.endsWith("ggpht.com") ||
                                    host.endsWith("gstatic.com") ||
                                    host == appHost.lowercase()
                                return !allowed
                            }
                        }
                        addJavascriptInterface(
                            SenkronYTBridge(
                                mainHandler = mainHandler,
                                onReady = {
                                    isReady = true
                                    ytErrorCode = 0
                                },
                                onProgress = { pos, dur ->
                                    localPosMs = pos
                                    if (dur > 0L) localDurMs = dur
                                    onProgress(pos, dur)
                                },
                                onError = { code ->
                                    if (!autoTriedFallback && (code == 152 || code == 153 || code == 150 || code == 101)) {
                                        // Automatically retry once with privacy-enhanced embed host
                                        autoTriedFallback = true
                                        isReady = false
                                        ytErrorCode = 0
                                        useNoCookie = !useNoCookie
                                    } else {
                                        ytErrorCode = code
                                    }
                                }
                            ),
                            "SenkronYT"
                        )
                        loadDataWithBaseURL(
                            baseUrl,
                            buildYouTubeEmbedHtml(safeVideoId, appHost, useNoCookie),
                            "text/html",
                            "utf-8",
                            null
                        )
                        tag = loadTag
                        webViewRef = this
                    }
                },
                update = { wv ->
                    val currentTag = wv.tag as? String
                    if (currentTag != loadTag) {
                        wv.tag = loadTag
                        isReady = false
                        ytErrorCode = 0
                        wv.loadDataWithBaseURL(
                            baseUrl,
                            buildYouTubeEmbedHtml(safeVideoId, appHost, useNoCookie),
                            "text/html",
                            "utf-8",
                            null
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            if (!isReady && ytErrorCode == 0) {
                CircularProgressIndicator(
                    color = CoralPrimary,
                    strokeWidth = 3.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(36.dp)
                )
            }

            if (ytErrorCode != 0) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianOverlay)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val message = when (ytErrorCode) {
                            101, 150, 152, 153 -> "Bu video uygulama içinde gömülü oynatmaya izin vermiyor (kod: $ytErrorCode)."
                            100 -> "Bu video bulunamadı veya silinmiş."
                            else -> "Oynatıcı yüklenirken bir hata oluştu ($ytErrorCode)."
                        }
                        Text(
                            text = message,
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
                                    ytErrorCode = 0
                                    isReady = false
                                    useNoCookie = !useNoCookie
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

        // Sleek unified synchronized control strip beneath the YouTube viewport
        Surface(
            color = Color(0xFF11151E),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onSeekTo((localPosMs - 10_000L).coerceAtLeast(0L)) },
                        enabled = canControl,
                        modifier = Modifier.testTag("yt_seek_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Replay10,
                            contentDescription = stringResource(R.string.cd_seek_back),
                            tint = if (canControl) Color.White else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Surface(
                        color = if (canControl) CoralPrimary else Color.White.copy(alpha = 0.16f),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canControl) { onTogglePlayPause(localPosMs) }
                            .testTag("yt_play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (room.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.cd_play_pause),
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = { onSeekTo(localPosMs + 10_000L) },
                        enabled = canControl,
                        modifier = Modifier.testTag("yt_seek_forward_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Forward10,
                            contentDescription = stringResource(R.string.cd_seek_forward),
                            tint = if (canControl) Color.White else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${MediaUrlParser.formatDuration(localPosMs)} / ${MediaUrlParser.formatDuration(localDurMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val targetSec = room.estimatedPositionMs() / 1000.0
                            webViewRef?.evaluateJavascript("forceSeek($targetSec);", null)
                        },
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
    }
}
