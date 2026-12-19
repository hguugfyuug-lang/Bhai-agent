package com.example.data.ai

/**
 * Graceful offline & no-API-key fallback so BHAI AGENT stays helpful and never crashes
 * when disconnected or when Firebase / custom API keys are not configured.
 */
object OfflineAgentFallback {

    fun replyForChat(userPrompt: String, reasonNote: String = ""): String {
        val lower = userPrompt.trim().lowercase()
        val header = if (reasonNote.isNotBlank()) "($reasonNote)\n\n" else ""
        return when {
            lower.contains("hello") || lower.contains("hi") || lower.contains("salam") || lower.contains("সালাম") ->
                "${header}আসসালামু আলাইকুম! আমি **BHAI AGENT**। এখন অফলাইন বা API Key ছাড়া মোডে আছি।\n\n• **Studio** ট্যাবে যেকোনো API Key (Gemini, Groq, OpenAI, OpenRouter, DeepSeek, Anthropic, বা Custom URL) দিয়ে কানেক্ট করুন।\n• **Pilot** ট্যাবে গিয়ে আপনি এখনও সরাসরি অ্যাপ খোলা, অ্যালার্ম সেট করা বা সেটিংস খোলার মতো কাজ করতে পারবেন!"
            lower.contains("api") || lower.contains("key") || lower.contains("firebase") || lower.contains("setup") ->
                "${header}API কানেক্ট করতে:\n1. নিচের **Studio** ট্যাবে যান।\n2. **Universal AI Engine** কার্ডে আপনার API Key পেস্ট করুন (`AIza…`, `gsk_…`, `sk-or-…`, `sk-ant-…`, বা `sk-…`)।\n3. **Test & Fast** বাটনে চাপ দিলে স্বয়ংক্রিয়ভাবে দ্রুততম মডেল সিলেক্ট হয়ে যাবে!"
            lower.contains("open ") || lower.contains("khulo") || lower.contains("alarm") || lower.contains("wifi") ->
                "${header}এই কমান্ডটি অফলাইনেও চালানো যাবে! **Pilot** ট্যাবে গিয়ে কমান্ডটি দিন — BHAI AGENT সরাসরি আপনার ফোনে কাজটি করে দেবে।"
            else ->
                "${header}আমি এখন অফলাইন/নো-কী মোডে আছি, তাই এই প্রশ্নের লাইভ AI উত্তর তৈরি করতে পারছি না।\n\n**সমাধান:** ইন্টারনেট চালু করুন অথবা **Studio → Universal AI Engine**-এ গিয়ে আপনার পছন্দের API Key (Gemini / Groq / OpenAI / OpenRouter / DeepSeek / Anthropic / Custom URL) সেভ করুন। চাইলে এখনও **Pilot** ট্যাবে অ্যাপ খোলা, অ্যালার্ম বা সেটিংস কাজগুলো করতে পারবেন।"
        }
    }

    fun tryLocalPilotPlan(userCommand: String): PilotPlan? {
        val raw = userCommand.trim()
        val lower = raw.lowercase()
        val appTargets = listOf(
            "youtube", "facebook", "fb", "messenger", "whatsapp", "instagram",
            "telegram", "chrome", "play store", "playstore", "maps", "camera",
            "calculator", "gmail", "calendar", "clock", "settings", "termux",
        )

        if (lower.contains("alarm") || lower.contains("অ্যালার্ম")) {
            val timeMatch = Regex("(\\d{1,2}(?::\\d{2})?\\s*(?:am|pm)?)", RegexOption.IGNORE_CASE).find(raw)
            val time = timeMatch?.value?.trim().orEmpty().ifBlank { "07:00 AM" }
            return PilotPlan(
                summary = "Set Alarm (Offline)",
                spokenReply = "অফলাইন মোডে $time-এর অ্যালার্ম সেট করছি।",
                steps = listOf(
                    PilotStep(1, PilotActionType.SET_ALARM, "Set alarm for $time", time, "BHAI AGENT Alarm"),
                ),
            )
        }

        if (lower.contains("wifi") || lower.contains("wi-fi") || lower.contains("ওয়াইফাই")) {
            return PilotPlan(
                summary = "Open Wi-Fi Settings (Offline)",
                spokenReply = "ওয়াই-ফাই সেটিংস খুলছি।",
                steps = listOf(
                    PilotStep(1, PilotActionType.OPEN_SETTINGS, "Open Wi-Fi settings", "wifi", ""),
                ),
            )
        }

        if (lower.contains("bluetooth") || lower.contains("ব্লুটুথ")) {
            return PilotPlan(
                summary = "Open Bluetooth Settings (Offline)",
                spokenReply = "ব্লুটুথ সেটিংস খুলছি।",
                steps = listOf(
                    PilotStep(1, PilotActionType.OPEN_SETTINGS, "Open Bluetooth settings", "bluetooth", ""),
                ),
            )
        }

        if (lower.contains("open") || lower.contains("khul") || lower.contains("খোলো") || lower.contains("খুল")) {
            val matchedApp = appTargets.firstOrNull { lower.contains(it) }
            if (matchedApp != null) {
                val pretty = matchedApp.replaceFirstChar { it.uppercase() }
                return PilotPlan(
                    summary = "Open $pretty (Offline)",
                    spokenReply = "অফলাইন মোডে $pretty খুলছি।",
                    steps = listOf(
                        PilotStep(1, PilotActionType.OPEN_APP, "Open $pretty", pretty, ""),
                    ),
                )
            }
        }

        return null
    }
}
