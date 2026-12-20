package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.data.ai.PilotStep
import com.example.data.ai.PilotStepStatus
import com.example.data.ai.ScreenGuideResult
import com.example.data.ai.UniversalAiConfig
import com.example.data.ai.UniversalAiNormalizer
import com.example.data.local.MissionHistoryEntry
import com.example.data.local.MissionSpeedPreset
import com.example.data.local.SkydiveRoutine
import com.example.data.local.V4Settings
import com.example.service.AutonomousLogEntry
import com.example.service.AutonomousUiState
import com.example.service.OrbApprovalDecision
import com.example.service.VoiceEngineState
import com.example.service.VoiceLang
import com.example.ui.components.AuroraBackdrop
import com.example.ui.components.PilotSetupChecklistCard
import com.example.ui.components.SkydiveRoutinesCard
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.v2GradientBorder
import com.example.viewmodel.ApprovalDecision
import com.example.viewmodel.PilotPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class PilotPreset(
    val label: String,
    val subtitle: String,
    val command: String,
    val icon: ImageVector,
)

private val BENTO_PRESETS = listOf(
    PilotPreset(
        label = "Install App",
        subtitle = "Play Store step-by-step",
        command = "Open Play Store, search for Telegram, and install it step by step watching the screen",
        icon = Icons.Outlined.Search,
    ),
    PilotPreset(
        label = "FB Account",
        subtitle = "Guided signup + OTP pause",
        command = "Open Facebook and start creating a new account step by step, pausing for my personal details, password, and OTP",
        icon = Icons.Outlined.TouchApp,
    ),
    PilotPreset(
        label = "FB Msg Reply",
        subtitle = "Read & pause before send",
        command = "Open Facebook, go to Messages, read the latest unread message, draft a polite reply, and pause before sending",
        icon = Icons.Default.AutoAwesome,
    ),
    PilotPreset(
        label = "Screen Doctor",
        subtitle = "Read & explain next tap",
        command = "Read what is currently on my screen and tell me the best next action",
        icon = Icons.Outlined.Visibility,
    ),
)

private val SECONDARY_PRESETS = listOf(
    PilotPreset("YouTube Lofi", "", "Open YouTube and search for Bangla lofi songs", Icons.Outlined.OpenInNew),
    PilotPreset("7 AM Alarm", "", "Set an alarm for 7:00 AM labeled Morning", Icons.Outlined.Alarm),
    PilotPreset("Wi-Fi Settings", "", "Open Wi-Fi settings", Icons.Outlined.Settings),
    PilotPreset("Maps Dhaka", "", "Open Maps and find Dhaka", Icons.Outlined.Map),
)

@Composable
fun PilotScreen(
    pilotPhase: PilotPhase,
    pilotSummary: String,
    pilotStatusText: String,
    pilotCommand: String,
    pilotSteps: List<PilotStep>,
    pendingApprovalStep: PilotStep?,
    hasAccessibility: Boolean,
    autonomousState: AutonomousUiState,
    guideImageUri: Uri?,
    guideGoal: String,
    guideResult: ScreenGuideResult?,
    isGuiding: Boolean,
    // v2.0 Telemetry, Speed Budget & History
    universalAiConfig: UniversalAiConfig,
    missionHistory: List<MissionHistoryEntry>,
    missionSpeedPreset: MissionSpeedPreset,
    // v4.0 Phantom controls, Screen Read/Write, Setup Checks & Skydive A-Z Routines
    v4Settings: V4Settings,
    routines: List<SkydiveRoutine>,
    connectedAppsCount: Int,
    screenReadSnapshot: String,
    hasMicrophone: Boolean,
    batteryUnrestricted: Boolean,
    notificationAccessEnabled: Boolean,
    // Inline Skydive Live Voice state
    voiceState: VoiceEngineState,
    voiceRms: Float,
    voiceSpeechDurationSec: Float,
    voicePartialTranscript: String,
    handsFreeEnabled: Boolean,
    voiceSessionActive: Boolean,
    voiceLang: VoiceLang,
    onStartLiveVoice: () -> Unit,
    onStopLiveVoice: () -> Unit,
    onRequestMicrophone: () -> Unit,
    onToggleHandsFree: () -> Unit,
    onCycleVoiceLang: () -> Unit,
    onToggleFloatingOrb: (Boolean) -> Unit,
    onToggleStealth: (Boolean) -> Unit,
    onToggleDirectAutoSend: (Boolean) -> Unit,
    onReadActiveScreen: () -> Unit,
    onWriteActiveScreen: (String, Boolean) -> Unit,
    onPauseResumeAutonomous: () -> Unit,
    onSteerAutonomous: (String) -> Unit,
    onStartLiveGuide: (String) -> Unit,
    onDismissLiveGuide: () -> Unit,
    onRunRoutine: (SkydiveRoutine) -> Unit,
    onSaveRoutine: (String, String, String, String) -> Unit,
    onDeleteRoutine: (Long) -> Unit,
    onStopAutonomous: () -> Unit,
    onAutonomousApproval: (OrbApprovalDecision) -> Unit,
    onCommandChange: (String) -> Unit,
    onRunCommand: (String?) -> Unit,
    onStopPilot: () -> Unit,
    onApprovalDecision: (ApprovalDecision) -> Unit,
    onPickGuideImage: (Uri?) -> Unit,
    onGuideGoalChange: (String) -> Unit,
    onAnalyzeScreenshot: () -> Unit,
    onSpeakText: (String) -> Unit,
    onSelectSpeedPreset: (MissionSpeedPreset) -> Unit,
    onClearMissionHistory: () -> Unit,
    onOpenAiSettings: () -> Unit,
) {
    val context = LocalContext.current
    var showAccessDialog by remember { mutableStateOf(false) }
    var highlightedStep by remember { mutableIntStateOf(1) }
    var showMoreShortcuts by remember { mutableStateOf(false) }
    var showRoutinesSection by remember { mutableStateOf(false) }
    var showReadWriteSection by remember { mutableStateOf(false) }
    var showScreenshotGuideSection by remember { mutableStateOf(false) }

    val guidePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onPickGuideImage(uri)
        }
    }

    val isBusy = pilotPhase == PilotPhase.PLANNING ||
        pilotPhase == PilotPhase.EXECUTING ||
        pilotPhase == PilotPhase.SAFETY_PAUSE ||
        autonomousState.isRunning ||
        autonomousState.awaitingApproval
    val isListening = voiceState == VoiceEngineState.LISTENING ||
        voiceState == VoiceEngineState.USER_SPEAKING
    val isSpeaking = voiceState == VoiceEngineState.SPEAKING

    val detectedProvider = remember(universalAiConfig) {
        UniversalAiNormalizer.detectProvider(
            selected = universalAiConfig.selectedProvider,
            sanitizedKey = UniversalAiNormalizer.sanitizeApiKey(universalAiConfig.apiKey),
            rawCustomUrl = universalAiConfig.customBaseUrl,
        )
    }

    AuroraBackdrop {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top Hyperion v2.0 HUD Header
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 820.dp)
                        .align(Alignment.CenterHorizontally)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "BHAI PILOT",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            StatusPillBadge(
                                text = if (voiceSessionActive) "LIVE" else if (v4Settings.zeroRetentionMode) "PRIVATE" else "v4.0",
                                accentColor = if (isListening || v4Settings.zeroRetentionMode) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.primary,
                                showDot = isBusy || voiceSessionActive,
                            )
                        }
                        Text(
                            text = "Phantom Edition • $connectedAppsCount apps connected",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onToggleFloatingOrb(!autonomousState.floatingOrbEnabled) }
                                .testTag("header_orb_toggle")
                                .padding(horizontal = 2.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            StatusPillBadge(
                                text = if (autonomousState.floatingOrbEnabled) "ORB ON" else "ORB OFF",
                                accentColor = if (autonomousState.floatingOrbEnabled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                showDot = autonomousState.floatingOrbEnabled && hasAccessibility,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { showAccessDialog = true }
                                .testTag("accessibility_status_button")
                                .padding(horizontal = 2.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            StatusPillBadge(
                                text = if (hasAccessibility) "PILOT ON" else "ENABLE",
                                accentColor = if (hasAccessibility) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.secondary,
                                showDot = hasAccessibility,
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 820.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // v2.0 Live Telemetry HUD Strip
                item {
                    V2TelemetryStrip(
                        aiTitle = if (universalAiConfig.apiKey.isBlank()) "HELIUM" else detectedProvider.shortBadge,
                        aiSub = when {
                            universalAiConfig.apiKey.isBlank() -> "Free-tier • Auto"
                            universalAiConfig.lastLatencyMs > 0L -> "${universalAiConfig.lastLatencyMs}ms fast"
                            else -> "Ready • Auto"
                        },
                        aiHasKey = universalAiConfig.apiKey.isNotBlank(),
                        orbEnabled = autonomousState.floatingOrbEnabled,
                        hasAccessibility = hasAccessibility,
                        onTapAi = onOpenAiSettings,
                        onTapOrb = { onToggleFloatingOrb(!autonomousState.floatingOrbEnabled) },
                        onTapAccess = { showAccessDialog = true },
                    )
                }

                // v4.0 Quick Controls Row
                item {
                    V4QuickControlsRow(
                        stealthMode = v4Settings.stealthMode,
                        directAutoSend = v4Settings.directAutoSend,
                        autoReplyEnabled = v4Settings.autoReplyEnabled,
                        onToggleStealth = { onToggleStealth(!v4Settings.stealthMode) },
                        onToggleDirectAutoSend = { onToggleDirectAutoSend(!v4Settings.directAutoSend) },
                        onOpenInboxBot = onOpenAiSettings,
                    )
                }

                // Guided One-Time Setup Checklist with Battery-Saver check (auto-collapses once ready)
                item {
                    PilotSetupChecklistCard(
                        hasAccessibility = hasAccessibility,
                        hasMicrophone = hasMicrophone,
                        batteryUnrestricted = batteryUnrestricted,
                        notificationAccessEnabled = notificationAccessEnabled,
                        onRequestMicrophone = onRequestMicrophone,
                        onOpenAccessibility = { showAccessDialog = true },
                    )
                }
            // Skydive Inline Live Voice Orb Cockpit
            item {
                SkydiveLiveVoiceCockpit(
                    phase = pilotPhase,
                    voiceState = voiceState,
                    rmsLevel = voiceRms,
                    speechDurationSec = voiceSpeechDurationSec,
                    partialTranscript = voicePartialTranscript,
                    handsFreeEnabled = handsFreeEnabled,
                    sessionActive = voiceSessionActive,
                    voiceLang = voiceLang,
                    summary = pilotSummary,
                    statusText = pilotStatusText,
                    onOrbTap = {
                        when {
                            voiceSessionActive && (voiceState == VoiceEngineState.LISTENING || voiceState == VoiceEngineState.USER_SPEAKING) ->
                                onStopLiveVoice()
                            isSpeaking || isBusy -> {
                                onStopPilot()
                                onStartLiveVoice()
                            }
                            else -> onStartLiveVoice()
                        }
                    },
                    onToggleHandsFree = onToggleHandsFree,
                    onCycleLang = onCycleVoiceLang,
                    onEndLiveSession = {
                        onStopLiveVoice()
                        onStopPilot()
                    },
                )
            }

            // Live Autonomous Floating Orb Loop Card (hidden in Stealth Mode unless user input is needed)
            item {
                val showFullLoopCard = (!v4Settings.stealthMode || autonomousState.awaitingUserInput) &&
                    (autonomousState.isRunning ||
                        autonomousState.awaitingApproval ||
                        autonomousState.logs.isNotEmpty())
                val showStealthPill = v4Settings.stealthMode &&
                    autonomousState.isRunning &&
                    !autonomousState.awaitingUserInput

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnimatedVisibility(visible = showStealthPill) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onToggleStealth(false) }
                                .testTag("stealth_running_pill"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.VisibilityOff,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "Stealth active • Tap to show steps",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = "Show",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = showFullLoopCard) {
                        AutonomousLiveLoopCard(
                            state = autonomousState,
                            onStop = onStopAutonomous,
                            onApproval = onAutonomousApproval,
                        )
                    }

                    // Skydive Live Co-Pilot Steering & Pause/Resume bar (always reachable mid-task!)
                    AnimatedVisibility(visible = autonomousState.isRunning || autonomousState.isGuideActive) {
                        SkydiveCoPilotBar(
                            isRunning = autonomousState.isRunning,
                            isPaused = autonomousState.isPaused,
                            isGuideActive = autonomousState.isGuideActive,
                            onPauseResume = onPauseResumeAutonomous,
                            onSteer = onSteerAutonomous,
                            onStop = if (autonomousState.isGuideActive) onDismissLiveGuide else onStopAutonomous,
                        )
                    }
                }
            }

            // Safety Pause Card (Human-in-the-Loop)
            item {
                AnimatedVisibility(visible = pendingApprovalStep != null) {
                    pendingApprovalStep?.let { step ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.8f)),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Shield,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                    Text(
                                        text = "Safety Pause — Confirm Action",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = "${step.title}\nTarget: ${step.target.ifBlank { "Device" }}${if (step.value.isNotBlank()) "\nValue: ${step.value}" else ""}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = { onApprovalDecision(ApprovalDecision.APPROVE) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("pilot_approve_button"),
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Approve")
                                    }
                                    OutlinedButton(
                                        onClick = { onApprovalDecision(ApprovalDecision.SKIP) },
                                    ) {
                                        Icon(Icons.Default.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(2.dp))
                                        Text("Skip")
                                    }
                                    OutlinedButton(
                                        onClick = { onApprovalDecision(ApprovalDecision.STOP) },
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = MaterialTheme.colorScheme.error,
                                        ),
                                    ) {
                                        Text("Stop")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Command Bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = pilotCommand,
                        onValueChange = onCommandChange,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pilot_command_input"),
                        placeholder = {
                            Text(
                                text = "Or type: \"Open YouTube\" or \"7 AM alarm\"…",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(
                            onGo = { if (!isBusy) onRunCommand(null) },
                        ),
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    if (isListening) onStopLiveVoice() else onStartLiveVoice()
                                },
                            ) {
                                Icon(
                                    imageVector = if (isListening) Icons.Default.GraphicEq else Icons.Outlined.Mic,
                                    contentDescription = if (isListening) "Listening live" else "Start live voice",
                                    tint = if (isListening) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                    )

                    FilledIconButton(
                        onClick = { if (isBusy) onStopPilot() else onRunCommand(null) },
                        enabled = isBusy || pilotCommand.isNotBlank(),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (isBusy) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary,
                            contentColor = if (isBusy) MaterialTheme.colorScheme.onError
                            else MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .size(50.dp)
                            .testTag("pilot_run_button"),
                    ) {
                        Icon(
                            imageVector = if (isBusy) Icons.Default.Stop else Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = if (isBusy) "Stop Pilot" else "Run Pilot",
                        )
                    }

                    if (!isBusy) {
                        FilledIconButton(
                            onClick = {
                                onStartLiveGuide(pilotCommand.ifBlank { "Show me the main buttons on this screen" })
                            },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f),
                                contentColor = MaterialTheme.colorScheme.tertiary,
                            ),
                            modifier = Modifier
                                .size(50.dp)
                                .testTag("pilot_live_guide_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.TouchApp,
                                contentDescription = "Live Guide Mode on screen",
                            )
                        }
                    }
                }
            }

            // 2x2 Bento Quick Command Grid (Clean primary quick actions)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BentoPresetTile(
                            preset = BENTO_PRESETS[0],
                            accent = MaterialTheme.colorScheme.primary,
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onCommandChange(BENTO_PRESETS[0].command)
                                onRunCommand(BENTO_PRESETS[0].command)
                            },
                        )
                        BentoPresetTile(
                            preset = BENTO_PRESETS[1],
                            accent = MaterialTheme.colorScheme.tertiary,
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onCommandChange(BENTO_PRESETS[1].command)
                                onRunCommand(BENTO_PRESETS[1].command)
                            },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BentoPresetTile(
                            preset = BENTO_PRESETS[2],
                            accent = MaterialTheme.colorScheme.secondary,
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onCommandChange(BENTO_PRESETS[2].command)
                                onRunCommand(BENTO_PRESETS[2].command)
                            },
                        )
                        BentoPresetTile(
                            preset = BENTO_PRESETS[3],
                            accent = MaterialTheme.colorScheme.primary,
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onCommandChange(BENTO_PRESETS[3].command)
                                onRunCommand(BENTO_PRESETS[3].command)
                            },
                        )
                    }
                }
            }

            // Live Action Execution Timeline (only when Stealth Mode is OFF)
            if (pilotSteps.isNotEmpty() && !v4Settings.stealthMode) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Live Action Timeline",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        StatusPillBadge(
                            text = "${pilotSteps.count { it.status == PilotStepStatus.DONE }}/${pilotSteps.size} DONE",
                            accentColor = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
                items(pilotSteps, key = { it.id }) { step ->
                    PilotStepRow(step = step)
                }
            }

            // Collapsible Tools Divider Label
            item {
                Text(
                    text = "TOOLS",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                )
            }

            // Collapsible: More Shortcuts & Step Budget
            item {
                CollapsibleToolSection(
                    title = "Step Budget & Shortcuts",
                    subtitle = "Limit: ${missionSpeedPreset.label} • ${SECONDARY_PRESETS.size} quick presets",
                    icon = Icons.Outlined.Speed,
                    expanded = showMoreShortcuts,
                    testTag = "section_shortcuts_toggle",
                    onToggle = { showMoreShortcuts = !showMoreShortcuts },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Step Budget",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.weight(1f))
                            MissionSpeedPreset.entries.forEach { preset ->
                                val selected = missionSpeedPreset == preset
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { onSelectSpeedPreset(preset) }
                                        .testTag("speed_preset_${preset.id}"),
                                ) {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(SECONDARY_PRESETS, key = { it.label }) { preset ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable(enabled = !isBusy) {
                                            onCommandChange(preset.command)
                                            onRunCommand(preset.command)
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = preset.icon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Collapsible: Routines & Recent Missions
            item {
                val historyCount = if (v4Settings.zeroRetentionMode) 0 else missionHistory.size
                CollapsibleToolSection(
                    title = "Routines & Recent Runs",
                    subtitle = "${routines.size} routines • $historyCount history",
                    icon = Icons.Outlined.Repeat,
                    expanded = showRoutinesSection,
                    testTag = "section_routines_toggle",
                    onToggle = { showRoutinesSection = !showRoutinesSection },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SkydiveRoutinesCard(
                            routines = routines,
                            lastCompletedGoal = autonomousState.lastCompletedGoal,
                            enabled = !isBusy,
                            onRunRoutine = onRunRoutine,
                            onSaveRoutine = onSaveRoutine,
                            onDeleteRoutine = onDeleteRoutine,
                        )
                        if (missionHistory.isNotEmpty() && !v4Settings.zeroRetentionMode) {
                            MissionHistoryCard(
                                entries = missionHistory.take(5),
                                enabled = !isBusy,
                                onReplay = { goal ->
                                    onCommandChange(goal)
                                    onRunCommand(goal)
                                },
                                onClear = onClearMissionHistory,
                            )
                        }
                    }
                }
            }

            // Collapsible: Screen Read & Write Console
            item {
                CollapsibleToolSection(
                    title = "Screen Read & Write",
                    subtitle = if (hasAccessibility) "Read live text or type directly into open apps" else "Needs Accessibility Pilot",
                    icon = Icons.Outlined.EditNote,
                    expanded = showReadWriteSection,
                    testTag = "section_read_write_toggle",
                    onToggle = { showReadWriteSection = !showReadWriteSection },
                ) {
                    ScreenReadWriteCard(
                        hasAccessibility = hasAccessibility,
                        snapshot = screenReadSnapshot,
                        onReadScreen = onReadActiveScreen,
                        onWriteScreen = onWriteActiveScreen,
                        onOpenAccessibility = { showAccessDialog = true },
                    )
                }
            }

            // Collapsible: Screenshot Visual Guide
            item {
                CollapsibleToolSection(
                    title = "Screenshot Guide",
                    subtitle = "Highlight tap targets on any picked screenshot",
                    icon = Icons.Outlined.TouchApp,
                    expanded = showScreenshotGuideSection,
                    testTag = "section_screenshot_guide_toggle",
                    onToggle = { showScreenshotGuideSection = !showScreenshotGuideSection },
                ) {
                    ScreenGuideCard(
                        imageUri = guideImageUri,
                        goal = guideGoal,
                        result = guideResult,
                        isLoading = isGuiding,
                        highlightedStep = highlightedStep,
                        onPickImage = {
                            guidePhotoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onClearImage = { onPickGuideImage(null) },
                        onGoalChange = onGuideGoalChange,
                        onAnalyze = onAnalyzeScreenshot,
                        onSelectAnnotation = { stepNum, spokenText ->
                            highlightedStep = stepNum
                            onSpeakText(spokenText)
                        },
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    }

    if (showAccessDialog) {
        AlertDialog(
            onDismissRequest = { showAccessDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Icon(
                    imageVector = Icons.Outlined.AccessibilityNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = { Text("Floating Orb & Screen Control") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (hasAccessibility) {
                            "BHAI AGENT Pilot is ON! A small draggable glowing orb floats over any app. Tap the orb to speak any task — it listens continuously (no popup/beep) and runs step by step with a live cyan cursor and safety pauses."
                        } else {
                            "Enable \"BHAI AGENT Pilot\" in Android Accessibility Settings to unlock the small draggable floating voice orb over every app. Tap it anytime, speak your task, and watch BHAI AGENT complete it step by step.\n\nPrivacy: Pilot only acts when you trigger a command and pauses before sensitive actions."
                        },
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Show Floating Orb",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Draggable voice bubble over all apps",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = autonomousState.floatingOrbEnabled,
                                onCheckedChange = onToggleFloatingOrb,
                                modifier = Modifier.testTag("pilot_floating_orb_switch"),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (hasAccessibility) {
                    Button(onClick = { showAccessDialog = false }) {
                        Text("Done")
                    }
                } else {
                    Button(
                        onClick = {
                            showAccessDialog = false
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                    ) {
                        Text("Open Settings")
                    }
                }
            },
            dismissButton = {
                if (hasAccessibility) {
                    TextButton(
                        onClick = {
                            showAccessDialog = false
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                    ) {
                        Text("Settings")
                    }
                } else {
                    TextButton(onClick = { showAccessDialog = false }) {
                        Text("Close")
                    }
                }
            },
        )
    }
}

@Composable
private fun V2TelemetryStrip(
    aiTitle: String,
    aiSub: String,
    aiHasKey: Boolean,
    orbEnabled: Boolean,
    hasAccessibility: Boolean,
    onTapAi: () -> Unit,
    onTapOrb: () -> Unit,
    onTapAccess: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TelemetryMiniTile(
            label = "AI ENGINE",
            value = aiTitle,
            sub = aiSub,
            accent = if (aiHasKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
            modifier = Modifier
                .weight(1f)
                .testTag("telemetry_ai_tile"),
            onClick = onTapAi,
        )
        TelemetryMiniTile(
            label = "FLOATING ORB",
            value = if (orbEnabled) "ACTIVE" else "OFF",
            sub = if (orbEnabled) "Over all apps" else "Tap to show",
            accent = if (orbEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .testTag("telemetry_orb_tile"),
            onClick = onTapOrb,
        )
        TelemetryMiniTile(
            label = "SCREEN PILOT",
            value = if (hasAccessibility) "READY" else "SETUP",
            sub = if (hasAccessibility) "Vision ON" else "Tap to enable",
            accent = if (hasAccessibility) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
            modifier = Modifier
                .weight(1f)
                .testTag("telemetry_access_tile"),
            onClick = onTapAccess,
        )
    }
}

@Composable
private fun TelemetryMiniTile(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BentoPresetTile(
    preset: PilotPreset,
    accent: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.38f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = accent.copy(alpha = 0.14f),
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = preset.icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = preset.label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = preset.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MissionHistoryCard(
    entries: List<MissionHistoryEntry>,
    enabled: Boolean,
    onReplay: (String) -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, v2GradientBorder()),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Recent Missions • 1-Tap Replay",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(
                    onClick = onClear,
                    modifier = Modifier.testTag("clear_mission_history_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Clear mission history",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            entries.forEach { entry ->
                val statusColor = when (entry.status) {
                    "DONE" -> MaterialTheme.colorScheme.primary
                    "STOPPED" -> MaterialTheme.colorScheme.secondary
                    "LIMIT" -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.error
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .clickable(enabled = enabled) { onReplay(entry.goal) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Replay mission",
                        tint = statusColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.goal,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${entry.stepsTaken}/${entry.maxSteps} steps • ${entry.status}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StatusPillBadge(
                        text = entry.status,
                        accentColor = statusColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun AutonomousLiveLoopCard(
    state: AutonomousUiState,
    onStop: () -> Unit,
    onApproval: (OrbApprovalDecision) -> Unit,
) {
    val accent = when {
        state.awaitingUserInput -> MaterialTheme.colorScheme.primary
        state.awaitingApproval -> MaterialTheme.colorScheme.error
        state.isRunning -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.tertiary
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.65f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = when {
                                state.awaitingUserInput -> "Your Turn"
                                state.awaitingApproval -> "Safety Pause"
                                state.isRunning -> "Autonomous Loop"
                                else -> "Last Mission"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        StatusPillBadge(
                            text = if (state.missionChecklist.isNotEmpty()) {
                                "STEP ${state.activePlanStep.coerceAtLeast(1)}/${state.missionChecklist.size}"
                            } else {
                                "STEP ${state.stepNumber}/${state.maxSteps}"
                            },
                            accentColor = accent,
                            showDot = state.isRunning || state.awaitingApproval,
                        )
                    }
                    if (state.goal.isNotBlank()) {
                        Text(
                            text = state.goal,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (state.isRunning || state.awaitingApproval) {
                    FilledTonalButton(
                        onClick = onStop,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier.testTag("autonomous_stop_button"),
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stop")
                    }
                }
            }

            if (state.missionChecklist.isNotEmpty()) {
                val doneCount = state.missionChecklist.count { it.status == "DONE" }
                val progress = if (!state.isRunning && doneCount == state.missionChecklist.size) {
                    1f
                } else {
                    ((state.activePlanStep.coerceAtLeast(1) - 0.35f) / state.missionChecklist.size.toFloat())
                        .coerceIn(0.08f, 1f)
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    state.missionChecklist.forEach { item ->
                        val itemColor = when (item.status) {
                            "DONE" -> MaterialTheme.colorScheme.tertiary
                            "RUNNING" -> MaterialTheme.colorScheme.primary
                            "SAFETY", "FAILED" -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = when (item.status) {
                                    "DONE" -> Icons.Default.CheckCircle
                                    "SAFETY", "FAILED" -> Icons.Default.ErrorOutline
                                    else -> Icons.Default.PlayArrow
                                },
                                contentDescription = null,
                                tint = itemColor.copy(alpha = if (item.status == "PENDING") 0.45f else 1f),
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "${item.number}. ${item.title}",
                                style = if (item.status == "RUNNING") {
                                    MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                } else {
                                    MaterialTheme.typography.bodySmall
                                },
                                color = if (item.status == "PENDING") MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (state.awaitingApproval && state.pendingActionLabel.isNotBlank()) {
                val containerTone = if (state.awaitingUserInput) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                } else {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                }
                val borderTone = if (state.awaitingUserInput) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = containerTone,
                    border = BorderStroke(1.dp, borderTone),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = state.pendingActionLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { onApproval(OrbApprovalDecision.APPROVE) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(if (state.awaitingUserInput) "Resume" else "Approve")
                            }
                            if (!state.awaitingUserInput) {
                                OutlinedButton(onClick = { onApproval(OrbApprovalDecision.SKIP) }) {
                                    Text("Skip")
                                }
                            }
                            OutlinedButton(onClick = { onApproval(OrbApprovalDecision.STOP) }) {
                                Text("Stop")
                            }
                        }
                    }
                }
            }

            state.logs.takeLast(5).forEach { entry ->
                AutonomousLogRow(entry = entry)
            }
        }
    }
}

@Composable
private fun AutonomousLogRow(entry: AutonomousLogEntry) {
    val badgeColor = when (entry.status) {
        "DONE" -> MaterialTheme.colorScheme.tertiary
        "RUNNING" -> MaterialTheme.colorScheme.primary
        "SAFETY", "FAILED" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = badgeColor.copy(alpha = 0.18f),
            modifier = Modifier.size(26.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "${entry.stepNumber}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = badgeColor,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.detail.isNotBlank()) {
                Text(
                    text = entry.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SkydiveLiveVoiceCockpit(
    phase: PilotPhase,
    voiceState: VoiceEngineState,
    rmsLevel: Float,
    speechDurationSec: Float,
    partialTranscript: String,
    handsFreeEnabled: Boolean,
    sessionActive: Boolean,
    voiceLang: VoiceLang,
    summary: String,
    statusText: String,
    onOrbTap: () -> Unit,
    onToggleHandsFree: () -> Unit,
    onCycleLang: () -> Unit,
    onEndLiveSession: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val error = MaterialTheme.colorScheme.error

    val isUserSpeaking = voiceState == VoiceEngineState.USER_SPEAKING
    val isListening = voiceState == VoiceEngineState.LISTENING || isUserSpeaking
    val isThinkingVoice = voiceState == VoiceEngineState.THINKING
    val isSpeaking = voiceState == VoiceEngineState.SPEAKING
    val isBusy = phase == PilotPhase.PLANNING ||
        phase == PilotPhase.EXECUTING ||
        phase == PilotPhase.SAFETY_PAUSE ||
        isThinkingVoice

    val activeColor = when {
        phase == PilotPhase.SAFETY_PAUSE -> error
        isUserSpeaking -> tertiary
        isListening -> primary
        isThinkingVoice -> secondary
        isSpeaking -> primary
        phase == PilotPhase.PLANNING -> secondary
        phase == PilotPhase.EXECUTING -> tertiary
        phase == PilotPhase.GUIDING -> secondary
        else -> primary
    }

    val smoothRms by animateFloatAsState(
        targetValue = when {
            isUserSpeaking -> rmsLevel.coerceIn(0.28f, 1f)
            isListening -> rmsLevel.coerceIn(0.05f, 0.45f)
            isSpeaking -> 0.56f
            isThinkingVoice -> 0.35f
            else -> 0f
        },
        animationSpec = spring(stiffness = 280f, dampingRatio = 0.72f),
        label = "smooth_rms",
    )

    val transition = rememberInfiniteTransition(label = "skydive_live_orb")
    val spinAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isUserSpeaking || isBusy || isSpeaking) 1800 else 7000,
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "spin",
    )
    val idleWave by transition.animateFloat(
        initialValue = 0f,
        targetValue = 6.28318f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wave",
    )

    val stateLabel = when {
        phase == PilotPhase.SAFETY_PAUSE -> "SAFETY PAUSE"
        isUserSpeaking -> "HEARING YOU • %.1fs".format(speechDurationSec)
        isThinkingVoice || phase == PilotPhase.PLANNING -> "UNDERSTANDING…"
        isSpeaking -> "SPEAKING • BARGE IN ANYTIME"
        isListening -> "MIC OPEN • SPEAK ANYTIME"
        phase == PilotPhase.EXECUTING -> "EXECUTING"
        phase == PilotPhase.GUIDING -> "SCANNING SCREEN"
        sessionActive -> "LIVE READY"
        else -> "TAP ORB TO GO LIVE"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isListening || isSpeaking) 1.5.dp else 1.dp,
            color = activeColor.copy(alpha = if (isListening || isSpeaking) 0.75f else 0.42f),
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            activeColor.copy(alpha = if (isListening) 0.24f else 0.14f),
                            Color.Transparent,
                        ),
                    ),
                )
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Top Voice Controls Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (handsFreeEnabled) tertiary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (handsFreeEnabled) tertiary.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onToggleHandsFree() }
                            .testTag("hands_free_toggle"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Loop,
                                contentDescription = "Toggle hands-free loop",
                                tint = if (handsFreeEnabled) tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = if (handsFreeEnabled) "LIVE LOOP" else "ONE SHOT",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (handsFreeEnabled) tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onCycleLang() }
                            .testTag("voice_lang_toggle"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Language,
                                contentDescription = "Switch voice language",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = voiceLang.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                // Mic-Reactive Orb
                Box(
                    modifier = Modifier
                        .size(144.dp)
                        .clip(CircleShape)
                        .clickable { onOrbTap() }
                        .testTag("skydive_orb_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val baseR = size.minDimension * 0.31f
                        val scaleBoost = 1f + smoothRms * 0.32f

                        // Outer live aura
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(activeColor.copy(alpha = 0.38f), Color.Transparent),
                                center = center,
                                radius = baseR * 1.6f * scaleBoost,
                            ),
                            radius = baseR * 1.6f * scaleBoost,
                            center = center,
                        )

                        // Reactive outer ripple ring
                        if (isListening || isSpeaking) {
                            drawCircle(
                                color = activeColor.copy(alpha = 0.35f + smoothRms * 0.4f),
                                radius = baseR * 1.32f * scaleBoost,
                                center = center,
                                style = Stroke(width = 2.dp.toPx()),
                            )
                        }

                        // Spinning arcs
                        drawArc(
                            color = activeColor.copy(alpha = 0.9f),
                            startAngle = spinAngle,
                            sweepAngle = 120f,
                            useCenter = false,
                            topLeft = Offset(center.x - baseR * 1.24f, center.y - baseR * 1.24f),
                            size = Size(baseR * 2.48f, baseR * 2.48f),
                            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = secondary.copy(alpha = 0.55f),
                            startAngle = -spinAngle * 0.85f,
                            sweepAngle = 82f,
                            useCenter = false,
                            topLeft = Offset(center.x - baseR * 1.04f, center.y - baseR * 1.04f),
                            size = Size(baseR * 2.08f, baseR * 2.08f),
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                        )

                        // Orbiting dot
                        val rad = Math.toRadians(spinAngle.toDouble())
                        val dotX = center.x + (baseR * 1.24f * cos(rad)).toFloat()
                        val dotY = center.y + (baseR * 1.24f * sin(rad)).toFloat()
                        drawCircle(color = Color.White, radius = 3.8.dp.toPx(), center = Offset(dotX, dotY))

                        // Inner glowing core
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    activeColor.copy(alpha = 0.94f),
                                    activeColor.copy(alpha = 0.3f),
                                ),
                                center = Offset(center.x - baseR * 0.2f, center.y - baseR * 0.2f),
                                radius = baseR * 1.15f,
                            ),
                            radius = baseR * (0.84f + smoothRms * 0.14f),
                            center = center,
                        )
                    }

                    Icon(
                        imageVector = when {
                            isListening -> Icons.Default.GraphicEq
                            isSpeaking -> Icons.Default.RecordVoiceOver
                            isBusy -> Icons.Default.Stop
                            else -> Icons.Default.Mic
                        },
                        contentDescription = when {
                            isListening -> "Listening inline — tap to stop"
                            isSpeaking -> "Speaking — tap to interrupt and speak"
                            isBusy -> "Tap to barge in"
                            else -> "Tap to start live voice"
                        },
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }

                // Live 18-bar Waveform Visualizer (visible when listening or speaking)
                AnimatedVisibility(visible = isListening || isSpeaking || isBusy) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth(0.75f)
                            .height(28.dp),
                    ) {
                        val barCount = 18
                        val gap = size.width / (barCount * 1.7f)
                        val barW = (size.width - gap * (barCount - 1)) / barCount
                        val mid = barCount / 2f
                        for (i in 0 until barCount) {
                            val distFactor = 1f - (abs(i - mid) / mid).coerceIn(0f, 1f) * 0.65f
                            val wave = (sin(idleWave + i * 0.65f) * 0.5f + 0.5f)
                            val energy = if (isListening) {
                                (0.18f + smoothRms * 0.85f * wave) * distFactor
                            } else if (isSpeaking) {
                                (0.22f + 0.7f * wave) * distFactor
                            } else {
                                (0.18f + 0.35f * wave) * distFactor
                            }
                            val h = (size.height * energy).coerceAtLeast(4.dp.toPx())
                            val x = i * (barW + gap)
                            val y = (size.height - h) / 2f
                            drawRoundRect(
                                color = activeColor.copy(alpha = 0.55f + 0.4f * distFactor),
                                topLeft = Offset(x, y),
                                size = Size(barW, h),
                                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                            )
                        }
                    }
                }

                StatusPillBadge(
                    text = stateLabel,
                    accentColor = activeColor,
                    showDot = isListening || isSpeaking || isBusy,
                )

                // Live Streaming Caption Box (shows words AS you speak!)
                AnimatedVisibility(visible = partialTranscript.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = activeColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, activeColor.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "“$partialTranscript”",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }

                if (partialTranscript.isBlank()) {
                    Text(
                        text = summary.ifBlank { "No popups. Just talk naturally." },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = statusText.ifBlank {
                            "Real-time inline voice with live captions, barge-in interruption, and hands-free auto-listen."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Live Session Action Buttons (Barge-In / End)
                AnimatedVisibility(visible = sessionActive || isBusy || isSpeaking) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isSpeaking || isBusy) {
                            Button(
                                onClick = onOrbTap,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.tertiary,
                                    contentColor = Color.Black,
                                ),
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Barge In")
                            }
                        }
                        FilledTonalButton(
                            onClick = onEndLiveSession,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("End Live")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PilotStepRow(step: PilotStep) {
    val accent = when (step.status) {
        PilotStepStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
        PilotStepStatus.RUNNING -> MaterialTheme.colorScheme.primary
        PilotStepStatus.AWAITING_APPROVAL -> MaterialTheme.colorScheme.error
        PilotStepStatus.DONE -> MaterialTheme.colorScheme.tertiary
        PilotStepStatus.SKIPPED -> MaterialTheme.colorScheme.secondary
        PilotStepStatus.FAILED -> MaterialTheme.colorScheme.error
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            1.dp,
            if (step.status == PilotStepStatus.RUNNING || step.status == PilotStepStatus.AWAITING_APPROVAL) {
                accent.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            },
        ),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                when (step.status) {
                    PilotStepStatus.RUNNING -> CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = accent,
                    )
                    PilotStepStatus.DONE -> Icon(Icons.Default.CheckCircle, null, tint = accent, modifier = Modifier.size(20.dp))
                    PilotStepStatus.FAILED -> Icon(Icons.Default.ErrorOutline, null, tint = accent, modifier = Modifier.size(20.dp))
                    PilotStepStatus.AWAITING_APPROVAL -> Icon(Icons.Default.Shield, null, tint = accent, modifier = Modifier.size(18.dp))
                    else -> Text(
                        text = "${step.id}",
                        style = MaterialTheme.typography.labelLarge,
                        color = accent,
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = step.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    StatusPillBadge(text = step.type.name, accentColor = MaterialTheme.colorScheme.secondary)
                }
                val detail = step.resultMessage.ifBlank {
                    listOf(step.target, step.value).filter { it.isNotBlank() }.joinToString(" • ")
                }
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScreenGuideCard(
    imageUri: Uri?,
    goal: String,
    result: ScreenGuideResult?,
    isLoading: Boolean,
    highlightedStep: Int,
    onPickImage: () -> Unit,
    onClearImage: () -> Unit,
    onGoalChange: (String) -> Unit,
    onAnalyze: () -> Unit,
    onSelectAnnotation: (Int, String) -> Unit,
) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, imageUri) {
        value = if (imageUri == null) null else withContext(Dispatchers.IO) {
            try {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                context.contentResolver.openInputStream(imageUri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    val cyan = MaterialTheme.colorScheme.primary
    val emerald = MaterialTheme.colorScheme.tertiary

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.TouchApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = "Visual Screen Guide",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Skydive-style tap highlights on any screenshot",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (imageUri != null) {
                    IconButton(onClick = onClearImage) {
                        Icon(Icons.Default.Close, contentDescription = "Clear screenshot")
                    }
                }
            }

            if (bitmap == null) {
                OutlinedButton(
                    onClick = onPickImage,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pick_guide_screenshot_button"),
                ) {
                    Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Pick Screenshot to Highlight")
                }
            } else {
                val bmp = bitmap!!
                val ratio = (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.45f, 1.8f)

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(ratio)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, cyan.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
                ) {
                    val boxW = constraints.maxWidth.toFloat()
                    val boxH = constraints.maxHeight.toFloat()

                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Annotated screenshot",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.FillBounds,
                    )

                    if (result != null && result.annotations.isNotEmpty()) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            result.annotations.forEach { ann ->
                                val isSel = ann.stepNumber == highlightedStep
                                val color = if (isSel) emerald else cyan
                                drawRoundRect(
                                    color = color.copy(alpha = if (isSel) 0.24f else 0.14f),
                                    topLeft = Offset(ann.xPercent * size.width, ann.yPercent * size.height),
                                    size = Size(ann.widthPercent * size.width, ann.heightPercent * size.height),
                                    cornerRadius = CornerRadius(12f, 12f),
                                )
                                drawRoundRect(
                                    color = color,
                                    topLeft = Offset(ann.xPercent * size.width, ann.yPercent * size.height),
                                    size = Size(ann.widthPercent * size.width, ann.heightPercent * size.height),
                                    cornerRadius = CornerRadius(12f, 12f),
                                    style = Stroke(width = if (isSel) 3.5.dp.toPx() else 2.dp.toPx()),
                                )
                            }
                        }

                        result.annotations.forEach { ann ->
                            val isSel = ann.stepNumber == highlightedStep
                            Surface(
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            x = (ann.xPercent * boxW).roundToInt().coerceAtLeast(4),
                                            y = (ann.yPercent * boxH - 22f).roundToInt().coerceAtLeast(4),
                                        )
                                    },
                                shape = CircleShape,
                                color = if (isSel) emerald else cyan,
                            ) {
                                Text(
                                    text = "${ann.stepNumber}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.Black,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = goal,
                    onValueChange = onGoalChange,
                    placeholder = { Text("What do you want to find or tap?") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onAnalyze,
                        enabled = !isLoading,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("analyze_screenshot_button"),
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(if (isLoading) "Analyzing…" else "Highlight Steps")
                    }
                    OutlinedButton(onClick = onPickImage, enabled = !isLoading) {
                        Text("Change")
                    }
                }

                if (result != null) {
                    Text(
                        text = result.summary,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    result.annotations.forEach { ann ->
                        val isSel = ann.stepNumber == highlightedStep
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isSel) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectAnnotation(ann.stepNumber, ann.instruction) },
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (isSel) emerald else cyan,
                                ) {
                                    Text(
                                        text = "${ann.stepNumber}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Color.Black,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ann.label, style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        ann.instruction,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun V4QuickControlsRow(
    stealthMode: Boolean,
    directAutoSend: Boolean,
    autoReplyEnabled: Boolean,
    onToggleStealth: () -> Unit,
    onToggleDirectAutoSend: () -> Unit,
    onOpenInboxBot: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        V4QuickPill(
            label = if (stealthMode) "STEALTH ON" else "STEPS ON",
            icon = if (stealthMode) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            active = stealthMode,
            accent = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .weight(1f)
                .testTag("quick_stealth_pill"),
            onClick = onToggleStealth,
        )
        V4QuickPill(
            label = if (directAutoSend) "AUTO-SEND" else "ASK FIRST",
            icon = Icons.AutoMirrored.Filled.Send,
            active = directAutoSend,
            accent = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier
                .weight(1f)
                .testTag("quick_autosend_pill"),
            onClick = onToggleDirectAutoSend,
        )
        V4QuickPill(
            label = if (autoReplyEnabled) "BOT ON" else "INBOX BOT",
            icon = Icons.Outlined.NotificationsActive,
            active = autoReplyEnabled,
            accent = MaterialTheme.colorScheme.secondary,
            modifier = Modifier
                .weight(1f)
                .testTag("quick_inbox_bot_pill"),
            onClick = onOpenInboxBot,
        )
    }
}

@Composable
private fun V4QuickPill(
    label: String,
    icon: ImageVector,
    active: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (active) accent.copy(alpha = 0.16f)
        else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        border = BorderStroke(
            1.dp,
            if (active) accent.copy(alpha = 0.7f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.38f),
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ScreenReadWriteCard(
    hasAccessibility: Boolean,
    snapshot: String,
    onReadScreen: () -> Unit,
    onWriteScreen: (String, Boolean) -> Unit,
    onOpenAccessibility: () -> Unit,
) {
    var writeDraft by remember { mutableStateOf("") }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, v2GradientBorder()),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = "Screen Read & Write",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Read live text or write directly into any open app field",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                OutlinedButton(
                    onClick = if (hasAccessibility) onReadScreen else onOpenAccessibility,
                    modifier = Modifier.testTag("read_active_screen_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(if (hasAccessibility) "Read" else "Enable")
                }
            }

            if (snapshot.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = snapshot,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            OutlinedTextField(
                value = writeDraft,
                onValueChange = { writeDraft = it },
                placeholder = { Text("Text to write into the active screen field…") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("screen_write_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onWriteScreen(writeDraft, false)
                    },
                    enabled = writeDraft.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("screen_write_only_button"),
                ) {
                    Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Write")
                }
                Button(
                    onClick = {
                        onWriteScreen(writeDraft, true)
                        writeDraft = ""
                    },
                    enabled = writeDraft.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("screen_write_send_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Send")
                }
            }
        }
    }
}

@Composable
private fun SkydiveCoPilotBar(
    isRunning: Boolean,
    isPaused: Boolean,
    isGuideActive: Boolean,
    onPauseResume: () -> Unit,
    onSteer: (String) -> Unit,
    onStop: () -> Unit,
) {
    var steerText by remember { mutableStateOf("") }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        border = BorderStroke(
            1.dp,
            if (isPaused) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
        ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                StatusPillBadge(
                    text = when {
                        isGuideActive -> "GUIDE ACTIVE"
                        isPaused -> "PAUSED • TAKEOVER"
                        else -> "CO-PILOT LIVE"
                    },
                    accentColor = if (isPaused) MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.primary,
                    showDot = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isRunning) {
                        OutlinedButton(
                            onClick = onPauseResume,
                            modifier = Modifier.testTag("copilot_pause_resume_button"),
                        ) {
                            Text(if (isPaused) "Resume" else "Pause")
                        }
                    }
                    OutlinedButton(
                        onClick = onStop,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("copilot_stop_button"),
                    ) {
                        Text(if (isGuideActive) "Close" else "Stop")
                    }
                }
            }
            if (isRunning) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = steerText,
                        onValueChange = { steerText = it },
                        placeholder = { Text("Steer mid-task (e.g., \"No, open Messenger instead\")…") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("copilot_steer_input"),
                    )
                    Button(
                        onClick = {
                            onSteer(steerText)
                            steerText = ""
                        },
                        enabled = steerText.isNotBlank(),
                        modifier = Modifier.testTag("copilot_steer_send_button"),
                    ) {
                        Text("Steer")
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleToolSection(
    title: String,
    subtitle: String,
    icon: ImageVector,
    expanded: Boolean,
    testTag: String,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClick = onToggle)
                .testTag(testTag),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
            border = BorderStroke(
                1.dp,
                if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.36f),
            ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AnimatedVisibility(visible = expanded) {
            content()
        }
    }
}



