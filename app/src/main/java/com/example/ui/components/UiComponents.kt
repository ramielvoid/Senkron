package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.VideoSourceType
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralPrimaryContainer
import com.example.ui.theme.TealOnContainer
import com.example.ui.theme.TealSync
import com.example.ui.theme.TealSyncContainer
import com.example.ui.theme.VioletContainer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import com.example.ui.theme.VioletRoom
import kotlin.math.abs

@Composable
fun UserAvatar(
    displayName: String,
    photoUrl: String?,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val initials = displayName.trim()
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifBlank { "S" }

    if (!photoUrl.isNullOrBlank()) {
        AsyncImage(
            model = photoUrl,
            contentDescription = stringResource(R.string.cd_user_avatar),
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(VioletContainer)
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(listOf(CoralPrimary, VioletRoom))
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = if (size <= 28.dp) 10.sp else 12.sp
                ),
                color = Color.White
            )
        }
    }
}

@Composable
fun LiveSyncPill(
    isPlaying: Boolean,
    label: String? = null,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isPlaying) TealSyncContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val fgColor = if (isPlaying) TealOnContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val dotColor = if (isPlaying) TealSync else MaterialTheme.colorScheme.outline

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label ?: if (isPlaying) "OYNATILIYOR" else "DURAKLATILDI",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = fgColor,
                maxLines = 1
            )
        }
    }
}

@Composable
fun SourceTypeBadge(
    sourceType: VideoSourceType,
    modifier: Modifier = Modifier
) {
    val isYt = sourceType == VideoSourceType.YOUTUBE
    val bgColor = if (isYt) CoralPrimaryContainer else VioletContainer
    val fgColor = if (isYt) CoralPrimary else Color(0xFFB8B0FF)
    val icon = if (isYt) Icons.Rounded.PlayCircle else Icons.Rounded.Movie

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (isYt) "YouTube" else "Direkt",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = fgColor,
                maxLines = 1
            )
        }
    }
}

@Composable
fun SenkronSeekBar(
    value: Float,
    enabled: Boolean,
    onScrubChanged: ((Float?) -> Unit)? = null,
    onSeekCommitted: (Float) -> Unit,
    activeColor: Color = if (enabled) CoralPrimary else TealSync.copy(alpha = 0.72f),
    modifier: Modifier = Modifier
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val thumbEdgePaddingPx = with(LocalDensity.current) { 8.dp.toPx() }
    val latestValue by rememberUpdatedState(value.coerceIn(0f, 1f))
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnScrubChanged by rememberUpdatedState(onScrubChanged)
    val latestOnSeekCommitted by rememberUpdatedState(onSeekCommitted)

    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .onSizeChanged { size ->
                widthPx = size.width.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!latestEnabled) return@awaitEachGesture
                    down.consume()

                    fun xToFraction(x: Float): Float {
                        val usable = (widthPx - thumbEdgePaddingPx * 2f).coerceAtLeast(1f)
                        return ((x - thumbEdgePaddingPx) / usable).coerceIn(0f, 1f)
                    }

                    var currentFraction = xToFraction(down.position.x)
                    dragFraction = currentFraction
                    latestOnScrubChanged?.invoke(currentFraction)

                    var committed = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                committed = true
                                break
                            }
                            if (change.positionChanged()) {
                                change.consume()
                                val nextFraction = xToFraction(change.position.x)
                                if (abs(nextFraction - currentFraction) >= 0.0005f) {
                                    currentFraction = nextFraction
                                    dragFraction = nextFraction
                                    latestOnScrubChanged?.invoke(nextFraction)
                                }
                            }
                        }
                    } finally {
                        dragFraction = null
                        latestOnScrubChanged?.invoke(null)
                        if (committed) {
                            latestOnSeekCommitted(currentFraction)
                        }
                    }
                }
            }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
        ) {
            val isDraggingNow = dragFraction != null
            val drawFraction = (dragFraction ?: latestValue).coerceIn(0f, 1f)
            val trackHeight = if (isDraggingNow) 4.5.dp.toPx() else 3.5.dp.toPx()
            val thumbRadius = if (isDraggingNow) 8.5.dp.toPx() else 6.5.dp.toPx()
            val usableWidth = (size.width - thumbEdgePaddingPx * 2f).coerceAtLeast(1f)
            val centerY = size.height / 2f
            val trackTop = centerY - trackHeight / 2f
            val activeWidth = usableWidth * drawFraction
            val thumbCenterX = thumbEdgePaddingPx + activeWidth
            val activeColor = activeColor
            val inactiveColor = Color.White.copy(alpha = 0.28f)
            val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)

            // Inactive background track
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(thumbEdgePaddingPx, trackTop),
                size = Size(usableWidth, trackHeight),
                cornerRadius = radius
            )

            // Active progress track
            if (activeWidth > 0f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(thumbEdgePaddingPx, trackTop),
                    size = Size(activeWidth, trackHeight),
                    cornerRadius = radius
                )
            }

            // Soft drag halo
            if (isDraggingNow) {
                drawCircle(
                    color = activeColor.copy(alpha = 0.26f),
                    radius = 14.dp.toPx(),
                    center = Offset(thumbCenterX, centerY)
                )
            }

            // Crisp circular thumb
            drawCircle(
                color = activeColor,
                radius = thumbRadius,
                center = Offset(thumbCenterX, centerY)
            )
        }
    }
}
