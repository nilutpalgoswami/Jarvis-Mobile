package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.local.JarvisDatabase
import com.example.data.local.MemoryEntity
import com.example.data.model.HudTheme
import com.example.data.model.JarvisState
import com.example.data.model.LogItem
import com.example.data.repository.JarvisRepository
import com.example.data.repository.TelemetryRepository
import com.example.speech.SpeechManager
import com.example.speech.TtsManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class JarvisViewModel(application: Application) : AndroidViewModel(application) {

    private val database = JarvisDatabase.getDatabase(application)
    private val repository = JarvisRepository(application, database.memoryDao(), database.logDao())
    private val telemetryRepo = TelemetryRepository(application)

    val speechManager = SpeechManager(application)
    val ttsManager = TtsManager(application, viewModelScope)

    private val _uiState = MutableStateFlow(
        JarvisUiState(
            isApiKeyPresent = BuildConfig.GEMINI_API_KEY.isNotBlank() &&
                    BuildConfig.GEMINI_API_KEY != "MY_GEMINI_API_KEY"
        )
    )
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    private var speechJob: Job? = null

    init {
        // Collect telemetry
        viewModelScope.launch {
            telemetryRepo.pollTelemetry().collect { telemetry ->
                _uiState.update { it.copy(telemetry = telemetry) }
            }
        }

        // Collect memories
        viewModelScope.launch {
            repository.memories.collect { mems ->
                _uiState.update { it.copy(memories = mems) }
            }
        }

        // Collect logs from room
        viewModelScope.launch {
            repository.recentLogs.collect { logEntities ->
                val logItems = logEntities.map { entity ->
                    LogItem(
                        id = entity.id,
                        timestamp = entity.timestamp,
                        tag = entity.tag,
                        message = entity.message,
                        isSystem = entity.tag == "SYS",
                        isJarvis = entity.tag == "JARVIS",
                        isUser = entity.tag == "USER",
                        isAlert = entity.tag == "WARN" || entity.tag == "ALERT"
                    )
                }
                _uiState.update { it.copy(logs = logItems) }
            }
        }

        // Collect speech audio RMS level when listening
        viewModelScope.launch {
            speechManager.audioRmsLevel.collect { rms ->
                if (_uiState.value.state == JarvisState.LISTENING) {
                    _uiState.update { it.copy(audioLevel = rms) }
                }
            }
        }

        // Collect TTS speech amplitude when speaking
        viewModelScope.launch {
            ttsManager.speechAmplitude.collect { amp ->
                if (_uiState.value.state == JarvisState.SPEAKING) {
                    _uiState.update { it.copy(audioLevel = amp) }
                }
            }
        }

        // Collect TTS speaking state
        viewModelScope.launch {
            ttsManager.isSpeaking.collect { isSpeaking ->
                if (!isSpeaking && _uiState.value.state == JarvisState.SPEAKING) {
                    _uiState.update { it.copy(state = JarvisState.STANDBY, audioLevel = 0f) }
                }
            }
        }

        // Boot log
        viewModelScope.launch {
            repository.log("SYS", "MARK LIV Core initialized. Arc Reactor online.", "INFO")
            repository.log("SYS", "Protocol active: Jarvis Assistant Suite.", "INFO")
        }
    }

    fun submitCommand(command: String) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return

        interrupt() // Stop any current speech

        viewModelScope.launch {
            repository.log("USER", trimmed)
            _uiState.update { it.copy(state = JarvisState.THINKING) }

            val response = repository.processQuery(
                prompt = trimmed,
                assistantName = _uiState.value.assistantName,
                userName = _uiState.value.userName,
                telemetry = _uiState.value.telemetry
            )

            repository.log("JARVIS", response)
            _uiState.update {
                it.copy(
                    lastResponse = response,
                    state = if (!it.isMuted) JarvisState.SPEAKING else JarvisState.STANDBY
                )
            }

            if (!_uiState.value.isMuted) {
                ttsManager.speak(response)
            }
        }
    }

    fun startListening() {
        if (_uiState.value.isMuted) {
            viewModelScope.launch {
                repository.log("SYS", "Cannot listen while muted. Unmute microphone first.", "WARN")
            }
            return
        }

        interrupt()
        _uiState.update { it.copy(state = JarvisState.LISTENING) }
        speechManager.startListening(
            onResult = { recognizedText ->
                submitCommand(recognizedText)
            },
            onError = { errMsg ->
                viewModelScope.launch {
                    repository.log("SYS", errMsg, "WARN")
                }
                _uiState.update { it.copy(state = JarvisState.STANDBY, audioLevel = 0f) }
            }
        )
    }

    fun stopListening() {
        speechManager.stopListening()
        if (_uiState.value.state == JarvisState.LISTENING) {
            _uiState.update { it.copy(state = JarvisState.STANDBY, audioLevel = 0f) }
        }
    }

    fun toggleListening() {
        if (_uiState.value.state == JarvisState.LISTENING) {
            stopListening()
        } else {
            startListening()
        }
    }

    fun interrupt() {
        speechManager.stopListening()
        ttsManager.stop()
        _uiState.update { it.copy(state = JarvisState.STANDBY, audioLevel = 0f) }
    }

    fun toggleMute() {
        val newMuted = !_uiState.value.isMuted
        if (newMuted) {
            interrupt()
        }
        _uiState.update { it.copy(isMuted = newMuted) }
        viewModelScope.launch {
            repository.log("SYS", if (newMuted) "Microphone muted" else "Microphone unmuted", "INFO")
        }
    }

    fun setHudTheme(theme: HudTheme) {
        _uiState.update { it.copy(hudTheme = theme) }
        viewModelScope.launch {
            repository.log("SYS", "HUD Accent adjusted to ${theme.displayName}.", "INFO")
        }
    }

    fun updateIdentity(assistantName: String, userName: String) {
        _uiState.update {
            it.copy(
                assistantName = assistantName.ifBlank { "JARVIS" },
                userName = userName.ifBlank { "Sir" }
            )
        }
        viewModelScope.launch {
            repository.log("SYS", "Identity protocols updated: $assistantName / $userName", "INFO")
        }
    }

    fun updateSpeechTuning(pitch: Float, rate: Float) {
        ttsManager.pitch = pitch
        ttsManager.speechRate = rate
        _uiState.update { it.copy(ttsPitch = pitch, ttsRate = rate) }
    }

    fun setSettingsOpen(isOpen: Boolean) {
        _uiState.update { it.copy(isSettingsOpen = isOpen) }
    }

    fun setMemoryBankOpen(isOpen: Boolean) {
        _uiState.update { it.copy(isMemoryBankOpen = isOpen) }
    }

    fun setSecuritySweepOpen(isOpen: Boolean) {
        _uiState.update { it.copy(isSecuritySweepOpen = isOpen) }
    }

    fun saveMemory(category: String, key: String, value: String) {
        viewModelScope.launch {
            repository.saveMemory(category, key, value)
            repository.log("MEM", "New memory saved: [$key] $value", "INFO")
        }
    }

    fun deleteMemory(memory: MemoryEntity) {
        viewModelScope.launch {
            repository.deleteMemory(memory)
            repository.log("MEM", "Memory deleted: [${memory.key}]", "INFO")
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repository.clearLogs()
        }
    }

    fun executeQuickProtocol(protocolName: String) {
        when (protocolName) {
            "STATUS" -> submitCommand("Run full status report and diagnostics")
            "BRIEFING" -> submitCommand("Provide morning briefing")
            "SECURITY" -> {
                setSecuritySweepOpen(true)
                submitCommand("Execute security sweep")
            }
            "WEATHER" -> submitCommand("Report atmospheric and weather conditions")
            "MEMORY" -> setMemoryBankOpen(true)
            "CLEAR_LOGS" -> clearLogs()
        }
    }

    override fun onCleared() {
        super.onCleared()
        speechManager.destroy()
        ttsManager.destroy()
    }
}
