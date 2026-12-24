package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.database.sqlite.SQLiteDatabase
import android.speech.SpeechRecognizer
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ConversationDao
import com.example.data.local.ConversationEntity
import com.example.data.local.JarvisDatabase
import com.example.data.local.LogEntity
import com.example.data.local.MemoryEntity
import com.example.data.model.HudTheme
import com.example.data.model.TelemetryData
import com.example.data.remote.GeminiApiService
import com.example.data.remote.GeminiCandidate
import com.example.data.remote.GeminiContent
import com.example.data.remote.GeminiGenerationConfig
import com.example.data.remote.GeminiPart
import com.example.data.remote.GeminiPromptFeedback
import com.example.data.remote.GeminiRequest
import com.example.data.remote.GeminiResponse
import com.example.data.remote.RetrofitClient
import com.example.data.repository.GeminiResult
import com.example.data.repository.JarvisRepository
import com.example.data.repository.QueryResponse
import com.example.data.repository.SettingsRepository
import com.example.data.repository.TelemetryRepository
import com.example.device.DeviceCommandManager
import com.example.device.LocalCommandResult
import com.example.speech.SpeechManager
import com.example.speech.TtsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import retrofit2.HttpException
import retrofit2.Response
import retrofit2.http.Header
import retrofit2.http.POST
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JarvisProductionTest {

    private lateinit var context: Context
    private lateinit var db: JarvisDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, JarvisDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun fakeApi(
        handler: suspend (model: String, apiKey: String, request: GeminiRequest) -> GeminiResponse
    ): GeminiApiService = object : GeminiApiService {
        override suspend fun generateContent(
            model: String,
            apiKey: String,
            request: GeminiRequest
        ): GeminiResponse = handler(model, apiKey, request)
    }

    private fun httpError(code: Int, jsonBody: String): HttpException {
        val body = jsonBody.toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<GeminiResponse>(code, body))
    }

    private fun createRepo(
        api: GeminiApiService,
        apiKey: String = "test-key-value",
        conversationDao: ConversationDao? = db.conversationDao()
    ): JarvisRepository {
        return JarvisRepository(
            context = context,
            memoryDao = db.memoryDao(),
            logDao = db.logDao(),
            conversationDao = conversationDao,
            apiService = api,
            apiKeyProvider = { apiKey }
        )
    }

    // -------------------------------------------------------------------------
    // 1. Gemini Request Serialization & Header Security
    // -------------------------------------------------------------------------

    @Test
    fun `gemini request json omits null temperature and uses x-goog-api-key header`() {
        val request = GeminiRequest(
            contents = listOf(GeminiContent(role = "user", parts = listOf(GeminiPart("Hello")))),
            systemInstruction = GeminiContent(parts = listOf(GeminiPart("Be concise"))),
            generationConfig = GeminiGenerationConfig(temperature = null, maxOutputTokens = 1024)
        )
        val json = RetrofitClient.moshi.adapter(GeminiRequest::class.java).toJson(request)
        assertTrue(json.contains("\"maxOutputTokens\":1024"))
        assertFalse("null temperature should not be serialized", json.contains("temperature"))
        assertTrue(json.contains("\"systemInstruction\""))

        // Verify Retrofit interface uses Header annotation for API key (not Query)
        val method = GeminiApiService::class.java.declaredMethods.first { it.name == "generateContent" }
        assertNotNull(method.getAnnotation(POST::class.java))
        val headerAnnotation = method.parameterAnnotations[1].filterIsInstance<Header>().firstOrNull()
        assertNotNull("API key parameter must use @Header", headerAnnotation)
        assertEquals("x-goog-api-key", headerAnnotation?.value)
    }

    @Test
    fun `api key validation rejects blank and placeholder keys`() {
        assertFalse(JarvisRepository.isApiKeyConfigured(""))
        assertFalse(JarvisRepository.isApiKeyConfigured("   "))
        assertFalse(JarvisRepository.isApiKeyConfigured("MY_GEMINI_API_KEY"))
        assertFalse(JarvisRepository.isApiKeyConfigured("your_api_key"))
        assertTrue(JarvisRepository.isApiKeyConfigured("real-configured-key"))
    }

    // -------------------------------------------------------------------------
    // 2. Gemini Response Parsing
    // -------------------------------------------------------------------------

    @Test
    fun `parseGeminiResponse joins multiple parts and flags MAX_TOKENS`() {
        val repo = createRepo(fakeApi { _, _, _ -> GeminiResponse() })
        val response = GeminiResponse(
            candidates = listOf(
                GeminiCandidate(
                    content = GeminiContent(
                        role = "model",
                        parts = listOf(GeminiPart("Part one "), GeminiPart("part two."))
                    ),
                    finishReason = "MAX_TOKENS"
                )
            )
        )
        val parsed = repo.parseGeminiResponse(response, "gemini-3.6-flash", "Sir")
        assertTrue(parsed is GeminiResult.Success)
        val success = parsed as GeminiResult.Success
        assertTrue(success.text.startsWith("Part one part two."))
        assertTrue(success.text.contains("truncated", ignoreCase = true))
    }

    @Test
    fun `parseGeminiResponse handles empty candidates, SAFETY, and promptFeedback blockReason`() {
        val repo = createRepo(fakeApi { _, _, _ -> GeminiResponse() })

        val empty = repo.parseGeminiResponse(GeminiResponse(candidates = emptyList()), "gemini-3.6-flash", "Sir")
        assertTrue(empty is GeminiResult.Error)

        val blocked = repo.parseGeminiResponse(
            GeminiResponse(promptFeedback = GeminiPromptFeedback(blockReason = "SAFETY", blockReasonMessage = "Unsafe")),
            "gemini-3.6-flash",
            "Sir"
        )
        assertTrue(blocked is GeminiResult.Error)
        assertTrue((blocked as GeminiResult.Error).userMessage.contains("SAFETY"))

        val safetyFinish = repo.parseGeminiResponse(
            GeminiResponse(candidates = listOf(GeminiCandidate(content = null, finishReason = "SAFETY"))),
            "gemini-3.6-flash",
            "Sir"
        )
        assertTrue(safetyFinish is GeminiResult.Error)
        assertTrue((safetyFinish as GeminiResult.Error).userMessage.contains("safety", ignoreCase = true))
    }

    // -------------------------------------------------------------------------
    // 3. HTTP Error Codes, 404 Fallback, Timeouts, Offline, Cancellation
    // -------------------------------------------------------------------------

    @Test
    fun `gemini http errors 400 401 403 429 500 503 return meaningful messages`() = runTest {
        val codes = listOf(400, 401, 403, 429, 500, 503)
        for (code in codes) {
            val repo = createRepo(
                fakeApi { _, _, _ ->
                    throw httpError(code, """{"error":{"code":$code,"message":"Server detail $code"}}""")
                }
            )
            val result = repo.queryGemini("explain gravity", "JARVIS", "Sir", TelemetryData())
            assertTrue("Expected Error for HTTP $code", result is GeminiResult.Error)
            val err = result as GeminiResult.Error
            assertEquals(code, err.httpCode)
            assertTrue("Message should mention HTTP $code: ${err.userMessage}", err.userMessage.contains("HTTP $code"))
        }
    }

    @Test
    fun `gemini 404 on primary retries fallback model successfully`() = runTest {
        val modelsCalled = mutableListOf<String>()
        val repo = createRepo(
            fakeApi { model, _, _ ->
                modelsCalled.add(model)
                if (model == RetrofitClient.DEFAULT_MODEL) {
                    throw httpError(404, """{"error":{"code":404,"message":"Model missing"}}""")
                }
                GeminiResponse(
                    candidates = listOf(
                        GeminiCandidate(
                            content = GeminiContent("model", listOf(GeminiPart("Fallback worked."))),
                            finishReason = "STOP"
                        )
                    )
                )
            }
        )
        val result = repo.queryGemini("explain relativity", "JARVIS", "Sir", TelemetryData())
        assertEquals(listOf(RetrofitClient.DEFAULT_MODEL, RetrofitClient.FALLBACK_MODEL), modelsCalled)
        assertTrue(result is GeminiResult.Success)
        assertEquals("Fallback worked.", (result as GeminiResult.Success).text)
    }

    @Test
    fun `gemini timeout and offline return clear errors and cancellation is rethrown`() = runTest {
        val timeoutRepo = createRepo(fakeApi { _, _, _ -> throw SocketTimeoutException("read timed out") })
        val timeoutResult = timeoutRepo.queryGemini("hello world question", "JARVIS", "Sir", TelemetryData())
        assertTrue(timeoutResult is GeminiResult.Error)
        assertTrue((timeoutResult as GeminiResult.Error).userMessage.contains("timed out", ignoreCase = true))

        val offlineRepo = createRepo(fakeApi { _, _, _ -> throw UnknownHostException("no host") })
        val offlineResult = offlineRepo.queryGemini("hello world question", "JARVIS", "Sir", TelemetryData())
        assertTrue(offlineResult is GeminiResult.Error)
        assertTrue((offlineResult as GeminiResult.Error).userMessage.contains("no internet", ignoreCase = true))

        val ioRepo = createRepo(fakeApi { _, _, _ -> throw IOException("reset by peer") })
        val ioResult = ioRepo.queryGemini("hello world question", "JARVIS", "Sir", TelemetryData())
        assertTrue(ioResult is GeminiResult.Error)

        val cancelRepo = createRepo(fakeApi { _, _, _ -> throw CancellationException("cancelled") })
        var caughtCancel = false
        try {
            cancelRepo.queryGemini("hello world question", "JARVIS", "Sir", TelemetryData())
        } catch (_: CancellationException) {
            caughtCancel = true
        }
        assertTrue("CancellationException must be rethrown", caughtCancel)
    }

    // -------------------------------------------------------------------------
    // 4. Conversation History (No Failed Turns, Pair Trimming, Persistence)
    // -------------------------------------------------------------------------

    @Test
    fun `conversation history skips failed turns and trims in complete pairs starting with user`() = runTest {
        var shouldFail = false
        var turn = 0
        val capturedRequests = mutableListOf<GeminiRequest>()

        val repo = createRepo(
            fakeApi { _, _, req ->
                capturedRequests.add(req)
                if (shouldFail) throw IOException("Temporary failure")
                turn++
                GeminiResponse(
                    candidates = listOf(
                        GeminiCandidate(
                            content = GeminiContent("model", listOf(GeminiPart("Reply $turn"))),
                            finishReason = "STOP"
                        )
                    )
                )
            }
        )

        // Failed request must NOT pollute history
        shouldFail = true
        val failed = repo.queryGemini("Failed prompt", "JARVIS", "Sir", TelemetryData())
        assertTrue(failed is GeminiResult.Error)
        assertTrue("History must remain empty after failure", repo.getConversationSnapshot().isEmpty())

        // Execute 6 successful turns (history max is 8 = 4 pairs)
        shouldFail = false
        for (i in 1..6) {
            val res = repo.queryGemini("Prompt $i", "JARVIS", "Sir", TelemetryData())
            assertTrue(res is GeminiResult.Success)
        }

        val snapshot = repo.getConversationSnapshot()
        assertEquals(8, snapshot.size)
        assertEquals("user", snapshot.first().role)
        assertEquals("model", snapshot.last().role)
        assertEquals("Prompt 3", snapshot.first().parts.first().text)

        // Verify persisted into Room and loaded cleanly by a new repository instance
        val secondRepo = createRepo(
            fakeApi { _, _, _ ->
                GeminiResponse(
                    candidates = listOf(
                        GeminiCandidate(GeminiContent("model", listOf(GeminiPart("Restored ok"))), "STOP")
                    )
                )
            }
        )
        val restored = secondRepo.getConversationSnapshot()
        assertEquals(8, restored.size)
        assertEquals("user", restored.first().role)
    }

    @Test
    fun `memories are injected into gemini systemInstruction`() = runTest {
        var capturedSystem = ""
        db.memoryDao().insertMemory(MemoryEntity(category = "CUSTOM", key = "Coffee", value = "Black espresso"))
        val repo = createRepo(
            fakeApi { _, _, req ->
                capturedSystem = req.systemInstruction?.parts?.firstOrNull()?.text.orEmpty()
                GeminiResponse(
                    candidates = listOf(
                        GeminiCandidate(GeminiContent("model", listOf(GeminiPart("Noted."))), "STOP")
                    )
                )
            }
        )
        repo.queryGemini("What coffee do I like?", "JARVIS", "Sir", TelemetryData())
        assertTrue(capturedSystem.contains("Coffee"))
        assertTrue(capturedSystem.contains("Black espresso"))
    }

    // -------------------------------------------------------------------------
    // 5. Query Routing, Remember Case-Insensitivity & Honest Local Responses
    // -------------------------------------------------------------------------

    @Test
    fun `remember strips prefix case-insensitively and saves memory`() = runTest {
        assertEquals("buy milk", JarvisRepository.extractRememberText("Remember that buy milk"))
        assertEquals("call mom", JarvisRepository.extractRememberText("REMEMBER call mom"))
        assertNull(JarvisRepository.extractRememberText("What do you remember?"))

        val repo = createRepo(fakeApi { _, _, _ -> GeminiResponse() })
        val resp = repo.processQueryStructured("Remember that project alpha launches Friday", "JARVIS", "Sir", TelemetryData())
        assertEquals(QueryResponse.Source.LOCAL_PROTOCOL, resp.source)
        val saved = db.memoryDao().searchMemories("alpha")
        assertEquals(1, saved.size)
        assertEquals("project alpha launches Friday", saved.first().value)
    }

    @Test
    fun `general status and battery questions route to Gemini instead of local intercept`() = runTest {
        val repo = createRepo(
            fakeApi { _, _, _ ->
                GeminiResponse(
                    candidates = listOf(
                        GeminiCandidate(GeminiContent("model", listOf(GeminiPart("Gemini answer."))), "STOP")
                    )
                )
            }
        )
        val q1 = repo.processQueryStructured(
            "What is the status of the James Webb telescope?",
            "JARVIS",
            "Sir",
            TelemetryData()
        )
        assertEquals(QueryResponse.Source.GEMINI, q1.source)

        val q2 = repo.processQueryStructured(
            "Explain how a lithium battery works",
            "JARVIS",
            "Sir",
            TelemetryData()
        )
        assertEquals(QueryResponse.Source.GEMINI, q2.source)
    }

    @Test
    fun `weather and security sweep do not fabricate sensor data`() = runTest {
        val repo = createRepo(fakeApi { _, _, _ -> GeminiResponse() })
        val weather = repo.processQueryStructured("Report atmospheric and weather conditions", "JARVIS", "Sir", TelemetryData())
        assertFalse(weather.text.contains("clear skies", ignoreCase = true))
        assertTrue(weather.text.contains("not available", ignoreCase = true))

        val sec = repo.processQueryStructured("Execute security sweep", "JARVIS", "Sir", TelemetryData())
        assertFalse(sec.text.contains("0 breaches", ignoreCase = true))
        assertTrue(sec.text.contains("not allow", ignoreCase = true))
    }

    // -------------------------------------------------------------------------
    // 6. Room Migration 1 -> 2 & LogDao Chronological Order
    // -------------------------------------------------------------------------

    @Test
    fun `room migration 1 to 2 preserves memories and terminal logs`() {
        val dbName = "migration_test.db"
        context.deleteDatabase(dbName)

        // Create schema v1 manually via FrameworkSQLiteOpenHelper
        val callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `memories` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `category` TEXT NOT NULL,
                        `key` TEXT NOT NULL,
                        `value` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `terminal_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestamp` TEXT NOT NULL,
                        `tag` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `level` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("INSERT INTO memories (category, `key`, `value`, timestamp) VALUES ('CUSTOM', 'Home', 'Stark Tower', 1000)")
                db.execSQL("INSERT INTO terminal_logs (timestamp, tag, message, level) VALUES ('10:00:00', 'SYS', 'Booted v1', 'INFO')")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        // Open through Room with MIGRATION_1_2
        val migrated = Room.databaseBuilder(context, JarvisDatabase::class.java, dbName)
            .addMigrations(JarvisDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        runTest {
            val memories = migrated.memoryDao().searchMemories("")
            assertEquals(1, memories.size)
            assertEquals("Home", memories.first().key)
            assertEquals("Stark Tower", memories.first().value)

            val logs = migrated.logDao().getRecentLogs(10).first()
            assertEquals(1, logs.size)
            assertEquals("Booted v1", logs.first().message)

            // Verify new conversation_messages table works
            migrated.conversationDao().insertMessage(ConversationEntity(role = "user", content = "Hi"))
            assertEquals(1, migrated.conversationDao().getRecentMessages(10).size)
        }
        migrated.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun `logDao returns newest entries in chronological ascending order`() = runTest {
        db.logDao().insertLog(LogEntity(timestamp = "01:00:01", tag = "SYS", message = "First"))
        db.logDao().insertLog(LogEntity(timestamp = "01:00:02", tag = "SYS", message = "Second"))
        db.logDao().insertLog(LogEntity(timestamp = "01:00:03", tag = "SYS", message = "Third"))

        val recent = db.logDao().getRecentLogs(2).first()
        assertEquals(listOf("Second", "Third"), recent.map { it.message })
    }

    // -------------------------------------------------------------------------
    // 7. DeviceCommandManager: URL Validation, Truthfulness, App Launch
    // -------------------------------------------------------------------------

    @Test
    fun `validateWebUrl allows http and https domains and rejects unsafe schemes`() {
        assertEquals("https://example.com", DeviceCommandManager.validateWebUrl("example.com"))
        assertEquals("https://openai.com/docs", DeviceCommandManager.validateWebUrl("https://openai.com/docs"))
        assertEquals("http://example.org", DeviceCommandManager.validateWebUrl("http://example.org"))
        assertNull(DeviceCommandManager.validateWebUrl("javascript:alert(1)"))
        assertNull(DeviceCommandManager.validateWebUrl("file:///etc/passwd"))
        assertNull(DeviceCommandManager.validateWebUrl("data:text/html,hi"))
        assertNull(DeviceCommandManager.validateWebUrl("not a url"))
        assertNull(DeviceCommandManager.validateWebUrl("localhost"))
    }

    @Test
    fun `youtube and whatsapp responses are honest about search and compose`() {
        val manager = DeviceCommandManager(context)
        val yt = manager.tryHandleCommand("play jazz on youtube", "Sir", "JARVIS", TelemetryData())
        assertTrue(yt is LocalCommandResult.Handled)
        val ytText = (yt as LocalCommandResult.Handled).speechResponse
        assertTrue("Should describe opening search results: $ytText", ytText.contains("search", ignoreCase = true))

        // Add fake WhatsApp package to ShadowPackageManager
        val spm = Shadows.shadowOf(context.packageManager)
        val waPkg = PackageInfo().apply {
            packageName = "com.whatsapp"
            applicationInfo = ApplicationInfo().apply { packageName = "com.whatsapp" }
        }
        spm.installPackage(waPkg)

        val wa = manager.tryHandleCommand("send a message to rahul on whatsapp saying hello", "Sir", "JARVIS", TelemetryData())
        assertTrue(wa is LocalCommandResult.Handled)
        val waText = (wa as LocalCommandResult.Handled).speechResponse
        assertFalse("Must never claim message was auto-sent: $waText", waText.contains("message sent", ignoreCase = true))
        assertTrue("Should instruct user to tap Send: $waText", waText.contains("tap Send", ignoreCase = true))
        assertTrue("Should strip 'to ' prefix cleanly: $waText", !waText.contains("Choose to rahul", ignoreCase = true))

        val waEmptyRecipient = manager.tryHandleCommand("whatsapp : hi", "Sir", "JARVIS", TelemetryData())
        assertTrue(waEmptyRecipient is LocalCommandResult.Handled)
        assertTrue((waEmptyRecipient as LocalCommandResult.Handled).speechResponse.contains("Who", ignoreCase = true))
    }

    @Test
    fun `app launcher handles installed app and missing app accurately`() {
        val spm = Shadows.shadowOf(context.packageManager)
        val appPkg = "com.test.demoapp"
        val appInfo = ApplicationInfo().apply {
            packageName = appPkg
            nonLocalizedLabel = "DemoNotes"
        }
        val resolveInfo = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = appPkg
                name = "com.test.demoapp.MainActivity"
                applicationInfo = appInfo
            }
        }
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(appPkg)
        spm.addResolveInfoForIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), resolveInfo)
        spm.addResolveInfoForIntent(launchIntent, resolveInfo)
        spm.installPackage(PackageInfo().apply {
            packageName = appPkg
            applicationInfo = appInfo
        })

        val manager = DeviceCommandManager(context)
        val found = manager.tryHandleCommand("open demonotes", "Sir", "JARVIS", TelemetryData())
        assertTrue(found is LocalCommandResult.Handled)
        assertTrue((found as LocalCommandResult.Handled).speechResponse.contains("Opening DemoNotes", ignoreCase = true))

        val missing = manager.tryHandleCommand("open nonexistentappxyz", "Sir", "JARVIS", TelemetryData())
        assertTrue(missing is LocalCommandResult.Handled)
        assertTrue((missing as LocalCommandResult.Handled).speechResponse.contains("does not appear to be installed", ignoreCase = true))
    }

    // -------------------------------------------------------------------------
    // 8. SpeechManager, TtsManager, Telemetry & SettingsRepository
    // -------------------------------------------------------------------------

    @Test
    fun `speech manager maps all error codes cleanly`() {
        val speech = SpeechManager(context)
        val (noMatch, warn1) = speech.mapError(SpeechRecognizer.ERROR_NO_MATCH)
        assertFalse(warn1)
        assertTrue(noMatch.contains("No speech", ignoreCase = true))

        val (timeout, warn2) = speech.mapError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        assertFalse(warn2)
        assertTrue(timeout.contains("timed out", ignoreCase = true))

        val (perm, warn3) = speech.mapError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        assertTrue(warn3)
        assertTrue(perm.contains("permission", ignoreCase = true))

        val (net, warn4) = speech.mapError(SpeechRecognizer.ERROR_NETWORK)
        assertTrue(warn4)
        assertTrue(net.contains("network", ignoreCase = true))

        val (busy, warn5) = speech.mapError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
        assertTrue(warn5)
        assertTrue(busy.contains("busy", ignoreCase = true))

        speech.destroy()
    }

    @Test
    fun `tts manager handles init failure and invokes onDone and chunks long text`() = runTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val failedTts = TtsManager(context, scope) { _, _ -> null }
        assertFalse(failedTts.isReady.value)
        assertNotNull(failedTts.lastError.value)

        var doneCalled = false
        var errorCalled = false
        failedTts.speak(
            text = "Hello",
            onDone = { doneCalled = true },
            onError = { errorCalled = true }
        )
        assertTrue("onDone must still fire so ViewModel does not get stuck", doneCalled)
        assertTrue("onError must fire when TTS is unready", errorCalled)

        val longText = "Sentence one is long. ".repeat(30)
        val chunks = failedTts.chunkText(longText, 120)
        assertTrue("Expected multiple chunks", chunks.size > 1)
        assertTrue(chunks.all { it.length <= 120 })
        failedTts.destroy()
    }

    @Test
    fun `telemetry never fabricates WIFI 6, 5G ULTRA, SECURE, or OVERCLOCKED`() {
        val repo = TelemetryRepository(context)
        val data = repo.captureTelemetry()
        assertEquals("NOT AVAILABLE", data.cpuGovernor)
        assertFalse(data.networkStatus.contains("WIFI 6"))
        assertFalse(data.networkStatus.contains("5G"))
        assertFalse(data.networkStatus.contains("SECURE"))
    }

    @Test
    fun `settings repository persists identity, theme, clamped speech tuning, and mute`() = runTest {
        val testFile = File.createTempFile("jarvis_settings_test", ".preferences_pb")
        testFile.deleteOnExit()
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { testFile }
        val repo = SettingsRepository(store)

        repo.saveIdentity("FRIDAY", "Boss")
        repo.saveHudTheme(HudTheme.STEALTH_CRIMSON)
        repo.saveSpeechTuning(9.0f, 0.1f)
        repo.saveMuted(true)

        val saved = repo.settingsFlow.first()
        assertEquals("FRIDAY", saved.assistantName)
        assertEquals("Boss", saved.userName)
        assertEquals(HudTheme.STEALTH_CRIMSON, saved.hudTheme)
        assertEquals(1.3f, saved.ttsPitch, 0.001f)
        assertEquals(0.8f, saved.ttsRate, 0.001f)
        assertTrue(saved.isMuted)
    }
}
