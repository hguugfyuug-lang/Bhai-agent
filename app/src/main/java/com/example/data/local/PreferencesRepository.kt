package com.example.data.local

import android.content.Context
import android.content.SharedPreferences

enum class AgentModelTier(
    val id: String,
    val label: String,
    val subtitle: String,
    val badge: String,
) {
    SMART(
        id = "smart",
        label = "Smart",
        subtitle = "Gemini Helium balanced speed & IQ (Low thinking)",
        badge = "HELIUM • SMART",
    ),
    DEEP(
        id = "deep",
        label = "Deep",
        subtitle = "Gemini Helium deeper coding & reasoning (Medium)",
        badge = "HELIUM • DEEP",
    ),
    FAST(
        id = "fast",
        label = "Fast",
        subtitle = "Gemini Helium ultra-fast free-tier (Minimal)",
        badge = "HELIUM • FAST",
    );

    companion object {
        fun fromId(id: String?): AgentModelTier = entries.firstOrNull { it.id == id } ?: SMART
    }
}

class PreferencesRepository(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("bhai_agent_prefs", Context.MODE_PRIVATE)

    fun getDarkTheme(): Boolean = prefs.getBoolean(KEY_DARK_THEME, true)
    fun setDarkTheme(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME, enabled).apply()
    }

    fun getModelTier(): AgentModelTier = AgentModelTier.fromId(prefs.getString(KEY_MODEL_TIER, null))
    fun setModelTier(tier: AgentModelTier) {
        prefs.edit().putString(KEY_MODEL_TIER, tier.id).apply()
    }

    fun getAutoSpeak(): Boolean = prefs.getBoolean(KEY_AUTO_SPEAK, false)
    fun setAutoSpeak(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SPEAK, enabled).apply()
    }

    fun getUserName(): String = prefs.getString(KEY_USER_NAME, "") ?: ""
    fun setUserName(name: String) {
        prefs.edit().putString(KEY_USER_NAME, name.trim()).apply()
    }

    companion object {
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_MODEL_TIER = "model_tier"
        private const val KEY_AUTO_SPEAK = "auto_speak"
        private const val KEY_USER_NAME = "user_name"
    }
}
