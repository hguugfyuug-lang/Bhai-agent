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
private const val PRIMARY_TIMEOUT_MS = 14_000L
private const val FALLBACK_TIMEOUT_MS = 18_000L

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
    LONG_PRESS,
    DRAG_DROP,
    TYPE_TEXT,
    COPY_FOCUSED_TEXT,
    PASTE_CLIPBOARD,
    SCROLL_DOWN,
    SCROLL_UP,
    SWIPE_LEFT,
    SWIPE_RIGHT,
    PRESS_BACK,
    PRESS_HOME,
    OPEN_RECENTS,
    OPEN_NOTIFICATIONS,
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

data class LiveGuideAnnotation(
    val stepNumber: Int,
    val label: String,
    val instruction: String,
    val xPercent: Float,
    val yPercent: Float,
)

data class LiveGuideResponse(
    val summary: String,
    val annotations: List<LiveGuideAnnotation>,
)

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
    val endXPercent: Float = 0.5f,
    val endYPercent: Float = 0.5f,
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
            "xPercent" to Schema.double(description = "Screen X 0.0-1.0 for TAP_COORDS/LONG_PRESS/DRAG_DROP start"),
            "yPercent" to Schema.double(description = "Screen Y 0.0-1.0 for TAP_COORDS/LONG_PRESS/DRAG_DROP start"),
            "endXPercent" to Schema.double(description = "Screen end X 0.0-1.0 for DRAG_DROP destination"),
            "endYPercent" to Schema.double(description = "Screen end Y 0.0-1.0 for DRAG_DROP destination"),
            "pressEnter" to Schema.boolean(description = "For TYPE_TEXT, true to submit/search immediately after typing"),
            "requiresApproval" to Schema.boolean(description = "True ONLY for the final irreversible action: tapping Send to send a message, placing a phone call, deleting files, buying/paying, or agreeing to create an account. NEVER true for opening apps, navigating, searching, reading, typing a draft, or downloading free apps!"),
            "memoryNote" to Schema.string(description = "Updated short working memory of facts found so far (e.g., person name, incoming message text, planned reply, app download %, account step reached). Keep under 200 chars."),
            "planStepNumber" to Schema.integer(description = "1-based index of the active step in the MISSION PLAN list that this action is executing."),
        ),
    )

    private val liveGuideSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Short 1-line explanation of where the user needs to tap, in the user's language."),
            "annotations" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "stepNumber" to Schema.integer(description = "1-based order"),
                        "label" to Schema.string(description = "Short button/element label (2-4 words)"),
                        "instruction" to Schema.string(description = "Crisp hint explaining what to do here"),
                        "xPercent" to Schema.double(description = "Center X 0.05..0.95 of the target element on screen"),
                        "yPercent" to Schema.double(description = "Center Y 0.05..0.95 of the target element on screen"),
                    ),
                ),
                description = "1 to 5 visual highlight callouts pointing directly at elements on the current screen.",
            ),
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
        buildModel("gemini-helium", ThinkingLevel.MINIMAL, nextActionSchema)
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
    private val primaryGuideModel by lazy {
        buildModel("gemini-helium", ThinkingLevel.MINIMAL, liveGuideSchema)
    }
    private val fallbackGuideModel by lazy {
        buildModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, liveGuideSchema)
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
        installedApps: List<String> = emptyList(),
        directAutoSend: Boolean = true,
        liveSteeringNote: String = "",
        customInstructions: String = "",
        learnedAppHints: String = "",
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
            "A LIVE SCREENSHOT IMAGE of the user's current Android screen is attached above WITH A SUBTLE 10% COORDINATE GRID (10..90 tick marks along top=X% and left=Y%). Look carefully at the ACTUAL image first — check icons, buttons, progress bars, popups, text fields, and read exact (xPercent, yPercent) straight off the grid lines (e.g., line 40 = 0.40, halfway between 80 and 90 = 0.85) — then cross-reference with the numbered element list below!"
        } else {
            "No screenshot image is available for this screen (e.g., protected/secure screen or older Android). Rely carefully on the live element list below."
        }

        val installedBlock = if (installedApps.isEmpty()) "Unknown." else installedApps.take(40).joinToString(", ")
        val sendApprovalRule = if (directAutoSend) {
            "DIRECT AUTO-SEND IS ON: Do NOT set requiresApproval=true for sending messages, replying, tapping Send, or normal app navigation! Execute immediately. ONLY use ASK_USER when the screen asks for a SECRET PASSWORD, OTP verification code, CAPTCHA, or payment PIN that only the user knows."
        } else {
            "Set requiresApproval=true ONLY on the final Send tap / irreversible action (not for opening apps, navigating, searching, reading, or drafting!)."
        }

        val steeringBlock = if (liveSteeringNote.isBlank()) "" else {
            "\n⚡ LIVE MID-TASK STEERING FROM USER (HIGHEST PRIORITY — OBEY IMMEDIATELY):\n\"$liveSteeringNote\"\n"
        }
        val customRulesBlock = if (customInstructions.isBlank()) "" else {
            "\nUSER CUSTOM AGENT RULES:\n$customInstructions\n"
        }
        val learnedMemoryBlock = if (learnedAppHints.isBlank()) "" else {
            "\n🧠 SMART APP MEMORY (VERIFIED FROM PAST SUCCESSFUL RUNS — FOLLOW WHEN SCREEN MATCHES):\n$learnedAppHints\n"
        }

        val prompt = """
            You are BHAI AGENT v4.0 Phantom — an ultra-fast, Skydive-class autonomous Android phone-use agent built by Developer Saidul.
            Operate in a tight OBSERVE -> THINK -> ACT -> RE-OBSERVE loop: carefully identify EVERY visible app element, button, icon, text field, and coordinate FIRST so you make ZERO wrong taps, then execute ONE crisp step.$recoveryBlock$steeringBlock$customRulesBlock$learnedMemoryBlock

            $visionHint

            USER GOAL: "$goal"
            STEP: $stepNumber of $maxSteps
            CURRENT FOREGROUND APP PACKAGE: $activePackage
            CONNECTED PHONE APPS: $installedBlock
            WORKING MEMORY: $scratchBlock

            MISSION PLAN (set planStepNumber to active 1-based milestone):
            $planBlock

            PREVIOUS ACTIONS TAKEN:
            $historyBlock

            LIVE VISIBLE SCREEN MAP (id [ZONE] | type #viewId | flags | label | (x%,y%)):
            Zones: [TOP] = top bar/header/search/chat icon, [MID] = main content/list/feed, [BOT] = bottom tabs/composer/send.
            $screenElementsText

            v4.0 EXECUTION RULES:
            1. Fill "thought" with 1 ultra-short sentence noting what is actually on screen (and whether it matches the goal) and why this action is accurate.
            2. Choose EXACTLY ONE next action that directly advances the goal.
            3. Prefer CLICK_NODE or TYPE_TEXT using exact numeric nodeId from the screen map. Match [TOP]/[MID]/[BOT] zone, #viewId (e.g., #send_button, #composer, #search_bar), className, and flags (focused, selected, checked, PWD) together with the attached screenshot so you NEVER tap the wrong button. Use TAP_COORDS (0.0..1.0) only if no matching nodeId exists or a prior CLICK_NODE failed.
            4. Never type passwords or OTPs when a field has flag PWD — use ASK_USER immediately so the user enters it safely.
            5. FACEBOOK & FACEBOOK LITE ANTI-DRIFT:
               - If the goal mentions "Facebook Lite" / "FB Lite" OR com.facebook.lite is already open (or Messenger is NOT installed), STAY inside Facebook Lite (com.facebook.lite)! Do NOT switch away to another app.
               - Facebook Lite renders tiny icons on a custom canvas where text labels are often missing or wrong — look FIRST at the attached sharp SCREENSHOT pixels and use TAP_COORDS at the exact visual icon center!
               - Inside Facebook Lite Home feed: IGNORE everything in [MID] (posts, photos, videos, stories, Like/Comment/Share buttons). Look ONLY at the [TOP] bar: tap the **Messages / Chat Bubble icon** (usually in the top tab row around y=10%-15%, 3rd tab from left OR top-right speech-bubble icon — verify visually in the screenshot!).
               - Once in the Facebook Lite Messages list: tap the **Search box / Magnifying glass** near the top (NOT the main Home feed search unless opening the person's profile and tapping "Message"). Type the exact contact name, tap the matching person's row, VERIFY the [TOP] header shows their exact name, then tap the [BOT] "Write a message" box, type the message/poem, and tap the [BOT] Send arrow!
               - If using full Facebook (not Lite) and Messenger IS in CONNECTED PHONE APPS, prefer OPEN_APP("Messenger") directly to skip the news feed.
            6. UNIVERSAL NEW / UNKNOWN APPS: If the current app is unfamiliar, custom-rendered (Flutter, React Native, WebView, game), or shows a sparse screen map:
               - First orient visually from the SCREENSHOT: locate [TOP] navigation icons (back, search, inbox, menu), [BOT] tabs/composers/send buttons, and ignore ads/banners/feed noise in [MID].
               - Dismiss onboarding popups, cookie banners, update prompts, or "Skip/Not now" dialogs before continuing.
               - If node labels are missing or vague, trust the screenshot pixels and use TAP_COORDS at the exact icon center.
               - After every tap, verify the new screen actually matches your intent; if it opened the wrong place, PRESS_BACK immediately and try the next clearest control or Search.
            7. WRONG-SCREEN SELF-CORRECTION: If you accidentally opened someone's post, comment sheet, Reel, Story, photo viewer, ad, or the wrong person's profile/chat, IMMEDIATELY return PRESS_BACK — NEVER tap deeper or type into a comment box!
            8. EXACT CONTACT VERIFICATION: Before typing a message or poem in Messenger/WhatsApp/Instagram/SMS/any chat app, use the Search bar to find the exact person name from the goal, tap the matching contact row, and VERIFY the [TOP] chat header shows that person's name BEFORE typing/sending.
            9. APP DISCOVERY & LAUNCHING: You are connected to all apps in CONNECTED PHONE APPS. Use OPEN_APP with the exact app label (or PLAY_STORE_SEARCH to install missing apps). Wait while Play Store downloads/installs.
            10. SCREEN READING & WRITING: Read visible chats/forms carefully into memoryNote before typing. For TYPE_TEXT, pass the exact text to write and pressEnter=true if it is a search box or chat send-on-enter field.
            11. ACCOUNT SETUP / MULTI-SCREEN FORMS: Fill ONLY details given by the user. Never invent passwords, OTPs, emails, or phone numbers — return ASK_USER so the user can enter secrets and tap Resume.
            12. MESSAGING & AUTO-SEND: $sendApprovalRule
            13. If no reply text was specified, write a short natural message matching the incoming language (Bangla/Banglish/English).
            14. If stuck or previous tap didn't change the screen, recover immediately (dismiss popup, TAP_COORDS, SCROLL_DOWN/UP, PRESS_BACK, or alternate app/URL).
            15. Return action=DONE as soon as the goal is visibly complete. Keep spokenNote very short and natural in the user's language.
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
                    systemInstruction = "Return strictly valid JSON with keys: action, statusLabel, thought, spokenNote, nodeId, target, value, xPercent, yPercent, endXPercent, endYPercent, pressEnter, requiresApproval, memoryNote, planStepNumber.",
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
            endXPercent = obj.optDouble("endXPercent", 0.5).toFloat().coerceIn(0.03f, 0.97f),
            endYPercent = obj.optDouble("endYPercent", 0.5).toFloat().coerceIn(0.03f, 0.97f),
            pressEnter = obj.optBoolean("pressEnter", false),
            requiresApproval = autoSensitive || obj.optBoolean("requiresApproval", false),
            memoryNote = obj.optString("memoryNote", "").trim().take(240),
            planStepNumber = obj.optInt("planStepNumber", 1).coerceAtLeast(1),
        )
    }

    /**
     * Skydive Live Guide Mode:
     * Analyzes the active live Android screen and returns glowing pointer/circle callouts
     * to draw directly over ANY open app (teaching mode before acting).
     */
    suspend fun generateLiveScreenGuide(
        goal: String,
        activePackage: String,
        screenElementsText: String,
        screenJpegBytes: ByteArray? = null,
    ): LiveGuideResponse {
        val prompt = """
            You are Skydive-style Live Guide Mode inside BHAI AGENT v4.0.
            Do NOT act — instead point the user directly to where to tap or look on the CURRENT screen to accomplish their goal.
            Return strictly JSON {"summary":"...","annotations":[{"stepNumber":1,"label":"...","instruction":"...","xPercent":0.5,"yPercent":0.5}]}.
            Provide 1 to 5 crisp annotations matching the exact (x%,y%) coordinates from the screen map or screenshot.
            Match the user's language (English, Bangla, or Banglish).

            USER QUESTION / GOAL: "$goal"
            FOREGROUND APP: $activePackage
            LIVE SCREEN MAP:
            $screenElementsText
        """.trimIndent()

        val ctx = context
        val json = if (ctx != null) {
            val cfg = AiConfigDataStore.getInstance(ctx).getConfig()
            val cleanKey = UniversalAiNormalizer.sanitizeApiKey(cfg.apiKey)
            if (!FirebaseSafetyHelper.isOnline(ctx)) {
                throw FriendlyAiException("ইন্টারনেট সংযোগ নেই।")
            }
            if (cleanKey.isNotBlank()) {
                val res = UniversalAiClient.generateWithFailover(
                    context = ctx,
                    config = cfg,
                    systemInstruction = "Return valid JSON only.",
                    userPrompt = prompt,
                    imageJpegBytes = screenJpegBytes,
                    jsonMode = true,
                    maxTokens = 900,
                )
                UniversalAiClient.stripJsonFences(res.text)
            } else if (!FirebaseSafetyHelper.isFirebaseAvailable(ctx)) {
                throw FriendlyAiException("Guide Mode-এর জন্য Studio ট্যাবে API Key দিন।")
            } else {
                val pc = content {
                    if (screenJpegBytes != null && screenJpegBytes.isNotEmpty()) {
                        inlineData(screenJpegBytes, "image/jpeg")
                    }
                    text(prompt)
                }
                runWithFallback(primaryGuideModel, fallbackGuideModel, pc)
            }
        } else {
            val pc = content {
                if (screenJpegBytes != null && screenJpegBytes.isNotEmpty()) {
                    inlineData(screenJpegBytes, "image/jpeg")
                }
                text(prompt)
            }
            runWithFallback(primaryGuideModel, fallbackGuideModel, pc)
        }

        if (json.isBlank()) {
            return LiveGuideResponse(summary = "Could not detect elements on this screen.", annotations = emptyList())
        }
        val obj = JSONObject(json)
        val summary = obj.optString("summary", "Follow the glowing markers on screen.").trim()
        val arr = obj.optJSONArray("annotations")
        val list = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        LiveGuideAnnotation(
                            stepNumber = o.optInt("stepNumber", i + 1),
                            label = o.optString("label", "Step ${i + 1}").trim().take(28),
                            instruction = o.optString("instruction", "").trim().take(120),
                            xPercent = o.optDouble("xPercent", 0.5).toFloat().coerceIn(0.06f, 0.94f),
                            yPercent = o.optDouble("yPercent", 0.5).toFloat().coerceIn(0.08f, 0.90f),
                        ),
                    )
                }
            }
        }.take(5)
        return LiveGuideResponse(summary = summary, annotations = list)
    }
}
