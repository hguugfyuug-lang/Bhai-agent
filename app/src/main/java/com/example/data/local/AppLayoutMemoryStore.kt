package com.example.data.local

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Smart App Layout & Repeated-Shortcut Memory.
 * Remembers ONLY verified actions (taps/launches/types that actually changed the screen
 * and completed the goal) so future runs in the same app or repeated commands finish
 * faster and hit exact targets on the first try.
 * Respects Zero-Retention Privacy mode automatically.
 */
object AppLayoutMemoryStore {

    private const val PREFS_NAME = "bhai_app_layout_memory"
    private const val KEY_APP_HINTS = "app_hints_json"
    private const val KEY_SHORTCUTS = "goal_shortcuts_json"
    private const val MAX_APPS = 25
    private const val MAX_HINTS_PER_APP = 8
    private const val MAX_SHORTCUTS = 20
    private const val MAX_STEPS_PER_SHORTCUT = 8

    private val lock = Any()

    data class VerifiedStep(
        val pkg: String,
        val actionSummary: String,
    )

    data class LearnedShortcut(
        val id: String,
        val goalLabel: String,
        val keywords: Set<String>,
        val steps: List<String>,
        val primaryPackage: String,
        val hitCount: Int,
        val lastUsedMs: Long,
    )

    data class AppLayoutProfile(
        val packageName: String,
        val hints: List<String>,
        val lastUpdatedMs: Long,
    )

    fun recordSuccessfulRun(
        context: Context,
        goal: String,
        verifiedSteps: List<VerifiedStep>,
    ) {
        if (V4SettingsStore.snapshot(context).zeroRetentionMode) return
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty() || verifiedSteps.isEmpty()) return

        synchronized(lock) {
            val now = System.currentTimeMillis()

            // 1. Update per-package verified layout hints
            val appMap = loadAppProfilesMutable(context)
            verifiedSteps
                .filter { it.pkg.isNotBlank() && it.pkg != "unknown" && it.pkg != context.packageName }
                .groupBy { it.pkg }
                .forEach { (pkg, pkgSteps) ->
                    val existing = appMap[pkg]?.hints.orEmpty()
                    val merged = (existing + pkgSteps.map { it.actionSummary })
                        .distinct()
                        .takeLast(MAX_HINTS_PER_APP)
                    appMap[pkg] = AppLayoutProfile(
                        packageName = pkg,
                        hints = merged,
                        lastUpdatedMs = now,
                    )
                }
            saveAppProfiles(context, appMap)

            // 2. Save / boost repeated-goal shortcut sequence
            val compactSteps = verifiedSteps
                .map { it.actionSummary.trim() }
                .filter { it.isNotEmpty() }
                .take(MAX_STEPS_PER_SHORTCUT)
            if (compactSteps.size >= 2) {
                val shortcuts = loadShortcutsMutable(context)
                val newKeywords = extractKeywords(cleanGoal)
                val primaryPkg = verifiedSteps.lastOrNull {
                    it.pkg.isNotBlank() && it.pkg != "unknown" && it.pkg != context.packageName
                }?.pkg.orEmpty()

                val matchIdx = shortcuts.indexOfFirst { existing ->
                    existing.goalLabel.equals(cleanGoal, ignoreCase = true) ||
                        keywordSimilarity(existing.keywords, newKeywords) >= 0.72f
                }

                if (matchIdx >= 0) {
                    val prev = shortcuts[matchIdx]
                    shortcuts[matchIdx] = prev.copy(
                        goalLabel = cleanGoal.take(80),
                        keywords = (prev.keywords + newKeywords).take(14).toSet(),
                        // Keep shorter winning route when possible
                        steps = if (compactSteps.size <= prev.steps.size + 1) compactSteps else prev.steps,
                        primaryPackage = primaryPkg.ifBlank { prev.primaryPackage },
                        hitCount = prev.hitCount + 1,
                        lastUsedMs = now,
                    )
                } else {
                    shortcuts.add(
                        LearnedShortcut(
                            id = "${now}_${cleanGoal.hashCode()}",
                            goalLabel = cleanGoal.take(80),
                            keywords = newKeywords,
                            steps = compactSteps,
                            primaryPackage = primaryPkg,
                            hitCount = 1,
                            lastUsedMs = now,
                        ),
                    )
                }
                saveShortcuts(context, shortcuts)
            }
        }
    }

    /**
     * Returns compact learned layout hints for the current app + any matching repeated-goal shortcut.
     */
    fun buildPromptHints(
        context: Context,
        activePackage: String,
        goal: String,
    ): String {
        val goalKeywords = extractKeywords(goal)
        return synchronized(lock) {
            val parts = mutableListOf<String>()

            // Matching repeated-goal shortcut
            val shortcuts = loadShortcutsMutable(context)
            val bestShortcut = shortcuts
                .map { it to keywordSimilarity(it.keywords, goalKeywords) }
                .filter { (s, sim) -> s.goalLabel.equals(goal, ignoreCase = true) || sim >= 0.50f }
                .maxByOrNull { (s, sim) -> sim + (s.hitCount.coerceAtMost(5) * 0.05f) }
                ?.first

            if (bestShortcut != null && bestShortcut.steps.isNotEmpty()) {
                parts.add(
                    "LEARNED SHORTCUT (${bestShortcut.hitCount}x success for \"${bestShortcut.goalLabel}\"): " +
                        bestShortcut.steps.joinToString(" → "),
                )
            }

            // Per-package layout hints
            val pkgProfile = loadAppProfilesMutable(context)[activePackage]
            if (pkgProfile != null && pkgProfile.hints.isNotEmpty()) {
                parts.add(
                    "KNOWN WORKING CONTROLS IN $activePackage: " +
                        pkgProfile.hints.takeLast(6).joinToString(" | "),
                )
            }

            parts.joinToString("\n")
        }
    }

    fun getAllShortcuts(context: Context): List<LearnedShortcut> = synchronized(lock) {
        loadShortcutsMutable(context).sortedByDescending { it.lastUsedMs }
    }

    fun getLearnedAppCount(context: Context): Int = synchronized(lock) {
        loadAppProfilesMutable(context).size
    }

    fun clearAll(context: Context) {
        synchronized(lock) {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_APP_HINTS)
                .remove(KEY_SHORTCUTS)
                .apply()
        }
    }

    private fun extractKeywords(text: String): Set<String> {
        val stopWords = setOf(
            "the", "and", "for", "with", "from", "into", "that", "this", "then",
            "kore", "koro", "diya", "diye", "jabi", "jabe", "tarpor", "akta", "ekta",
            "amr", "amar", "ke", "er", "e", "o", "na", "hoile", "send", "open", "app",
            "please", "to", "in", "on", "a", "an", "my", "me",
        )
        return text.lowercase()
            .replace(Regex("[^a-z0-9\u0980-\u09FF\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 && it !in stopWords }
            .take(12)
            .toSet()
    }

    private fun keywordSimilarity(a: Set<String>, b: Set<String>): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        val intersect = a.intersect(b).size.toFloat()
        val union = a.union(b).size.toFloat().coerceAtLeast(1f)
        return intersect / union
    }

    private fun loadAppProfilesMutable(context: Context): MutableMap<String, AppLayoutProfile> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_APP_HINTS, null).orEmpty()
        if (raw.isBlank()) return mutableMapOf()
        return try {
            val arr = JSONArray(raw)
            val map = mutableMapOf<String, AppLayoutProfile>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pkg = obj.optString("pkg")
                if (pkg.isBlank()) continue
                val hintsArr = obj.optJSONArray("hints")
                val hints = buildList {
                    if (hintsArr != null) {
                        for (j in 0 until hintsArr.length()) {
                            val h = hintsArr.optString(j).trim()
                            if (h.isNotEmpty()) add(h)
                        }
                    }
                }
                map[pkg] = AppLayoutProfile(pkg, hints, obj.optLong("ts", 0L))
            }
            map
        } catch (_: Exception) {
            mutableMapOf()
        }
    }

    private fun saveAppProfiles(context: Context, map: Map<String, AppLayoutProfile>) {
        val trimmed = map.values.sortedByDescending { it.lastUpdatedMs }.take(MAX_APPS)
        val arr = JSONArray()
        trimmed.forEach { p ->
            val hintsArr = JSONArray()
            p.hints.takeLast(MAX_HINTS_PER_APP).forEach { hintsArr.put(it) }
            arr.put(
                JSONObject().apply {
                    put("pkg", p.packageName)
                    put("hints", hintsArr)
                    put("ts", p.lastUpdatedMs)
                },
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_APP_HINTS, arr.toString())
            .apply()
    }

    private fun loadShortcutsMutable(context: Context): MutableList<LearnedShortcut> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SHORTCUTS, null).orEmpty()
        if (raw.isBlank()) return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<LearnedShortcut>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val label = obj.optString("goal")
                if (label.isBlank()) continue
                val kwArr = obj.optJSONArray("kw")
                val kw = buildSet {
                    if (kwArr != null) {
                        for (j in 0 until kwArr.length()) {
                            val k = kwArr.optString(j).trim()
                            if (k.isNotEmpty()) add(k)
                        }
                    }
                }
                val stepsArr = obj.optJSONArray("steps")
                val steps = buildList {
                    if (stepsArr != null) {
                        for (j in 0 until stepsArr.length()) {
                            val s = stepsArr.optString(j).trim()
                            if (s.isNotEmpty()) add(s)
                        }
                    }
                }
                list.add(
                    LearnedShortcut(
                        id = obj.optString("id", "$i"),
                        goalLabel = label,
                        keywords = kw,
                        steps = steps,
                        primaryPackage = obj.optString("pkg"),
                        hitCount = obj.optInt("hits", 1).coerceAtLeast(1),
                        lastUsedMs = obj.optLong("ts", 0L),
                    ),
                )
            }
            list
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun saveShortcuts(context: Context, list: List<LearnedShortcut>) {
        val trimmed = list.sortedByDescending { it.lastUsedMs }.take(MAX_SHORTCUTS)
        val arr = JSONArray()
        trimmed.forEach { s ->
            val kwArr = JSONArray()
            s.keywords.forEach { kwArr.put(it) }
            val stepsArr = JSONArray()
            s.steps.take(MAX_STEPS_PER_SHORTCUT).forEach { stepsArr.put(it) }
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("goal", s.goalLabel)
                    put("kw", kwArr)
                    put("steps", stepsArr)
                    put("pkg", s.primaryPackage)
                    put("hits", s.hitCount)
                    put("ts", s.lastUsedMs)
                },
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SHORTCUTS, arr.toString())
            .apply()
    }
}
