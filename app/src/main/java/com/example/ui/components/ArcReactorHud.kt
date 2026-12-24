package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.JarvisState
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ArcReactorHud(
    modifier: Modifier = Modifier,
    size: Dp = 260.dp,
    accentColor: Color,
    state: JarvisState,
    audioLevel: Float, // 0.0f .. 1.0f
    isMuted: Boolean = false
) {
    val infiniteTransition = rememberInfiniteTransition(label = "ArcReactorTransitions")

    // Slow drift rotation for outer ring
    val outerRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 24000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "OuterRingRotation"
    )

    // Dynamic rotation speed based on state
    val speedMultiplier = when (state) {
        JarvisState.THINKING -> 4.0f
        JarvisState.SPEAKING -> 2.5f
        JarvisState.LISTENING -> 1.8f
        else -> 1.0f
    }

    val midRotationCW by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = (10000 / speedMultiplier).toInt(), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "MidRingRotationCW"
    )

    val midRotationCCW by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = (7000 / speedMultiplier).toInt(), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "MidRingRotationCCW"
    )

    // Center core pulsation
    val pulseGlow by infiniteTransition.animateFloat(
        initialValue = 0.8f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "CorePulse"
    )

    val activeColor = when {
        isMuted -> Color(0xFFFF3366)
        state == JarvisState.LISTENING -> Color(0xFF00FF88)
        state == JarvisState.THINKING -> Color(0xFFFFCC00)
        state == JarvisState.SPEAKING -> Color(0xFFFF6B00)
        else -> accentColor
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseRadius = this.size.minDimension / 2f * 0.90f
            val audioBoost = audioLevel * 14f

            // 1. Atmosphere Radial Glow
            val glowRadius = baseRadius * 0.85f * (if (state == JarvisState.SPEAKING) 1f + audioLevel * 0.3f else pulseGlow)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        activeColor.copy(alpha = if (state == JarvisState.SPEAKING) 0.35f else 0.18f),
                        activeColor.copy(alpha = 0.05f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = glowRadius
                ),
                radius = glowRadius,
                center = center
            )

            // 2. Corner Bracket Guides
            drawCornerBrackets(center, baseRadius * 1.05f, activeColor)

            // 3. Outer Thin Frame Rings
            drawCircle(
                color = activeColor.copy(alpha = 0.25f),
                radius = baseRadius,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(
                color = activeColor.copy(alpha = 0.15f),
                radius = baseRadius * 0.94f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            // 4. Outer 72 Graduated Ticks (Rotated with outerRotation)
            rotate(outerRotation, pivot = center) {
                drawTicks(center, baseRadius, activeColor)
            }

            // 5. Middle Dynamic Arcs (CW & CCW)
            rotate(midRotationCW, pivot = center) {
                drawConcentricArcs(center, baseRadius * 0.82f, activeColor, true, audioBoost)
            }
            rotate(midRotationCCW, pivot = center) {
                drawConcentricArcs(center, baseRadius * 0.68f, activeColor.copy(alpha = 0.7f), false, audioBoost)
            }

            // 6. Reactive Voice Audio Spikes Ring
            drawAudioSpikes(center, baseRadius * 0.52f, activeColor, audioLevel)

            // 7. Inner Core Housing Ring
            val innerRadius = baseRadius * 0.36f + (audioLevel * 4f)
            drawCircle(
                color = activeColor.copy(alpha = 0.4f),
                radius = innerRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
            drawCircle(
                color = activeColor.copy(alpha = 0.15f),
                radius = innerRadius * 0.8f,
                center = center,
                style = Fill
            )

            // 8. Core Geometric Crystal Triangle
            rotate(midRotationCW * 0.5f, pivot = center) {
                drawCoreTriangle(center, innerRadius * 0.65f * pulseGlow, activeColor)
            }

            // 9. Central Pure White Power Core
            val corePointRadius = 5.dp.toPx() + (audioLevel * 4f)
            drawCircle(
                color = Color.White,
                radius = corePointRadius,
                center = center
            )
            drawCircle(
                color = activeColor,
                radius = corePointRadius * 1.6f,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
    }
}

private fun DrawScope.drawCornerBrackets(center: Offset, radius: Float, color: Color) {
    val len = radius * 0.12f
    val strokeWidth = 1.5.dp.toPx()
    val offsets = listOf(
        Pair(1, 1), Pair(-1, 1), Pair(1, -1), Pair(-1, -1)
    )
    for ((dx, dy) in offsets) {
        val px = center.x + dx * radius
        val py = center.y + dy * radius
        drawLine(
            color = color.copy(alpha = 0.45f),
            start = Offset(px, py),
            end = Offset(px - dx * len, py),
            strokeWidth = strokeWidth
        )
        drawLine(
            color = color.copy(alpha = 0.45f),
            start = Offset(px, py),
            end = Offset(px, py - dy * len),
            strokeWidth = strokeWidth
        )
    }
}

private fun DrawScope.drawTicks(center: Offset, radius: Float, color: Color) {
    val totalTicks = 72
    val majorLen = radius * 0.08f
    val minorLen = radius * 0.04f

    for (i in 0 until totalTicks) {
        val angle = Math.toRadians((i * (360.0 / totalTicks)))
        val isMajor = i % 6 == 0
        val isMedium = i % 3 == 0
        val len = if (isMajor) majorLen else if (isMedium) minorLen * 1.5f else minorLen
        val alpha = if (isMajor) 0.65f else if (isMedium) 0.4f else 0.2f
        val stroke = if (isMajor) 1.8.dp.toPx() else 1.dp.toPx()

        val rInner = radius - len
        val rOuter = radius
        val startX = center.x + (cos(angle) * rInner).toFloat()
        val startY = center.y + (sin(angle) * rInner).toFloat()
        val endX = center.x + (cos(angle) * rOuter).toFloat()
        val endY = center.y + (sin(angle) * rOuter).toFloat()

        drawLine(
            color = color.copy(alpha = alpha),
            start = Offset(startX, startY),
            end = Offset(endX, endY),
            strokeWidth = stroke
        )
    }
}

private fun DrawScope.drawConcentricArcs(
    center: Offset,
    radius: Float,
    color: Color,
    clockwise: Boolean,
    audioBoost: Float
) {
    val stroke = Stroke(width = (2.dp.toPx() + (audioBoost * 0.1f)), cap = StrokeCap.Round)
    val rect = Size(radius * 2, radius * 2)
    val topLeft = Offset(center.x - radius, center.y - radius)

    // Segment 1
    drawArc(
        color = color.copy(alpha = 0.8f),
        startAngle = if (clockwise) 15f else 180f,
        sweepAngle = 75f,
        useCenter = false,
        topLeft = topLeft,
        size = rect,
        style = stroke
    )
    // Segment 2
    drawArc(
        color = color.copy(alpha = 0.6f),
        startAngle = if (clockwise) 135f else 300f,
        sweepAngle = 65f,
        useCenter = false,
        topLeft = topLeft,
        size = rect,
        style = stroke
    )
    // Segment 3
    drawArc(
        color = color.copy(alpha = 0.4f),
        startAngle = if (clockwise) 240f else 60f,
        sweepAngle = 80f,
        useCenter = false,
        topLeft = topLeft,
        size = rect,
        style = stroke
    )
}

private fun DrawScope.drawAudioSpikes(
    center: Offset,
    radius: Float,
    color: Color,
    audioLevel: Float
) {
    val count = 36
    val maxH = radius * (0.12f + audioLevel * 0.45f)

    for (i in 0 until count) {
        val angle = Math.toRadians((i * (360.0 / count)))
        val h = maxH * (0.25f + 0.75f * ((sin(i * 1.3f) + 1f) / 2f))
        val rOut = radius + h

        val startX = center.x + (cos(angle) * radius).toFloat()
        val startY = center.y + (sin(angle) * radius).toFloat()
        val endX = center.x + (cos(angle) * rOut).toFloat()
        val endY = center.y + (sin(angle) * rOut).toFloat()

        drawLine(
            color = color.copy(alpha = (0.25f + audioLevel * 0.65f).coerceIn(0f, 1f)),
            start = Offset(startX, startY),
            end = Offset(endX, endY),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawCoreTriangle(center: Offset, radius: Float, color: Color) {
    val path = Path().apply {
        val angles = listOf(270.0, 30.0, 150.0) // Triangle points
        for ((idx, deg) in angles.withIndex()) {
            val rad = Math.toRadians(deg)
            val px = center.x + (cos(rad) * radius).toFloat()
            val py = center.y + (sin(rad) * radius).toFloat()
            if (idx == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }

    drawPath(
        path = path,
        color = color.copy(alpha = 0.35f),
        style = Fill
    )
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = 1.5.dp.toPx())
    )
}
