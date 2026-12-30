package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

data class EmojiBurstEvent(
    val id: Long,
    val emoji: String
)

private data class BurstParticle(
    val startXFraction: Float,
    val swayAmplitudePx: Float,
    val swayFreq: Float,
    val swayPhase: Float,
    val driftXFraction: Float,
    val startYFraction: Float,
    val travelFraction: Float,
    val fontSizeSp: Float,
    val baseRotationDeg: Float,
    val spinDeg: Float,
    val delayFraction: Float,
    val lifeFraction: Float
)

@Composable
fun EmojiBurstOverlay(
    bursts: List<EmojiBurstEvent>,
    onBurstFinished: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        bursts.forEach { burst ->
            androidx.compose.runtime.key(burst.id) {
                SingleEmojiBurst(
                    burst = burst,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    onFinished = { onBurstFinished(burst.id) }
                )
            }
        }
    }
}

@Composable
private fun SingleEmojiBurst(
    burst: EmojiBurstEvent,
    widthPx: Float,
    heightPx: Float,
    onFinished: () -> Unit
) {
    val particles = remember(burst.id) {
        val rng = Random(burst.id)
        val count = 14
        List(count) { index ->
            // Spread across the viewport width with mild jitter so emojis cover the whole screen
            val slot = (index + 0.5f) / count.toFloat()
            val jitter = (rng.nextFloat() - 0.5f) * 0.14f
            BurstParticle(
                startXFraction = (slot + jitter).coerceIn(0.05f, 0.95f),
                swayAmplitudePx = 16f + rng.nextFloat() * 36f,
                swayFreq = 1.4f + rng.nextFloat() * 1.9f,
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                driftXFraction = (rng.nextFloat() - 0.5f) * 0.18f,
                startYFraction = 0.88f + rng.nextFloat() * 0.20f,
                travelFraction = 0.74f + rng.nextFloat() * 0.36f,
                fontSizeSp = 26f + rng.nextFloat() * 22f,
                baseRotationDeg = (rng.nextFloat() - 0.5f) * 26f,
                spinDeg = (rng.nextFloat() - 0.5f) * 52f,
                delayFraction = rng.nextFloat() * 0.20f,
                lifeFraction = 0.64f + rng.nextFloat() * 0.2f
            )
        }
    }

    val progress = remember(burst.id) { Animatable(0f) }

    LaunchedEffect(burst.id) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 2500, easing = LinearEasing)
        )
        onFinished()
    }

    val globalT = progress.value
    particles.forEach { p ->
        val localT = ((globalT - p.delayFraction) / p.lifeFraction).coerceIn(0f, 1f)
        if (localT > 0f && localT < 1f) {
            val easedUp = 1f - (1f - localT) * (1f - localT) * 0.65f
            val yFraction = p.startYFraction - (p.travelFraction * localT)
            val sway = sin((localT * p.swayFreq * 2f * PI.toFloat()) + p.swayPhase) * p.swayAmplitudePx
            val xPx = (p.startXFraction + p.driftXFraction * localT) * widthPx + sway
            val yPx = yFraction * heightPx

            val scale = when {
                localT < 0.16f -> {
                    val s = localT / 0.16f
                    0.3f + s * 0.92f // quick pop slightly past 1.0
                }
                localT < 0.28f -> {
                    val s = (localT - 0.16f) / 0.12f
                    1.22f - s * 0.22f // settle back to 1.0
                }
                else -> 1f + (localT - 0.28f) * 0.12f
            }

            val alpha = when {
                localT < 0.12f -> localT / 0.12f
                localT > 0.72f -> ((1f - localT) / 0.28f).coerceIn(0f, 1f)
                else -> 1f
            }

            val rotation = p.baseRotationDeg + (p.spinDeg * localT * easedUp)

            Text(
                text = burst.emoji,
                fontSize = p.fontSizeSp.sp,
                modifier = Modifier.graphicsLayer {
                    translationX = xPx - 28f
                    translationY = yPx - 28f
                    scaleX = scale
                    scaleY = scale
                    rotationZ = rotation
                    this.alpha = alpha
                }
            )
        }
    }
}
