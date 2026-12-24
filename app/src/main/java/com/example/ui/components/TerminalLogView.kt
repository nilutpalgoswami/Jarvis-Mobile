package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.LogItem
import com.example.ui.theme.BorderDim
import com.example.ui.theme.HologramDark
import com.example.ui.theme.TextHoloCyan
import com.example.ui.theme.TextHoloDim
import com.example.ui.theme.TextHoloMed
import com.example.ui.theme.TextHoloWhite

@Composable
fun TerminalLogView(
    modifier: Modifier = Modifier,
    logs: List<LogItem>,
    accentColor: Color,
    onClearLogs: () -> Unit
) {
    val listState = rememberLazyListState()

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            listState.animateScrollToItem(logs.size - 1)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(HologramDark.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
            .border(1.dp, BorderDim, RoundedCornerShape(6.dp))
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(accentColor, RoundedCornerShape(3.dp))
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "◈ QUANTUM TERMINAL LOG",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                }
                IconButton(
                    onClick = onClearLogs,
                    modifier = Modifier.testTag("clear_logs_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = "Clear Terminal Logs",
                        tint = TextHoloDim,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(BorderDim.copy(alpha = 0.5f))
            )
            Spacer(modifier = Modifier.height(4.dp))

            // Chronological log entries (oldest top -> newest bottom)
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("terminal_log_list"),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                if (logs.isEmpty()) {
                    item {
                        Text(
                            text = "Awaiting input telemetry...",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = TextHoloDim,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                } else {
                    items(logs, key = { it.id }) { log ->
                        TerminalLogRow(log, accentColor)
                    }
                }
            }
        }
    }
}

@Composable
fun TerminalLogRow(log: LogItem, accentColor: Color) {
    val tagColor = when (log.tag) {
        "SYS" -> accentColor
        "USER" -> Color.White
        "JARVIS" -> Color(0xFF00FF88)
        "MEM" -> Color(0xFFFF9500)
        "WARN", "ALERT", "API_ERR" -> Color(0xFFFF2A4A)
        "API_INFO" -> Color(0xFFFFCC00)
        else -> TextHoloCyan
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = log.timestamp,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            color = TextHoloDim,
            modifier = Modifier.width(50.dp)
        )
        Text(
            text = "[${log.tag}]",
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = tagColor,
            modifier = Modifier.widthIn(min = 64.dp).padding(end = 4.dp)
        )
        Text(
            text = log.message,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = if (log.isJarvis) TextHoloWhite else TextHoloMed,
            modifier = Modifier.weight(1f)
        )
    }
}
