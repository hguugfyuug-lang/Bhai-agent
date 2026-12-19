package com.example.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class MissionSpeedPreset(
    val id: String,
    val label: String,
    val maxSteps: Int,
) {
    QUICK("quick", "Quick 15", 15),
    STANDARD("standard", "Std 40", 40),
    DEEP("deep", "Deep 60", 60);

    companion object {
        fun fromId(id: String?): MissionSpeedPreset =
            entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

data class MissionHistoryEntry(
    val id: Long,
    val goal: String,
    val status: String, // DONE, STOPPED, LIMIT, FAILED
    val stepsTaken: Int,
    val maxSteps: Int,
    val summary: String,
    val timestamp: Long,
)

/**
 * Lightweight zero-migration SharedPreferences store for v2.0 Mission History & Step Budget.
 */
object MissionHistoryStore {
    private const val PREFS_NAME = "bhai_agent_prefs"
    private const val KEY_HISTORY = "v2_mission_history_json"
    private const val KEY_SPEED = "v2_mission_speed_preset"
    private const val MAX_ITEMS = 12

    private val _history = MutableStateFlow<List<MissionHistoryEntry>>(emptyList())
    val history: StateFlow<List<MissionHistoryEntry>> = _history.asStateFlow()

    private val _speedPreset = MutableStateFlow(MissionSpeedPreset.STANDARD)
    val speedPreset: StateFlow<MissionSpeedPreset> = _speedPreset.asStateFlow()

    fun hydrate(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _speedPreset.value = MissionSpeedPreset.fromId(prefs.getString(KEY_SPEED, null))
        val raw = prefs.getString(KEY_HISTORY, null).orEmpty()
        if (raw.isBlank()) {
            _history.value = emptyList()
            return
        }
        val parsed = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        MissionHistoryEntry(
                            id = o.optLong("id", System.currentTimeMillis() + i),
                            goal = o.optString("goal", ""),
                            status = o.optString("status", "DONE"),
                            stepsTaken = o.optInt("steps", 0),
                            maxSteps = o.optInt("maxSteps", 40),
                            summary = o.optString("summary", ""),
                            timestamp = o.optLong("ts", System.currentTimeMillis()),
                        ),
                    )
                }
            }.filter { it.goal.isNotBlank() }
        }.getOrDefault(emptyList())
        _history.value = parsed
    }

    fun setSpeedPreset(context: Context, preset: MissionSpeedPreset) {
        _speedPreset.value = preset
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SPEED, preset.id)
            .apply()
    }

    fun getMaxSteps(context: Context): Int {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return MissionSpeedPreset.fromId(prefs.getString(KEY_SPEED, null)).maxSteps
    }

    fun record(
        context: Context,
        goal: String,
        status: String,
        stepsTaken: Int,
        maxSteps: Int,
        summary: String,
    ) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (_history.value.isEmpty()) {
            hydrate(context)
        }
        val entry = MissionHistoryEntry(
            id = System.currentTimeMillis(),
            goal = cleanGoal.take(160),
            status = status,
            stepsTaken = stepsTaken,
            maxSteps = maxSteps,
            summary = summary.take(180),
            timestamp = System.currentTimeMillis(),
        )
        val updated = (listOf(entry) + _history.value.filterNot { it.goal.equals(cleanGoal, ignoreCase = true) && it.status == status })
            .take(MAX_ITEMS)
        _history.value = updated

        val arr = JSONArray()
        updated.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("goal", item.goal)
                    put("status", item.status)
                    put("steps", item.stepsTaken)
                    put("maxSteps", item.maxSteps)
                    put("summary", item.summary)
                    put("ts", item.timestamp)
                },
            )
        }
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun clear(context: Context) {
        _history.value = emptyList()
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_HISTORY)
            .apply()
    }
}
