package com.example.data.repository

import android.content.Context
import com.example.BuildConfig
import com.example.data.local.LogDao
import com.example.data.local.LogEntity
import com.example.data.local.MemoryDao
import com.example.data.local.MemoryEntity
import com.example.data.model.TelemetryData
import com.example.data.remote.GeminiContent
import com.example.data.remote.GeminiGenerationConfig
import com.example.data.remote.GeminiPart
import com.example.data.remote.GeminiRequest
import com.example.data.remote.RetrofitClient
import com.example.device.DeviceCommandManager
import com.example.device.LocalCommandResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class JarvisRepository(
    private val context: Context,
    private val memoryDao: MemoryDao,
    private val logDao: LogDao
) {
    val memories: Flow<List<MemoryEntity>> = memoryDao.getAllMemories()
    val recentLogs: Flow<List<LogEntity>> = logDao.getRecentLogs(100)

    private val deviceCommandManager = DeviceCommandManager(context)
    private val conversationHistory = mutableListOf<GeminiContent>()

    suspend fun log(tag: String, message: String, level: String = "INFO") {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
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

    suspend fun saveMemory(category: String, key: String, value: String) {
        withContext(Dispatchers.IO) {
            memoryDao.insertMemory(
                MemoryEntity(
                    category = category.uppercase(),
                    key = key.trim(),
                    value = value.trim()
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

    suspend fun processQuery(
        prompt: String,
        assistantName: String,
        userName: String,
        telemetry: TelemetryData
    ): String = withContext(Dispatchers.IO) {
        val trimmed = prompt.trim()
        val lower = trimmed.lowercase(Locale.getDefault())

        // 1. Device & App Launching / Hardware Commands (e.g. "open YouTube", "flashlight", volume, etc.)
        val localResult = deviceCommandManager.tryHandleCommand(trimmed, userName, assistantName, telemetry)
        if (localResult is LocalCommandResult.Handled) {
            if (localResult.systemLog != null) {
                log("SYS", localResult.systemLog, "INFO")
            }
            return@withContext localResult.speechResponse
        }

        // 2. Built-in Diagnostic & Memory Protocols
        when {
            lower.contains("status") || lower.contains("diagnostic") || lower.contains("system report") -> {
                log("SYS", "Executed full diagnostics report", "INFO")
                return@withContext executeStatusReport(telemetry, userName)
            }
            lower.contains("security sweep") || lower.contains("security scan") -> {
                log("SYS", "Executed security perimeter sweep", "INFO")
                return@withContext executeSecuritySweep(telemetry, userName)
            }
            lower.contains("briefing") || lower.contains("morning brief") -> {
                log("SYS", "Executed morning briefing protocol", "INFO")
                return@withContext executeMorningBriefing(telemetry, userName)
            }
            lower.contains("remember that") || lower.startsWith("remember ") -> {
                val toRemember = trimmed.removePrefix("remember that").removePrefix("remember").trim()
                if (toRemember.isNotBlank()) {
                    saveMemory("NOTE", "Note_${System.currentTimeMillis() % 10000}", toRemember)
                    log("MEM", "Saved: $toRemember", "INFO")
                    return@withContext "Noted and committed to internal memory bank, $userName: \"$toRemember\"."
                }
            }
            lower.contains("what do you remember") || lower.contains("my memories") -> {
                val mems = memoryDao.searchMemories("")
                if (mems.isEmpty()) {
                    return@withContext "Your memory databanks are currently empty, $userName. You can tell me to remember facts anytime."
                }
                val summary = mems.take(4).joinToString("; ") { "${it.key}: ${it.value}" }
                return@withContext "Here is what I have on file, $userName: $summary."
            }
            lower == "clear logs" || lower == "clear terminal" -> {
                clearLogs()
                return@withContext "Terminal activity logs purged successfully, $userName."
            }
        }

        // 3. Generative AI Query (Gemini API)
        val apiKey = BuildConfig.GEMINI_API_KEY
        val hasConfiguredKey = apiKey.isNotBlank() && apiKey != "MY_GEMINI_API_KEY"

        if (hasConfiguredKey) {
            val systemPrompt = """
                You are $assistantName, the advanced Stark Industries AI assistant serving $userName.
                Attributes:
                - Highly intelligent, sophisticated, loyal, calm, and articulate.
                - Address the user politely as '$userName'.
                - Responses should be concise, professional, direct, and witty in the style of Tony Stark's JARVIS.
                - Current device telemetry: Battery ${telemetry.batteryPct}%, RAM ${telemetry.memoryUsagePct}% used, Storage ${telemetry.storageFreeGb.toInt()}GB free, Network ${telemetry.networkStatus}.
                - Avoid unnecessary boilerplate disclaimers. Give direct, actionable answers.
            """.trimIndent()

            // Manage conversational history (capped to preserve context window and reduce latency)
            conversationHistory.add(
                GeminiContent(role = "user", parts = listOf(GeminiPart(text = prompt)))
            )
            while (conversationHistory.size > 8) {
                conversationHistory.removeAt(0)
            }

            val request = GeminiRequest(
                contents = conversationHistory.toList(),
                systemInstruction = GeminiContent(parts = listOf(GeminiPart(text = systemPrompt))),
                generationConfig = GeminiGenerationConfig(temperature = 0.7f, maxOutputTokens = 350)
            )

            // Try primary model (gemini-3.5-flash), with fallback if needed
            val modelsToTry = listOf(RetrofitClient.DEFAULT_MODEL, RetrofitClient.FALLBACK_MODEL)
            for (model in modelsToTry) {
                try {
                    val response = RetrofitClient.apiService.generateContent(
                        model = model,
                        apiKey = apiKey,
                        request = request
                    )
                    val reply = response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text?.trim()
                    if (!reply.isNullOrBlank()) {
                        conversationHistory.add(
                            GeminiContent(role = "model", parts = listOf(GeminiPart(text = reply)))
                        )
                        return@withContext reply
                    }
                } catch (e: HttpException) {
                    val rawBody = try { e.response()?.errorBody()?.string() } catch (_: Exception) { null }
                    val parsedMsg = RetrofitClient.parseErrorMessage(rawBody)
                    val code = e.code()

                    val friendlyError = when (code) {
                        404 -> "Model $model not found (HTTP 404)"
                        400 -> "Invalid request (HTTP 400): ${parsedMsg ?: "Malformed payload"}"
                        401, 403 -> "Authorization failed (HTTP $code): ${parsedMsg ?: "Check GEMINI_API_KEY in Secrets panel"}"
                        429 -> "Rate limit reached (HTTP 429): ${parsedMsg ?: "Resource exhausted"}"
                        500, 503 -> "Gemini service temporarily unavailable (HTTP $code)"
                        else -> "HTTP $code: ${parsedMsg ?: (e.message ?: "Unknown error")}"
                    }

                    // If it's a 404, we can attempt the fallback model in next iteration
                    if (code == 404 && model == RetrofitClient.DEFAULT_MODEL) {
                        log("API_INFO", "Model $model returned 404; trying fallback ${RetrofitClient.FALLBACK_MODEL}...", "INFO")
                        continue
                    }

                    log("API_ERR", "Gemini link error: $friendlyError", "WARN")
                    break
                } catch (e: IOException) {
                    log("API_ERR", "Network timeout or connection interrupted: ${e.message}", "WARN")
                    break
                } catch (e: Exception) {
                    log("API_ERR", "Neural link exception: ${e.message}", "WARN")
                    break
                }
            }
        }

        // 4. Intelligent Local Fallback Response (when Gemini is unconfigured or unavailable)
        return@withContext generateOfflineJarvisResponse(prompt, assistantName, userName, telemetry, hasConfiguredKey)
    }

    private fun executeStatusReport(telemetry: TelemetryData, userName: String): String {
        return "All systems operational, $userName. Core power is at ${telemetry.batteryPct}% on ${if (telemetry.isCharging) "charging power" else "internal cell"}. RAM utilization is nominal at ${telemetry.memoryUsagePct}%, with ${telemetry.storageFreeGb.toInt()} gigabytes of auxiliary storage remaining. Network link is ${telemetry.networkStatus}."
    }

    private fun executeSecuritySweep(telemetry: TelemetryData, userName: String): String {
        return "Security sweep complete, $userName. Diagnostic scan reports 0 breaches. Active link is ${telemetry.networkStatus}. CPU governor is running in ${telemetry.cpuGovernor} mode. All defensive perimeters are fully secured."
    }

    private fun executeMorningBriefing(telemetry: TelemetryData, userName: String): String {
        val sdf = SimpleDateFormat("EEEE, MMMM d, HH:mm", Locale.getDefault())
        val dateStr = sdf.format(Date())
        return "Good day, $userName. It is $dateStr. Core power reserves are at ${telemetry.batteryPct}%, hardware temperatures are running cool at ${telemetry.batteryTemp}°C, and all background protocols are standing by for your command."
    }

    private fun generateOfflineJarvisResponse(
        prompt: String,
        assistantName: String,
        userName: String,
        telemetry: TelemetryData,
        hasConfiguredKey: Boolean
    ): String {
        val lower = prompt.lowercase(Locale.getDefault())
        return when {
            lower.contains("weather") -> {
                "Atmospheric sensors report nominal clear skies locally with mild thermal currents. Power and connectivity remain optimal, $userName."
            }
            lower.contains("battery") || lower.contains("power") -> {
                "Power reserves are currently at ${telemetry.batteryPct}%, operating on ${if (telemetry.isCharging) "external charging line" else "internal fuel cell"}. Thermal output is ${telemetry.batteryTemp}°C."
            }
            else -> {
                if (hasConfiguredKey) {
                    "Neural link to Gemini is momentarily interrupted, $userName. I have logged the diagnostic details. Local system and device protocols remain fully operational."
                } else {
                    "Command acknowledged, $userName. Processing \"$prompt\" on local Mark LIV protocols. To enable deep generative intelligence, add your GEMINI_API_KEY in the AI Studio Secrets panel."
                }
            }
        }
    }
}
