package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.JarvisState
import com.example.ui.theme.BorderBright
import com.example.ui.theme.BorderDim
import com.example.ui.theme.HologramDark
import com.example.ui.theme.TextHoloCyan
import com.example.ui.theme.TextHoloDim
import com.example.ui.theme.TextHoloWhite

@Composable
fun CommandInputBar(
    modifier: Modifier = Modifier,
    state: JarvisState,
    isMuted: Boolean,
    accentColor: Color,
    onSendCommand: (String) -> Unit,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onToggleMute: () -> Unit,
    onInterrupt: () -> Unit,
    onExecuteProtocol: (String) -> Unit
) {
    var textInput by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val scrollState = rememberScrollState()

    val infiniteTransition = rememberInfiniteTransition(label = "MicHalo")
    val micPulse by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "MicPulseAnim"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        // Quick Action Protocol Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ProtocolChip("DIAGNOSTICS", "STATUS", accentColor, onExecuteProtocol)
            ProtocolChip("SECURITY SWEEP", "SECURITY", Color(0xFFFF9500), onExecuteProtocol)
            ProtocolChip("MORNING BRIEF", "BRIEFING", Color(0xFF00FF88), onExecuteProtocol)
            ProtocolChip("WEATHER RADAR", "WEATHER", accentColor, onExecuteProtocol)
            ProtocolChip("MEMORY BANK", "MEMORY", Color(0xFFB042FF), onExecuteProtocol)
            ProtocolChip("PURGE LOGS", "CLEAR_LOGS", Color(0xFFFF2A4A), onExecuteProtocol)
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Command Bar + Voice Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Text Input
            OutlinedTextField(
                value = textInput,
                onValueChange = { textInput = it },
                modifier = Modifier
                    .weight(1f)
                    .testTag("command_input_field"),
                placeholder = {
                    Text(
                        text = if (state == JarvisState.LISTENING) "Listening for command..." else "Enter command or speak...",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = TextHoloDim
                    )
                },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = TextHoloWhite
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = BorderDim,
                    focusedContainerColor = HologramDark,
                    unfocusedContainerColor = HologramDark.copy(alpha = 0.5f),
                    cursorColor = accentColor
                ),
                shape = RoundedCornerShape(8.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (textInput.isNotBlank()) {
                            onSendCommand(textInput)
                            textInput = ""
                            focusManager.clearFocus()
                        }
                    }
                ),
                trailingIcon = {
                    if (textInput.isNotBlank()) {
                        IconButton(
                            onClick = {
                                onSendCommand(textInput)
                                textInput = ""
                                focusManager.clearFocus()
                            },
                            modifier = Modifier.testTag("send_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send Command",
                                tint = accentColor
                            )
                        }
                    }
                }
            )

            Spacer(modifier = Modifier.width(8.dp))

            // Interrupt Button (active when speaking)
            if (state == JarvisState.SPEAKING) {
                IconButton(
                    onClick = onInterrupt,
                    modifier = Modifier
                        .size(46.dp)
                        .background(Color(0xFF22000A), CircleShape)
                        .border(1.5.dp, Color(0xFFFF3366), CircleShape)
                        .testTag("interrupt_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.StopCircle,
                        contentDescription = "Stop Speech",
                        tint = Color(0xFFFF3366),
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
            }

            // Mute Button
            IconButton(
                onClick = onToggleMute,
                modifier = Modifier
                    .size(46.dp)
                    .background(HologramDark, CircleShape)
                    .border(1.dp, if (isMuted) Color(0xFFFF3366) else BorderDim, CircleShape)
                    .testTag("mute_toggle_button")
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                    contentDescription = "Toggle Mute",
                    tint = if (isMuted) Color(0xFFFF3366) else TextHoloCyan,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Main Voice Button (Tap to talk or Hold to talk)
            val isListening = state == JarvisState.LISTENING
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(52.dp)
                    .scale(if (isListening) micPulse else 1f)
                    .background(
                        color = when {
                            isMuted -> Color(0xFF22000A)
                            isListening -> Color(0xFF003822)
                            else -> accentColor.copy(alpha = 0.2f)
                        },
                        shape = CircleShape
                    )
                    .border(
                        width = if (isListening) 2.dp else 1.5.dp,
                        color = when {
                            isMuted -> Color(0xFFFF3366)
                            isListening -> Color(0xFF00FF88)
                            else -> accentColor
                        },
                        shape = CircleShape
                    )
                    .pointerInput(isMuted) {
                        detectTapGestures(
                            onPress = {
                                if (!isMuted) {
                                    onStartListening()
                                    tryAwaitRelease()
                                    onStopListening()
                                }
                            },
                            onTap = {
                                if (!isMuted) {
                                    if (isListening) onStopListening() else onStartListening()
                                }
                            }
                        )
                    }
                    .testTag("voice_listen_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = "Voice Input",
                    tint = when {
                        isMuted -> Color(0xFFFF3366)
                        isListening -> Color(0xFF00FF88)
                        else -> accentColor
                    },
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

@Composable
fun ProtocolChip(
    name: String,
    protocolKey: String,
    color: Color,
    onClick: (String) -> Unit
) {
    Box(
        modifier = Modifier
            .background(HologramDark, RoundedCornerShape(4.dp))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
            .clickable { onClick(protocolKey) }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = "▸ $name",
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}
