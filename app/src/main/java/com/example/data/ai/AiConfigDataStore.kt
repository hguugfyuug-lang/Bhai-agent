package com.example.data.ai

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.universalAiDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "universal_ai_config",
)

/**
 * Persistent Jetpack DataStore repository for Universal Multi-Provider AI settings.
 * Stores NO hardcoded API keys — every credential comes strictly from user input.
 */
class AiConfigDataStore(private val context: Context) {

    private val appContext = context.applicationContext ?: context

    val configFlow: Flow<UniversalAiConfig> = appContext.universalAiDataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs -> prefs.toConfig() }

    suspend fun getConfig(): UniversalAiConfig = configFlow.first()

    suspend fun saveConfig(
        provider: AiProvider,
        apiKey: String,
        modelName: String,
        customBaseUrl: String,
        autoFastModel: Boolean,
    ): UniversalAiConfig {
        val cleanKey = UniversalAiNormalizer.sanitizeApiKey(apiKey)
        val cleanUrl = customBaseUrl.trim()
        val detected = UniversalAiNormalizer.detectProvider(provider, cleanKey, cleanUrl)
        val normalizedModel = if (modelName.isBlank()) "" else {
            UniversalAiNormalizer.normalizeModelForProvider(detected, modelName)
        }

        appContext.universalAiDataStore.edit { prefs ->
            val prevProvider = AiProvider.fromId(prefs[KEY_PROVIDER])
            val prevKey = prefs[KEY_API_KEY].orEmpty()
            val prevUrl = prefs[KEY_CUSTOM_BASE_URL].orEmpty()
            prefs[KEY_PROVIDER] = provider.id
            prefs[KEY_API_KEY] = cleanKey
            prefs[KEY_MODEL_NAME] = normalizedModel
            prefs[KEY_CUSTOM_BASE_URL] = cleanUrl
            prefs[KEY_AUTO_FAST_MODEL] = autoFastModel
            // Reset probed fast model when provider, key, or custom URL changes
            if (prevProvider != provider || prevKey != cleanKey || prevUrl != cleanUrl) {
                prefs[KEY_PROBED_FAST_MODEL] = ""
                prefs[KEY_LAST_LATENCY_MS] = 0L
            }
        }
        return getConfig()
    }

    suspend fun setAutoFastModel(enabled: Boolean) {
        appContext.universalAiDataStore.edit { prefs ->
            prefs[KEY_AUTO_FAST_MODEL] = enabled
        }
    }

    suspend fun saveFastProbeResult(fastestModel: String, latencyMs: Long, statusNote: String) {
        appContext.universalAiDataStore.edit { prefs ->
            prefs[KEY_PROBED_FAST_MODEL] = fastestModel.trim()
            prefs[KEY_LAST_LATENCY_MS] = latencyMs.coerceAtLeast(0L)
            prefs[KEY_LAST_STATUS_NOTE] = statusNote.trim()
        }
    }

    suspend fun saveStatusNote(note: String) {
        appContext.universalAiDataStore.edit { prefs ->
            prefs[KEY_LAST_STATUS_NOTE] = note.trim()
        }
    }

    suspend fun clearCustomKey() {
        appContext.universalAiDataStore.edit { prefs ->
            prefs[KEY_API_KEY] = ""
            prefs[KEY_PROBED_FAST_MODEL] = ""
            prefs[KEY_LAST_LATENCY_MS] = 0L
            prefs[KEY_LAST_STATUS_NOTE] = "Key removed — using built-in / offline fallback."
        }
    }

    private fun Preferences.toConfig(): UniversalAiConfig = UniversalAiConfig(
        selectedProvider = AiProvider.fromId(this[KEY_PROVIDER]),
        apiKey = this[KEY_API_KEY].orEmpty(),
        modelName = this[KEY_MODEL_NAME].orEmpty(),
        customBaseUrl = this[KEY_CUSTOM_BASE_URL].orEmpty(),
        autoFastModel = this[KEY_AUTO_FAST_MODEL] ?: true,
        probedFastModel = this[KEY_PROBED_FAST_MODEL].orEmpty(),
        lastLatencyMs = this[KEY_LAST_LATENCY_MS] ?: 0L,
        lastStatusNote = this[KEY_LAST_STATUS_NOTE].orEmpty(),
    )

    companion object {
        private val KEY_PROVIDER = stringPreferencesKey("provider")
        private val KEY_API_KEY = stringPreferencesKey("api_key")
        private val KEY_MODEL_NAME = stringPreferencesKey("model_name")
        private val KEY_CUSTOM_BASE_URL = stringPreferencesKey("custom_base_url")
        private val KEY_AUTO_FAST_MODEL = booleanPreferencesKey("auto_fast_model")
        private val KEY_PROBED_FAST_MODEL = stringPreferencesKey("probed_fast_model")
        private val KEY_LAST_LATENCY_MS = longPreferencesKey("last_latency_ms")
        private val KEY_LAST_STATUS_NOTE = stringPreferencesKey("last_status_note")

        @Volatile
        private var instance: AiConfigDataStore? = null

        fun getInstance(context: Context): AiConfigDataStore {
            return instance ?: synchronized(this) {
                instance ?: AiConfigDataStore(context.applicationContext ?: context).also {
                    instance = it
                }
            }
        }
    }
}
