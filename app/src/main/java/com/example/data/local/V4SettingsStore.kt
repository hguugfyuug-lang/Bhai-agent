package com.example.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class CursorSpeed(
    val id: String,
    val label: String,
    val travelMs: Long,
    val settleScale: Float,
) {
    SLOW("slow", "Slow", 680L, 1.7f),
    NORMAL("normal", "Normal", 340L, 1.0f),
    FASTEST("fastest", "Fastest", 110L, 0.55f);

    companion object {
        fun fromId(raw: String?): CursorSpeed =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: NORMAL
    }
}

data class SkydiveRoutine(
    val id: Long,
    val name: String,
    val goal: String,
    val mode: String = "ACT", // ACT or GUIDE
    val scheduleLabel: String = "",
    val runCount: Int = 0,
    val lastRunAt: Long = 0L,
)

data class AutoReplyLogEntry(
    val id: Long,
    val appLabel: String,
    val packageName: String,
    val sender: String,
    val incomingMessage: String,
    val replySent: String,
    val timestamp: Long,
)

data class V4Settings(
    // Stealth mode hides the step-by-step live card & keeps overlay ultra-discreet
    val stealthMode: Boolean = true,
    // Direct auto-send skips confirmation prompts before sending messages
    val directAutoSend: Boolean = true,
    // Skydive A-Z controls
    val cursorSpeed: CursorSpeed = CursorSpeed.NORMAL,
    val instantTakeoverEnabled: Boolean = true,
    val zeroRetentionMode: Boolean = false,
    val guideModeDefault: Boolean = false,
    val customInstructions: String = "",
    // ElevenLabs neural voice output API configuration (never hardcoded!)
    val elevenLabsEnabled: Boolean = false,
    val elevenLabsApiKey: String = "",
    val elevenLabsVoiceId: String = "JBFqnCBsd6RMkjVDRZzb", // George (multilingual friendly)
    val elevenLabsModelId: String = "eleven_flash_v2_5",
    // Background inbox auto-reply via NotificationListenerService + RemoteInput
    val autoReplyEnabled: Boolean = false,
    val autoReplyPersona: String = "Ami friendly, polite, ar short Banglish/Bangla tone-e reply di — kono robotic kotha na, nijero moto natural bhabe uttor di.",
    val autoReplyFacebook: Boolean = true,
    val autoReplyWhatsApp: Boolean = true,
    val autoReplyInstagram: Boolean = false,
    val autoReplySms: Boolean = false,
)

/**
 * Lightweight zero-migration SharedPreferences store for BHAI AGENT v4.0 & Skydive A-Z settings:
 * Stealth Mode, Direct Auto-Send, Cursor Speed, Instant Takeover, Zero-Retention Privacy,
 * Custom Instructions, Routines, ElevenLabs Voice API, and Background Inbox Auto-Reply.
 */
object V4SettingsStore {
    private const val PREFS_NAME = "bhai_agent_v4_prefs"
    private const val KEY_STEALTH_MODE = "v4_stealth_mode"
    private const val KEY_DIRECT_AUTO_SEND = "v4_direct_auto_send"
    private const val KEY_CURSOR_SPEED = "v4_cursor_speed"
    private const val KEY_INSTANT_TAKEOVER = "v4_instant_takeover"
    private const val KEY_ZERO_RETENTION = "v4_zero_retention"
    private const val KEY_GUIDE_MODE_DEFAULT = "v4_guide_mode_default"
    private const val KEY_CUSTOM_INSTRUCTIONS = "v4_custom_instructions"
    private const val KEY_ROUTINES = "v4_skydive_routines_json"
    private const val KEY_EL_ENABLED = "v4_elevenlabs_enabled"
    private const val KEY_EL_API_KEY = "v4_elevenlabs_api_key"
    private const val KEY_EL_VOICE_ID = "v4_elevenlabs_voice_id"
    private const val KEY_EL_MODEL_ID = "v4_elevenlabs_model_id"
    private const val KEY_AR_ENABLED = "v4_autoreply_enabled"
    private const val KEY_AR_PERSONA = "v4_autoreply_persona"
    private const val KEY_AR_FACEBOOK = "v4_autoreply_facebook"
    private const val KEY_AR_WHATSAPP = "v4_autoreply_whatsapp"
    private const val KEY_AR_INSTAGRAM = "v4_autoreply_instagram"
    private const val KEY_AR_SMS = "v4_autoreply_sms"
    private const val KEY_AR_LOGS = "v4_autoreply_logs_json"
    private const val MAX_LOGS = 20
    private const val MAX_ROUTINES = 25

    private val DEFAULT_PERSONA =
        "Ami friendly, polite, ar short Banglish/Bangla tone-e reply di — kono robotic kotha na, nijero moto natural bhabe uttor di."

    private val DEFAULT_ROUTINES = listOf(
        SkydiveRoutine(
            id = 1001L,
            name = "Morning Inbox Check",
            goal = "Open Messenger, check the latest unread message, and reply politely in Banglish",
            mode = "ACT",
            scheduleLabel = "Daily • 9:00 AM",
        ),
        SkydiveRoutine(
            id = 1002L,
            name = "Guide Dark Mode",
            goal = "Show me where Dark Mode is in Settings and circle it on screen",
            mode = "GUIDE",
            scheduleLabel = "On demand",
        ),
    )

    private val _settings = MutableStateFlow(V4Settings())
    val settings: StateFlow<V4Settings> = _settings.asStateFlow()

    private val _autoReplyLogs = MutableStateFlow<List<AutoReplyLogEntry>>(emptyList())
    val autoReplyLogs: StateFlow<List<AutoReplyLogEntry>> = _autoReplyLogs.asStateFlow()

    private val _routines = MutableStateFlow<List<SkydiveRoutine>>(DEFAULT_ROUTINES)
    val routines: StateFlow<List<SkydiveRoutine>> = _routines.asStateFlow()

    @Volatile
    private var hydrated = false

    fun hydrate(context: Context) {
        val app = context.applicationContext ?: context
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _settings.value = V4Settings(
            stealthMode = prefs.getBoolean(KEY_STEALTH_MODE, true),
            directAutoSend = prefs.getBoolean(KEY_DIRECT_AUTO_SEND, true),
            cursorSpeed = CursorSpeed.fromId(prefs.getString(KEY_CURSOR_SPEED, CursorSpeed.NORMAL.id)),
            instantTakeoverEnabled = prefs.getBoolean(KEY_INSTANT_TAKEOVER, true),
            zeroRetentionMode = prefs.getBoolean(KEY_ZERO_RETENTION, false),
            guideModeDefault = prefs.getBoolean(KEY_GUIDE_MODE_DEFAULT, false),
            customInstructions = prefs.getString(KEY_CUSTOM_INSTRUCTIONS, "").orEmpty(),
            elevenLabsEnabled = prefs.getBoolean(KEY_EL_ENABLED, false),
            elevenLabsApiKey = prefs.getString(KEY_EL_API_KEY, "").orEmpty(),
            elevenLabsVoiceId = prefs.getString(KEY_EL_VOICE_ID, "JBFqnCBsd6RMkjVDRZzb").orEmpty()
                .ifBlank { "JBFqnCBsd6RMkjVDRZzb" },
            elevenLabsModelId = prefs.getString(KEY_EL_MODEL_ID, "eleven_flash_v2_5").orEmpty()
                .ifBlank { "eleven_flash_v2_5" },
            autoReplyEnabled = prefs.getBoolean(KEY_AR_ENABLED, false),
            autoReplyPersona = prefs.getString(KEY_AR_PERSONA, DEFAULT_PERSONA).orEmpty()
                .ifBlank { DEFAULT_PERSONA },
            autoReplyFacebook = prefs.getBoolean(KEY_AR_FACEBOOK, true),
            autoReplyWhatsApp = prefs.getBoolean(KEY_AR_WHATSAPP, true),
            autoReplyInstagram = prefs.getBoolean(KEY_AR_INSTAGRAM, false),
            autoReplySms = prefs.getBoolean(KEY_AR_SMS, false),
        )
        _autoReplyLogs.value = parseLogs(prefs.getString(KEY_AR_LOGS, null).orEmpty())
        val rawRoutines = prefs.getString(KEY_ROUTINES, null)
        _routines.value = if (rawRoutines.isNullOrBlank()) DEFAULT_ROUTINES else parseRoutines(rawRoutines)
        hydrated = true
    }

    fun snapshot(context: Context): V4Settings {
        if (!hydrated) hydrate(context)
        return _settings.value
    }

    fun setStealthMode(context: Context, enabled: Boolean) {
        val app = context.applicationContext ?: context
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_STEALTH_MODE, enabled).apply()
        _settings.value = _settings.value.copy(stealthMode = enabled)
    }

    fun setDirectAutoSend(context: Context, enabled: Boolean) {
        val app = context.applicationContext ?: context
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DIRECT_AUTO_SEND, enabled).apply()
        _settings.value = _settings.value.copy(directAutoSend = enabled)
    }

    fun setCursorSpeed(context: Context, speed: CursorSpeed) {
        val app = context.applicationContext ?: context
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_CURSOR_SPEED, speed.id).apply()
        _settings.value = _settings.value.copy(cursorSpeed = speed)
    }

    fun saveSkydiveProSettings(
        context: Context,
        cursorSpeed: CursorSpeed,
        instantTakeoverEnabled: Boolean,
        zeroRetentionMode: Boolean,
        guideModeDefault: Boolean,
        customInstructions: String,
    ) {
        val cleanRules = customInstructions.trim().take(600)
        val app = context.applicationContext ?: context
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_CURSOR_SPEED, cursorSpeed.id)
            .putBoolean(KEY_INSTANT_TAKEOVER, instantTakeoverEnabled)
            .putBoolean(KEY_ZERO_RETENTION, zeroRetentionMode)
            .putBoolean(KEY_GUIDE_MODE_DEFAULT, guideModeDefault)
            .putString(KEY_CUSTOM_INSTRUCTIONS, cleanRules)
            .apply()
        _settings.value = _settings.value.copy(
            cursorSpeed = cursorSpeed,
            instantTakeoverEnabled = instantTakeoverEnabled,
            zeroRetentionMode = zeroRetentionMode,
            guideModeDefault = guideModeDefault,
            customInstructions = cleanRules,
        )
    }

    fun saveRoutine(
        context: Context,
        name: String,
        goal: String,
        mode: String = "ACT",
        scheduleLabel: String = "On demand",
    ) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return
        val cleanName = name.trim().ifBlank { cleanGoal.take(28) }
        val app = context.applicationContext ?: context
        if (!hydrated) hydrate(context)
        val entry = SkydiveRoutine(
            id = System.currentTimeMillis(),
            name = cleanName.take(40),
            goal = cleanGoal.take(260),
            mode = if (mode.equals("GUIDE", ignoreCase = true)) "GUIDE" else "ACT",
            scheduleLabel = scheduleLabel.trim().ifBlank { "On demand" }.take(32),
        )
        val updated = (listOf(entry) + _routines.value).take(MAX_ROUTINES)
        _routines.value = updated
        persistRoutines(app, updated)
    }

    fun deleteRoutine(context: Context, id: Long) {
        val app = context.applicationContext ?: context
        if (!hydrated) hydrate(context)
        val updated = _routines.value.filterNot { it.id == id }
        _routines.value = updated
        persistRoutines(app, updated)
    }

    fun markRoutineRun(context: Context, id: Long) {
        val app = context.applicationContext ?: context
        if (!hydrated) hydrate(context)
        val now = System.currentTimeMillis()
        val updated = _routines.value.map {
            if (it.id == id) it.copy(runCount = it.runCount + 1, lastRunAt = now) else it
        }
        _routines.value = updated
        persistRoutines(app, updated)
    }

    private fun persistRoutines(app: Context, list: List<SkydiveRoutine>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("goal", r.goal)
                    put("mode", r.mode)
                    put("sched", r.scheduleLabel)
                    put("runs", r.runCount)
                    put("last", r.lastRunAt)
                },
            )
        }
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_ROUTINES, arr.toString()).apply()
    }

    private fun parseRoutines(raw: String): List<SkydiveRoutine> {
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val goal = o.optString("goal", "").trim()
                    if (goal.isEmpty()) continue
                    add(
                        SkydiveRoutine(
                            id = o.optLong("id", System.currentTimeMillis() + i),
                            name = o.optString("name", goal.take(24)),
                            goal = goal,
                            mode = o.optString("mode", "ACT"),
                            scheduleLabel = o.optString("sched", "On demand"),
                            runCount = o.optInt("runs", 0),
                            lastRunAt = o.optLong("last", 0L),
                        ),
                    )
                }
            }
        }.getOrDefault(DEFAULT_ROUTINES)
    }

    fun saveElevenLabsConfig(
        context: Context,
        enabled: Boolean,
        apiKey: String,
        voiceId: String,
        modelId: String,
    ) {
        val cleanKey = apiKey.trim().replace("\n", "").replace("\r", "")
            .removePrefix("Bearer ").removePrefix("bearer ").trim()
        val cleanVoice = voiceId.trim().ifBlank { "JBFqnCBsd6RMkjVDRZzb" }
        val cleanModel = modelId.trim().ifBlank { "eleven_flash_v2_5" }
        val app = context.applicationContext ?: context
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_EL_ENABLED, enabled)
            .putString(KEY_EL_API_KEY, cleanKey)
            .putString(KEY_EL_VOICE_ID, cleanVoice)
            .putString(KEY_EL_MODEL_ID, cleanModel)
            .apply()
        _settings.value = _settings.value.copy(
            elevenLabsEnabled = enabled,
            elevenLabsApiKey = cleanKey,
            elevenLabsVoiceId = cleanVoice,
            elevenLabsModelId = cleanModel,
        )
    }

    fun saveAutoReplyConfig(
        context: Context,
        enabled: Boolean,
        persona: String,
        facebook: Boolean,
        whatsApp: Boolean,
        instagram: Boolean,
        sms: Boolean,
    ) {
        val cleanPersona = persona.trim().ifBlank { DEFAULT_PERSONA }
        val app = context.applicationContext ?: context
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AR_ENABLED, enabled)
            .putString(KEY_AR_PERSONA, cleanPersona)
            .putBoolean(KEY_AR_FACEBOOK, facebook)
            .putBoolean(KEY_AR_WHATSAPP, whatsApp)
            .putBoolean(KEY_AR_INSTAGRAM, instagram)
            .putBoolean(KEY_AR_SMS, sms)
            .apply()
        _settings.value = _settings.value.copy(
            autoReplyEnabled = enabled,
            autoReplyPersona = cleanPersona,
            autoReplyFacebook = facebook,
            autoReplyWhatsApp = whatsApp,
            autoReplyInstagram = instagram,
            autoReplySms = sms,
        )
    }

    fun recordAutoReply(
        context: Context,
        appLabel: String,
        packageName: String,
        sender: String,
        incomingMessage: String,
        replySent: String,
    ) {
        val app = context.applicationContext ?: context
        if (!hydrated) hydrate(context)
        val entry = AutoReplyLogEntry(
            id = System.currentTimeMillis(),
            appLabel = appLabel,
            packageName = packageName,
            sender = sender.take(60),
            incomingMessage = incomingMessage.take(180),
            replySent = replySent.take(220),
            timestamp = System.currentTimeMillis(),
        )
        val updated = (listOf(entry) + _autoReplyLogs.value).take(MAX_LOGS)
        _autoReplyLogs.value = updated
        val arr = JSONArray()
        updated.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("app", item.appLabel)
                    put("pkg", item.packageName)
                    put("sender", item.sender)
                    put("in", item.incomingMessage)
                    put("out", item.replySent)
                    put("ts", item.timestamp)
                },
            )
        }
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_AR_LOGS, arr.toString()).apply()
    }

    fun clearAutoReplyLogs(context: Context) {
        val app = context.applicationContext ?: context
        _autoReplyLogs.value = emptyList()
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_AR_LOGS).apply()
    }

    private fun parseLogs(raw: String): List<AutoReplyLogEntry> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        AutoReplyLogEntry(
                            id = o.optLong("id", System.currentTimeMillis() + i),
                            appLabel = o.optString("app", "Chat"),
                            packageName = o.optString("pkg", ""),
                            sender = o.optString("sender", "Someone"),
                            incomingMessage = o.optString("in", ""),
                            replySent = o.optString("out", ""),
                            timestamp = o.optLong("ts", System.currentTimeMillis()),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
