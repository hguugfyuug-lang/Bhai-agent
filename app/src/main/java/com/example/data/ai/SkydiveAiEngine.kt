package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "SkydiveAiEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:404|429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests",
    "deadline exceeded", "not found", "not supported",
)

data class VoiceTurnPlan(
    val heardText: String,
    val summary: String,
    val spokenReply: String,
    val steps: List<PilotStep>,
)

class SkydiveAiEngine(private val context: Context? = null) {

    private val voiceTurnSchema = Schema.obj(
        properties = mapOf(
            "heardText" to Schema.string(description = "Exact short transcript of what the user said in the audio (empty string if silent or noise only)"),
            "summary" to Schema.string(description = "Short 1-line title for the turn"),
            "spokenReply" to Schema.string(description = "Natural 1-2 sentence conversational reply matching the user's language"),
            "steps" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "type" to Schema.enumeration(
                            values = PilotActionType.entries.map { it.name },
                            description = "Executable Android action type",
                        ),
                        "title" to Schema.string(description = "Human-readable action label (3-6 words)"),
                        "target" to Schema.string(description = "App name, time like 07:00 AM, phone number, settings section, or UI button text"),
                        "value" to Schema.string(description = "Query, URL, message body, alarm label, text to type, or spoken phrase"),
                        "requiresApproval" to Schema.boolean(description = "True for sensitive actions like DRAFT_SMS, DIAL_NUMBER, or sending/deleting"),
                    ),
                ),
                description = "0 to 5 concrete Android actions if the user gave a command, or empty array for pure conversation",
            ),
        ),
    )

    private val transcriptSchema = Schema.obj(
        properties = mapOf(
            "transcript" to Schema.string(description = "Clean exact transcript of the spoken audio in its original language (English, Bangla, or Banglish). Empty if noise only."),
        ),
    )

    private val planSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Short 1-line mission title"),
            "spokenReply" to Schema.string(description = "Natural 1-2 sentence spoken response in the user's language"),
            "steps" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "type" to Schema.enumeration(
                            values = PilotActionType.entries.map { it.name },
                            description = "Executable Android action type",
                        ),
                        "title" to Schema.string(description = "Human-readable action label (3-6 words)"),
                        "target" to Schema.string(description = "App name, time like 07:00 AM, phone number, settings section, or UI button text"),
                        "value" to Schema.string(description = "Query, URL, message body, alarm label, text to type, or spoken phrase"),
                        "requiresApproval" to Schema.boolean(description = "True for sensitive actions like DRAFT_SMS, DIAL_NUMBER, or sending/deleting"),
                    ),
                ),
                description = "Ordered list of 1 to 6 real executable Android actions",
            ),
        ),
    )

    private val guideSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Clear 1-line explanation of what is on the screen"),
            "spokenGuide" to Schema.string(description = "Natural concise guidance in user's language"),
            "annotations" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "stepNumber" to Schema.integer(description = "1-based step index"),
                        "label" to Schema.string(description = "Short badge label (1-3 words)"),
                        "instruction" to Schema.string(description = "Exact instruction for what to tap or check"),
                        "x" to Schema.integer(description = "Left edge X coordinate normalized 0 to 1000"),
                        "y" to Schema.integer(description = "Top edge Y coordinate normalized 0 to 1000"),
                        "w" to Schema.integer(description = "Width normalized 40 to 1000"),
                        "h" to Schema.integer(description = "Height normalized 40 to 1000"),
                    ),
                ),
                description = "Up to 5 highlighted UI regions on the screenshot",
            ),
        ),
    )

    private fun modelWithSchema(modelName: String, level: ThinkingLevel, schema: Schema): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
        )

    private val primaryPlanModel by lazy {
        modelWithSchema("gemini-helium", ThinkingLevel.LOW, planSchema)
    }
    private val fallbackPlanModel by lazy {
        modelWithSchema("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, planSchema)
    }
    private val primaryGuideModel by lazy {
        modelWithSchema("gemini-helium", ThinkingLevel.LOW, guideSchema)
    }
    private val fallbackGuideModel by lazy {
        modelWithSchema("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, guideSchema)
    }
    private val primaryVoiceTurnModel by lazy {
        modelWithSchema("gemini-helium", ThinkingLevel.LOW, voiceTurnSchema)
    }
    private val fallbackVoiceTurnModel by lazy {
        modelWithSchema("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, voiceTurnSchema)
    }
    private val primaryTranscriptModel by lazy {
        modelWithSchema("gemini-helium", ThinkingLevel.MINIMAL, transcriptSchema)
    }
    private val fallbackTranscriptModel by lazy {
        modelWithSchema("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, transcriptSchema)
    }

    private fun isTransient(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun runJsonWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptBlock: suspend (GenerativeModel) -> String,
    ): String {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { promptBlock(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Skydive model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransient(e)) throw e
            Log.w(TAG, "Primary Skydive model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { promptBlock(fallback) }
    }

    suspend fun planActions(
        userCommand: String,
        screenSummary: String,
        hasAccessibility: Boolean,
    ): PilotPlan {
        val prompt = """
            You are BHAI AGENT Pilot (Skydive-style fast Android phone-use agent created by Developer Saidul).
            Convert the user's command into 1 to 6 real, concrete Android actions.
            Match the user's language (English, Bangla, or Banglish) for summary and spokenReply.
            
            Device state:
            - Accessibility Pilot enabled: $hasAccessibility
            - Current screen snapshot: ${screenSummary.ifBlank { "Home / BHAI AGENT app" }}
            
            Available action types:
            - OPEN_APP (target = app name like YouTube, Chrome, WhatsApp, Settings, Camera, Calculator, Maps, Termux)
            - WEB_SEARCH (value = search query)
            - OPEN_URL (value = https://...)
            - OPEN_MAPS (value = place or directions query)
            - SET_ALARM (target = time like "07:00 AM", value = alarm label)
            - SET_TIMER (target = duration like "5 min" or "30 sec", value = timer label)
            - DRAFT_SMS (target = phone number or empty, value = message text) -> ALWAYS requiresApproval = true
            - DIAL_NUMBER (target = phone number) -> ALWAYS requiresApproval = true
            - OPEN_SETTINGS (target = main | wifi | bluetooth | display | sound | battery | accessibility | apps | storage)
            - TAP_TEXT / TYPE_TEXT / SCROLL_DOWN / SCROLL_UP / PRESS_BACK / PRESS_HOME / READ_SCREEN (only use if Accessibility Pilot enabled is true)
            - SPEAK (value = short spoken response)
            
            User command: "$userCommand"
        """.trimIndent()

        val ctx = context
        val jsonText = if (ctx != null) {
            val cfg = AiConfigDataStore.getInstance(ctx).getConfig()
            val cleanKey = UniversalAiNormalizer.sanitizeApiKey(cfg.apiKey)
            if (!FirebaseSafetyHelper.isOnline(ctx)) {
                return OfflineAgentFallback.tryLocalPilotPlan(userCommand)
                    ?: throw FriendlyAiException("ইন্টারনেট সংযোগ নেই। অফলাইনে শুধু অ্যাপ খোলা, অ্যালার্ম বা সেটিংস কাজ করবে।")
            }
            if (cleanKey.isNotBlank()) {
                val res = UniversalAiClient.generateWithFailover(
                    context = ctx,
                    config = cfg,
                    systemInstruction = "Return strictly valid JSON with keys: summary, spokenReply, steps (array of {type,title,target,value,requiresApproval}).",
                    userPrompt = prompt,
                    jsonMode = true,
                    maxTokens = 1400,
                )
                UniversalAiClient.stripJsonFences(res.text)
            } else if (!FirebaseSafetyHelper.isFirebaseAvailable(ctx)) {
                return OfflineAgentFallback.tryLocalPilotPlan(userCommand)
                    ?: throw FriendlyAiException("কোনো API Key সেট করা নেই। Studio ট্যাবে গিয়ে API Key দিন।")
            } else {
                runJsonWithFallback(primaryPlanModel, fallbackPlanModel) { model ->
                    val buf = StringBuilder()
                    model.generateContentStream(prompt).collect { chunk ->
                        buf.append(chunk.text.orEmpty())
                    }
                    buf.toString()
                }
            }
        } else {
            runJsonWithFallback(primaryPlanModel, fallbackPlanModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buf.append(chunk.text.orEmpty())
                }
                buf.toString()
            }
        }

        val obj = JSONObject(jsonText)
        val arr = obj.optJSONArray("steps")
        val steps = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val rawType = item.optString("type", "SPEAK")
                    val type = PilotActionType.entries.firstOrNull { it.name == rawType } ?: PilotActionType.SPEAK
                    val autoSensitive = type == PilotActionType.DRAFT_SMS || type == PilotActionType.DIAL_NUMBER
                    add(
                        PilotStep(
                            id = i + 1,
                            type = type,
                            title = item.optString("title", type.name).trim(),
                            target = item.optString("target", "").trim(),
                            value = item.optString("value", "").trim(),
                            requiresApproval = autoSensitive || item.optBoolean("requiresApproval", false),
                        ),
                    )
                }
            }
        }

        return PilotPlan(
            summary = obj.optString("summary", userCommand.take(48)).trim(),
            spokenReply = obj.optString("spokenReply", "Executing your plan now.").trim(),
            steps = steps.ifEmpty {
                listOf(
                    PilotStep(
                        id = 1,
                        type = PilotActionType.SPEAK,
                        title = "Respond to request",
                        target = "",
                        value = obj.optString("spokenReply", "Ready for your next command.").trim(),
                    ),
                )
            },
        )
    }

    suspend fun annotateScreenshot(bitmap: Bitmap, userGoal: String): ScreenGuideResult {
        val goalText = userGoal.ifBlank { "Identify the most helpful buttons and explain where to tap." }
        val promptContent = content {
            image(bitmap)
            text(
                """
                You are BHAI AGENT Screen Guide (Skydive visual annotation mode).
                Analyze this mobile screenshot and pinpoint up to 5 key UI elements to help the user accomplish:
                "$goalText"
                Provide normalized bounding boxes (0 to 1000 scale for x, y, w, h).
                Match the user's language (English, Bangla, or Banglish) for summary, spokenGuide, and instruction.
                """.trimIndent(),
            )
        }

        val ctx = context
        val jsonText = if (ctx != null) {
            val cfg = AiConfigDataStore.getInstance(ctx).getConfig()
            val cleanKey = UniversalAiNormalizer.sanitizeApiKey(cfg.apiKey)
            if (!FirebaseSafetyHelper.isOnline(ctx)) {
                throw FriendlyAiException("ইন্টারনেট সংযোগ নেই। স্ক্রিনশট বিশ্লেষণ করতে অনলাইন হন।")
            }
            if (cleanKey.isNotBlank()) {
                val imgBytes = UniversalAiClient.bitmapToJpegBytes(bitmap, maxSide = 960, quality = 72)
                val res = UniversalAiClient.generateWithFailover(
                    context = ctx,
                    config = cfg,
                    systemInstruction = "Return strictly valid JSON with keys: summary, spokenGuide, annotations (array of {stepNumber,label,instruction,x,y,w,h}).",
                    userPrompt = "Analyze this mobile screenshot for: \"$goalText\". Normalized 0-1000 coords. Match user language.",
                    imageJpegBytes = imgBytes,
                    jsonMode = true,
                    maxTokens = 1400,
                )
                UniversalAiClient.stripJsonFences(res.text)
            } else if (!FirebaseSafetyHelper.isFirebaseAvailable(ctx)) {
                throw FriendlyAiException("কোনো API Key সেট করা নেই। Studio ট্যাবে গিয়ে API Key দিন।")
            } else {
                runJsonWithFallback(primaryGuideModel, fallbackGuideModel) { model ->
                    val buf = StringBuilder()
                    model.generateContentStream(promptContent).collect { chunk ->
                        buf.append(chunk.text.orEmpty())
                    }
                    buf.toString()
                }
            }
        } else {
            runJsonWithFallback(primaryGuideModel, fallbackGuideModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    buf.append(chunk.text.orEmpty())
                }
                buf.toString()
            }
        }

        val obj = JSONObject(jsonText)
        val arr = obj.optJSONArray("annotations")
        val annotations = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val x = item.optInt("x", 100).coerceIn(0, 950) / 1000f
                    val y = item.optInt("y", 100).coerceIn(0, 950) / 1000f
                    val w = item.optInt("w", 160).coerceIn(40, 1000) / 1000f
                    val h = item.optInt("h", 80).coerceIn(40, 1000) / 1000f
                    add(
                        ScreenAnnotation(
                            stepNumber = item.optInt("stepNumber", i + 1),
                            label = item.optString("label", "Tap").trim(),
                            instruction = item.optString("instruction", "").trim(),
                            xPercent = x,
                            yPercent = y,
                            widthPercent = w.coerceAtMost(1f - x),
                            heightPercent = h.coerceAtMost(1f - y),
                        ),
                    )
                }
            }
        }

        return ScreenGuideResult(
            summary = obj.optString("summary", "Screen analyzed").trim(),
            spokenGuide = obj.optString("spokenGuide", "Follow the highlighted markers on the screenshot.").trim(),
            annotations = annotations,
        )
    }

    /**
     * Native Gemini multimodal voice turn: directly listens to raw WAV bytes,
     * understands English/Bangla/Banglish seamlessly, replies conversationally,
     * and plans executable Android Pilot actions if the user asked for one.
     */
    suspend fun processVoiceTurnAudio(
        wavBytes: ByteArray,
        preferredLangHint: String,
        screenSummary: String,
        hasAccessibility: Boolean,
    ): VoiceTurnPlan {
        val langNote = if (preferredLangHint.isNotBlank()) "Preferred language hint: $preferredLangHint." else "Detect English, Bangla (বাংলা), or Banglish automatically."
        val promptContent = content {
            inlineData(wavBytes, "audio/wav")
            text(
                """
                You are BHAI AGENT Pilot (Skydive-style live voice phone-use agent by Developer Saidul).
                Listen to the user's audio utterance.
                $langNote
                If the audio is just background noise or silence, return heardText="" and steps=[].
                Otherwise transcribe heardText accurately, respond warmly and concisely in spokenReply (1-2 short sentences),
                and ONLY include steps if the user asked to perform an Android device action.

                Device state:
                - Accessibility Pilot enabled: $hasAccessibility
                - Current screen snapshot: ${screenSummary.ifBlank { "BHAI AGENT app" }}

                Allowed step types:
                OPEN_APP, WEB_SEARCH, OPEN_URL, OPEN_MAPS, SET_ALARM, SET_TIMER,
                DRAFT_SMS (requiresApproval=true), DIAL_NUMBER (requiresApproval=true),
                OPEN_SETTINGS, TAP_TEXT, TYPE_TEXT, SCROLL_DOWN, SCROLL_UP, PRESS_BACK, PRESS_HOME, READ_SCREEN, SPEAK
                """.trimIndent(),
            )
        }

        val ctx = context
        val jsonText = if (ctx != null) {
            val cfg = AiConfigDataStore.getInstance(ctx).getConfig()
            val cleanKey = UniversalAiNormalizer.sanitizeApiKey(cfg.apiKey)
            val resolvedProvider = UniversalAiNormalizer.detectProvider(cfg.selectedProvider, cleanKey, cfg.customBaseUrl)
            if (!FirebaseSafetyHelper.isOnline(ctx)) {
                throw FriendlyAiException("ইন্টারনেট সংযোগ নেই। ভয়েস কমান্ড প্রসেস করতে অনলাইন হন।")
            }
            if (cleanKey.isNotBlank() && resolvedProvider == AiProvider.GEMINI) {
                val res = UniversalAiClient.generateWithFailover(
                    context = ctx,
                    config = cfg,
                    systemInstruction = "Return valid JSON with heardText, summary, spokenReply, steps.",
                    userPrompt = "Transcribe and respond to this audio command. $langNote Screen: ${screenSummary.ifBlank { "BHAI AGENT app" }}. Accessibility: $hasAccessibility.",
                    audioWavBytes = wavBytes,
                    jsonMode = true,
                    maxTokens = 1400,
                )
                UniversalAiClient.stripJsonFences(res.text)
            } else if (!FirebaseSafetyHelper.isFirebaseAvailable(ctx)) {
                throw FriendlyAiException("লাইভ ভয়েস অডিও বিশ্লেষণের জন্য Gemini API Key (AIza…) অথবা Firebase প্রয়োজন।")
            } else {
                runJsonWithFallback(primaryVoiceTurnModel, fallbackVoiceTurnModel) { model ->
                    val buf = StringBuilder()
                    model.generateContentStream(promptContent).collect { chunk ->
                        buf.append(chunk.text.orEmpty())
                    }
                    buf.toString()
                }
            }
        } else {
            runJsonWithFallback(primaryVoiceTurnModel, fallbackVoiceTurnModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    buf.append(chunk.text.orEmpty())
                }
                buf.toString()
            }
        }

        val obj = JSONObject(jsonText)
        val heard = obj.optString("heardText", "").trim()
        val arr = obj.optJSONArray("steps")
        val steps = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val rawType = item.optString("type", "SPEAK")
                    val type = PilotActionType.entries.firstOrNull { it.name == rawType } ?: PilotActionType.SPEAK
                    val autoSensitive = type == PilotActionType.DRAFT_SMS || type == PilotActionType.DIAL_NUMBER
                    add(
                        PilotStep(
                            id = i + 1,
                            type = type,
                            title = item.optString("title", type.name).trim(),
                            target = item.optString("target", "").trim(),
                            value = item.optString("value", "").trim(),
                            requiresApproval = autoSensitive || item.optBoolean("requiresApproval", false),
                        ),
                    )
                }
            }
        }
        return VoiceTurnPlan(
            heardText = heard,
            summary = obj.optString("summary", heard.take(44)).trim(),
            spokenReply = obj.optString("spokenReply", "").trim(),
            steps = steps,
        )
    }

    /**
     * Fast low-latency audio transcription for the Chat tab (uses gemini-3.5-flash-lite).
     */
    suspend fun transcribeAudioOnly(wavBytes: ByteArray, preferredLangHint: String): String {
        val langNote = if (preferredLangHint.isNotBlank()) "Language hint: $preferredLangHint." else "Detect English, Bangla, or Banglish."
        val promptContent = content {
            inlineData(wavBytes, "audio/wav")
            text("Transcribe the exact spoken words from this audio. $langNote Return empty string if silent/noise only.")
        }
        val ctx = context
        val jsonText = if (ctx != null) {
            val cfg = AiConfigDataStore.getInstance(ctx).getConfig()
            val cleanKey = UniversalAiNormalizer.sanitizeApiKey(cfg.apiKey)
            val resolvedProvider = UniversalAiNormalizer.detectProvider(cfg.selectedProvider, cleanKey, cfg.customBaseUrl)
            if (!FirebaseSafetyHelper.isOnline(ctx)) {
                throw FriendlyAiException("ইন্টারনেট সংযোগ নেই।")
            }
            if (cleanKey.isNotBlank() && resolvedProvider == AiProvider.GEMINI) {
                val res = UniversalAiClient.generateWithFailover(
                    context = ctx,
                    config = cfg,
                    systemInstruction = "Return valid JSON {\"transcript\": \"...\"}.",
                    userPrompt = "Transcribe the exact spoken words from this audio. $langNote Return empty string if silent/noise only.",
                    audioWavBytes = wavBytes,
                    jsonMode = true,
                    maxTokens = 512,
                )
                UniversalAiClient.stripJsonFences(res.text)
            } else if (!FirebaseSafetyHelper.isFirebaseAvailable(ctx)) {
                throw FriendlyAiException("ভয়েস ট্রান্সক্রিপশনের জন্য Gemini API Key (AIza…) অথবা Firebase প্রয়োজন।")
            } else {
                runJsonWithFallback(primaryTranscriptModel, fallbackTranscriptModel) { model ->
                    val buf = StringBuilder()
                    model.generateContentStream(promptContent).collect { chunk ->
                        buf.append(chunk.text.orEmpty())
                    }
                    buf.toString()
                }
            }
        } else {
            runJsonWithFallback(primaryTranscriptModel, fallbackTranscriptModel) { model ->
                val buf = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    buf.append(chunk.text.orEmpty())
                }
                buf.toString()
            }
        }
        return JSONObject(jsonText).optString("transcript", "").trim()
    }
}
