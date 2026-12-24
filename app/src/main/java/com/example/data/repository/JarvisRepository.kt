package com.example.data.repository

import android.content.Context
import com.example.BuildConfig
import com.example.data.local.ConversationDao
import com.example.data.local.ConversationEntity
import com.example.data.local.LogDao
import com.example.data.local.LogEntity
import com.example.data.local.MemoryDao
import com.example.data.local.MemoryEntity
import com.example.data.model.TelemetryData
import com.example.data.remote.GeminiApiService
import com.example.data.remote.GeminiContent
import com.example.data.remote.GeminiGenerationConfig
import com.example.data.remote.GeminiPart
import com.example.data.remote.GeminiRequest
import com.example.data.remote.GeminiResponse
import com.example.data.remote.RetrofitClient
import com.example.device.DeviceCommandManager
import com.example.device.LocalCommandResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class GeminiResult {
    data class Success(
        val text: String,
        val model: String,
        val finishReason: String? = null
    ) : GeminiResult()

    data class Error(
        val userMessage: String,
        val diagnosticMessage: String,
        val httpCode: Int? = null
    ) : GeminiResult()

    data class NotConfigured(
        val userMessage: String
    ) : GeminiResult()
}

data class QueryResponse(
    val text: String,
    val isError: Boolean = false,
    val source: Source = Source.LOCAL_PROTOCOL
) {
    enum class Source {
        DEVICE_COMMAND,
        LOCAL_PROTOCOL,
        GEMINI,
        CONFIG_REQUIRED,
        ERROR
    }
}

class JarvisRepository(
    context: Context,
    private val memoryDao: MemoryDao,
    private val logDao: LogDao,
    private val conversationDao: ConversationDao? = null,
    private val apiService: GeminiApiService = RetrofitClient.apiService,
    private val apiKeyProvider: () -> String = { BuildConfig.GEMINI_API_KEY },
    private val deviceCommandManager: DeviceCommandManager = DeviceCommandManager(context),
    private val primaryModel: String = RetrofitClient.DEFAULT_MODEL,
    private val fallbackModel: String = RetrofitClient.FALLBACK_MODEL
) {
    val memories: Flow<List<MemoryEntity>> = memoryDao.getAllMemories()
    val recentLogs: Flow<List<LogEntity>> = logDao.getRecentLogs(100)

    private val historyMutex = Mutex()
    private val conversationHistory = mutableListOf<GeminiContent>()
    private var historyLoadedFromDb = false

    companion object {
        private const val MAX_HISTORY_MESSAGES = 8 // 4 complete (user, model) pairs
        private const val MAX_MEMORY_CONTEXT = 5
        private val REMEMBER_PREFIX_REGEX = Regex("^(?:remember\\s+that\\s+|remember\\s+)", RegexOption.IGNORE_CASE)
        private val PLACEHOLDER_KEYS = setOf(
            "MY_GEMINI_API_KEY",
            "YOUR_API_KEY",
            "YOUR_GEMINI_API_KEY",
            "PLACEHOLDER",
            "REPLACE_ME"
        )

        fun isApiKeyConfigured(rawKey: String?): Boolean {
            val trimmed = rawKey?.trim().orEmpty()
            return trimmed.isNotEmpty() && !PLACEHOLDER_KEYS.contains(trimmed.uppercase(Locale.US))
        }

        fun extractRememberText(input: String): String? {
            val trimmed = input.trim()
            if (!REMEMBER_PREFIX_REGEX.containsMatchIn(trimmed)) return null
            val stripped = trimmed.replaceFirst(REMEMBER_PREFIX_REGEX, "").trim()
            return stripped.takeIf { it.isNotBlank() }
        }
    }

    suspend fun log(tag: String, message: String, level: String = "INFO") {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.US)
        val timestamp = sdf.format(Date())
        withContext(Dispatchers.IO) {
            logDao.insertLog(
                LogEntity(
                    timestamp = timestamp,
                    tag = tag,
                    message = message,
                    level = level
                )
            )
        }
    }

    suspend fun clearLogs() {
        withContext(Dispatchers.IO) {
            logDao.clearLogs()
        }
    }

    suspend fun clearConversationHistory() {
        historyMutex.withLock {
            conversationHistory.clear()
            historyLoadedFromDb = true
        }
        withContext(Dispatchers.IO) {
            conversationDao?.clearAll()
        }
    }

    suspend fun saveMemory(category: String, key: String, value: String) {
        val cleanKey = key.trim()
        val cleanValue = value.trim()
        if (cleanKey.isEmpty() || cleanValue.isEmpty()) return
        withContext(Dispatchers.IO) {
            memoryDao.insertMemory(
                MemoryEntity(
                    category = category.trim().uppercase(Locale.US).ifBlank { "CUSTOM" },
                    key = cleanKey,
                    value = cleanValue
                )
            )
        }
    }

    suspend fun deleteMemory(memory: MemoryEntity) {
        withContext(Dispatchers.IO) {
            memoryDao.deleteMemory(memory)
        }
    }

    suspend fun searchMemories(query: String): List<MemoryEntity> {
        return withContext(Dispatchers.IO) {
            memoryDao.searchMemories(query)
        }
    }

    suspend fun getConversationSnapshot(): List<GeminiContent> = historyMutex.withLock {
        ensureHistoryLoadedLocked()
        conversationHistory.toList()
    }

    suspend fun processQuery(
        prompt: String,
        assistantName: String,
        userName: String,
        telemetry: TelemetryData
    ): String {
        return processQueryStructured(prompt, assistantName, userName, telemetry).text
    }

    suspend fun processQueryStructured(
        prompt: String,
        assistantName: String,
        userName: String,
        telemetry: TelemetryData
    ): QueryResponse = withContext(Dispatchers.IO) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) {
            return@withContext QueryResponse(
                text = "Please provide a command or question, $userName.",
                isError = false,
                source = QueryResponse.Source.LOCAL_PROTOCOL
            )
        }
        val lower = trimmed.lowercase(Locale.US)

        // 1. Local device commands (app launching, YouTube, WhatsApp, web, hardware, time/date)
        val localResult = deviceCommandManager.tryHandleCommand(trimmed, userName, assistantName, telemetry)
        if (localResult is LocalCommandResult.Handled) {
            if (localResult.systemLog != null) {
                log("SYS", localResult.systemLog, "INFO")
            }
            return@withContext QueryResponse(
                text = localResult.speechResponse,
                isError = false,
                source = QueryResponse.Source.DEVICE_COMMAND
            )
        }

        // 2. Narrowly matched built-in local protocols (avoid swallowing general Gemini questions)
        val rememberedText = extractRememberText(trimmed)
        if (rememberedText != null) {
            val key = "Note_${System.currentTimeMillis() % 100000}"
            saveMemory("NOTE", key, rememberedText)
            log("MEM", "Saved: $rememberedText", "INFO")
            return@withContext QueryResponse(
                text = "Saved to your local memory bank, $userName: \"$rememberedText\".",
                isError = false,
                source = QueryResponse.Source.LOCAL_PROTOCOL
            )
        }

        when {
            isStatusReportCommand(lower) -> {
                log("SYS", "Executed local device status report", "INFO")
                return@withContext QueryResponse(
                    text = executeStatusReport(telemetry, userName),
                    isError = false,
                    source = QueryResponse.Source.LOCAL_PROTOCOL
                )
            }
            isSecuritySweepCommand(lower) -> {
                log("SYS", "Executed limited local diagnostic check", "INFO")
                return@withContext QueryResponse(
                    text = executeLocalDiagnosticSummary(telemetry, userName),
                    isError = false,
                    source = QueryResponse.Source.LOCAL_PROTOCOL
                )
            }
            isMorningBriefingCommand(lower) -> {
                log("SYS", "Executed local morning briefing", "INFO")
                return@withContext QueryResponse(
                    text = executeMorningBriefing(telemetry, userName),
                    isError = false,
                    source = QueryResponse.Source.LOCAL_PROTOCOL
                )
            }
            isBatteryStatusCommand(lower) -> {
                log("SYS", "Reported battery telemetry", "INFO")
                return@withContext QueryResponse(
                    text = executeBatteryReport(telemetry, userName),
                    isError = false,
                    source = QueryResponse.Source.LOCAL_PROTOCOL
                )
            }
            lower == "weather" ||
                lower == "report atmospheric and weather conditions" ||
                lower == "what is the weather" ||
                lower == "check weather" -> {
                log("SYS", "Weather requested: no live weather API configured", "WARN")
                return@withContext QueryResponse(
                    text = "Live weather data is not available offline, $userName. This app does not include a weather API integration or local weather sensors.",
                    isError = false,
                    source = QueryResponse.Source.LOCAL_PROTOCOL
                )
            }
            lower.contains("what do you remember") ||
                lower == "my memories" ||
                lower == "show memories" ||
                lower == "list memories" -> {
                val mems = memoryDao.searchMemories("")
                val text = if (mems.isEmpty()) {
                    "Your local memory bank is empty, $userName. Say \"remember ...\" to save a note."
                } else {
                    val summary = mems.take(5).joinToString("; ") { "${it.key}: ${it.value}" }
                    "Here are your latest saved memories, $userName: $summary."
                }
                return@withContext QueryResponse(
                    text = text,
                    isError = false,
                    source = QueryResponse.Source.LOCAL_PROTOCOL
                )
            }
            lower == "clear logs" || lower == "clear terminal" -> {
                clearLogs()
                return@withContext QueryResponse(
                    text = "Terminal logs cleared, $userName.",
                    isError = false,
                    source = QueryResponse.Source.LOCAL_PROTOCOL
                )
            }
            lower == "clear chat" || lower == "clear conversation" || lower == "reset conversation" -> {
                clearConversationHistory()
                log("SYS", "Conversation history cleared", "INFO")
                return@withContext QueryResponse(
                    text = "Conversation context cleared, $userName.",
                    isError = false,
                    source = QueryResponse.Source.LOCAL_PROTOCOL
                )
            }
        }

        // 3. Generative AI query via Gemini API
        when (val result = queryGemini(trimmed, assistantName, userName, telemetry)) {
            is GeminiResult.Success -> {
                QueryResponse(
                    text = result.text,
                    isError = false,
                    source = QueryResponse.Source.GEMINI
                )
            }
            is GeminiResult.NotConfigured -> {
                log("API_INFO", "Gemini request skipped: GEMINI_API_KEY not configured", "WARN")
                QueryResponse(
                    text = result.userMessage,
                    isError = true,
                    source = QueryResponse.Source.CONFIG_REQUIRED
                )
            }
            is GeminiResult.Error -> {
                log("API_ERR", result.diagnosticMessage, "WARN")
                QueryResponse(
                    text = result.userMessage,
                    isError = true,
                    source = QueryResponse.Source.ERROR
                )
            }
        }
    }

    suspend fun queryGemini(
        prompt: String,
        assistantName: String,
        userName: String,
        telemetry: TelemetryData
    ): GeminiResult {
        val apiKey = apiKeyProvider().trim()
        if (!isApiKeyConfigured(apiKey)) {
            return GeminiResult.NotConfigured(
                "Gemini is not configured, $userName. Add your GEMINI_API_KEY in the AI Studio Secrets panel to answer general AI questions. Local device commands still work."
            )
        }

        val relevantMemories = try {
            val all = memoryDao.searchMemories("")
            val words = prompt.lowercase(Locale.US)
                .split(Regex("\\W+"))
                .filter { it.length >= 3 }
                .toSet()
            val scored = all.filter { mem ->
                words.any { word ->
                    mem.key.lowercase(Locale.US).contains(word) ||
                        mem.value.lowercase(Locale.US).contains(word)
                }
            }
            (scored.ifEmpty { all }).take(MAX_MEMORY_CONTEXT)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            emptyList()
        }

        val systemPrompt = buildSystemPrompt(assistantName, userName, telemetry, relevantMemories)

        val requestContents = historyMutex.withLock {
            ensureHistoryLoadedLocked()
            val sanitized = normalizeAlternatingHistory(conversationHistory)
            sanitized + GeminiContent(role = "user", parts = listOf(GeminiPart(text = prompt)))
        }

        val request = GeminiRequest(
            contents = requestContents,
            systemInstruction = GeminiContent(parts = listOf(GeminiPart(text = systemPrompt))),
            generationConfig = GeminiGenerationConfig(temperature = null, maxOutputTokens = 1024)
        )

        val modelsToTry = listOf(primaryModel, fallbackModel).distinct()
        var lastError: GeminiResult.Error? = null

        for ((index, model) in modelsToTry.withIndex()) {
            try {
                val response = apiService.generateContent(
                    model = model,
                    apiKey = apiKey,
                    request = request
                )
                val parsedResult = parseGeminiResponse(response, model, userName)
                if (parsedResult is GeminiResult.Success) {
                    persistSuccessfulTurn(prompt, parsedResult.text)
                    return parsedResult
                } else if (parsedResult is GeminiResult.Error) {
                    return parsedResult
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: HttpException) {
                val rawBody = try {
                    e.response()?.errorBody()?.string()
                } catch (_: Exception) {
                    null
                }
                val serverMessage = RetrofitClient.parseErrorMessage(rawBody)
                val code = e.code()
                val err = mapHttpError(code, model, serverMessage, userName)
                lastError = err

                val hasFallback = index < modelsToTry.lastIndex
                if (code == 404 && hasFallback) {
                    log(
                        "API_INFO",
                        "Model $model returned HTTP 404; trying fallback ${modelsToTry[index + 1]}.",
                        "INFO"
                    )
                    continue
                }
                return err
            } catch (e: SocketTimeoutException) {
                return GeminiResult.Error(
                    userMessage = "The Gemini request timed out, $userName. Please check your connection and try again.",
                    diagnosticMessage = "Gemini timeout: ${e.message ?: "SocketTimeoutException"}"
                )
            } catch (e: UnknownHostException) {
                return GeminiResult.Error(
                    userMessage = "No internet connection detected, $userName. Local device commands remain available.",
                    diagnosticMessage = "Gemini offline (UnknownHostException): ${e.message}"
                )
            } catch (e: IOException) {
                return GeminiResult.Error(
                    userMessage = "Network connection failed while contacting Gemini, $userName. Please try again.",
                    diagnosticMessage = "Gemini I/O error: ${e.message ?: e.javaClass.simpleName}"
                )
            } catch (e: Exception) {
                return GeminiResult.Error(
                    userMessage = "Unexpected error communicating with Gemini, $userName.",
                    diagnosticMessage = "Gemini unexpected error: ${e.javaClass.simpleName}: ${e.message}"
                )
            }
        }

        return lastError ?: GeminiResult.Error(
            userMessage = "Unable to reach Gemini right now, $userName.",
            diagnosticMessage = "Gemini link exhausted all configured models without a response"
        )
    }

    internal fun parseGeminiResponse(
        response: GeminiResponse,
        model: String,
        userName: String
    ): GeminiResult {
        val blockReason = response.promptFeedback?.blockReason
        if (!blockReason.isNullOrBlank()) {
            val detail = response.promptFeedback.blockReasonMessage
            return GeminiResult.Error(
                userMessage = "Gemini blocked that request ($blockReason), $userName.",
                diagnosticMessage = "Gemini prompt blocked: $blockReason${if (!detail.isNullOrBlank()) " - $detail" else ""}"
            )
        }

        val apiError = response.error?.message
        if (!apiError.isNullOrBlank()) {
            return GeminiResult.Error(
                userMessage = "Gemini returned an error, $userName: $apiError",
                diagnosticMessage = "Gemini payload error (${response.error.code}): $apiError",
                httpCode = response.error.code
            )
        }

        val candidates = response.candidates
        if (candidates.isNullOrEmpty()) {
            return GeminiResult.Error(
                userMessage = "Gemini returned an empty response, $userName. Please rephrase and try again.",
                diagnosticMessage = "Gemini HTTP 200 returned no candidates for model $model"
            )
        }

        val candidate = candidates.first()
        val finishReason = candidate.finishReason
        val replyText = candidate.content?.parts
            ?.mapNotNull { it.text.takeIf { t -> t.isNotBlank() } }
            ?.joinToString("")
            ?.trim()
            .orEmpty()

        if (replyText.isEmpty()) {
            val reasonText = when (finishReason) {
                "SAFETY" -> "Response was filtered by Gemini safety policies"
                "RECITATION" -> "Response was stopped due to recitation checks"
                "MAX_TOKENS" -> "Response reached token limit before generating visible text"
                else -> "Response contained no text output"
            }
            return GeminiResult.Error(
                userMessage = "$reasonText, $userName.",
                diagnosticMessage = "Gemini empty candidate text (finishReason=${finishReason ?: "UNKNOWN"}, model=$model)"
            )
        }

        val finalText = if (finishReason == "MAX_TOKENS") {
            "$replyText\n\n(Response truncated at token limit.)"
        } else {
            replyText
        }

        return GeminiResult.Success(
            text = finalText,
            model = model,
            finishReason = finishReason
        )
    }

    private fun mapHttpError(
        code: Int,
        model: String,
        serverMessage: String?,
        userName: String
    ): GeminiResult.Error {
        val detailSuffix = if (!serverMessage.isNullOrBlank()) " ($serverMessage)" else ""
        return when (code) {
            400 -> GeminiResult.Error(
                userMessage = "Gemini rejected the request format (HTTP 400), $userName.$detailSuffix",
                diagnosticMessage = "HTTP 400 for $model: ${serverMessage ?: "Bad request"}",
                httpCode = 400
            )
            401 -> GeminiResult.Error(
                userMessage = "Gemini authentication failed (HTTP 401), $userName. Verify GEMINI_API_KEY in the Secrets panel.",
                diagnosticMessage = "HTTP 401 Unauthorized for $model: ${serverMessage ?: "Invalid or missing API key"}",
                httpCode = 401
            )
            403 -> GeminiResult.Error(
                userMessage = "Gemini access denied (HTTP 403), $userName. Check API key permissions and billing/quota settings.",
                diagnosticMessage = "HTTP 403 Forbidden for $model: ${serverMessage ?: "Access denied"}",
                httpCode = 403
            )
            404 -> GeminiResult.Error(
                userMessage = "Configured Gemini model '$model' was not found (HTTP 404), $userName.",
                diagnosticMessage = "HTTP 404 Not Found for $model: ${serverMessage ?: "Model unavailable"}",
                httpCode = 404
            )
            429 -> GeminiResult.Error(
                userMessage = "Gemini rate limit or quota reached (HTTP 429), $userName. Please wait and try again.",
                diagnosticMessage = "HTTP 429 Too Many Requests for $model: ${serverMessage ?: "Quota exceeded"}",
                httpCode = 429
            )
            500 -> GeminiResult.Error(
                userMessage = "Gemini experienced an internal server error (HTTP 500), $userName. Please retry shortly.",
                diagnosticMessage = "HTTP 500 Internal Server Error for $model: ${serverMessage ?: "Server error"}",
                httpCode = 500
            )
            503 -> GeminiResult.Error(
                userMessage = "Gemini is temporarily unavailable (HTTP 503), $userName. Please retry shortly.",
                diagnosticMessage = "HTTP 503 Service Unavailable for $model: ${serverMessage ?: "Overloaded/unavailable"}",
                httpCode = 503
            )
            else -> GeminiResult.Error(
                userMessage = "Gemini request failed (HTTP $code), $userName.$detailSuffix",
                diagnosticMessage = "HTTP $code for $model: ${serverMessage ?: "Unknown HTTP error"}",
                httpCode = code
            )
        }
    }

    private suspend fun ensureHistoryLoadedLocked() {
        if (historyLoadedFromDb) return
        historyLoadedFromDb = true
        val stored = try {
            withContext(Dispatchers.IO) {
                conversationDao?.getRecentMessages(MAX_HISTORY_MESSAGES).orEmpty()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            emptyList()
        }
        val mapped = stored.mapNotNull { entity ->
            if ((entity.role == "user" || entity.role == "model") && entity.content.isNotBlank()) {
                GeminiContent(role = entity.role, parts = listOf(GeminiPart(text = entity.content)))
            } else {
                null
            }
        }
        conversationHistory.clear()
        conversationHistory.addAll(normalizeAlternatingHistory(mapped))
    }

    private suspend fun persistSuccessfulTurn(userPrompt: String, modelReply: String) {
        historyMutex.withLock {
            ensureHistoryLoadedLocked()
            conversationHistory.add(
                GeminiContent(role = "user", parts = listOf(GeminiPart(text = userPrompt)))
            )
            conversationHistory.add(
                GeminiContent(role = "model", parts = listOf(GeminiPart(text = modelReply)))
            )
            val trimmed = normalizeAlternatingHistory(conversationHistory)
            conversationHistory.clear()
            conversationHistory.addAll(trimmed)
        }
        withContext(Dispatchers.IO) {
            conversationDao?.insertMessages(
                listOf(
                    ConversationEntity(role = "user", content = userPrompt),
                    ConversationEntity(role = "model", content = modelReply)
                )
            )
        }
    }

    private fun normalizeAlternatingHistory(items: List<GeminiContent>): List<GeminiContent> {
        val result = mutableListOf<GeminiContent>()
        for (item in items) {
            val role = item.role
            if (role != "user" && role != "model") continue
            if (result.isEmpty() && role != "user") continue
            if (result.isNotEmpty() && result.last().role == role) {
                // Keep latest entry for duplicate consecutive role to preserve strict alternation.
                result[result.lastIndex] = item
            } else {
                result.add(item)
            }
        }
        // History passed before appending the new user turn must end with a model turn (complete pairs).
        if (result.isNotEmpty() && result.last().role == "user") {
            result.removeAt(result.lastIndex)
        }
        while (result.size > MAX_HISTORY_MESSAGES) {
            // Drop in complete (user, model) pairs so index 0 stays "user".
            if (result.size >= 2) {
                result.removeAt(0)
                result.removeAt(0)
            } else {
                result.clear()
            }
        }
        return result
    }

    private fun buildSystemPrompt(
        assistantName: String,
        userName: String,
        telemetry: TelemetryData,
        memories: List<MemoryEntity>
    ): String {
        val batteryText = telemetry.batteryPct?.let { "$it%" } ?: "N/A"
        val ramText = telemetry.memoryUsagePct?.let { "$it% used" } ?: "N/A"
        val storageText = telemetry.storageFreeGb?.let { "${it.toInt()}GB free" } ?: "N/A"
        val memoryBlock = if (memories.isNotEmpty()) {
            "\nSaved user memories (local):\n" + memories.joinToString("\n") { "- ${it.key}: ${it.value}" }
        } else {
            ""
        }
        return """
            You are $assistantName, a concise, calm, and capable personal AI assistant addressing the user as '$userName'.
            Keep responses clear, accurate, and grounded. Do not invent sensor readings, weather data, or claim device actions were performed.
            Current local telemetry: Battery $batteryText, RAM $ramText, Storage $storageText, Network ${telemetry.networkStatus}.$memoryBlock
        """.trimIndent()
    }

    private fun isStatusReportCommand(lower: String): Boolean {
        return lower == "status" ||
            lower == "system status" ||
            lower == "status report" ||
            lower == "diagnostics" ||
            lower == "diagnostic" ||
            lower == "run diagnostics" ||
            lower.contains("full status report") ||
            lower.contains("system report") ||
            lower.contains("device diagnostics")
    }

    private fun isSecuritySweepCommand(lower: String): Boolean {
        return lower == "security sweep" ||
            lower == "security scan" ||
            lower == "execute security sweep" ||
            lower == "run security sweep" ||
            lower == "local diagnostic check"
    }

    private fun isMorningBriefingCommand(lower: String): Boolean {
        return lower == "briefing" ||
            lower == "morning brief" ||
            lower == "morning briefing" ||
            lower == "provide morning briefing" ||
            lower == "give me a morning briefing"
    }

    private fun isBatteryStatusCommand(lower: String): Boolean {
        return lower == "battery" ||
            lower == "battery status" ||
            lower == "battery level" ||
            lower == "check battery" ||
            lower == "what is my battery" ||
            lower == "how much battery"
    }

    private fun executeStatusReport(telemetry: TelemetryData, userName: String): String {
        val battery = telemetry.batteryPct?.let { "$it%" } ?: "unavailable"
        val powerSource = if (telemetry.isCharging) "charging power" else "battery power"
        val ram = telemetry.memoryUsagePct?.let { "$it%" } ?: "unavailable"
        val storage = telemetry.storageFreeGb?.let { "${it.toInt()} GB free" } ?: "unavailable"
        return "Local device status, $userName: Battery is $battery on $powerSource. RAM usage is $ram. Storage has $storage. Network transport reports ${telemetry.networkStatus}. CPU governor data is not exposed by Android."
    }

    private fun executeBatteryReport(telemetry: TelemetryData, userName: String): String {
        val battery = telemetry.batteryPct?.let { "$it%" } ?: "unavailable"
        val temp = telemetry.batteryTemp?.let { String.format(Locale.US, "%.1f°C", it) } ?: "unavailable"
        val state = if (telemetry.isCharging) "charging" else "discharging"
        return "Battery is at $battery ($state), $userName. Battery temperature sensor reports $temp."
    }

    private fun executeLocalDiagnosticSummary(telemetry: TelemetryData, userName: String): String {
        val keyState = if (isApiKeyConfigured(apiKeyProvider())) "configured" else "not configured"
        return "Limited local check complete, $userName. Network reports ${telemetry.networkStatus}. Gemini API key is $keyState. Android does not allow apps to run device-wide malware or network intrusion scans; open the Diagnostic panel for verified local checks."
    }

    private fun executeMorningBriefing(telemetry: TelemetryData, userName: String): String {
        val sdf = SimpleDateFormat("EEEE, MMMM d, HH:mm", Locale.getDefault())
        val dateStr = sdf.format(Date())
        val battery = telemetry.batteryPct?.let { "$it%" } ?: "unavailable"
        val temp = telemetry.batteryTemp?.let { String.format(Locale.US, "%.1f°C", it) } ?: "unavailable"
        return "Good day, $userName. It is $dateStr. Battery is at $battery with temperature at $temp. Network reports ${telemetry.networkStatus}. Weather data requires an external weather API."
    }
}
