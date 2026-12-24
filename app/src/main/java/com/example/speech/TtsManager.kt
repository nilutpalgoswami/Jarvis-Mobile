package com.example.speech

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.sin

class TtsManager(
    context: Context,
    private val scope: CoroutineScope,
    private val ttsFactory: (Context, TextToSpeech.OnInitListener) -> TextToSpeech? = { ctx, listener ->
        try {
            TextToSpeech(ctx, listener)
        } catch (_: Exception) {
            null
        }
    }
) {
    private var tts: TextToSpeech? = null
    @Volatile
    private var isInitialized = false
    @Volatile
    private var isDestroyed = false

    private val utteranceCounter = AtomicLong(0L)
    @Volatile
    private var activeFinalUtteranceId: String? = null
    @Volatile
    private var activeOnDone: (() -> Unit)? = null
    @Volatile
    private var activeOnError: ((String) -> Unit)? = null

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    // Animated speaking cadence level (not measured speaker audio amplitude).
    private val _speechAmplitude = MutableStateFlow(0f)
    val speechAmplitude: StateFlow<Float> = _speechAmplitude.asStateFlow()

    private var amplitudeJob: Job? = null

    @Volatile
    var pitch: Float = 0.95f
    @Volatile
    var speechRate: Float = 1.05f

    init {
        tts = ttsFactory(context.applicationContext) { status ->
            if (isDestroyed) return@ttsFactory
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts
                if (engine == null) {
                    handleInitFailure("TTS engine reference was null after initialization.")
                    return@ttsFactory
                }
                val usResult = try {
                    engine.setLanguage(Locale.US)
                } catch (_: Exception) {
                    TextToSpeech.LANG_NOT_SUPPORTED
                }
                if (usResult == TextToSpeech.LANG_MISSING_DATA || usResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    val fallbackResult = try {
                        engine.setLanguage(Locale.getDefault())
                    } catch (_: Exception) {
                        TextToSpeech.LANG_NOT_SUPPORTED
                    }
                    if (fallbackResult == TextToSpeech.LANG_MISSING_DATA || fallbackResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                        handleInitFailure("TTS language pack unavailable on this device.")
                        return@ttsFactory
                    }
                }
                engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
                engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
                engine.setOnUtteranceProgressListener(createProgressListener())
                isInitialized = true
                _isReady.value = true
                _lastError.value = null
            } else {
                handleInitFailure("Text-to-Speech initialization failed (status $status).")
            }
        }
        if (tts == null && !isDestroyed) {
            handleInitFailure("Text-to-Speech service is unavailable on this device.")
        }
    }

    private fun handleInitFailure(message: String) {
        isInitialized = false
        _isReady.value = false
        _lastError.value = message
    }

    private fun createProgressListener(): UtteranceProgressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            if (isDestroyed) return
            _isSpeaking.value = true
            startAnimatedSpeakingLevel()
        }

        override fun onDone(utteranceId: String?) {
            if (utteranceId != null && utteranceId == activeFinalUtteranceId) {
                val cb = activeOnDone
                clearActiveSpeechState()
                cb?.invoke()
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            handleUtteranceFailure(utteranceId, "Text-to-Speech playback error.")
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            handleUtteranceFailure(utteranceId, "Text-to-Speech playback error (code $errorCode).")
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {
            if (utteranceId != null && utteranceId == activeFinalUtteranceId) {
                val cb = activeOnDone
                clearActiveSpeechState()
                cb?.invoke()
            }
        }
    }

    private fun handleUtteranceFailure(utteranceId: String?, message: String) {
        _lastError.value = message
        val errCb = activeOnError
        val doneCb = activeOnDone
        if (utteranceId == null || utteranceId == activeFinalUtteranceId) {
            clearActiveSpeechState()
            errCb?.invoke(message)
            doneCb?.invoke()
        }
    }

    fun speak(
        text: String,
        onDone: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            onDone?.invoke()
            return
        }

        val engine = tts
        if (isDestroyed || !isInitialized || engine == null) {
            val err = _lastError.value ?: "Text-to-Speech engine is not ready."
            onError?.invoke(err)
            onDone?.invoke()
            return
        }

        stop()

        val maxLen = try {
            TextToSpeech.getMaxSpeechInputLength().coerceAtLeast(250)
        } catch (_: Exception) {
            3900
        }
        val chunks = chunkText(cleanText, maxLen)
        val groupId = utteranceCounter.incrementAndGet()
        val lastChunkId = "JARVIS_${groupId}_${chunks.lastIndex}"

        activeFinalUtteranceId = lastChunkId
        activeOnDone = onDone
        activeOnError = onError

        try {
            engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
            engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))

            for ((index, chunk) in chunks.withIndex()) {
                val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                val utteranceId = "JARVIS_${groupId}_$index"
                val result = engine.speak(chunk, queueMode, Bundle(), utteranceId)
                if (result == TextToSpeech.ERROR) {
                    val err = "Text-to-Speech failed to queue speech output."
                    _lastError.value = err
                    clearActiveSpeechState()
                    onError?.invoke(err)
                    onDone?.invoke()
                    return
                }
            }
            _isSpeaking.value = true
            startAnimatedSpeakingLevel()
        } catch (e: Exception) {
            val err = "Text-to-Speech exception: ${e.localizedMessage ?: "unknown error"}"
            _lastError.value = err
            clearActiveSpeechState()
            onError?.invoke(err)
            onDone?.invoke()
        }
    }

    internal fun chunkText(text: String, maxChunkSize: Int): List<String> {
        if (text.length <= maxChunkSize) return listOf(text)
        val chunks = mutableListOf<String>()
        var remaining = text
        while (remaining.length > maxChunkSize) {
            val candidate = remaining.substring(0, maxChunkSize)
            val splitAt = maxOf(
                candidate.lastIndexOf(". "),
                candidate.lastIndexOf("? "),
                candidate.lastIndexOf("! "),
                candidate.lastIndexOf('\n'),
                candidate.lastIndexOf(' ')
            )
            val cut = if (splitAt > maxChunkSize / 3) splitAt + 1 else maxChunkSize
            chunks.add(remaining.substring(0, cut).trim())
            remaining = remaining.substring(cut).trim()
        }
        if (remaining.isNotEmpty()) {
            chunks.add(remaining)
        }
        return chunks
    }

    fun stop() {
        val hadActive = activeFinalUtteranceId != null
        activeFinalUtteranceId = null
        activeOnDone = null
        activeOnError = null
        if (hadActive || _isSpeaking.value) {
            try {
                tts?.stop()
            } catch (_: Exception) {}
        }
        _isSpeaking.value = false
        stopAnimatedSpeakingLevel()
    }

    private fun clearActiveSpeechState() {
        activeFinalUtteranceId = null
        activeOnDone = null
        activeOnError = null
        _isSpeaking.value = false
        stopAnimatedSpeakingLevel()
    }

    private fun startAnimatedSpeakingLevel() {
        amplitudeJob?.cancel()
        amplitudeJob = scope.launch(Dispatchers.Default) {
            var tick = 0f
            while (isActive && _isSpeaking.value) {
                // Deterministic animated cadence indicator while TTS is active.
                val wave = (abs(sin(tick)) * 0.45f + abs(sin(tick * 1.9f)) * 0.35f + 0.2f)
                _speechAmplitude.value = wave.coerceIn(0f, 1f)
                tick += 0.38f
                delay(60)
            }
            _speechAmplitude.value = 0f
        }
    }

    private fun stopAnimatedSpeakingLevel() {
        amplitudeJob?.cancel()
        amplitudeJob = null
        _speechAmplitude.value = 0f
    }

    fun destroy() {
        isDestroyed = true
        isInitialized = false
        _isReady.value = false
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = null
    }
}
