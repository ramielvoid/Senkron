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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.Room
import com.example.data.WebEmbedHelper
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TealSync
import java.util.Locale

/**
 * Embedded web-page player that hosts the site's own video player directly inside the
 * Senkron room viewport (matching YouTubeSyncPlayer's inline & fullscreen shell).
 * Preserves verification cookies, blocks popup tabs & non-web schemes, cancels SSL errors,
 * and supports HTML5 custom fullscreen views.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebVideoSyncPlayer(
    room: Room,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val targetUrl = remember(room.mediaUrl) { WebEmbedHelper.unwrapWebPlayerUrl(room.mediaUrl) }
    var isLoading by remember(targetUrl) { mutableStateOf(true) }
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
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Box(
        modifier = modifier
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
                        ): Boolean {
                            // Block popup ad tabs from hijacking the room player
                            return false
                        }

                        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                            if (view == null) {
                                callback?.onCustomViewHidden()
                                return
                            }
                            customFullscreenView = view
                            customViewCallback = callback
                            if (!isFullscreen) {
                                onToggleFullscreen()
                            }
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
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            isLoading = false
                            runCatching { CookieManager.getInstance()?.flush() }
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val scheme = request?.url?.scheme?.lowercase(Locale.ROOT).orEmpty()
                            // Allow http/https navigation inside player; block intent://, market:// etc.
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

        // HTML5 Fullscreen custom view host (when user clicks fullscreen inside the site's player)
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

        // Top-left compact badge
        if (!isFullscreen && customFullscreenView == null) {
            Surface(
                color = Color(0xAA0B0E14),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = TealSync,
                            strokeWidth = 1.8.dp,
                            modifier = Modifier.size(12.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = null,
                            tint = TealSync,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = if (isLoading) "Yükleniyor..." else "Web Oynatıcı",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White
                    )
                }
            }
        }

        // Top-right compact Senkron controls (focus player, reload, fullscreen)
        if (customFullscreenView == null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            ) {
                Surface(
                    color = Color(0xAA0B0E14),
                    shape = CircleShape
                ) {
                    IconButton(
                        onClick = {
                            webViewRef?.evaluateJavascript(
                                """
                                (function(){
                                    try {
                                        var target = document.querySelector('video, iframe[src*="player"], iframe[src*="embed"], iframe[src*="rapid"], iframe[src*="close"], iframe');
                                        if (target && target.scrollIntoView) {
                                            target.scrollIntoView({ behavior: 'smooth', block: 'center' });
                                        }
                                    } catch(e) {}
                                })();
                                """.trimIndent(),
                                null
                            )
                        },
                        modifier = Modifier.testTag("web_player_focus_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CenterFocusStrong,
                            contentDescription = "Oynatıcıya odakla",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Surface(
                    color = Color(0xAA0B0E14),
                    shape = CircleShape
                ) {
                    IconButton(
                        onClick = {
                            isLoading = true
                            webViewRef?.reload()
                        },
                        modifier = Modifier.testTag("web_player_reload_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Sayfayı yenile",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Surface(
                    color = Color(0xAA0B0E14),
                    shape = CircleShape
                ) {
                    IconButton(
                        onClick = onToggleFullscreen,
                        modifier = Modifier.testTag("web_player_fullscreen_button")
                    ) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            contentDescription = if (isFullscreen) "Tam ekrandan çık" else "Tam ekran",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}
