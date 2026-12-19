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
        subtitle = "Balanced speed & intelligence (Low thinking)",
        badge = "SMART • H4",
    ),
    DEEP(
        id = "deep",
        label = "Deep",
        subtitle = "Deeper reasoning for coding & architecture",
        badge = "DEEP • H4",
    ),
    FAST(
        id = "fast",
        label = "Fast",
        subtitle = "Ultra-low latency quick answers",
        badge = "FAST • LITE",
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
