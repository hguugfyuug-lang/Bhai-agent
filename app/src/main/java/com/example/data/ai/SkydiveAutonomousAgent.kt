package com.example.data.ai

import android.content.Context
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.UnknownException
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
import java.io.IOException

private const val TAG = "SkydiveAutonomous"
private const val PRIMARY_TIMEOUT_MS = 22_000L
private const val FALLBACK_TIMEOUT_MS = 32_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:404|429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests",
    "deadline exceeded", "not found", "not supported",
)

enum class AutonomousActionType {
    OPEN_APP,
    CLICK_NODE,
    TAP_COORDS,
    TYPE_TEXT,
    SCROLL_DOWN,
    SCROLL_UP,
    PRESS_BACK,
    PRESS_HOME,
    PRESS_ENTER,
    PLAY_STORE_SEARCH,
    WEB_SEARCH,
    OPEN_URL,
    OPEN_MAPS,
    SET_ALARM,
    SET_TIMER,
    OPEN_SETTINGS,
    DRAFT_SMS,
    DIAL_NUMBER,
    WAIT,
    ASK_USER,
    DONE,
}

data class NextAutonomousAction(
    val action: AutonomousActionType,
    val statusLabel: String,
    val spokenNote: String,
    val thought: String = "",
    val nodeId: Int = -1,
    val target: String = "",
    val value: String = "",
    val xPercent: Float = 0.5f,
    val yPercent: Float = 0.5f,
    val pressEnter: Boolean = false,
    val requiresApproval: Boolean = false,
    val memoryNote: String = "",
    val planStepNumber: Int = 1,
)

/**
 * Skydive-style closed-loop autonomous mobile agent brain.
 * Supports any user-configured AI provider via UniversalAiClient, with built-in
 * Firebase AI Logic fallback and graceful offline/no-key messages.
 */
class SkydiveAutonomousAgent(private val context: Context? = null) {

    private val nextActionSchema = Schema.obj(
        properties = mapOf(
            "action" to Schema.enumeration(
                values = AutonomousActionType.entries.map { it.name },
                description = "Single next action to move closer to completing the user's goal",
            ),
            "statusLabel" to Schema.string(description = "Ultra-short status (2-5 words), e.g., Tapping Install"),
            "thought" to Schema.string(description = "1 short sentence explaining what you see on the live screen right now and why you chose this next step."),
            "spokenNote" to Schema.string(description = "Brief natural update ONLY when DONE, ASK_USER, or safety pause; otherwise empty string"),
            "nodeId" to Schema.integer(description = "Exact numeric id from the screen element list for CLICK_NODE/TYPE_TEXT, or -1 if unused"),
            "target" to Schema.string(description = "App name, button text, settings section, alarm time, or phone number"),
            "value" to Schema.string(description = "Text to type, search query, URL, SMS body, or alarm label"),
            "xPercent" to Schema.double(description = "Screen X 0.0-1.0 for TAP_COORDS fallback"),
            "yPercent" to Schema.double(description = "Screen Y 0.0-1.0 for TAP_COORDS fallback"),
            "pressEnter" to Schema.boolean(description = "For TYPE_TEXT, true to submit/search immediately after typing"),
            "requiresApproval" to Schema.boolean(description = "True ONLY for the final irreversible action: tapping Send to send a message, placing a phone call, deleting files, buying/paying, or agreeing to create an account. NEVER true for opening apps, navigating, searching, reading, typing a draft, or downloading free apps!"),
            "memoryNote" to Schema.string(description = "Updated short working memory of facts found so far (e.g., person name, incoming message text, planned reply, app download %, account step reached). Keep under 200 chars."),
            "planStepNumber" to Schema.integer(description = "1-based index of the active step in the MISSION PLAN list that this action is executing."),
        ),
    )

    private val missionPlanSchema = Schema.obj(
        properties = mapOf(
            "steps" to Schema.array(
                items = Schema.string(description = "Short clear milestone step (3-7 words), matching user language"),
                description = "Ordered 3 to 7 step-by-step roadmap to accomplish the user goal on Android",
            ),
        ),
    )

    private val voiceGoalSchema = Schema.obj(
        properties = mapOf(
            "goal" to Schema.string(description = "Exact spoken user command/goal in English, Bangla, or Banglish. Empty if silence/noise only."),
        ),
    )

    private fun buildModel(modelName: String, level: ThinkingLevel, schema: Schema): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
        )

    private val primaryStepModel by lazy {
        buildModel("gemini-helium", ThinkingLevel.LOW, nextActionSchema)
    }
    private val fallbackStepModel by lazy {
        buildModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, nextActionSchema)
    }
    private val primaryVoiceModel by lazy {
        buildModel("gemini-helium", ThinkingLevel.MINIMAL, voiceGoalSchema)
    }
    private val fallbackVoiceModel by lazy {
        buildModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, voiceGoalSchema)
    }
    private val primaryPlanModel by lazy {
        buildModel("gemini-helium", ThinkingLevel.MINIMAL, missionPlanSchema)
    }
    private val fallbackPlanModel by lazy {
        buildModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, missionPlanSchema)
    }

    private fun isNonTransientMessage(raw: String): Boolean {
        val msg = raw.lowercase()
        return "app check" in msg ||
            "attestation" in msg ||
            "api key" in msg ||
            NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)
    }

    private fun isTransient(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException || e is IOException) {
            return true
        }
        if (e is UnknownException) {
            val combined = "${e.message.orEmpty()} ${e.cause?.message.orEmpty()}"
            return !isNonTransientMessage(combined)
        }
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if (isNonTransientMessage(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun executeModelText(
        model: GenerativeModel,
        promptContent: Content,
    ): String {
        val buf = StringBuilder()
        try {
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buf.append(delta)
                }
            }
            val streamed = buf.toString()
            if (streamed.isNotBlank()) return streamed
            Log.w(TAG, "Stream returned empty text; retrying with unary generateContent")
        } catch (e: UnknownException) {
            val partial = buf.toString().trim()
            if (partial.startsWith("{") && partial.endsWith("}")) {
                try {
                    JSONObject(partial)
                    Log.w(TAG, "Stream interrupted after complete JSON payload; using collected text", e)
                    return partial
                } catch (_: Exception) {
                }
            }
            if (!isTransient(e)) throw e
            Log.w(TAG, "Stream threw UnknownException (cause=${e.cause?.javaClass?.simpleName}: ${e.cause?.message}); retrying unary", e)
        }
        return model.generateContent(promptContent).text.orEmpty()
    }

    private suspend fun runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptContent: Content,
    ): String = withContext(Dispatchers.IO) {
        try {
            return@withContext withTimeout(PRIMARY_TIMEOUT_MS) {
                executeModelText(primary, promptContent)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary autonomous model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransient(e)) throw e
            Log.w(TAG, "Primary autonomous model failed (cause=${e.cause?.javaClass?.simpleName}: ${e.cause?.message}); falling back", e)
        }
        withTimeout(FALLBACK_TIMEOUT_MS) {
            executeModelText(fallback, promptContent)
        }
    }

    suspend fun transcribeVoiceGoal(wavBytes: ByteArray): String {
        val ctx = context
        if (ctx != null) {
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
                    systemInstruction = "Return strictly JSON {\"goal\":\"...\"}.",
                    userPrompt = "Transcribe the exact spoken Android task command (English, Bangla, or Banglish). Empty if silence/noise.",
                    audioWavBytes = wavBytes,
                    jsonMode = true,
                    maxTokens = 512,
                )
                val cleanJson = UniversalAiClient.stripJsonFences(res.text)
                return if (cleanJson.isBlank()) "" else JSONObject(cleanJson).optString("goal", "").trim()
            }
            if (!FirebaseSafetyHelper.isFirebaseAvailable(ctx)) {
                throw FriendlyAiException("ভয়েস কমান্ডের জন্য Studio ট্যাবে Gemini API Key (AIza…) দিন।")
            }
        }
        val prompt = content {
            inlineData(wavBytes, "audio/wav")
            text(
                """
                Transcribe the exact spoken Android task command from this audio.
                Support English, Bangla (বাংলা), and Banglish cleanly.
                Return empty string if the audio is silence or background noise only.
                """.trimIndent(),
            )
        }
        val json = runWithFallback(primaryVoiceModel, fallbackVoiceModel, prompt)
        if (json.isBlank()) return ""
        return JSONObject(json).optString("goal", "").trim()
    }

    suspend fun planGoalSteps(goal: String): List<String> {
        val promptText = """
            Break this Android phone task into 3 to 7 crisp, ordered step-by-step milestones (like Skydive's live checklist).
            Match the user's language (English, Bangla, or Banglish). Keep each step 3 to 7 words max.
            If the task sends a message, calls, deletes, or pays, make the final step clearly say pause/confirm before sending.
            Return strictly JSON {"steps":["..."]}.

            User goal: "$goal"
        """.trimIndent()
        return try {
            val ctx = context
            val json = if (ctx != null) {
                val cfg = AiConfigDataStore.getInstance(ctx).getConfig()
                val cleanKey = UniversalAiNormalizer.sanitizeApiKey(cfg.apiKey)
                if (!FirebaseSafetyHelper.isOnline(ctx)) return emptyList()
                if (cleanKey.isNotBlank()) {
                    val res = UniversalAiClient.generateWithFailover(
                        context = ctx,
                        config = cfg,
                        systemInstruction = "Return valid JSON only.",
                        userPrompt = promptText,
                        jsonMode = true,
                        maxTokens = 700,
                    )
                    UniversalAiClient.stripJsonFences(res.text)
                } else if (!FirebaseSafetyHelper.isFirebaseAvailable(ctx)) {
                    return emptyList()
                } else {
                    runWithFallback(primaryPlanModel, fallbackPlanModel, content { text(promptText) })
                }
            } else {
                runWithFallback(primaryPlanModel, fallbackPlanModel, content { text(promptText) })
            }
            if (json.isBlank()) return emptyList()
            val arr = JSONObject(json).optJSONArray("steps") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "").trim()
                    if (s.isNotEmpty()) add(s.take(64))
                }
            }.take(7)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Mission plan generation failed; continuing without pre-plan", e)
            emptyList()
        }
    }

    suspend fun decideNextStep(
        goal: String,
        stepNumber: Int,
        maxSteps: Int,
        history: List<String>,
        activePackage: String,
        screenElementsText: String,
        screenJpegBytes: ByteArray? = null,
        scratchpad: String = "",
        recoveryHint: String = "",
        missionPlan: List<String> = emptyList(),
    ): NextAutonomousAction {
        val historyBlock = if (history.isEmpty()) "None yet."
        else history.takeLast(12).joinToString("\n") { "- $it" }

        val planBlock = if (missionPlan.isEmpty()) {
            "None."
        } else {
            missionPlan.mapIndexed { idx, title -> "${idx + 1}. $title" }.joinToString("\n")
        }

        val scratchBlock = if (scratchpad.isBlank()) "Empty." else scratchpad
        val recoveryBlock = if (recoveryHint.isBlank()) {
            ""
        } else {
            """
            
            ⚠️ SELF-HEALING RECOVERY MODE ACTIVE:
            $recoveryHint
            You MUST pick a genuinely DIFFERENT strategy right now:
            - Check if a popup, ad, cookie banner, login/update prompt, or permission dialog is blocking the screen — dismiss it ("Not now", "Close", "Skip", "Cancel", "Later", "✕", or PRESS_BACK).
            - If CLICK_NODE didn't change the screen, switch to TAP_COORDS at the element's exact (x%,y%) center.
            - If the button or contact isn't visible, try SCROLL_DOWN, SCROLL_UP, or tap the Search icon/bar.
            - If an app isn't installed, hangs, or lacks the button you need, try an alternate route (e.g., open Messenger directly instead of Facebook, try Lite app, or open web version in Chrome via OPEN_URL like https://m.facebook.com or WEB_SEARCH).
            - If you're on the wrong screen or dead end, PRESS_BACK or PRESS_HOME and take a fresh route.
            """.trimIndent()
        }

        val visionHint = if (screenJpegBytes != null && screenJpegBytes.isNotEmpty()) {
            "A LIVE SCREENSHOT IMAGE of the user's current Android screen is attached above. Look carefully at the ACTUAL image first — check icons, buttons, progress bars, popups, text fields, and whether your previous step succeeded — then cross-reference with the numbered element list below!"
        } else {
            "No screenshot image is available for this screen (e.g., protected/secure screen or older Android). Rely carefully on the live element list below."
        }

        val prompt = """
            You are BHAI AGENT Pilot — an autonomous Android phone-use agent inspired by Skydive, built by Developer Saidul.
            You operate in a strict OBSERVE -> THINK -> ACT -> RE-OBSERVE loop: execute ONE step, inspect the brand-new screen on the next turn, think carefully about what is actually visible, and proceed step by step until the goal is completed.$recoveryBlock

            $visionHint

            USER GOAL: "$goal"
            STEP: $stepNumber of $maxSteps
            CURRENT FOREGROUND APP PACKAGE: $activePackage
            WORKING MEMORY (facts discovered in earlier steps): $scratchBlock

            MISSION PLAN (set planStepNumber to the 1-based milestone you are actively working on):
            $planBlock

            PREVIOUS ACTIONS TAKEN:
            $historyBlock

            LIVE VISIBLE SCREEN ELEMENTS (id | type | flags | label | (x%,y%)):
            $screenElementsText

            MULTI-STEP EXECUTION RULES:
            1. ALWAYS fill "thought" with 1 short, clear sentence describing what you SEE on the current screen (e.g., "I see Play Store search results with Telegram and an Install button.") and why you picked this exact next step.
            2. Choose EXACTLY ONE next action that moves toward the user's goal.
            3. Prefer CLICK_NODE or TYPE_TEXT using the exact numeric nodeId from the list above. Use TAP_COORDS (xPercent, yPercent from 0.0 to 1.0 using what you see in the screenshot!) if an icon/button has no nodeId or a previous CLICK_NODE had no effect.
            4. APP SEARCH & DOWNLOAD / INSTALL (Play Store):
               - Use PLAY_STORE_SEARCH with value="<app name>" to jump straight into Google Play Store search results (or OPEN_APP "Play Store" -> search).
               - Inspect the live screenshot carefully: skip "Sponsored" ads unless asked, match the exact app name/developer, and tap the app card or its "Install" button.
               - While downloading/installing ("Pending", percentage "%", "Installing...", "Cancel" visible on screen), return action=WAIT and write the current progress in memoryNote so on the next turn you look at the screen again until "Open" or "Uninstall" appears!
               - Once installed (button says "Open" / "Installed"), return action=DONE (or tap "Open" first if the user asked to open it after downloading).
            5. NEW ACCOUNT CREATION / SIGN-UP & MULTI-SCREEN SETUP (e.g., new Facebook ID):
               - Walk patiently screen by screen: OPEN_APP "Facebook" -> tap "Create new account" / "Get started" -> Name -> Birthday -> Gender -> Phone/Email -> Password -> Terms -> OTP/Verification -> Profile setup.
               - Fill ONLY details the user actually provided! NEVER invent or guess a password, real phone number, email address, birthday, or verification code.
               - Whenever the screen asks for missing personal info, a SECRET PASSWORD, an OTP/confirmation code, a CAPTCHA, or profile photo selection, return action=ASK_USER with a clear, friendly spokenNote telling the user what to enter on this screen and then tap Resume (in the user's language: English, Bangla, or Banglish)! The agent will stay right on this screen, wait for the user, and resume automatically from the next screen!
               - Before tapping the final account-creation agreement ("I agree" / "Sign up" / "Create account"), set requiresApproval=true so the user confirms.
               - After OTP/account creation, continue helping through setup screens (Skip/Next/Continue) if requested until the home screen/profile is ready.
            6. CROSS-APP MESSAGING (e.g., "Open Facebook, go to Messages, reply to Rahim"):
               - OPEN_APP "Facebook" -> tap Messenger/Messages icon -> find or search "Rahim" -> read incoming messages & save in memoryNote -> tap input box -> TYPE_TEXT reply (pressEnter=false).
               - Set requiresApproval=true ONLY on the final Send tap (not for opening apps, navigating, searching, reading, or drafting!).
               - If the user didn't give exact reply words, compose a polite short reply matching the incoming message language.
            7. If a previous action failed or didn't change the screen, troubleshoot and try an alternate route (dismiss popups, TAP_COORDS using the screenshot position, SCROLL_DOWN/UP, PRESS_BACK, Search, or alternate app/URL).
            8. Always preserve key facts in memoryNote (progress %, contact name, incoming msg, draft text, sign-up step reached).
            9. Once the goal is visibly finished on screen, return action=DONE with a friendly 1-sentence spokenNote in the user's language.
            10. Keep user-facing spokenNote short, warm, and in the user's language (English, Bangla, or Banglish).
        """.trimIndent()

        val ctx = context
        val json = if (ctx != null) {
            val cfg = AiConfigDataStore.getInstance(ctx).getConfig()
            val cleanKey = UniversalAiNormalizer.sanitizeApiKey(cfg.apiKey)
            if (!FirebaseSafetyHelper.isOnline(ctx)) {
                throw FriendlyAiException("ইন্টারনেট সংযোগ নেই। অনলাইনে এসে আবার চেষ্টা করুন।")
            }
            if (cleanKey.isNotBlank()) {
                val res = UniversalAiClient.generateWithFailover(
                    context = ctx,
                    config = cfg,
                    systemInstruction = "Return strictly valid JSON with keys: action, statusLabel, thought, spokenNote, nodeId, target, value, xPercent, yPercent, pressEnter, requiresApproval, memoryNote, planStepNumber.",
                    userPrompt = prompt,
                    imageJpegBytes = screenJpegBytes,
                    jsonMode = true,
                    maxTokens = 1024,
                )
                UniversalAiClient.stripJsonFences(res.text)
            } else if (!FirebaseSafetyHelper.isFirebaseAvailable(ctx)) {
                throw FriendlyAiException("কোনো API Key সেট করা নেই। Studio ট্যাবে গিয়ে API Key দিন।")
            } else {
                val promptContent = content {
                    if (screenJpegBytes != null && screenJpegBytes.isNotEmpty()) {
                        inlineData(screenJpegBytes, "image/jpeg")
                    }
                    text(prompt)
                }
                runWithFallback(primaryStepModel, fallbackStepModel, promptContent)
            }
        } else {
            val promptContent = content {
                if (screenJpegBytes != null && screenJpegBytes.isNotEmpty()) {
                    inlineData(screenJpegBytes, "image/jpeg")
                }
                text(prompt)
            }
            runWithFallback(primaryStepModel, fallbackStepModel, promptContent)
        }
        if (json.isBlank()) {
            throw FriendlyAiException("AI সার্ভার থেকে কোনো উত্তর পাওয়া যায়নি। আবার চেষ্টা করুন।")
        }

        val obj = JSONObject(json)
        val rawAction = obj.optString("action", "WAIT")
        val type = AutonomousActionType.entries.firstOrNull { it.name == rawAction } ?: AutonomousActionType.WAIT
        val autoSensitive = type == AutonomousActionType.DRAFT_SMS || type == AutonomousActionType.DIAL_NUMBER

        return NextAutonomousAction(
            action = type,
            statusLabel = obj.optString("statusLabel", type.name).trim(),
            spokenNote = obj.optString("spokenNote", "").trim(),
            thought = obj.optString("thought", "").trim(),
            nodeId = obj.optInt("nodeId", -1),
            target = obj.optString("target", "").trim(),
            value = obj.optString("value", "").trim(),
            xPercent = obj.optDouble("xPercent", 0.5).toFloat().coerceIn(0.03f, 0.97f),
            yPercent = obj.optDouble("yPercent", 0.5).toFloat().coerceIn(0.03f, 0.97f),
            pressEnter = obj.optBoolean("pressEnter", false),
            requiresApproval = autoSensitive || obj.optBoolean("requiresApproval", false),
            memoryNote = obj.optString("memoryNote", "").trim().take(240),
            planStepNumber = obj.optInt("planStepNumber", 1).coerceAtLeast(1),
        )
    }
}
