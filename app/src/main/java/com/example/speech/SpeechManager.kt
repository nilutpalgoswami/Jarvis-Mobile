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

class SpeechManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _audioRmsLevel = MutableStateFlow(0f)
    val audioRmsLevel: StateFlow<Float> = _audioRmsLevel.asStateFlow()

    private var onSpeechResultCallback: ((String) -> Unit)? = null
    private var onErrorCallback: ((String) -> Unit)? = null

    init {
        mainHandler.post {
            initializeRecognizer()
        }
    }

    private fun initializeRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            return
        }

        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {}

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {
                    _isListening.value = true
                }

                override fun onRmsChanged(rmsdB: Float) {
                    // Normalize -2dB to 10dB -> 0.0f to 1.0f
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _audioRmsLevel.value = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _isListening.value = false
                    _audioRmsLevel.value = 0f
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    _audioRmsLevel.value = 0f

                    when (error) {
                        // Normal quiet timeouts - do not trigger scary warnings
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            // User simply didn't speak or pause was reached
                        }
                        // Client-side cancellation or stop
                        SpeechRecognizer.ERROR_CLIENT -> {
                            // Intentional stop or cancel by client
                        }
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                            // Recover by resetting recognizer on main thread
                            mainHandler.post { initializeRecognizer() }
                        }
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            onErrorCallback?.invoke("Audio permission required")
                        }
                        SpeechRecognizer.ERROR_NETWORK -> {
                            onErrorCallback?.invoke("Speech recognition network unavailable")
                        }
                        SpeechRecognizer.ERROR_AUDIO -> {
                            onErrorCallback?.invoke("Audio recording error")
                        }
                        else -> {
                            // Silently return to standby without spamming terminal
                        }
                    }
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    _audioRmsLevel.value = 0f
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()?.trim()
                    if (!text.isNullOrBlank()) {
                        onSpeechResultCallback?.invoke(text)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        onSpeechResultCallback = onResult
        onErrorCallback = onError

        mainHandler.post {
            if (speechRecognizer == null) {
                initializeRecognizer()
            }

            if (speechRecognizer == null) {
                onError("Speech recognition not available on this device")
                return@post
            }

            // If already listening, cancel first to avoid ERROR_BUSY
            if (_isListening.value) {
                try {
                    speechRecognizer?.cancel()
                } catch (_: Exception) {}
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }

            try {
                speechRecognizer?.startListening(intent)
                _isListening.value = true
            } catch (e: Exception) {
                _isListening.value = false
                onError("Mic activation error: ${e.localizedMessage}")
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
            } catch (_: Exception) {}
            _isListening.value = false
            _audioRmsLevel.value = 0f
        }
    }

    fun cancel() {
        mainHandler.post {
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {}
            _isListening.value = false
            _audioRmsLevel.value = 0f
        }
    }

    fun destroy() {
        mainHandler.post {
            try {
                speechRecognizer?.destroy()
            } catch (_: Exception) {}
            speechRecognizer = null
            _isListening.value = false
            _audioRmsLevel.value = 0f
        }
    }
}
