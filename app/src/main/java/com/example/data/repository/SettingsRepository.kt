package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.HudTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.jarvisSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_settings"
)

data class JarvisSettings(
    val assistantName: String = "JARVIS",
    val userName: String = "Sir",
    val hudTheme: HudTheme = HudTheme.ARC_CYAN,
    val ttsPitch: Float = 0.95f,
    val ttsRate: Float = 1.05f,
    val isMuted: Boolean = false
)

class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.jarvisSettingsDataStore)

    private object Keys {
        val ASSISTANT_NAME = stringPreferencesKey("assistant_name")
        val USER_NAME = stringPreferencesKey("user_name")
        val HUD_THEME = stringPreferencesKey("hud_theme")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val IS_MUTED = booleanPreferencesKey("is_muted")
    }

    val settingsFlow: Flow<JarvisSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val themeName = prefs[Keys.HUD_THEME]
            val resolvedTheme = HudTheme.entries.firstOrNull { it.name == themeName } ?: HudTheme.ARC_CYAN
            JarvisSettings(
                assistantName = prefs[Keys.ASSISTANT_NAME]?.takeIf { it.isNotBlank() } ?: "JARVIS",
                userName = prefs[Keys.USER_NAME]?.takeIf { it.isNotBlank() } ?: "Sir",
                hudTheme = resolvedTheme,
                ttsPitch = (prefs[Keys.TTS_PITCH] ?: 0.95f).coerceIn(0.7f, 1.3f),
                ttsRate = (prefs[Keys.TTS_RATE] ?: 1.05f).coerceIn(0.8f, 1.4f),
                isMuted = prefs[Keys.IS_MUTED] ?: false
            )
        }

    suspend fun saveIdentity(assistantName: String, userName: String) {
        val cleanAssistant = assistantName.trim().ifBlank { "JARVIS" }
        val cleanUser = userName.trim().ifBlank { "Sir" }
        dataStore.edit { prefs ->
            prefs[Keys.ASSISTANT_NAME] = cleanAssistant
            prefs[Keys.USER_NAME] = cleanUser
        }
    }

    suspend fun saveHudTheme(theme: HudTheme) {
        dataStore.edit { prefs ->
            prefs[Keys.HUD_THEME] = theme.name
        }
    }

    suspend fun saveSpeechTuning(pitch: Float, rate: Float) {
        dataStore.edit { prefs ->
            prefs[Keys.TTS_PITCH] = pitch.coerceIn(0.7f, 1.3f)
            prefs[Keys.TTS_RATE] = rate.coerceIn(0.8f, 1.4f)
        }
    }

    suspend fun saveMuted(isMuted: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.IS_MUTED] = isMuted
        }
    }
}
