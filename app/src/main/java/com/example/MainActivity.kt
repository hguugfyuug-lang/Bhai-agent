package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.ai.UniversalAiNormalizer
import com.example.data.ai.configureAppCheck
import com.example.service.BhaiNotificationListenerService
import com.example.service.SkydiveVoiceController
import com.example.service.VoiceEngineState
import com.example.ui.components.isBatteryOptimizationUnrestricted
import com.example.ui.components.v2GradientBorder
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.PilotScreen
import com.example.ui.screens.SkillsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.BhaiAgentTheme
import com.example.viewmodel.AgentTab
import com.example.viewmodel.BhaiAgentViewModel

private data class NavDestination(
    val tab: AgentTab,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
)

private val NAV_DESTINATIONS = listOf(
    NavDestination(
        tab = AgentTab.PILOT,
        label = "Pilot",
        selectedIcon = Icons.Filled.Radar,
        unselectedIcon = Icons.Outlined.Radar,
        tag = "nav_pilot",
    ),
    NavDestination(
        tab = AgentTab.AGENT,
        label = "Chat",
        selectedIcon = Icons.Filled.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        tag = "nav_agent",
    ),
    NavDestination(
        tab = AgentTab.SKILLS,
        label = "Skills",
        selectedIcon = Icons.Filled.Bolt,
        unselectedIcon = Icons.Outlined.Bolt,
        tag = "nav_skills",
    ),
    NavDestination(
        tab = AgentTab.MEMORY,
        label = "Memory",
        selectedIcon = Icons.Filled.Psychology,
        unselectedIcon = Icons.Outlined.Psychology,
        tag = "nav_memory",
    ),
    NavDestination(
        tab = AgentTab.STUDIO,
        label = "Studio",
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        tag = "nav_studio",
    ),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before setContent / ViewModels / AI calls.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            BhaiAgentApp()
        }
    }
}

@Composable
private fun BhaiAgentApp(viewModel: BhaiAgentViewModel = viewModel()) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val streamingState by viewModel.streamingState.collectAsStateWithLifecycle()
    val composerText by viewModel.composerText.collectAsStateWithLifecycle()
    val activeSlashMode by viewModel.activeSlashMode.collectAsStateWithLifecycle()
    val attachedImageUri by viewModel.attachedImageUri.collectAsStateWithLifecycle()
    val skills by viewModel.skills.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val darkTheme by viewModel.darkTheme.collectAsStateWithLifecycle()
    val modelTier by viewModel.modelTier.collectAsStateWithLifecycle()
    val autoSpeak by viewModel.autoSpeak.collectAsStateWithLifecycle()
    val userName by viewModel.userName.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val speakEvent by viewModel.speakEvent.collectAsStateWithLifecycle()
    val isGeneratingSkill by viewModel.isGeneratingSkill.collectAsStateWithLifecycle()
    val skillDraft by viewModel.skillDraft.collectAsStateWithLifecycle()
    val isExtractingMemories by viewModel.isExtractingMemories.collectAsStateWithLifecycle()
    val extractedMemories by viewModel.extractedMemories.collectAsStateWithLifecycle()

    // Skydive Pilot state
    val pilotPhase by viewModel.pilotPhase.collectAsStateWithLifecycle()
    val pilotSummary by viewModel.pilotSummary.collectAsStateWithLifecycle()
    val pilotStatusText by viewModel.pilotStatusText.collectAsStateWithLifecycle()
    val pilotCommand by viewModel.pilotCommand.collectAsStateWithLifecycle()
    val pilotSteps by viewModel.pilotSteps.collectAsStateWithLifecycle()
    val pendingApprovalStep by viewModel.pendingApprovalStep.collectAsStateWithLifecycle()
    val hasAccessibility by viewModel.hasAccessibility.collectAsStateWithLifecycle()
    val autonomousState by viewModel.autonomousState.collectAsStateWithLifecycle()
    val guideImageUri by viewModel.guideImageUri.collectAsStateWithLifecycle()
    val guideGoal by viewModel.guideGoal.collectAsStateWithLifecycle()
    val guideResult by viewModel.guideResult.collectAsStateWithLifecycle()
    val isGuiding by viewModel.isGuiding.collectAsStateWithLifecycle()
    val universalAiConfig by viewModel.universalAiConfig.collectAsStateWithLifecycle()
    val isProbingAi by viewModel.isProbingAi.collectAsStateWithLifecycle()
    val aiProbeResult by viewModel.aiProbeResult.collectAsStateWithLifecycle()
    val missionHistory by viewModel.missionHistory.collectAsStateWithLifecycle()
    val missionSpeedPreset by viewModel.missionSpeedPreset.collectAsStateWithLifecycle()
    // v4.0 & Skydive A-Z state
    val v4Settings by viewModel.v4Settings.collectAsStateWithLifecycle()
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val autoReplyLogs by viewModel.autoReplyLogs.collectAsStateWithLifecycle()
    val isTestingElevenLabs by viewModel.isTestingElevenLabs.collectAsStateWithLifecycle()
    val screenReadSnapshot by viewModel.screenReadSnapshot.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    var notificationAccessEnabled by remember(context) {
        mutableStateOf(BhaiNotificationListenerService.isNotificationAccessEnabled(context))
    }
    var batteryUnrestricted by remember(context) {
        mutableStateOf(isBatteryOptimizationUnrestricted(context))
    }
    var hasMicrophone by remember(context) {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        )
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationAccessEnabled = BhaiNotificationListenerService.isNotificationAccessEnabled(context)
                batteryUnrestricted = isBatteryOptimizationUnrestricted(context)
                hasMicrophone = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                viewModel.refreshAccessibilityStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val detectedProvider = remember(universalAiConfig) {
        UniversalAiNormalizer.detectProvider(
            selected = universalAiConfig.selectedProvider,
            sanitizedKey = UniversalAiNormalizer.sanitizeApiKey(universalAiConfig.apiKey),
            rawCustomUrl = universalAiConfig.customBaseUrl,
        )
    }
    val aiEngineBadge = remember(universalAiConfig, detectedProvider) {
        when {
            universalAiConfig.apiKey.isBlank() -> "HELIUM"
            universalAiConfig.lastLatencyMs > 0L -> "${detectedProvider.shortBadge} ${universalAiConfig.lastLatencyMs}ms"
            else -> detectedProvider.shortBadge
        }
    }

    val currentTab by rememberUpdatedState(selectedTab)

    // Single continuous AudioRecord + VAD Skydive Live Voice Engine (zero restarts, zero beeps, native Gemini audio)
    val voiceController = remember(context) {
        var controllerRef: SkydiveVoiceController? = null
        val ctrl = SkydiveVoiceController(
            context = context,
            onUtteranceReady = { wavBytes ->
                val langHint = controllerRef?.selectedLang?.value?.fullLabel.orEmpty()
                    .takeIf { it != "Auto" }.orEmpty()
                when (currentTab) {
                    AgentTab.AGENT -> {
                        controllerRef?.setThinking(true, "Transcribing your voice…")
                        viewModel.handleChatVoiceAudio(
                            wavBytes = wavBytes,
                            preferredLangHint = langHint,
                            onFinished = {
                                controllerRef?.setThinking(false)
                                // In Chat tab keep single-turn clean unless user stays live
                                if (controllerRef?.handsFreeEnabled?.value == false) {
                                    controllerRef?.stopSession()
                                }
                            },
                        )
                    }
                    else -> {
                        if (currentTab != AgentTab.PILOT) {
                            viewModel.selectTab(AgentTab.PILOT)
                        }
                        controllerRef?.setThinking(true, "Understanding your voice…")
                        viewModel.handlePilotVoiceAudio(
                            wavBytes = wavBytes,
                            preferredLangHint = langHint,
                            onHeard = { heard -> controllerRef?.setHeardCaption("“$heard”") },
                            onFinished = { spokenReply ->
                                controllerRef?.setThinking(false)
                                if (spokenReply.isNotBlank()) {
                                    controllerRef?.speak(spokenReply)
                                }
                            },
                        )
                    }
                }
            },
            onErrorMessage = { msg -> viewModel.postSnackbar(msg) },
        )
        controllerRef = ctrl
        ctrl
    }

    val voiceState by voiceController.state.collectAsStateWithLifecycle()
    val voiceRms by voiceController.rmsLevel.collectAsStateWithLifecycle()
    val voiceSpeechDuration by voiceController.speechDurationSec.collectAsStateWithLifecycle()
    val voicePartial by voiceController.partialTranscript.collectAsStateWithLifecycle()
    val handsFreeEnabled by voiceController.handsFreeEnabled.collectAsStateWithLifecycle()
    val voiceSessionActive by voiceController.sessionActive.collectAsStateWithLifecycle()
    val voiceLang by voiceController.selectedLang.collectAsStateWithLifecycle()

    DisposableEffect(voiceController) {
        onDispose {
            voiceController.destroy()
        }
    }

    // Runtime RECORD_AUDIO permission flow for inline live voice
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMicrophone = granted
        if (granted) {
            voiceController.startLiveListening()
        } else {
            viewModel.postSnackbar("Allow microphone permission to use live voice.")
        }
    }

    val startLiveVoiceWithPermission: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            voiceController.startLiveListening()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeSnackbar()
    }

    LaunchedEffect(speakEvent) {
        val text = speakEvent ?: return@LaunchedEffect
        voiceController.speak(text)
        viewModel.consumeSpeakEvent()
    }

    BackHandler(enabled = selectedTab != AgentTab.PILOT) {
        viewModel.selectTab(AgentTab.PILOT)
    }

    val activeSkillCount = remember(skills) { skills.count { it.isActive } }
    val enabledMemoryCount = remember(memories) { memories.count { it.isEnabled } }

    BhaiAgentTheme(darkTheme = darkTheme) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useRail) {
                        FloatingNavDock(
                            selectedTab = selectedTab,
                            onSelectTab = viewModel::selectTab,
                        )
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.windowInsetsPadding(WindowInsets(0, 0, 0, 0)),
                        ) {
                            NAV_DESTINATIONS.forEach { dest ->
                                val selected = selectedTab == dest.tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(dest.tab) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label,
                                        )
                                    },
                                    label = { Text(dest.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    modifier = Modifier.testTag(dest.tag),
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (selectedTab) {
                            AgentTab.PILOT -> PilotScreen(
                                pilotPhase = pilotPhase,
                                pilotSummary = pilotSummary,
                                pilotStatusText = pilotStatusText,
                                pilotCommand = pilotCommand,
                                pilotSteps = pilotSteps,
                                pendingApprovalStep = pendingApprovalStep,
                                hasAccessibility = hasAccessibility,
                                autonomousState = autonomousState,
                                guideImageUri = guideImageUri,
                                guideGoal = guideGoal,
                                guideResult = guideResult,
                                isGuiding = isGuiding,
                                universalAiConfig = universalAiConfig,
                                missionHistory = missionHistory,
                                missionSpeedPreset = missionSpeedPreset,
                                v4Settings = v4Settings,
                                routines = routines,
                                connectedAppsCount = viewModel.connectedAppsCount,
                                screenReadSnapshot = screenReadSnapshot,
                                hasMicrophone = hasMicrophone,
                                batteryUnrestricted = batteryUnrestricted,
                                notificationAccessEnabled = notificationAccessEnabled,
                                voiceState = voiceState,
                                voiceRms = voiceRms,
                                voiceSpeechDurationSec = voiceSpeechDuration,
                                voicePartialTranscript = voicePartial,
                                handsFreeEnabled = handsFreeEnabled,
                                voiceSessionActive = voiceSessionActive,
                                voiceLang = voiceLang,
                                onStartLiveVoice = startLiveVoiceWithPermission,
                                onStopLiveVoice = voiceController::stopSession,
                                onRequestMicrophone = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                onToggleHandsFree = {
                                    voiceController.setHandsFree(!handsFreeEnabled)
                                },
                                onCycleVoiceLang = voiceController::cycleLanguage,
                                onToggleFloatingOrb = viewModel::setFloatingOrbEnabled,
                                onToggleStealth = viewModel::setStealthMode,
                                onToggleDirectAutoSend = viewModel::setDirectAutoSend,
                                onReadActiveScreen = viewModel::readActiveScreenText,
                                onWriteActiveScreen = viewModel::writeToActiveScreen,
                                onPauseResumeAutonomous = viewModel::pauseOrResumeAutonomous,
                                onSteerAutonomous = viewModel::steerAutonomous,
                                onStartLiveGuide = viewModel::startLiveGuide,
                                onDismissLiveGuide = viewModel::dismissLiveGuide,
                                onRunRoutine = viewModel::runRoutine,
                                onSaveRoutine = viewModel::saveRoutine,
                                onDeleteRoutine = viewModel::deleteRoutine,
                                onStopAutonomous = viewModel::stopAutonomousGoal,
                                onAutonomousApproval = viewModel::submitAutonomousApproval,
                                onCommandChange = viewModel::updatePilotCommand,
                                onRunCommand = viewModel::runPilotCommand,
                                onStopPilot = viewModel::stopPilot,
                                onApprovalDecision = viewModel::submitApprovalDecision,
                                onPickGuideImage = viewModel::setGuideImage,
                                onGuideGoalChange = viewModel::updateGuideGoal,
                                onAnalyzeScreenshot = viewModel::analyzeGuideScreenshot,
                                onSpeakText = { text -> voiceController.speak(text) },
                                onSelectSpeedPreset = viewModel::setMissionSpeedPreset,
                                onClearMissionHistory = viewModel::clearMissionHistory,
                                onOpenAiSettings = { viewModel.selectTab(AgentTab.STUDIO) },
                            )

                            AgentTab.AGENT -> ChatScreen(
                                conversations = conversations,
                                activeConversationId = activeConversationId,
                                messages = messages,
                                streamingState = streamingState,
                                composerText = composerText,
                                activeSlashMode = activeSlashMode,
                                attachedImageUri = attachedImageUri,
                                modelTier = modelTier,
                                activeSkillCount = activeSkillCount,
                                enabledMemoryCount = enabledMemoryCount,
                                isSpeaking = voiceState == VoiceEngineState.SPEAKING,
                                isVoiceListening = voiceState == VoiceEngineState.LISTENING ||
                                    voiceState == VoiceEngineState.USER_SPEAKING ||
                                    voiceState == VoiceEngineState.THINKING,
                                voicePartialTranscript = when (voiceState) {
                                    VoiceEngineState.USER_SPEAKING -> "Hearing you… %.1fs".format(voiceSpeechDuration)
                                    VoiceEngineState.THINKING -> "Understanding your voice…"
                                    else -> voicePartial
                                },
                                onStartLiveVoice = startLiveVoiceWithPermission,
                                onStopLiveVoice = voiceController::stopSession,
                                onComposerTextChange = viewModel::updateComposerText,
                                onSelectSlashMode = viewModel::setSlashMode,
                                onSelectModelTier = viewModel::setModelTier,
                                onAttachImage = viewModel::attachImage,
                                onSendMessage = { viewModel.sendMessage() },
                                onQuickStart = { slash, prompt ->
                                    viewModel.setSlashMode(slash)
                                    viewModel.sendMessage(overridePrompt = prompt)
                                },
                                onStopGeneration = viewModel::stopGeneration,
                                onRetryError = viewModel::retryLastUserMessage,
                                onNewChat = viewModel::startNewChat,
                                onOpenConversation = viewModel::openConversation,
                                onDeleteConversation = viewModel::deleteConversation,
                                onSpeakText = { text -> voiceController.speak(text) },
                                onStopSpeaking = voiceController::stopSpeakingOnly,
                                onShowSnackbar = viewModel::postSnackbar,
                                aiEngineBadge = aiEngineBadge,
                                onOpenAiSettings = { viewModel.selectTab(AgentTab.STUDIO) },
                            )

                            AgentTab.SKILLS -> SkillsScreen(
                                skills = skills,
                                isGeneratingSkill = isGeneratingSkill,
                                skillDraft = skillDraft,
                                onToggleSkill = viewModel::toggleSkill,
                                onRunSkill = viewModel::runSkill,
                                onSaveSkill = viewModel::saveSkill,
                                onDeleteSkill = viewModel::deleteSkill,
                                onGenerateSkillWithAi = viewModel::generateSkillWithAi,
                                onConsumeSkillDraft = viewModel::consumeSkillDraft,
                            )

                            AgentTab.MEMORY -> MemoryScreen(
                                memories = memories,
                                isExtracting = isExtractingMemories,
                                extractedSuggestions = extractedMemories,
                                onToggleMemory = viewModel::toggleMemory,
                                onSaveMemory = viewModel::addOrUpdateMemory,
                                onDeleteMemory = viewModel::deleteMemory,
                                onExtractFromChat = viewModel::extractMemoriesFromActiveChat,
                                onSaveSuggestion = viewModel::saveExtractedMemory,
                                onDismissSuggestions = viewModel::dismissExtractedMemories,
                            )

                            AgentTab.STUDIO -> StudioScreen(
                                conversationCount = conversations.size,
                                activeSkillCount = activeSkillCount,
                                enabledMemoryCount = enabledMemoryCount,
                                darkTheme = darkTheme,
                                autoSpeak = autoSpeak,
                                floatingOrbEnabled = autonomousState.floatingOrbEnabled,
                                modelTier = modelTier,
                                userName = userName,
                                universalAiConfig = universalAiConfig,
                                isProbingAi = isProbingAi,
                                aiProbeResult = aiProbeResult,
                                v4Settings = v4Settings,
                                autoReplyLogs = autoReplyLogs,
                                notificationAccessEnabled = notificationAccessEnabled,
                                connectedAppsCount = viewModel.connectedAppsCount,
                                isTestingElevenLabs = isTestingElevenLabs,
                                onToggleDarkTheme = viewModel::setDarkTheme,
                                onToggleAutoSpeak = viewModel::setAutoSpeak,
                                onToggleFloatingOrb = viewModel::setFloatingOrbEnabled,
                                onSelectModelTier = viewModel::setModelTier,
                                onSaveUserName = viewModel::setUserName,
                                onSaveUniversalAiConfig = viewModel::saveUniversalAiConfig,
                                onTestAndProbeAi = viewModel::testAndProbeUniversalAi,
                                onToggleAutoFastModel = viewModel::toggleAutoFastModel,
                                onClearUniversalApiKey = viewModel::clearUniversalApiKey,
                                onToggleStealth = viewModel::setStealthMode,
                                onToggleDirectAutoSend = viewModel::setDirectAutoSend,
                                onSaveAutoReply = viewModel::saveAutoReplyConfig,
                                onClearAutoReplyLogs = viewModel::clearAutoReplyLogs,
                                onSaveElevenLabs = viewModel::saveElevenLabsConfig,
                                onTestElevenLabs = viewModel::testElevenLabsVoice,
                                onSaveSkydivePro = viewModel::saveSkydiveProSettings,
                                onBuildTranscript = viewModel::buildMarkdownTranscript,
                                onClearAllChats = viewModel::clearAllConversations,
                                onShowSnackbar = viewModel::postSnackbar,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * BHAI AGENT v2.0 floating rounded glass pill bottom navigation dock.
 * Applies navigationBars insets so gesture pill / 3-button nav never overlaps.
 */
@Composable
private fun FloatingNavDock(
    selectedTab: AgentTab,
    onSelectTab: (AgentTab) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, v2GradientBorder()),
            shadowElevation = 12.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NAV_DESTINATIONS.forEach { dest ->
                    val selected = selectedTab == dest.tab
                    val activeTint = MaterialTheme.colorScheme.primary
                    val inactiveTint = MaterialTheme.colorScheme.onSurfaceVariant
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (selected) activeTint.copy(alpha = 0.16f)
                                else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                            )
                            .clickable { onSelectTab(dest.tab) }
                            .padding(vertical = 8.dp)
                            .testTag(dest.tag),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                            contentDescription = dest.label,
                            tint = if (selected) activeTint else inactiveTint,
                            modifier = Modifier.size(21.dp),
                        )
                        Text(
                            text = dest.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) activeTint else inactiveTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
