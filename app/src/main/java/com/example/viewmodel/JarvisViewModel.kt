package com.example.viewmodel

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.local.JarvisDatabase
import com.example.data.local.MemoryEntity
import com.example.data.model.HudTheme
import com.example.data.model.JarvisState
import com.example.data.model.LogItem
import com.example.data.repository.JarvisRepository
import com.example.data.repository.QueryResponse
import com.example.data.repository.SettingsRepository
import com.example.data.repository.TelemetryRepository
import com.example.speech.SpeechManager
import com.example.speech.TtsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class JarvisViewModel(application: Application) : AndroidViewModel(application) {

    private val database = JarvisDatabase.getDatabase(application)
    private val settingsRepository = SettingsRepository(application)
    private val repository = JarvisRepository(
        context = application,
        memoryDao = database.memoryDao(),
        logDao = database.logDao(),
        conversationDao = database.conversationDao()
    )
    private val telemetryRepo = TelemetryRepository(application)

    val speechManager = SpeechManager(application)
    val ttsManager = TtsManager(application, viewModelScope)

    private val apiKeyConfigured = JarvisRepository.isApiKeyConfigured(BuildConfig.GEMINI_API_KEY)

    private val _uiState = MutableStateFlow(
        JarvisUiState(
            isApiKeyPresent = apiKeyConfigured,
            isSpeechAvailable = speechManager.isAvailable.value,
            isTtsReady = ttsManager.isReady.value,
            hasAudioPermission = checkAudioPermission()
        )
    )
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    private var activeCommandJob: Job? = null
    private val commandSequence = AtomicLong(0L)
    @Volatile
    private var activeCommandId: Long = 0L

    init {
        // Restore persisted user settings (DataStore)
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                ttsManager.pitch = settings.ttsPitch
                ttsManager.speechRate = settings.ttsRate
                _uiState.update { current ->
                    current.copy(
                        assistantName = settings.assistantName,
                        userName = settings.userName,
                        hudTheme = settings.hudTheme,
                        ttsPitch = settings.ttsPitch,
                        ttsRate = settings.ttsRate,
                        isMuted = settings.isMuted
                    )
                }
            }
        }

        // Collect real device telemetry
        viewModelScope.launch {
            telemetryRepo.pollTelemetry().collect { telemetry ->
                _uiState.update { it.copy(telemetry = telemetry) }
            }
        }

        // Collect saved memories
        viewModelScope.launch {
            repository.memories.collect { mems ->
                _uiState.update { it.copy(memories = mems) }
            }
        }

        // Collect terminal logs from Room (already ordered chronologically ASC)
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
                        isAlert = entity.tag == "WARN" || entity.tag == "ALERT" || entity.tag == "API_ERR"
                    )
                }
                _uiState.update { it.copy(logs = logItems) }
            }
        }

        // Collect live mic RMS when listening
        viewModelScope.launch {
            speechManager.audioRmsLevel.collect { rms ->
                if (_uiState.value.state == JarvisState.LISTENING) {
                    _uiState.update { it.copy(audioLevel = rms) }
                }
            }
        }

        // Keep speech availability and listening state synchronized
        viewModelScope.launch {
            speechManager.isAvailable.collect { available ->
                _uiState.update { it.copy(isSpeechAvailable = available) }
            }
        }

        viewModelScope.launch {
            speechManager.isListening.collect { listening ->
                if (!listening && _uiState.value.state == JarvisState.LISTENING) {
                    _uiState.update { it.copy(state = JarvisState.STANDBY, audioLevel = 0f) }
                }
            }
        }

        // Collect animated speaking cadence level when TTS is speaking
        viewModelScope.launch {
            ttsManager.speechAmplitude.collect { amp ->
                if (_uiState.value.state == JarvisState.SPEAKING) {
                    _uiState.update { it.copy(audioLevel = amp) }
                }
            }
        }

        // Collect TTS readiness & errors
        viewModelScope.launch {
            ttsManager.isReady.collect { ready ->
                _uiState.update { it.copy(isTtsReady = ready) }
            }
        }

        viewModelScope.launch {
            ttsManager.isSpeaking.collect { isSpeaking ->
                if (!isSpeaking && _uiState.value.state == JarvisState.SPEAKING) {
                    _uiState.update { it.copy(state = JarvisState.STANDBY, audioLevel = 0f) }
                }
            }
        }

        // Boot log & initial local diagnostic snapshot
        viewModelScope.launch {
            refreshLocalDiagnostics()
            repository.log("SYS", "MARK LIV core initialized.", "INFO")
            if (!apiKeyConfigured) {
                repository.log("API_INFO", "GEMINI_API_KEY not configured. Local commands active.", "WARN")
            }
        }
    }

    private fun checkAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun onAudioPermissionChanged(granted: Boolean) {
        _uiState.update { it.copy(hasAudioPermission = granted) }
        refreshLocalDiagnostics()
    }

    fun refreshLocalDiagnostics() {
        val granted = checkAudioPermission()
        val speechReady = speechManager.refreshAvailability()
        val ttsReady = ttsManager.isReady.value
        val telemetry = _uiState.value.telemetry
        val netValidated = telemetry.isNetworkValidated
        val netLabel = telemetry.networkStatus
        val memCount = _uiState.value.memories.size
        val keyStatus = if (apiKeyConfigured) {
            DiagnosticCheck("GEMINI API KEY", "CONFIGURED", DiagnosticStatus.PASS)
        } else {
            DiagnosticCheck("GEMINI API KEY", "MISSING", DiagnosticStatus.WARN)
        }

        val networkCheck = when {
            netLabel == "OFFLINE" -> DiagnosticCheck("NETWORK TRANSPORT", "OFFLINE", DiagnosticStatus.WARN)
            netLabel == "UNKNOWN" -> DiagnosticCheck("NETWORK TRANSPORT", "UNKNOWN", DiagnosticStatus.INFO)
            netValidated -> DiagnosticCheck("NETWORK TRANSPORT", "$netLabel (VALIDATED)", DiagnosticStatus.PASS)
            else -> DiagnosticCheck("NETWORK TRANSPORT", "$netLabel (UNVALIDATED)", DiagnosticStatus.INFO)
        }

        val checks = listOf(
            keyStatus,
            DiagnosticCheck(
                name = "MICROPHONE PERMISSION",
                value = if (granted) "GRANTED" else "NOT GRANTED",
                status = if (granted) DiagnosticStatus.PASS else DiagnosticStatus.WARN
            ),
            DiagnosticCheck(
                name = "SPEECH RECOGNIZER",
                value = if (speechReady) "AVAILABLE" else "UNAVAILABLE",
                status = if (speechReady) DiagnosticStatus.PASS else DiagnosticStatus.WARN
            ),
            DiagnosticCheck(
                name = "TEXT-TO-SPEECH",
                value = if (ttsReady) "READY" else (if (ttsManager.lastError.value != null) "ERROR" else "INITIALIZING"),
                status = when {
                    ttsReady -> DiagnosticStatus.PASS
                    ttsManager.lastError.value != null -> DiagnosticStatus.WARN
                    else -> DiagnosticStatus.INFO
                }
            ),
            networkCheck,
            DiagnosticCheck(
                name = "LOCAL MEMORY BANK",
                value = "$memCount SAVED",
                status = DiagnosticStatus.INFO
            ),
            DiagnosticCheck(
                name = "DEVICE INTRUSION SCAN",
                value = "NOT SUPPORTED BY OS",
                status = DiagnosticStatus.INFO
            )
        )
        _uiState.update {
            it.copy(
                hasAudioPermission = granted,
                isSpeechAvailable = speechReady,
                isTtsReady = ttsReady,
                localDiagnostics = checks
            )
        }
    }

    fun submitCommand(command: String, isProtocol: Boolean = false) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return

        interrupt()
        val requestId = commandSequence.incrementAndGet()
        activeCommandId = requestId

        activeCommandJob = viewModelScope.launch {
            try {
                repository.log("USER", trimmed)
                _uiState.update {
                    it.copy(
                        state = if (isProtocol) JarvisState.PROTOCOL else JarvisState.THINKING,
                        audioLevel = 0f
                    )
                }

                val snapshot = _uiState.value
                val result = repository.processQueryStructured(
                    prompt = trimmed,
                    assistantName = snapshot.assistantName,
                    userName = snapshot.userName,
                    telemetry = snapshot.telemetry
                )

                // Guard against stale responses after interrupt or a newer command.
                if (activeCommandId != requestId) return@launch

                val logTag = if (result.isError) "WARN" else "JARVIS"
                val logLevel = if (result.isError) "WARN" else "INFO"
                repository.log(logTag, result.text, logLevel)

                val shouldSpeak = !_uiState.value.isMuted &&
                    result.source != QueryResponse.Source.ERROR &&
                    result.source != QueryResponse.Source.CONFIG_REQUIRED

                _uiState.update {
                    it.copy(
                        lastResponse = result.text,
                        lastResponseIsError = result.isError,
                        state = if (shouldSpeak && ttsManager.isReady.value) {
                            JarvisState.SPEAKING
                        } else {
                            JarvisState.STANDBY
                        },
                        audioLevel = 0f
                    )
                }

                if (shouldSpeak) {
                    ttsManager.speak(
                        text = result.text,
                        onDone = {
                            if (activeCommandId == requestId && _uiState.value.state == JarvisState.SPEAKING) {
                                _uiState.update { it.copy(state = JarvisState.STANDBY, audioLevel = 0f) }
                            }
                        },
                        onError = { errMsg ->
                            viewModelScope.launch {
                                repository.log("SYS", errMsg, "WARN")
                            }
                            if (activeCommandId == requestId && _uiState.value.state == JarvisState.SPEAKING) {
                                _uiState.update { it.copy(state = JarvisState.STANDBY, audioLevel = 0f) }
                            }
                        }
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (activeCommandId == requestId) {
                    val errText = "Command execution error: ${e.localizedMessage ?: "unknown error"}"
                    repository.log("WARN", errText, "WARN")
                    _uiState.update {
                        it.copy(
                            lastResponse = errText,
                            lastResponseIsError = true,
                            state = JarvisState.STANDBY,
                            audioLevel = 0f
                        )
                    }
                }
            } finally {
                if (activeCommandId == requestId && activeCommandJob?.isActive == false) {
                    activeCommandJob = null
                }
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

        if (!checkAudioPermission()) {
            _uiState.update { it.copy(hasAudioPermission = false, state = JarvisState.STANDBY) }
            viewModelScope.launch {
                repository.log("SYS", "Microphone permission is required for voice commands.", "WARN")
            }
            return
        }

        interrupt()
        _uiState.update { it.copy(state = JarvisState.LISTENING, audioLevel = 0f) }
        speechManager.startListening(
            onResult = { recognizedText ->
                submitCommand(recognizedText)
            },
            onErrorWithSeverity = { errMsg, isWarning ->
                if (isWarning) {
                    viewModelScope.launch {
                        repository.log("SYS", errMsg, "WARN")
                    }
                }
                _uiState.update {
                    if (it.state == JarvisState.LISTENING) {
                        it.copy(state = JarvisState.STANDBY, audioLevel = 0f)
                    } else {
                        it
                    }
                }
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
        activeCommandId = 0L
        activeCommandJob?.cancel()
        activeCommandJob = null
        speechManager.cancel()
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
            settingsRepository.saveMuted(newMuted)
            repository.log("SYS", if (newMuted) "Microphone and voice output muted" else "Microphone and voice output unmuted", "INFO")
        }
    }

    fun setHudTheme(theme: HudTheme) {
        _uiState.update { it.copy(hudTheme = theme) }
        viewModelScope.launch {
            settingsRepository.saveHudTheme(theme)
            repository.log("SYS", "HUD accent updated to ${theme.displayName}.", "INFO")
        }
    }

    fun updateIdentity(assistantName: String, userName: String) {
        val cleanAssistant = assistantName.trim().ifBlank { "JARVIS" }
        val cleanUser = userName.trim().ifBlank { "Sir" }
        _uiState.update {
            it.copy(assistantName = cleanAssistant, userName = cleanUser)
        }
        viewModelScope.launch {
            settingsRepository.saveIdentity(cleanAssistant, cleanUser)
            repository.log("SYS", "Identity updated: $cleanAssistant / $cleanUser", "INFO")
        }
    }

    fun updateSpeechTuning(pitch: Float, rate: Float) {
        val safePitch = pitch.coerceIn(0.7f, 1.3f)
        val safeRate = rate.coerceIn(0.8f, 1.4f)
        ttsManager.pitch = safePitch
        ttsManager.speechRate = safeRate
        _uiState.update { it.copy(ttsPitch = safePitch, ttsRate = safeRate) }
        viewModelScope.launch {
            settingsRepository.saveSpeechTuning(safePitch, safeRate)
        }
    }

    fun setSettingsOpen(isOpen: Boolean) {
        _uiState.update { it.copy(isSettingsOpen = isOpen) }
    }

    fun setMemoryBankOpen(isOpen: Boolean) {
        _uiState.update { it.copy(isMemoryBankOpen = isOpen) }
    }

    fun setSecuritySweepOpen(isOpen: Boolean) {
        if (isOpen) {
            refreshLocalDiagnostics()
        }
        _uiState.update { it.copy(isSecuritySweepOpen = isOpen) }
    }

    fun saveMemory(category: String, key: String, value: String) {
        val cleanKey = key.trim()
        val cleanValue = value.trim()
        if (cleanKey.isEmpty() || cleanValue.isEmpty()) return
        viewModelScope.launch {
            repository.saveMemory(category, cleanKey, cleanValue)
            repository.log("MEM", "Saved: [$cleanKey] $cleanValue", "INFO")
        }
    }

    fun deleteMemory(memory: MemoryEntity) {
        viewModelScope.launch {
            repository.deleteMemory(memory)
            repository.log("MEM", "Deleted: [${memory.key}]", "INFO")
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repository.clearLogs()
        }
    }

    fun logSystemWarning(message: String) {
        viewModelScope.launch {
            repository.log("SYS", message, "WARN")
        }
    }

    fun executeQuickProtocol(protocolName: String) {
        when (protocolName) {
            "STATUS" -> submitCommand("Run full status report and diagnostics", isProtocol = true)
            "BRIEFING" -> submitCommand("Provide morning briefing", isProtocol = true)
            "SECURITY" -> {
                refreshLocalDiagnostics()
                setSecuritySweepOpen(true)
                viewModelScope.launch {
                    repository.log("SYS", "Opened local system diagnostic panel (limited OS checks).", "INFO")
                }
            }
            "WEATHER" -> submitCommand("Report atmospheric and weather conditions", isProtocol = true)
            "MEMORY" -> setMemoryBankOpen(true)
            "CLEAR_LOGS" -> clearLogs()
        }
    }

    override fun onCleared() {
        activeCommandJob?.cancel()
        speechManager.destroy()
        ttsManager.destroy()
        super.onCleared()
    }
}
