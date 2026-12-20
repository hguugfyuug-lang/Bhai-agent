package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val TAG = "UniversalAiClient"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

data class UniversalMessage(
    val role: String, // "user" or "assistant"
    val text: String,
)

data class UniversalAiResult(
    val text: String,
    val provider: AiProvider,
    val modelUsed: String,
    val latencyMs: Long,
    val badge: String,
)

data class ModelProbeMetric(
    val model: String,
    val ok: Boolean,
    val latencyMs: Long,
    val note: String,
)

data class ConnectionProbeResult(
    val success: Boolean,
    val provider: AiProvider,
    val fastestModel: String,
    val latencyMs: Long,
    val message: String,
    val triedModels: List<String> = emptyList(),
    val metrics: List<ModelProbeMetric> = emptyList(),
)

/**
 * Clean, user-friendly exception (no raw IllegalStateException / stack leaks).
 */
class FriendlyAiException(
    val userMessage: String,
    val httpCode: Int = -1,
    val isFailoverEligible: Boolean = false,
    cause: Throwable? = null,
) : Exception(userMessage, cause)

/**
 * Zero-hang OkHttp Universal Multi-Provider AI Client supporting:
 * Gemini REST, Groq, OpenAI, OpenRouter, DeepSeek, Anthropic, and any Custom OpenAI-compatible URL.
 */
object UniversalAiClient {

    // Fast v4.0 AI request timeouts: connect 8s, read 18s, write 12s, call 24s
    private val aiClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .callTimeout(24, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    // Fast connection test / model probe timeouts: connect 7s, read 9s, write 7s, call 9s
    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .writeTimeout(7, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    // Circuit-breaker cooldown map: skips dead/rate-limited models for 90s for faster multi-step automation
    private const val MODEL_COOLDOWN_MS = 90_000L
    private val failedModelCooldownUntil = ConcurrentHashMap<String, Long>()

    fun resetCooldowns() {
        failedModelCooldownUntil.clear()
    }

    fun activeCooldownCount(): Int {
        val now = System.currentTimeMillis()
        return failedModelCooldownUntil.values.count { it > now }
    }

    /**
     * Tests the user's configured provider & key. When autoFastModel is ON, probes up to
     * 4 fast candidate models in parallel on Dispatchers.IO and persists the fastest responder.
     */
    suspend fun probeAndSelectFastest(
        context: Context,
        config: UniversalAiConfig,
    ): ConnectionProbeResult = withContext(Dispatchers.IO) {
        if (!FirebaseSafetyHelper.isOnline(context)) {
            return@withContext ConnectionProbeResult(
                success = false,
                provider = UniversalAiNormalizer.detectProvider(
                    config.selectedProvider,
                    UniversalAiNormalizer.sanitizeApiKey(config.apiKey),
                    config.customBaseUrl,
                ),
                fastestModel = "",
                latencyMs = 0L,
                message = "ইন্টারনেট সংযোগ নেই। ওয়াই-ফাই বা মোবাইল ডেটা চালু করে আবার চেষ্টা করুন।",
            )
        }

        val resolved = UniversalAiNormalizer.resolve(config)
        if (resolved.sanitizedKey.isBlank()) {
            return@withContext ConnectionProbeResult(
                success = false,
                provider = resolved.provider,
                fastestModel = "",
                latencyMs = 0L,
                message = "কোনো API Key দেওয়া হয়নি। আগে একটি বৈধ API Key দিন।",
            )
        }

        if (resolved.provider == AiProvider.CUSTOM && resolved.endpointUrl.isBlank()) {
            return@withContext ConnectionProbeResult(
                success = false,
                provider = resolved.provider,
                fastestModel = "",
                latencyMs = 0L,
                message = "সঠিক Custom Base URL দিন (যেমন https://your-api.com/v1)।",
            )
        }

        val candidates = if (config.autoFastModel) {
            resolved.candidateModels.take(4)
        } else {
            listOf(resolved.primaryModel)
        }

        val probeResults = coroutineScope {
            candidates.map { modelName ->
                async(Dispatchers.IO) {
                    val start = System.currentTimeMillis()
                    try {
                        val text = executeSingleCall(
                            client = probeClient,
                            provider = resolved.provider,
                            rawCustomUrl = config.customBaseUrl,
                            apiKey = resolved.sanitizedKey,
                            modelName = modelName,
                            systemInstruction = "Reply strictly with OK.",
                            history = emptyList(),
                            userPrompt = "Ping",
                            imageJpegBytes = null,
                            audioWavBytes = null,
                            jsonMode = false,
                            maxTokens = 16,
                        )
                        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        if (text.isBlank()) {
                            ProbeAttempt(modelName, false, elapsed, "Empty response")
                        } else {
                            ProbeAttempt(modelName, true, elapsed, "OK")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: FriendlyAiException) {
                        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        ProbeAttempt(modelName, false, elapsed, e.userMessage, e.httpCode)
                    } catch (e: Exception) {
                        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        ProbeAttempt(modelName, false, elapsed, mapGenericError(e))
                    }
                }
            }.awaitAll()
        }

        resetCooldowns()
        val winner = probeResults
            .filter { it.ok }
            .minByOrNull { it.latencyMs }

        val metrics = probeResults
            .sortedWith(compareBy<ProbeAttempt> { !it.ok }.thenBy { it.latencyMs })
            .map { attempt ->
                ModelProbeMetric(
                    model = attempt.model,
                    ok = attempt.ok,
                    latencyMs = attempt.latencyMs,
                    note = if (attempt.ok) "${attempt.latencyMs}ms"
                    else if (attempt.httpCode > 0) "HTTP ${attempt.httpCode}"
                    else attempt.error.take(28),
                )
            }

        val dataStore = AiConfigDataStore.getInstance(context)
        return@withContext if (winner != null) {
            val msg = "Connected! ${resolved.provider.displayName} • ${winner.model} (${winner.latencyMs}ms)"
            dataStore.saveFastProbeResult(winner.model, winner.latencyMs, msg)
            ConnectionProbeResult(
                success = true,
                provider = resolved.provider,
                fastestModel = winner.model,
                latencyMs = winner.latencyMs,
                message = msg,
                triedModels = candidates,
                metrics = metrics,
            )
        } else {
            val firstAuthError = probeResults.firstOrNull { it.httpCode == 401 || it.httpCode == 403 }
            val reason = firstAuthError?.error
                ?: probeResults.firstOrNull()?.error
                ?: "সার্ভার থেকে কোনো সাড়া পাওয়া যায়নি।"
            dataStore.saveStatusNote("Test failed: $reason")
            ConnectionProbeResult(
                success = false,
                provider = resolved.provider,
                fastestModel = "",
                latencyMs = 0L,
                message = reason,
                triedModels = candidates,
                metrics = metrics,
            )
        }
    }

    private data class ProbeAttempt(
        val model: String,
        val ok: Boolean,
        val latencyMs: Long,
        val error: String = "",
        val httpCode: Int = -1,
    )

    /**
     * Executes a completion with automatic failover across candidate models on 404/429/5xx/timeout/empty.
     */
    suspend fun generateWithFailover(
        context: Context,
        config: UniversalAiConfig,
        systemInstruction: String,
        history: List<UniversalMessage> = emptyList(),
        userPrompt: String,
        imageJpegBytes: ByteArray? = null,
        audioWavBytes: ByteArray? = null,
        jsonMode: Boolean = false,
        maxTokens: Int = 2048,
        probeIfNeeded: Boolean = true,
    ): UniversalAiResult = withContext(Dispatchers.IO) {
        if (!FirebaseSafetyHelper.isOnline(context)) {
            throw FriendlyAiException(
                "ইন্টারনেট সংযোগ নেই। অফলাইন মোডে চালু রাখা হয়েছে।",
                isFailoverEligible = false,
            )
        }

        val resolved = UniversalAiNormalizer.resolve(config)
        if (resolved.sanitizedKey.isBlank()) {
            throw FriendlyAiException(
                "কোনো API Key সেট করা নেই। Studio ট্যাবে গিয়ে API Key দিন।",
                isFailoverEligible = false,
            )
        }

        // If Auto-Fast is ON and we haven't probed a fast model yet for this provider, quickly probe first!
        var activeCandidates = resolved.candidateModels
        if (config.autoFastModel && config.probedFastModel.isBlank() && probeIfNeeded && activeCandidates.size > 1) {
            val probe = runCatching { probeAndSelectFastest(context, config) }.getOrNull()
            if (probe != null && probe.success && probe.fastestModel.isNotBlank()) {
                activeCandidates = buildList {
                    add(probe.fastestModel)
                    activeCandidates.forEach { if (it != probe.fastestModel) add(it) }
                }.take(4)
            }
        }

        // Skip models on 90s circuit-breaker cooldown unless every candidate is cooled down
        val nowMs = System.currentTimeMillis()
        val healthyCandidates = activeCandidates.filter { model ->
            val key = "${resolved.provider.id}|$model"
            (failedModelCooldownUntil[key] ?: 0L) <= nowMs
        }
        val orderedToTry = if (healthyCandidates.isNotEmpty()) healthyCandidates else activeCandidates

        var lastError: FriendlyAiException? = null
        val startAll = System.currentTimeMillis()
        for (modelName in orderedToTry) {
            val cooldownKey = "${resolved.provider.id}|$modelName"
            try {
                val text = executeSingleCall(
                    client = aiClient,
                    provider = resolved.provider,
                    rawCustomUrl = config.customBaseUrl,
                    apiKey = resolved.sanitizedKey,
                    modelName = modelName,
                    systemInstruction = systemInstruction,
                    history = history,
                    userPrompt = userPrompt,
                    imageJpegBytes = imageJpegBytes,
                    audioWavBytes = audioWavBytes,
                    jsonMode = jsonMode,
                    maxTokens = maxTokens,
                )
                val elapsed = (System.currentTimeMillis() - startAll).coerceAtLeast(1L)
                if (text.isBlank()) {
                    failedModelCooldownUntil[cooldownKey] = System.currentTimeMillis() + MODEL_COOLDOWN_MS
                    lastError = FriendlyAiException(
                        "মডেল খালি উত্তর দিয়েছে ($modelName)।",
                        isFailoverEligible = true,
                    )
                    Log.w(TAG, "Empty response from ${resolved.provider}/$modelName — failing over")
                    continue
                }
                failedModelCooldownUntil.remove(cooldownKey)
                if (config.autoFastModel && modelName != config.probedFastModel) {
                    runCatching {
                        AiConfigDataStore.getInstance(context).saveFastProbeResult(
                            modelName,
                            elapsed,
                            "Active: ${resolved.provider.shortBadge} • $modelName (${elapsed}ms)",
                        )
                    }
                }
                val badge = "${resolved.provider.shortBadge} • ${shortModelLabel(modelName)}"
                return@withContext UniversalAiResult(
                    text = text,
                    provider = resolved.provider,
                    modelUsed = modelName,
                    latencyMs = elapsed,
                    badge = badge,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: FriendlyAiException) {
                lastError = e
                if (!e.isFailoverEligible) {
                    throw e
                }
                failedModelCooldownUntil[cooldownKey] = System.currentTimeMillis() + MODEL_COOLDOWN_MS
                Log.w(TAG, "Model ${resolved.provider}/$modelName failed (${e.httpCode}); cooling down 90s & failing over")
            } catch (e: Exception) {
                failedModelCooldownUntil[cooldownKey] = System.currentTimeMillis() + MODEL_COOLDOWN_MS
                val friendly = FriendlyAiException(
                    mapGenericError(e),
                    isFailoverEligible = true,
                    cause = e,
                )
                lastError = friendly
                Log.w(TAG, "Model ${resolved.provider}/$modelName threw ${e.javaClass.simpleName}; cooling down 90s & failing over")
            }
        }

        throw lastError ?: FriendlyAiException(
            "কোনো মডেল থেকে সাড়া পাওয়া যায়নি। API Key বা ইন্টারনেট যাচাই করে আবার চেষ্টা করুন।",
        )
    }

    private fun executeSingleCall(
        client: OkHttpClient,
        provider: AiProvider,
        rawCustomUrl: String,
        apiKey: String,
        modelName: String,
        systemInstruction: String,
        history: List<UniversalMessage>,
        userPrompt: String,
        imageJpegBytes: ByteArray?,
        audioWavBytes: ByteArray?,
        jsonMode: Boolean,
        maxTokens: Int,
    ): String {
        val url = UniversalAiNormalizer.resolveEndpointUrl(provider, rawCustomUrl, modelName)
        if (url.isBlank()) {
            throw FriendlyAiException(
                "সঠিক API Endpoint URL পাওয়া যায়নি।",
                isFailoverEligible = false,
            )
        }

        val (requestBody, requestBuilder) = when (provider) {
            AiProvider.GEMINI -> buildGeminiRequest(
                url = url,
                apiKey = apiKey,
                systemInstruction = systemInstruction,
                history = history,
                userPrompt = userPrompt,
                imageJpegBytes = imageJpegBytes,
                audioWavBytes = audioWavBytes,
                jsonMode = jsonMode,
                maxTokens = maxTokens,
            )
            AiProvider.ANTHROPIC -> buildAnthropicRequest(
                url = url,
                apiKey = apiKey,
                modelName = modelName,
                systemInstruction = systemInstruction,
                history = history,
                userPrompt = userPrompt,
                imageJpegBytes = imageJpegBytes,
                maxTokens = maxTokens,
            )
            else -> buildOpenAiCompatibleRequest(
                provider = provider,
                url = url,
                apiKey = apiKey,
                modelName = modelName,
                systemInstruction = systemInstruction,
                history = history,
                userPrompt = userPrompt,
                imageJpegBytes = imageJpegBytes,
                jsonMode = jsonMode,
                maxTokens = maxTokens,
            )
        }

        val request = requestBuilder
            .post(requestBody.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val response = try {
            client.newCall(request).execute()
        } catch (e: SocketTimeoutException) {
            throw FriendlyAiException(
                "সার্ভার উত্তর দিতে দেরি করছে (Timeout)। অন্য মডেল চেষ্টা করা হচ্ছে…",
                isFailoverEligible = true,
                cause = e,
            )
        } catch (e: UnknownHostException) {
            throw FriendlyAiException(
                "সার্ভারের সাথে সংযোগ করা যায়নি। ইন্টারনেট বা URL চেক করুন।",
                isFailoverEligible = false,
                cause = e,
            )
        } catch (e: IOException) {
            throw FriendlyAiException(
                "নেটওয়ার্ক সংযোগে সমস্যা হয়েছে। আবার চেষ্টা করুন।",
                isFailoverEligible = true,
                cause = e,
            )
        }

        response.use { res ->
            val rawBody = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val snippet = extractErrorSnippet(rawBody)
                val code = res.code
                val failover = code == 404 || code == 429 || code in 500..599 ||
                    (code == 400 && ("model" in snippet.lowercase() || "not found" in snippet.lowercase() || "unsupported" in snippet.lowercase()))
                val msg = when (code) {
                    401, 403 -> "${provider.displayName}: API Key সঠিক নয় বা অ্যাক্সেস নেই ($code)।"
                    404 -> "${provider.displayName}: মডেল '$modelName' পাওয়া যায়নি (404)।"
                    429 -> "${provider.displayName}: রেট লিমিট শেষ হয়েছে (429)। কিছুক্ষণ পর চেষ্টা করুন।"
                    in 500..599 -> "${provider.displayName}: সার্ভার সাময়িকভাবে ব্যস্ত ($code)।"
                    else -> "${provider.displayName} ত্রুটি ($code): ${snippet.ifBlank { "অন্য মডেল বা সেটিং চেষ্টা করুন।" }}"
                }
                throw FriendlyAiException(msg, httpCode = code, isFailoverEligible = failover)
            }

            if (rawBody.isBlank()) {
                throw FriendlyAiException(
                    "সার্ভার থেকে খালি ডেটা এসেছে।",
                    httpCode = res.code,
                    isFailoverEligible = true,
                )
            }

            return parseResponseText(provider, rawBody).trim()
        }
    }

    private fun buildGeminiRequest(
        url: String,
        apiKey: String,
        systemInstruction: String,
        history: List<UniversalMessage>,
        userPrompt: String,
        imageJpegBytes: ByteArray?,
        audioWavBytes: ByteArray?,
        jsonMode: Boolean,
        maxTokens: Int,
    ): Pair<JSONObject, Request.Builder> {
        val contents = JSONArray()
        history.takeLast(14).forEach { msg ->
            if (msg.text.isNotBlank()) {
                val role = if (msg.role == "model" || msg.role == "assistant") "model" else "user"
                contents.put(
                    JSONObject().apply {
                        put("role", role)
                        put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
                    },
                )
            }
        }

        val userParts = JSONArray()
        if (imageJpegBytes != null && imageJpegBytes.isNotEmpty()) {
            userParts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().apply {
                        put("mime_type", "image/jpeg")
                        put("data", Base64.encodeToString(imageJpegBytes, Base64.NO_WRAP))
                    },
                ),
            )
        }
        if (audioWavBytes != null && audioWavBytes.isNotEmpty()) {
            userParts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().apply {
                        put("mime_type", "audio/wav")
                        put("data", Base64.encodeToString(audioWavBytes, Base64.NO_WRAP))
                    },
                ),
            )
        }
        userParts.put(JSONObject().put("text", userPrompt.ifBlank { "Hello" }))
        contents.put(
            JSONObject().apply {
                put("role", "user")
                put("parts", userParts)
            },
        )

        val body = JSONObject().apply {
            put("contents", contents)
            if (systemInstruction.isNotBlank()) {
                put(
                    "system_instruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction)),
                    ),
                )
            }
            put(
                "generationConfig",
                JSONObject().apply {
                    put("maxOutputTokens", maxTokens.coerceIn(16, 4096))
                    if (jsonMode) {
                        put("responseMimeType", "application/json")
                    }
                },
            )
        }

        val builder = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
        return body to builder
    }

    private fun buildAnthropicRequest(
        url: String,
        apiKey: String,
        modelName: String,
        systemInstruction: String,
        history: List<UniversalMessage>,
        userPrompt: String,
        imageJpegBytes: ByteArray?,
        maxTokens: Int,
    ): Pair<JSONObject, Request.Builder> {
        val messages = JSONArray()
        history.takeLast(14).forEach { msg ->
            if (msg.text.isNotBlank()) {
                val role = if (msg.role == "model" || msg.role == "assistant") "assistant" else "user"
                messages.put(
                    JSONObject().apply {
                        put("role", role)
                        put("content", msg.text)
                    },
                )
            }
        }
        val contentArr = JSONArray()
        if (imageJpegBytes != null && imageJpegBytes.isNotEmpty()) {
            contentArr.put(
                JSONObject().apply {
                    put("type", "image")
                    put(
                        "source",
                        JSONObject().apply {
                            put("type", "base64")
                            put("media_type", "image/jpeg")
                            put("data", Base64.encodeToString(imageJpegBytes, Base64.NO_WRAP))
                        },
                    )
                },
            )
        }
        contentArr.put(
            JSONObject().apply {
                put("type", "text")
                put("text", userPrompt.ifBlank { "Hello" })
            },
        )
        messages.put(
            JSONObject().apply {
                put("role", "user")
                put("content", contentArr)
            },
        )

        val body = JSONObject().apply {
            put("model", modelName)
            put("max_tokens", maxTokens.coerceIn(16, 4096))
            if (systemInstruction.isNotBlank()) {
                put("system", systemInstruction)
            }
            put("messages", messages)
        }

        val builder = Request.Builder()
            .url(url)
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("Content-Type", "application/json")
        return body to builder
    }

    private fun buildOpenAiCompatibleRequest(
        provider: AiProvider,
        url: String,
        apiKey: String,
        modelName: String,
        systemInstruction: String,
        history: List<UniversalMessage>,
        userPrompt: String,
        imageJpegBytes: ByteArray?,
        jsonMode: Boolean,
        maxTokens: Int,
    ): Pair<JSONObject, Request.Builder> {
        val messages = JSONArray()
        if (systemInstruction.isNotBlank()) {
            messages.put(
                JSONObject().apply {
                    put("role", "system")
                    put("content", systemInstruction)
                },
            )
        }
        history.takeLast(14).forEach { msg ->
            if (msg.text.isNotBlank()) {
                val role = if (msg.role == "model" || msg.role == "assistant") "assistant" else "user"
                messages.put(
                    JSONObject().apply {
                        put("role", role)
                        put("content", msg.text)
                    },
                )
            }
        }

        val supportsImageData = provider == AiProvider.OPENAI || provider == AiProvider.OPENROUTER || provider == AiProvider.CUSTOM
        if (imageJpegBytes != null && imageJpegBytes.isNotEmpty() && supportsImageData) {
            val b64 = Base64.encodeToString(imageJpegBytes, Base64.NO_WRAP)
            val contentArr = JSONArray().apply {
                put(
                    JSONObject().apply {
                        put("type", "text")
                        put("text", userPrompt.ifBlank { "Analyze this image." })
                    },
                )
                put(
                    JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                    },
                )
            }
            messages.put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", contentArr)
                },
            )
        } else {
            messages.put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", userPrompt.ifBlank { "Hello" })
                },
            )
        }

        val body = JSONObject().apply {
            put("model", modelName)
            put("messages", messages)
            put("max_tokens", maxTokens.coerceIn(16, 4096))
            if (jsonMode && (provider == AiProvider.OPENAI || provider == AiProvider.GROQ || provider == AiProvider.DEEPSEEK)) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
        }

        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
        if (provider == AiProvider.OPENROUTER) {
            builder.header("HTTP-Referer", "https://bhai-agent.local")
            builder.header("X-Title", "BHAI AGENT")
        }
        return body to builder
    }

    private fun parseResponseText(provider: AiProvider, rawBody: String): String {
        val root = JSONObject(rawBody)
        return when (provider) {
            AiProvider.GEMINI -> {
                val parts = root.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                if (parts == null) "" else buildString {
                    for (i in 0 until parts.length()) {
                        append(parts.optJSONObject(i)?.optString("text").orEmpty())
                    }
                }
            }
            AiProvider.ANTHROPIC -> {
                val content = root.optJSONArray("content")
                if (content == null) "" else buildString {
                    for (i in 0 until content.length()) {
                        val block = content.optJSONObject(i)
                        if (block?.optString("type") == "text") {
                            append(block.optString("text").orEmpty())
                        }
                    }
                }
            }
            else -> {
                root.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
            }
        }
    }

    private fun extractErrorSnippet(rawBody: String): String {
        return try {
            val obj = JSONObject(rawBody)
            when {
                obj.has("error") -> {
                    val err = obj.opt("error")
                    if (err is JSONObject) err.optString("message").take(140)
                    else err?.toString().orEmpty().take(140)
                }
                obj.has("message") -> obj.optString("message").take(140)
                else -> rawBody.take(120)
            }
        } catch (_: Exception) {
            rawBody.take(120)
        }
    }

    private fun mapGenericError(e: Exception): String = when (e) {
        is SocketTimeoutException -> "সার্ভার উত্তর দিতে দেরি করছে (Timeout)।"
        is UnknownHostException -> "ইন্টারনেট সংযোগ নেই বা সার্ভার খুঁজে পাওয়া যায়নি।"
        is IOException -> "নেটওয়ার্ক সংযোগ বিচ্ছিন্ন হয়েছে।"
        else -> "AI সার্ভারে সংযোগ করা যায়নি। সেটিংস যাচাই করে আবার চেষ্টা করুন।"
    }

    fun stripJsonFences(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val withoutOpen = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```")
        val endFence = withoutOpen.lastIndexOf("```")
        val inner = if (endFence >= 0) withoutOpen.substring(0, endFence) else withoutOpen
        return inner.trim()
    }

    fun bitmapToJpegBytes(bitmap: Bitmap?, maxSide: Int = 960, quality: Int = 72): ByteArray? {
        if (bitmap == null) return null
        return try {
            val curMax = maxOf(bitmap.width, bitmap.height)
            val scaled = if (curMax > maxSide && curMax > 0) {
                val ratio = maxSide.toFloat() / curMax.toFloat()
                val w = (bitmap.width * ratio).toInt().coerceAtLeast(1)
                val h = (bitmap.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bitmap, w, h, true)
            } else {
                bitmap
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (scaled !== bitmap) scaled.recycle()
            out.toByteArray()
        } catch (_: Exception) {
            null
        }
    }

    private fun shortModelLabel(modelName: String): String {
        val afterSlash = modelName.substringAfterLast('/')
        return afterSlash.take(16).uppercase()
    }
}
