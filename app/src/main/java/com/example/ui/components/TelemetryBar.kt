package com.example.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.TelemetryData
import com.example.ui.theme.BorderDim
import com.example.ui.theme.TechPanel
import com.example.ui.theme.TextHoloDim
import com.example.ui.theme.TextHoloWhite

@Composable
fun TelemetryBar(
    modifier: Modifier = Modifier,
    telemetry: TelemetryData,
    accentColor: Color
) {
    val batteryVal = telemetry.batteryPct?.let { "$it%" } ?: "N/A"
    val batterySub = when {
        telemetry.isCharging -> "CHG"
        telemetry.batteryTemp != null -> "${telemetry.batteryTemp.toInt()}°C"
        else -> "--"
    }
    val batteryColor = if (telemetry.batteryPct != null && telemetry.batteryPct < 20) {
        Color(0xFFFF2A4A)
    } else {
        accentColor
    }

    val ramVal = telemetry.memoryUsagePct?.let { "$it%" } ?: "N/A"
    val ramSub = telemetry.memoryUsedMb?.let { "${it}MB" } ?: "--"
    val ramColor = if (telemetry.memoryUsagePct != null && telemetry.memoryUsagePct > 80) {
        Color(0xFFFF9500)
    } else {
        accentColor
    }

    val storageVal = telemetry.storageFreeGb?.let { "${it.toInt()}GB" } ?: "N/A"

    val linkColor = when (telemetry.networkStatus) {
        "OFFLINE" -> Color(0xFFFF9500)
        "UNKNOWN" -> TextHoloDim
        else -> if (telemetry.isNetworkValidated) Color(0xFF00FF88) else accentColor
    }
    val linkLabel = when (telemetry.networkStatus) {
        "CELLULAR" -> "CELL"
        "ETHERNET" -> "ETH"
        "BLUETOOTH" -> "BT"
        "CONNECTED" -> "NET"
        else -> telemetry.networkStatus
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TelemetryChip(
            label = "PWR",
            value = batteryVal,
            sub = batterySub,
            color = batteryColor,
            modifier = Modifier.weight(1f)
        )
        TelemetryChip(
            label = "RAM",
            value = ramVal,
            sub = ramSub,
            color = ramColor,
            modifier = Modifier.weight(1f)
        )
        TelemetryChip(
            label = "STOR",
            value = storageVal,
            sub = if (telemetry.storageFreeGb != null) "FREE" else "--",
            color = accentColor,
            modifier = Modifier.weight(1f)
        )
        TelemetryChip(
            label = "LINK",
            value = linkLabel,
            sub = telemetry.uptimeFormatted,
            color = linkColor,
            modifier = Modifier.weight(1.1f)
        )
    }
}

@Composable
fun TelemetryChip(
    label: String,
    value: String,
    sub: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(TechPanel.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
            .border(1.dp, BorderDim, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Column(horizontalAlignment = Alignment.Start) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextHoloDim,
                    maxLines = 1
                )
                Text(
                    text = sub,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.sp,
                    color = color.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = TextHoloWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
