package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.JarvisState
import com.example.ui.components.ArcReactorHud
import com.example.ui.components.CommandInputBar
import com.example.ui.components.TelemetryBar
import com.example.ui.components.TerminalLogView
import com.example.ui.components.WaveformVisualizer
import com.example.ui.dialogs.MemoryBankDialog
import com.example.ui.dialogs.SecuritySweepDialog
import com.example.ui.dialogs.SettingsDrawer
import com.example.ui.theme.BorderDim
import com.example.ui.theme.HologramDark
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.TextHoloCyan
import com.example.ui.theme.TextHoloDim
import com.example.ui.theme.TextHoloWhite
import com.example.viewmodel.JarvisViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun JarvisMainScreen(
    viewModel: JarvisViewModel
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    fun currentAudioPermissionGranted(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    // Re-check RECORD_AUDIO whenever the app resumes (e.g., after toggling in System Settings)
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onAudioPermissionChanged(currentAudioPermissionGranted())
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        viewModel.onAudioPermissionChanged(isGranted)
        if (isGranted) {
            viewModel.startListening()
        } else {
            viewModel.logSystemWarning("Microphone permission denied. Enable it in Settings to use voice input.")
        }
    }

    val onMicAction = {
        if (uiState.state == JarvisState.LISTENING) {
            viewModel.stopListening()
        } else if (currentAudioPermissionGranted()) {
            viewModel.onAudioPermissionChanged(true)
            viewModel.startListening()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    var currentTimeString by remember { mutableStateOf("") }
    var currentDateString by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val dateFormat = SimpleDateFormat("EEE dd MMM", Locale.getDefault())
        while (true) {
            val now = Date()
            currentTimeString = timeFormat.format(now)
            currentDateString = dateFormat.format(now)
            delay(1000)
        }
    }

    val responseScrollState = rememberScrollState()
    LaunchedEffect(uiState.lastResponse) {
        responseScrollState.scrollTo(0)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = ObsidianBlack
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .background(ObsidianBlack),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Top Cyber Header
            JarvisHeader(
                assistantName = uiState.assistantName,
                currentTime = currentTimeString,
                currentDate = currentDateString,
                accentColor = uiState.hudTheme.color,
                onOpenSettings = { viewModel.setSettingsOpen(true) },
                onOpenMemory = { viewModel.setMemoryBankOpen(true) },
                onOpenSecurity = { viewModel.setSecuritySweepOpen(true) }
            )

            // 2. Hardware Telemetry Bar (Battery, RAM, Storage, Link)
            TelemetryBar(
                telemetry = uiState.telemetry,
                accentColor = uiState.hudTheme.color
            )

            Spacer(modifier = Modifier.height(4.dp))

            // 3. Centerpiece Arc Reactor HUD + Status & Waveform
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1.05f),
                contentAlignment = Alignment.Center
            ) {
                val reactorSize = min(210.dp, (maxHeight * 0.56f).coerceAtLeast(110.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    ArcReactorHud(
                        size = reactorSize,
                        accentColor = uiState.hudTheme.color,
                        state = uiState.state,
                        audioLevel = uiState.audioLevel,
                        isMuted = uiState.isMuted
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    StateBadge(
                        state = uiState.state,
                        isMuted = uiState.isMuted,
                        accentColor = uiState.hudTheme.color
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    WaveformVisualizer(
                        modifier = Modifier.padding(horizontal = 24.dp),
                        height = 22.dp,
                        barCount = 32,
                        audioLevel = uiState.audioLevel,
                        accentColor = uiState.hudTheme.color,
                        isMuted = uiState.isMuted
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    val responseBorder = if (uiState.lastResponseIsError) {
                        Color(0xFFFF6B00).copy(alpha = 0.7f)
                    } else {
                        BorderDim
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .heightIn(max = 78.dp)
                            .background(HologramDark.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                            .border(1.dp, responseBorder, RoundedCornerShape(6.dp))
                            .verticalScroll(responseScrollState)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("last_response_box")
                    ) {
                        Text(
                            text = "▸ ${uiState.lastResponse}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = if (uiState.lastResponseIsError) Color(0xFFFFCC80) else TextHoloWhite
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 4. Holographic Activity Terminal Log
            TerminalLogView(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .weight(0.75f),
                logs = uiState.logs,
                accentColor = uiState.hudTheme.color,
                onClearLogs = { viewModel.clearLogs() }
            )

            // 5. Bottom Interactive Command & Voice Bar
            CommandInputBar(
                state = uiState.state,
                isMuted = uiState.isMuted,
                accentColor = uiState.hudTheme.color,
                onSendCommand = { viewModel.submitCommand(it) },
                onToggleListening = onMicAction,
                onToggleMute = { viewModel.toggleMute() },
                onInterrupt = { viewModel.interrupt() },
                onExecuteProtocol = { viewModel.executeQuickProtocol(it) }
            )
        }
    }

    if (uiState.isSettingsOpen) {
        SettingsDrawer(
            assistantName = uiState.assistantName,
            userName = uiState.userName,
            currentTheme = uiState.hudTheme,
            ttsPitch = uiState.ttsPitch,
            ttsRate = uiState.ttsRate,
            isApiKeyPresent = uiState.isApiKeyPresent,
            onSaveIdentity = { aName, uName -> viewModel.updateIdentity(aName, uName) },
            onSelectTheme = { viewModel.setHudTheme(it) },
            onSaveSpeechTuning = { pitch, rate -> viewModel.updateSpeechTuning(pitch, rate) },
            onDismiss = { viewModel.setSettingsOpen(false) }
        )
    }

    if (uiState.isMemoryBankOpen) {
        MemoryBankDialog(
            memories = uiState.memories,
            accentColor = uiState.hudTheme.color,
            onSaveMemory = { cat, k, v -> viewModel.saveMemory(cat, k, v) },
            onDeleteMemory = { viewModel.deleteMemory(it) },
            onDismiss = { viewModel.setMemoryBankOpen(false) }
        )
    }

    if (uiState.isSecuritySweepOpen) {
        SecuritySweepDialog(
            checks = uiState.localDiagnostics,
            onRescan = { viewModel.refreshLocalDiagnostics() },
            onDismiss = { viewModel.setSecuritySweepOpen(false) }
        )
    }
}

@Composable
fun JarvisHeader(
    assistantName: String,
    currentTime: String,
    currentDate: String,
    accentColor: Color,
    onOpenSettings: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenSecurity: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(HologramDark)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(accentColor, CircleShape)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = assistantName.uppercase(Locale.US),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    letterSpacing = 1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "MARK LIV · HUD",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.sp,
                    color = TextHoloDim,
                    maxLines = 1
                )
            }
        }

        // Action Buttons (keep full 48.dp interactive touch targets)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onOpenSecurity,
                modifier = Modifier.testTag("header_security_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = "Local System Diagnostics",
                    tint = Color(0xFFFF9500),
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onOpenMemory,
                modifier = Modifier.testTag("header_memory_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Memory,
                    contentDescription = "Memory Bank",
                    tint = Color(0xFFB042FF),
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("header_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = TextHoloCyan,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(2.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = currentTime,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
                Text(
                    text = currentDate,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.sp,
                    color = TextHoloDim
                )
            }
        }
    }
}

@Composable
fun StateBadge(
    state: JarvisState,
    isMuted: Boolean,
    accentColor: Color
) {
    val (label, color) = when {
        isMuted -> Pair("⊘ MUTED", Color(0xFFFF3366))
        state == JarvisState.LISTENING -> Pair("● LISTENING", Color(0xFF00FF88))
        state == JarvisState.THINKING -> Pair("◈ PROCESSING INTEL", Color(0xFFFFCC00))
        state == JarvisState.SPEAKING -> Pair("● SPEAKING", Color(0xFFFF6B00))
        state == JarvisState.PROTOCOL -> Pair("▶ PROTOCOL ACTIVE", Color(0xFF00D4FF))
        else -> Pair("● STANDBY", accentColor)
    }

    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            letterSpacing = 1.sp
        )
    }
}
