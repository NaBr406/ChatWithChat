package cn.nabr.chatwithchat.presentation.ui.chat

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import cn.nabr.chatwithchat.data.context.ContextCheckpointRepository
import cn.nabr.chatwithchat.data.context.ContextRange
import cn.nabr.chatwithchat.data.context.ContextStrategy
import cn.nabr.chatwithchat.data.context.semanticAssistantContent
import cn.nabr.chatwithchat.data.context.stripInternalStickerMarkers
import cn.nabr.chatwithchat.data.database.entity.ACTIVE_REVISION_LATEST
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.database.entity.SessionTextSkillBinding
import cn.nabr.chatwithchat.data.database.entity.effectiveContent
import cn.nabr.chatwithchat.data.database.entity.effectiveStickerRefs
import cn.nabr.chatwithchat.data.database.entity.effectiveThoughts
import cn.nabr.chatwithchat.data.database.entity.effectiveToolProgress
import cn.nabr.chatwithchat.data.database.entity.effectiveTokenUsage
import cn.nabr.chatwithchat.data.database.entity.isEffectivelyBlank
import cn.nabr.chatwithchat.data.database.entity.resetActiveRevision
import cn.nabr.chatwithchat.data.database.entity.selectRevision
import cn.nabr.chatwithchat.data.database.entity.snapshotLatestAssistantRevision
import cn.nabr.chatwithchat.data.memory.PreparedMemoryContext
import cn.nabr.chatwithchat.data.model.AvailableChatModel
import cn.nabr.chatwithchat.data.model.ChatPlatformConfig
import cn.nabr.chatwithchat.data.model.LastSelectedModel
import cn.nabr.chatwithchat.data.model.ChatAttachment
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.model.coerceReasoningModeForModel
import cn.nabr.chatwithchat.data.model.defaultReasoningMode
import cn.nabr.chatwithchat.data.model.reasoningModesForModel
import cn.nabr.chatwithchat.data.repository.AttachmentUploadCoordinator
import cn.nabr.chatwithchat.data.repository.ChatRepository
import cn.nabr.chatwithchat.data.repository.MemoryRepository
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.richcontent.RichContentParser
import cn.nabr.chatwithchat.data.richcontent.interaction.RichInteractionEvent
import cn.nabr.chatwithchat.data.richcontent.interaction.RichInteractionIdentity
import cn.nabr.chatwithchat.data.richcontent.interaction.RichInteractionResult
import cn.nabr.chatwithchat.data.richcontent.interaction.RichInteractionRuntime
import cn.nabr.chatwithchat.data.textskill.ChatRequestContext
import cn.nabr.chatwithchat.data.textskill.PendingTextSkillSelection
import cn.nabr.chatwithchat.data.textskill.SelectedTextSkill
import cn.nabr.chatwithchat.data.textskill.SkillInvocationSource
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationCandidate
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationCompiler
import cn.nabr.chatwithchat.data.textskill.TextSkillPackageRepository
import cn.nabr.chatwithchat.data.textskill.TextSkillSelectionScope
import cn.nabr.chatwithchat.data.textskill.TextSkillVariantKey
import cn.nabr.chatwithchat.data.textskill.selectionKey
import cn.nabr.chatwithchat.data.textskill.toSelectableTextSkills
import cn.nabr.chatwithchat.data.title.ChatTitleGenerationService
import cn.nabr.chatwithchat.data.tool.AskUserQuestionAnswer
import cn.nabr.chatwithchat.data.tool.AskUserQuestionBroker
import cn.nabr.chatwithchat.data.tool.ToolApprovalBroker
import cn.nabr.chatwithchat.di.ApplicationScope
import cn.nabr.chatwithchat.presentation.ui.chat.richcontent.RichUiComponents
import cn.nabr.chatwithchat.util.AttachmentPayloadCache
import cn.nabr.chatwithchat.util.FileUtils
import cn.nabr.chatwithchat.util.formatCurrentDate
import cn.nabr.chatwithchat.util.getPlatformName
import cn.nabr.chatwithchat.util.handleStates
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Collections
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    @param:ApplicationContext private val context: Context,
    private val chatRepository: ChatRepository,
    private val contextCheckpointRepository: ContextCheckpointRepository,
    private val settingRepository: SettingRepository,
    private val memoryRepository: MemoryRepository,
    private val chatTitleGenerationService: ChatTitleGenerationService,
    private val attachmentUploadCoordinator: AttachmentUploadCoordinator,
    private val toolApprovalBroker: ToolApprovalBroker,
    private val askUserQuestionBroker: AskUserQuestionBroker,
    private val textSkillPackageRepository: TextSkillPackageRepository,
    private val textSkillInvocationCompiler: TextSkillInvocationCompiler,
    private val chatTurnCoordinator: ChatTurnCoordinator,
    @param:ApplicationScope private val applicationScope: CoroutineScope
) : ViewModel() {
    sealed class LoadingState {
        data object Idle : LoadingState()
        data object Loading : LoadingState()
    }

    data class GroupedMessages(
        val userMessages: List<MessageV2> = listOf(),
        val assistantMessages: List<List<MessageV2>> = listOf()
    )

    enum class MessageEditRole {
        USER,
        ASSISTANT
    }

    data class MessageEditSession(
        val message: MessageV2,
        val role: MessageEditRole,
        val turnIndex: Int? = null,
        val platformIndex: Int? = null,
        val attachments: List<ChatAttachmentDraft> = emptyList()
    )

    private data class ResolvedChatPlatform(
        val platform: PlatformV2,
        val reasoningMode: ReasoningMode
    )

    private val routeChatRoomId: Int = checkNotNull(savedStateHandle["chatRoomId"])
    private val launchState = ChatLaunchState(savedStateHandle, routeChatRoomId)
    private val chatRoomId: Int
        get() = launchState.chatRoomId

    /**
     * Which of [chatTurnCoordinator]'s turns belong to this screen.
     *
     * Recomputed on every read rather than cached: a new chat's key changes the moment its first save
     * assigns an id, and from then on the id-based key is what makes one-turn-per-chat true.
     */
    private val turnKey: String
        get() = turnKeyFor(chatRoomId, launchState.draftTurnNonce)

    /**
     * [turnKey] as a stream, because it changes exactly once per new chat.
     *
     * A chat sends while it still has id `0`, gets saved, and from that moment keys on `chat:<id>`
     * instead of its draft nonce. A mirror that read the key once would go on watching the nonce and
     * never see the turn it just started — the sending screen would sit on the user's message forever
     * while the answer streamed into a flow nobody was reading. Republished from [_chatRoom] because
     * that is what the save updates, together with the launch state the key is derived from.
     */
    private val turnKeyFlow: StateFlow<String> by lazy {
        _chatRoom
            .map { turnKey }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Eagerly, turnKey)
    }
    private val enabledPlatformString: String = checkNotNull(savedStateHandle["enabledPlatforms"])
    private val initialQuestion: String = Uri.decode(savedStateHandle.get<String>("initialQuestion").orEmpty())
    private val initialModel: String = Uri.decode(savedStateHandle.get<String>("initialModel").orEmpty())
    private val initialRequestId: Int = savedStateHandle["initialRequestId"] ?: 0
    private val initialAttachmentPaths: List<String> = Uri.decode(savedStateHandle.get<String>("initialAttachments").orEmpty())
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .toList()

    /**
     * Skills the user picked on the landing page, before this chat existed.
     *
     * Only used to seed the in-memory selections below, and only when they have no saved state of
     * their own yet: after that the SavedStateHandle copy is the source of truth, so a pick the user
     * removed does not come back when the process is recreated.
     */
    private val initialTextSkills: List<PendingTextSkillSelection> = decodePendingTextSkillSelections(
        Uri.decode(savedStateHandle.get<String>("initialTextSkills").orEmpty())
    )
    private val initialEnabledPlatformsInChat = enabledPlatformString.split(',').filter { it.isNotBlank() }
    val enabledPlatformsInChat: List<String>
        get() = _chatRoom.value.enabledPlatform

    private val currentTimeStamp: Long
        get() = System.currentTimeMillis() / 1000

    private val _chatRoom = MutableStateFlow(ChatRoomV2(id = -1, title = "", enabledPlatform = initialEnabledPlatformsInChat))
    val chatRoom = _chatRoom.asStateFlow()

    private val _isChatTitleDialogOpen = MutableStateFlow(false)
    val isChatTitleDialogOpen = _isChatTitleDialogOpen.asStateFlow()

    private val _messageEditSession = MutableStateFlow<MessageEditSession?>(null)
    val messageEditSession = _messageEditSession.asStateFlow()

    private val _isSelectTextSheetOpen = MutableStateFlow(false)
    val isSelectTextSheetOpen = _isSelectTextSheetOpen.asStateFlow()

    private val _chatPlatformModels = MutableStateFlow<Map<String, ChatPlatformConfig>>(emptyMap())
    val chatPlatformModels = _chatPlatformModels.asStateFlow()

    private val _lastSelectedModel = MutableStateFlow<LastSelectedModel?>(null)
    val lastSelectedModel = _lastSelectedModel.asStateFlow()

    private val _currentReasoningMode = MutableStateFlow(ReasoningMode.AUTO)
    val currentReasoningMode = _currentReasoningMode.asStateFlow()

    private val _availableChatModels = MutableStateFlow(listOf<AvailableChatModel>())
    val availableChatModels = _availableChatModels.asStateFlow()

    private val memoryEnabledState = MutableStateFlow(false)

    // All platforms configured in app (including disabled)
    private val _platformsInApp = MutableStateFlow(listOf<PlatformV2>())
    val platformsInApp = _platformsInApp.asStateFlow()

    // Enabled platforms list in app
    private val _enabledPlatformsInApp = MutableStateFlow(listOf<PlatformV2>())
    val enabledPlatformsInApp = _enabledPlatformsInApp.asStateFlow()

    // User input used for the chat composer
    val question = TextFieldState()
    internal val cloudQuestion = TextFieldState()
    private val _cloudEdit = MutableStateFlow<CloudChatRun?>(null)
    internal val cloudEdit = _cloudEdit.asStateFlow()
    private var preparingCloudTurn = false

    private val richInteractionHost = RichInteractionHostController(
        runtime = RichInteractionRuntime(RichUiComponents.registry.interactionRegistry),
        parser = RichContentParser(RichUiComponents.registry.catalog)
    )
    private val richInteractionTurnKeys = ChatTurnKeyRegistry()
    private var richInteractionActiveSlot: Pair<Int, Int>? = null
    private val _interactionVersion = MutableStateFlow(0L)
    val interactionVersion = _interactionVersion.asStateFlow()

    // Selected attachment drafts for current message
    private val _selectedAttachments = MutableStateFlow(listOf<ChatAttachmentDraft>())
    val selectedAttachments = _selectedAttachments.asStateFlow()

    private val _attachmentNotice = MutableStateFlow<String?>(null)
    val attachmentNotice = _attachmentNotice.asStateFlow()
    private val _oneShotTextSkills = MutableStateFlow(
        savedStateHandle.get<String>(ONE_SHOT_TEXT_SKILLS_STATE_KEY)
            ?.let { encoded -> runCatching { TEXT_SKILL_SELECTION_JSON.decodeFromString<List<SelectedTextSkill>>(encoded) }.getOrNull().orEmpty() }
            ?: initialTextSkills.skillsInScope(TextSkillSelectionScope.ONE_SHOT)
    )
    val oneShotTextSkills = _oneShotTextSkills.asStateFlow()
    private val _availableTextSkills = MutableStateFlow<List<SelectedTextSkill>>(emptyList())
    val availableTextSkills = _availableTextSkills.asStateFlow()
    private val _sessionTextSkills = MutableStateFlow<List<SessionTextSkillBinding>>(emptyList())
    val sessionTextSkills = _sessionTextSkills.asStateFlow()

    /**
     * Session-scope picks that cannot be stored yet, because `session_text_skill_bindings` is keyed by
     * a persisted chat id and this chat has no row until its first message is saved. They are surfaced
     * through [_sessionTextSkills] as bindings with a non-positive chat id and flushed to the database
     * by [flushPendingSessionTextSkills] as soon as the row exists.
     */
    private val pendingSessionTextSkills = MutableStateFlow(
        savedStateHandle.get<String>(PENDING_SESSION_TEXT_SKILLS_STATE_KEY)
            ?.let { encoded -> decodePendingTextSkillSelections(encoded) }
            ?: initialTextSkills.filter { it.scope == TextSkillSelectionScope.SESSION }
    )
    private val _pendingSelectedAttachmentBatches = MutableStateFlow(0)
    val pendingSelectedAttachmentBatches = _pendingSelectedAttachmentBatches.asStateFlow()
    private val _pendingMessageEditAttachmentBatches = MutableStateFlow(0)
    val pendingMessageEditAttachmentBatches = _pendingMessageEditAttachmentBatches.asStateFlow()
    private val attachmentBatchMutex = Mutex()
    private val memoryContextCache = TurnMemoryContextCache()
    private val pendingOwnedAttachmentPaths = Collections.synchronizedSet(mutableSetOf<String>())

    // Chat messages currently in the chat room
    private val _groupedMessages = MutableStateFlow(GroupedMessages())
    val groupedMessages = _groupedMessages.asStateFlow()

    // Each chat states for assistant chat messages
    // Index of the currently shown message's platform - default is 0 (first platform)
    private val _indexStates = MutableStateFlow(listOf<Int>())
    val indexStates = _indexStates.asStateFlow()

    // Loading states for each platform
    private val _loadingStates = MutableStateFlow<List<LoadingState>>(emptyList())
    val loadingStates = _loadingStates.asStateFlow()
    private val _isPersistingCompletion = MutableStateFlow(false)

    /** Stop pressed before the turn existed; see [stopGeneration]. */
    private var stopRequestedBeforeTurn = false
    val isPersistingCompletion = _isPersistingCompletion.asStateFlow()

    /** Answer slots ([assistantSlotKey]) whose model is reasoning right now, driven by stream events. */
    private val _thinkingSlots = MutableStateFlow<Set<String>>(emptySet())
    val thinkingSlots = _thinkingSlots.asStateFlow()

    /**
     * Only this conversation's approval prompts.
     *
     * The broker's queue is app-wide, so an unfiltered view showed another chat's prompt here — and,
     * worse, let a prompt nobody could answer sit at the head and keep every other chat's dialog from
     * appearing. [chatRoomId] is the same value the repository stamps onto messages and passes as the
     * approval scope, so the two agree by construction, including the zero a chat carries until its
     * first save.
     */
    val pendingToolApproval: StateFlow<ToolApprovalBroker.PendingApproval?> = toolApprovalBroker.queued
        .map { waiting -> waiting.firstOrNull { approval -> approval.chatId == chatRoomId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val pendingUserQuestion: StateFlow<AskUserQuestionBroker.PendingQuestion?> = askUserQuestionBroker.queued
        .map { waiting -> waiting.firstOrNull { question -> question.chatId == chatRoomId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // Used for text data to show in SelectText Bottom Sheet
    private val _selectedText = MutableStateFlow("")
    val selectedText = _selectedText.asStateFlow()

    // State for the message loading state (From the database)
    private val _isLoaded = MutableStateFlow(false)
    val isLoaded = _isLoaded.asStateFlow()

    // Null while the chat-level context range sheet is closed.
    private val _contextRangeSheet = MutableStateFlow<ContextRangeSheetState?>(null)
    val contextRangeSheet = _contextRangeSheet.asStateFlow()

    /**
     * Lightweight "earlier context was folded" indicator for the overflow menu.
     *
     * Read from the durable checkpoint store rather than from the last request, so it stays correct
     * after process death and never depends on a send having happened in this session.
     */
    private val _isContextCompacted = MutableStateFlow(false)
    val isContextCompacted = _isContextCompacted.asStateFlow()

    private var pendingQuestionText: String? = null
    private var pendingMemoryTurnActivityAt: Long? = null
    private var isInitialRequestInFlight = false
    private var initialRequestRecoveryComplete = !shouldRecoverInitialRequest(
        routeChatRoomId = routeChatRoomId,
        initialRequestId = initialRequestId,
        initialQuestion = initialQuestion,
        initialAttachmentPaths = initialAttachmentPaths
    )
    private var messageEditSessionVersion = 0L

    internal val isCloudRoom = savedStateHandle.get<Boolean>("cloudRoom") == true && routeChatRoomId == 0 &&
        enabledPlatformString.isBlank() && initialQuestion.isBlank() && initialAttachmentPaths.isEmpty()
    internal val cloudConversation = MainCloudConversationHost.forApplication(context)

    init {
        if (isCloudRoom) {
            cloudConversation.selectCloud()
            viewModelScope.launch {
                var previousRoom: Pair<Long, String?>? = null
                cloudConversation.state.map { Triple(it.accountEpoch, it.conversationId, it.initialSkills) }
                    .distinctUntilChanged().collect { (epoch, id, _) ->
                        val current = cloudConversation.state.value
                        if (current.accountEpoch != epoch || current.conversationId != id) return@collect
                        val room = epoch to id
                        if (room != previousRoom) {
                            previousRoom = room
                            cancelCloudEdit()
                            _selectedAttachments.value.forEach(::deleteDraftFiles)
                            clearSelectedFiles()
                            setOneShotTextSkills(emptyList())
                        }
                        // A server refresh is not a new user selection. Do not write it back.
                        pendingSessionTextSkills.value = cloudConversation.sessionSkills()
                        loadSessionTextSkills()
                    }
            }
            viewModelScope.launch {
                cloudConversation.state.map { it.rejectedInput }.distinctUntilChanged().collect { text ->
                    if (text != null && cloudQuestion.text.isBlank()) {
                        cloudQuestion.setTextAndPlaceCursorAtEnd(text)
                        cloudConversation.consumeRejectedInput()
                    }
                }
            }
            viewModelScope.launch {
                cloudConversation.skillOptions(textSkillPackageRepository, context.getString(R.string.cloud_source), context.getString(R.string.skill_original_device), home = false)
                    .collect { options -> _availableTextSkills.value = options }
            }
            viewModelScope.launch { _availableChatModels.value = settingRepository.fetchEnabledChatModels() }
        } else {
            cloudConversation.selectDirect()
            initializeDirectChat()
        }
    }

    private fun initializeDirectChat() {
        recoverInitialRequestIfNeeded()
        fetchChatRoom()
        viewModelScope.launch { fetchMessages() }
        viewModelScope.launch { loadSessionTextSkills() }
        viewModelScope.launch {
            textSkillPackageRepository.packages.collect { packages ->
                _availableTextSkills.value = packages.toSelectableTextSkills()
            }
        }
        fetchEnabledPlatformsInApp()
        observeStateChanges()
    }

    fun addMessage(userMessage: MessageV2) {
        val platformUid = currentChatPlatformUid() ?: return
        _groupedMessages.update {
            it.copy(
                userMessages = it.userMessages + listOf(userMessage),
                assistantMessages = it.assistantMessages + listOf(
                    listOf(
                        createEmptyAssistantMessage(
                            chatId = chatRoomId,
                            platformUid = platformUid
                        )
                    )
                )
            )
        }
        _indexStates.update { it + listOf(0) }
    }

    internal fun askScopedContinuationFromComposer(threadId: String, grant: cn.nabr.chatwithchat.data.cloud.CloudMemorySelection) {
        if (isTurnInFlight() || chatTurnCoordinator.isLive(turnKey) || isInitialRequestInFlight) return
        val accepted = submitScopedComposerDraft(
            state = cloudConversation.state.value,
            displayedThreadId = threadId,
            displayedGrant = grant,
            text = cloudQuestion.text.toString(),
            hasAttachments = _pendingSelectedAttachmentBatches.value > 0 || _selectedAttachments.value.isNotEmpty() || _cloudEdit.value != null,
            hasTextSkills = textSkillCandidates().isNotEmpty(),
            submit = cloudConversation::askContinuation
        )
        if (accepted) cloudQuestion.clearText()
        else cloudConversation.explain("本轮续聊未提交。请重新核对授权并使用 512 字符内的纯文字，不包含附件或技能。")
    }

    fun askQuestion() {
        val questionText = (if (isCloudRoom) cloudQuestion else question).text.toString()
        if (isTurnInFlight() || chatTurnCoordinator.isLive(turnKey)) return
        if (isCloudRoom) submitCloudQuestion(questionText, _cloudEdit.value) else askQuestionDirect(questionText)
    }

    private fun canBranch(): Boolean {
        if (!isCloudRoom || preparingCloudTurn) return false
        if (cloudQuestion.text.isNotBlank() || _selectedAttachments.value.isNotEmpty() || _pendingSelectedAttachmentBatches.value > 0 ||
            _oneShotTextSkills.value.isNotEmpty() || _cloudEdit.value != null) {
            cloudConversation.explain("请先处理输入框中的草稿。")
            return false
        }
        return true
    }

    internal fun compactCloudContext(target: CloudCompactTarget) {
        if (!isCloudRoom || preparingCloudTurn || _cloudEdit.value != null) return
        val builder = dagger.hilt.android.EntryPointAccessors.fromApplication(context, CloudComposerEntryPoint::class.java).turnContextBuilder()
        cloudConversation.compactContext(target, builder) { count ->
            when (count) {
                null -> context.getString(R.string.cloud_compact_failed)
                0 -> context.getString(R.string.cloud_compact_unneeded)
                else -> context.getString(R.string.cloud_compact_complete, count)
            }
        }
    }

    internal fun editCloudTurn(run: CloudChatRun) {
        if (!canBranch()) return
        _cloudEdit.value = run
        cloudQuestion.setTextAndPlaceCursorAtEnd(run.input)
    }

    internal fun cancelCloudEdit() {
        _cloudEdit.value = null
        cloudQuestion.clearText()
    }

    internal fun retryCloudTurn(run: CloudChatRun) {
        if (canBranch()) submitCloudQuestion(run.input, run, retry = true)
    }

    internal fun quoteCloudMessage(content: String) {
        if (canBranch()) cloudQuestion.setTextAndPlaceCursorAtEnd(content.lineSequence().joinToString("\n") { "> $it" } + "\n\n")
    }

    internal fun showCloudVersion(run: CloudChatRun, target: String?) {
        if (target != null && canBranch()) cloudConversation.changeVersion(run, target)
    }

    internal fun branchCloudTurn(run: CloudChatRun) {
        if (canBranch()) cloudConversation.branch(run)
    }

    private fun submitCloudQuestion(text: String, original: CloudChatRun?, retry: Boolean = false) {
        val target = cloudConversation.state.value
        if (preparingCloudTurn || target.busy || _pendingSelectedAttachmentBatches.value > 0) return
        val files = _selectedAttachments.value
        val skills = textSkillCandidates()
        preparingCloudTurn = true
        viewModelScope.launch {
            try {
                val sent = cloudConversation.prepareCloudTurn(
                    context, target, text, files, skills, original, existingSkillThread = target.conversationId
                ) { input, prompt ->
                    if (files != _selectedAttachments.value || skills != textSkillCandidates() ||
                        (!retry && (text != cloudQuestion.text.toString() || original != _cloudEdit.value))) false
                    else if (original == null) cloudConversation.send(input, prompt)
                    else cloudConversation.branch(original, input, prompt)
                }
                if (sent && !retry) {
                    cancelCloudEdit()
                    clearSelectedFiles()
                    files.forEach(::deleteDraftFiles)
                    setOneShotTextSkills(emptyList())
                }
            } finally {
                preparingCloudTurn = false
            }
        }
    }

    private fun askQuestionDirect(questionText: String) {
        if (_pendingSelectedAttachmentBatches.value > 0) {
            pendingQuestionText = questionText
            question.clearText()
            _loadingStates.update { listOf(LoadingState.Loading) }
            return
        }
        val hasReadyAttachments = _selectedAttachments.value.any { it.status == ChatAttachmentDraft.Status.Ready }
        val hasPreparingAttachments = _selectedAttachments.value.any { it.status == ChatAttachmentDraft.Status.Preparing }
        if (questionText.isBlank() && !hasReadyAttachments && !hasPreparingAttachments) return
        if (_selectedAttachments.value.any { it.status == ChatAttachmentDraft.Status.Failed }) {
            _attachmentNotice.update { context.getString(R.string.remove_failed_attachments_before_sending) }
            return
        }

        if (hasPreparingAttachments) {
            pendingQuestionText = questionText
            question.clearText()
            _loadingStates.update { listOf(LoadingState.Loading) }
            trySendPendingQuestionIfReady()
            return
        }

        sendQuestion(questionText, _selectedAttachments.value)
    }

    fun bindRichInteractionDocument(turnIndex: Int, platformIndex: Int): RichInteractionHostBinding? {
        val source = richInteractionSource(turnIndex, platformIndex) ?: return null
        return richInteractionHost.bind(source, richInteractionDraftGate())
    }

    fun bindOpenUiDocument(turnIndex: Int, platformIndex: Int): OpenUiHostBinding? {
        val source = richInteractionSource(turnIndex, platformIndex) ?: return null
        return richInteractionHost.bindOpenUi(source, richInteractionDraftGate())
    }

    /** Validates again against current host state before accepting a WebView callback. */
    fun dispatchOpenUiAction(event: OpenUiHostAction): OpenUiHostAction? {
        val indices = if (isCloudRoom) cloudConversation.state.value.runs.indices else _groupedMessages.value.userMessages.indices
        for (turn in indices) {
            val platform = _indexStates.value.getOrElse(turn) { 0 }
            val source = richInteractionSource(turn, platform) ?: continue
            if (!richInteractionHost.canAcceptOpenUi(event, source, richInteractionDraftGate())) continue
            if (event.action == "ToAssistant") {
                interactionComposer().setTextAndPlaceCursorAtEnd(event.value)
            }
            return event
        }
        _attachmentNotice.value = context.getString(
            if (richInteractionDraftGate().rejectionReason(true) != null) R.string.rich_interaction_draft_conflict else R.string.rich_interaction_stale
        )
        return null
    }

    fun reportOpenUiActionFailure() {
        _attachmentNotice.value = context.getString(R.string.rich_interaction_action_failed)
    }

    /** Typed local events can only populate an empty composer; sending remains a separate user action. */
    fun dispatchRichInteraction(identity: RichInteractionIdentity, event: RichInteractionEvent): RichInteractionResult {
        val location = selectedRichInteractionLocation(identity)
        val source = location?.let { (turn, platform) -> richInteractionSource(turn, platform) }
        val result = richInteractionHost.dispatch(identity, event, source, richInteractionDraftGate())
        val accepted = if (result is RichInteractionResult.Action) {
            val current = location?.let { (turn, platform) -> richInteractionSource(turn, platform) }
            if (!richInteractionHost.canAccept(result.snapshot, current, richInteractionDraftGate())) {
                RichInteractionResult.Rejected("stale-source")
            } else {
                val sourceLabel = _platformsInApp.value.firstOrNull { it.uid == identity.platformUid }?.name ?: identity.platformUid
                interactionComposer().setTextAndPlaceCursorAtEnd(
                    "${result.snapshot.text}\n\n${context.getString(R.string.rich_interaction_source, sourceLabel)}"
                )
                result
            }
        } else {
            result
        }
        if (accepted is RichInteractionResult.Rejected) {
            _attachmentNotice.value = when (accepted.reason) {
                "existing-draft", "existing-attachments", "importing-attachments" -> context.getString(R.string.rich_interaction_draft_conflict)
                "busy", "saving", "editing" -> context.getString(R.string.rich_interaction_busy)
                else -> context.getString(R.string.rich_interaction_stale)
            }
        }
        return accepted
    }

    private fun interactionComposer() = if (isCloudRoom) cloudQuestion else question

    private fun richInteractionDraftGate() = RichInteractionDraftGate(
        isBusy = if (isCloudRoom) !cloudConversation.state.value.canActOnCloudTurn || preparingCloudTurn
            else _loadingStates.value.any { it == LoadingState.Loading } || chatTurnCoordinator.isLive(turnKey),
        isPersisting = _isPersistingCompletion.value,
        isEditing = _messageEditSession.value != null || _cloudEdit.value != null,
        hasDraftText = interactionComposer().text.isNotEmpty(),
        hasAttachments = _selectedAttachments.value.isNotEmpty(),
        isImportingAttachments = _pendingSelectedAttachmentBatches.value > 0,
        hasQueuedQuestion = pendingQuestionText != null
    )

    private fun richInteractionSource(
        turnIndex: Int,
        platformIndex: Int,
        messages: GroupedMessages = _groupedMessages.value,
        requireSelected: Boolean = true,
        useLatestRevision: Boolean = false
    ): RichInteractionHostSource? {
        if (isCloudRoom) {
            val state = cloudConversation.state.value
            val run = state.runs.getOrNull(turnIndex) ?: return null
            if (platformIndex != 0 || !state.selected || !state.connected || !state.snapshotFresh || run.status != "succeeded") return null
            return RichInteractionHostSource(
                chatId = 0,
                turnKey = "${state.accountEpoch}:${state.conversationId}:${run.id}",
                platformUid = state.cloudModels.firstOrNull { it.id == run.modelConfigId }?.label ?: context.getString(R.string.assistant_message),
                revisionKey = run.id,
                revisionFingerprint = "${run.id}:${run.lastSeq}",
                content = run.text.stripInternalStickerMarkers(),
                isPersisted = true
            )
        }
        if (requireSelected && _indexStates.value.getOrElse(turnIndex) { 0 } != platformIndex) return null
        val user = messages.userMessages.getOrNull(turnIndex) ?: return null
        val candidate = messages.assistantMessages.getOrNull(turnIndex)?.getOrNull(platformIndex) ?: return null
        val platformUid = candidate.platformType ?: return null
        val keys = richInteractionTurnKeys.update(messages.userMessages.map { ChatTurnIdentity(it.id) })
        val stableTurnKey = keys.getOrNull(turnIndex) ?: return null
        val revision = candidate.richInteractionRevisionSource(useLatestRevision)
        return RichInteractionHostSource(
            chatId = user.chatId.takeIf { it > 0 } ?: chatRoomId,
            turnKey = stableTurnKey,
            platformUid = platformUid,
            revisionKey = revision.key,
            revisionFingerprint = revision.fingerprint,
            content = revision.content.stripInternalStickerMarkers(),
            isPersisted = candidate.id > 0 && user.id > 0,
            isLatestRevision = revision.isLatest,
            isStreaming = revision.isLatest &&
                richInteractionActiveSlot == (turnIndex to platformIndex) &&
                _loadingStates.value.getOrElse(platformIndex) { LoadingState.Idle } == LoadingState.Loading
        )
    }

    private fun selectedRichInteractionLocation(identity: RichInteractionIdentity): Pair<Int, Int>? {
        val messages = _groupedMessages.value
        val indices = if (isCloudRoom) cloudConversation.state.value.runs.indices else messages.userMessages.indices
        for (turnIndex in indices) {
            val platformIndex = _indexStates.value.getOrElse(turnIndex) { 0 }
            val source = richInteractionSource(turnIndex, platformIndex) ?: continue
            if (source.chatId == identity.chatId && source.turnKey == identity.turnKey && source.platformUid == identity.platformUid) {
                return turnIndex to platformIndex
            }
        }
        return null
    }

    /**
     * Cleans up only what this chat owns.
     *
     * It used to end with `AttachmentPayloadCache.clear()`. That cache is a process-level object keyed
     * on file paths, shared by every chat and by the repository's encoder, so wiping it wholesale made
     * leaving one chat throw away payloads another chat was still using — re-encoding at best, and once
     * turns outlive their screen, dropping them out from under a request in flight. Both draft cleanup
     * (via [deleteDraftFiles]) and the pending paths below now evict exactly the entries whose files
     * they delete; everything else stays under the cache's own LRU bound.
     */
    override fun onCleared() {
        richInteractionHost.clear()
        val selectedDrafts = _selectedAttachments.value
        val editDrafts = _messageEditSession.value?.attachments.orEmpty()
        val pendingPaths = synchronized(pendingOwnedAttachmentPaths) {
            pendingOwnedAttachmentPaths.toList().also { pendingOwnedAttachmentPaths.clear() }
        }
        _selectedAttachments.value = emptyList()
        _messageEditSession.value = null
        selectedDrafts.forEach(::deleteDraftFiles)
        editDrafts.forEach(::deleteDraftFiles)
        pendingPaths.forEach { filePath ->
            AttachmentPayloadCache.remove(filePath)
            java.io.File(filePath).delete()
        }
        super.onCleared()
    }

    fun closeChatTitleDialog() = _isChatTitleDialogOpen.update { false }

    fun discardMessageEditDialog() {
        messageEditSessionVersion += 1
        _messageEditSession.value?.attachments?.forEach { attachment ->
            attachment.preparedFilePath?.let { AttachmentPayloadCache.remove(it) }
            deleteDraftFiles(attachment)
        }
        _messageEditSession.update { null }
    }

    fun finishMessageEditDialog() {
        messageEditSessionVersion += 1
        _messageEditSession.update { null }
    }

    fun closeSelectTextSheet() {
        _isSelectTextSheetOpen.update { false }
        _selectedText.update { "" }
    }

    fun openChatTitleDialog() = _isChatTitleDialogOpen.update { true }

    fun openUserMessageEditDialog(question: MessageV2) {
        messageEditSessionVersion += 1
        _messageEditSession.update {
            MessageEditSession(
                message = question,
                role = MessageEditRole.USER,
                attachments = question.attachments.map(ChatAttachmentDraft::fromAttachment)
            )
        }
    }

    fun openAssistantMessageEditDialog(turnIndex: Int, platformIndex: Int) {
        val assistantMessage = _groupedMessages.value.assistantMessages
            .getOrNull(turnIndex)
            ?.getOrNull(platformIndex)
            ?: return
        messageEditSessionVersion += 1
        _messageEditSession.update {
            MessageEditSession(
                message = assistantMessage,
                role = MessageEditRole.ASSISTANT,
                turnIndex = turnIndex,
                platformIndex = platformIndex,
                attachments = assistantMessage.attachments.map(ChatAttachmentDraft::fromAttachment)
            )
        }
    }

    fun openSelectTextSheet(content: String) {
        _selectedText.update { content }
        _isSelectTextSheetOpen.update { true }
    }

    /**
     * Opens the chat-level range sheet for whichever provider is currently selected.
     *
     * The sheet is published in its loading state first so the entry point stays instant: the stored
     * range and the fold status are two database reads, and making the menu wait for them would turn
     * a glance into a stall.
     */
    fun openContextRangeSheet() {
        if (isCloudRoom) return
        val platform = currentChatPlatform() ?: return
        val strategy = ContextStrategy.fromStorage(platform.contextStrategy)
        val turns = buildContextRangeTurns(_groupedMessages.value.userMessages)
        _contextRangeSheet.value = ContextRangeSheetState(
            platformUid = platform.uid,
            platformName = platform.name,
            strategy = strategy,
            turns = turns,
            isLoading = true
        )
        viewModelScope.launch {
            val storedRange = if (chatRoomId > 0) {
                contextCheckpointRepository.loadRange(chatRoomId, platform.uid)
            } else {
                ContextRange.fullHistory(chatRoomId, platform.uid)
            }
            val resolution = resolveContextRangeAnchor(
                storedStartUserMessageId = storedRange.startUserMessageId,
                turns = turns,
                assistantMessageIds = _groupedMessages.value.assistantMessages.flatten().map { it.id }.toSet()
            )
            val correctedRange = ContextRange(
                chatRoomId = chatRoomId,
                platformUid = platform.uid,
                startUserMessageId = resolution.startUserMessageId
            )
            if (chatRoomId > 0 && resolution.correction != cn.nabr.chatwithchat.data.context.ContextRangeCorrection.NONE) {
                contextCheckpointRepository.saveRange(correctedRange)
            }
            val foldedThrough = if (chatRoomId > 0) {
                val chainBoundary = contextCheckpointRepository.loadChain(chatRoomId, platform.uid)
                    .foldedThroughUserMessageId
                val nativeBoundary = contextCheckpointRepository.loadNativeState(chatRoomId, platform.uid)
                    ?.takeIf { it.isUsable }
                    ?.boundaryUserMessageId
                maxOf(chainBoundary ?: 0, nativeBoundary ?: 0).takeIf { it > 0 }
            } else {
                null
            }
            _contextRangeSheet.update { current ->
                if (current?.platformUid != platform.uid) return@update current
                current.copy(
                    selectedStartUserMessageId = resolution.startUserMessageId,
                    correction = resolution.correction,
                    foldedTurnCount = countFoldedTurns(turns, foldedThrough),
                    isLoading = false
                )
            }
            refreshContextCompactionNotice()
        }
    }

    fun closeContextRangeSheet() = _contextRangeSheet.update { null }

    /**
     * Records the first turn that participates in context assembly for this chat and provider.
     * The transcript stays intact; changing the range clears only derived checkpoint/native state.
     */
    fun selectContextRangeStart(userMessageId: Int?) {
        val state = _contextRangeSheet.value ?: return
        val normalized = userMessageId?.takeIf { id -> state.turns.any { it.userMessageId == id } }
        _contextRangeSheet.update { current ->
            current?.copy(
                selectedStartUserMessageId = normalized,
                correction = cn.nabr.chatwithchat.data.context.ContextRangeCorrection.NONE
            )
        }
        if (chatRoomId <= 0) return
        viewModelScope.launch {
            contextCheckpointRepository.saveRange(
                ContextRange(
                    chatRoomId = chatRoomId,
                    platformUid = state.platformUid,
                    startUserMessageId = normalized
                )
            )
            refreshContextCompactionNotice()
        }
    }

    private fun refreshContextCompactionNotice() {
        val platformUid = currentChatPlatformUid()
        if (chatRoomId <= 0 || platformUid.isNullOrBlank()) {
            _isContextCompacted.value = false
            return
        }
        viewModelScope.launch {
            val compacted = contextCheckpointRepository.loadChain(chatRoomId, platformUid).validSegments.isNotEmpty() ||
                contextCheckpointRepository.loadNativeState(chatRoomId, platformUid)?.isUsable == true
            _isContextCompacted.value = compacted
        }
    }

    /**
     * Re-reads everything keyed by `chatRoomId + platformUid` after the selection moved to another
     * provider, because a range belongs to one provider and must never be reinterpreted under
     * another's numbering.
     */
    private fun refreshContextStateForCurrentPlatform() {
        refreshContextCompactionNotice()
        if (_contextRangeSheet.value != null) openContextRangeSheet()
    }

    fun generateDefaultChatTitle(): String? = if (isCloudRoom) {
        chatRepository.generateDefaultChatTitle(
            cloudConversation.state.value.runs
                .filterNot { it.clientTurnId.startsWith("legacy_note_") }
                .map { MessageV2(content = it.input, platformType = null) }
        )
    } else {
        chatRepository.generateDefaultChatTitle(_groupedMessages.value.userMessages)
    }

    fun retryChat(turnIndex: Int, requestedPlatformIndex: Int) {
        if (isCloudRoom) return
        // A retry while a turn runs would blank a slot the stream still writes to, and the refused start
        // below would then clear the loading state, so the screen looked idle with the answer streaming.
        if (isTurnInFlight() || chatTurnCoordinator.isLive(turnKey)) return
        stopRequestedBeforeTurn = false
        if (turnIndex !in _groupedMessages.value.assistantMessages.indices) return
        // A turn stopped before its first token is saved without an answer row (blank rows are not
        // persisted), so the retry button had no slot to retry and did nothing. Recreate it for the
        // chat's current platform.
        val platformIndex = if (
            _groupedMessages.value.assistantMessages[turnIndex].getOrNull(requestedPlatformIndex) != null
        ) {
            requestedPlatformIndex
        } else {
            val chatPlatform = currentChatPlatform() ?: return
            val slot = ensureCurrentTurnAssistantSlot(
                turnIndex = turnIndex,
                platformUid = chatPlatform.uid,
                modelId = resolvePlatformSelection(chatPlatform).platform.model
            ) ?: return
            _indexStates.update { states ->
                states.toMutableList().apply { if (turnIndex in indices) this[turnIndex] = slot }
            }
            slot
        }
        val currentMessage = _groupedMessages.value.assistantMessages
            .getOrNull(turnIndex)
            ?.getOrNull(platformIndex)
            ?: return
        val platform = _enabledPlatformsInApp.value.firstOrNull { it.uid == currentMessage.platformType } ?: return
        val platformSelection = resolvePlatformSelection(platform, currentMessage.effectiveTokenUsage()?.model)
        val revisionToAppendOnSuccess = currentMessage.snapshotLatestAssistantRevision(currentTimeStamp)
        richInteractionSource(turnIndex, platformIndex, requireSelected = false, useLatestRevision = true)?.let { source ->
            revisionToAppendOnSuccess?.let { revision ->
                richInteractionHost.archiveRevision(
                    source,
                    richInteractionRevisionFingerprint(revision.content, revision.thoughts, revision.createdAt)
                )
            }
        }
        setOnlyPlatformLoading(platformIndex)
        _groupedMessages.update {
            updateAssistantSlot(
                groupedMessages = it,
                turnIndex = turnIndex,
                platformIndex = platformIndex
            ) { currentMessage ->
                createRetryAssistantMessage(
                    currentMessage = currentMessage,
                    chatId = chatRoomId,
                    platformUid = platformSelection.platform.uid
                )
            }
        }

        startTurn(
            turnIndex = turnIndex,
            platformIndex = platformIndex,
            memoryActivityAt = null,
            memoryPlatform = platformSelection.platform
        ) { turn ->
            val retryContext = groupedMessagesThroughTurn(turn.messages.value, turnIndex)
            val memoryContext = prepareMemoryContextForTurn(retryContext, platformSelection.platform)
            val frozenTextSkillSnapshot = retryContext.userMessages.lastOrNull()
                ?.id
                ?.takeIf { it > 0 }
                ?.let { userMessageId -> chatRepository.fetchTextSkillInvocation(userMessageId) }
            chatRepository.completeChat(
                retryContext.userMessages,
                retryContext.assistantMessages,
                platformSelection.platform,
                ChatRequestContext(
                    memoryPrompt = memoryContext.prompt,
                    textSkillInvocation = frozenTextSkillSnapshot
                ),
                reasoningMode = platformSelection.reasoningMode
            ).handleStates(
                messageFlow = turn.messagesFlow,
                turnIndex = turnIndex,
                platformIdx = platformIndex,
                onLoadingComplete = { turn.markPlatformIdle(platformIndex) },
                revisionToAppendOnSuccess = revisionToAppendOnSuccess,
                resolveErrorMessage = chatTurnCoordinator::resolveToolErrorMessage,
                wasStoppedByUser = { turn.stopRequested },
                onTerminalOutcome = { outcome -> turn.terminalOutcome = outcome },
                onThinkingChanged = { isThinking -> turn.setThinking(turnIndex, platformIndex, isThinking) }
            )
        }
    }

    /**
     * Hands a turn to [chatTurnCoordinator] so it outlives this screen.
     *
     * Every callback writes into the turn's own flows rather than this view model's. That is the whole
     * point: a screen that goes away must not take the stream's destination with it, and a screen that
     * arrives later has to find the progress that happened while it was gone. The mirror set up in
     * `init` copies those flows back here for rendering.
     *
     * Returns false when a turn is already running under this key, which is how one-turn-per-chat is
     * enforced. Callers have already reset the loading state by then, so they restore it.
     */
    private fun startTurn(
        turnIndex: Int,
        platformIndex: Int,
        memoryActivityAt: Long?,
        memoryPlatform: PlatformV2?,
        block: suspend (ChatTurnCoordinator.LiveTurn) -> Unit
    ): Boolean {
        if (stopRequestedBeforeTurn) {
            stopRequestedBeforeTurn = false
            _loadingStates.update { emptyList() }
            return false
        }
        val started = chatTurnCoordinator.start(
            key = turnKey,
            request = ChatTurnCoordinator.TurnRequest(
                chatRoom = _chatRoom,
                chatPlatformModels = _chatPlatformModels,
                seedMessages = _groupedMessages.value,
                seedLoadingStates = _loadingStates.value,
                turnIndex = turnIndex,
                platformIndex = platformIndex,
                memoryActivityAt = memoryActivityAt,
                preferredMemoryPlatform = memoryPlatform
            ),
            block = block
        )
        if (started == null) {
            // The live turn's mirror owns the loading state; clearing it here hid the stop button mid-stream.
            if (!chatTurnCoordinator.isLive(turnKey)) _loadingStates.update { emptyList() }
            return false
        }
        richInteractionActiveSlot = turnIndex to platformIndex
        richInteractionSource(turnIndex, platformIndex, requireSelected = false)?.let { source ->
            richInteractionHost.beginAttempt(source, started.attemptId)
        }
        _interactionVersion.value += 1
        return true
    }

    /**
     * Stops the running turn, keeping everything it produced.
     *
     * Cancelling the job is enough to reach the whole turn: the provider stream, the sequential tool
     * executions and a pending approval wait are all suspended inside it. `handleStates` then treats
     * this as a completion rather than a loss — see its `wasStoppedByUser` parameter — so the partial
     * answer is timestamped, the loading state clears, and `observeStateChanges` persists the turn.
     *
     * Also covers the window before a turn exists. [askQuestion] shows the loading state while
     * attachments are still being prepared, and the button follows that state, so without the queued
     * question branch pressing stop there would do nothing at all and leave the composer stuck looking
     * busy. The typed text goes back into the input field, as it does when an attachment fails.
     *
     * Deliberately does nothing once the turn has finished and only persistence is left: cancelling
     * there would abort the save, which is the one thing a stop must not do.
     */
    fun stopGeneration() {
        if (isCloudRoom) { cloudConversation.stop(); return }
        if (_isPersistingCompletion.value) return

        val queuedQuestion = pendingQuestionText
        if (queuedQuestion != null) {
            pendingQuestionText = null
            restoreQueuedQuestion(queuedQuestion)
            _loadingStates.update { emptyList() }
            return
        }

        // Skill compilation and the first save of a new chat run before any turn exists, so there is
        // nothing for the coordinator to stop yet. The flag makes the pending start give up instead.
        if (!chatTurnCoordinator.isLive(turnKey) && _loadingStates.value.any { it == LoadingState.Loading }) {
            stopRequestedBeforeTurn = true
            return
        }

        chatTurnCoordinator.stop(turnKey)
    }

    fun approveToolApproval(requestId: String) {
        toolApprovalBroker.approve(requestId)
    }

    /** Approves this call and stops asking for the same tool for the rest of this conversation. */
    fun approveToolApprovalForSession(requestId: String) {
        toolApprovalBroker.approveForSession(requestId)
    }

    fun denyToolApproval(requestId: String) {
        toolApprovalBroker.deny(requestId)
    }

    fun submitUserQuestion(requestId: String, answers: List<AskUserQuestionAnswer>) {
        askUserQuestionBroker.submit(requestId, answers)
    }

    fun cancelUserQuestion(requestId: String) {
        askUserQuestionBroker.cancel(requestId)
    }

    fun updateChatTitle(title: String) {
        if (isCloudRoom) {
            cloudConversation.renameOpenedThread(title)
            return
        }
        // Should be only used for changing chat title after the chatroom is created.
        if (_chatRoom.value.id > 0) {
            _chatRoom.update { it.copy(title = title) }
            viewModelScope.launch {
                chatRepository.updateChatTitle(_chatRoom.value, title)
            }
        }
    }

    fun selectLocalBranch(headMessageId: Int) {
        if (isCloudRoom || _isPersistingCompletion.value || isTurnInFlight() || chatTurnCoordinator.isLive(turnKey)) return
        if (headMessageId <= 0 || chatRoomId <= 0) return
        viewModelScope.launch {
            try {
                val stored = withContext(Dispatchers.IO) { chatRepository.fetchMessagesV2(chatRoomId) }
                if (stored.none { it.id == headMessageId && it.platformType == null }) return@launch
                val selected = selectLocalMessageBranchPath(stored, headMessageId)
                val room = _chatRoom.value.copy(activeBranchHeadId = headMessageId)
                val saved = withContext(Dispatchers.IO) {
                    chatRepository.saveChatWithActiveBranch(room, persistableMessages(selected), _chatPlatformModels.value, stored.first { it.id == headMessageId })
                }
                _chatRoom.value = saved
                _groupedMessages.value = selected
                _indexStates.value = List(selected.assistantMessages.size) { 0 }
                richInteractionHost.clear()
                _interactionVersion.value += 1
                refreshContextCompactionNotice()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _attachmentNotice.value = error.message ?: error::class.simpleName.orEmpty()
            }
        }
    }

    suspend fun localBranchChoices(): List<MessageV2> {
        if (isCloudRoom || chatRoomId <= 0) return emptyList()
        return chatRepository.fetchMessagesV2(chatRoomId)
            .filter { it.platformType == null }
            .sortedWith(compareBy<MessageV2> { it.createdAt }.thenBy { it.id })
    }

    fun updateChatPlatformIndex(assistantIndex: Int, platformIndex: Int) {
        // Change the message shown in the screen to another platform
        if (assistantIndex >= _indexStates.value.size || assistantIndex < 0) return
        if (platformIndex !in _groupedMessages.value.assistantMessages.getOrNull(assistantIndex).orEmpty().indices) return

        _indexStates.update {
            val updatedIndex = it.toMutableList()
            updatedIndex[assistantIndex] = platformIndex
            updatedIndex
        }
    }

    fun addSelectedFile(filePath: String) {
        addSelectedFiles(listOf(filePath), 0)
    }

    fun addSelectedFiles(filePaths: List<String>, copyFailureCount: Int = 0) {
        enqueueSelectedFiles(filePaths, copyFailureCount)
    }

    private fun enqueueSelectedFiles(
        filePaths: List<String>,
        copyFailureCount: Int = 0,
        onAdmissionComplete: () -> Unit = {}
    ) {
        if (filePaths.isEmpty() && copyFailureCount <= 0) return
        val target = cloudConversation.state.value.takeIf { isCloudRoom }
        _pendingSelectedAttachmentBatches.update { it + 1 }
        addDraftFiles(
            currentAttachments = { _selectedAttachments.value },
            mutateAttachments = { transform -> _selectedAttachments.update(transform) },
            filePaths = filePaths,
            copyFailureCount = copyFailureCount,
            isTargetActive = {
                target == null || cloudConversation.state.value.let {
                    it.accountEpoch == target.accountEpoch && it.conversationId == target.conversationId
                }
            },
            onNotice = { notice -> _attachmentNotice.update { notice } },
            onAdmissionComplete = onAdmissionComplete,
            onFinished = {
                _pendingSelectedAttachmentBatches.update { (it - 1).coerceAtLeast(0) }
                trySendPendingQuestionIfReady()
            }
        )
    }

    fun removeSelectedFile(filePath: String) {
        removeDraftFile(
            currentAttachments = { _selectedAttachments.value },
            mutateAttachments = { transform -> _selectedAttachments.update(transform) },
            filePath = filePath
        )
        trySendPendingQuestionIfReady()
    }

    fun addMessageEditFile(filePath: String) {
        addMessageEditFiles(listOf(filePath), 0)
    }

    fun addMessageEditFiles(filePaths: List<String>, copyFailureCount: Int = 0) {
        if (filePaths.isEmpty() && copyFailureCount <= 0) return
        val targetSessionVersion = messageEditSessionVersion
        if (_messageEditSession.value == null) {
            filePaths.forEach { filePath ->
                if (isAppOwnedAttachmentPath(filePath)) java.io.File(filePath).delete()
            }
            return
        }
        _pendingMessageEditAttachmentBatches.update { it + 1 }
        addDraftFiles(
            currentAttachments = {
                _messageEditSession.value
                    ?.takeIf { messageEditSessionVersion == targetSessionVersion }
                    ?.attachments
                    .orEmpty()
            },
            mutateAttachments = { transform ->
                _messageEditSession.update { session ->
                    if (session == null || messageEditSessionVersion != targetSessionVersion) {
                        session
                    } else {
                        session.copy(attachments = transform(session.attachments))
                    }
                }
            },
            filePaths = filePaths,
            copyFailureCount = copyFailureCount,
            isTargetActive = {
                _messageEditSession.value != null && messageEditSessionVersion == targetSessionVersion
            },
            onNotice = { notice -> _attachmentNotice.update { notice } },
            onFinished = {
                _pendingMessageEditAttachmentBatches.update { (it - 1).coerceAtLeast(0) }
            }
        )
    }

    fun removeMessageEditFile(filePath: String) {
        removeDraftFile(
            currentAttachments = { _messageEditSession.value?.attachments.orEmpty() },
            mutateAttachments = { transform ->
                _messageEditSession.update { session ->
                    session?.copy(attachments = transform(session.attachments))
                }
            },
            filePath = filePath
        )
    }

    fun clearSelectedFiles() {
        _selectedAttachments.value.forEach { attachment ->
            attachment.preparedFilePath?.let { AttachmentPayloadCache.remove(it) }
        }
        _selectedAttachments.update { emptyList() }
    }

    fun consumeAttachmentNotice() {
        _attachmentNotice.update { null }
    }

    fun saveUserMessageEdit(
        editedMessage: MessageV2,
        attachments: List<ChatAttachmentDraft>
    ): Boolean {
        if (isCloudRoom) return false
        if (_isPersistingCompletion.value || _pendingMessageEditAttachmentBatches.value > 0) return false
        if (attachments.any { it.status != ChatAttachmentDraft.Status.Ready }) {
            _attachmentNotice.update { context.getString(R.string.wait_for_attachments_before_saving) }
            return false
        }
        val textSkillSnapshot = runCatching { compileTextSkillSnapshot(includeOneShot = false) }
            .onFailure { error -> _attachmentNotice.update { error.message ?: "Skill 编译失败" } }
            .getOrNull()
        if (_sessionTextSkills.value.any(SessionTextSkillBinding::isEnabled) && textSkillSnapshot == null) {
            return false
        }

        val userMessages = _groupedMessages.value.userMessages
        val assistantMessages = _groupedMessages.value.assistantMessages

        // Find the index of the message being edited
        val messageIndex = userMessages.indexOfFirst { it.id == editedMessage.id }
        if (messageIndex == -1) return false
        richInteractionHost.clear()
        _interactionVersion.value += 1

        val previousUserMessageId = userMessages.getOrNull(messageIndex - 1)?.id ?: 0
        val editedBranchHead = editedMessage.copy(
            id = 0,
            chatId = chatRoomId,
            linkedMessageId = previousUserMessageId,
            attachments = attachments.mapNotNull { it.attachment },
            createdAt = currentTimeStamp
        )
        val activeUsers = userMessages.take(messageIndex) + editedBranchHead
        val activeAssistantRows = assistantMessages.take(messageIndex) + listOf(
            listOf(createEmptyAssistantMessage(chatRoomId, currentChatPlatformUid() ?: return false))
        )
        _groupedMessages.value = GroupedMessages(activeUsers, activeAssistantRows)
        _indexStates.update { states ->
            List(activeAssistantRows.size) { index -> states.getOrElse(index) { 0 } }
        }
        richInteractionHost.clear()
        _interactionVersion.value += 1

        // Persist the new branch before the request starts so process death cannot lose the edit.
        if (textSkillSnapshot == null) {
            persistEditedBranchThenComplete()
        } else {
            persistTextSkillSnapshotThenComplete(textSkillSnapshot, clearOneShotAfterPersistence = false)
        }
        return true
    }

    fun saveAssistantMessageEdit(
        editedMessage: MessageV2,
        thoughts: String,
        attachments: List<ChatAttachmentDraft>
    ): Boolean {
        if (_isPersistingCompletion.value || _pendingMessageEditAttachmentBatches.value > 0) return false
        if (attachments.any { it.status != ChatAttachmentDraft.Status.Ready }) {
            _attachmentNotice.update { context.getString(R.string.wait_for_attachments_before_saving) }
            return false
        }

        val session = _messageEditSession.value ?: return false
        val turnIndex = session.turnIndex ?: return false
        val platformIndex = session.platformIndex ?: return false
        val currentMessage = _groupedMessages.value.assistantMessages
            .getOrNull(turnIndex)
            ?.getOrNull(platformIndex)
            ?: return false

        val updatedContent = editedMessage.content
        val updatedThoughts = thoughts
        val updatedAttachments = attachments.mapNotNull { it.attachment }

        val textChanged = currentMessage.content != updatedContent || currentMessage.thoughts != updatedThoughts
        val updatedRevisions = if (textChanged) {
            currentMessage.snapshotLatestAssistantRevision(currentTimeStamp)
                ?.let { listOf(it) + currentMessage.revisions }
                ?: currentMessage.revisions
        } else {
            currentMessage.revisions
        }
        if (textChanged) {
            richInteractionSource(turnIndex, platformIndex, requireSelected = false, useLatestRevision = true)?.let { source ->
                updatedRevisions.firstOrNull()?.let { revision ->
                    richInteractionHost.archiveRevision(
                        source,
                        richInteractionRevisionFingerprint(revision.content, revision.thoughts, revision.createdAt)
                    )
                }
                richInteractionHost.invalidateLatest(source)
            }
            _interactionVersion.value += 1
        }

        _groupedMessages.update {
            updateAssistantSlot(
                groupedMessages = it,
                turnIndex = turnIndex,
                platformIndex = platformIndex
            ) { assistantMessage ->
                assistantMessage.copy(
                    content = updatedContent,
                    thoughts = updatedThoughts,
                    toolProgress = if (assistantMessage.thoughts == updatedThoughts) {
                        assistantMessage.toolProgress
                    } else {
                        val endOfThoughts = updatedThoughts.stripInternalStickerMarkers().length
                        assistantMessage.toolProgress.map { progress -> progress.copy(thoughtOffset = endOfThoughts) }
                    },
                    attachments = updatedAttachments,
                    revisions = updatedRevisions,
                    tokenUsage = if (textChanged) null else assistantMessage.tokenUsage,
                    createdAt = assistantMessage.createdAt
                ).resetActiveRevision()
            }
        }
        persistCurrentChatSnapshot()
        return true
    }

    fun showPreviousAssistantRevision(turnIndex: Int, platformIndex: Int) {
        updateAssistantRevisionSelection(turnIndex, platformIndex) { message ->
            when {
                message.revisions.isEmpty() -> message.activeRevisionIndex
                message.activeRevisionIndex == ACTIVE_REVISION_LATEST -> 0
                message.activeRevisionIndex < message.revisions.lastIndex -> message.activeRevisionIndex + 1
                else -> message.activeRevisionIndex
            }
        }
    }

    fun showNextAssistantRevision(turnIndex: Int, platformIndex: Int) {
        updateAssistantRevisionSelection(turnIndex, platformIndex) { message ->
            when {
                message.activeRevisionIndex == ACTIVE_REVISION_LATEST -> ACTIVE_REVISION_LATEST
                message.activeRevisionIndex == 0 -> ACTIVE_REVISION_LATEST
                else -> message.activeRevisionIndex - 1
            }
        }
    }

    fun exportChat(): Pair<String, String> {
        if (isCloudRoom) return exportCloudChat()
        // Build the chat history in Markdown format
        val chatHistoryMarkdown = buildString {
            appendLine("# ${context.getString(R.string.chat_export_title)}: \"${chatRoom.value.title}\"")
            appendLine()
            appendLine("**${context.getString(R.string.exported_on)}:** ${formatCurrentDateForExport()}")
            appendLine()
            appendLine("---")
            appendLine()
            appendLine("## ${context.getString(R.string.chat_history)}")
            appendLine()
            _groupedMessages.value.userMessages.forEachIndexed { i, message ->
                appendLine("**${context.getString(R.string.user_label)}:**")
                appendLine(message.content)
                appendLine()

                _groupedMessages.value.assistantMessages[i].forEach { message ->
                    val platformName = message.platformType
                        ?.let { _platformsInApp.value.getPlatformName(it) }
                        ?: context.getString(R.string.unknown)
                    appendLine("**${context.getString(R.string.assistant_label)} ($platformName):**")
                    appendLine(message.semanticAssistantContent())
                    appendLine()
                }
            }
        }

        // Save the Markdown file
        val safeTitle = sanitizeExportFileNamePart(chatRoom.value.title)
        val fileName = "export_${safeTitle}_${formatCurrentDate()}_${UUID.randomUUID().toString().take(8)}.md"
        return Pair(fileName, chatHistoryMarkdown)
    }

    private fun exportCloudChat(): Pair<String, String> {
        val cloud = cloudConversation.state.value
        val title = cloud.conversationTitle?.takeIf { it.isNotBlank() } ?: context.getString(R.string.untitled_chat)
        val modelLabels = cloud.cloudModels.associate { it.id to it.label }
        val fallbackModel = context.getString(R.string.cloud_source)
        val chatHistoryMarkdown = buildString {
            appendLine("# ${context.getString(R.string.chat_export_title)}: \"$title\"")
            appendLine()
            appendLine("**${context.getString(R.string.exported_on)}:** ${formatCurrentDateForExport()}")
            appendLine()
            appendLine("---")
            appendLine()
            appendLine("## ${context.getString(R.string.chat_history)}")
            appendLine()
            cloud.runs.forEach { run ->
                if (run.clientTurnId.startsWith("legacy_note_")) {
                    appendLine(context.getString(R.string.legacy_fact, run.input))
                    appendLine()
                } else {
                    appendLine("**${context.getString(R.string.user_label)}:**")
                    appendLine(run.input)
                    appendLine()
                    if (run.text.isNotBlank()) {
                        val modelLabel = run.modelConfigId?.let { modelLabels[it] } ?: fallbackModel
                        appendLine("**${context.getString(R.string.assistant_label)} ($modelLabel):**")
                        appendLine(run.text)
                        appendLine()
                    }
                }
            }
        }
        val safeTitle = sanitizeExportFileNamePart(title)
        val fileName = "export_${safeTitle}_${formatCurrentDate()}_${UUID.randomUUID().toString().take(8)}.md"
        return Pair(fileName, chatHistoryMarkdown)
    }

    private fun sanitizeExportFileNamePart(raw: String): String =
        raw.trim().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").ifBlank { "chat" }

    private fun completeChat(requestContext: ChatRequestContext = ChatRequestContext()) {
        val currentPlatformUid = currentChatPlatformUid() ?: return
        val platform = _enabledPlatformsInApp.value.firstOrNull { it.uid == currentPlatformUid } ?: return
        val platformSelection = resolvePlatformSelection(platform)
        val turnIndex = _groupedMessages.value.assistantMessages.lastIndex
        val currentPlatformIndex = ensureCurrentTurnAssistantSlot(
            turnIndex = turnIndex,
            platformUid = currentPlatformUid,
            modelId = platformSelection.platform.model
        ) ?: return
        ensureCurrentPlatformTracked(currentPlatformUid)
        setOnlyPlatformLoading(currentPlatformIndex)
        val groupedMessages = _groupedMessages.value
        val memoryPlatform = preferredMemoryPlatform()

        startTurn(
            turnIndex = turnIndex,
            platformIndex = currentPlatformIndex,
            memoryActivityAt = pendingMemoryTurnActivityAt,
            memoryPlatform = memoryPlatform
        ) { turn ->
            val memoryContext = prepareMemoryContextForTurn(groupedMessages, memoryPlatform)
            turn.memoryEnabled = refreshMemoryEnabled()
            turn.recalledMemoryRefs = memoryContext.snapshot.recalledMemoryRefs
            turn.recalledMemoryAliases = memoryContext.snapshot.recalledMemoryAliases

            chatTurnCoordinator.generateReply(
                turn,
                platformSelection.platform,
                platformSelection.reasoningMode,
                requestContext.copy(memoryPrompt = memoryContext.prompt)
            )
        }
        // Handed off: the coordinator now owns the memory activity stamp for this turn.
        pendingMemoryTurnActivityAt = null
    }

    fun updateChatPlatformModelAndRemember(platformUid: String, model: String) {
        val sanitizedModel = model.trim()
        if (sanitizedModel.isBlank()) return
        val selectedModel = _availableChatModels.value.firstOrNull { availableModel ->
            availableModel.platformUid == platformUid && availableModel.modelId == sanitizedModel
        } ?: return
        val nextReasoningMode = reasoningModeForSelectedModel(selectedModel, _currentReasoningMode.value)
        val nextConfig = ChatPlatformConfig(
            platformUid = selectedModel.platformUid,
            model = selectedModel.modelId,
            reasoningMode = nextReasoningMode
        )

        _chatRoom.update { chatRoom ->
            if (platformUid in chatRoom.enabledPlatform) {
                chatRoom
            } else {
                chatRoom.copy(enabledPlatform = chatRoom.enabledPlatform + platformUid)
            }
        }
        _chatPlatformModels.update { current -> current + (selectedModel.platformUid to nextConfig) }
        _lastSelectedModel.update {
            LastSelectedModel(
                platformUid = selectedModel.platformUid,
                model = selectedModel.modelId,
                reasoningMode = nextReasoningMode
            )
        }
        _currentReasoningMode.update { nextReasoningMode }
        // `_loadingStates` is indexed by platform position, so adding a platform can invalidate it —
        // but only reset it when no turn owns the list. The model menu stays enabled during a turn
        // (picking the model for the next message while reading the current answer is normal), and
        // clearing under a live turn made `isIdle` true mid-stream: the stop button disappeared, sending
        // unlocked, `observeStateChanges` persisted a half-written answer, and the turn's own completion
        // then found its index gone — `markPlatformLoadingComplete` returns early on an out-of-range
        // index — so the finished answer was never saved at all. Clearing during the persist window is
        // just as wrong: `emptyList()` differs from all-Idle, so it re-emits and starts a second save.
        if (!isTurnInFlight()) {
            _loadingStates.update { emptyList() }
        }

        viewModelScope.launch {
            settingRepository.updateLastSelectedModel(selectedModel.platformUid, selectedModel.modelId, nextReasoningMode)
            if (_chatRoom.value.id > 0) {
                chatRepository.saveChatPlatformModels(_chatRoom.value.id, _chatPlatformModels.value)
                // A snapshot during a turn can land after the turn's own save and replace the final answer
                // with the partial one (`saveChat` deletes rows missing from its list). The turn reads the
                // platform models at save time anyway.
                if (!isTurnInFlight() && !chatTurnCoordinator.isLive(turnKey)) persistCurrentChatSnapshot()
            }
        }
        refreshContextStateForCurrentPlatform()
    }

    fun updateChatReasoningModeAndRemember(reasoningMode: ReasoningMode) {
        val selectedModel = currentSelectedAvailableModel() ?: return
        if (selectedModel.platform.reasoningModesForModel(selectedModel.modelId).isEmpty()) return

        val nextReasoningMode = selectedModel.platform.coerceReasoningModeForModel(reasoningMode, selectedModel.modelId)
        val nextConfig = ChatPlatformConfig(
            platformUid = selectedModel.platformUid,
            model = selectedModel.modelId,
            reasoningMode = nextReasoningMode
        )

        _chatPlatformModels.update { current -> current + (selectedModel.platformUid to nextConfig) }
        _lastSelectedModel.update {
            LastSelectedModel(
                platformUid = selectedModel.platformUid,
                model = selectedModel.modelId,
                reasoningMode = nextReasoningMode
            )
        }
        _currentReasoningMode.update { nextReasoningMode }

        viewModelScope.launch {
            settingRepository.updateLastSelectedModel(selectedModel.platformUid, selectedModel.modelId, nextReasoningMode)
            if (_chatRoom.value.id > 0) {
                chatRepository.saveChatPlatformModels(_chatRoom.value.id, _chatPlatformModels.value)
            }
        }
    }

    private fun currentSelectedAvailableModel(): AvailableChatModel? {
        val selectedModel = _lastSelectedModel.value
        return selectedModel?.let { lastSelected ->
            _availableChatModels.value.firstOrNull { availableModel ->
                availableModel.platformUid == lastSelected.platformUid &&
                    availableModel.modelId == lastSelected.model
            }
        } ?: _availableChatModels.value.firstOrNull { availableModel ->
            availableModel.platformUid in enabledPlatformsInChat &&
                _chatPlatformModels.value[availableModel.platformUid]?.model == availableModel.modelId
        }
    }

    private fun currentChatPlatformUid(): String? = _lastSelectedModel.value?.platformUid
        ?: enabledPlatformsInChat.firstOrNull()

    private fun currentChatPlatform(): PlatformV2? = currentChatPlatformUid()
        ?.let { uid -> _enabledPlatformsInApp.value.firstOrNull { platform -> platform.uid == uid } }

    private fun setOnlyPlatformLoading(platformIndex: Int) {
        _loadingStates.update { current ->
            List(maxOf(current.size, platformIndex + 1)) { index ->
                if (index == platformIndex) LoadingState.Loading else LoadingState.Idle
            }
        }
    }

    private fun ensureCurrentTurnAssistantSlot(
        turnIndex: Int,
        platformUid: String,
        modelId: String
    ): Int? {
        val existingIndex = _groupedMessages.value.assistantMessages
            .getOrNull(turnIndex)
            ?.indexOfLast { message ->
                assistantCandidateMatchesModel(
                    message = message,
                    platformUid = platformUid,
                    modelId = modelId
                )
            }
            ?.takeIf { index -> index >= 0 }
        if (existingIndex != null) return existingIndex

        if (turnIndex !in _groupedMessages.value.assistantMessages.indices) return null
        _groupedMessages.update { grouped ->
            val currentTurn = grouped.assistantMessages.getOrNull(turnIndex) ?: return@update grouped
            val updatedAssistantMessages = grouped.assistantMessages.toMutableList()
            updatedAssistantMessages[turnIndex] = currentTurn + createEmptyAssistantMessage(chatRoomId, platformUid)
            grouped.copy(assistantMessages = updatedAssistantMessages)
        }
        return _groupedMessages.value.assistantMessages[turnIndex].lastIndex
    }

    private fun ensureCurrentPlatformTracked(platformUid: String) {
        _chatRoom.update { chatRoom ->
            if (platformUid in chatRoom.enabledPlatform) {
                chatRoom
            } else {
                chatRoom.copy(enabledPlatform = chatRoom.enabledPlatform + platformUid)
            }
        }
    }

    private fun reasoningModeForSelectedModel(
        selectedModel: AvailableChatModel,
        requestedMode: ReasoningMode
    ): ReasoningMode = selectedModel.platform.coerceReasoningModeForModel(requestedMode, selectedModel.modelId)

    private suspend fun prepareMemoryContext(
        groupedMessages: GroupedMessages,
        memoryPlatform: PlatformV2?
    ): PreparedMemoryContext = withContext(Dispatchers.IO) {
        memoryRepository.prepareMemoryContext(
            chatRoom = _chatRoom.value,
            userMessages = groupedMessages.userMessages,
            assistantMessages = groupedMessages.assistantMessages,
            memoryPlatform = memoryPlatform
        )
    }

    private suspend fun prepareMemoryContextForTurn(
        groupedMessages: GroupedMessages,
        memoryPlatform: PlatformV2?
    ): PreparedMemoryContext = prepareMemoryContextWhenEnabled(refreshMemoryEnabled()) {
        memoryContextCache.getOrPrepare(groupedMessages.memoryTurnSnapshotKey(chatRoomId)) {
            prepareMemoryContext(groupedMessages, memoryPlatform)
        }
    }

    private fun recordUserActivityIfEnabled(chatId: Int, activityAt: Long) {
        if (chatId <= 0) return
        applicationScope.launch(Dispatchers.IO) {
            if (settingRepository.fetchMemoryEnabled()) {
                memoryRepository.recordUserActivity(chatId, activityAt)
            }
        }
    }

    private suspend fun refreshMemoryEnabled(): Boolean {
        val enabled = settingRepository.fetchMemoryEnabled()
        memoryEnabledState.update { enabled }
        return enabled
    }

    private fun addDraftFiles(
        currentAttachments: () -> List<ChatAttachmentDraft>,
        mutateAttachments: ((List<ChatAttachmentDraft>) -> List<ChatAttachmentDraft>) -> Unit,
        filePaths: List<String>,
        copyFailureCount: Int = 0,
        isTargetActive: () -> Boolean = { true },
        onNotice: (String?) -> Unit = {},
        onAdmissionComplete: () -> Unit = {},
        onFinished: () -> Unit = {}
    ) {
        if (filePaths.isEmpty() && copyFailureCount <= 0) return

        val existingPathsAtHandoff = currentAttachments().mapTo(mutableSetOf()) { it.sourceFilePath }
        val handedOffOwnedPaths = filePaths
            .asSequence()
            .filterNot { it in existingPathsAtHandoff }
            .filter(::isAppOwnedAttachmentPath)
            .distinct()
            .toList()
        pendingOwnedAttachmentPaths.addAll(handedOffOwnedPaths)

        viewModelScope.launch {
            try {
                attachmentBatchMutex.withLock {
                    val current = currentAttachments()
                    val existingCandidates = withContext(Dispatchers.IO) {
                        current.map { attachment -> attachment.sourceFilePath.toAdmissionCandidate() }
                    }
                    val candidates = withContext(Dispatchers.IO) {
                        filePaths.map { filePath -> filePath.toAdmissionCandidate() }
                    }
                    val admission = admitAttachmentBatch(
                        existingIdentities = existingCandidates.mapTo(mutableSetOf()) { it.identity },
                        existingBytes = existingCandidates.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                        candidates = candidates,
                        maxBytes = if (isCloudRoom) cloudConversation.attachmentClient(cloudConversation.state.value.accountEpoch)
                            ?.attachmentLimits?.turnBytes?.toLong() ?: FileUtils.MAX_UPLOAD_SIZE_BYTES else FileUtils.MAX_UPLOAD_SIZE_BYTES
                    )
                    val existingPaths = current.mapTo(mutableSetOf()) { it.sourceFilePath }
                    attachmentPathsToDiscard(existingPaths, candidates, admission).forEach { filePath ->
                        if (isAppOwnedAttachmentPath(filePath)) java.io.File(filePath).delete()
                        pendingOwnedAttachmentPaths.remove(filePath)
                    }

                    if (admission.accepted.isNotEmpty()) {
                        val acceptedDrafts = admission.accepted.map { candidate ->
                            ChatAttachmentDraft(
                                sourceFilePath = candidate.path,
                                cleanupOnDiscard = isAppOwnedAttachmentPath(candidate.path)
                            )
                        }
                        if (isTargetActive()) {
                            mutateAttachments { latest ->
                                latest + acceptedDrafts.filterNot { accepted ->
                                    latest.any { attachment -> attachment.sourceFilePath == accepted.sourceFilePath }
                                }
                            }
                        }
                        admission.accepted.forEach { candidate ->
                            if (
                                isTargetActive() &&
                                currentAttachments().any { attachment -> attachment.sourceFilePath == candidate.path }
                            ) {
                                pendingOwnedAttachmentPaths.remove(candidate.path)
                                preprocessDraftAttachment(
                                    currentAttachments = currentAttachments,
                                    mutateAttachments = mutateAttachments,
                                    filePath = candidate.path,
                                    isTargetActive = isTargetActive,
                                    onNotice = onNotice
                                )
                            }
                        }
                    }

                    val totalRejectedCount = admission.totalRejectedCount(copyFailureCount)
                    if (totalRejectedCount > 0) {
                        onNotice(
                            context.getString(R.string.attachment_batch_rejected, totalRejectedCount)
                        )
                    }

                    if (admission.accepted.isEmpty() && totalRejectedCount > 0) {
                        trySendPendingQuestionIfReady()
                    }
                    onAdmissionComplete()
                }
            } finally {
                handedOffOwnedPaths.forEach { filePath ->
                    if (pendingOwnedAttachmentPaths.remove(filePath)) {
                        java.io.File(filePath).delete()
                    }
                }
                onFinished()
            }
        }
    }

    private fun String.toAdmissionCandidate(): AttachmentAdmissionCandidate {
        val mimeType = FileUtils.getMimeType(context, this)
        return AttachmentAdmissionCandidate(
            path = this,
            identity = attachmentIdentity(this),
            sizeBytes = FileUtils.getFileSize(context, this),
            isSupported = FileUtils.isSupportedAttachmentMimeType(mimeType)
        )
    }

    private fun isAppOwnedAttachmentPath(filePath: String): Boolean {
        val canonicalPath = runCatching { java.io.File(filePath).canonicalPath }.getOrNull() ?: return false
        val roots = buildList {
            add(java.io.File(context.filesDir, "attachments"))
            context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)?.let { picturesDir ->
                add(java.io.File(picturesDir, "attachments"))
            }
        }
        return roots.any { root ->
            val canonicalRoot = runCatching { root.canonicalPath }.getOrNull() ?: return@any false
            canonicalPath == canonicalRoot || canonicalPath.startsWith(canonicalRoot + java.io.File.separator)
        }
    }

    private fun removeDraftFile(
        currentAttachments: () -> List<ChatAttachmentDraft>,
        mutateAttachments: ((List<ChatAttachmentDraft>) -> List<ChatAttachmentDraft>) -> Unit,
        filePath: String
    ) {
        val removedAttachment = currentAttachments().firstOrNull { it.sourceFilePath == filePath }
        removedAttachment?.preparedFilePath?.let { AttachmentPayloadCache.remove(it) }
        removedAttachment?.let(::deleteDraftFiles)
        mutateAttachments { attachments -> attachments.filter { it.sourceFilePath != filePath } }
    }

    private fun preprocessDraftAttachment(
        currentAttachments: () -> List<ChatAttachmentDraft>,
        mutateAttachments: ((List<ChatAttachmentDraft>) -> List<ChatAttachmentDraft>) -> Unit,
        filePath: String,
        isTargetActive: () -> Boolean,
        onNotice: (String?) -> Unit = {}
    ) {
        viewModelScope.launch {
            val preparationResult = withContext(Dispatchers.IO) {
                attachmentUploadCoordinator.prepareLocalAttachment(context, filePath)
            }

            if (!isTargetActive() || currentAttachments().none { it.sourceFilePath == filePath }) {
                if (preparationResult != null && preparationResult.preparedFilePath != filePath) {
                    java.io.File(preparationResult.preparedFilePath).delete()
                }
                return@launch
            }

            mutateAttachments { attachments ->
                attachments.map { attachment ->
                    if (attachment.sourceFilePath != filePath) {
                        attachment
                    } else if (preparationResult == null) {
                        attachment.copy(
                            status = ChatAttachmentDraft.Status.Failed,
                            errorMessage = context.getString(R.string.failed_to_prepare_attachment)
                        )
                    } else {
                        attachment.copy(
                            attachment = preparationResult,
                            preparedFilePath = preparationResult.preparedFilePath,
                            mimeType = preparationResult.mimeType,
                            status = ChatAttachmentDraft.Status.Ready,
                            cleanupPreparedOnDiscard = preparationResult.preparedFilePath != filePath,
                            notice = if (preparationResult.wasResized) {
                                context.getString(R.string.large_images_resized_before_upload)
                            } else {
                                null
                            },
                            errorMessage = null
                        )
                    }
                }
            }

            if (preparationResult?.wasResized == true) {
                onNotice(context.getString(R.string.large_images_resized_before_upload))
            } else if (preparationResult == null) {
                onNotice(context.getString(R.string.failed_to_prepare_attachment))
            }

            trySendPendingQuestionIfReady()
        }
    }

    private fun trySendPendingQuestionIfReady() {
        val queuedQuestion = pendingQuestionText ?: return
        if (_pendingSelectedAttachmentBatches.value > 0) return
        val attachments = _selectedAttachments.value

        if (attachments.any { it.status == ChatAttachmentDraft.Status.Failed }) {
            restoreQueuedQuestion(queuedQuestion)
            pendingQuestionText = null
            _loadingStates.update { emptyList() }
            return
        }

        if (attachments.any { it.status == ChatAttachmentDraft.Status.Preparing }) {
            return
        }

        if (queuedQuestion.isBlank() && attachments.none { it.status == ChatAttachmentDraft.Status.Ready }) {
            pendingQuestionText = null
            _loadingStates.update { emptyList() }
            return
        }

        pendingQuestionText = null
        sendQuestion(queuedQuestion, attachments)
    }

    private fun sendQuestion(questionText: String, attachments: List<ChatAttachmentDraft>) {
        stopRequestedBeforeTurn = false
        val candidates = textSkillCandidates()
        if (candidates.isEmpty()) {
            sendQuestionWithTextSkillSnapshot(questionText, attachments, textSkillSnapshot = null)
            return
        }

        // Freeze the selected bindings and drafts at submit time, then read package content away from
        // the main thread before accepting the message or starting a provider request.
        _loadingStates.update { listOf(LoadingState.Loading) }
        viewModelScope.launch {
            val textSkillSnapshot = runCatching {
                withContext(Dispatchers.IO) { textSkillInvocationCompiler.compile(candidates) }
            }.onFailure { error ->
                _attachmentNotice.update { error.message ?: "Skill 编译失败" }
            }.getOrNull() ?: run {
                _loadingStates.update { emptyList() }
                return@launch
            }
            if (stopRequestedBeforeTurn) {
                // Stopped while compiling: nothing was sent and the text is still in the composer.
                stopRequestedBeforeTurn = false
                _loadingStates.update { emptyList() }
                return@launch
            }
            sendQuestionWithTextSkillSnapshot(questionText, attachments, textSkillSnapshot)
        }
    }

    private fun sendQuestionWithTextSkillSnapshot(
        questionText: String,
        attachments: List<ChatAttachmentDraft>,
        textSkillSnapshot: cn.nabr.chatwithchat.data.textskill.TextSkillInvocationSnapshot?
    ) {
        val activityAt = currentTimeStamp
        MessageV2(
            chatId = chatRoomId,
            content = questionText,
            attachments = attachments.mapNotNull { it.attachment },
            linkedMessageId = initialRequestId.takeIf { isInitialRequestInFlight }
                ?: _groupedMessages.value.userMessages.lastOrNull()?.id
                ?: 0,
            platformType = null,
            createdAt = activityAt
        ).let { addMessage(it) }
        pendingMemoryTurnActivityAt = activityAt
        recordUserActivityIfEnabled(_chatRoom.value.id, activityAt)
        question.clearText()
        clearSelectedFiles()
        // Both branches now save before the turn; the initial request only differs in also marking itself
        // consumed, which `persistChatBeforeTurnIfNeeded` does.
        if (textSkillSnapshot != null) {
            persistTextSkillSnapshotThenComplete(textSkillSnapshot)
        } else {
            completeChatAfterEnsuringChatRow()
        }
    }

    fun selectOneShotTextSkills(skills: List<SelectedTextSkill>) {
        setOneShotTextSkills(skills.distinctBy(SelectedTextSkill::selectionKey))
    }

    fun selectTextSkills(skills: List<SelectedTextSkill>, scope: TextSkillSelectionScope) {
        when (scope) {
            TextSkillSelectionScope.ONE_SHOT -> selectOneShotTextSkills(skills)
            TextSkillSelectionScope.SESSION -> addSessionTextSkills(skills)
        }
    }

    fun removeOneShotTextSkill(skill: SelectedTextSkill) {
        setOneShotTextSkills(_oneShotTextSkills.value.filterNot { it == skill })
    }

    fun addSessionTextSkills(skills: List<SelectedTextSkill>) {
        viewModelScope.launch {
            val chatId = chatRoomId
            if (chatId <= 0) {
                // No chat row to key the bindings on yet, so hold the picks in memory. They still take
                // part in the very next request and are written out once the row is saved.
                setPendingSessionTextSkills(
                    mergeTextSkillSelection(pendingSessionTextSkills.value, skills, TextSkillSelectionScope.SESSION)
                )
                loadSessionTextSkills()
                return@launch
            }
            val existingKeys = _sessionTextSkills.value.mapTo(mutableSetOf(), SessionTextSkillBinding::selectionKey)
            val additions = skills.filterNot { skill -> skill.selectionKey() in existingKeys }
            val start = _sessionTextSkills.value.size
            additions.forEachIndexed { index, skill ->
                chatRepository.saveSessionTextSkillBinding(
                    SessionTextSkillBinding(
                        chatId = chatId,
                        packageId = skill.packageId,
                        skillId = skill.skillId,
                        variantKey = skill.variantKey,
                        displayName = skill.displayName,
                        orderIndex = start + index
                    )
                )
            }
            loadSessionTextSkills()
        }
    }

    fun setSessionTextSkillEnabled(binding: SessionTextSkillBinding, enabled: Boolean) {
        viewModelScope.launch {
            if (binding.chatId > 0) {
                chatRepository.setSessionTextSkillBindingEnabled(
                    binding.chatId,
                    binding.packageId,
                    binding.skillId,
                    binding.variantKey,
                    enabled
                )
            } else {
                setPendingSessionTextSkills(
                    pendingSessionTextSkills.value.map { selection ->
                        if (selection.skill.selectionKey() == binding.selectionKey()) {
                            selection.copy(isEnabled = enabled)
                        } else {
                            selection
                        }
                    }
                )
            }
            loadSessionTextSkills()
        }
    }

    fun removeSessionTextSkill(binding: SessionTextSkillBinding) {
        viewModelScope.launch {
            if (binding.chatId > 0) {
                chatRepository.removeSessionTextSkillBinding(
                    binding.chatId,
                    binding.packageId,
                    binding.skillId,
                    binding.variantKey
                )
            } else {
                setPendingSessionTextSkills(
                    pendingSessionTextSkills.value.filterNot { selection ->
                        selection.skill.selectionKey() == binding.selectionKey()
                    }
                )
            }
            loadSessionTextSkills()
        }
    }

    private suspend fun loadSessionTextSkills() {
        val persisted = if (chatRoomId > 0) chatRepository.fetchSessionTextSkillBindings(chatRoomId) else emptyList()
        _sessionTextSkills.value = persisted + pendingSessionTextSkills.value.mapIndexed { index, selection ->
            selection.toSessionBinding(chatId = UNSAVED_SESSION_CHAT_ID, orderIndex = persisted.size + index)
        }
    }

    private fun setPendingSessionTextSkills(selections: List<PendingTextSkillSelection>) {
        pendingSessionTextSkills.value = selections
        if (isCloudRoom) cloudConversation.rememberSkills(selections)
        else savedStateHandle[PENDING_SESSION_TEXT_SKILLS_STATE_KEY] = encodePendingTextSkillSelections(selections)
    }

    /**
     * Single place where "this chat now has a database row" is recorded, so every save path also gets
     * the chance to write out session-scope Skills the user picked while the row did not exist yet.
     */
    private suspend fun recordPersistedChatRoom(chatId: Int) {
        launchState.recordPersistedChatRoomId(chatId)
        if (flushPendingSessionTextSkills(chatId)) loadSessionTextSkills()
    }

    /**
     * Writes the picks made before the chat row existed, so later turns read them back from the
     * database. Returns whether anything was written.
     */
    private suspend fun flushPendingSessionTextSkills(chatId: Int): Boolean {
        val pending = pendingSessionTextSkills.value
        if (chatId <= 0 || pending.isEmpty()) return false
        val existingKeys = chatRepository.fetchSessionTextSkillBindings(chatId)
            .mapTo(mutableSetOf(), SessionTextSkillBinding::selectionKey)
        var orderIndex = existingKeys.size
        pending.forEach { selection ->
            if (!existingKeys.add(selection.skill.selectionKey())) return@forEach
            chatRepository.saveSessionTextSkillBinding(
                selection.toSessionBinding(chatId = chatId, orderIndex = orderIndex)
            )
            orderIndex++
        }
        setPendingSessionTextSkills(emptyList())
        return true
    }

    private fun compileTextSkillSnapshot(includeOneShot: Boolean = true) = textSkillInvocationCompiler.compile(
        textSkillCandidates(includeOneShot)
    )

    private fun textSkillCandidates(includeOneShot: Boolean = true): List<TextSkillInvocationCandidate> =
        _sessionTextSkills.value.filter(SessionTextSkillBinding::isEnabled).map { binding ->
            TextSkillInvocationCandidate(
                TextSkillVariantKey(binding.packageId, binding.skillId, binding.variantKey),
                SkillInvocationSource.SESSION
            )
        } + _oneShotTextSkills.value.takeIf { includeOneShot }.orEmpty().map { skill ->
            TextSkillInvocationCandidate(
                TextSkillVariantKey(skill.packageId, skill.skillId, skill.variantKey),
                SkillInvocationSource.ONE_SHOT
            )
        }

    private fun persistEditedBranchThenComplete() {
        viewModelScope.launch {
            try {
                val persisted = withContext(Dispatchers.IO) {
                    chatRepository.saveChat(
                        chatRoom = _chatRoom.value,
                        messages = persistableMessages(_groupedMessages.value),
                        chatPlatformModels = _chatPlatformModels.value
                    )
                }
                _chatRoom.value = persisted
                recordPersistedChatRoom(persisted.id)
                _groupedMessages.value = withContext(Dispatchers.IO) { fetchGroupedMessages(persisted.id) }
                completeChat()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _attachmentNotice.value = error.message ?: error::class.simpleName.orEmpty()
                _loadingStates.value = emptyList()
            }
        }
    }

    private fun persistTextSkillSnapshotThenComplete(
        snapshot: cn.nabr.chatwithchat.data.textskill.TextSkillInvocationSnapshot,
        clearOneShotAfterPersistence: Boolean = true
    ) {
        viewModelScope.launch {
            try {
                val persisted = withContext(Dispatchers.IO) {
                    chatRepository.saveChatWithTextSkillInvocation(
                        chatRoom = _chatRoom.value,
                        messages = persistableMessages(_groupedMessages.value),
                        chatPlatformModels = _chatPlatformModels.value,
                        snapshot = snapshot
                    )
                }
                _chatRoom.value = persisted
                recordPersistedChatRoom(persisted.id)
                if (isInitialRequestInFlight) {
                    launchState.recordInitialRequestPersisted()
                    isInitialRequestInFlight = false
                }
                _groupedMessages.value = withContext(Dispatchers.IO) { fetchGroupedMessages(persisted.id) }
                if (clearOneShotAfterPersistence) setOneShotTextSkills(emptyList())
                loadSessionTextSkills()
                completeChat(ChatRequestContext(textSkillInvocation = snapshot))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _attachmentNotice.value = error.message ?: "Skill 快照保存失败"
                _loadingStates.value = emptyList()
            }
        }
    }

    private fun setOneShotTextSkills(skills: List<SelectedTextSkill>) {
        _oneShotTextSkills.value = skills
        if (!isCloudRoom) savedStateHandle[ONE_SHOT_TEXT_SKILLS_STATE_KEY] = TEXT_SKILL_SELECTION_JSON.encodeToString(skills)
    }

    private fun restoreQueuedQuestion(questionText: String) {
        if (questionText.isBlank()) return
        question.setTextAndPlaceCursorAtEnd(questionText)
    }

    private fun deleteDraftFiles(attachment: ChatAttachmentDraft) = discardDraftFiles(attachment)

    /**
     * Assistant revisions are stored newest-first: revisions[0] is the newest
     * saved answer, and ACTIVE_REVISION_LATEST points at the live content.
     */
    private fun updateAssistantRevisionSelection(
        turnIndex: Int,
        platformIndex: Int,
        nextIndex: (MessageV2) -> Int
    ) {
        // The arrows are already disabled while a turn runs, but the guard belongs here too: this is the
        // last write to `_groupedMessages` that was reachable mid-stream, and the rule it upholds — the
        // running turn is the only writer for as long as it runs — has to hold whatever the UI decides to
        // render. Without it the write races the stream, and `persistCurrentChatSnapshot` below saves a
        // half-written answer that the end-of-turn save then has to overwrite.
        if (isTurnInFlight()) return
        _groupedMessages.update {
            updateAssistantSlot(
                groupedMessages = it,
                turnIndex = turnIndex,
                platformIndex = platformIndex
            ) { message ->
                message.selectRevision(nextIndex(message))
            }
        }
        persistCurrentChatSnapshot()
    }

    private fun isTurnInFlight(): Boolean = isTurnInFlight(
        loadingStates = _loadingStates.value,
        isPersistingCompletion = _isPersistingCompletion.value
    )

    private fun formatCurrentDateForExport(): String = formatCurrentDate()

    private suspend fun fetchMessages() {
        // A running turn holds newer state than the database does — it has not saved yet — so reading
        // over it would replace a streaming answer with the pre-turn history and clear the loading
        // state, leaving the screen idle-looking while the work continued out of sight. The mirror in
        // `observeStateChanges` supplies the messages instead.
        if (shouldYieldRoomLoad(chatTurnCoordinator.isLive(turnKey))) {
            _isLoaded.update { true }
            return
        }

        // If the room isn't new
        if (chatRoomId != 0) {
            _groupedMessages.update { fetchGroupedMessages(chatRoomId) }
            if (_groupedMessages.value.assistantMessages.size != _indexStates.value.size) {
                _indexStates.update { List(_groupedMessages.value.assistantMessages.size) { 0 } }
            }
            _loadingStates.update { emptyList() }
            _isLoaded.update { true } // Finish fetching
            return
        }

        // When message id should sync after saving chats
        if (_chatRoom.value.id != 0) {
            _groupedMessages.update { fetchGroupedMessages(_chatRoom.value.id) }
            return
        }
    }

    private suspend fun fetchGroupedMessages(chatId: Int): GroupedMessages {
        val room = chatRepository.fetchChatListV2().firstOrNull { it.id == chatId }
        return chatRepository.groupedMessagesFor(chatId, room?.activeBranchHeadId ?: 0)
    }

    private fun recoverInitialRequestIfNeeded() {
        if (initialRequestRecoveryComplete) return
        viewModelScope.launch {
            try {
                val recovered = withContext(Dispatchers.IO) {
                    val recoveredChatId = chatRepository.findChatIdByInitialRequestId(initialRequestId)
                        ?.takeIf { it > 0 }
                        ?: return@withContext null
                    val recoveredChatRoom = chatRepository.fetchChatListV2()
                        .firstOrNull { it.id == recoveredChatId }
                        ?: return@withContext null
                    recoveredChatRoom to fetchGroupedMessages(recoveredChatId)
                }
                if (recovered != null) {
                    val (recoveredChatRoom, recoveredMessages) = recovered
                    recordPersistedChatRoom(recoveredChatRoom.id)
                    launchState.recordInitialRequestPersisted()
                    _chatRoom.value = recoveredChatRoom
                    _groupedMessages.value = recoveredMessages
                    _indexStates.value = List(recoveredMessages.assistantMessages.size) { 0 }
                    _loadingStates.value = emptyList()
                    _isLoaded.value = true
                }
            } finally {
                initialRequestRecoveryComplete = true
                maybeSendInitialQuestion()
            }
        }
    }

    /**
     * Gives the chat a database row before its turn starts, if it does not have one yet.
     *
     * Turns outlive their screen, which only helps if the user can get back to the screen. A chat that
     * has never been saved has no row, so it is absent from the history list and unreachable — and with
     * a tool loop that means an approval prompt nobody can answer, on a turn nobody can watch or stop.
     * The prompt was not even inert: it carries the chat id, which is `0` for every unsaved chat, so it
     * surfaced in whichever *new* chat the user opened next, attached to a turn whose messages were
     * nowhere on screen.
     *
     * Saving first also settles the turn key. [turnKeyFor] falls back to a per-entry nonce only while the
     * id is `0`, so from here on every turn keys on `chat:<id>` and one-turn-per-chat is real.
     *
     * The Skill path already did this through `saveChatWithTextSkillInvocation`; this is the same
     * guarantee for the ordinary send, which is the common case and the one that broke.
     */
    private suspend fun persistChatBeforeTurnIfNeeded() {
        if (_chatRoom.value.id > 0) return
        val snapshot = _groupedMessages.value
        if (snapshot.userMessages.isEmpty()) return

        val savedChatRoom = withContext(Dispatchers.IO) {
            chatRepository.saveChat(
                chatRoom = _chatRoom.value,
                messages = persistableMessages(snapshot),
                chatPlatformModels = _chatPlatformModels.value
            )
        }
        recordPersistedChatRoom(savedChatRoom.id)
        if (isInitialRequestInFlight) {
            launchState.recordInitialRequestPersisted()
            isInitialRequestInFlight = false
        }
        _chatRoom.value = savedChatRoom
        // Re-read so the messages carry the ids the database assigned. The empty assistant row is not
        // persisted — `persistableMessages` drops it — and `ensureCurrentTurnAssistantSlot` recreates it
        // in the turn that follows.
        _groupedMessages.value = withContext(Dispatchers.IO) {
            fetchGroupedMessages(savedChatRoom.id)
        }
    }

    /**
     * Saves the chat if needed, then starts the turn.
     *
     * The save is on `viewModelScope` because it has to finish before the turn begins. That window is one
     * database insert; losing it to navigation costs the unsent message and nothing else, and the user
     * sees the notice below rather than a chat that silently went nowhere.
     */
    private fun completeChatAfterEnsuringChatRow(requestContext: ChatRequestContext = ChatRequestContext()) {
        if (_chatRoom.value.id > 0) {
            completeChat(requestContext)
            return
        }
        _loadingStates.update { listOf(LoadingState.Loading) }
        viewModelScope.launch {
            try {
                persistChatBeforeTurnIfNeeded()
                completeChat(requestContext)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _attachmentNotice.update { error.message ?: error::class.simpleName.orEmpty() }
                _loadingStates.update { emptyList() }
            }
        }
    }

    private fun fetchChatRoom() {
        viewModelScope.launch {
            val loadedChatRoom = if (chatRoomId == 0) {
                ChatRoomV2(id = 0, title = context.getString(R.string.untitled_chat), enabledPlatform = enabledPlatformsInChat)
            } else {
                // The row can be gone (deleted while this screen was in the back stack); `first` crashed here.
                chatRepository.fetchChatListV2().firstOrNull { it.id == chatRoomId } ?: run {
                    _attachmentNotice.update { context.getString(R.string.chat_not_found) }
                    return@launch
                }
            }
            _chatRoom.update {
                currentChatPlatformUid()?.let { platformUid ->
                    if (platformUid in loadedChatRoom.enabledPlatform) {
                        loadedChatRoom
                    } else {
                        loadedChatRoom.copy(enabledPlatform = loadedChatRoom.enabledPlatform + platformUid)
                    }
                } ?: loadedChatRoom
            }
            maybeSendInitialQuestion()
            refreshContextCompactionNotice()
        }
    }

    private fun fetchEnabledPlatformsInApp() {
        viewModelScope.launch {
            val allPlatforms = settingRepository.fetchPlatformV2s()
            val availableModels = settingRepository.fetchEnabledChatModels()
            _platformsInApp.update { allPlatforms }
            _enabledPlatformsInApp.update { allPlatforms.filter { it.enabled } }
            _availableChatModels.update { availableModels }
            initializeChatPlatformModels(availableModels)
            maybeSendInitialQuestion()
            refreshContextCompactionNotice()
        }
    }

    private fun maybeSendInitialQuestion() {
        if (isCloudRoom) return
        if (!initialRequestRecoveryComplete) return
        if (launchState.initialQuestionConsumed) return
        if (isInitialRequestInFlight) return
        if (chatRoomId != 0) return
        if (initialQuestion.isBlank() && initialAttachmentPaths.isEmpty()) return
        if (_chatRoom.value.id == -1) return

        val enabledPlatformUids = _enabledPlatformsInApp.value.map { it.uid }.toSet()
        if ((enabledPlatformsInChat.toSet() - enabledPlatformUids).isNotEmpty()) return

        isInitialRequestInFlight = true
        val sendInitialQuestion = {
            if (initialQuestion.isNotBlank()) {
                question.setTextAndPlaceCursorAtEnd(initialQuestion)
            }
            askQuestion()
        }
        if (!launchState.initialAttachmentsConsumed) {
            if (initialAttachmentPaths.isNotEmpty()) {
                enqueueSelectedFiles(
                    filePaths = initialAttachmentPaths,
                    onAdmissionComplete = sendInitialQuestion
                )
                return
            }
        }
        sendInitialQuestion()
    }

    private suspend fun initializeChatPlatformModels(availableModels: List<AvailableChatModel>) {
        val persistedModels = if (chatRoomId != 0) {
            chatRepository.fetchChatPlatformModels(chatRoomId)
        } else {
            emptyMap()
        }
        val lastSelectedModel = settingRepository.fetchLastSelectedModel()
        val selectedModel = selectPersistedModel(availableModels, persistedModels, lastSelectedModel)
            ?: selectInitialModel(availableModels)

        memoryEnabledState.update { settingRepository.fetchMemoryEnabled() }
        if (selectedModel == null) {
            _lastSelectedModel.update { null }
            _chatPlatformModels.update { emptyMap() }
            _currentReasoningMode.update { ReasoningMode.AUTO }
            _loadingStates.update { emptyList() }
            return
        }

        val selectedReasoningMode = selectedModel.platform.coerceReasoningModeForModel(
            persistedModels[selectedModel.platformUid]
                ?.takeIf { it.model == selectedModel.modelId }
                ?.reasoningMode
                ?: selectInitialReasoningMode(selectedModel),
            selectedModel.modelId
        )
        val selectedConfig = ChatPlatformConfig(
            platformUid = selectedModel.platformUid,
            model = selectedModel.modelId,
            reasoningMode = selectedReasoningMode
        )
        _lastSelectedModel.update {
            LastSelectedModel(
                platformUid = selectedModel.platformUid,
                model = selectedModel.modelId,
                reasoningMode = selectedReasoningMode
            )
        }
        _currentReasoningMode.update { selectedReasoningMode }
        val mergedModels = persistedModels + (selectedModel.platformUid to selectedConfig)
        _chatRoom.update { chatRoom ->
            if (selectedModel.platformUid in chatRoom.enabledPlatform) {
                chatRoom
            } else {
                chatRoom.copy(enabledPlatform = chatRoom.enabledPlatform + selectedModel.platformUid)
            }
        }
        // Same reason as in [fetchMessages]: this runs during startup, and a turn adopted from the
        // coordinator is newer than anything the database can offer.
        val yieldToLiveTurn = shouldYieldRoomLoad(chatTurnCoordinator.isLive(turnKey))
        if (!yieldToLiveTurn) {
            _loadingStates.update { emptyList() }
        }
        _chatPlatformModels.update { mergedModels }

        if (chatRoomId != 0 && mergedModels != persistedModels) {
            chatRepository.saveChatPlatformModels(chatRoomId, mergedModels)
        }
        if (chatRoomId != 0 && !yieldToLiveTurn) {
            _groupedMessages.update { fetchGroupedMessages(chatRoomId) }
            _indexStates.update { current ->
                List(_groupedMessages.value.assistantMessages.size) { index -> current.getOrElse(index) { 0 } }
            }
        }
    }

    private suspend fun selectInitialModel(availableModels: List<AvailableChatModel>): AvailableChatModel? {
        val routeModel = if (chatRoomId == 0 && initialModel.isNotBlank()) {
            availableModels.firstOrNull { model ->
                model.platformUid in initialEnabledPlatformsInChat && model.modelId == initialModel.trim()
            }
        } else {
            null
        }

        return routeModel ?: settingRepository.resolveDefaultChatModel()
    }

    private suspend fun selectInitialReasoningMode(selectedModel: AvailableChatModel): ReasoningMode {
        val lastSelectedModel = settingRepository.fetchLastSelectedModel()
        return if (
            lastSelectedModel?.platformUid == selectedModel.platformUid &&
            lastSelectedModel.model == selectedModel.modelId
        ) {
            lastSelectedModel.reasoningMode
        } else {
            selectedModel.platform.defaultReasoningMode()
        }
    }

    private fun selectPersistedModel(
        availableModels: List<AvailableChatModel>,
        persistedModels: Map<String, ChatPlatformConfig>,
        lastSelectedModel: LastSelectedModel?
    ): AvailableChatModel? {
        if (chatRoomId == 0) return null

        lastSelectedModel?.let { selected ->
            availableModels.firstOrNull { model ->
                model.platformUid == selected.platformUid && model.modelId == selected.model
            }?.let { return it }
        }
        return persistedModels.firstNotNullOfOrNull { (platformUid, config) ->
            availableModels.firstOrNull { model -> model.platformUid == platformUid && model.modelId == config.model }
        }
    }

    /**
     * Mirrors the running turn and finishes what the coordinator cannot.
     *
     * The save itself moved to [ChatTurnCoordinator]: it used to hang off a `_loadingStates` collector
     * here, which is precisely why a departing screen lost its answer — the collector died with the
     * scope before it could ever see the turn complete. What is left is the part that only makes sense
     * with a screen present, driven by the coordinator's completion event.
     *
     * The mirror is one-way. Sending and editing are already blocked while a turn runs, and revision
     * navigation is guarded by `isTurnInFlight`, so nothing here can be fighting the coordinator for
     * `_groupedMessages`.
     */
    private fun observeStateChanges() {
        viewModelScope.launch {
            turnKeyFlow
                .flatMapLatest { key -> chatTurnCoordinator.liveTurn(key) }
                .collectLatest { turn ->
                    if (turn == null) {
                        // Cleared explicitly rather than mirrored: `collectLatest` cancels the inner
                        // collectors as soon as the turn is removed, so the final `false` may never arrive.
                        _isPersistingCompletion.value = false
                        _thinkingSlots.value = emptySet()
                        return@collectLatest
                    }
                    coroutineScope {
                        launch {
                            var begunAttemptId: String? = null
                            turn.messages.collect { messages ->
                                _groupedMessages.value = messages
                                richInteractionActiveSlot = turn.request.turnIndex to turn.request.platformIndex
                                // Only register the attempt once per turn.attemptId instead of hashing
                                // the full growing answer+thoughts with SHA-256 on every 50ms publish.
                                if (begunAttemptId != turn.attemptId) {
                                    richInteractionSource(
                                        turn.request.turnIndex,
                                        turn.request.platformIndex,
                                        requireSelected = false
                                    )?.let { source ->
                                        richInteractionHost.beginAttempt(source, turn.attemptId)
                                        begunAttemptId = turn.attemptId
                                    }
                                }
                            }
                        }
                        launch { turn.loadingStates.collect { states -> _loadingStates.value = states } }
                        launch { turn.isPersisting.collect { persisting -> _isPersistingCompletion.value = persisting } }
                        launch { turn.thinkingSlots.collect { slots -> _thinkingSlots.value = slots } }
                    }
                }
        }

        viewModelScope.launch {
            chatTurnCoordinator.completions.collect { completion ->
                if (completion.key != turnKeyFlow.value) return@collect
                onTurnPersisted(completion)
            }
        }
    }

    /**
     * The screen-side half of finishing a turn: adopt the ids and timestamps the save assigned.
     *
     * Skipped entirely when no screen is alive, which is correct — none of it changes stored data.
     */
    private suspend fun onTurnPersisted(completion: ChatTurnCoordinator.TurnCompletion) {
        try {
            val savedChatRoom = completion.savedChatRoom
            val wasNewChat = _chatRoom.value.id == 0
            recordPersistedChatRoom(savedChatRoom.id)
            _chatRoom.update { currentChatRoom ->
                if (wasNewChat) {
                    savedChatRoom
                } else {
                    // Only the timestamp is adopted: the rest of the row may have been edited meanwhile
                    // (a rename), but keeping the pre-save last-use time would let the next save write an
                    // older value back over this one.
                    currentChatRoom.copy(updatedAt = savedChatRoom.updatedAt)
                }
            }
            val persistedRoom = chatRepository.fetchChatListV2().firstOrNull { it.id == savedChatRoom.id }
            if (persistedRoom != null) _chatRoom.update { it.copy(activeBranchHeadId = persistedRoom.activeBranchHeadId) }
            _groupedMessages.value = completion.persistedMessages
            _indexStates.update { current ->
                List(completion.persistedMessages.assistantMessages.size) { index -> current.getOrElse(index) { 0 } }
            }
            richInteractionSource(
                completion.turnIndex,
                completion.platformIndex,
                messages = completion.persistedMessages,
                requireSelected = false
            )?.let { source ->
                richInteractionHost.completeAttempt(
                    source = source.copy(isStreaming = false),
                    attemptId = completion.attemptId,
                    outcome = completion.terminalOutcome,
                    saveSucceeded = true
                )
            }
            _interactionVersion.value += 1
            refreshContextCompactionNotice()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            _attachmentNotice.update { error.message ?: error::class.simpleName.orEmpty() }
        }
    }

    private fun resolvePlatformSelection(
        platform: PlatformV2,
        requestedModelId: String? = null
    ): ResolvedChatPlatform {
        val chatConfig = _chatPlatformModels.value[platform.uid]
        val chatModel = requestedModelId?.trim().takeIf { it?.isNotBlank() == true }
            ?: chatConfig?.model?.trim().orEmpty()
        val platformWithChatModel = if (chatModel.isBlank() || chatModel == platform.model) {
            platform
        } else {
            platform.copy(model = chatModel)
        }
        val reasoningMode = platformWithChatModel.coerceReasoningModeForModel(
            chatConfig
                ?.takeIf { config -> config.model == platformWithChatModel.model }
                ?.reasoningMode
                ?: platform.defaultReasoningMode(),
            platformWithChatModel.model
        )

        return ResolvedChatPlatform(
            platform = platformWithChatModel,
            reasoningMode = reasoningMode
        )
    }

    private fun preferredMemoryPlatform(): PlatformV2? {
        val chatPlatform = currentChatPlatform() ?: return null
        return resolvePlatformSelection(chatPlatform).platform
    }
    private fun persistCurrentChatSnapshot() {
        viewModelScope.launch {
            val chatRoom = _chatRoom.value
            val groupedMessages = _groupedMessages.value
            if (chatRoom.id <= 0) return@launch
            if (groupedMessages.userMessages.isEmpty()) return@launch
            if (groupedMessages.userMessages.size != groupedMessages.assistantMessages.size) return@launch

            withContext(Dispatchers.IO) {
                chatRepository.saveChatWithActiveBranch(
                    chatRoom = chatRoom,
                    messages = persistableMessages(groupedMessages),
                    chatPlatformModels = _chatPlatformModels.value,
                    activeBranchHead = groupedMessages.userMessages.lastOrNull()
                )
            }
        }
    }

    companion object {
        private const val TAG = "ChatViewModel"
        private const val ONE_SHOT_TEXT_SKILLS_STATE_KEY = "one_shot_text_skills"
        private const val PENDING_SESSION_TEXT_SKILLS_STATE_KEY = "pending_session_text_skills"

        // Chat id carried by session bindings that only exist in memory, because the chat has no row yet.
        private const val UNSAVED_SESSION_CHAT_ID = 0
        private val TEXT_SKILL_SELECTION_JSON = Json

        fun assistantSlotKey(turnIndex: Int, platformIndex: Int): String = "$turnIndex:$platformIndex"
    }
}

internal fun SessionTextSkillBinding.selectionKey(): String = "$packageId:$skillId:$variantKey"

internal fun PendingTextSkillSelection.toSessionBinding(chatId: Int, orderIndex: Int): SessionTextSkillBinding =
    SessionTextSkillBinding(
        chatId = chatId,
        packageId = skill.packageId,
        skillId = skill.skillId,
        variantKey = skill.variantKey,
        displayName = skill.displayName,
        orderIndex = orderIndex,
        isEnabled = isEnabled
    )

/**
 * Whether a turn owns the message list right now.
 *
 * The rule this encodes is that a running turn is the only writer of `_groupedMessages` for as long as
 * it runs. Sending and editing were already blocked by the composer, but revision navigation was not —
 * nothing stops the user scrolling to an older turn while the newest one streams — and the model menu
 * stays open on purpose, so both need a guard that does not depend on what the UI chose to render.
 *
 * The persisting half matters as much as the loading half: once `markPlatformLoadingComplete` has
 * flipped `isPersistingCompletion`, `saveChat` is in flight against the same list, and a write landing
 * there is saved or lost depending on timing.
 */
/**
 * Deletes the files a discarded draft owns, and drops their cached payloads with them.
 *
 * The eviction lives here, next to the delete, so the two cannot drift: a payload keyed on a path whose
 * file has just been removed can only ever be stale. Targeting exact paths is also the point — the
 * cache is a process-level object shared by every chat and by the repository's encoder, so the previous
 * blanket `clear()` on teardown threw away payloads other chats were still using.
 *
 * Paths not owned by the draft are left alone; see [ownedPathsToDeleteOnDiscard] for what that means.
 */
internal fun discardDraftFiles(attachment: ChatAttachmentDraft) {
    attachment.ownedPathsToDeleteOnDiscard().forEach { filePath ->
        AttachmentPayloadCache.remove(filePath)
        java.io.File(filePath).delete()
    }
}

internal fun isTurnInFlight(
    loadingStates: List<ChatViewModel.LoadingState>,
    isPersistingCompletion: Boolean
): Boolean = isPersistingCompletion || loadingStates.any { it == ChatViewModel.LoadingState.Loading }

internal fun shouldRecoverInitialRequest(
    routeChatRoomId: Int,
    initialRequestId: Int,
    initialQuestion: String,
    initialAttachmentPaths: List<String>
): Boolean = routeChatRoomId == 0 &&
    initialRequestId < 0 &&
    (initialQuestion.isNotBlank() || initialAttachmentPaths.isNotEmpty())

internal suspend fun prepareMemoryContextWhenEnabled(
    memoryEnabled: Boolean,
    prepare: suspend () -> PreparedMemoryContext
): PreparedMemoryContext = if (memoryEnabled) {
    runCatching { prepare() }.getOrDefault(PreparedMemoryContext())
} else {
    PreparedMemoryContext()
}

internal data class MemoryTurnSnapshotKey(
    val chatId: Int,
    val turnIndex: Int,
    val createdAt: Long,
    val content: String,
    val attachmentSemantics: List<Pair<String, String>>
)

internal fun ChatViewModel.GroupedMessages.memoryTurnSnapshotKey(chatId: Int): MemoryTurnSnapshotKey? {
    val latest = userMessages.lastOrNull() ?: return null
    return MemoryTurnSnapshotKey(
        chatId = chatId,
        turnIndex = userMessages.lastIndex,
        createdAt = latest.createdAt,
        content = latest.content,
        attachmentSemantics = latest.attachments.map { attachment ->
            attachment.resolvedDisplayName to attachment.mimeType
        }
    )
}

internal class TurnMemoryContextCache(
    private val maxEntries: Int = 32
) {
    private val mutex = Mutex()
    private val contexts = LinkedHashMap<MemoryTurnSnapshotKey, PreparedMemoryContext>()

    suspend fun getOrPrepare(
        key: MemoryTurnSnapshotKey?,
        prepare: suspend () -> PreparedMemoryContext
    ): PreparedMemoryContext {
        if (key == null) return prepare()
        return mutex.withLock {
            contexts[key]?.let { cached -> return@withLock cached }
            prepare().also { prepared ->
                contexts[key] = prepared
                while (contexts.size > maxEntries.coerceAtLeast(1)) {
                    contexts.remove(contexts.keys.first())
                }
            }
        }
    }
}

internal fun groupedMessagesThroughTurn(
    groupedMessages: ChatViewModel.GroupedMessages,
    turnIndex: Int
): ChatViewModel.GroupedMessages = groupedMessages.copy(
    userMessages = groupedMessages.userMessages.take(turnIndex + 1),
    assistantMessages = groupedMessages.assistantMessages.take(turnIndex + 1)
)

/**
 * Pure branch proposal for editing a direct-mode user turn.
 *
 * The original messages stay in retainedMessages. The replacement is a new row whose
 * MessageV2.linkedMessageId points at the previous user turn. A persisted branch-head can later
 * reconstruct this path without rewriting or deleting the old tail. id == 0 until Room assigns an id.
 */
internal data class EditedLocalMessageBranch(
    val retainedMessages: List<MessageV2>,
    val activeMessages: ChatViewModel.GroupedMessages,
    val branchHeadMessageId: Int
)

internal fun buildEditedLocalMessageBranch(
    groupedMessages: ChatViewModel.GroupedMessages,
    editedMessage: MessageV2,
    attachments: List<ChatAttachment>,
    createdAt: Long,
    platformUid: String
): EditedLocalMessageBranch? {
    val turnIndex = groupedMessages.userMessages.indexOfFirst { it.id == editedMessage.id }
    if (turnIndex < 0) return null

    val previousUserMessageId = groupedMessages.userMessages.getOrNull(turnIndex - 1)?.id ?: 0
    val replacement = editedMessage.copy(
        id = 0,
        linkedMessageId = previousUserMessageId,
        attachments = attachments,
        createdAt = createdAt,
        platformType = null
    )
    val activeUsers = groupedMessages.userMessages.take(turnIndex) + replacement
    val activeAssistantRows = groupedMessages.assistantMessages.take(turnIndex) + listOf(
        listOf(createEmptyAssistantMessage(replacement.chatId, platformUid))
    )
    val retained = (persistableMessages(groupedMessages) + replacement)
        .distinctBy { if (it.id > 0) "id:" + it.id else "new:" + it.createdAt + ":" + it.content }

    return EditedLocalMessageBranch(
        retainedMessages = retained,
        activeMessages = ChatViewModel.GroupedMessages(activeUsers, activeAssistantRows),
        branchHeadMessageId = replacement.id
    )
}

/** Rebuilds selected user-message ancestry using linkedMessageId as its parent pointer. */
internal fun selectLocalMessageBranchPath(
    messages: List<MessageV2>,
    branchHeadMessageId: Int
): ChatViewModel.GroupedMessages {
    val ordered = messages.sortedWith(compareBy<MessageV2> { it.createdAt }.thenBy { it.id })
    val usersById = ordered.asSequence()
        .filter { it.platformType == null && it.id > 0 }
        .associateBy(MessageV2::id)
    val head = usersById[branchHeadMessageId]
        ?: return groupedMessagesFromMessages(ordered)

    val path = mutableListOf<MessageV2>()
    val visited = mutableSetOf<Int>()
    var cursor: MessageV2? = head
    while (cursor != null && visited.add(cursor.id)) {
        path += cursor
        cursor = cursor.linkedMessageId.takeIf { it > 0 }?.let(usersById::get)
    }
    val selectedUsers = path.asReversed()
    val assistantsByUser = selectedUsers.associate { user ->
        val nextStoredUser = ordered.firstOrNull {
            it.platformType == null && compareValuesBy(it, user, MessageV2::createdAt, MessageV2::id) > 0
        }
        val row = ordered.filter { candidate ->
            candidate.platformType != null &&
                candidate.createdAt >= user.createdAt &&
                (nextStoredUser == null || compareValuesBy(candidate, nextStoredUser, MessageV2::createdAt, MessageV2::id) < 0) &&
                (candidate.linkedMessageId == 0 || candidate.linkedMessageId == user.id)
        }
        user.id to row
    }

    return ChatViewModel.GroupedMessages(
        userMessages = selectedUsers,
        assistantMessages = selectedUsers.map { assistantsByUser[it.id].orEmpty() }
    )
}

private fun groupedMessagesFromMessages(messages: List<MessageV2>): ChatViewModel.GroupedMessages {
    val users = mutableListOf<MessageV2>()
    val assistants = mutableListOf<MutableList<MessageV2>>()
    messages.forEach { message ->
        if (message.platformType == null) {
            users += message
            assistants.add(mutableListOf())
        } else if (assistants.isNotEmpty()) {
            assistants.last() += message
        }
    }
    return ChatViewModel.GroupedMessages(users, assistants)
}

/**
 * Reads a chat's stored messages back into the turn-grouped shape the screen renders.
 *
 * Shared by the view model and [ChatTurnCoordinator] — the coordinator has to re-read after its own
 * save, to pick up the ids the database assigned, and neither should own the grouping rule alone.
 */
internal suspend fun ChatRepository.groupedMessagesFor(
    chatId: Int,
    activeBranchHeadId: Int = 0
): ChatViewModel.GroupedMessages {
    val messages = fetchMessagesV2(chatId).sortedWith(compareBy<MessageV2> { it.createdAt }.thenBy { it.id })
    if (activeBranchHeadId > 0) return selectLocalMessageBranchPath(messages, activeBranchHeadId)
    return groupLinearMessages(chatId, messages)
}

internal fun groupLinearMessages(
    chatId: Int,
    sortedMessages: List<MessageV2>
): ChatViewModel.GroupedMessages {
    val userMessages = mutableListOf<MessageV2>()
    val assistantMessages = mutableListOf<MutableList<MessageV2>>()
    val userIndexById = mutableMapOf<Int, Int>()
    val deferredLinkedAssistants = mutableMapOf<Int, MutableList<MessageV2>>()
    val existingUserIds = sortedMessages.asSequence()
        .filter { it.platformType == null && it.id > 0 }
        .mapTo(mutableSetOf()) { it.id }

    sortedMessages.forEach { message ->
        if (message.platformType == null) {
            userMessages.add(message)
            val turnAssistants = mutableListOf<MessageV2>()
            if (message.id > 0) {
                val turnIndex = userMessages.lastIndex
                userIndexById[message.id] = turnIndex
                deferredLinkedAssistants.remove(message.id)?.let(turnAssistants::addAll)
            }
            assistantMessages.add(turnAssistants)
        } else {
            val linkedId = message.linkedMessageId
            val linkedIndex = linkedId.takeIf { it > 0 }?.let(userIndexById::get)
            when {
                linkedIndex != null -> assistantMessages[linkedIndex].add(message)
                linkedId > 0 && linkedId in existingUserIds -> {
                    deferredLinkedAssistants.getOrPut(linkedId) { mutableListOf() }.add(message)
                }
                assistantMessages.isNotEmpty() -> assistantMessages.last().add(message)
                else -> {
                    userMessages.add(
                        MessageV2(
                            chatId = chatId,
                            content = "",
                            platformType = null,
                            createdAt = message.createdAt
                        )
                    )
                    assistantMessages.add(mutableListOf(message))
                }
            }
        }
    }

    return ChatViewModel.GroupedMessages(userMessages, assistantMessages)
}

internal fun persistableMessages(groupedMessages: ChatViewModel.GroupedMessages): List<MessageV2> {
    val ownedAssistants = groupedMessages.assistantMessages.flatMapIndexed { index, assistants ->
        val userId = groupedMessages.userMessages.getOrNull(index)?.id ?: 0
        assistants.map { assistant ->
            if (userId > 0) assistant.copy(linkedMessageId = userId) else assistant
        }
    }
    val merged = groupedMessages.userMessages + ownedAssistants
    return merged
        .filter {
            it.effectiveContent().isNotBlank() ||
                it.effectiveThoughts().isNotBlank() ||
                it.effectiveToolProgress().isNotEmpty() ||
                it.attachments.isNotEmpty() ||
                it.effectiveStickerRefs().isNotEmpty()
        }
        .sortedWith(compareBy<MessageV2> { it.createdAt }.thenBy { it.id })
}

internal fun createEmptyAssistantMessage(
    chatId: Int,
    platformUid: String
): MessageV2 = MessageV2(
    chatId = chatId,
    content = "",
    platformType = platformUid
)

internal fun createRetryAssistantMessage(
    currentMessage: MessageV2,
    chatId: Int,
    platformUid: String
): MessageV2 = createEmptyAssistantMessage(chatId, platformUid).copy(
    revisions = currentMessage.revisions
)

/**
 * A platform UID identifies provider credentials, not a concrete model. Preserve a completed
 * answer when the user changes models under the same provider by only reusing an unfinished slot
 * or an answer whose usage was recorded for the selected model.
 */
internal fun assistantCandidateMatchesModel(
    message: MessageV2,
    platformUid: String,
    modelId: String
): Boolean {
    if (message.platformType != platformUid) return false

    val candidateModel = message.effectiveTokenUsage()?.model?.trim().orEmpty()
    return candidateModel == modelId.trim() ||
        (candidateModel.isBlank() && message.isEffectivelyBlank())
}

internal fun normalizeAssistantRow(
    assistantMessages: List<MessageV2>,
    enabledPlatformsInChat: List<String>,
    chatId: Int
): List<MessageV2> {
    if (enabledPlatformsInChat.isEmpty()) return assistantMessages

    val consumedIndexes = mutableSetOf<Int>()
    val normalizedMessages = enabledPlatformsInChat.map { platformUid ->
        val matchedIndex = assistantMessages.indices.firstOrNull { index ->
            index !in consumedIndexes && assistantMessages[index].platformType == platformUid
        }

        if (matchedIndex == null) {
            createEmptyAssistantMessage(chatId, platformUid)
        } else {
            consumedIndexes += matchedIndex
            assistantMessages[matchedIndex]
        }
    }
    val overflowMessages = assistantMessages.filterIndexed { index, _ -> index !in consumedIndexes }

    return normalizedMessages + overflowMessages
}

internal fun updateAssistantSlot(
    groupedMessages: ChatViewModel.GroupedMessages,
    turnIndex: Int,
    platformIndex: Int,
    transform: (MessageV2) -> MessageV2
): ChatViewModel.GroupedMessages {
    if (turnIndex !in groupedMessages.assistantMessages.indices) return groupedMessages

    val currentTurnMessages = groupedMessages.assistantMessages[turnIndex]
    if (platformIndex !in currentTurnMessages.indices) return groupedMessages

    val updatedTurnMessages = currentTurnMessages.toMutableList()
    val updatedMessage = transform(updatedTurnMessages[platformIndex])
    if (updatedMessage == updatedTurnMessages[platformIndex]) return groupedMessages

    updatedTurnMessages[platformIndex] = updatedMessage
    val assistantMessages = groupedMessages.assistantMessages.toMutableList()
    assistantMessages[turnIndex] = updatedTurnMessages

    return groupedMessages.copy(assistantMessages = assistantMessages)
}
