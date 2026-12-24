package com.example.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.model.HudTheme
import com.example.ui.theme.BorderDim
import com.example.ui.theme.DeepVoid
import com.example.ui.theme.HologramDark
import com.example.ui.theme.TextHoloCyan
import com.example.ui.theme.TextHoloDim
import com.example.ui.theme.TextHoloWhite
import java.util.Locale

@Composable
fun SettingsDrawer(
    assistantName: String,
    userName: String,
    currentTheme: HudTheme,
    ttsPitch: Float,
    ttsRate: Float,
    isApiKeyPresent: Boolean,
    onSaveIdentity: (String, String) -> Unit,
    onSelectTheme: (HudTheme) -> Unit,
    onSaveSpeechTuning: (Float, Float) -> Unit,
    onDismiss: () -> Unit
) {
    var editAssistantName by remember(assistantName) { mutableStateOf(assistantName) }
    var editUserName by remember(userName) { mutableStateOf(userName) }
    var pitch by remember(ttsPitch) { mutableFloatStateOf(ttsPitch) }
    var rate by remember(ttsRate) { mutableFloatStateOf(ttsRate) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = DeepVoid,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.5.dp, currentTheme.color, RoundedCornerShape(12.dp))
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "⚙ PROTOCOL CONFIGURATION",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = currentTheme.color
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Settings",
                            tint = TextHoloDim
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Assistant & User Identity Section
                Text(
                    text = "IDENTITY PROTOCOLS",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextHoloDim
                )
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = editAssistantName,
                    onValueChange = { editAssistantName = it },
                    label = { Text("Assistant Designation", fontSize = 10.sp, fontFamily = FontFamily.Monospace) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("assistant_name_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = currentTheme.color,
                        unfocusedBorderColor = BorderDim,
                        focusedTextColor = TextHoloWhite,
                        unfocusedTextColor = TextHoloCyan
                    ),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = editUserName,
                    onValueChange = { editUserName = it },
                    label = { Text("User Honorific / Address", fontSize = 10.sp, fontFamily = FontFamily.Monospace) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("user_address_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = currentTheme.color,
                        unfocusedBorderColor = BorderDim,
                        focusedTextColor = TextHoloWhite,
                        unfocusedTextColor = TextHoloCyan
                    ),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(14.dp))

                // HUD Color Accent Selector (saved immediately on tap)
                Text(
                    text = "ARC REACTOR HUE",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextHoloDim
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    HudTheme.entries.forEach { theme ->
                        val isSelected = theme == currentTheme
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onSelectTheme(theme) }
                                .semantics {
                                    contentDescription = "Select ${theme.displayName} theme${if (isSelected) ", selected" else ""}"
                                }
                                .testTag("theme_swatch_${theme.name.lowercase(Locale.US)}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(theme.color.copy(alpha = if (isSelected) 1f else 0.25f), CircleShape)
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) Color.White else BorderDim,
                                        shape = CircleShape
                                    )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // TTS Speech Tuning
                Text(
                    text = "SYNTHETIC VOICE ENGINE (TTS)",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextHoloDim
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "PITCH: ${String.format(Locale.US, "%.2f", pitch)}x",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = TextHoloCyan
                    )
                    Text(
                        "RATE: ${String.format(Locale.US, "%.2f", rate)}x",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = TextHoloCyan
                    )
                }
                Slider(
                    value = pitch,
                    onValueChange = { pitch = it },
                    valueRange = 0.7f..1.3f,
                    colors = SliderDefaults.colors(thumbColor = currentTheme.color, activeTrackColor = currentTheme.color)
                )
                Slider(
                    value = rate,
                    onValueChange = { rate = it },
                    valueRange = 0.8f..1.4f,
                    colors = SliderDefaults.colors(thumbColor = currentTheme.color, activeTrackColor = currentTheme.color)
                )

                Spacer(modifier = Modifier.height(10.dp))

                // API Key Configuration Indicator (truthful: key presence does not guarantee live connectivity)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(HologramDark, RoundedCornerShape(6.dp))
                        .border(1.dp, if (isApiKeyPresent) Color(0xFF00FF88) else BorderDim, RoundedCornerShape(6.dp))
                        .padding(8.dp)
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(if (isApiKeyPresent) Color(0xFF00FF88) else Color(0xFFFF9500), CircleShape)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isApiKeyPresent) "GEMINI API KEY: CONFIGURED" else "GEMINI API KEY: MISSING",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isApiKeyPresent) Color(0xFF00FF88) else Color(0xFFFF9500)
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isApiKeyPresent) {
                                "Key detected in BuildConfig. Live connectivity is verified when a Gemini request runs."
                            } else {
                                "Local device commands remain available. Set GEMINI_API_KEY in AI Studio Secrets for generative AI."
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            color = TextHoloDim
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Save button
                Button(
                    onClick = {
                        onSaveIdentity(editAssistantName, editUserName)
                        onSaveSpeechTuning(pitch, rate)
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_settings_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = currentTheme.color)
                ) {
                    Text(
                        text = "APPLY PROTOCOLS",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black
                    )
                }
            }
        }
    }
}
