package com.example.data.local

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-friend tone & recent conversation snippet memory for smarter, human-like
 * background inbox auto-replies across Messenger, Facebook, WhatsApp, Instagram, and SMS.
 * Respects Zero-Retention Privacy mode automatically.
 */
object ContactToneMemoryStore {

    private const val PREFS_NAME = "bhai_contact_tone_memory"
    private const val KEY_PROFILES = "profiles_json"
    private const val MAX_CONTACTS = 40
    private const val MAX_TURNS_PER_CONTACT = 6
    private const val MAX_TEXT_CHARS = 120

    private val lock = Any()

    data class ExchangeTurn(
        val incoming: String,
        val reply: String,
        val timestampMs: Long,
    )

    data class ContactToneProfile(
        val key: String,
        val appLabel: String,
        val sender: String,
        val detectedStyle: String,
        val lastUpdatedMs: Long,
        val recentTurns: List<ExchangeTurn>,
    )

    fun recordExchange(
        context: Context,
        appLabel: String,
        sender: String,
        incoming: String,
        replySent: String,
    ) {
        if (V4SettingsStore.snapshot(context).zeroRetentionMode) return
        val cleanSender = sender.trim()
        val cleanIn = incoming.trim().take(MAX_TEXT_CHARS)
        val cleanOut = replySent.trim().take(MAX_TEXT_CHARS)
        if (cleanSender.isEmpty() || cleanIn.isEmpty() || cleanOut.isEmpty()) return

        synchronized(lock) {
            val map = loadProfilesMutable(context)
            val key = normalizeKey(appLabel, cleanSender)
            val existing = map[key]
            val turns = (existing?.recentTurns.orEmpty() + ExchangeTurn(cleanIn, cleanOut, System.currentTimeMillis()))
                .takeLast(MAX_TURNS_PER_CONTACT)
            val style = inferToneStyle(turns, existing?.detectedStyle.orEmpty())
            map[key] = ContactToneProfile(
                key = key,
                appLabel = appLabel,
                sender = cleanSender,
                detectedStyle = style,
                lastUpdatedMs = System.currentTimeMillis(),
                recentTurns = turns,
            )
            saveProfiles(context, map)
        }
    }

    fun buildPromptContext(
        context: Context,
        appLabel: String,
        sender: String,
    ): String {
        val profile = synchronized(lock) {
            loadProfilesMutable(context)[normalizeKey(appLabel, sender)]
        } ?: return ""

        val lines = buildList {
            add("Known style with $sender ($appLabel): ${profile.detectedStyle}")
            if (profile.recentTurns.isNotEmpty()) {
                add("Recent chat context with $sender (keep tone & continuity consistent):")
                profile.recentTurns.takeLast(3).forEach { turn ->
                    add("  Them: \"${turn.incoming}\" -> You: \"${turn.reply}\"")
                }
            }
        }
        return lines.joinToString("\n")
    }

    fun countProfiles(context: Context): Int = synchronized(lock) {
        loadProfilesMutable(context).size
    }

    fun clearAll(context: Context) {
        synchronized(lock) {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_PROFILES)
                .apply()
        }
    }

    private fun normalizeKey(appLabel: String, sender: String): String {
        return "${appLabel.lowercase().trim()}|${sender.lowercase().trim()}"
    }

    private fun inferToneStyle(turns: List<ExchangeTurn>, previous: String): String {
        val combinedIn = turns.joinToString(" ") { it.incoming }
        val combinedOut = turns.joinToString(" ") { it.reply }
        val hasBanglaScript = combinedIn.any { it in '\u0980'..'\u09FF' }
        val lowerIn = combinedIn.lowercase()
        val banglishMarkers = listOf("vai", "bhai", "apu", "kmn", "kemon", "koi", "ache", "aso", "korso", "korcho", "tmi", "tumi", "ami", "valo", "bhalo", "hbe", "hobe", "na", "hmm", "jao", "asho", "ki", "kothay")
        val hasBanglish = banglishMarkers.count { token ->
            Regex("\\b$token\\b").containsMatchIn(lowerIn)
        } >= 2

        val language = when {
            hasBanglaScript -> "Bangla script"
            hasBanglish -> "Banglish"
            else -> "English"
        }
        val lowerAll = "$lowerIn ${combinedOut.lowercase()}"
        val vibe = when {
            listOf("bhai", "vai", "bro", "mama", "dost", "yaar").any { it in lowerAll } -> "friendly casual"
            listOf("sir", "madam", "apni", "আপনি", "please", "thank you").any { it in lowerAll } -> "polite respectful"
            listOf("love", "jaan", "miss", "❤️", "😘", "sweet", "bhalobashi").any { it in lowerAll } -> "warm affectionate"
            listOf("haha", "lol", "😂", "😄", "fun").any { it in lowerAll } -> "playful humorous"
            else -> if (previous.contains("casual") || previous.contains("warm") || previous.contains("polite")) {
                previous.substringAfter("•").trim()
            } else {
                "natural brief chat"
            }
        }
        return "$language • $vibe"
    }

    private fun loadProfilesMutable(context: Context): MutableMap<String, ContactToneProfile> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PROFILES, null).orEmpty()
        if (raw.isBlank()) return mutableMapOf()
        return try {
            val arr = JSONArray(raw)
            val map = mutableMapOf<String, ContactToneProfile>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optString("key")
                if (key.isBlank()) continue
                val turnsArr = obj.optJSONArray("turns")
                val turns = buildList {
                    if (turnsArr != null) {
                        for (j in 0 until turnsArr.length()) {
                            val t = turnsArr.optJSONObject(j) ?: continue
                            add(
                                ExchangeTurn(
                                    incoming = t.optString("in"),
                                    reply = t.optString("out"),
                                    timestampMs = t.optLong("ts", 0L),
                                ),
                            )
                        }
                    }
                }
                map[key] = ContactToneProfile(
                    key = key,
                    appLabel = obj.optString("app"),
                    sender = obj.optString("sender"),
                    detectedStyle = obj.optString("style", "natural brief chat"),
                    lastUpdatedMs = obj.optLong("updated", 0L),
                    recentTurns = turns,
                )
            }
            map
        } catch (_: Exception) {
            mutableMapOf()
        }
    }

    private fun saveProfiles(context: Context, map: Map<String, ContactToneProfile>) {
        val trimmed = map.values
            .sortedByDescending { it.lastUpdatedMs }
            .take(MAX_CONTACTS)
        val arr = JSONArray()
        for (p in trimmed) {
            val turnsArr = JSONArray()
            p.recentTurns.takeLast(MAX_TURNS_PER_CONTACT).forEach { t ->
                turnsArr.put(
                    JSONObject().apply {
                        put("in", t.incoming)
                        put("out", t.reply)
                        put("ts", t.timestampMs)
                    },
                )
            }
            arr.put(
                JSONObject().apply {
                    put("key", p.key)
                    put("app", p.appLabel)
                    put("sender", p.sender)
                    put("style", p.detectedStyle)
                    put("updated", p.lastUpdatedMs)
                    put("turns", turnsArr)
                },
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PROFILES, arr.toString())
            .apply()
    }
}
