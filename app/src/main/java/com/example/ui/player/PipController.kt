package com.example.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.mutableStateOf
import androidx.media3.ui.AspectRatioFrameLayout

/**
 * Small bridge between MainActivity (PiP lifecycle + remote action) and the Compose player UI.
 */
object PipController {
    @Volatile
    var hasActiveVideo: Boolean = false

    @Volatile
    var togglePlayPause: (() -> Unit)? = null

    @Volatile
    var enteringPip: Boolean = false

    @Volatile
    var isPlaying: Boolean = false

    @Volatile
    var stopPlayback: (() -> Unit)? = null

    @Volatile
    var pauseActivePlayback: (() -> Unit)? = null

    val inPip = mutableStateOf(false)

    fun toggleFromPip() {
        togglePlayPause?.invoke()
    }
}

internal fun Context.findPlayerActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

internal fun Context.isInPipWindow(): Boolean =
    PipController.inPip.value ||
        PipController.enteringPip ||
        findPlayerActivity()?.isInPictureInPictureMode == true

internal fun nextResizeMode(current: Int): Int = when (current) {
    AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
}
