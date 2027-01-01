package com.example.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CoralPrimary

@Composable
fun PlayPauseButton(
    isPlaying: Boolean,
    canControl: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 58.dp,
    iconSize: Dp = 40.dp
) {
    val color = if (canControl) CoralPrimary else Color.White.copy(alpha = 0.25f)
    Box(
        modifier = modifier
            .size(size)
            .clickable(enabled = canControl, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(iconSize)) {
            if (isPlaying) {
                val barWidth = this.size.width * 0.2f
                val barHeight = this.size.height * 0.72f
                val gap = this.size.width * 0.22f
                val total = barWidth * 2 + gap
                val left = (this.size.width - total) / 2f
                val top = (this.size.height - barHeight) / 2f
                drawRoundRect(
                    color = color,
                    topLeft = androidx.compose.ui.geometry.Offset(left, top),
                    size = androidx.compose.ui.geometry.Size(barWidth, barHeight),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f, barWidth / 2f)
                )
                drawRoundRect(
                    color = color,
                    topLeft = androidx.compose.ui.geometry.Offset(left + barWidth + gap, top),
                    size = androidx.compose.ui.geometry.Size(barWidth, barHeight),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f, barWidth / 2f)
                )
            } else {
                val w = this@Canvas.size.width * 0.72f
                val h = this@Canvas.size.height * 0.78f
                val left = (this@Canvas.size.width - w) / 2f
                val top = (this@Canvas.size.height - h) / 2f
                val ax = left
                val ay = top
                val bx = left + w
                val by = top + h / 2f
                val cx = left
                val cy = top + h
                val r = this@Canvas.size.minDimension * 0.12f
                fun off(x1: Float, y1: Float, x2: Float, y2: Float): androidx.compose.ui.geometry.Offset {
                    val dx = x2 - x1
                    val dy = y2 - y1
                    val len = kotlin.math.hypot(dx, dy)
                    val t = (r.coerceAtMost(len / 2f)) / len
                    return androidx.compose.ui.geometry.Offset(x1 + dx * t, y1 + dy * t)
                }
                val aToB = off(ax, ay, bx, by)
                val aToC = off(ax, ay, cx, cy)
                val bToA = off(bx, by, ax, ay)
                val bToC = off(bx, by, cx, cy)
                val cToA = off(cx, cy, ax, ay)
                val cToB = off(cx, cy, bx, by)
                val path = Path().apply {
                    moveTo(aToB.x, aToB.y)
                    quadraticBezierTo(ax, ay, aToC.x, aToC.y)
                    lineTo(cToA.x, cToA.y)
                    quadraticBezierTo(cx, cy, cToB.x, cToB.y)
                    lineTo(bToC.x, bToC.y)
                    quadraticBezierTo(bx, by, bToA.x, bToA.y)
                    close()
                }
                drawPath(
                    path = path,
                    color = color,
                    style = androidx.compose.ui.graphics.drawscope.Fill
                )
            }
        }
    }
}