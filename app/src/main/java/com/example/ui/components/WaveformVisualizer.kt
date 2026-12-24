package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sin

/**
 * Displays live microphone RMS level while listening and an animated cadence indicator
 * while TTS speech output is active.
 */
@Composable
fun WaveformVisualizer(
    modifier: Modifier = Modifier,
    height: Dp = 28.dp,
    barCount: Int = 32,
    audioLevel: Float, // 0.0f .. 1.0f
    accentColor: Color,
    isMuted: Boolean = false
) {
    val safeBarCount = barCount.coerceAtLeast(2)
    val infiniteTransition = rememberInfiniteTransition(label = "WaveformAnim")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "WavePhase"
    )

    val a11yLabel = when {
        isMuted -> "Audio visualizer muted"
        audioLevel > 0.1f -> "Audio visualizer active"
        else -> "Audio visualizer idle"
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = a11yLabel }
    ) {
        val totalWidth = size.width
        val maxHeight = size.height
        val barWidth = (totalWidth / safeBarCount) * 0.65f
        val gap = (totalWidth - (barWidth * safeBarCount)) / (safeBarCount - 1)
        val mid = (safeBarCount - 1) / 2.0f
        val clampedLevel = audioLevel.coerceIn(0f, 1f)

        for (i in 0 until safeBarCount) {
            val x = i * (barWidth + gap)
            val centerDist = 1.0f - (abs(i - mid) / mid)
            val bellHump = (centerDist * centerDist).coerceIn(0.1f, 1f)

            val idleWave = (sin(phase + i * 0.35f) + 1f) / 2f
            val baseH = if (isMuted) 3.dp.toPx() else (4.dp.toPx() + idleWave * 4.dp.toPx())

            val dynamicH = if (isMuted) {
                baseH
            } else {
                baseH + (clampedLevel * (maxHeight - baseH) * bellHump * (0.6f + idleWave * 0.4f))
            }.coerceIn(2.dp.toPx(), maxHeight)

            val y = (maxHeight - dynamicH) / 2f

            val color = when {
                isMuted -> Color(0xFFFF3366).copy(alpha = 0.5f)
                clampedLevel > 0.1f -> accentColor.copy(alpha = (0.4f + bellHump * 0.6f).coerceIn(0f, 1f))
                else -> accentColor.copy(alpha = (0.2f + bellHump * 0.25f).coerceIn(0f, 1f))
            }

            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barWidth, dynamicH),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )
        }
    }
}
