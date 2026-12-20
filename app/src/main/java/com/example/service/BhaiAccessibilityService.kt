package com.example.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.data.ai.AgentActionExecutor
import com.example.data.ai.AutonomousActionType
import com.example.data.ai.NextAutonomousAction
import com.example.data.ai.PilotActionType
import com.example.data.ai.PilotStep
import com.example.data.ai.SkydiveAutonomousAgent
import com.example.data.ai.configureAppCheck
import com.example.data.local.AppLayoutMemoryStore
import com.example.data.local.MissionHistoryStore
import com.example.data.local.V4SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

private const val TAG = "BhaiAccessibility"
private const val PREFS_NAME = "bhai_agent_prefs"
private const val KEY_FLOATING_ORB = "skydive_floating_orb_enabled"
private const val MAX_AUTONOMOUS_STEPS = 40

enum class OrbApprovalDecision {
    APPROVE,
    SKIP,
    STOP,
}

data class AutonomousLogEntry(
    val stepNumber: Int,
    val label: String,
    val detail: String,
    val status: String, // RUNNING, DONE, SAFETY, FAILED, SKIPPED
)

data class MissionChecklistItem(
    val number: Int,
    val title: String,
    val status: String, // PENDING, RUNNING, DONE, SAFETY, FAILED
)

data class AutonomousUiState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isGuideActive: Boolean = false,
    val isVoiceListening: Boolean = false,
    val goal: String = "",
    val lastCompletedGoal: String = "",
    val steeringNote: String = "",
    val stepNumber: Int = 0,
    val maxSteps: Int = MAX_AUTONOMOUS_STEPS,
    val statusLabel: String = "",
    val spokenNote: String = "",
    val awaitingApproval: Boolean = false,
    val awaitingUserInput: Boolean = false,
    val pendingActionLabel: String = "",
    val logs: List<AutonomousLogEntry> = emptyList(),
    val missionChecklist: List<MissionChecklistItem> = emptyList(),
    val activePlanStep: Int = 0,
    val floatingOrbEnabled: Boolean = true,
)

data class ScreenNodeSnapshot(
    val id: Int,
    val className: String,
    val label: String,
    val viewId: String = "",
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val isFocused: Boolean = false,
    val isSelected: Boolean = false,
    val isChecked: Boolean = false,
    val isPassword: Boolean = false,
    val bounds: Rect,
)

class BhaiAccessibilityService : AccessibilityService() {

    private var serviceScope: CoroutineScope? = null
    private var floatingController: SkydiveFloatingController? = null
    private var autonomousAgent: SkydiveAutonomousAgent? = null
    private var actionExecutor: AgentActionExecutor? = null
    private var orbVoiceController: SkydiveVoiceController? = null

    private var autonomousJob: Job? = null
    private var guideJob: Job? = null
    private var voiceTranscriptionJob: Job? = null
    private var hidePillJob: Job? = null
    private var pendingApprovalDeferred: CompletableDeferred<OrbApprovalDecision>? = null
    private var pauseDeferred: CompletableDeferred<Unit>? = null
    private var lastQuestionGoalContext: String? = null
    @Volatile
    private var pendingSteeringNote: String = ""
    @Volatile
    private var lastAgentActionAtMs: Long = 0L
    @Volatile
    private var lastScreenWasSparse: Boolean = false
    @Volatile
    private var lastFrameFingerprint: IntArray? = null
    @Volatile
    private var lastVisualDiffFraction: Float = 1f

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true

        // Ensure FirebaseApp & App Check are ready even if Android started the service without MainActivity
        configureAppCheck(applicationContext, null)

        V4SettingsStore.hydrate(applicationContext)
        serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        autonomousAgent = SkydiveAutonomousAgent(this)
        actionExecutor = AgentActionExecutor(this)

        val orbEnabled = readFloatingOrbPref(this)
        _autonomousState.value = _autonomousState.value.copy(floatingOrbEnabled = orbEnabled)

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        floatingController = SkydiveFloatingController(
            context = this,
            windowManager = wm,
            onOrbTap = { handleFloatingOrbTapped() },
            onStopTap = { stopAutonomousGoal("Stopped by user.") },
            onApproveTap = { submitApproval(OrbApprovalDecision.APPROVE) },
            onSkipTap = { submitApproval(OrbApprovalDecision.SKIP) },
            onOrbDismissed = {
                setFloatingOrbEnabled(this, false)
                Toast.makeText(
                    this,
                    "Floating orb hidden. Turn it back ON from BHAI AGENT.",
                    Toast.LENGTH_SHORT,
                ).show()
            },
        ).also { ctrl ->
            if (orbEnabled) {
                ctrl.showOrb()
            }
        }

        Log.d(TAG, "BHAI AGENT Accessibility Pilot connected (orbEnabled=$orbEnabled)")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (!pkg.isNullOrBlank()) {
            _currentPackage.value = pkg
        }
        // Skydive Instant Human Takeover: if user manually taps another app while the agent runs, pause cleanly.
        val state = _autonomousState.value
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED &&
            state.isRunning &&
            !state.isPaused &&
            !state.awaitingApproval &&
            pkg != packageName &&
            V4SettingsStore.snapshot(applicationContext).instantTakeoverEnabled &&
            System.currentTimeMillis() - lastAgentActionAtMs > 1650L
        ) {
            pauseAutonomousGoal("Manual control detected — tap Resume when ready.")
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "BHAI AGENT Accessibility Pilot interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        stopAutonomousGoal(null)
        guideJob?.cancel()
        guideJob = null
        voiceTranscriptionJob?.cancel()
        voiceTranscriptionJob = null
        hidePillJob?.cancel()
        hidePillJob = null
        orbVoiceController?.destroy()
        orbVoiceController = null
        floatingController?.destroy()
        floatingController = null
        serviceScope?.cancel()
        serviceScope = null
        autonomousAgent = null
        actionExecutor = null
        if (instance === this) {
            instance = null
        }
        // Only mark disconnected if the user actually turned it OFF in Android Settings
        _isConnected.value = isEnabledInSettings(applicationContext)
    }

    fun applyFloatingOrbVisibility(enabled: Boolean) {
        _autonomousState.value = _autonomousState.value.copy(floatingOrbEnabled = enabled)
        if (enabled) {
            floatingController?.setOrbVisible(true)
        } else {
            floatingController?.setOrbVisible(false)
            floatingController?.hideStatusPill()
        }
    }

    private fun ensureOrbVoiceController(): SkydiveVoiceController {
        orbVoiceController?.let { return it }
        val ctrl = SkydiveVoiceController(
            context = this,
            onUtteranceReady = { wavBytes -> handleOrbVoiceUtterance(wavBytes) },
            onErrorMessage = { err ->
                Toast.makeText(this, err, Toast.LENGTH_SHORT).show()
                _autonomousState.value = _autonomousState.value.copy(isVoiceListening = false)
                floatingController?.updateOrbVisual("IDLE")
                floatingController?.hideStatusPill()
            },
        ).apply {
            setHandsFree(false)
        }
        orbVoiceController = ctrl
        return ctrl
    }

    private fun handleFloatingOrbTapped() {
        hidePillJob?.cancel()

        // 1. If Guide Mode overlay is active -> dismiss cleanly
        val currentState = _autonomousState.value
        if (currentState.isGuideActive) {
            dismissLiveGuide()
            floatingController?.updateOrbVisual("IDLE")
            return
        }

        // 2. If waiting on approval -> stop immediately
        if (currentState.awaitingApproval) {
            stopAutonomousGoal("Stopped by user.")
            return
        }

        // 3. If running -> pause & let user steer by voice mid-task (Skydive Co-Pilot!)
        if (currentState.isRunning && !currentState.isPaused) {
            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                pauseAutonomousGoal("Speak a new direction or tap Resume.")
                startOrbVoiceCapture(
                    pillTitle = "Steering Voice Live",
                    pillSubtitle = "Say how to redirect this task…",
                )
            } else {
                pauseAutonomousGoal()
            }
            return
        }

        // 2. If orb voice mic is open -> close cleanly
        if (orbVoiceController?.sessionActive?.value == true) {
            stopOrbVoiceOnly()
            floatingController?.updateOrbVisual("IDLE")
            floatingController?.hideStatusPill()
            return
        }

        // 3. Check RECORD_AUDIO permission before starting continuous AudioRecord
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            Toast.makeText(
                this,
                "Allow microphone permission once to use the floating voice orb.",
                Toast.LENGTH_LONG,
            ).show()
            val launch = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(launch)
            return
        }

        // 4. Open continuous AudioRecord + adaptive VAD (zero popup, zero beep!)
        startOrbVoiceCapture(
            pillTitle = "Listening…",
            pillSubtitle = "Speak any command — English, Bangla, or Banglish",
        )
    }

    private fun startOrbVoiceCapture(pillTitle: String, pillSubtitle: String) {
        val voice = ensureOrbVoiceController()
        _autonomousState.value = _autonomousState.value.copy(
            isVoiceListening = true,
            statusLabel = pillTitle,
            spokenNote = pillSubtitle,
        )
        floatingController?.updateOrbVisual("LISTENING")
        floatingController?.showStatusPill(
            title = pillTitle,
            subtitle = pillSubtitle,
            accentHex = "#34D399",
            showStop = true,
            showApproval = false,
        )
        voice.startLiveListening()
    }

    private fun stopOrbVoiceOnly() {
        orbVoiceController?.stopSession()
        _autonomousState.value = _autonomousState.value.copy(isVoiceListening = false)
    }

    private fun handleOrbVoiceUtterance(wavBytes: ByteArray) {
        // Immediately release mic while transcribing & executing across apps
        stopOrbVoiceOnly()

        floatingController?.updateOrbVisual("RUNNING")
        floatingController?.showStatusPill(
            title = "Understanding…",
            subtitle = "Transcribing your voice command",
            accentHex = "#60A5FA",
            showStop = true,
            showApproval = false,
        )

        val scope = serviceScope ?: return
        val agent = autonomousAgent ?: return

        voiceTranscriptionJob?.cancel()
        voiceTranscriptionJob = scope.launch {
            try {
                val transcript = agent.transcribeVoiceGoal(wavBytes).trim()
                if (transcript.isBlank()) {
                    lastQuestionGoalContext = null
                    floatingController?.updateOrbVisual("IDLE")
                    floatingController?.showStatusPill(
                        title = "Didn't catch that",
                        subtitle = "Tap the floating orb and try again.",
                        accentHex = "#22D3EE",
                        showStop = false,
                        showApproval = false,
                    )
                    schedulePillHide(2200L)
                    return@launch
                }

                // If a task is already running/paused, apply Skydive live voice steering instead of restarting!
                if (_autonomousState.value.isRunning) {
                    steerAutonomousGoal(transcript)
                    return@launch
                }

                val priorContext = lastQuestionGoalContext
                lastQuestionGoalContext = null
                val fullGoal = if (!priorContext.isNullOrBlank()) {
                    "$priorContext — User replied: $transcript"
                } else {
                    transcript
                }
                val v4 = V4SettingsStore.snapshot(this@BhaiAccessibilityService)
                if (v4.guideModeDefault) {
                    startLiveGuide(fullGoal)
                } else {
                    startAutonomousGoal(fullGoal)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Orb voice transcription failed", e)
                floatingController?.updateOrbVisual("SAFETY")
                floatingController?.showStatusPill(
                    title = "Voice error",
                    subtitle = e.localizedMessage ?: "Could not transcribe audio.",
                    accentHex = "#FB7185",
                    showStop = false,
                    showApproval = false,
                )
                schedulePillHide(3000L)
            } finally {
                voiceTranscriptionJob = null
            }
        }
    }

    fun submitApproval(decision: OrbApprovalDecision) {
        if (_autonomousState.value.isPaused && decision == OrbApprovalDecision.APPROVE) {
            resumeAutonomousGoal()
            return
        }
        pendingApprovalDeferred?.complete(decision)
        pendingApprovalDeferred = null
        _autonomousState.value = _autonomousState.value.copy(
            awaitingApproval = false,
            awaitingUserInput = false,
            pendingActionLabel = "",
        )
    }

    fun pauseAutonomousGoal(reason: String = "Paused — tap Resume to continue.") {
        val prev = _autonomousState.value
        if (!prev.isRunning || prev.isPaused) return
        pauseDeferred = CompletableDeferred()
        _autonomousState.value = prev.copy(
            isPaused = true,
            awaitingApproval = true,
            awaitingUserInput = true,
            pendingActionLabel = reason,
            statusLabel = "Paused • Manual control",
        )
        floatingController?.updateOrbVisual("SAFETY")
        floatingController?.showStatusPill(
            title = "Paused • Takeover",
            subtitle = reason,
            accentHex = "#FFB443",
            showStop = true,
            showApproval = true,
            approveLabel = "Resume",
            showSkip = false,
        )
    }

    fun resumeAutonomousGoal() {
        val prev = _autonomousState.value
        if (!prev.isRunning || !prev.isPaused) return
        lastAgentActionAtMs = System.currentTimeMillis()
        _autonomousState.value = prev.copy(
            isPaused = false,
            awaitingApproval = false,
            awaitingUserInput = false,
            pendingActionLabel = "",
            statusLabel = "Resuming…",
        )
        pauseDeferred?.complete(Unit)
        pauseDeferred = null
        floatingController?.updateOrbVisual("RUNNING")
        if (V4SettingsStore.snapshot(this).stealthMode) {
            floatingController?.hideStatusPill()
        }
    }

    fun togglePauseResume() {
        if (_autonomousState.value.isPaused) resumeAutonomousGoal() else pauseAutonomousGoal()
    }

    /**
     * Skydive Live Steering / Co-pilot mode:
     * Redirects a running autonomous mission immediately without stopping or losing memory!
     */
    fun steerAutonomousGoal(instruction: String) {
        val clean = instruction.trim()
        if (clean.isEmpty()) return
        if (!_autonomousState.value.isRunning) {
            startAutonomousGoal(clean)
            return
        }
        pendingSteeringNote = clean
        _autonomousState.value = _autonomousState.value.copy(
            steeringNote = clean,
            statusLabel = "Redirecting: $clean",
        )
        if (_autonomousState.value.isPaused) {
            resumeAutonomousGoal()
        }
        if (!V4SettingsStore.snapshot(this).stealthMode) {
            floatingController?.showStatusPill(
                title = "Steering Applied ⚡",
                subtitle = clean,
                accentHex = "#18F2B2",
                showStop = true,
                showApproval = false,
            )
        }
    }

    fun dismissLiveGuide() {
        guideJob?.cancel()
        guideJob = null
        floatingController?.hideGuideCallouts()
        _autonomousState.value = _autonomousState.value.copy(
            isGuideActive = false,
            statusLabel = "",
        )
    }

    /**
     * Skydive Live Guide Mode over ANY open Android app:
     * Draws glowing numbered circles & hint badges directly on screen with a 1-tap "Do It For Me" button.
     */
    fun startLiveGuide(goal: String) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return
        val scope = serviceScope ?: return
        val agent = autonomousAgent ?: return
        guideJob?.cancel()
        floatingController?.hideGuideCallouts()
        _autonomousState.value = _autonomousState.value.copy(
            isGuideActive = true,
            statusLabel = "Scanning screen for guide hints…",
        )
        floatingController?.updateOrbVisual("RUNNING")
        guideJob = scope.launch {
            try {
                val snaps = readRichScreenSnapshot(maxNodes = 90)
                val map = formatSnapshotsForPrompt(snaps)
                val pkg = _currentPackage.value.ifBlank { "unknown" }
                val jpeg = captureScreenJpegBytes()
                val res = agent.generateLiveScreenGuide(
                    goal = cleanGoal,
                    activePackage = pkg,
                    screenElementsText = map,
                    screenJpegBytes = jpeg,
                )
                if (res.annotations.isEmpty()) {
                    _autonomousState.value = _autonomousState.value.copy(
                        isGuideActive = false,
                        statusLabel = res.summary,
                    )
                    floatingController?.updateOrbVisual("IDLE")
                    floatingController?.showStatusPill(
                        title = "Guide Mode",
                        subtitle = res.summary,
                        accentHex = "#18F2B2",
                        showStop = false,
                        showApproval = false,
                    )
                    schedulePillHide(3500L)
                    return@launch
                }
                _autonomousState.value = _autonomousState.value.copy(
                    isGuideActive = true,
                    statusLabel = res.summary,
                    spokenNote = res.summary,
                )
                floatingController?.showGuideCallouts(
                    annotations = res.annotations,
                    summary = res.summary,
                    onDoItForMe = {
                        _autonomousState.value = _autonomousState.value.copy(isGuideActive = false)
                        startAutonomousGoal(cleanGoal)
                    },
                    onDismiss = {
                        _autonomousState.value = _autonomousState.value.copy(isGuideActive = false)
                        floatingController?.updateOrbVisual("IDLE")
                    },
                )
                ensureOrbVoiceController().speak(res.summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Could not scan screen."
                _autonomousState.value = _autonomousState.value.copy(
                    isGuideActive = false,
                    statusLabel = msg,
                )
                floatingController?.updateOrbVisual("IDLE")
                floatingController?.showStatusPill(
                    title = "Guide Mode",
                    subtitle = msg,
                    accentHex = "#FF5C7C",
                    showStop = false,
                    showApproval = false,
                )
                schedulePillHide(3000L)
            } finally {
                guideJob = null
            }
        }
    }

    fun stopAutonomousGoal(reason: String? = "Stopped by user.") {
        pendingApprovalDeferred?.complete(OrbApprovalDecision.STOP)
        pendingApprovalDeferred = null
        pauseDeferred?.complete(Unit)
        pauseDeferred = null
        pendingSteeringNote = ""
        voiceTranscriptionJob?.cancel()
        voiceTranscriptionJob = null
        autonomousJob?.cancel()
        autonomousJob = null
        guideJob?.cancel()
        guideJob = null
        floatingController?.hideGuideCallouts()
        lastQuestionGoalContext = null
        stopOrbVoiceOnly()

        val prev = _autonomousState.value
        val v4 = V4SettingsStore.snapshot(this)
        val updatedLogs = if (!reason.isNullOrBlank() && prev.isRunning) {
            if (!v4.zeroRetentionMode) {
                MissionHistoryStore.record(
                    context = this,
                    goal = prev.goal,
                    status = "STOPPED",
                    stepsTaken = prev.stepNumber,
                    maxSteps = prev.maxSteps,
                    summary = reason,
                )
            }
            prev.logs + AutonomousLogEntry(
                stepNumber = prev.stepNumber,
                label = "Stopped",
                detail = reason,
                status = "SKIPPED",
            )
        } else {
            prev.logs
        }

        _autonomousState.value = prev.copy(
            isRunning = false,
            isPaused = false,
            isGuideActive = false,
            steeringNote = "",
            isVoiceListening = false,
            awaitingApproval = false,
            awaitingUserInput = false,
            pendingActionLabel = "",
            statusLabel = reason ?: "",
            logs = updatedLogs,
        )

        floatingController?.updateOrbVisual("IDLE")
        if (!reason.isNullOrBlank()) {
            floatingController?.showStatusPill(
                title = "Stopped",
                subtitle = reason,
                accentHex = "#FB7185",
                showStop = false,
                showApproval = false,
            )
            schedulePillHide(2000L)
        } else {
            floatingController?.hideStatusPill()
        }
    }

    /**
     * Closed-loop Skydive autonomous execution:
     * Observe live screen nodes -> Gemini decides single next step -> animate cyan cursor -> execute -> repeat!
     */
    fun startAutonomousGoal(goal: String) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return

        val scope = serviceScope ?: return
        val agent = autonomousAgent ?: return

        hidePillJob?.cancel()
        stopOrbVoiceOnly()
        pendingApprovalDeferred?.complete(OrbApprovalDecision.STOP)
        pendingApprovalDeferred = null
        autonomousJob?.cancel()

        val history = mutableListOf<String>()
        val logs = mutableListOf<AutonomousLogEntry>()
        val verifiedPathSteps = mutableListOf<AppLayoutMemoryStore.VerifiedStep>()
        var pendingPathCandidate: AppLayoutMemoryStore.VerifiedStep? = null
        var scratchpad = ""
        var prevScreenSignature = ""
        var consecutiveStuckSteps = 0
        var lastActionKey = ""
        var sameActionRepeatCount = 0
        var lastProblemDetail = ""
        var planTitles: List<String> = emptyList()
        var checklist: List<MissionChecklistItem> = emptyList()

        fun buildChecklistForStep(activeIdx: Int, status: String): List<MissionChecklistItem> {
            if (planTitles.isEmpty()) return emptyList()
            val clamped = activeIdx.coerceIn(1, planTitles.size)
            return planTitles.mapIndexed { i, title ->
                val num = i + 1
                val itemStatus = when {
                    status == "ALL_DONE" -> "DONE"
                    num < clamped -> "DONE"
                    num == clamped -> status
                    else -> "PENDING"
                }
                MissionChecklistItem(number = num, title = title, status = itemStatus)
            }
        }

        fun progressFor(activeIdx: Int, doneAll: Boolean = false): Float {
            if (planTitles.isEmpty()) return -1f
            if (doneAll) return 1f
            return (activeIdx.coerceIn(1, planTitles.size) - 0.35f) / planTitles.size.toFloat()
        }

        val stepBudget = MissionHistoryStore.getMaxSteps(this)

        _autonomousState.value = _autonomousState.value.copy(
            isRunning = true,
            isPaused = false,
            isGuideActive = false,
            steeringNote = "",
            isVoiceListening = false,
            goal = cleanGoal,
            stepNumber = 0,
            maxSteps = stepBudget,
            statusLabel = "Planning steps…",
            spokenNote = "",
            awaitingApproval = false,
            awaitingUserInput = false,
            pendingActionLabel = "",
            logs = emptyList(),
            missionChecklist = emptyList(),
            activePlanStep = 0,
        )
        pendingSteeringNote = ""
        lastFrameFingerprint = null
        lastVisualDiffFraction = 1f
        floatingController?.hideGuideCallouts()

        val v4 = V4SettingsStore.snapshot(this)
        val stealth = v4.stealthMode
        val installedApps = actionExecutor?.getInstalledAppNames(40).orEmpty()

        floatingController?.updateOrbVisual("RUNNING")
        if (!stealth) {
            floatingController?.showStatusPill(
                title = "v4.0 Planning…",
                subtitle = cleanGoal,
                accentHex = "#18F2B2",
                showStop = true,
                showApproval = false,
            )
        } else {
            floatingController?.hideStatusPill()
        }

        autonomousJob = scope.launch {
            try {
                // Step 0: Build roadmap silently in stealth mode (or show expanded in normal mode)
                planTitles = if (stealth) {
                    listOf(cleanGoal.take(54))
                } else {
                    agent.planGoalSteps(cleanGoal).ifEmpty { listOf(cleanGoal.take(54)) }
                }
                checklist = buildChecklistForStep(1, "RUNNING")
                _autonomousState.value = _autonomousState.value.copy(
                    missionChecklist = checklist,
                    activePlanStep = 1,
                    statusLabel = if (stealth) "Running silently…" else "Step 1/${planTitles.size} • ${planTitles.first()}",
                )
                if (!stealth) {
                    floatingController?.showStatusPill(
                        title = "Plan Ready • ${planTitles.size} Steps",
                        subtitle = "1. ${planTitles.first()}",
                        accentHex = "#18F2B2",
                        showStop = true,
                        showApproval = false,
                        progressFraction = progressFor(1),
                        checklist = checklist,
                        autoExpandChecklist = true,
                    )
                    delay(450L)
                }

                var activePlanIdx = 1

                for (step in 1..stepBudget) {
                    if (!isActive) break
                    // Respect manual Pause / Instant Takeover cleanly
                    pauseDeferred?.await()
                    if (!isActive) break

                    val snapshots = readRichScreenSnapshot(maxNodes = 100)
                    val activePkg = _currentPackage.value.ifBlank { "unknown" }
                    val isKnownCanvas = activePkg == "com.facebook.lite" || activePkg == "com.facebook.mlite"
                    val labeledClickables = snapshots.count { it.isClickable && it.label.isNotBlank() }
                    val isSparseScreen = isKnownCanvas || (labeledClickables < 6) || (snapshots.size < 10)
                    lastScreenWasSparse = isSparseScreen
                    val baseScreenText = formatSnapshotsForPrompt(snapshots)
                    val screenText = if (isSparseScreen) {
                        "(SPARSE/CUSTOM UI DETECTED on $activePkg — only $labeledClickables labeled clickable nodes. TRUST THE ATTACHED SCREENSHOT PIXELS for exact icon/button positions and use TAP_COORDS when needed!)\n$baseScreenText"
                    } else {
                        baseScreenText
                    }
                    val currentSignature = "$activePkg|${snapshots.size}|${snapshots.take(18).joinToString(",") { it.label }}"

                    if (step > 1 && prevScreenSignature.isNotBlank() && currentSignature == prevScreenSignature) {
                        consecutiveStuckSteps++
                        if (lastProblemDetail.isBlank()) {
                            lastProblemDetail = "Previous action did not change the screen ($activePkg)."
                        }
                    } else if (step > 1 && currentSignature != prevScreenSignature) {
                        consecutiveStuckSteps = 0
                        lastProblemDetail = ""
                    }
                    prevScreenSignature = currentSignature

                    val isRecovering = consecutiveStuckSteps >= 2
                    val recoveryHint = if (isRecovering) {
                        "Stuck for $consecutiveStuckSteps consecutive steps on package '$activePkg'. Problem: $lastProblemDetail. Do NOT repeat '$lastActionKey'. Find another solution!"
                    } else {
                        ""
                    }

                    checklist = buildChecklistForStep(activePlanIdx, if (isRecovering) "SAFETY" else "RUNNING")
                    _autonomousState.value = _autonomousState.value.copy(
                        stepNumber = step,
                        activePlanStep = activePlanIdx,
                        missionChecklist = checklist,
                        statusLabel = when {
                            stealth && isRecovering -> "Auto-recovering…"
                            stealth -> "Working…"
                            isRecovering -> "Step $activePlanIdx/${planTitles.size} • Finding another way…"
                            else -> "Step $activePlanIdx/${planTitles.size} • Looking at screen…"
                        },
                    )
                    floatingController?.updateOrbVisual(if (isRecovering) "SAFETY" else "RUNNING")
                    val screenJpeg = captureScreenJpegBytes(drawGrid = true, updateDiff = true)
                    // Promote prior action into Smart App Memory ONLY after visual confirmation that the screen changed!
                    val prevCandidate = pendingPathCandidate
                    if (prevCandidate != null) {
                        val confirmed = lastVisualDiffFraction >= 0.014f ||
                            prevCandidate.actionSummary.startsWith("OPEN_APP") ||
                            prevCandidate.actionSummary.startsWith("TYPE_TEXT")
                        if (confirmed) {
                            verifiedPathSteps.add(prevCandidate)
                        }
                        pendingPathCandidate = null
                    }
                    // Pixel-diff stuck check catches missed taps even on custom canvas/Lite/WebView apps where node trees stay identical!
                    val prevActionWasWait = history.lastOrNull()?.contains(" WAIT ") == true
                    val visuallyStuck = step > 1 && !prevActionWasWait && lastVisualDiffFraction < 0.014f
                    if (visuallyStuck && consecutiveStuckSteps == 0) {
                        consecutiveStuckSteps = 1
                        if (lastProblemDetail.isBlank()) {
                            lastProblemDetail = "Visual pixel-diff showed screen barely changed (${(lastVisualDiffFraction * 100).toInt()}%) — previous tap likely missed."
                        }
                    } else if (visuallyStuck) {
                        consecutiveStuckSteps++
                        lastProblemDetail = "Visual pixel-diff showed screen unchanged (${(lastVisualDiffFraction * 100).toInt()}%) for $consecutiveStuckSteps steps on $activePkg."
                    }
                    val effectiveRecovering = isRecovering || consecutiveStuckSteps >= 2
                    val effectiveRecoveryHint = if (effectiveRecovering) {
                        "Stuck for $consecutiveStuckSteps consecutive steps on package '$activePkg'. Problem: $lastProblemDetail. Do NOT repeat '$lastActionKey'. Find another solution!"
                    } else {
                        recoveryHint
                    }
                    if (!stealth) {
                        val thinkSubtitle = if (effectiveRecovering) {
                            lastProblemDetail.ifBlank { cleanGoal }
                        } else if (screenJpeg != null) {
                            "Analyzing grid screenshot & elements…"
                        } else {
                            "Reading live screen elements…"
                        }
                        floatingController?.showStatusPill(
                            title = if (effectiveRecovering) "Step $activePlanIdx/${planTitles.size} • Self-healing…"
                            else "Step $activePlanIdx/${planTitles.size} • Thinking…",
                            subtitle = thinkSubtitle,
                            accentHex = if (effectiveRecovering) "#FFB443" else "#9D7BFF",
                            showStop = true,
                            showApproval = false,
                            progressFraction = progressFor(activePlanIdx),
                            checklist = checklist,
                        )
                    }

                    val liveV4 = V4SettingsStore.snapshot(this@BhaiAccessibilityService)
                    val steerToApply = pendingSteeringNote
                    if (steerToApply.isNotBlank()) {
                        history.add("USER LIVE STEERING: $steerToApply")
                        pendingSteeringNote = ""
                        _autonomousState.value = _autonomousState.value.copy(steeringNote = "")
                    }
                    val learnedHints = AppLayoutMemoryStore.buildPromptHints(
                        context = this@BhaiAccessibilityService,
                        activePackage = activePkg,
                        goal = cleanGoal,
                    )
                    val plannedNext = agent.decideNextStep(
                        goal = cleanGoal,
                        stepNumber = step,
                        maxSteps = stepBudget,
                        history = history,
                        activePackage = activePkg,
                        screenElementsText = screenText,
                        screenJpegBytes = screenJpeg,
                        scratchpad = scratchpad,
                        recoveryHint = effectiveRecoveryHint,
                        missionPlan = planTitles,
                        installedApps = installedApps,
                        directAutoSend = liveV4.directAutoSend,
                        liveSteeringNote = steerToApply,
                        customInstructions = liveV4.customInstructions,
                        learnedAppHints = learnedHints,
                    )
                    if (plannedNext.memoryNote.isNotBlank()) {
                        scratchpad = plannedNext.memoryNote
                    }
                    if (planTitles.isNotEmpty()) {
                        activePlanIdx = plannedNext.planStepNumber.coerceIn(activePlanIdx, planTitles.size)
                    }

                    // Hard anti-loop escape maneuver if the exact same action repeats while stuck
                    val actionKey = "${plannedNext.action}|${plannedNext.nodeId}|${plannedNext.target}|${plannedNext.value}"
                    if (actionKey == lastActionKey) {
                        sameActionRepeatCount++
                    } else {
                        lastActionKey = actionKey
                        sameActionRepeatCount = 1
                    }

                    val next = if (consecutiveStuckSteps >= 2 && sameActionRepeatCount >= 2 && !plannedNext.requiresApproval &&
                        plannedNext.action != AutonomousActionType.DONE &&
                        plannedNext.action != AutonomousActionType.ASK_USER
                    ) {
                        val stuckNode = snapshots.firstOrNull { it.id == plannedNext.nodeId }
                        val (realW, realH) = getRealScreenSize()
                        when {
                            plannedNext.action == AutonomousActionType.CLICK_NODE && stuckNode != null -> {
                                plannedNext.copy(
                                    action = AutonomousActionType.TAP_COORDS,
                                    statusLabel = "Trying direct tap",
                                    xPercent = (stuckNode.bounds.exactCenterX() / realW.toFloat()).coerceIn(0.03f, 0.97f),
                                    yPercent = (stuckNode.bounds.exactCenterY() / realH.toFloat()).coerceIn(0.03f, 0.97f),
                                )
                            }
                            sameActionRepeatCount == 2 -> {
                                plannedNext.copy(
                                    action = AutonomousActionType.SCROLL_DOWN,
                                    statusLabel = "Scrolling to unblock",
                                )
                            }
                            else -> {
                                plannedNext.copy(
                                    action = AutonomousActionType.PRESS_BACK,
                                    statusLabel = "Backing out to retry",
                                )
                            }
                        }
                    } else {
                        plannedNext
                    }

                    if (!isActive) break

                    // --- DONE ---
                    if (next.action == AutonomousActionType.DONE) {
                        val note = next.spokenNote.ifBlank { "Task completed." }
                        val doneChecklist = buildChecklistForStep(planTitles.size, "ALL_DONE")
                        AppLayoutMemoryStore.recordSuccessfulRun(
                            context = this@BhaiAccessibilityService,
                            goal = cleanGoal,
                            verifiedSteps = verifiedPathSteps,
                        )
                        if (!liveV4.zeroRetentionMode) {
                            MissionHistoryStore.record(
                                context = this@BhaiAccessibilityService,
                                goal = cleanGoal,
                                status = "DONE",
                                stepsTaken = step,
                                maxSteps = stepBudget,
                                summary = note,
                            )
                        }
                        logs.add(
                            AutonomousLogEntry(
                                stepNumber = step,
                                label = "Done",
                                detail = note,
                                status = "DONE",
                            ),
                        )
                        _autonomousState.value = _autonomousState.value.copy(
                            isRunning = false,
                            isPaused = false,
                            lastCompletedGoal = cleanGoal,
                            statusLabel = "Completed",
                            spokenNote = note,
                            missionChecklist = doneChecklist,
                            activePlanStep = planTitles.size,
                            logs = logs.toList(),
                        )
                        floatingController?.updateOrbVisual("IDLE")
                        floatingController?.showStatusPill(
                            title = "Task Done ✓",
                            subtitle = note,
                            accentHex = "#18F2B2",
                            showStop = false,
                            showApproval = false,
                            progressFraction = 1f,
                            checklist = doneChecklist,
                        )
                        ensureOrbVoiceController().speak(note)
                        schedulePillHide(5000L)
                        return@launch
                    }

                    // --- ASK USER (In-Place Pause & Resume — keeps checklist & progress!) ---
                    if (next.action == AutonomousActionType.ASK_USER) {
                        val q = next.spokenNote.ifBlank { "Complete this step on screen, then tap Resume." }
                        val pausedChecklist = buildChecklistForStep(activePlanIdx, "SAFETY")
                        val runningIdx = logs.size
                        logs.add(
                            AutonomousLogEntry(
                                stepNumber = step,
                                label = "Your turn • Paused",
                                detail = q,
                                status = "SAFETY",
                            ),
                        )
                        _autonomousState.value = _autonomousState.value.copy(
                            awaitingApproval = true,
                            awaitingUserInput = true,
                            pendingActionLabel = q,
                            statusLabel = "Your turn • Tap Resume when ready",
                            spokenNote = q,
                            missionChecklist = pausedChecklist,
                            logs = logs.toList(),
                        )
                        floatingController?.updateOrbVisual("SAFETY")
                        floatingController?.showStatusPill(
                            title = "Your turn • Tap Resume",
                            subtitle = q,
                            accentHex = "#22D3EE",
                            showStop = true,
                            showApproval = true,
                            approveLabel = "Resume",
                            showSkip = false,
                            progressFraction = progressFor(activePlanIdx),
                            checklist = pausedChecklist,
                        )
                        ensureOrbVoiceController().speak(q)

                        val deferred = CompletableDeferred<OrbApprovalDecision>()
                        pendingApprovalDeferred = deferred
                        val decision = deferred.await()
                        pendingApprovalDeferred = null
                        _autonomousState.value = _autonomousState.value.copy(
                            awaitingApproval = false,
                            awaitingUserInput = false,
                            pendingActionLabel = "",
                        )

                        if (decision == OrbApprovalDecision.STOP) {
                            logs[runningIdx] = logs[runningIdx].copy(status = "SKIPPED", detail = "Stopped by user")
                            _autonomousState.value = _autonomousState.value.copy(
                                isRunning = false,
                                statusLabel = "Stopped by user.",
                                logs = logs.toList(),
                            )
                            floatingController?.updateOrbVisual("IDLE")
                            floatingController?.hideStatusPill()
                            return@launch
                        }

                        logs[runningIdx] = logs[runningIdx].copy(status = "DONE", detail = "Resumed by user")
                        history.add("Step $step: User completed requested input/action on screen and tapped Resume. Re-observe the new screen!")
                        consecutiveStuckSteps = 0
                        lastProblemDetail = ""
                        _autonomousState.value = _autonomousState.value.copy(logs = logs.toList())
                        delay(450L)
                        continue
                    }

                    // --- SAFETY PAUSE (skipped when Direct Auto-Send is ON!) ---
                    if (next.requiresApproval && !liveV4.directAutoSend) {
                        val detail = buildString {
                            append(next.statusLabel.ifBlank { next.action.name })
                            if (next.target.isNotBlank()) append(" • ${next.target}")
                            if (next.value.isNotBlank()) append(": ${next.value}")
                        }
                        val runningIdx = logs.size
                        logs.add(
                            AutonomousLogEntry(
                                stepNumber = step,
                                label = "Safety pause",
                                detail = detail,
                                status = "SAFETY",
                            ),
                        )
                        _autonomousState.value = _autonomousState.value.copy(
                            awaitingApproval = true,
                            pendingActionLabel = detail,
                            statusLabel = "Paused for safety",
                            logs = logs.toList(),
                        )
                        floatingController?.updateOrbVisual("SAFETY")
                        floatingController?.showStatusPill(
                            title = "Safety Pause • Confirm",
                            subtitle = detail,
                            accentHex = "#FB7185",
                            showStop = true,
                            showApproval = true,
                        )
                        if (next.spokenNote.isNotBlank()) {
                            ensureOrbVoiceController().speak(next.spokenNote)
                        }

                        val deferred = CompletableDeferred<OrbApprovalDecision>()
                        pendingApprovalDeferred = deferred
                        val decision = deferred.await()
                        pendingApprovalDeferred = null
                        _autonomousState.value = _autonomousState.value.copy(
                            awaitingApproval = false,
                            pendingActionLabel = "",
                        )

                        when (decision) {
                            OrbApprovalDecision.STOP -> {
                                logs[runningIdx] = logs[runningIdx].copy(status = "SKIPPED", detail = "Stopped by user")
                                _autonomousState.value = _autonomousState.value.copy(
                                    isRunning = false,
                                    statusLabel = "Stopped by user.",
                                    logs = logs.toList(),
                                )
                                floatingController?.updateOrbVisual("IDLE")
                                floatingController?.hideStatusPill()
                                return@launch
                            }
                            OrbApprovalDecision.SKIP -> {
                                logs[runningIdx] = logs[runningIdx].copy(status = "SKIPPED", detail = "Skipped by user")
                                history.add("Step $step: User SKIPPED ${next.action} (${next.target})")
                                _autonomousState.value = _autonomousState.value.copy(logs = logs.toList())
                                continue
                            }
                            OrbApprovalDecision.APPROVE -> {
                                logs[runningIdx] = logs[runningIdx].copy(status = "RUNNING")
                                _autonomousState.value = _autonomousState.value.copy(logs = logs.toList())
                            }
                        }
                    }

                    // --- EXECUTE ACTION ---
                    val actionLabel = next.statusLabel.ifBlank { next.action.name }
                    val thoughtOrDetail = next.thought.ifBlank { next.value.ifBlank { next.target } }
                    checklist = buildChecklistForStep(activePlanIdx, "RUNNING")
                    val logIdx = logs.size
                    logs.add(
                        AutonomousLogEntry(
                            stepNumber = step,
                            label = actionLabel,
                            detail = thoughtOrDetail,
                            status = "RUNNING",
                        ),
                    )
                    _autonomousState.value = _autonomousState.value.copy(
                        statusLabel = "Step $activePlanIdx/${planTitles.size} • $actionLabel",
                        activePlanStep = activePlanIdx,
                        missionChecklist = checklist,
                        logs = logs.toList(),
                    )
                    floatingController?.updateOrbVisual("RUNNING")
                    if (!stealth) {
                        floatingController?.showStatusPill(
                            title = "Step $activePlanIdx/${planTitles.size} • $actionLabel",
                            subtitle = thoughtOrDetail.ifBlank { cleanGoal },
                            accentHex = "#18F2B2",
                            showStop = true,
                            showApproval = false,
                            progressFraction = progressFor(activePlanIdx),
                            checklist = checklist,
                        )
                    }

                    // Deterministic password/PIN/OTP field safety guard: always pause before typing into secret fields
                    val targetNodeForGuard = snapshots.firstOrNull { it.id == next.nodeId }
                    val isSecretFieldTarget = next.action == AutonomousActionType.TYPE_TEXT && (
                        targetNodeForGuard?.isPassword == true ||
                            rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isPassword == true ||
                            listOf("password", "pin", "otp", "passcode", "পাসওয়ার্ড", "পিন").any { kw ->
                                targetNodeForGuard?.label?.lowercase()?.contains(kw) == true ||
                                    next.target.lowercase().contains(kw)
                            }
                        )
                    if (isSecretFieldTarget) {
                        val q = "পাসওয়ার্ড/পিন ফিল্ড পাওয়া গেছে। নিরাপত্তার জন্য আপনি নিজে লিখে Resume চাপুন।"
                        val pausedChecklist = buildChecklistForStep(activePlanIdx, "SAFETY")
                        logs.add(
                            AutonomousLogEntry(
                                stepNumber = step,
                                label = "Password/PIN Guard",
                                detail = q,
                                status = "SAFETY",
                            ),
                        )
                        _autonomousState.value = _autonomousState.value.copy(
                            awaitingApproval = true,
                            awaitingUserInput = true,
                            pendingActionLabel = q,
                            statusLabel = "Paused • Password/PIN required",
                            spokenNote = q,
                            missionChecklist = pausedChecklist,
                            logs = logs.toList(),
                        )
                        floatingController?.updateOrbVisual("SAFETY")
                        floatingController?.showStatusPill(
                            title = "Password / PIN Guard",
                            subtitle = q,
                            accentHex = "#FFB443",
                            showStop = true,
                            showApproval = true,
                            approveLabel = "Resume",
                            showSkip = false,
                            progressFraction = progressFor(activePlanIdx),
                            checklist = pausedChecklist,
                        )
                        val deferred = CompletableDeferred<OrbApprovalDecision>()
                        pendingApprovalDeferred = deferred
                        val decision = deferred.await()
                        pendingApprovalDeferred = null
                        _autonomousState.value = _autonomousState.value.copy(
                            awaitingApproval = false,
                            awaitingUserInput = false,
                            pendingActionLabel = "",
                        )
                        if (decision == OrbApprovalDecision.STOP) {
                            _autonomousState.value = _autonomousState.value.copy(
                                isRunning = false,
                                statusLabel = "Stopped by user.",
                            )
                            floatingController?.updateOrbVisual("IDLE")
                            floatingController?.hideStatusPill()
                            return@launch
                        }
                        history.add("Step $step: User entered password/PIN manually and tapped Resume.")
                        consecutiveStuckSteps = 0
                        lastProblemDetail = ""
                        delay(450L)
                        continue
                    }

                    lastAgentActionAtMs = System.currentTimeMillis()
                    val (ok, resultMsg) = executeAutonomousAction(
                        next = next,
                        snapshots = snapshots,
                        stepBadge = if (stealth) "" else "$activePlanIdx",
                        cursorTravelMs = liveV4.cursorSpeed.travelMs,
                    )
                    lastAgentActionAtMs = System.currentTimeMillis()
                    if (ok && next.action != AutonomousActionType.WAIT && next.action != AutonomousActionType.PRESS_BACK) {
                        val summary = when (next.action) {
                            AutonomousActionType.OPEN_APP -> "OPEN_APP(${next.target})"
                            AutonomousActionType.TAP_COORDS -> "TAP(${(next.xPercent * 100).toInt()}%,${(next.yPercent * 100).toInt()}%)"
                            AutonomousActionType.CLICK_NODE -> {
                                val sn = snapshots.firstOrNull { it.id == next.nodeId }
                                if (sn != null) {
                                    val (rw, rh) = getRealScreenSize()
                                    val px = ((sn.bounds.exactCenterX() / rw.toFloat()) * 100).toInt()
                                    val py = ((sn.bounds.exactCenterY() / rh.toFloat()) * 100).toInt()
                                    val tag = sn.label.ifBlank { sn.viewId }.take(18)
                                    if (tag.isNotBlank()) "TAP \"$tag\" ($px%,$py%)" else "TAP($px%,$py%)"
                                } else "CLICK(${next.target.take(18)})"
                            }
                            AutonomousActionType.TYPE_TEXT -> "TYPE(${next.target.ifBlank { "field" }.take(14)})"
                            else -> ""
                        }
                        if (summary.isNotBlank()) {
                            pendingPathCandidate = AppLayoutMemoryStore.VerifiedStep(activePkg, summary)
                        }
                    }
                    if (!ok) {
                        consecutiveStuckSteps++
                        lastProblemDetail = "${next.action} failed: $resultMsg"
                    } else if (next.action == AutonomousActionType.WAIT) {
                        // Waiting intentionally (e.g., Play Store download / loading) must not trigger stuck recovery
                        consecutiveStuckSteps = (consecutiveStuckSteps - 1).coerceAtLeast(0)
                    }
                    history.add("Step $step: ${next.action} target='${next.target}' value='${next.value}' -> ${if (ok) "OK" else "FAIL"}: $resultMsg")
                    logs[logIdx] = logs[logIdx].copy(
                        detail = if (next.thought.isNotBlank()) "${next.thought} • $resultMsg" else resultMsg,
                        status = if (ok) "DONE" else "FAILED",
                    )
                    _autonomousState.value = _autonomousState.value.copy(logs = logs.toList())

                    // Dynamic Skydive CursorSpeed settle with smart package-change polling on app launches
                    val isLaunchAction = next.action == AutonomousActionType.OPEN_APP ||
                        next.action == AutonomousActionType.PLAY_STORE_SEARCH ||
                        next.action == AutonomousActionType.WEB_SEARCH ||
                        next.action == AutonomousActionType.OPEN_URL ||
                        next.action == AutonomousActionType.OPEN_MAPS ||
                        next.action == AutonomousActionType.OPEN_SETTINGS
                    if (isLaunchAction && ok) {
                        val maxWait = (1300L * liveV4.cursorSpeed.settleScale).toLong().coerceIn(540L, 2000L)
                        val startPkg = activePkg
                        var waited = 0L
                        while (waited < maxWait && isActive) {
                            delay(160L)
                            waited += 160L
                            val nowPkg = _currentPackage.value
                            if (nowPkg.isNotBlank() && nowPkg != startPkg && nowPkg != packageName) {
                                delay(220L) // brief frame settle after transition
                                break
                            }
                        }
                    } else {
                        val baseSettleMs = if (next.action == AutonomousActionType.WAIT) 2000L else 420L
                        val scaledSettleMs = (baseSettleMs * liveV4.cursorSpeed.settleScale).toLong().coerceAtLeast(180L)
                        delay(scaledSettleMs)
                    }
                }

                // Reached step limit cleanly
                val limitMsg = "Paused after $stepBudget steps so you stay in control."
                MissionHistoryStore.record(
                    context = this@BhaiAccessibilityService,
                    goal = cleanGoal,
                    status = "LIMIT",
                    stepsTaken = stepBudget,
                    maxSteps = stepBudget,
                    summary = limitMsg,
                )
                _autonomousState.value = _autonomousState.value.copy(
                    isRunning = false,
                    statusLabel = limitMsg,
                )
                floatingController?.updateOrbVisual("IDLE")
                floatingController?.showStatusPill(
                    title = "Step limit reached",
                    subtitle = limitMsg,
                    accentHex = "#FFB443",
                    showStop = false,
                    showApproval = false,
                )
                schedulePillHide(4000L)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Autonomous loop failed (cause=${e.cause?.javaClass?.simpleName}: ${e.cause?.message})", e)
                val causeMsg = e.cause?.localizedMessage?.takeIf { it.isNotBlank() }
                val rawMsg = e.localizedMessage?.takeIf { it.isNotBlank() }
                val errMsg = when {
                    rawMsg == null || rawMsg.equals("Something unexpected happened.", ignoreCase = true) ->
                        causeMsg ?: "Connection issue with AI service. Check internet and try again."
                    else -> rawMsg
                }
                MissionHistoryStore.record(
                    context = this@BhaiAccessibilityService,
                    goal = cleanGoal,
                    status = "FAILED",
                    stepsTaken = _autonomousState.value.stepNumber,
                    maxSteps = stepBudget,
                    summary = errMsg,
                )
                logs.add(
                    AutonomousLogEntry(
                        stepNumber = _autonomousState.value.stepNumber,
                        label = "Error",
                        detail = errMsg,
                        status = "FAILED",
                    ),
                )
                _autonomousState.value = _autonomousState.value.copy(
                    isRunning = false,
                    statusLabel = errMsg,
                    logs = logs.toList(),
                )
                floatingController?.updateOrbVisual("SAFETY")
                floatingController?.showStatusPill(
                    title = "Mission paused",
                    subtitle = errMsg,
                    accentHex = "#FF5C7C",
                    showStop = false,
                    showApproval = false,
                )
                schedulePillHide(4000L)
            } finally {
                pendingApprovalDeferred = null
                autonomousJob = null
            }
        }
    }

    private suspend fun executeAutonomousAction(
        next: NextAutonomousAction,
        snapshots: List<ScreenNodeSnapshot>,
        stepBadge: String = "",
        cursorTravelMs: Long = 340L,
    ): Pair<Boolean, String> {
        val executor = actionExecutor ?: return false to "Executor unavailable."
        val cursorDelay = (cursorTravelMs * 0.78f).toLong().coerceIn(80L, 620L)
        return when (next.action) {
            AutonomousActionType.CLICK_NODE -> {
                val snap = snapshots.firstOrNull { it.id == next.nodeId }
                val activePkg = _currentPackage.value
                val useDirectTap = lastScreenWasSparse || activePkg == "com.facebook.lite" || activePkg == "com.facebook.mlite"
                if (snap != null) {
                    val cx = snap.bounds.exactCenterX()
                    val cy = snap.bounds.exactCenterY()
                    floatingController?.flashTargetCursor(cx, cy, stepBadge, cursorTravelMs)
                    delay(cursorDelay)
                    val ok = if (useDirectTap && !snap.isEditable) {
                        // Sparse/custom-rendered apps (Lite, Flutter, WebView, games, new apps) respond more accurately to direct physical taps
                        val (realW, realH) = getRealScreenSize()
                        tapCoordinatesPercent(cx / realW.toFloat(), cy / realH.toFloat())
                    } else {
                        clickNodeByBoundsOrLabel(snap)
                    }
                    ok to if (ok) "Tapped \"${snap.label.ifBlank { snap.className }}\"" else "Could not tap node #${snap.id}"
                } else if (next.target.isNotBlank()) {
                    val ok = clickByText(next.target)
                    ok to if (ok) "Tapped \"${next.target}\"" else "Element \"${next.target}\" not found"
                } else {
                    false to "Node #${next.nodeId} not found"
                }
            }
            AutonomousActionType.TAP_COORDS -> {
                val (realW, realH) = getRealScreenSize()
                val x = next.xPercent.coerceIn(0.03f, 0.97f) * realW
                val y = next.yPercent.coerceIn(0.03f, 0.97f) * realH
                floatingController?.flashTargetCursor(x, y, stepBadge, cursorTravelMs)
                delay(cursorDelay)
                val ok = tapCoordinatesPercent(next.xPercent, next.yPercent)
                ok to if (ok) "Tapped screen (${(next.xPercent * 100).toInt()}%, ${(next.yPercent * 100).toInt()}%)" else "Gesture tap failed"
            }
            AutonomousActionType.LONG_PRESS -> {
                val snap = snapshots.firstOrNull { it.id == next.nodeId }
                val (realW, realH) = getRealScreenSize()
                val px = snap?.bounds?.exactCenterX() ?: (next.xPercent.coerceIn(0.03f, 0.97f) * realW)
                val py = snap?.bounds?.exactCenterY() ?: (next.yPercent.coerceIn(0.03f, 0.97f) * realH)
                floatingController?.flashTargetCursor(px, py, stepBadge, cursorTravelMs)
                delay(cursorDelay)
                val ok = longPressPx(px, py)
                ok to if (ok) "Long-pressed target" else "Long press failed"
            }
            AutonomousActionType.DRAG_DROP -> {
                val (realW, realH) = getRealScreenSize()
                val sx = next.xPercent.coerceIn(0.03f, 0.97f) * realW
                val sy = next.yPercent.coerceIn(0.03f, 0.97f) * realH
                val ex = next.endXPercent.coerceIn(0.03f, 0.97f) * realW
                val ey = next.endYPercent.coerceIn(0.03f, 0.97f) * realH
                floatingController?.flashTargetCursor(sx, sy, stepBadge, cursorTravelMs)
                delay(cursorDelay)
                val ok = dragGesturePx(sx, sy, ex, ey)
                ok to if (ok) "Dragged item across screen" else "Drag gesture failed"
            }
            AutonomousActionType.TYPE_TEXT -> {
                val snap = snapshots.firstOrNull { it.id == next.nodeId }
                if (snap != null) {
                    floatingController?.flashTargetCursor(snap.bounds.exactCenterX(), snap.bounds.exactCenterY(), stepBadge, cursorTravelMs)
                    delay(cursorDelay)
                    val ok = typeIntoNodeByBounds(snap, next.value, next.pressEnter)
                    ok to if (ok) "Typed \"${next.value}\"" else "Could not type into node #${snap.id}"
                } else {
                    val ok = typeIntoField(next.target, next.value, next.pressEnter)
                    ok to if (ok) "Typed \"${next.value}\"" else "No editable input found"
                }
            }
            AutonomousActionType.COPY_FOCUSED_TEXT -> {
                val ok = copyFocusedTextToClipboard()
                ok to if (ok) "Copied text to clipboard" else "No focused text to copy"
            }
            AutonomousActionType.PASTE_CLIPBOARD -> {
                val ok = pasteClipboardIntoFocused()
                ok to if (ok) "Pasted clipboard text" else "No text input focused"
            }
            AutonomousActionType.SCROLL_DOWN -> {
                val ok = scrollScreen(forward = true)
                ok to if (ok) "Scrolled down" else "Scroll down failed"
            }
            AutonomousActionType.SCROLL_UP -> {
                val ok = scrollScreen(forward = false)
                ok to if (ok) "Scrolled up" else "Scroll up failed"
            }
            AutonomousActionType.SWIPE_LEFT -> {
                val ok = performHorizontalSwipe(left = true)
                ok to if (ok) "Swiped left" else "Swipe left failed"
            }
            AutonomousActionType.SWIPE_RIGHT -> {
                val ok = performHorizontalSwipe(left = false)
                ok to if (ok) "Swiped right" else "Swipe right failed"
            }
            AutonomousActionType.PRESS_BACK -> {
                val ok = performBack()
                ok to if (ok) "Pressed Back" else "Back failed"
            }
            AutonomousActionType.PRESS_HOME -> {
                val ok = performHome()
                ok to if (ok) "Went Home" else "Home failed"
            }
            AutonomousActionType.OPEN_RECENTS -> {
                val ok = performRecents()
                ok to if (ok) "Opened Recent Apps" else "Recents failed"
            }
            AutonomousActionType.OPEN_NOTIFICATIONS -> {
                val ok = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                ok to if (ok) "Opened Notification shade" else "Notifications failed"
            }
            AutonomousActionType.PRESS_ENTER -> {
                val ok = pressEnterOnFocused()
                ok to if (ok) "Pressed Enter/Search" else "IME Enter unavailable"
            }
            AutonomousActionType.WAIT -> true to "Waited for screen to update"
            AutonomousActionType.PLAY_STORE_SEARCH -> {
                val res = executor.searchPlayStore(next.value.ifBlank { next.target })
                res.success to res.message
            }
            AutonomousActionType.OPEN_APP -> runExecutorStep(executor, PilotActionType.OPEN_APP, next)
            AutonomousActionType.WEB_SEARCH -> runExecutorStep(executor, PilotActionType.WEB_SEARCH, next)
            AutonomousActionType.OPEN_URL -> runExecutorStep(executor, PilotActionType.OPEN_URL, next)
            AutonomousActionType.OPEN_MAPS -> runExecutorStep(executor, PilotActionType.OPEN_MAPS, next)
            AutonomousActionType.SET_ALARM -> runExecutorStep(executor, PilotActionType.SET_ALARM, next)
            AutonomousActionType.SET_TIMER -> runExecutorStep(executor, PilotActionType.SET_TIMER, next)
            AutonomousActionType.OPEN_SETTINGS -> runExecutorStep(executor, PilotActionType.OPEN_SETTINGS, next)
            AutonomousActionType.DRAFT_SMS -> runExecutorStep(executor, PilotActionType.DRAFT_SMS, next)
            AutonomousActionType.DIAL_NUMBER -> runExecutorStep(executor, PilotActionType.DIAL_NUMBER, next)
            AutonomousActionType.DONE, AutonomousActionType.ASK_USER -> true to next.spokenNote
        }
    }

    /**
     * Captures the live screen via AccessibilityService.takeScreenshot (Android 11+) and compresses it
     * to a lightweight JPEG (~35-70KB) so Gemini Vision sees exactly what's on screen before every step.
     */
    private suspend fun captureScreenJpegBytes(
        drawGrid: Boolean = true,
        updateDiff: Boolean = false,
    ): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            floatingController?.setPillTemporarilyHidden(true)
            delay(55L)
            val rawResult = withTimeoutOrNull(2500L) {
                suspendCancellableCoroutine<ScreenshotResult?> { cont ->
                    try {
                        takeScreenshot(
                            Display.DEFAULT_DISPLAY,
                            mainExecutor,
                            object : TakeScreenshotCallback {
                                override fun onSuccess(screenshot: ScreenshotResult) {
                                    if (cont.isActive) cont.resume(screenshot)
                                }

                                override fun onFailure(errorCode: Int) {
                                    Log.w(TAG, "takeScreenshot failed with code=$errorCode")
                                    if (cont.isActive) cont.resume(null)
                                }
                            },
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "takeScreenshot threw", e)
                        if (cont.isActive) cont.resume(null)
                    }
                }
            } ?: return null

            withContext(Dispatchers.Default) {
                val hwBuffer = rawResult.hardwareBuffer
                try {
                    val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, rawResult.colorSpace)
                        ?: return@withContext null
                    val softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, drawGrid)
                    hwBitmap.recycle()
                    if (softBitmap == null) return@withContext null

                    val activePkgNow = _currentPackage.value
                    val needsSharpVision = lastScreenWasSparse ||
                        activePkgNow == "com.facebook.lite" ||
                        activePkgNow == "com.facebook.mlite"
                    val maxW = if (needsSharpVision) 880 else 720
                    val jpegQuality = if (needsSharpVision) 74 else 66
                    val scaled = if (softBitmap.width > maxW) {
                        val ratio = maxW.toFloat() / softBitmap.width.toFloat()
                        val targetH = (softBitmap.height * ratio).toInt().coerceAtLeast(1)
                        val resized = Bitmap.createScaledBitmap(softBitmap, maxW, targetH, true)
                        if (resized !== softBitmap) softBitmap.recycle()
                        if (drawGrid && !resized.isMutable) {
                            resized.copy(Bitmap.Config.ARGB_8888, true).also { resized.recycle() }
                        } else {
                            resized
                        }
                    } else {
                        if (drawGrid && !softBitmap.isMutable) {
                            softBitmap.copy(Bitmap.Config.ARGB_8888, true).also { softBitmap.recycle() }
                        } else {
                            softBitmap
                        }
                    }

                    // 1. Compute perceptual luminance fingerprint BEFORE drawing the grid overlay
                    if (updateDiff) {
                        val fp = computeFrameFingerprint(scaled)
                        val prev = lastFrameFingerprint
                        lastVisualDiffFraction = if (prev != null && prev.size == fp.size) {
                            computeVisualDiffFraction(prev, fp)
                        } else {
                            1f
                        }
                        lastFrameFingerprint = fp
                    }

                    // 2. Draw subtle 10% cyan coordinate grid overlay for Vision AI ONLY (never shown on screen)
                    if (drawGrid && scaled.isMutable) {
                        drawCoordinateGrid(scaled)
                    }

                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
                    scaled.recycle()
                    out.toByteArray()
                } catch (e: Exception) {
                    Log.w(TAG, "Screenshot JPEG encoding failed", e)
                    null
                } finally {
                    try {
                        hwBuffer.close()
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "captureScreenJpegBytes error", e)
            null
        } finally {
            floatingController?.setPillTemporarilyHidden(false)
        }
    }

    private fun computeFrameFingerprint(bitmap: Bitmap): IntArray {
        val cols = 16
        val rows = 28
        val small = Bitmap.createScaledBitmap(bitmap, cols, rows, true)
        val pixels = IntArray(cols * rows)
        small.getPixels(pixels, 0, cols, 0, 0, cols, rows)
        if (small !== bitmap) small.recycle()
        return IntArray(pixels.size) { i ->
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            (r * 299 + g * 587 + b * 114) / 1000
        }
    }

    private fun computeVisualDiffFraction(prev: IntArray, curr: IntArray): Float {
        if (prev.isEmpty() || prev.size != curr.size) return 1f
        var changedCount = 0
        for (i in prev.indices) {
            if (kotlin.math.abs(prev[i] - curr[i]) >= 14) {
                changedCount++
            }
        }
        return changedCount.toFloat() / prev.size.toFloat()
    }

    private fun drawCoordinateGrid(bitmap: Bitmap) {
        val canvas = Canvas(bitmap)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()

        val minorLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(68, 24, 242, 178) // subtle phantom mint-cyan
            strokeWidth = (w / 480f).coerceIn(1f, 2f)
        }
        val majorLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(115, 24, 242, 178)
            strokeWidth = (w / 340f).coerceIn(1.5f, 2.8f)
        }
        val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, 8, 12, 20)
        }
        val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 168, 255, 232)
            textSize = (w * 0.024f).coerceIn(14f, 24f)
            isFakeBoldText = true
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(135, 24, 242, 178)
        }

        val fm = labelText.fontMetrics
        val textH = fm.descent - fm.ascent

        for (step in 1..9) {
            val pct = step * 10
            val frac = pct / 100f
            val x = w * frac
            val y = h * frac
            val linePaint = if (step % 2 == 0) majorLine else minorLine

            canvas.drawLine(x, 0f, x, h, linePaint)
            canvas.drawLine(0f, y, w, y, linePaint)

            // Top X tick label
            val xLabel = "$pct"
            val xLw = labelText.measureText(xLabel)
            val xPad = 4f
            val topRect = RectF(x - xLw / 2f - xPad, 4f, x + xLw / 2f + xPad, textH + 8f)
            canvas.drawRoundRect(topRect, 5f, 5f, pillBg)
            canvas.drawText(xLabel, x - xLw / 2f, 6f - fm.ascent, labelText)

            // Left Y tick label
            val yLabel = "$pct"
            val yLw = labelText.measureText(yLabel)
            val leftRect = RectF(4f, y - textH / 2f - 2f, yLw + 12f, y + textH / 2f + 2f)
            canvas.drawRoundRect(leftRect, 5f, 5f, pillBg)
            canvas.drawText(yLabel, 8f, y - textH / 2f - fm.ascent, labelText)
        }

        // Subtle intersection dots every 20%
        val dotR = (w / 240f).coerceIn(2f, 3.8f)
        for (xi in 2..8 step 2) {
            for (yi in 2..8 step 2) {
                canvas.drawCircle(w * (xi / 10f), h * (yi / 10f), dotR, dotPaint)
            }
        }
    }

    private fun runExecutorStep(
        executor: AgentActionExecutor,
        type: PilotActionType,
        next: NextAutonomousAction,
    ): Pair<Boolean, String> {
        val step = PilotStep(
            id = 0,
            type = type,
            title = next.statusLabel,
            target = next.target,
            value = next.value,
        )
        val res = executor.execute(step)
        return res.success to res.message
    }

    private fun schedulePillHide(delayMs: Long) {
        hidePillJob?.cancel()
        hidePillJob = serviceScope?.launch {
            delay(delayMs)
            if (!_autonomousState.value.isRunning && !_autonomousState.value.isVoiceListening) {
                floatingController?.hideStatusPill()
            }
        }
    }

    // --- Live Node Tree Snapshotting ---

    /**
     * Returns true physical display dimensions matching getBoundsInScreen(),
     * takeScreenshot(), and dispatchGesture() — avoiding status/nav bar Y-offset drift.
     */
    private fun getRealScreenSize(): Pair<Int, Int> {
        return try {
            val wm = getSystemService(WINDOW_SERVICE) as? WindowManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
                val b = wm.maximumWindowMetrics.bounds
                if (b.width() > 0 && b.height() > 0) {
                    return b.width() to b.height()
                }
            }
            @Suppress("DEPRECATION")
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm?.defaultDisplay?.getRealMetrics(dm)
            if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                dm.widthPixels to dm.heightPixels
            } else {
                val fallback = resources.displayMetrics
                fallback.widthPixels.coerceAtLeast(1) to fallback.heightPixels.coerceAtLeast(1)
            }
        } catch (_: Exception) {
            val fallback = resources.displayMetrics
            fallback.widthPixels.coerceAtLeast(1) to fallback.heightPixels.coerceAtLeast(1)
        }
    }

    fun readRichScreenSnapshot(maxNodes: Int = 100): List<ScreenNodeSnapshot> {
        val root = rootInActiveWindow ?: return emptyList()
        val (screenW, screenH) = getRealScreenSize()
        val rawCandidates = mutableListOf<ScreenNodeSnapshot>()
        val seenKeys = mutableSetOf<String>()
        val counter = intArrayOf(1)
        // Collect generously first so top/bottom nav bars and clickable controls
        // are NEVER crowded out by Facebook/Instagram feed text nodes.
        collectSnapshots(root, rawCandidates, seenKeys, counter, maxCandidates = 260, screenW = screenW, screenH = screenH)
        if (rawCandidates.isEmpty()) return emptyList()

        val ranked = rawCandidates.sortedWith(
            compareBy<ScreenNodeSnapshot> { s ->
                val cyFrac = s.bounds.exactCenterY() / screenH.toFloat()
                val inChromeBar = cyFrac < 0.16f || cyFrac > 0.85f
                when {
                    s.isEditable -> 0 // Search bars & message composers ALWAYS first
                    inChromeBar && s.isClickable -> 1 // Top/bottom nav icons (Messenger, Search, Back, Tabs)
                    s.isClickable && s.label.isNotBlank() -> 2 // Labeled buttons & chat rows
                    s.isClickable -> 3 // Icon-only clickable controls
                    s.isScrollable -> 4
                    inChromeBar && s.label.isNotBlank() -> 5 // Header titles (active chat name!)
                    else -> 6 // Passive mid-screen feed post text last
                }
            }.thenBy { it.bounds.top }.thenBy { it.bounds.left },
        )

        val passiveLimit = (maxNodes * 0.25f).toInt().coerceAtLeast(12)
        var passiveCount = 0
        val selected = mutableListOf<ScreenNodeSnapshot>()
        for (item in ranked) {
            if (selected.size >= maxNodes) break
            val isPassiveMid = !item.isClickable && !item.isEditable && !item.isScrollable &&
                (item.bounds.exactCenterY() / screenH.toFloat()) in 0.16f..0.85f
            if (isPassiveMid) {
                if (passiveCount >= passiveLimit) continue
                passiveCount++
            }
            selected.add(item)
        }

        // Re-order visually top-to-bottom and assign clean sequential IDs 1..N
        return selected
            .sortedWith(compareBy<ScreenNodeSnapshot> { it.bounds.top / 48 }.thenBy { it.bounds.left })
            .mapIndexed { idx, snap -> snap.copy(id = idx + 1) }
    }

    private fun formatSnapshotsForPrompt(snapshots: List<ScreenNodeSnapshot>): String {
        if (snapshots.isEmpty()) return "(No readable interactive elements on screen.)"
        val (realW, realH) = getRealScreenSize()
        val w = realW.coerceAtLeast(1).toFloat()
        val h = realH.coerceAtLeast(1).toFloat()
        return snapshots.joinToString("\n") { s ->
            val flags = buildList {
                if (s.isClickable) add("click")
                if (s.isEditable) add("edit")
                if (s.isScrollable) add("scroll")
                if (s.isFocused) add("focused")
                if (s.isSelected) add("selected")
                if (s.isChecked) add("checked")
                if (s.isPassword) add("PWD")
            }.joinToString(",").ifEmpty { "info" }
            val idTag = if (s.viewId.isNotBlank()) " #${s.viewId}" else ""
            val cxPct = ((s.bounds.exactCenterX() / w) * 100).toInt().coerceIn(0, 100)
            val cyPct = ((s.bounds.exactCenterY() / h) * 100).toInt().coerceIn(0, 100)
            val zone = when {
                cyPct < 16 -> "TOP"
                cyPct > 85 -> "BOT"
                else -> "MID"
            }
            "${s.id} [$zone] | ${s.className}$idTag | $flags | \"${s.label}\" | (${cxPct}%,${cyPct}%)"
        }
    }

    private fun collectSnapshots(
        node: AccessibilityNodeInfo,
        out: MutableList<ScreenNodeSnapshot>,
        seenKeys: MutableSet<String>,
        counter: IntArray,
        maxCandidates: Int,
        screenW: Int,
        screenH: Int,
    ) {
        if (out.size >= maxCandidates) return
        // Skip hidden / off-screen / behind-tab ViewPager nodes (huge fix for Facebook!)
        if (!node.isVisibleToUser) return

        val rect = Rect()
        node.getBoundsInScreen(rect)

        val visibleOnScreen = !rect.isEmpty &&
            rect.width() > 8 &&
            rect.height() > 8 &&
            rect.bottom > 0 &&
            rect.top < screenH &&
            rect.right > 0 &&
            rect.left < screenW &&
            // Skip gigantic full-screen root wrappers that add zero targeting value
            !(rect.width() >= screenW * 0.96f && rect.height() >= screenH * 0.88f && !node.isScrollable && !node.isEditable)

        if (visibleOnScreen) {
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString()?.trim().orEmpty()
            } else {
                ""
            }
            val rawViewId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()
                .takeIf { it.isNotEmpty() && !it.startsWith("layout") && !it.startsWith("container") && !it.startsWith("content") }
                .orEmpty()
            val viewIdHint = if (node.isClickable || node.isEditable) rawViewId else ""
            val label = text.ifEmpty { desc.ifEmpty { hint.ifEmpty { viewIdHint } } }.take(72)

            val cyFrac = rect.exactCenterY() / screenH.toFloat()
            val isTopBottomIcon = (cyFrac < 0.16f || cyFrac > 0.85f) && node.isClickable && rect.width() < screenW * 0.4f
            // Keep labeled elements, editable inputs, scrollable views, leaf clickables, AND top/bottom nav icon wrappers
            val isWorthKeeping = label.isNotEmpty() ||
                node.isEditable ||
                node.isScrollable ||
                isTopBottomIcon ||
                (node.isClickable && node.childCount == 0)

            if (isWorthKeeping) {
                val shortClass = node.className?.toString()?.substringAfterLast('.') ?: "View"
                val dedupKey = "$label|$shortClass|${rect.centerX() / 20}|${rect.centerY() / 20}"
                if (seenKeys.add(dedupKey)) {
                    out.add(
                        ScreenNodeSnapshot(
                            id = counter[0]++,
                            className = shortClass,
                            label = label,
                            viewId = if (node.isClickable || node.isEditable) rawViewId.take(28) else "",
                            isClickable = node.isClickable,
                            isEditable = node.isEditable,
                            isScrollable = node.isScrollable,
                            isFocused = node.isFocused || node.isAccessibilityFocused,
                            isSelected = node.isSelected,
                            isChecked = node.isChecked,
                            isPassword = node.isPassword,
                            bounds = Rect(rect),
                        ),
                    )
                }
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectSnapshots(child, out, seenKeys, counter, maxCandidates, screenW, screenH)
            if (out.size >= maxCandidates) break
        }
    }

    // --- Direct Actions (with live cyan target cursor feedback) ---

    fun readVisibleScreenSummary(maxItems: Int = 35): String {
        val snapshots = readRichScreenSnapshot(maxItems)
        if (snapshots.isEmpty()) {
            return "Active package: ${_currentPackage.value.ifBlank { "unknown" }} (no readable text nodes)."
        }
        val labels = snapshots.mapNotNull { it.label.takeIf { l -> l.isNotBlank() } }.distinct()
        return "Package: ${_currentPackage.value}\nVisible elements: ${labels.joinToString(" | ")}"
    }

    private fun clickNodeByBoundsOrLabel(snapshot: ScreenNodeSnapshot): Boolean {
        val root = rootInActiveWindow
        if (root != null) {
            val matched = findNodeBySnapshot(root, snapshot)
            if (matched != null && clickNodeOrParent(matched)) {
                return true
            }
        }
        // Directly tap the exact physical center of the chosen element.
        // Avoid blind clickByText(label) here so we NEVER accidentally click a random post with the same word!
        val (realW, realH) = getRealScreenSize()
        return tapCoordinatesPercent(
            snapshot.bounds.exactCenterX() / realW.toFloat(),
            snapshot.bounds.exactCenterY() / realH.toFloat(),
        )
    }

    private suspend fun typeIntoNodeByBounds(
        snapshot: ScreenNodeSnapshot,
        textToType: String,
        pressEnter: Boolean,
    ): Boolean {
        val (realW, realH) = getRealScreenSize()
        val root = rootInActiveWindow ?: return false
        var target = findNodeBySnapshot(root, snapshot)
        if (target == null || !target.isEditable) {
            target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?: findFirstEditable(root)
        }
        if (target != null) {
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } else {
            // Tap the box coordinates directly so Messenger/WhatsApp/Facebook spawns the input focus
            tapCoordinatesPercent(
                snapshot.bounds.exactCenterX() / realW.toFloat(),
                snapshot.bounds.exactCenterY() / realH.toFloat(),
            )
        }
        delay(220L)

        // Refresh window after focus so ACTION_SET_TEXT targets the active edit buffer
        val refreshedRoot = rootInActiveWindow ?: return false
        val focused = refreshedRoot.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findNodeBySnapshot(refreshedRoot, snapshot)?.takeIf { it.isEditable }
            ?: findFirstEditable(refreshedRoot)
            ?: return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType)
        }
        var ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) {
            // Clipboard paste fallback for stubborn apps (Facebook/Messenger/WebView inputs)
            ok = pasteViaClipboard(focused, textToType)
        }
        if (pressEnter && ok && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            delay(80L)
            focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return ok
    }

    private fun pasteViaClipboard(node: AccessibilityNodeInfo, text: String): Boolean {
        return try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
            cm.setPrimaryClip(ClipData.newPlainText("bhai_v4_input", text))
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } catch (_: Exception) {
            false
        }
    }

    fun clickByText(targetText: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val query = targetText.trim()
        if (query.isEmpty()) return false

        val matches = root.findAccessibilityNodeInfosByText(query)
        var node: AccessibilityNodeInfo? = matches.firstOrNull()
        if (node == null) {
            node = findNodeByContentDescription(root, query)
        }
        if (node != null) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (!rect.isEmpty) {
                floatingController?.flashTargetCursor(rect.exactCenterX(), rect.exactCenterY())
            }
            return clickNodeOrParent(node)
        }
        return false
    }

    fun typeIntoField(hintOrLabel: String, textToType: String, pressEnter: Boolean = false): Boolean {
        val root = rootInActiveWindow ?: return false
        var target: AccessibilityNodeInfo? = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (target == null && hintOrLabel.isNotBlank()) {
            target = findEditableMatching(root, hintOrLabel.trim())
        }
        if (target == null) {
            target = findFirstEditable(root)
        }
        if (target == null) return false

        val rect = Rect()
        target.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            floatingController?.flashTargetCursor(rect.exactCenterX(), rect.exactCenterY())
        }

        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType)
        }
        var ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) {
            ok = pasteViaClipboard(target, textToType)
        }
        if (pressEnter && ok && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return ok
    }

    fun pressEnterOnFocused(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditable(root)
            ?: return false
        return focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }

    fun scrollScreen(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findScrollableNode(root)
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return scrollable?.performAction(action) ?: performFallbackSwipe(forward)
    }

    fun tapCoordinatesPercent(xPercent: Float, yPercent: Float): Boolean {
        val (realW, realH) = getRealScreenSize()
        val x = xPercent.coerceIn(0.02f, 0.98f) * realW
        val y = yPercent.coerceIn(0.02f, 0.98f) * realH
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun performBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun performHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun performRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    private fun longPressPx(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 720L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun dragGesturePx(sx: Float, sy: Float, ex: Float, ey: Float): Boolean {
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 480L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun performHorizontalSwipe(left: Boolean): Boolean {
        val (realW, realH) = getRealScreenSize()
        val midY = realH * 0.5f
        val startX = realW * if (left) 0.82f else 0.18f
        val endX = realW * if (left) 0.18f else 0.82f
        return dragGesturePx(startX, midY, endX, midY)
    }

    private fun copyFocusedTextToClipboard(): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root)
        val txt = focused?.text?.toString()?.takeIf { it.isNotBlank() } ?: return false
        val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        cm.setPrimaryClip(ClipData.newPlainText("bhai_copy", txt))
        return true
    }

    private fun pasteClipboardIntoFocused(): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root) ?: return false
        return target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    private fun performFallbackSwipe(forward: Boolean): Boolean {
        val (realW, realH) = getRealScreenSize()
        val midX = realW * 0.5f
        val startY = realH * if (forward) 0.72f else 0.30f
        val endY = realH * if (forward) 0.28f else 0.72f
        val path = Path().apply {
            moveTo(midX, startY)
            lineTo(midX, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 320))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 6) {
            if (current.isClickable) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
            depth++
        }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (!bounds.isEmpty) {
            val (realW, realH) = getRealScreenSize()
            return tapCoordinatesPercent(
                bounds.exactCenterX() / realW.toFloat(),
                bounds.exactCenterY() / realH.toFloat(),
            )
        }
        return false
    }

    /**
     * Scores candidate nodes by bounds match, className, label, and interactivity
     * so we click the exact intended button instead of a passive sibling wrapper.
     */
    private fun findNodeBySnapshot(root: AccessibilityNodeInfo, snapshot: ScreenNodeSnapshot): AccessibilityNodeInfo? {
        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = 0
        val targetRect = snapshot.bounds
        val tol = 8

        fun visit(node: AccessibilityNodeInfo) {
            if (!node.isVisibleToUser) return
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val boundsExact = rect == targetRect
            val boundsClose = !rect.isEmpty &&
                kotlin.math.abs(rect.left - targetRect.left) <= tol &&
                kotlin.math.abs(rect.top - targetRect.top) <= tol &&
                kotlin.math.abs(rect.right - targetRect.right) <= tol &&
                kotlin.math.abs(rect.bottom - targetRect.bottom) <= tol

            if (boundsExact || boundsClose) {
                var score = if (boundsExact) 10 else 6
                val shortClass = node.className?.toString()?.substringAfterLast('.') ?: ""
                if (shortClass == snapshot.className) score += 4
                if (node.isClickable == snapshot.isClickable) score += 3
                if (node.isEditable && snapshot.isEditable) score += 5
                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                if (snapshot.label.isNotBlank() && (text.startsWith(snapshot.label) || desc.startsWith(snapshot.label))) {
                    score += 6
                }
                if (score > bestScore) {
                    bestScore = score
                    bestNode = node
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                visit(child)
            }
        }
        visit(root)
        return bestNode
    }

    private fun findNodeByContentDescription(node: AccessibilityNodeInfo, query: String): AccessibilityNodeInfo? {
        val desc = node.contentDescription?.toString()
        if (desc != null && desc.contains(query, ignoreCase = true)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findNodeByContentDescription(child, query)
            if (found != null) return found
        }
        return null
    }

    private fun findEditableMatching(node: AccessibilityNodeInfo, query: String): AccessibilityNodeInfo? {
        if (node.isEditable) {
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString().orEmpty()
            } else ""
            val desc = node.contentDescription?.toString().orEmpty()
            val text = node.text?.toString().orEmpty()
            if (hint.contains(query, true) || desc.contains(query, true) || text.contains(query, true)) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findEditableMatching(child, query)
            if (found != null) return found
        }
        return null
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstEditable(child)
            if (found != null) return found
        }
        return null
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findScrollableNode(child)
            if (found != null) return found
        }
        return null
    }

    companion object {
        @Volatile
        var instance: BhaiAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _currentPackage = MutableStateFlow("")
        val currentPackage: StateFlow<String> = _currentPackage.asStateFlow()

        private val _autonomousState = MutableStateFlow(AutonomousUiState())
        val autonomousState: StateFlow<AutonomousUiState> = _autonomousState.asStateFlow()

        fun isEnabledInSettings(context: Context): Boolean {
            if (instance != null) return true
            val app = context.applicationContext ?: context
            // 1. Check AccessibilityManager active service list (most reliable when bound/binding)
            try {
                val am = app.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                val enabledList = am?.getEnabledAccessibilityServiceList(
                    android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK,
                ).orEmpty()
                if (enabledList.any { it.resolveInfo?.serviceInfo?.packageName == app.packageName }) {
                    return true
                }
            } catch (_: Exception) {
            }
            // 2. Check Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES directly (survives process restarts)
            return try {
                val setting = Settings.Secure.getString(
                    app.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                ).orEmpty()
                if (setting.isBlank()) return false
                val targetName = "${app.packageName}/${BhaiAccessibilityService::class.java.name}"
                val shortName = "${app.packageName}/.service.BhaiAccessibilityService"
                val splitter = TextUtils.SimpleStringSplitter(':').apply { setString(setting) }
                var found = false
                while (splitter.hasNext()) {
                    val entry = splitter.next()
                    if (entry.equals(targetName, ignoreCase = true) ||
                        entry.equals(shortName, ignoreCase = true) ||
                        entry.startsWith("${app.packageName}/", ignoreCase = true)
                    ) {
                        found = true
                        break
                    }
                }
                found
            } catch (_: Exception) {
                false
            }
        }

        fun refreshConnectionState(context: Context): Boolean {
            val enabled = isEnabledInSettings(context)
            _isConnected.value = enabled
            return enabled
        }

        fun readFloatingOrbPref(context: Context): Boolean {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_FLOATING_ORB, true)
        }

        fun setFloatingOrbEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_FLOATING_ORB, enabled)
                .apply()
            _autonomousState.value = _autonomousState.value.copy(floatingOrbEnabled = enabled)
            instance?.applyFloatingOrbVisibility(enabled)
        }
    }
}
