package com.example.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class SpeechManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var isDestroyed = false

    private val sessionCounter = AtomicLong(0L)
    @Volatile
    private var activeSessionId: Long = 0L

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _audioRmsLevel = MutableStateFlow(0f)
    val audioRmsLevel: StateFlow<Float> = _audioRmsLevel.asStateFlow()

    private val _isAvailable = MutableStateFlow(checkAvailabilitySafe())
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    private var onSpeechResultCallback: ((String) -> Unit)? = null
    private var onErrorCallback: ((message: String, isWarning: Boolean) -> Unit)? = null

    init {
        mainHandler.post {
            if (!isDestroyed) {
                initializeRecognizer()
            }
        }
    }

    private fun checkAvailabilitySafe(): Boolean {
        return try {
            SpeechRecognizer.isRecognitionAvailable(context)
        } catch (_: Exception) {
            false
        }
    }

    fun refreshAvailability(): Boolean {
        val available = checkAvailabilitySafe()
        _isAvailable.value = available
        return available
    }

    private fun initializeRecognizer() {
        if (isDestroyed) return

        val available = refreshAvailability()
        if (!available) {
            destroyRecognizerOnly()
            return
        }

        destroyRecognizerOnly()

        speechRecognizer = try {
            SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(createListener())
            }
        } catch (_: Exception) {
            _isAvailable.value = false
            null
        }
    }

    private fun createListener(): RecognitionListener = object : RecognitionListener {
        private fun isCurrentSession(): Boolean {
            return !isDestroyed && activeSessionId != 0L
        }

        override fun onReadyForSpeech(params: Bundle?) {
            if (!isCurrentSession()) return
            _isListening.value = true
        }

        override fun onBeginningOfSpeech() {
            if (!isCurrentSession()) return
            _isListening.value = true
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (!isCurrentSession()) return
            // Normalize -2dB to 10dB -> 0.0f to 1.0f
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            _audioRmsLevel.value = normalized
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            if (!isCurrentSession()) return
            _audioRmsLevel.value = 0f
        }

        override fun onError(error: Int) {
            val expectedSession = activeSessionId
            if (isDestroyed || expectedSession == 0L) {
                resetListeningState()
                return
            }
            activeSessionId = 0L
            resetListeningState()

            val (message, isWarning) = mapError(error)
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                mainHandler.post {
                    if (!isDestroyed) initializeRecognizer()
                }
            }
            val cb = onErrorCallback
            clearSessionCallbacks()
            cb?.invoke(message, isWarning)
        }

        override fun onResults(results: Bundle?) {
            val expectedSession = activeSessionId
            if (isDestroyed || expectedSession == 0L) {
                resetListeningState()
                return
            }
            activeSessionId = 0L
            resetListeningState()

            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = matches?.firstOrNull()?.trim()
            val resultCb = onSpeechResultCallback
            val errorCb = onErrorCallback
            clearSessionCallbacks()

            if (!text.isNullOrBlank()) {
                resultCb?.invoke(text)
            } else {
                errorCb?.invoke("No speech detected", false)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {}

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    internal fun mapError(error: Int): Pair<String, Boolean> {
        return when (error) {
            SpeechRecognizer.ERROR_NO_MATCH -> "No speech recognized. Please try again." to false
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out." to false
            SpeechRecognizer.ERROR_CLIENT -> "Speech recognition stopped." to false
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer busy; resetting." to true
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required." to true
            SpeechRecognizer.ERROR_NETWORK -> "Speech recognition network unavailable." to true
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network timed out." to true
            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error." to true
            SpeechRecognizer.ERROR_SERVER -> "Speech recognition server error." to true
            else -> "Speech recognition ended (code $error)." to false
        }
    }

    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        startListening(
            onResult = onResult,
            onErrorWithSeverity = { msg, _ -> onError(msg) }
        )
    }

    fun startListening(
        onResult: (String) -> Unit,
        onErrorWithSeverity: (message: String, isWarning: Boolean) -> Unit
    ) {
        if (isDestroyed) {
            onErrorWithSeverity("Speech recognizer is closed.", true)
            return
        }

        mainHandler.post {
            if (isDestroyed) {
                onErrorWithSeverity("Speech recognizer is closed.", true)
                return@post
            }

            if (speechRecognizer == null) {
                initializeRecognizer()
            }

            if (speechRecognizer == null) {
                resetListeningState()
                onErrorWithSeverity("Speech recognition is not available on this device.", true)
                return@post
            }

            // Cancel any previous active session before starting a new one.
            if (activeSessionId != 0L || _isListening.value) {
                activeSessionId = 0L
                try {
                    speechRecognizer?.cancel()
                } catch (_: Exception) {}
                resetListeningState()
            }

            val newSessionId = sessionCounter.incrementAndGet()
            activeSessionId = newSessionId
            onSpeechResultCallback = onResult
            onErrorCallback = onErrorWithSeverity

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }

            try {
                _isListening.value = true
                speechRecognizer?.startListening(intent)
            } catch (e: SecurityException) {
                if (activeSessionId == newSessionId) activeSessionId = 0L
                resetListeningState()
                clearSessionCallbacks()
                onErrorWithSeverity("Microphone permission denied.", true)
            } catch (e: Exception) {
                if (activeSessionId == newSessionId) activeSessionId = 0L
                resetListeningState()
                clearSessionCallbacks()
                onErrorWithSeverity("Mic activation error: ${e.localizedMessage ?: "unknown error"}", true)
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            if (isDestroyed) return@post
            try {
                speechRecognizer?.stopListening()
            } catch (_: Exception) {
                activeSessionId = 0L
                clearSessionCallbacks()
                resetListeningState()
            }
            _audioRmsLevel.value = 0f
        }
    }

    fun cancel() {
        activeSessionId = 0L
        clearSessionCallbacks()
        resetListeningState()
        mainHandler.post {
            if (isDestroyed) return@post
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {}
            resetListeningState()
        }
    }

    fun destroy() {
        isDestroyed = true
        activeSessionId = 0L
        clearSessionCallbacks()
        resetListeningState()
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            destroyRecognizerOnly()
        }
    }

    private fun destroyRecognizerOnly() {
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {}
        speechRecognizer = null
    }

    private fun clearSessionCallbacks() {
        onSpeechResultCallback = null
        onErrorCallback = null
    }

    private fun resetListeningState() {
        _isListening.value = false
        _audioRmsLevel.value = 0f
    }
}
