package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AgentActionExecutor
import com.example.data.ai.AiConfigDataStore
import com.example.data.ai.AiProvider
import com.example.data.ai.BhaiAgentAiService
import com.example.data.ai.ConnectionProbeResult
import com.example.data.ai.ExtractedMemoryDraft
import com.example.data.ai.GeneratedSkillDraft
import com.example.data.ai.PilotStep
import com.example.data.ai.PilotStepStatus
import com.example.data.ai.ScreenGuideResult
import com.example.data.ai.SkydiveAiEngine
import com.example.data.ai.UniversalAiClient
import com.example.data.ai.UniversalAiConfig
import com.example.data.ai.UniversalAiNormalizer
import com.example.data.local.AgentModelTier
import com.example.data.local.AppDatabase
import com.example.data.local.ConversationEntity
import com.example.data.local.MemoryEntity
import com.example.data.local.MessageEntity
import com.example.data.local.MissionHistoryEntry
import com.example.data.local.MissionHistoryStore
import com.example.data.local.MissionSpeedPreset
import com.example.data.local.PreferencesRepository
import com.example.data.local.SeedData
import com.example.data.local.SkillEntity
import com.example.service.AutonomousUiState
import com.example.service.BhaiAccessibilityService
import com.example.service.OrbApprovalDecision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "BhaiAgentViewModel"

enum class ApprovalDecision {
    APPROVE,
    SKIP,
    STOP,
}

enum class PilotPhase {
    IDLE,
    PLANNING,
    EXECUTING,
    SAFETY_PAUSE,
    GUIDING,
    DONE,
}

enum class AgentTab {
    PILOT,
    AGENT,
    SKILLS,
    MEMORY,
    STUDIO,
}

sealed interface StreamingUiState {
    data object Idle : StreamingUiState
    data class Thinking(val conversationId: Long) : StreamingUiState
    data class Streaming(
        val conversationId: Long,
        val partialText: String,
        val modelBadge: String,
    ) : StreamingUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class BhaiAgentViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getInstance(application)
    private val conversationDao = db.conversationDao()
    private val messageDao = db.messageDao()
    private val skillDao = db.skillDao()
    private val memoryDao = db.memoryDao()
    private val prefs = PreferencesRepository(application)
    private val aiConfigStore = AiConfigDataStore.getInstance(application)
    private val aiService = BhaiAgentAiService(application)
    private val skydiveEngine = SkydiveAiEngine(application)
    private val actionExecutor = AgentActionExecutor(application)

    private var activeGenerationJob: Job? = null
    private var activePilotJob: Job? = null
    private var pendingApprovalDeferred: CompletableDeferred<ApprovalDecision>? = null

    private val _selectedTab = MutableStateFlow(AgentTab.PILOT)
    val selectedTab: StateFlow<AgentTab> = _selectedTab.asStateFlow()

    // --- Skydive Pilot State ---
    private val _pilotPhase = MutableStateFlow(PilotPhase.IDLE)
    val pilotPhase: StateFlow<PilotPhase> = _pilotPhase.asStateFlow()

    private val _pilotSummary = MutableStateFlow("")
    val pilotSummary: StateFlow<String> = _pilotSummary.asStateFlow()

    private val _pilotStatusText = MutableStateFlow("")
    val pilotStatusText: StateFlow<String> = _pilotStatusText.asStateFlow()

    private val _pilotCommand = MutableStateFlow("")
    val pilotCommand: StateFlow<String> = _pilotCommand.asStateFlow()

    private val _pilotSteps = MutableStateFlow<List<PilotStep>>(emptyList())
    val pilotSteps: StateFlow<List<PilotStep>> = _pilotSteps.asStateFlow()

    private val _pendingApprovalStep = MutableStateFlow<PilotStep?>(null)
    val pendingApprovalStep: StateFlow<PilotStep?> = _pendingApprovalStep.asStateFlow()

    private val _guideImageUri = MutableStateFlow<Uri?>(null)
    val guideImageUri: StateFlow<Uri?> = _guideImageUri.asStateFlow()

    private val _guideGoal = MutableStateFlow("")
    val guideGoal: StateFlow<String> = _guideGoal.asStateFlow()

    private val _guideResult = MutableStateFlow<ScreenGuideResult?>(null)
    val guideResult: StateFlow<ScreenGuideResult?> = _guideResult.asStateFlow()

    private val _isGuiding = MutableStateFlow(false)
    val isGuiding: StateFlow<Boolean> = _isGuiding.asStateFlow()

    val hasAccessibility: StateFlow<Boolean> = BhaiAccessibilityService.isConnected
    val autonomousState: StateFlow<AutonomousUiState> = BhaiAccessibilityService.autonomousState

    private val _activeConversationId = MutableStateFlow<Long?>(null)
    val activeConversationId: StateFlow<Long?> = _activeConversationId.asStateFlow()

    private val _activeSlashMode = MutableStateFlow("/chat")
    val activeSlashMode: StateFlow<String> = _activeSlashMode.asStateFlow()

    private val _composerText = MutableStateFlow("")
    val composerText: StateFlow<String> = _composerText.asStateFlow()

    private val _attachedImageUri = MutableStateFlow<Uri?>(null)
    val attachedImageUri: StateFlow<Uri?> = _attachedImageUri.asStateFlow()

    private val _streamingState = MutableStateFlow<StreamingUiState>(StreamingUiState.Idle)
    val streamingState: StateFlow<StreamingUiState> = _streamingState.asStateFlow()

    private val _darkTheme = MutableStateFlow(prefs.getDarkTheme())
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _modelTier = MutableStateFlow(prefs.getModelTier())
    val modelTier: StateFlow<AgentModelTier> = _modelTier.asStateFlow()

    private val _autoSpeak = MutableStateFlow(prefs.getAutoSpeak())
    val autoSpeak: StateFlow<Boolean> = _autoSpeak.asStateFlow()

    private val _userName = MutableStateFlow(prefs.getUserName())
    val userName: StateFlow<String> = _userName.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _speakEvent = MutableStateFlow<String?>(null)
    val speakEvent: StateFlow<String?> = _speakEvent.asStateFlow()

    private val _isGeneratingSkill = MutableStateFlow(false)
    val isGeneratingSkill: StateFlow<Boolean> = _isGeneratingSkill.asStateFlow()

    private val _skillDraft = MutableStateFlow<GeneratedSkillDraft?>(null)
    val skillDraft: StateFlow<GeneratedSkillDraft?> = _skillDraft.asStateFlow()

    private val _isExtractingMemories = MutableStateFlow(false)
    val isExtractingMemories: StateFlow<Boolean> = _isExtractingMemories.asStateFlow()

    private val _extractedMemories = MutableStateFlow<List<ExtractedMemoryDraft>>(emptyList())
    val extractedMemories: StateFlow<List<ExtractedMemoryDraft>> = _extractedMemories.asStateFlow()

    val conversations: StateFlow<List<ConversationEntity>> = conversationDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val messages: StateFlow<List<MessageEntity>> = _activeConversationId
        .flatMapLatest { convId ->
            if (convId == null) flowOf(emptyList()) else messageDao.observeForConversation(convId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val skills: StateFlow<List<SkillEntity>> = skillDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memories: StateFlow<List<MemoryEntity>> = memoryDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- Universal Multi-Provider AI Config State ---
    val universalAiConfig: StateFlow<UniversalAiConfig> = aiConfigStore.configFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UniversalAiConfig())

    private val _isProbingAi = MutableStateFlow(false)
    val isProbingAi: StateFlow<Boolean> = _isProbingAi.asStateFlow()

    private val _aiProbeResult = MutableStateFlow<ConnectionProbeResult?>(null)
    val aiProbeResult: StateFlow<ConnectionProbeResult?> = _aiProbeResult.asStateFlow()

    // --- v2 Mission History & Step Budget ---
    val missionHistory: StateFlow<List<MissionHistoryEntry>> = MissionHistoryStore.history
    val missionSpeedPreset: StateFlow<MissionSpeedPreset> = MissionHistoryStore.speedPreset

    init {
        MissionHistoryStore.hydrate(application)
        viewModelScope.launch {
            if (skillDao.count() == 0) {
                skillDao.insertAll(SeedData.defaultSkills)
            }
            if (memoryDao.count() == 0) {
                memoryDao.insertAll(SeedData.defaultMemories)
            }
        }
        // Sync persisted floating orb toggle before accessibility connects
        BhaiAccessibilityService.setFloatingOrbEnabled(
            application,
            BhaiAccessibilityService.readFloatingOrbPref(application),
        )
    }

    fun selectTab(tab: AgentTab) {
        _selectedTab.value = tab
    }

    fun updateComposerText(text: String) {
        _composerText.value = text
    }

    fun setSlashMode(slash: String) {
        _activeSlashMode.value = slash
    }

    fun attachImage(uri: Uri?) {
        _attachedImageUri.value = uri
    }

    fun appendVoiceTranscript(transcript: String) {
        val current = _composerText.value.trim()
        _composerText.value = if (current.isEmpty()) transcript else "$current $transcript"
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun postSnackbar(message: String) {
        _snackbarMessage.value = message
    }

    fun consumeSpeakEvent() {
        _speakEvent.value = null
    }

    fun startNewChat() {
        stopGeneration()
        _activeConversationId.value = null
        _activeSlashMode.value = "/chat"
        _composerText.value = ""
        _attachedImageUri.value = null
        _selectedTab.value = AgentTab.AGENT
    }

    fun openConversation(conversation: ConversationEntity) {
        _activeConversationId.value = conversation.id
        _activeSlashMode.value = conversation.modeSlash
        _selectedTab.value = AgentTab.AGENT
    }

    fun deleteConversation(id: Long) {
        viewModelScope.launch {
            conversationDao.deleteById(id)
            if (_activeConversationId.value == id) {
                _activeConversationId.value = null
            }
        }
    }

    fun clearAllConversations() {
        viewModelScope.launch {
            stopGeneration()
            conversationDao.deleteAll()
            _activeConversationId.value = null
            _snackbarMessage.value = "All conversations cleared."
        }
    }

    fun stopGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        val state = _streamingState.value
        if (state is StreamingUiState.Streaming && state.partialText.isNotBlank()) {
            viewModelScope.launch {
                messageDao.insert(
                    MessageEntity(
                        conversationId = state.conversationId,
                        role = "model",
                        content = state.partialText + "\n\n_(Stopped)_",
                        modeSlash = _activeSlashMode.value,
                        modelBadge = state.modelBadge,
                    ),
                )
            }
        }
        _streamingState.value = StreamingUiState.Idle
    }

    fun sendMessage(overridePrompt: String? = null) {
        if (_streamingState.value !is StreamingUiState.Idle) return

        val rawInput = (overridePrompt ?: _composerText.value).trim()
        val imageUri = if (overridePrompt == null) _attachedImageUri.value else null
        if (rawInput.isEmpty() && imageUri == null) return

        // Detect leading slash command if user typed one
        val slashMatch = listOf("/code", "/plan", "/docs", "/video", "/fix", "/termux", "/chat")
            .firstOrNull { rawInput.startsWith("$it ") || rawInput == it }
        val modeSlash = slashMatch ?: _activeSlashMode.value
        _activeSlashMode.value = modeSlash

        val promptForModel = rawInput.ifEmpty { "Analyze the attached image." }

        if (overridePrompt == null) {
            _composerText.value = ""
            _attachedImageUri.value = null
        }

        activeGenerationJob = viewModelScope.launch {
            val convId = ensureConversation(promptForModel, modeSlash)
            val priorHistory = messageDao.getForConversation(convId)

            messageDao.insert(
                MessageEntity(
                    conversationId = convId,
                    role = "user",
                    content = promptForModel,
                    modeSlash = modeSlash,
                    imageUri = imageUri?.toString(),
                ),
            )
            conversationDao.touch(convId, modeSlash, System.currentTimeMillis())

            _streamingState.value = StreamingUiState.Thinking(convId)

            try {
                val bitmap = imageUri?.let {
                    aiService.decodeScaledBitmap(getApplication(), it)
                }
                val activeSkills = skillDao.getActiveSkills()
                val enabledMemories = memoryDao.getEnabledMemories()

                val (finalText, modelBadge) = aiService.streamReply(
                    historyMessages = priorHistory,
                    userPrompt = promptForModel,
                    attachedBitmap = bitmap,
                    modeSlash = modeSlash,
                    modelTier = _modelTier.value,
                    activeSkills = activeSkills,
                    enabledMemories = enabledMemories,
                    userName = _userName.value,
                    onChunk = { partial, usedFallback ->
                        val badge = if (usedFallback) "FAST • AUTO" else _modelTier.value.badge
                        _streamingState.value = StreamingUiState.Streaming(convId, partial, badge)
                    },
                )

                val cleaned = finalText.trim()
                if (cleaned.isNotEmpty()) {
                    messageDao.insert(
                        MessageEntity(
                            conversationId = convId,
                            role = "model",
                            content = cleaned,
                            modeSlash = modeSlash,
                            modelBadge = modelBadge,
                        ),
                    )
                    if (_autoSpeak.value) {
                        _speakEvent.value = cleaned
                    }
                } else {
                    messageDao.insert(
                        MessageEntity(
                            conversationId = convId,
                            role = "model",
                            content = "Model returned an empty response. Please try again.",
                            modeSlash = modeSlash,
                            isError = true,
                        ),
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI generation timed out", e)
                messageDao.insert(
                    MessageEntity(
                        conversationId = convId,
                        role = "model",
                        content = "Response timed out. Please try again or switch to Fast mode.",
                        modeSlash = modeSlash,
                        isError = true,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI generation failed", e)
                messageDao.insert(
                    MessageEntity(
                        conversationId = convId,
                        role = "model",
                        content = e.localizedMessage ?: "Could not reach BHAI AGENT. Check connection and retry.",
                        modeSlash = modeSlash,
                        isError = true,
                    ),
                )
            } finally {
                _streamingState.value = StreamingUiState.Idle
                activeGenerationJob = null
            }
        }
    }

    fun retryLastUserMessage() {
        val currentMessages = messages.value
        val lastUser = currentMessages.lastOrNull { it.role == "user" } ?: return
        val lastError = currentMessages.lastOrNull { it.isError }
        viewModelScope.launch {
            if (lastError != null) {
                messageDao.deleteById(lastError.id)
            }
            sendMessage(overridePrompt = lastUser.content)
        }
    }

    private suspend fun ensureConversation(firstPrompt: String, modeSlash: String): Long {
        val existing = _activeConversationId.value
        if (existing != null) return existing
        val cleanTitle = firstPrompt
            .replace(Regex("^/[a-z]+\\s*"), "")
            .trim()
            .take(44)
            .ifEmpty { "New Agent Chat" }
        val newId = conversationDao.insert(
            ConversationEntity(
                title = cleanTitle,
                modeSlash = modeSlash,
            ),
        )
        _activeConversationId.value = newId
        return newId
    }

    // --- Skills ---

    fun toggleSkill(skill: SkillEntity) {
        viewModelScope.launch {
            skillDao.update(skill.copy(isActive = !skill.isActive))
        }
    }

    fun saveSkill(
        existingId: Long = 0,
        name: String,
        slashTag: String,
        category: String,
        description: String,
        systemPrompt: String,
        starterPrompt: String,
        isActive: Boolean = true,
    ) {
        val normalizedSlash = slashTag.trim().lowercase().let {
            if (it.startsWith("/")) it else "/$it"
        }.replace(Regex("[^a-z0-9/_-]"), "").ifEmpty { "/custom" }

        viewModelScope.launch {
            val entity = SkillEntity(
                id = existingId,
                name = name.trim().ifEmpty { "Custom Skill" },
                slashTag = normalizedSlash,
                category = category.ifBlank { "Custom" },
                description = description.trim(),
                systemPrompt = systemPrompt.trim(),
                starterPrompt = starterPrompt.trim().ifEmpty { "$normalizedSlash Assist me with this task" },
                isActive = isActive,
                isBuiltIn = false,
            )
            skillDao.insert(entity)
            _snackbarMessage.value = "Skill saved: ${entity.name}"
        }
    }

    fun deleteSkill(skill: SkillEntity) {
        viewModelScope.launch {
            skillDao.delete(skill)
            _snackbarMessage.value = "Deleted skill: ${skill.name}"
        }
    }

    fun runSkill(skill: SkillEntity) {
        viewModelScope.launch {
            if (!skill.isActive) {
                skillDao.update(skill.copy(isActive = true))
            }
        }
        _activeSlashMode.value = skill.slashTag.takeIf { s ->
            s in listOf("/chat", "/code", "/plan", "/docs", "/video", "/fix", "/termux")
        } ?: "/chat"
        _composerText.value = skill.starterPrompt
        _selectedTab.value = AgentTab.AGENT
    }

    fun generateSkillWithAi(idea: String) {
        if (idea.isBlank() || _isGeneratingSkill.value) return
        viewModelScope.launch {
            _isGeneratingSkill.value = true
            try {
                _skillDraft.value = aiService.generateSkillDraft(idea.trim())
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Skill generation timed out", e)
                _snackbarMessage.value = "Skill generation timed out. Please retry."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Skill generation failed", e)
                _snackbarMessage.value = e.localizedMessage ?: "Failed to generate skill."
            } finally {
                _isGeneratingSkill.value = false
            }
        }
    }

    fun consumeSkillDraft() {
        _skillDraft.value = null
    }

    // --- Memory ---

    fun addOrUpdateMemory(
        existingId: Long = 0,
        title: String,
        content: String,
        category: String,
        isEnabled: Boolean = true,
    ) {
        if (title.isBlank() || content.isBlank()) return
        viewModelScope.launch {
            memoryDao.insert(
                MemoryEntity(
                    id = existingId,
                    title = title.trim(),
                    content = content.trim(),
                    category = category.ifBlank { "Fact" },
                    isEnabled = isEnabled,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            _snackbarMessage.value = "Memory saved."
        }
    }

    fun toggleMemory(memory: MemoryEntity) {
        viewModelScope.launch {
            memoryDao.update(memory.copy(isEnabled = !memory.isEnabled, updatedAt = System.currentTimeMillis()))
        }
    }

    fun deleteMemory(memory: MemoryEntity) {
        viewModelScope.launch {
            memoryDao.delete(memory)
        }
    }

    fun extractMemoriesFromActiveChat() {
        val currentMessages = messages.value
        if (currentMessages.isEmpty()) {
            _snackbarMessage.value = "Start a conversation first to extract memories."
            return
        }
        if (_isExtractingMemories.value) return
        viewModelScope.launch {
            _isExtractingMemories.value = true
            try {
                val suggestions = aiService.extractMemoriesFromConversation(currentMessages)
                if (suggestions.isEmpty()) {
                    _snackbarMessage.value = "No new durable facts found in this chat."
                } else {
                    _extractedMemories.value = suggestions
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Memory extraction timed out", e)
                _snackbarMessage.value = "Extraction timed out. Please retry."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Memory extraction failed", e)
                _snackbarMessage.value = e.localizedMessage ?: "Failed to extract memories."
            } finally {
                _isExtractingMemories.value = false
            }
        }
    }

    fun saveExtractedMemory(draft: ExtractedMemoryDraft) {
        viewModelScope.launch {
            memoryDao.insert(
                MemoryEntity(
                    title = draft.title,
                    content = draft.content,
                    category = draft.category,
                    isEnabled = true,
                ),
            )
            _extractedMemories.value = _extractedMemories.value - draft
            _snackbarMessage.value = "Added \"${draft.title}\" to memory."
        }
    }

    fun dismissExtractedMemories() {
        _extractedMemories.value = emptyList()
    }

    // --- Preferences & Export ---

    fun setDarkTheme(enabled: Boolean) {
        _darkTheme.value = enabled
        prefs.setDarkTheme(enabled)
    }

    fun setModelTier(tier: AgentModelTier) {
        _modelTier.value = tier
        prefs.setModelTier(tier)
    }

    fun setAutoSpeak(enabled: Boolean) {
        _autoSpeak.value = enabled
        prefs.setAutoSpeak(enabled)
    }

    fun setUserName(name: String) {
        _userName.value = name.trim()
        prefs.setUserName(name)
        _snackbarMessage.value = "Profile updated."
    }

    // --- Universal Multi-Provider AI Config Actions ---

    fun saveUniversalAiConfig(
        provider: AiProvider,
        apiKey: String,
        modelName: String,
        customBaseUrl: String,
        autoFastModel: Boolean,
    ) {
        viewModelScope.launch {
            val saved = aiConfigStore.saveConfig(
                provider = provider,
                apiKey = apiKey,
                modelName = modelName,
                customBaseUrl = customBaseUrl,
                autoFastModel = autoFastModel,
            )
            val resolved = UniversalAiNormalizer.resolve(saved)
            _aiProbeResult.value = null
            _snackbarMessage.value = if (resolved.sanitizedKey.isBlank()) {
                "AI settings saved (built-in / offline fallback)."
            } else {
                "Saved ${resolved.provider.displayName} • ${resolved.primaryModel}"
            }
        }
    }

    fun toggleAutoFastModel(enabled: Boolean) {
        viewModelScope.launch {
            aiConfigStore.setAutoFastModel(enabled)
        }
    }

    fun testAndProbeUniversalAi(
        provider: AiProvider,
        apiKey: String,
        modelName: String,
        customBaseUrl: String,
        autoFastModel: Boolean,
    ) {
        if (_isProbingAi.value) return
        viewModelScope.launch {
            _isProbingAi.value = true
            _aiProbeResult.value = null
            try {
                val saved = aiConfigStore.saveConfig(
                    provider = provider,
                    apiKey = apiKey,
                    modelName = modelName,
                    customBaseUrl = customBaseUrl,
                    autoFastModel = autoFastModel,
                )
                val result = UniversalAiClient.probeAndSelectFastest(getApplication(), saved)
                _aiProbeResult.value = result
                _snackbarMessage.value = result.message
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI probe failed", e)
                _snackbarMessage.value = "সার্ভারে সংযোগ যাচাই করা যায়নি। সেটিংস চেক করুন।"
            } finally {
                _isProbingAi.value = false
            }
        }
    }

    fun clearUniversalApiKey() {
        viewModelScope.launch {
            aiConfigStore.clearCustomKey()
            _aiProbeResult.value = null
            _snackbarMessage.value = "Saved API key removed."
        }
    }

    fun setMissionSpeedPreset(preset: MissionSpeedPreset) {
        MissionHistoryStore.setSpeedPreset(getApplication(), preset)
        _snackbarMessage.value = "Mission step budget: ${preset.label} (${preset.maxSteps} steps)"
    }

    fun clearMissionHistory() {
        MissionHistoryStore.clear(getApplication())
        _snackbarMessage.value = "Mission history cleared."
    }

    fun buildMarkdownTranscript(): String {
        val conv = conversations.value.firstOrNull { it.id == _activeConversationId.value }
        val msgs = messages.value
        if (msgs.isEmpty()) return ""
        return buildString {
            appendLine("# ${conv?.title ?: "BHAI AGENT Chat"}")
            appendLine("_Exported from BHAI AGENT (Developed by Saidul)_")
            appendLine()
            msgs.forEach { msg ->
                val sender = if (msg.role == "user") "**You**" else "**BHAI AGENT**"
                appendLine("### $sender (${msg.modeSlash})")
                appendLine(msg.content)
                appendLine()
            }
        }
    }

    // --- Skydive Pilot Actions ---

    fun updatePilotCommand(command: String) {
        _pilotCommand.value = command
    }

    fun updateGuideGoal(goal: String) {
        _guideGoal.value = goal
    }

    fun setGuideImage(uri: Uri?) {
        _guideImageUri.value = uri
        _guideResult.value = null
    }

    fun setFloatingOrbEnabled(enabled: Boolean) {
        BhaiAccessibilityService.setFloatingOrbEnabled(getApplication(), enabled)
        _snackbarMessage.value = if (enabled) {
            "Floating voice orb enabled."
        } else {
            "Floating voice orb hidden."
        }
    }

    fun submitAutonomousApproval(decision: OrbApprovalDecision) {
        BhaiAccessibilityService.instance?.submitApproval(decision)
    }

    fun stopAutonomousGoal() {
        BhaiAccessibilityService.instance?.stopAutonomousGoal("Stopped by user.")
    }

    fun stopPilot() {
        pendingApprovalDeferred?.complete(ApprovalDecision.STOP)
        pendingApprovalDeferred = null
        activePilotJob?.cancel()
        activePilotJob = null
        _pendingApprovalStep.value = null
        _pilotPhase.value = PilotPhase.IDLE
        _pilotStatusText.value = "Stopped by user — you have control."
        BhaiAccessibilityService.instance?.stopAutonomousGoal("Stopped by user.")
    }

    fun submitApprovalDecision(decision: ApprovalDecision) {
        pendingApprovalDeferred?.complete(decision)
        pendingApprovalDeferred = null
        _pendingApprovalStep.value = null
    }

    fun runPilotCommand(overrideCommand: String? = null) {
        val command = (overrideCommand ?: _pilotCommand.value).trim()
        if (command.isEmpty()) return
        if (overrideCommand != null) {
            _pilotCommand.value = command
        }

        // When Accessibility Pilot is ON, run the true Skydive closed-loop autonomous agent
        val liveSvc = BhaiAccessibilityService.instance
        if (liveSvc != null) {
            activePilotJob?.cancel()
            _pendingApprovalStep.value = null
            _pilotSteps.value = emptyList()
            _pilotPhase.value = PilotPhase.IDLE
            _pilotSummary.value = "Autonomous loop active"
            _pilotStatusText.value = "Running step-by-step on your live screen…"
            liveSvc.startAutonomousGoal(command)
            return
        }

        activePilotJob?.cancel()
        _pendingApprovalStep.value = null
        _pilotSteps.value = emptyList()
        _pilotPhase.value = PilotPhase.PLANNING
        _pilotSummary.value = "Planning mission…"
        _pilotStatusText.value = "Analyzing \"$command\""

        activePilotJob = viewModelScope.launch {
            try {
                val svc = BhaiAccessibilityService.instance
                val screenSnapshot = svc?.readVisibleScreenSummary(25).orEmpty()
                val plan = skydiveEngine.planActions(
                    userCommand = command,
                    screenSummary = screenSnapshot,
                    hasAccessibility = svc != null,
                )

                _pilotSummary.value = plan.summary
                _pilotStatusText.value = plan.spokenReply
                _pilotSteps.value = plan.steps
                _speakEvent.value = plan.spokenReply

                _pilotPhase.value = PilotPhase.EXECUTING

                var aborted = false
                for (index in plan.steps.indices) {
                    if (aborted) break
                    var current = _pilotSteps.value[index]

                    if (current.requiresApproval) {
                        updatePilotStep(index) { it.copy(status = PilotStepStatus.AWAITING_APPROVAL) }
                        _pilotPhase.value = PilotPhase.SAFETY_PAUSE
                        _pilotStatusText.value = "Paused for safety: confirm \"${current.title}\""
                        _pendingApprovalStep.value = current

                        val deferred = CompletableDeferred<ApprovalDecision>()
                        pendingApprovalDeferred = deferred
                        val decision = deferred.await()
                        _pendingApprovalStep.value = null

                        when (decision) {
                            ApprovalDecision.STOP -> {
                                updatePilotStep(index) {
                                    it.copy(status = PilotStepStatus.SKIPPED, resultMessage = "Stopped by user")
                                }
                                aborted = true
                                continue
                            }
                            ApprovalDecision.SKIP -> {
                                updatePilotStep(index) {
                                    it.copy(status = PilotStepStatus.SKIPPED, resultMessage = "Skipped by user")
                                }
                                _pilotPhase.value = PilotPhase.EXECUTING
                                continue
                            }
                            ApprovalDecision.APPROVE -> {
                                _pilotPhase.value = PilotPhase.EXECUTING
                            }
                        }
                    }

                    current = _pilotSteps.value[index]
                    updatePilotStep(index) { it.copy(status = PilotStepStatus.RUNNING) }
                    _pilotStatusText.value = "Running: ${current.title}"

                    val result = actionExecutor.execute(current)
                    updatePilotStep(index) {
                        it.copy(
                            status = if (result.success) PilotStepStatus.DONE else PilotStepStatus.FAILED,
                            resultMessage = result.message,
                        )
                    }
                    if (!result.success) {
                        _snackbarMessage.value = result.message
                    }
                    delay(450L)
                }

                if (aborted) {
                    _pilotPhase.value = PilotPhase.IDLE
                    _pilotStatusText.value = "Mission cancelled — you took over."
                } else {
                    _pilotPhase.value = PilotPhase.DONE
                    val doneCount = _pilotSteps.value.count { it.status == PilotStepStatus.DONE }
                    _pilotStatusText.value = "Completed $doneCount of ${_pilotSteps.value.size} actions."
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Pilot planning timed out", e)
                _pilotPhase.value = PilotPhase.IDLE
                _pilotSummary.value = "Mission timed out"
                _pilotStatusText.value = "Try a shorter command or retry."
                _snackbarMessage.value = "Pilot timed out. Please retry."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Pilot mission failed", e)
                _pilotPhase.value = PilotPhase.IDLE
                _pilotSummary.value = "Mission failed"
                _pilotStatusText.value = e.localizedMessage ?: "Unable to plan action."
                _snackbarMessage.value = _pilotStatusText.value
            } finally {
                _pendingApprovalStep.value = null
                activePilotJob = null
            }
        }
    }

    private fun updatePilotStep(index: Int, transform: (PilotStep) -> PilotStep) {
        val list = _pilotSteps.value.toMutableList()
        if (index in list.indices) {
            list[index] = transform(list[index])
            _pilotSteps.value = list
        }
    }

    fun analyzeGuideScreenshot() {
        val uri = _guideImageUri.value ?: return
        if (_isGuiding.value) return
        viewModelScope.launch {
            _isGuiding.value = true
            _pilotPhase.value = PilotPhase.GUIDING
            _pilotSummary.value = "Scanning screenshot…"
            _pilotStatusText.value = "Finding exact tap targets"
            try {
                val bmp: Bitmap? = aiService.decodeScaledBitmap(getApplication(), uri)
                if (bmp == null) {
                    _snackbarMessage.value = "Could not load selected screenshot."
                    _pilotPhase.value = PilotPhase.IDLE
                    return@launch
                }
                val result = skydiveEngine.annotateScreenshot(bmp, _guideGoal.value.trim())
                _guideResult.value = result
                _pilotSummary.value = result.summary
                _pilotStatusText.value = result.spokenGuide
                _pilotPhase.value = PilotPhase.DONE
                _speakEvent.value = result.spokenGuide
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Screenshot guide timed out", e)
                _snackbarMessage.value = "Screenshot analysis timed out. Retry."
                _pilotPhase.value = PilotPhase.IDLE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Screenshot guide failed", e)
                _snackbarMessage.value = e.localizedMessage ?: "Failed to analyze screenshot."
                _pilotPhase.value = PilotPhase.IDLE
            } finally {
                _isGuiding.value = false
            }
        }
    }

    /**
     * Native Gemini audio turn for continuous Skydive Live Voice in Pilot.
     * Single persistent AudioRecord stays open — zero restart beeps.
     */
    fun handlePilotVoiceAudio(
        wavBytes: ByteArray,
        preferredLangHint: String,
        onHeard: (String) -> Unit,
        onFinished: (spokenReply: String) -> Unit,
    ) {
        activePilotJob?.cancel()
        _pendingApprovalStep.value = null
        _pilotSteps.value = emptyList()
        _pilotPhase.value = PilotPhase.PLANNING
        _pilotSummary.value = "Listening to your voice…"
        _pilotStatusText.value = "Understanding speech directly…"

        activePilotJob = viewModelScope.launch {
            var replyToSpeak = ""
            try {
                val svc = BhaiAccessibilityService.instance
                // When Accessibility Pilot is ON, transcribe audio and launch closed-loop autonomous agent
                if (svc != null) {
                    val transcript = skydiveEngine.transcribeAudioOnly(wavBytes, preferredLangHint).trim()
                    if (transcript.isBlank()) {
                        _pilotPhase.value = PilotPhase.IDLE
                        _pilotSummary.value = "Standing by"
                        _pilotStatusText.value = "Mic is open — speak naturally whenever ready."
                        return@launch
                    }
                    onHeard(transcript)
                    _pilotCommand.value = transcript
                    _pilotPhase.value = PilotPhase.IDLE
                    _pilotSummary.value = "Autonomous loop started"
                    _pilotStatusText.value = "Executing \"$transcript\" step by step…"
                    svc.startAutonomousGoal(transcript)
                    return@launch
                }

                val screenSnapshot = svc?.readVisibleScreenSummary(25).orEmpty()
                val plan = skydiveEngine.processVoiceTurnAudio(
                    wavBytes = wavBytes,
                    preferredLangHint = preferredLangHint,
                    screenSummary = screenSnapshot,
                    hasAccessibility = svc != null,
                )

                if (plan.heardText.isBlank() && plan.steps.isEmpty()) {
                    // Quiet background sound — return silently to steady listening
                    _pilotPhase.value = PilotPhase.IDLE
                    _pilotSummary.value = "Standing by"
                    _pilotStatusText.value = "Mic is open — speak naturally whenever ready."
                    return@launch
                }

                onHeard(plan.heardText)
                _pilotCommand.value = plan.heardText
                _pilotSummary.value = plan.summary.ifBlank { plan.heardText.take(44) }
                _pilotStatusText.value = plan.spokenReply
                replyToSpeak = plan.spokenReply

                if (plan.steps.isEmpty()) {
                    _pilotPhase.value = PilotPhase.DONE
                    return@launch
                }

                _pilotSteps.value = plan.steps
                _pilotPhase.value = PilotPhase.EXECUTING

                var aborted = false
                for (index in plan.steps.indices) {
                    if (aborted) break
                    var current = _pilotSteps.value[index]

                    if (current.requiresApproval) {
                        updatePilotStep(index) { it.copy(status = PilotStepStatus.AWAITING_APPROVAL) }
                        _pilotPhase.value = PilotPhase.SAFETY_PAUSE
                        _pilotStatusText.value = "Paused for safety: confirm \"${current.title}\""
                        _pendingApprovalStep.value = current

                        val deferred = CompletableDeferred<ApprovalDecision>()
                        pendingApprovalDeferred = deferred
                        val decision = deferred.await()
                        _pendingApprovalStep.value = null

                        when (decision) {
                            ApprovalDecision.STOP -> {
                                updatePilotStep(index) {
                                    it.copy(status = PilotStepStatus.SKIPPED, resultMessage = "Stopped by user")
                                }
                                aborted = true
                                continue
                            }
                            ApprovalDecision.SKIP -> {
                                updatePilotStep(index) {
                                    it.copy(status = PilotStepStatus.SKIPPED, resultMessage = "Skipped by user")
                                }
                                _pilotPhase.value = PilotPhase.EXECUTING
                                continue
                            }
                            ApprovalDecision.APPROVE -> {
                                _pilotPhase.value = PilotPhase.EXECUTING
                            }
                        }
                    }

                    current = _pilotSteps.value[index]
                    updatePilotStep(index) { it.copy(status = PilotStepStatus.RUNNING) }
                    _pilotStatusText.value = "Running: ${current.title}"

                    val result = actionExecutor.execute(current)
                    updatePilotStep(index) {
                        it.copy(
                            status = if (result.success) PilotStepStatus.DONE else PilotStepStatus.FAILED,
                            resultMessage = result.message,
                        )
                    }
                    delay(400L)
                }

                _pilotPhase.value = if (aborted) PilotPhase.IDLE else PilotPhase.DONE
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Voice turn timed out", e)
                _pilotPhase.value = PilotPhase.IDLE
                _pilotSummary.value = "Timed out"
                _pilotStatusText.value = "Please say that again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Voice turn failed", e)
                _pilotPhase.value = PilotPhase.IDLE
                _pilotSummary.value = "Voice error"
                _pilotStatusText.value = e.localizedMessage ?: "Could not process voice audio."
                _snackbarMessage.value = _pilotStatusText.value
            } finally {
                _pendingApprovalStep.value = null
                activePilotJob = null
                onFinished(replyToSpeak)
            }
        }
    }

    /**
     * Native Gemini audio transcription for continuous inline voice in Chat.
     */
    fun handleChatVoiceAudio(
        wavBytes: ByteArray,
        preferredLangHint: String,
        onFinished: () -> Unit,
    ) {
        viewModelScope.launch {
            try {
                val transcript = skydiveEngine.transcribeAudioOnly(wavBytes, preferredLangHint)
                if (transcript.isNotBlank()) {
                    appendVoiceTranscript(transcript)
                    sendMessage()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat voice transcription failed", e)
                _snackbarMessage.value = e.localizedMessage ?: "Could not transcribe voice audio."
            } finally {
                onFinished()
            }
        }
    }
}
