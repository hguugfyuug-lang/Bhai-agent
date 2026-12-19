package com.example.data.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.firebase.FirebaseApp
import java.net.URI

/**
 * Supported AI providers for BHAI AGENT's zero-crash Universal Multi-Provider AI layer.
 */
enum class AiProvider(
    val id: String,
    val displayName: String,
    val shortBadge: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val fastCandidates: List<String>,
    val keyHint: String,
) {
    AUTO(
        id = "auto",
        displayName = "Auto Detect",
        shortBadge = "AUTO",
        defaultBaseUrl = "",
        defaultModel = "auto",
        fastCandidates = emptyList(),
        keyHint = "AIza… / gsk_… / sk-or-… / sk-ant-… / sk-…",
    ),
    GEMINI(
        id = "gemini",
        displayName = "Gemini",
        shortBadge = "GEMINI",
        defaultBaseUrl = "https://generativelanguage.googleapis.com",
        defaultModel = "gemini-2.5-flash",
        fastCandidates = listOf(
            "gemini-2.5-flash-lite",
            "gemini-2.5-flash",
            "gemini-2.0-flash",
            "gemini-2.0-flash-lite",
        ),
        keyHint = "AIzaSy…",
    ),
    GROQ(
        id = "groq",
        displayName = "Groq",
        shortBadge = "GROQ",
        defaultBaseUrl = "https://api.groq.com/openai/v1/chat/completions",
        defaultModel = "llama-3.3-70b-versatile",
        fastCandidates = listOf(
            "llama-3.1-8b-instant",
            "llama-3.3-70b-versatile",
            "gemma2-9b-it",
            "mixtral-8x7b-32768",
        ),
        keyHint = "gsk_…",
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI",
        shortBadge = "OPENAI",
        defaultBaseUrl = "https://api.openai.com/v1/chat/completions",
        defaultModel = "gpt-4o-mini",
        fastCandidates = listOf(
            "gpt-4o-mini",
            "gpt-4.1-mini",
            "gpt-4.1-nano",
            "gpt-4o",
        ),
        keyHint = "sk-proj-… or sk-…",
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        shortBadge = "ROUTER",
        defaultBaseUrl = "https://openrouter.ai/api/v1/chat/completions",
        defaultModel = "google/gemini-2.0-flash-001",
        fastCandidates = listOf(
            "google/gemini-2.0-flash-001",
            "meta-llama/llama-3.3-70b-instruct",
            "openai/gpt-4o-mini",
            "deepseek/deepseek-chat",
        ),
        keyHint = "sk-or-v1-…",
    ),
    DEEPSEEK(
        id = "deepseek",
        displayName = "DeepSeek",
        shortBadge = "DEEPSEEK",
        defaultBaseUrl = "https://api.deepseek.com/chat/completions",
        defaultModel = "deepseek-chat",
        fastCandidates = listOf(
            "deepseek-chat",
            "deepseek-reasoner",
        ),
        keyHint = "sk-…",
    ),
    ANTHROPIC(
        id = "anthropic",
        displayName = "Anthropic",
        shortBadge = "CLAUDE",
        defaultBaseUrl = "https://api.anthropic.com/v1/messages",
        defaultModel = "claude-3-5-haiku-latest",
        fastCandidates = listOf(
            "claude-3-5-haiku-latest",
            "claude-3-5-sonnet-latest",
            "claude-3-haiku-20240307",
        ),
        keyHint = "sk-ant-…",
    ),
    CUSTOM(
        id = "custom",
        displayName = "Custom URL",
        shortBadge = "CUSTOM",
        defaultBaseUrl = "",
        defaultModel = "gpt-4o-mini",
        fastCandidates = listOf(
            "gpt-4o-mini",
            "llama-3.1-8b-instant",
            "deepseek-chat",
            "qwen2.5-7b-instruct",
        ),
        keyHint = "Any OpenAI-compatible API key",
    );

    companion object {
        fun fromId(id: String?): AiProvider =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: AUTO
    }
}

data class UniversalAiConfig(
    val selectedProvider: AiProvider = AiProvider.AUTO,
    val apiKey: String = "",
    val modelName: String = "",
    val customBaseUrl: String = "",
    val autoFastModel: Boolean = true,
    val probedFastModel: String = "",
    val lastLatencyMs: Long = 0L,
    val lastStatusNote: String = "",
)

data class ResolvedEndpoint(
    val provider: AiProvider,
    val endpointUrl: String,
    val primaryModel: String,
    val candidateModels: List<String>,
    val sanitizedKey: String,
)

/**
 * Pure, testable normalization & auto-detection logic for keys, URLs, and model names.
 */
object UniversalAiNormalizer {

    /**
     * Trims whitespace/newlines/control chars and strips any leading "Bearer " prefixes.
     */
    fun sanitizeApiKey(raw: String): String {
        var cleaned = raw
            .replace("\r", "")
            .replace("\n", "")
            .replace("\t", "")
            .trim()
        while (cleaned.startsWith("bearer ", ignoreCase = true)) {
            cleaned = cleaned.substring(7).trim()
        }
        return cleaned.trim('"').trim('\'').trim()
    }

    /**
     * Detects the actual provider from key prefix and optional custom base URL.
     */
    fun detectProvider(
        selected: AiProvider,
        sanitizedKey: String,
        rawCustomUrl: String,
    ): AiProvider {
        if (selected != AiProvider.AUTO) return selected
        val urlLower = rawCustomUrl.trim().lowercase()
        return when {
            sanitizedKey.startsWith("AIza") -> AiProvider.GEMINI
            sanitizedKey.startsWith("gsk_") -> AiProvider.GROQ
            sanitizedKey.startsWith("sk-or-") -> AiProvider.OPENROUTER
            sanitizedKey.startsWith("sk-ant-") -> AiProvider.ANTHROPIC
            "deepseek" in urlLower -> AiProvider.DEEPSEEK
            "openrouter.ai" in urlLower -> AiProvider.OPENROUTER
            "groq.com" in urlLower -> AiProvider.GROQ
            "anthropic.com" in urlLower -> AiProvider.ANTHROPIC
            "generativelanguage.googleapis.com" in urlLower -> AiProvider.GEMINI
            urlLower.isNotBlank() && ("openai.com" !in urlLower) -> AiProvider.CUSTOM
            sanitizedKey.startsWith("sk-") -> AiProvider.OPENAI
            else -> AiProvider.GEMINI
        }
    }

    /**
     * Normalizes custom OpenAI-compatible URLs into a safe HTTP(S) chat completions endpoint.
     */
    fun normalizeCustomChatEndpoint(rawUrl: String): String {
        var trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed = "https://$trimmed"
        }
        // Validate URI scheme safely
        val parsed = try {
            URI(trimmed)
        } catch (_: Exception) {
            return ""
        }
        val scheme = parsed.scheme?.lowercase().orEmpty()
        if (scheme != "http" && scheme != "https") return ""
        if (parsed.host.isNullOrBlank()) return ""

        val lower = trimmed.lowercase()
        return when {
            lower.endsWith("/chat/completions") -> trimmed
            lower.endsWith("/v1") -> "$trimmed/chat/completions"
            lower.endsWith("/openai/v1") -> "$trimmed/chat/completions"
            else -> "$trimmed/v1/chat/completions"
        }
    }

    fun buildGeminiGenerateUrl(modelName: String): String {
        val cleanModel = modelName.trim().removePrefix("models/")
        return "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent"
    }

    /**
     * Resolves an endpoint URL for any provider.
     */
    fun resolveEndpointUrl(provider: AiProvider, rawCustomUrl: String, modelName: String): String {
        val customNormalized = normalizeCustomChatEndpoint(rawCustomUrl)
        return when (provider) {
            AiProvider.GEMINI -> buildGeminiGenerateUrl(modelName)
            AiProvider.GROQ -> if (customNormalized.isNotBlank() && "groq" in rawCustomUrl.lowercase()) customNormalized
            else provider.defaultBaseUrl
            AiProvider.OPENROUTER -> if (customNormalized.isNotBlank() && "openrouter" in rawCustomUrl.lowercase()) customNormalized
            else provider.defaultBaseUrl
            AiProvider.ANTHROPIC -> if (rawCustomUrl.isNotBlank() && "anthropic" in rawCustomUrl.lowercase()) {
                val base = rawCustomUrl.trim().trimEnd('/')
                if (base.endsWith("/v1/messages")) base else "$base/v1/messages"
            } else provider.defaultBaseUrl
            AiProvider.DEEPSEEK -> if (customNormalized.isNotBlank() && "deepseek" in rawCustomUrl.lowercase()) customNormalized
            else provider.defaultBaseUrl
            AiProvider.OPENAI -> if (customNormalized.isNotBlank() && "openai" in rawCustomUrl.lowercase()) customNormalized
            else provider.defaultBaseUrl
            AiProvider.CUSTOM -> customNormalized.ifBlank { AiProvider.OPENAI.defaultBaseUrl }
            AiProvider.AUTO -> ""
        }
    }

    /**
     * Prevents mismatched model names across providers (e.g., never send gemini-2.5-flash to OpenAI/Groq).
     */
    fun normalizeModelForProvider(provider: AiProvider, rawModel: String): String {
        val m = rawModel.trim()
        if (m.isEmpty() || m.equals("auto", ignoreCase = true)) return provider.defaultModel
        val lower = m.lowercase()
        return when (provider) {
            AiProvider.GEMINI -> {
                val clean = m.removePrefix("models/")
                val cl = clean.lowercase()
                if (cl.startsWith("gemini-") || cl.startsWith("gemma-")) clean
                else provider.defaultModel
            }
            AiProvider.GROQ -> {
                if ("gemini" in lower || "claude" in lower || "gpt-" in lower || "deepseek-chat" == lower) {
                    provider.defaultModel
                } else m
            }
            AiProvider.OPENAI -> {
                if ("gemini" in lower || "claude" in lower || "llama" in lower || "mixtral" in lower || "deepseek" in lower || "/" in m) {
                    provider.defaultModel
                } else m
            }
            AiProvider.DEEPSEEK -> {
                if (lower.startsWith("deepseek")) m else provider.defaultModel
            }
            AiProvider.ANTHROPIC -> {
                if (lower.startsWith("claude")) m else provider.defaultModel
            }
            AiProvider.OPENROUTER -> {
                if ("/" in m) m
                else when {
                    lower.startsWith("gemini") -> "google/$m"
                    lower.startsWith("gpt-") -> "openai/$m"
                    lower.startsWith("claude") -> "anthropic/$m"
                    lower.startsWith("deepseek") -> "deepseek/$m"
                    else -> provider.defaultModel
                }
            }
            AiProvider.CUSTOM -> m
            AiProvider.AUTO -> m
        }
    }

    /**
     * Builds ordered candidate models (up to 4) for probing and automatic failover.
     */
    fun buildCandidateModels(
        provider: AiProvider,
        requestedModel: String,
        probedFastModel: String,
        autoFastModel: Boolean,
    ): List<String> {
        val normalizedRequested = normalizeModelForProvider(provider, requestedModel)
        val normalizedProbed = if (probedFastModel.isNotBlank()) {
            normalizeModelForProvider(provider, probedFastModel)
        } else ""

        return buildList {
            if (autoFastModel && normalizedProbed.isNotBlank()) {
                add(normalizedProbed)
            }
            if (requestedModel.isNotBlank() && normalizedRequested !in this) {
                add(normalizedRequested)
            }
            provider.fastCandidates.forEach { cand ->
                if (cand !in this && size < 4) {
                    add(cand)
                }
            }
            if (isEmpty()) {
                add(provider.defaultModel)
            }
        }.take(4)
    }

    fun resolve(config: UniversalAiConfig): ResolvedEndpoint {
        val cleanKey = sanitizeApiKey(config.apiKey)
        val provider = detectProvider(config.selectedProvider, cleanKey, config.customBaseUrl)
        val candidates = buildCandidateModels(
            provider = provider,
            requestedModel = config.modelName,
            probedFastModel = config.probedFastModel,
            autoFastModel = config.autoFastModel,
        )
        val primaryModel = candidates.first()
        val endpointUrl = resolveEndpointUrl(provider, config.customBaseUrl, primaryModel)
        return ResolvedEndpoint(
            provider = provider,
            endpointUrl = endpointUrl,
            primaryModel = primaryModel,
            candidateModels = candidates,
            sanitizedKey = cleanKey,
        )
    }

    fun maskKey(raw: String): String {
        val clean = sanitizeApiKey(raw)
        return when {
            clean.isEmpty() -> "Not set"
            clean.length <= 8 -> "••••${clean.takeLast(2)}"
            else -> "${clean.take(5)}••••${clean.takeLast(4)}"
        }
    }
}

/**
 * Safe Firebase & network helpers: NEVER hardcode R.string.default_web_client_id or assume Firebase exists.
 */
object FirebaseSafetyHelper {
    fun getOptionalStringResource(context: Context, name: String): String? {
        return try {
            val resId = context.resources.getIdentifier(name, "string", context.packageName)
            if (resId == 0) null
            else context.getString(resId).trim().takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun getDefaultWebClientId(context: Context): String? =
        getOptionalStringResource(context, "default_web_client_id")

    fun isFirebaseAvailable(context: Context): Boolean {
        return try {
            val appContext = context.applicationContext ?: context
            val apps = FirebaseApp.getApps(appContext)
            if (apps.isNotEmpty()) {
                true
            } else {
                val hasGoogleAppId = getOptionalStringResource(appContext, "google_app_id") != null
                if (!hasGoogleAppId) {
                    false
                } else {
                    FirebaseApp.initializeApp(appContext) != null
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isOnline(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            true
        }
    }
}
