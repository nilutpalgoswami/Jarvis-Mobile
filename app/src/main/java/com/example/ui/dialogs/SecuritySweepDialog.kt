package com.example.ui.dialogs

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.ui.theme.BorderDim
import com.example.ui.theme.DeepVoid
import com.example.ui.theme.HologramDark
import com.example.ui.theme.TextHoloCyan
import com.example.ui.theme.TextHoloDim
import com.example.ui.theme.TextHoloWhite
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SecuritySweepDialog(
    accentColor: Color,
    onDismiss: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "RadarSweep")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "RadarAngle"
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = DeepVoid,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.5.dp, Color(0xFFFF9500), RoundedCornerShape(12.dp))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = Color(0xFFFF9500),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "SECURITY PERIMETER SWEEP",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFF9500)
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = TextHoloDim
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Radar Canvas
                Box(
                    modifier = Modifier.size(110.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(110.dp)) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = size.minDimension / 2f * 0.9f

                        // Circles
                        drawCircle(color = Color(0xFFFF9500).copy(alpha = 0.2f), radius = radius, style = Stroke(1.dp.toPx()))
                        drawCircle(color = Color(0xFFFF9500).copy(alpha = 0.3f), radius = radius * 0.65f, style = Stroke(1.dp.toPx()))
                        drawCircle(color = Color(0xFFFF9500).copy(alpha = 0.4f), radius = radius * 0.3f, style = Stroke(1.dp.toPx()))

                        // Crosshair
                        drawLine(color = Color(0xFFFF9500).copy(alpha = 0.3f), start = Offset(center.x, 0f), end = Offset(center.x, size.height), strokeWidth = 1.dp.toPx())
                        drawLine(color = Color(0xFFFF9500).copy(alpha = 0.3f), start = Offset(0f, center.y), end = Offset(size.width, center.y), strokeWidth = 1.dp.toPx())

                        // Radar beam
                        val rad = Math.toRadians(sweepAngle.toDouble())
                        val targetX = center.x + (cos(rad) * radius).toFloat()
                        val targetY = center.y + (sin(rad) * radius).toFloat()
                        drawLine(
                            color = Color(0xFFFF9500),
                            start = center,
                            end = Offset(targetX, targetY),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Diagnostic Checklist
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(HologramDark, RoundedCornerShape(8.dp))
                        .border(1.dp, BorderDim, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CheckRow("NEURAL FIREWALL", "PASS (ACTIVE)")
                    CheckRow("BIOMETRIC ACCESS", "AUTHORIZED")
                    CheckRow("TELEMETRY SENSORS", "CALIBRATED")
                    CheckRow("MEMORY INTEGRITY", "0 BREACHES")
                    CheckRow("NETWORK THREAT LEVEL", "LOW / SECURED")
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF9500))
                ) {
                    Text(
                        text = "PERIMETER SECURED",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black
                    )
                }
            }
        }
    }
}

@Composable
fun CheckRow(name: String, status: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "▸ $name",
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            color = TextHoloCyan
        )
        Text(
            text = status,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF00FF88)
        )
    }
}
