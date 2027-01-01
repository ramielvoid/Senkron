package com.example.ui.player

import android.annotation.SuppressLint
import android.net.http.SslError
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TouchApp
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.MediaUrlParser
import com.example.data.Room
import com.example.data.WebEmbedHelper
import com.example.ui.components.SenkronSeekBar
import com.example.ui.player.PipController
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TealSync
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Locale

private const val ISOLATE_PLAYER_JS = """
(function(){
    try {
        var title = (document.title || '').toLowerCase();
        var bodyTxt = (document.body ? (document.body.innerText || '') : '').toLowerCase();
        var hasChallenge = title.indexOf('just a moment') >= 0 ||
            title.indexOf('attention required') >= 0 ||
            title.indexOf('bir dakika') >= 0 ||
            !!document.querySelector('iframe[src*="challenges.cloudflare.com"], iframe[src*="hcaptcha"], iframe[src*="recaptcha"], .cf-turnstile, #challenge-form');
        if (hasChallenge) return 'CHALLENGE';

        var meta = document.querySelector('meta[name="viewport"]');
        if (!meta && document.head) {
            meta = document.createElement('meta');
            meta.name = 'viewport';
            document.head.appendChild(meta);
        }
        if (meta) meta.content = 'width=device-width,initial-scale=1.0,maximum-scale=1.0,user-scalable=no';

        function isGoodIframe(el) {
            var s = ((el.getAttribute('src') || '') + ' ' + (el.getAttribute('data-src') || '')).toLowerCase();
            if (s.indexOf('doubleclick') >= 0 || s.indexOf('googlesyndication') >= 0 ||
                s.indexOf('analytics') >= 0 || s.indexOf('facebook') >= 0 ||
                s.indexOf('disqus') >= 0 || s.indexOf('telegram') >= 0 ||
                s.indexOf('recaptcha') >= 0 || s.indexOf('cloudflare') >= 0 ||
                s.indexOf('hcaptcha') >= 0 || s.indexOf('ads.') >= 0) return false;
            var r = el.getBoundingClientRect();
            var looksPlayer = s.indexOf('player') >= 0 || s.indexOf('embed') >= 0 ||
                s.indexOf('rapid') >= 0 || s.indexOf('close') >= 0 ||
                s.indexOf('rplayer') >= 0 || s.indexOf('vid') >= 0 || s.indexOf('stream') >= 0;
            return looksPlayer || (r.width >= 180 && r.height >= 100);
        }

        // 1. Direct <video> element in top document
        var bestVideo = null;
        var vids = document.querySelectorAll('video');
        for (var i = 0; i < vids.length; i++) {
            var vr = vids[i].getBoundingClientRect();
            if (vr.width >= 120 || vids[i].currentSrc || vids[i].src || vids[i].querySelector('source')) {
                bestVideo = vids[i];
                break;
            }
        }

        var target = bestVideo;
        // 2. Otherwise pick the best video player <iframe>
        if (!target) {
            var frames = document.querySelectorAll('iframe');
            var bestArea = 0;
            for (var j = 0; j < frames.length; j++) {
                var f = frames[j];
                if (!isGoodIframe(f)) continue;
                var fr = f.getBoundingClientRect();
                var area = Math.max(1, fr.width * fr.height);
                if (area > bestArea) {
                    bestArea = area;
                    target = f;
                }
            }
        }

        if (!target) return 'WAITING';

        if (target.tagName.toLowerCase() === 'iframe') {
            var lazySrc = target.getAttribute('data-src');
            var curSrc = target.getAttribute('src');
            if ((!curSrc || curSrc === 'about:blank') && lazySrc && lazySrc.indexOf('http') === 0) {
                target.setAttribute('src', lazySrc);
            }
        }

        document.documentElement.style.cssText = 'margin:0!important;padding:0!important;width:100vw!important;height:100vh!important;overflow:hidden!important;background:#000!important;';
        document.body.style.cssText = 'margin:0!important;padding:0!important;width:100vw!important;height:100vh!important;overflow:hidden!important;background:#000!important;';

        // Hide all non-ancestor siblings so nothing from the site shows behind or around the player
        var keep = new Set();
        var cur = target;
        while (cur && cur !== document.body && cur !== document.documentElement) {
            keep.add(cur);
            cur = cur.parentElement;
        }
        var all = document.body.querySelectorAll('*');
        for (var k = 0; k < all.length; k++) {
            var node = all[k];
            if (!keep.has(node) && !target.contains(node)) {
                node.style.setProperty('visibility', 'hidden', 'important');
                node.style.setProperty('pointer-events', 'none', 'important');
            }
        }
        keep.forEach(function(anc) {
            anc.style.setProperty('overflow', 'visible', 'important');
            anc.style.setProperty('transform', 'none', 'important');
            anc.style.setProperty('filter', 'none', 'important');
            anc.style.setProperty('perspective', 'none', 'important');
            anc.style.setProperty('contain', 'none', 'important');
            anc.style.setProperty('backdrop-filter', 'none', 'important');
            anc.style.setProperty('clip-path', 'none', 'important');
            anc.style.setProperty('will-change', 'auto', 'important');
            anc.style.setProperty('z-index', '2147483640', 'important');
        });
        target.style.cssText = 'position:fixed!important;top:0!important;left:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;min-width:100vw!important;min-height:100vh!important;border:0!important;margin:0!important;padding:0!important;background:#000!important;z-index:2147483647!important;visibility:visible!important;opacity:1!important;display:block!important;object-fit:contain!important;';
        window.scrollTo(0, 0);
        window.dispatchEvent(new Event('resize'));
        return 'ISOLATED:' + target.tagName.toLowerCase();
    } catch(e) {
        return 'WAITING';
    }
})();
"""

private const val QUERY_WEB_VIDEO_STATE_JS = """
(function(){
    try {
        function findVid(doc) {
            if (!doc) return null;
            var v = doc.querySelector('video');
            if (v) return v;
            var fs = doc.querySelectorAll('iframe');
            for (var i = 0; i < fs.length; i++) {
                try {
                    var inner = findVid(fs[i].contentDocument);
                    if (inner) return inner;
                } catch(e) {}
            }
            return null;
        }
        var v = findVid(document);
        if (!v) return '';
        return JSON.stringify({
            paused: !!v.paused,
            muted: !!v.muted,
            cur: Number(v.currentTime || 0),
            dur: Number(v.duration || 0)
        });
    } catch(e) {
        return '';
    }
})();
"""

private fun buildWebVideoCommandJs(action: String, value: Double = 0.0): String = """
(function(){
    try {
        function findVid(doc) {
            if (!doc) return null;
            var v = doc.querySelector('video');
            if (v) return v;
            var fs = doc.querySelectorAll('iframe');
            for (var i = 0; i < fs.length; i++) {
                try {
                    var inner = findVid(fs[i].contentDocument);
                    if (inner) return inner;
                } catch(e) {}
            }
            return null;
        }
        var v = findVid(document);
        if (v) {
            if ('$action' === 'play') { v.play().catch(function(){}); return 'OK'; }
            if ('$action' === 'pause') { v.pause(); return 'OK'; }
            if ('$action' === 'toggle') { if (v.paused) v.play().catch(function(){}); else v.pause(); return 'OK'; }
            if ('$action' === 'seek') { v.currentTime = Math.max(0, $value); return 'OK'; }
            if ('$action' === 'seekDelta') { var d = (v.duration && isFinite(v.duration)) ? v.duration : 999999; v.currentTime = Math.min(d, Math.max(0, (v.currentTime || 0) + $value)); return 'OK'; }
            if ('$action' === 'mute') { v.muted = ${value > 0.5}; return 'OK'; }
        }
        // Best-effort postMessage to embedded player frames if cross-origin
        var frames = document.querySelectorAll('iframe');
        for (var j = 0; j < frames.length; j++) {
            try {
                frames[j].contentWindow.postMessage({ type: '$action', command: '$action', value: $value }, '*');
            } catch(e) {}
        }
        return 'NO_VIDEO';
    } catch(e) {
        return 'ERR';
    }
})();
"""

/**
 * Isolates the video player inside the loaded webpage fullscreen behind Senkron's own
 * touch-blocking control overlay (single-tap toggle controls, double-tap left/right ±10s,
 * bottom seek bar, play/pause, mute, reload, fullscreen).
 * If a human verification / CAPTCHA check appears, touch passthrough is unlocked automatically
 * so the user can complete it directly, and users can also toggle manual touch via the lock button.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebVideoSyncPlayer(
    room: Room,
    isFullscreen: Boolean,
    fullscreenLocked: Boolean = false,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val targetUrl = remember(room.mediaUrl) { WebEmbedHelper.unwrapWebPlayerUrl(room.mediaUrl) }
    var isLoading by remember(targetUrl) { mutableStateOf(true) }
    var isPlayerIsolated by remember(targetUrl) { mutableStateOf(false) }
    var isChallengeVisible by remember(targetUrl) { mutableStateOf(false) }
    var manualTouchEnabled by remember(targetUrl) { mutableStateOf(false) }
    var controlsVisible by remember(targetUrl) { mutableStateOf(true) }
    var isPlaying by remember(targetUrl) { mutableStateOf(false) }
    var isMuted by remember(targetUrl) { mutableStateOf(false) }
    var webResizeMode by remember(targetUrl) { mutableIntStateOf(0) }
    val inPip by PipController.inPip
    var localPosMs by remember(targetUrl) { mutableLongStateOf(0L) }
    var localDurMs by remember(targetUrl) { mutableLongStateOf(0L) }
    var sliderPosition by remember(targetUrl) { mutableFloatStateOf(0f) }
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var doubleTapSide by remember { mutableStateOf<DoubleTapSeekSide?>(null) }
    var doubleTapKey by remember { mutableIntStateOf(0) }
    var waitingTooLong by remember(targetUrl) { mutableStateOf(false) }

    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    fun exitCustomFullscreen() {
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        customFullscreenView = null
        if (isFullscreen) {
            onToggleFullscreen()
        }
    }

    BackHandler(enabled = customFullscreenView != null) {
        exitCustomFullscreen()
    }

    // Periodically isolate the player element (hide full website chrome) & poll video state
    LaunchedEffect(webViewRef, targetUrl) {
        while (true) {
            val wv = webViewRef
            if (wv != null && !manualTouchEnabled) {
                wv.evaluateJavascript(ISOLATE_PLAYER_JS) { raw ->
                    val status = raw?.trim('"').orEmpty()
                    when {
                        status == "CHALLENGE" -> {
                            isChallengeVisible = true
                            isPlayerIsolated = false
                        }
                        status.startsWith("ISOLATED") -> {
                            isChallengeVisible = false
                            isPlayerIsolated = true
                        }
                        else -> {
                            isChallengeVisible = false
                        }
                    }
                }
            }
            if (wv != null && !isDraggingSlider && !isChallengeVisible) {
                wv.evaluateJavascript(QUERY_WEB_VIDEO_STATE_JS) { raw ->
                    val jsonStr = runCatching {
                        val t = raw?.trim().orEmpty()
                        if (t.startsWith("\"")) JSONTokener(t).nextValue()?.toString().orEmpty() else t
                    }.getOrDefault("")
                    if (jsonStr.startsWith("{")) {
                        runCatching {
                            val obj = JSONObject(jsonStr)
                            isPlaying = !obj.optBoolean("paused", true)
                            isMuted = obj.optBoolean("muted", false)
                            val curSec = obj.optDouble("cur", 0.0)
                            val durSec = obj.optDouble("dur", 0.0)
                            if (curSec.isFinite() && curSec >= 0.0) {
                                localPosMs = (curSec * 1000.0).toLong()
                            }
                            if (durSec.isFinite() && durSec > 0.0) {
                                localDurMs = (durSec * 1000.0).toLong()
                                sliderPosition = (localPosMs.toFloat() / localDurMs.toFloat()).coerceIn(0f, 1f)
                            }
                        }
                    }
                }
            }
            delay(if (isPlayerIsolated) 750L else 950L)
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, isDraggingSlider, isPlayerIsolated) {
        if (controlsVisible && isPlaying && !isDraggingSlider && isPlayerIsolated) {
            delay(3500L)
            controlsVisible = false
        }
    }

    LaunchedEffect(targetUrl, isPlayerIsolated, isChallengeVisible, manualTouchEnabled) {
        waitingTooLong = false
        if (!isPlayerIsolated && !isChallengeVisible && !manualTouchEnabled) {
            delay(6500L)
            waitingTooLong = true
        }
    }

    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            val wv = webViewRef ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_PAUSE -> runCatching { wv.onPause() }
                Lifecycle.Event.ON_RESUME -> runCatching { wv.onResume() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        PipController.pauseActivePlayback = {
            webViewRef?.evaluateJavascript(buildWebVideoCommandJs("pause"), null)
            isPlaying = false
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (PipController.pauseActivePlayback != null) PipController.pauseActivePlayback = null
        }
    }

    val overlayLocked = !manualTouchEnabled && !isChallengeVisible && customFullscreenView == null

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        AndroidView(
            factory = { ctx ->
                val cm = runCatching { CookieManager.getInstance() }.getOrNull()
                cm?.setAcceptCookie(true)
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(android.graphics.Color.BLACK)
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        builtInZoomControls = false
                        displayZoomControls = false
                        mediaPlaybackRequiresUserGesture = false
                        setSupportMultipleWindows(true)
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    cm?.setAcceptThirdPartyCookies(this, true)
                    webChromeClient = object : WebChromeClient() {
                        override fun onCreateWindow(
                            view: WebView?,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: android.os.Message?
                        ): Boolean = false

                        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                            if (view == null) {
                                callback?.onCustomViewHidden()
                                return
                            }
                            customFullscreenView = view
                            customViewCallback = callback
                            if (!isFullscreen) onToggleFullscreen()
                        }

                        override fun onHideCustomView() {
                            customViewCallback = null
                            customFullscreenView = null
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(
                            view: WebView?,
                            url: String?,
                            favicon: android.graphics.Bitmap?
                        ) {
                            isLoading = true
                            isPlayerIsolated = false
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            isLoading = false
                            runCatching { CookieManager.getInstance()?.flush() }
                            view?.evaluateJavascript(ISOLATE_PLAYER_JS) { raw ->
                                val status = raw?.trim('"').orEmpty()
                                isChallengeVisible = status == "CHALLENGE"
                                isPlayerIsolated = status.startsWith("ISOLATED")
                            }
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val scheme = request?.url?.scheme?.lowercase(Locale.ROOT).orEmpty()
                            return scheme != "http" && scheme != "https"
                        }

                        override fun onReceivedSslError(
                            view: WebView?,
                            handler: SslErrorHandler?,
                            error: SslError?
                        ) {
                            handler?.cancel()
                            isLoading = false
                        }
                    }
                    webViewRef = this
                    loadUrl(targetUrl)
                }
            },
            update = { wv ->
                webViewRef = wv
                val current = wv.url.orEmpty()
                if (current.isNotEmpty() && current.substringBefore('#') != targetUrl.substringBefore('#')) {
                    isPlayerIsolated = false
                    isChallengeVisible = false
                    wv.loadUrl(targetUrl)
                }
            },
            onRelease = { wv ->
                runCatching { CookieManager.getInstance()?.flush() }
                runCatching {
                    wv.stopLoading()
                    wv.loadUrl("about:blank")
                    wv.destroy()
                }
                if (webViewRef === wv) {
                    webViewRef = null
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Always mask the website until ONLY the video player element is isolated fullscreen
        if (overlayLocked && !isPlayerIsolated) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {},
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 24.dp)
                ) {
                    CircularProgressIndicator(color = TealSync, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                    Text(
                        text = if (waitingTooLong) "Oynatıcı bekleniyor..." else "Oynatıcı hazırlanıyor...",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                    if (waitingTooLong) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(
                                color = CoralPrimary,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        manualTouchEnabled = true
                                    }
                                    .testTag("web_player_manual_open_button")
                            ) {
                                Text(
                                    text = "Sayfayı aç",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                            Surface(
                                color = Color(0xFF1F2633),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        waitingTooLong = false
                                        isLoading = true
                                        isPlayerIsolated = false
                                        webViewRef?.reload()
                                    }
                                    .testTag("web_player_wait_retry_button")
                            ) {
                                Text(
                                    text = "Yenile",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Permanent Senkron touch shield strictly above the isolated player (blocks direct touches to underlying WebView)
        if (overlayLocked && isPlayerIsolated) {
            PlayerTouchShield(
                canControl = true,
                onSingleTap = { controlsVisible = !controlsVisible },
                onDoubleTapSeek = { deltaMs, side ->
                    val deltaSec = deltaMs / 1000.0
                    webViewRef?.evaluateJavascript(buildWebVideoCommandJs("seekDelta", deltaSec), null)
                    localPosMs = (localPosMs + deltaMs).let { t ->
                        if (localDurMs > 0L) t.coerceIn(0L, localDurMs) else t.coerceAtLeast(0L)
                    }
                    if (localDurMs > 0L) {
                        sliderPosition = (localPosMs.toFloat() / localDurMs.toFloat()).coerceIn(0f, 1f)
                    }
                    doubleTapSide = side
                    doubleTapKey += 1
                },
                onDoubleTapCenter = {
                    val nextAction = if (isPlaying) "pause" else "play"
                    isPlaying = !isPlaying
                    webViewRef?.evaluateJavascript(buildWebVideoCommandJs(nextAction), null)
                }
            )
        }

        // Senkron Player Controls Overlay
        AnimatedVisibility(
            visible = overlayLocked && controlsVisible && isPlayerIsolated && !inPip,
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
                                Color(0x990B0E14),
                                Color(0x220B0E14),
                                Color(0xCC0B0E14)
                            )
                        )
                    )
            ) {
                // Top-left badge
                if (!isFullscreen) {
                    Surface(
                        color = Color(0xAA161B26),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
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
                                text = "WEB • ${room.playbackRate}x",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }

                // Centered single Play/Pause button (left/right ±10s handled via double-tap)
                PlayPauseButton(
                    isPlaying = isPlaying,
                    canControl = true,
                    onClick = {
                        val nextAction = if (isPlaying) "pause" else "play"
                        isPlaying = !isPlaying
                        webViewRef?.evaluateJavascript(buildWebVideoCommandJs(nextAction), null)
                        controlsVisible = true
                    },
                    modifier = Modifier.align(Alignment.Center).testTag("web_play_pause_button"),
                    size = 58.dp,
                    iconSize = 34.dp
                )

                if (isDraggingSlider) {
                    val dragPosMs = scrubFraction?.let { (it * localDurMs).toLong() } ?: localPosMs
                    SeekTimeIndicator(
                        text = MediaUrlParser.formatDuration(dragPosMs),
                        modifier = Modifier.align(Alignment.Center).offset(y = (-24).dp)
                    )
                }

                // Compact bottom seekbar & utilities hugging the bottom edge
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, bottom = 0.dp)
                ) {
                    SenkronSeekBar(
                        value = sliderPosition,
                        enabled = localDurMs > 0L,
                        onScrubChanged = { fraction ->
                            scrubFraction = fraction
                            isDraggingSlider = fraction != null
                            if (fraction != null) controlsVisible = true
                            if (fraction == null) scrubFraction = null
                        },
                        onSeekCommitted = { fraction ->
                            if (localDurMs > 0L) {
                                val target = (fraction * localDurMs).toLong().coerceIn(0L, localDurMs)
                                localPosMs = target
                                sliderPosition = fraction
                                webViewRef?.evaluateJavascript(buildWebVideoCommandJs("seek", target / 1000.0), null)
                            }
                        },
                        modifier = Modifier.testTag("web_seek_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${MediaUrlParser.formatDuration(localPosMs)} / ${MediaUrlParser.formatDuration(localDurMs)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = Color.White
                        )

                        Spacer(modifier = Modifier.weight(1f))

                        IconButton(
                            onClick = {
                                isMuted = !isMuted
                                webViewRef?.evaluateJavascript(buildWebVideoCommandJs("mute", if (isMuted) 1.0 else 0.0), null)
                            },
                            modifier = Modifier.testTag("web_mute_button")
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Sesi aç/kapat",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                isLoading = true
                                isPlayerIsolated = false
                                webViewRef?.reload()
                            },
                            modifier = Modifier.testTag("web_player_reload_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Yenile",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                webResizeMode = (webResizeMode + 1) % 3
                                val fit = when (webResizeMode) {
                                    1 -> "cover"
                                    2 -> "fill"
                                    else -> "contain"
                                }
                                webViewRef?.evaluateJavascript(
                                    "(function(){try{var v=document.querySelector('video');if(v){v.style.setProperty('object-fit','$fit','important');}}catch(e){}})();",
                                    null
                                )
                            },
                            modifier = Modifier.testTag("web_player_fit_button")
                        ) {
                            Icon(
                                imageVector = when (webResizeMode) {
                                    1 -> Icons.Rounded.CropFree
                                    2 -> Icons.Rounded.AspectRatio
                                    else -> Icons.Rounded.FitScreen
                                },
                                contentDescription = when (webResizeMode) {
                                    1 -> "Ekran modu: Doldur"
                                    2 -> "Ekran modu: Esnet"
                                    else -> "Ekran modu: Sığdır"
                                },
                                tint = if (webResizeMode == 0) Color.White else TealSync,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        IconButton(
                            onClick = { if (!fullscreenLocked) onToggleFullscreen() },
                            enabled = !fullscreenLocked,
                            modifier = Modifier.testTag("web_player_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                contentDescription = if (isFullscreen) "Tam ekrandan çık" else "Tam ekran",
                                tint = Color.White.copy(alpha = if (fullscreenLocked) 0.4f else 1f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }

        // Top-right compact touch-lock toggle (lets user complete verification/source tab only when needed)
        if (!inPip && customFullscreenView == null && (isChallengeVisible || manualTouchEnabled || (controlsVisible && isPlayerIsolated))) {
            Surface(
                color = if (manualTouchEnabled || isChallengeVisible) CoralPrimary else Color(0xAA0B0E14),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            ) {
                IconButton(
                    onClick = {
                        manualTouchEnabled = !manualTouchEnabled
                        if (!manualTouchEnabled) {
                            isChallengeVisible = false
                            controlsVisible = true
                        }
                    },
                    modifier = Modifier.testTag("web_player_touch_lock_button")
                ) {
                    Icon(
                        imageVector = if (manualTouchEnabled || isChallengeVisible) Icons.Rounded.Lock else Icons.Rounded.TouchApp,
                        contentDescription = if (manualTouchEnabled) "Oynatıcıyı kilitle" else "Doğrudan dokunmayı aç",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        DoubleTapSeekFeedbackOverlay(
            side = doubleTapSide,
            triggerKey = doubleTapKey,
            onDismiss = { doubleTapSide = null }
        )

        // HTML5 Fullscreen custom view host
        customFullscreenView?.let { fsView ->
            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        (fsView.parent as? ViewGroup)?.removeView(fsView)
                        addView(
                            fsView,
                            FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
