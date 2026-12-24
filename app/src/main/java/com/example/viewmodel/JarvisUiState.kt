package com.example.viewmodel

import com.example.data.local.MemoryEntity
import com.example.data.model.HudTheme
import com.example.data.model.JarvisState
import com.example.data.model.LogItem
import com.example.data.model.TelemetryData

enum class DiagnosticStatus {
    PASS,
    WARN,
    INFO,
    FAIL
}

data class DiagnosticCheck(
    val name: String,
    val value: String,
    val status: DiagnosticStatus
)

data class JarvisUiState(
    val assistantName: String = "JARVIS",
    val userName: String = "Sir",
    val state: JarvisState = JarvisState.STANDBY,
    val telemetry: TelemetryData = TelemetryData(),
    val hudTheme: HudTheme = HudTheme.ARC_CYAN,
    val audioLevel: Float = 0f,
    val logs: List<LogItem> = emptyList(),
    val memories: List<MemoryEntity> = emptyList(),
    val lastResponse: String = "Local systems ready. Standing by for your command.",
    val lastResponseIsError: Boolean = false,
    val isMuted: Boolean = false,
    val isPushToTalk: Boolean = false,
    val ttsPitch: Float = 0.95f,
    val ttsRate: Float = 1.05f,
    val isSettingsOpen: Boolean = false,
    val isMemoryBankOpen: Boolean = false,
    val isSecuritySweepOpen: Boolean = false,
    val isApiKeyPresent: Boolean = false,
    val isSpeechAvailable: Boolean = false,
    val isTtsReady: Boolean = false,
    val hasAudioPermission: Boolean = false,
    val localDiagnostics: List<DiagnosticCheck> = emptyList()
)
