package com.example.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

enum class DoubleTapSeekSide {
    BACKWARD,
    FORWARD
}

/**
 * Full-viewport touch shield that sits strictly above the underlying player view,
 * blocking accidental direct touches while supporting:
 * - Single tap: toggle Senkron controls overlay
 * - Double tap left (40%): rewind 10s
 * - Double tap right (40%): forward 10s
 * - Double tap center (20%): toggle play/pause
 */
@Composable
fun PlayerTouchShield(
    canControl: Boolean,
    onSingleTap: () -> Unit,
    onDoubleTapSeek: (deltaMs: Long, side: DoubleTapSeekSide) -> Unit,
    onDoubleTapCenter: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val latestCanControl by rememberUpdatedState(canControl)
    val latestOnSingleTap by rememberUpdatedState(onSingleTap)
    val latestOnDoubleTapSeek by rememberUpdatedState(onDoubleTapSeek)
    val latestOnDoubleTapCenter by rememberUpdatedState(onDoubleTapCenter)

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { latestOnSingleTap() },
                    onDoubleTap = { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val ratio = offset.x / w
                        when {
                            ratio < 0.40f -> {
                                if (latestCanControl) {
                                    latestOnDoubleTapSeek(-10_000L, DoubleTapSeekSide.BACKWARD)
                                } else {
                                    latestOnSingleTap()
                                }
                            }
                            ratio > 0.60f -> {
                                if (latestCanControl) {
                                    latestOnDoubleTapSeek(10_000L, DoubleTapSeekSide.FORWARD)
                                } else {
                                    latestOnSingleTap()
                                }
                            }
                            else -> {
                                if (latestCanControl) {
                                    latestOnDoubleTapCenter()
                                } else {
                                    latestOnSingleTap()
                                }
                            }
                        }
                    }
                )
            }
    )
}

/**
 * Brief animated feedback pill shown on the left or right edge after a double-tap seek.
 */
@Composable
fun DoubleTapSeekFeedbackOverlay(
    side: DoubleTapSeekSide?,
    triggerKey: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(side, triggerKey) {
        if (side != null) {
            delay(750L)
            onDismiss()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = side == DoubleTapSeekSide.BACKWARD,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 26.dp)
        ) {
            Surface(
                color = Color(0xBB0B0E14),
                shape = RoundedCornerShape(999.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FastRewind,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "-10 sn",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = side == DoubleTapSeekSide.FORWARD,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 26.dp)
        ) {
            Surface(
                color = Color(0xBB0B0E14),
                shape = RoundedCornerShape(999.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "+10 sn",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                    Icon(
                        imageVector = Icons.Rounded.FastForward,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
