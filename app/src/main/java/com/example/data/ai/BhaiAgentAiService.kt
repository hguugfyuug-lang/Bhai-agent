package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.data.local.AgentModelTier
import com.example.data.local.MemoryEntity
import com.example.data.local.MessageEntity
import com.example.data.local.SkillEntity
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.math.max

private const val TAG = "BhaiAgentAiService"
private const val PRIMARY_TIMEOUT_MS = 20_000L
private const val FALLBACK_TIMEOUT_MS = 20_000L
private const val TERTIARY_TIMEOUT_MS = 20_000L
private const val MAX_IMAGE_DIMENSION = 1280

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:404|429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
    "not found",
    "not supported",
)

data class GeneratedSkillDraft(
    val name: String,
    val slashTag: String,
    val category: String,
    val description: String,
    val systemPrompt: String,
    val starterPrompt: String,
)

data class ExtractedMemoryDraft(
    val title: String,
    val content: String,
    val category: String,
)

data class SlashMode(
    val slash: String,
    val label: String,
    val hint: String,
    val instruction: String,
)

val AGENT_SLASH_MODES = listOf(
    SlashMode(
        slash = "/chat",
        label = "Chat",
        hint = "All-purpose intelligent mobile agent",
        instruction = "Respond clearly, concisely, and intelligently as a versatile mobile AI agent.",
    ),
    SlashMode(
        slash = "/code",
        label = "Code",
        hint = "Write, refactor, and explain code",
        instruction = "Focus on clean, production-ready code with clear fenced code blocks and brief explanations.",
    ),
    SlashMode(
        slash = "/plan",
        label = "Plan",
        hint = "Step-by-step roadmaps & app architecture",
        instruction = "Break down the user's goal into ordered phases, key deliverables, risks, and immediate next steps.",
    ),
    SlashMode(
        slash = "/docs",
        label = "Docs",
        hint = "Structured READMEs, notes, and reports",
        instruction = "Produce clean, publication-ready Markdown documentation with headings and crisp bullet points.",
    ),
    SlashMode(
        slash = "/video",
        label = "Video",
        hint = "Reels/Shorts scripts & shot-by-shot plans",
        instruction = "Deliver a punchy video script with Hook, Visual Scenes, Voiceover, Text Overlay cues, and CTA.",
    ),
    SlashMode(
        slash = "/fix",
        label = "Fix",
        hint = "Debug crashes, errors, and logs fast",
        instruction = "Pinpoint the root cause quickly and give the exact fix with minimal fluff.",
    ),
    SlashMode(
        slash = "/termux",
        label = "Termux",
        hint = "Android CLI, Git, Node & bridge helpers",
        instruction = "Provide safe Android Termux and CLI commands with concise explanations for each step.",
    ),
)

class BhaiAgentAiService(private val context: Context? = null) {

    private val skillSchema = Schema.obj(
        properties = mapOf(
            "name" to Schema.string(description = "Short clear skill name (2-4 words)"),
            "slashTag" to Schema.string(description = "Lowercase slash command starting with / e.g. /seo"),
            "category" to Schema.enumeration(
                values = listOf("Coding", "Content", "System", "Custom"),
                description = "Best matching category",
            ),
            "description" to Schema.string(description = "One-sentence description of what this skill does"),
            "systemPrompt" to Schema.string(description = "Detailed instruction guiding the AI when active"),
            "starterPrompt" to Schema.string(description = "A helpful sample prompt starting with the slashTag"),
        ),
    )

    private val memoryExtractionSchema = Schema.obj(
        properties = mapOf(
            "memories" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Short label (2-4 words)"),
                        "content" to Schema.string(description = "Concise reusable fact or preference"),
                        "category" to Schema.enumeration(
                            values = listOf("Preference", "Project", "Fact", "Rule"),
                            description = "Memory category",
                        ),
                    ),
                ),
                description = "Up to 4 genuinely useful durable facts extracted from the conversation",
            ),
        ),
    )

    private fun createChatModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstructionText: String,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = content {
            text(systemInstructionText)
        },
    )

    private fun createStructuredModel(
        modelName: String,
        level: ThinkingLevel,
        schema: Schema,
        maxTokens: Int = 4096,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
    )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        tertiary: GenerativeModel? = null,
        block: suspend (GenerativeModel, Boolean) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, false) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Helium model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary Helium model hit transient/quota/404 error; falling back", e)
        }
        if (tertiary == null) {
            return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, true) }
        }
        try {
            return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, true) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Secondary free-tier model timed out; trying final fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Secondary free-tier model hit transient/quota/404 error; trying final fallback", e)
        }
        return withTimeout(TERTIARY_TIMEOUT_MS) { block(tertiary, true) }
    }

    fun buildSystemInstruction(
        modeSlash: String,
        activeSkills: List<SkillEntity>,
        enabledMemories: List<MemoryEntity>,
        userName: String,
    ): String {
        val mode = AGENT_SLASH_MODES.firstOrNull { it.slash == modeSlash } ?: AGENT_SLASH_MODES.first()
        return buildString {
            appendLine("You are BHAI AGENT, an ultra-capable, helpful mobile AI agent created by Developer Saidul.")
            if (userName.isNotBlank()) {
                appendLine("The user's preferred name is $userName.")
            }
            appendLine("Always match the user's language naturally (English, Bangla বাংলা, or Banglish).")
            appendLine("Keep responses crisp, well-organized for mobile reading, and practical.")
            appendLine("Active mode (${mode.slash}): ${mode.instruction}")
            if (enabledMemories.isNotEmpty()) {
                appendLine("\nPersistent User Memories:")
                enabledMemories.take(20).forEach { mem ->
                    appendLine("- [${mem.category}] ${mem.title}: ${mem.content}")
                }
            }
            if (activeSkills.isNotEmpty()) {
                appendLine("\nActive Agent Skills:")
                activeSkills.take(8).forEach { skill ->
                    appendLine("- ${skill.name} (${skill.slashTag}): ${skill.systemPrompt}")
                }
            }
            appendLine("\nFormat code inside triple backticks with language tags when relevant.")
        }
    }

    suspend fun streamReply(
        historyMessages: List<MessageEntity>,
        userPrompt: String,
        attachedBitmap: Bitmap?,
        modeSlash: String,
        modelTier: AgentModelTier,
        activeSkills: List<SkillEntity>,
        enabledMemories: List<MemoryEntity>,
        userName: String,
        onChunk: (partialText: String, usedFallback: Boolean) -> Unit,
    ): Pair<String, String> {
        val systemText = buildSystemInstruction(modeSlash, activeSkills, enabledMemories, userName)

        val ctx = context
        if (ctx != null) {
            val cfg = AiConfigDataStore.getInstance(ctx).getConfig()
            val cleanKey = UniversalAiNormalizer.sanitizeApiKey(cfg.apiKey)
            if (!FirebaseSafetyHelper.isOnline(ctx)) {
                val offlineText = OfflineAgentFallback.replyForChat(
                    userPrompt,
                    "ইন্টারনেট সংযোগ নেই — অফলাইন মোড",
                )
                onChunk(offlineText, true)
                return offlineText to "OFFLINE"
            }

            if (cleanKey.isNotBlank()) {
                val universalHistory = historyMessages
                    .filter { !it.isError && it.content.isNotBlank() }
                    .takeLast(14)
                    .map { msg ->
                        UniversalMessage(
                            role = if (msg.role == "model") "assistant" else "user",
                            text = msg.content,
                        )
                    }
                val imgBytes = UniversalAiClient.bitmapToJpegBytes(attachedBitmap, maxSide = 1024, quality = 74)
                val result = UniversalAiClient.generateWithFailover(
                    context = ctx,
                    config = cfg,
                    systemInstruction = systemText,
                    history = universalHistory,
                    userPrompt = userPrompt.ifBlank { "Please analyze the attached image in detail." },
                    imageJpegBytes = imgBytes,
                    jsonMode = false,
                    maxTokens = if (modelTier == AgentModelTier.DEEP) 3072 else 2048,
                )
                onChunk(result.text, false)
                return result.text to result.badge
            }

            if (!FirebaseSafetyHelper.isFirebaseAvailable(ctx)) {
                val noKeyText = OfflineAgentFallback.replyForChat(
                    userPrompt,
                    "কোনো API Key সেট করা নেই",
                )
                onChunk(noKeyText, true)
                return noKeyText to "NO KEY"
            }
        }

        val (primaryName, primaryLevel, primaryBadge) = when (modelTier) {
            AgentModelTier.SMART -> Triple("gemini-helium", ThinkingLevel.LOW, AgentModelTier.SMART.badge)
            AgentModelTier.DEEP -> Triple("gemini-helium", ThinkingLevel.MEDIUM, AgentModelTier.DEEP.badge)
            AgentModelTier.FAST -> Triple("gemini-helium", ThinkingLevel.MINIMAL, AgentModelTier.FAST.badge)
        }

        val primaryModel = createChatModel(primaryName, primaryLevel, systemText)
        val fallbackModel = createChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, systemText)
        val tertiaryModel = createChatModel("gemini-4-hydrogen", ThinkingLevel.LOW, systemText)

        // Keep the last 16 valid messages to preserve fast context window
        val chatHistory: List<Content> = historyMessages
            .filter { !it.isError && it.content.isNotBlank() }
            .takeLast(16)
            .map { msg ->
                val role = if (msg.role == "model") "model" else "user"
                content(role) { text(msg.content) }
            }

        val promptContent = content("user") {
            if (attachedBitmap != null) {
                image(attachedBitmap)
            }
            text(userPrompt.ifBlank { "Please analyze the attached image in detail." })
        }

        return runWithFallback(primaryModel, fallbackModel, tertiaryModel) { model, usedFallback ->
            val buffer = StringBuilder()
            val chat = model.startChat(history = chatHistory)
            chat.sendMessageStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onChunk(buffer.toString(), usedFallback)
                }
            }
            val finalBadge = if (usedFallback) "FREE • AUTO" else primaryBadge
            buffer.toString() to finalBadge
        }
    }

    suspend fun generateSkillDraft(idea: String): GeneratedSkillDraft {
        val prompt = """
            Create a practical mobile AI agent skill definition for BHAI AGENT based on this request:
            "$idea"
            Return strictly a JSON object with keys: name, slashTag, category (Coding|Content|System|Custom), description, systemPrompt, starterPrompt.
            Make the systemPrompt actionable and specific.
        """.trimIndent()

        val ctx = context
        val jsonText = if (ctx != null) {
            val cfg = AiConfigDataStore.getInstance(ctx).getConfig()
            val cleanKey = UniversalAiNormalizer.sanitizeApiKey(cfg.apiKey)
            if (!FirebaseSafetyHelper.isOnline(ctx)) {
                throw FriendlyAiException("ইন্টারনেট সংযোগ নেই। স্কিল তৈরি করতে অনলাইন হন।")
            }
            if (cleanKey.isNotBlank()) {
                val res = UniversalAiClient.generateWithFailover(
                    context = ctx,
                    config = cfg,
                    systemInstruction = "Return valid JSON only.",
                    userPrompt = prompt,
                    jsonMode = true,
                    maxTokens = 1024,
                )
                UniversalAiClient.stripJsonFences(res.text)
            } else if (!FirebaseSafetyHelper.isFirebaseAvailable(ctx)) {
                throw FriendlyAiException("কোনো API Key সেট করা নেই। Studio ট্যাবে গিয়ে API Key দিন।")
            } else {
                val primary = createStructuredModel("gemini-helium", ThinkingLevel.LOW, skillSchema)
                val fallback = createStructuredModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, skillSchema)
                val tertiary = createStructuredModel("gemini-4-hydrogen", ThinkingLevel.LOW, skillSchema)
                runWithFallback(primary, fallback, tertiary) { model, _ ->
                    val buffer = StringBuilder()
                    model.generateContentStream(prompt).collect { chunk ->
                        buffer.append(chunk.text.orEmpty())
                    }
                    buffer.toString()
                }
            }
        } else {
            val primary = createStructuredModel("gemini-helium", ThinkingLevel.LOW, skillSchema)
            val fallback = createStructuredModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, skillSchema)
            val tertiary = createStructuredModel("gemini-4-hydrogen", ThinkingLevel.LOW, skillSchema)
            runWithFallback(primary, fallback, tertiary) { model, _ ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
        }

        val obj = JSONObject(jsonText)
        val rawSlash = obj.optString("slashTag", "/custom").trim().lowercase()
        val slash = if (rawSlash.startsWith("/")) rawSlash else "/$rawSlash"
        return GeneratedSkillDraft(
            name = obj.optString("name", "Custom Skill").trim(),
            slashTag = slash.replace(Regex("[^a-z0-9/_-]"), ""),
            category = obj.optString("category", "Custom").trim(),
            description = obj.optString("description", "").trim(),
            systemPrompt = obj.optString("systemPrompt", "").trim(),
            starterPrompt = obj.optString("starterPrompt", "$slash Help me get started").trim(),
        )
    }

    suspend fun extractMemoriesFromConversation(messages: List<MessageEntity>): List<ExtractedMemoryDraft> {
        val transcript = messages
            .filter { !it.isError && it.content.isNotBlank() }
            .takeLast(14)
            .joinToString("\n") { "${it.role.uppercase()}: ${it.content.take(400)}" }

        if (transcript.isBlank()) return emptyList()

        val prompt = """
            Extract up to 4 genuinely durable, helpful user facts, preferences, active projects, or rules from this conversation.
            Ignore trivial greetings. Return strictly a JSON object {"memories": [{"title":"","content":"","category":"Preference|Project|Fact|Rule"}]}. Return empty array if nothing durable was shared.
            
            Conversation:
            $transcript
        """.trimIndent()

        val ctx = context
        val jsonText = if (ctx != null) {
            val cfg = AiConfigDataStore.getInstance(ctx).getConfig()
            val cleanKey = UniversalAiNormalizer.sanitizeApiKey(cfg.apiKey)
            if (!FirebaseSafetyHelper.isOnline(ctx)) {
                throw FriendlyAiException("ইন্টারনেট সংযোগ নেই। মেমোরি বের করতে অনলাইন হন।")
            }
            if (cleanKey.isNotBlank()) {
                val res = UniversalAiClient.generateWithFailover(
                    context = ctx,
                    config = cfg,
                    systemInstruction = "Return valid JSON only.",
                    userPrompt = prompt,
                    jsonMode = true,
                    maxTokens = 1024,
                )
                UniversalAiClient.stripJsonFences(res.text)
            } else if (!FirebaseSafetyHelper.isFirebaseAvailable(ctx)) {
                throw FriendlyAiException("কোনো API Key সেট করা নেই। Studio ট্যাবে গিয়ে API Key দিন।")
            } else {
                val primary = createStructuredModel("gemini-helium", ThinkingLevel.LOW, memoryExtractionSchema)
                val fallback = createStructuredModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, memoryExtractionSchema)
                val tertiary = createStructuredModel("gemini-4-hydrogen", ThinkingLevel.LOW, memoryExtractionSchema)
                runWithFallback(primary, fallback, tertiary) { model, _ ->
                    val buffer = StringBuilder()
                    model.generateContentStream(prompt).collect { chunk ->
                        buffer.append(chunk.text.orEmpty())
                    }
                    buffer.toString()
                }
            }
        } else {
            val primary = createStructuredModel("gemini-helium", ThinkingLevel.LOW, memoryExtractionSchema)
            val fallback = createStructuredModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, memoryExtractionSchema)
            val tertiary = createStructuredModel("gemini-4-hydrogen", ThinkingLevel.LOW, memoryExtractionSchema)
            runWithFallback(primary, fallback, tertiary) { model, _ ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
        }

        val obj = JSONObject(jsonText)
        val arr = obj.optJSONArray("memories") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val title = item.optString("title").trim()
                val contentText = item.optString("content").trim()
                val category = item.optString("category", "Fact").trim()
                if (title.isNotEmpty() && contentText.isNotEmpty()) {
                    add(ExtractedMemoryDraft(title, contentText, category))
                }
            }
        }
    }

    suspend fun decodeScaledBitmap(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val maxSide = max(boundsOpts.outWidth, boundsOpts.outHeight)
            var sampleSize = 1
            while (maxSide / sampleSize > MAX_IMAGE_DIMENSION * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@withContext null

            val curMax = max(decoded.width, decoded.height)
            if (curMax <= MAX_IMAGE_DIMENSION) {
                decoded
            } else {
                val scale = MAX_IMAGE_DIMENSION.toFloat() / curMax.toFloat()
                val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
                val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode attached image", e)
            null
        }
    }
}
