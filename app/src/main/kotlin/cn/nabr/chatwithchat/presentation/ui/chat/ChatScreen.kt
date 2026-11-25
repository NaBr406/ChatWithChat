package cn.nabr.chatwithchat.presentation.ui.chat

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider.getUriForFile
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.context.stripInternalStickerMarkers
import cn.nabr.chatwithchat.data.database.entity.ACTIVE_REVISION_LATEST
import cn.nabr.chatwithchat.data.database.entity.MessageSourceMetadata
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.database.entity.effectiveContent
import cn.nabr.chatwithchat.data.database.entity.effectiveStickerRefs
import cn.nabr.chatwithchat.data.database.entity.effectiveThoughts
import cn.nabr.chatwithchat.data.database.entity.effectiveTokenUsage
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.richcontent.AssistantContentProjection
import cn.nabr.chatwithchat.data.richcontent.interaction.RichInteractionEvent
import cn.nabr.chatwithchat.data.richcontent.interaction.RichInteractionIdentity
import cn.nabr.chatwithchat.data.richcontent.openui.OpenUiEnvelope
import cn.nabr.chatwithchat.data.token.TokenUsageRecord
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsDropdownMenuItemColors
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import com.kyant.backdrop.backdrops.layerBackdrop
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

@OptIn(ExperimentalMaterial3Api::class)
/** Time constant (1 / angular frequency) of the critically damped streaming follow scroll. */
private const val STREAMING_FOLLOW_TIME_CONSTANT_MILLIS = 60f
/** How long the follow keeps running after the stream ends with nothing left to follow. */
private const val STREAMING_FOLLOW_SETTLE_MILLIS = 600f

@Composable
fun ChatScreen(
    chatViewModel: ChatViewModel = hiltViewModel(),
    stickerAssetViewModel: StickerAssetViewModel = hiltViewModel(),
    onBackAction: () -> Unit,
    navigationIcon: ImageVector = Icons.AutoMirrored.Filled.ArrowBack,
    navigationIconContentDescription: String? = null
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboard.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val navigationDescription = navigationIconContentDescription ?: stringResource(R.string.go_back)

    val chatRoom by chatViewModel.chatRoom.collectAsStateWithLifecycle()
    val groupedMessages by chatViewModel.groupedMessages.collectAsStateWithLifecycle()
    val indexStates by chatViewModel.indexStates.collectAsStateWithLifecycle()
    val loadingStates by chatViewModel.loadingStates.collectAsStateWithLifecycle()
    val isPersistingCompletion by chatViewModel.isPersistingCompletion.collectAsStateWithLifecycle()
    val interactionVersion by chatViewModel.interactionVersion.collectAsStateWithLifecycle()
    val bindRichInteraction = remember(chatViewModel, interactionVersion) {
        { turnIndex: Int, platformIndex: Int -> chatViewModel.bindRichInteractionDocument(turnIndex, platformIndex) }
    }
    val pendingSelectedAttachmentBatches by chatViewModel.pendingSelectedAttachmentBatches.collectAsStateWithLifecycle()
    val pendingMessageEditAttachmentBatches by chatViewModel.pendingMessageEditAttachmentBatches.collectAsStateWithLifecycle()
    val toolProgressStates by chatViewModel.toolProgressStates.collectAsStateWithLifecycle()
    val thinkingSlots by chatViewModel.thinkingSlots.collectAsStateWithLifecycle()
    val pendingToolApproval by chatViewModel.pendingToolApproval.collectAsStateWithLifecycle()
    val pendingUserQuestion by chatViewModel.pendingUserQuestion.collectAsStateWithLifecycle()
    val isChatTitleDialogOpen by chatViewModel.isChatTitleDialogOpen.collectAsStateWithLifecycle()
    val messageEditSession by chatViewModel.messageEditSession.collectAsStateWithLifecycle()
    val isSelectTextSheetOpen by chatViewModel.isSelectTextSheetOpen.collectAsStateWithLifecycle()
    val contextRangeSheet by chatViewModel.contextRangeSheet.collectAsStateWithLifecycle()
    val isContextCompacted by chatViewModel.isContextCompacted.collectAsStateWithLifecycle()
    val isLoaded by chatViewModel.isLoaded.collectAsStateWithLifecycle()
    val selectedAttachments by chatViewModel.selectedAttachments.collectAsStateWithLifecycle()
    val selectedTextSkills by chatViewModel.oneShotTextSkills.collectAsStateWithLifecycle()
    val availableTextSkills by chatViewModel.availableTextSkills.collectAsStateWithLifecycle()
    val sessionTextSkills by chatViewModel.sessionTextSkills.collectAsStateWithLifecycle()
    val attachmentNotice by chatViewModel.attachmentNotice.collectAsStateWithLifecycle()
    val platformsInApp by chatViewModel.platformsInApp.collectAsStateWithLifecycle()
    val chatPlatformModels by chatViewModel.chatPlatformModels.collectAsStateWithLifecycle()
    val lastSelectedModel by chatViewModel.lastSelectedModel.collectAsStateWithLifecycle()
    val availableChatModels by chatViewModel.availableChatModels.collectAsStateWithLifecycle()
    val currentReasoningMode by chatViewModel.currentReasoningMode.collectAsStateWithLifecycle()
    val enabledPlatformLookup = remember(platformsInApp) { platformsInApp.associateBy { it.uid } }
    val isIdle = loadingStates.all { it == ChatViewModel.LoadingState.Idle }
    val canSubmitOrEdit = isIdle && !isPersistingCompletion
    val currentModelOptions = remember(availableChatModels, lastSelectedModel) {
        buildModelSelectionOptions(
            models = availableChatModels,
            selectedPlatformUid = lastSelectedModel?.platformUid,
            selectedModel = lastSelectedModel?.model
        )
    }
    val canUseChat = currentModelOptions.isNotEmpty() && chatPlatformModels.isNotEmpty()
    val currentModelLabel = currentModelOptions.firstOrNull { it.selected }?.label
        ?: currentModelOptions.firstOrNull()?.label
        ?: stringResource(R.string.chat_models)

    LaunchedEffect(attachmentNotice) {
        attachmentNotice?.let { notice ->
            Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
            chatViewModel.consumeAttachmentNotice()
        }
    }

    val glassPolicy = remember(chatViewModel) { ChatGlassPolicy() }
    // Resolve before composing any child WebView, including one in an older turn. A false result
    // switches the sampling source to the ambient canvas; it does not disable the glass surfaces.
    val captureLiveGlass = glassPolicy.shouldCaptureLiveContent(groupedMessages.assistantMessages, indexStates)
    // While generating, the list changes on every frame and each glass surface re-renders the whole chat
    // behind it. The small round buttons then sample the ambient canvas; the composer bar stays live.
    ChatGlassScope(captureLiveContent = captureLiveGlass, liveCompactSurfaces = isIdle) {
        ChatContent(
            title = chatRoom.title,
            taskCards = { if (chatRoom.id > 0) ConversationTaskCards(chatRoom.id) },
            currentModelLabel = currentModelLabel,
            currentModelOptions = currentModelOptions,
            currentReasoningMode = currentReasoningMode,
            isMenuItemEnabled = chatRoom.id > 0,
            isContextCompacted = isContextCompacted,
            groupedMessages = groupedMessages,
            indexStates = indexStates,
            loadingStates = loadingStates,
            toolProgressStates = toolProgressStates,
            thinkingSlots = thinkingSlots,
            enabledPlatformLookup = enabledPlatformLookup,
            canUseChat = canUseChat,
            isIdle = isIdle,
            canSubmitOrEdit = canSubmitOrEdit,
            isAttachmentImportInProgress = pendingSelectedAttachmentBatches > 0,
            isLoaded = isLoaded,
            inputState = chatViewModel.question,
            selectedAttachments = selectedAttachments,
            selectedTextSkills = selectedTextSkills,
            availableTextSkills = availableTextSkills,
            sessionTextSkills = sessionTextSkills,
            stickerAssetResolver = stickerAssetViewModel,
            onBackAction = onBackAction,
            onChatTitleItemClick = chatViewModel::openChatTitleDialog,
            onContextRangeItemClick = chatViewModel::openContextRangeSheet,
            onExportChatItemClick = { exportChat(context, chatViewModel) },
            onEditQuestion = chatViewModel::openUserMessageEditDialog,
            onEditAssistant = chatViewModel::openAssistantMessageEditDialog,
            onCopyText = { copiedText ->
                scope.launch {
                    clipboardManager.setClipEntry(ClipEntry(ClipData.newPlainText(copiedText, copiedText)))
                }
            },
            onPlatformClick = chatViewModel::updateChatPlatformIndex,
            onSelectText = chatViewModel::openSelectTextSheet,
            onRetry = chatViewModel::retryChat,
            onShowPreviousRevision = chatViewModel::showPreviousAssistantRevision,
            onShowNextRevision = chatViewModel::showNextAssistantRevision,
            bindRichInteraction = bindRichInteraction,
            onRichInteractionEvent = { identity, event -> chatViewModel.dispatchRichInteraction(identity, event) },
            bindOpenUi = { turn, platform -> chatViewModel.bindOpenUiDocument(turn, platform) },
            onOpenUiAction = { event ->
                chatViewModel.dispatchOpenUiAction(event)?.let { accepted ->
                    when (accepted.action) {
                        "OpenUrl" -> runCatching { uriHandler.openUri(accepted.value) }
                            .onFailure { chatViewModel.reportOpenUiActionFailure() }
                        "CopyToClipboard" -> scope.launch {
                            try {
                                clipboardManager.setClipEntry(ClipEntry(ClipData.newPlainText(accepted.value, accepted.value)))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                chatViewModel.reportOpenUiActionFailure()
                            }
                        }
                    }
                }
            },
            onFilesSelected = chatViewModel::addSelectedFiles,
            onFileRemoved = chatViewModel::removeSelectedFile,
            onTextSkillsSelected = chatViewModel::selectTextSkills,
            onTextSkillRemoved = chatViewModel::removeOneShotTextSkill,
            onSessionTextSkillEnabled = chatViewModel::setSessionTextSkillEnabled,
            onSessionTextSkillRemoved = chatViewModel::removeSessionTextSkill,
            onStopButtonClick = chatViewModel::stopGeneration,
            onSendButtonClick = chatViewModel::askQuestion,
            onModelOptionSelected = { option ->
                chatViewModel.updateChatPlatformModelAndRemember(option.platformUid, option.model)
            },
            onReasoningModeSelected = chatViewModel::updateChatReasoningModeAndRemember,
            navigationIcon = navigationIcon,
            navigationIconContentDescription = navigationDescription
        )

        if (isChatTitleDialogOpen) {
            ChatTitleDialog(
                initialTitle = chatRoom.title,
                onDefaultTitleMode = chatViewModel::generateDefaultChatTitle,
                onConfirmRequest = { title -> chatViewModel.updateChatTitle(title) },
                onDismissRequest = chatViewModel::closeChatTitleDialog
            )
        }

        messageEditSession?.let { session ->
            when (session.role) {
                ChatViewModel.MessageEditRole.USER -> {
                    UserMessageEditDialog(
                        initialQuestion = session.message,
                        attachments = session.attachments,
                        isAttachmentImportInProgress = pendingMessageEditAttachmentBatches > 0,
                        onFilesSelected = chatViewModel::addMessageEditFiles,
                        onFileRemoved = chatViewModel::removeMessageEditFile,
                        onDismissRequest = chatViewModel::discardMessageEditDialog,
                        onConfirmRequest = { question ->
                            if (chatViewModel.saveUserMessageEdit(question, session.attachments)) {
                                chatViewModel.finishMessageEditDialog()
                            }
                        }
                    )
                }

                ChatViewModel.MessageEditRole.ASSISTANT -> {
                    AssistantMessageEditDialog(
                        initialMessage = session.message,
                        attachments = session.attachments,
                        isAttachmentImportInProgress = pendingMessageEditAttachmentBatches > 0,
                        onFilesSelected = chatViewModel::addMessageEditFiles,
                        onFileRemoved = chatViewModel::removeMessageEditFile,
                        onDismissRequest = chatViewModel::discardMessageEditDialog,
                        onConfirmRequest = { message, thoughts ->
                            if (chatViewModel.saveAssistantMessageEdit(message, thoughts, session.attachments)) {
                                chatViewModel.finishMessageEditDialog()
                            }
                        }
                    )
                }
            }
        }

        pendingToolApproval?.let { pending ->
            ToolApprovalDialog(
                preview = pending.request.preview,
                onApprove = { chatViewModel.approveToolApproval(pending.requestId) },
                onDeny = { chatViewModel.denyToolApproval(pending.requestId) },
                canApproveForSession = pending.canGrantForSession,
                onApproveForSession = { chatViewModel.approveToolApprovalForSession(pending.requestId) }
            )
        }

        pendingUserQuestion?.let { pending ->
            AskUserQuestionDialog(
                pending = pending,
                onSubmit = { answers -> chatViewModel.submitUserQuestion(pending.requestId, answers) },
                onCancel = { chatViewModel.cancelUserQuestion(pending.requestId) }
            )
        }

        contextRangeSheet?.let { sheetState ->
            ContextRangeSheet(
                state = sheetState,
                onSelectStart = chatViewModel::selectContextRangeStart,
                onDismissRequest = chatViewModel::closeContextRangeSheet
            )
        }

        if (isSelectTextSheetOpen) {
            val selectedText by chatViewModel.selectedText.collectAsStateWithLifecycle()
            val materialColors = settingsMaterialColors()
            ChatGlassSelectionSheet(onDismissRequest = chatViewModel::closeSelectTextSheet) {
                SelectionContainer(
                    modifier = Modifier
                        .padding(24.dp)
                        .heightIn(min = 200.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(selectedText)
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun ChatContent(
    title: String,
    taskCards: @Composable () -> Unit = {},
    currentModelLabel: String,
    currentModelOptions: List<ModelSelectionOption>,
    currentReasoningMode: ReasoningMode,
    isMenuItemEnabled: Boolean,
    isContextCompacted: Boolean,
    groupedMessages: ChatViewModel.GroupedMessages,
    indexStates: List<Int>,
    loadingStates: List<ChatViewModel.LoadingState>,
    toolProgressStates: Map<String, List<ChatViewModel.ToolProgressState>>,
    thinkingSlots: Set<String> = emptySet(),
    enabledPlatformLookup: Map<String, PlatformV2>,
    canUseChat: Boolean,
    isIdle: Boolean,
    canSubmitOrEdit: Boolean,
    isAttachmentImportInProgress: Boolean,
    isLoaded: Boolean,
    inputState: TextFieldState,
    selectedAttachments: List<ChatAttachmentDraft>,
    selectedTextSkills: List<cn.nabr.chatwithchat.data.textskill.SelectedTextSkill>,
    availableTextSkills: List<cn.nabr.chatwithchat.data.textskill.SelectedTextSkill>,
    sessionTextSkills: List<cn.nabr.chatwithchat.data.database.entity.SessionTextSkillBinding>,
    stickerAssetResolver: StickerAssetResolver,
    onBackAction: () -> Unit,
    onChatTitleItemClick: () -> Unit,
    onContextRangeItemClick: () -> Unit,
    onModelOptionSelected: (ModelSelectionOption) -> Unit,
    onReasoningModeSelected: (ReasoningMode) -> Unit,
    onExportChatItemClick: () -> Unit,
    onEditQuestion: (MessageV2) -> Unit,
    onEditAssistant: (Int, Int) -> Unit,
    onCopyText: (String) -> Unit,
    onPlatformClick: (Int, Int) -> Unit,
    onSelectText: (String) -> Unit,
    onRetry: (Int, Int) -> Unit,
    onShowPreviousRevision: (Int, Int) -> Unit,
    onShowNextRevision: (Int, Int) -> Unit,
    bindRichInteraction: (Int, Int) -> RichInteractionHostBinding?,
    onRichInteractionEvent: (RichInteractionIdentity, RichInteractionEvent) -> Unit,
    bindOpenUi: (Int, Int) -> OpenUiHostBinding?,
    onOpenUiAction: (OpenUiHostAction) -> Unit,
    onFilesSelected: (List<String>, Int) -> Unit,
    onFileRemoved: (String) -> Unit,
    onTextSkillsSelected: (List<cn.nabr.chatwithchat.data.textskill.SelectedTextSkill>, cn.nabr.chatwithchat.data.textskill.TextSkillSelectionScope) -> Unit,
    onTextSkillRemoved: (cn.nabr.chatwithchat.data.textskill.SelectedTextSkill) -> Unit,
    onSessionTextSkillEnabled: (cn.nabr.chatwithchat.data.database.entity.SessionTextSkillBinding, Boolean) -> Unit,
    onSessionTextSkillRemoved: (cn.nabr.chatwithchat.data.database.entity.SessionTextSkillBinding) -> Unit,
    onStopButtonClick: () -> Unit,
    onSendButtonClick: () -> Unit,
    navigationIcon: ImageVector,
    navigationIconContentDescription: String
) {
    val containerSize = LocalWindowInfo.current.containerSize
    val screenWidthDp = with(LocalDensity.current) { containerSize.width.toDp() }
    val screenHeightDp = with(LocalDensity.current) { containerSize.height.toDp() }
    val focusManager = LocalFocusManager.current
    val systemChatMargin = 32.dp
    val maximumUserChatBubbleWidth = ((screenWidthDp - systemChatMargin) * 0.78F).coerceAtMost(560.dp)
    val maximumOpponentChatBubbleWidth = screenWidthDp - systemChatMargin
    val listState = rememberLazyListState()
    val glassContext = LocalChatGlass.current
    val composerBackdrop = glassContext?.backdrop
    val capturedContentBackdrop = glassContext?.captureBackdrop
    val composerDensity = LocalDensity.current
    var composerHeight by remember { mutableStateOf(68.dp) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val lastMessageIndex = groupedMessages.userMessages.lastIndex
    val bottomItemIndex = groupedMessages.userMessages.size
    var isRoundNavigatorOpen by remember { mutableStateOf(false) }
    val roundCount = groupedMessages.userMessages.size
    // Built only while the navigator is open: rebuilding it for the whole chat on every token was wasted
    // work, since the top bar needs only the count. The last list is kept for the exit animation.
    val roundItemsCache = remember { arrayOfNulls<List<RoundNavigationItem>>(1) }
    val roundNavigationItems = if (isRoundNavigatorOpen) {
        remember(groupedMessages, loadingStates, enabledPlatformLookup, indexStates) {
            buildRoundNavigationItems(
                groupedMessages = groupedMessages,
                loadingStates = loadingStates,
                enabledPlatformLookup = enabledPlatformLookup,
                selectedPlatformIndices = indexStates
            )
        }.also { roundItemsCache[0] = it }
    } else {
        roundItemsCache[0].orEmpty()
    }
    // List item index equals turn index: turns come first in the LazyColumn, one item each.
    val currentTurnIndex by remember(roundCount, listState) {
        derivedStateOf {
            if (roundCount == 0) {
                null
            } else {
                val layoutInfo = listState.layoutInfo
                val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                val centeredVisibleTurnIndex = layoutInfo.visibleItemsInfo
                    .asSequence()
                    .filter { itemInfo -> itemInfo.index in 0 until roundCount }
                    .minByOrNull { itemInfo ->
                        abs((itemInfo.offset + itemInfo.size / 2) - viewportCenter)
                    }
                    ?.index
                centeredVisibleTurnIndex
                    ?: listState.firstVisibleItemIndex.coerceIn(0, roundCount - 1)
            }
        }
    }
    val roundNavigatorMaxHeight = (screenHeightDp * 0.62f).coerceAtMost(520.dp)
    val activeMetadataPlatformIndex = if (lastMessageIndex >= 0) {
        indexStates.getOrElse(lastMessageIndex) { 0 }
    } else {
        0
    }
    val activeMetadataAssistant = groupedMessages.assistantMessages
        .getOrNull(lastMessageIndex)
        ?.getOrNull(activeMetadataPlatformIndex)
    val activeTokenUsage = activeMetadataAssistant?.effectiveTokenUsage()
    val activeSourceMetadata = activeMetadataAssistant?.sourceMetadata.orEmpty()
    // Build the session usage index once per message snapshot. Message rows must not each
    // flatten and scan the complete conversation while the active response is streaming.
    // Reuses the previous lists for keys whose usage did not change, so older turns keep the same
    // parameter instances and skip recomposition while the active answer streams.
    val tokenUsageIndexCache = remember { arrayOfNulls<Map<SessionTokenUsageKey, List<TokenUsageRecord>>>(1) }
    val sessionTokenUsageIndex = remember(groupedMessages.assistantMessages) {
        buildSessionTokenUsageIndex(groupedMessages.assistantMessages, previous = tokenUsageIndexCache[0])
            .also { tokenUsageIndexCache[0] = it }
    }
    val activeSessionTokenUsages = sessionTokenUsagesFor(
        index = sessionTokenUsageIndex,
        platformUid = activeMetadataAssistant?.platformType.orEmpty(),
        model = activeTokenUsage?.model.orEmpty()
    )
    val showStreamingMetadataFooter =
        !isIdle && (activeTokenUsage != null || activeSourceMetadata.isNotEmpty())
    val scope = rememberCoroutineScope()
    val programmaticScrollMutex = remember { Mutex() }
    val currentBottomItemIndex by rememberUpdatedState(bottomItemIndex)
    val turnKeyRegistry = remember { ChatTurnKeyRegistry() }
    val turnKeys = remember(groupedMessages.userMessages) {
        turnKeyRegistry.update(
            groupedMessages.userMessages.map { message ->
                ChatTurnIdentity(persistedMessageId = message.id)
            }
        )
    }
    var scrollIntent by rememberSaveable(stateSaver = chatScrollIntentSaver) {
        mutableStateOf<ChatScrollIntent>(ChatScrollIntent.FollowingLatest)
    }
    var programmaticScrollInProgress by remember { mutableStateOf(false) }
    var isStreamingFollowActive by remember { mutableStateOf(false) }
    var previousBottomItemIndex by remember { mutableStateOf(bottomItemIndex) }
    var hasHandledInitialLoad by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = isRoundNavigatorOpen) {
        isRoundNavigatorOpen = false
    }
    val showScrollToBottomButton by remember {
        derivedStateOf {
            listState.canScrollForward &&
                scrollIntent is ChatScrollIntent.ReadingHistory &&
                !programmaticScrollInProgress
        }
    }

    suspend fun runProgrammaticScroll(block: suspend () -> Unit) {
        programmaticScrollMutex.lock()
        programmaticScrollInProgress = true
        try {
            block()
        } finally {
            programmaticScrollInProgress = false
            programmaticScrollMutex.unlock()
        }
    }

    suspend fun scrollToLatestMessage(animated: Boolean) {
        runProgrammaticScroll {
            if (scrollIntent != ChatScrollIntent.FollowingLatest) return@runProgrammaticScroll
            if (animated) {
                listState.animateScrollToItem(currentBottomItemIndex)
            } else {
                listState.scrollToItem(currentBottomItemIndex)
            }
        }
    }

    fun requestScrollToLatestMessage() {
        if (
            scrollIntent != ChatScrollIntent.FollowingLatest ||
            programmaticScrollInProgress ||
            listState.isScrollInProgress
        ) {
            return
        }
        listState.requestScrollToItem(currentBottomItemIndex)
    }

    // The collectors below start once, so they must read the latest value, not the first.
    val currentIsIdle by rememberUpdatedState(isIdle)

    // Remembered so the active turn gets the same callback instance on every token. While streaming,
    // the per-frame follow below already tracks the bottom; a jump here would fight it.
    val followStreamingContent: () -> Unit = remember { { if (currentIsIdle) requestScrollToLatestMessage() } }

    fun requestFollowLatest() {
        scrollIntent = reduceChatScrollIntent(scrollIntent, ChatScrollEvent.FollowLatestRequested)
    }
    LaunchedEffect(listState) {
        snapshotFlow {
            val firstVisibleTurn = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { item -> item.key != CHAT_BOTTOM_KEY }
            ChatScrollViewport(
                isScrollInProgress = listState.isScrollInProgress,
                canScrollForward = listState.canScrollForward,
                anchor = (firstVisibleTurn?.key as? String)?.let { turnKey ->
                    ChatScrollAnchor(
                        turnKey = turnKey,
                        offset = listState.firstVisibleItemScrollOffset
                    )
                }
            )
        }.collect { viewport ->
            if (!programmaticScrollInProgress && viewport.isScrollInProgress) {
                scrollIntent = reduceChatScrollIntent(
                    current = scrollIntent,
                    event = ChatScrollEvent.UserScrolled(
                        canScrollForward = viewport.canScrollForward,
                        anchor = viewport.anchor
                    )
                )
            } else if (
                currentIsIdle &&
                !isStreamingFollowActive &&
                scrollIntent.shouldRestoreFollowingViewport(
                    isScrollInProgress = viewport.isScrollInProgress,
                    canScrollForward = viewport.canScrollForward,
                    isProgrammaticScrollInProgress = programmaticScrollInProgress
                )
            ) {
                requestScrollToLatestMessage()
            }
        }
    }

    LaunchedEffect(isLoaded) {
        if (isLoaded && !hasHandledInitialLoad && scrollIntent == ChatScrollIntent.FollowingLatest) {
            hasHandledInitialLoad = true
            scrollToLatestMessage(animated = false)
        }
    }

    LaunchedEffect(bottomItemIndex) {
        val previousIndex = previousBottomItemIndex
        previousBottomItemIndex = bottomItemIndex
        if (bottomItemIndex > previousIndex && scrollIntent == ChatScrollIntent.FollowingLatest) {
            scrollToLatestMessage(animated = false)
        }
    }

    // Follows the bottom once per display frame while streaming. Jumping to the bottom item on each
    // publish moved the list a whole line at a time, 20 times a second, under text that fades in
    // smoothly, and missed height changes that come from no publish (blocks expanding, formulas
    // resizing) until the next one. `dispatchRawDelta` does not set `isScrollInProgress`, so the
    // viewport collector above never mistakes this for the user scrolling.
    //
    // A critically damped spring rather than a plain exponential approach: text still grows a whole
    // line at a time when it wraps, and an exponential approach starts each line at full speed. The
    // spring keeps the velocity continuous, so a steady run of lines becomes a steady scroll.
    //
    // It keeps running briefly after the stream ends, while the pacer drains the last characters, and
    // the idle "restore to bottom" jump in the collector above stays off until it stops.
    LaunchedEffect(listState) {
        while (true) {
            snapshotFlow { currentIsIdle }.first { idle -> !idle }
            isStreamingFollowActive = true
            try {
                var velocity = 0f // px per ms, positive towards the bottom
                var settledMillis = 0f
                var previousFrameNanos = withFrameNanos { it }
                while (!currentIsIdle || settledMillis < STREAMING_FOLLOW_SETTLE_MILLIS) {
                    val frameNanos = withFrameNanos { it }
                    val frameMillis = ((frameNanos - previousFrameNanos) / 1_000_000f).coerceIn(1f, 100f)
                    previousFrameNanos = frameNanos
                    settledMillis += frameMillis
                    if (
                        !scrollIntent.shouldFollowStreaming(isStreaming = true) ||
                        programmaticScrollInProgress ||
                        listState.isScrollInProgress
                    ) {
                        velocity = 0f
                        continue
                    }
                    val layoutInfo = listState.layoutInfo
                    val lastIndex = layoutInfo.totalItemsCount - 1
                    val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull() ?: continue
                    if (lastVisible.index != lastIndex) {
                        // The bottom is more than a screen away (a new turn, or a large block at once).
                        listState.requestScrollToItem(lastIndex)
                        velocity = 0f
                        settledMillis = 0f
                        continue
                    }
                    val contentEnd = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
                    val gap = (lastVisible.offset + lastVisible.size - contentEnd).toFloat()
                    if (gap <= 0.5f) {
                        velocity = 0f
                        if (gap > 0f) listState.dispatchRawDelta(gap)
                        continue
                    }
                    settledMillis = 0f
                    // Closed-form critically damped step, stable for any frame length.
                    val omega = 1f / STREAMING_FOLLOW_TIME_CONSTANT_MILLIS
                    val gapRate = -velocity
                    val decay = exp(-omega * frameMillis)
                    val nextGap = (gap + (gapRate + omega * gap) * frameMillis) * decay
                    val nextGapRate = (gapRate - omega * (gapRate + omega * gap) * frameMillis) * decay
                    velocity = (-nextGapRate).coerceAtLeast(0f)
                    listState.dispatchRawDelta((gap - nextGap).coerceIn(0f, gap))
                }
            } finally {
                isStreamingFollowActive = false
            }
        }
    }

    LaunchedEffect(isIdle) {
        if (isIdle) {
            scrollIntent = reduceChatScrollIntent(scrollIntent, ChatScrollEvent.StreamCompleted)
        }
    }

    LaunchedEffect(turnKeys) {
        val readingIntent = scrollIntent as? ChatScrollIntent.ReadingHistory ?: return@LaunchedEffect
        val anchorIndex = turnKeys.indexOf(readingIntent.anchor.turnKey).takeIf { it >= 0 }
            ?: return@LaunchedEffect
        val visibleTurnKey = listState.layoutInfo.visibleItemsInfo
            .firstOrNull { item -> item.key != CHAT_BOTTOM_KEY }
            ?.key as? String
        if (
            visibleTurnKey == readingIntent.anchor.turnKey &&
            listState.firstVisibleItemScrollOffset == readingIntent.anchor.offset
        ) {
            return@LaunchedEffect
        }

        runProgrammaticScroll {
            if (scrollIntent != readingIntent) return@runProgrammaticScroll
            listState.scrollToItem(anchorIndex, readingIntent.anchor.offset)
        }
    }

    // 抽屉搜索框弹出的键盘属于抽屉，聊天页不该因此跳到最新消息（抽屉关掉后阅读位置就丢了）。
    // Read in a snapshotFlow rather than during composition: reading the inset here recomposed the whole
    // chat on every frame of the keyboard animation.
    val drawerImeSuppressed by rememberUpdatedState(LocalChatDrawerImeSuppressed.current)
    val imeInsets = WindowInsets.ime
    val imeDensity = LocalDensity.current
    LaunchedEffect(imeInsets, imeDensity) {
        snapshotFlow { !drawerImeSuppressed && imeInsets.getBottom(imeDensity) > 0 }
            .distinctUntilChanged()
            .collect { imeVisible ->
                if (imeVisible) {
                    requestFollowLatest()
                    scrollToLatestMessage(animated = false)
                }
            }
    }

    Scaffold(
        modifier = Modifier
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) { focusManager.clearFocus() }
            .settingsCanvasBackground(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            ChatTopBar(
                title = title,
                currentModelLabel = currentModelLabel,
                currentModelOptions = currentModelOptions,
                currentReasoningMode = currentReasoningMode,
                roundCount = roundCount,
                isRoundNavigatorOpen = isRoundNavigatorOpen,
                isMenuItemEnabled = isMenuItemEnabled,
                isContextCompacted = isContextCompacted,
                onBackAction = onBackAction,
                navigationIcon = navigationIcon,
                navigationIconContentDescription = navigationIconContentDescription,
                scrollBehavior = scrollBehavior,
                onRoundCountClick = { isRoundNavigatorOpen = !isRoundNavigatorOpen },
                onChatTitleItemClick = onChatTitleItemClick,
                onContextRangeItemClick = onContextRangeItemClick,
                onModelOptionSelected = onModelOptionSelected,
                onReasoningModeSelected = onReasoningModeSelected,
                onExportChatItemClick = onExportChatItemClick
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (capturedContentBackdrop != null) Modifier.layerBackdrop(capturedContentBackdrop) else Modifier)
                        .settingsCanvasBackground(),
                    state = listState,
                    contentPadding = PaddingValues(
                        top = innerPadding.calculateTopPadding() + 8.dp,
                        bottom = composerHeight + 12.dp
                    )
                ) {
                    // One call site for every turn. The last turn used to be a separate `item {}`, so when
                    // a new turn arrived the previous one moved to a different composable group and lost
                    // its remembered state (expanded blocks, highlighting, parsed Markdown).
                    items(
                        count = groupedMessages.userMessages.size,
                        key = { index -> turnKeys[index] },
                        contentType = { "turn" }
                    ) { index ->
                        val isLastTurn = index == lastMessageIndex
                        ChatMessagePair(
                            messageIndex = index,
                            message = groupedMessages.userMessages[index],
                            assistantMessages = groupedMessages.assistantMessages.getOrNull(index) ?: emptyList(),
                            sessionTokenUsages = sessionTokenUsagesFor(
                                index = sessionTokenUsageIndex,
                                assistantMessages = groupedMessages.assistantMessages.getOrNull(index) ?: emptyList(),
                                platformIndex = indexStates.getOrElse(index) { 0 }
                            ),
                            platformIndexState = indexStates.getOrElse(index) { 0 },
                            loadingStates = loadingStates,
                            toolProgressStates = toolProgressStates,
                            thinkingSlots = thinkingSlots,
                            enabledPlatformLookup = enabledPlatformLookup,
                            canUseChat = canUseChat,
                            isIdle = isIdle,
                            canSubmitOrEdit = canSubmitOrEdit,
                            isActiveMessage = isLastTurn,
                            showMetadata = !isLastTurn || !showStreamingMetadataFooter,
                            maximumUserChatBubbleWidth = maximumUserChatBubbleWidth,
                            maximumOpponentChatBubbleWidth = maximumOpponentChatBubbleWidth,
                            onEditQuestion = onEditQuestion,
                            onEditAssistant = onEditAssistant,
                            onCopyText = onCopyText,
                            onPlatformClick = onPlatformClick,
                            onSelectText = onSelectText,
                            onRetry = onRetry,
                            onShowPreviousRevision = onShowPreviousRevision,
                            onShowNextRevision = onShowNextRevision,
                            bindRichInteraction = bindRichInteraction,
                            onRichInteractionEvent = onRichInteractionEvent,
                            bindOpenUi = bindOpenUi,
                            onOpenUiAction = onOpenUiAction,
                            stickerAssetResolver = stickerAssetResolver,
                            onStreamingContentDisplayed = if (isLastTurn) followStreamingContent else NoStreamingCallback
                        )
                    }

                    item(key = CHAT_BOTTOM_KEY) {
                        Column {
                            taskCards()
                            Spacer(modifier = Modifier.height(1.dp))
                        }
                    }
                }

                if (showScrollToBottomButton) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = composerHeight + 16.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        ScrollToBottomButton {
                            requestFollowLatest()
                            scope.launch {
                                scrollToLatestMessage(animated = true)
                            }
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    modifier = Modifier.padding(top = innerPadding.calculateTopPadding()),
                    visible = isRoundNavigatorOpen,
                    enter = fadeIn(animationSpec = tween(140)) + scaleIn(
                        animationSpec = tween(180),
                        initialScale = 0.96f,
                        transformOrigin = TransformOrigin(1f, 0f)
                    ),
                    exit = fadeOut(animationSpec = tween(110)) + scaleOut(
                        animationSpec = tween(130),
                        targetScale = 0.96f,
                        transformOrigin = TransformOrigin(1f, 0f)
                    )
                ) {
                    RoundNavigatorOverlay(
                        items = roundNavigationItems,
                        currentTurnIndex = currentTurnIndex,
                        maxHeight = roundNavigatorMaxHeight,
                        onDismiss = { isRoundNavigatorOpen = false },
                        onTurnClick = { turnIndex ->
                            isRoundNavigatorOpen = false
                            val turnKey = turnKeys.getOrNull(turnIndex)
                            if (turnKey != null) {
                                scrollIntent = ChatScrollIntent.ReadingHistory(
                                    ChatScrollAnchor(turnKey = turnKey, offset = 0)
                                )
                            }
                            scope.launch {
                                runProgrammaticScroll {
                                    listState.animateScrollToItem(turnIndex)
                                }
                            }
                        }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { composerHeight = with(composerDensity) { it.height.toDp() } }
            ) {
                if (showStreamingMetadataFooter) {
                    StreamingAssistantMetadataFooter(
                        tokenUsage = activeTokenUsage,
                        sessionUsages = activeSessionTokenUsages,
                        sourceMetadata = activeSourceMetadata
                    )
                }

                if (sessionTextSkills.isNotEmpty()) {
                    SessionTextSkillRow(
                        bindings = sessionTextSkills,
                        onEnabledChanged = onSessionTextSkillEnabled,
                        onRemove = onSessionTextSkillRemoved
                    )
                }
                ChatComposer(
                    backdrop = composerBackdrop,
                    inputState = inputState,
                    chatEnabled = canUseChat,
                    sendButtonEnabled = canSubmitOrEdit,
                    isGenerating = !isIdle,
                    onStopButtonClick = onStopButtonClick,
                    isAttachmentImportInProgress = isAttachmentImportInProgress,
                    selectedAttachments = selectedAttachments,
                    selectedTextSkills = selectedTextSkills,
                    availableTextSkills = availableTextSkills,
                    onFilesSelected = onFilesSelected,
                    onFileRemoved = onFileRemoved,
                    onTextSkillsSelected = onTextSkillsSelected,
                    onTextSkillRemoved = onTextSkillRemoved
                ) {
                    requestFollowLatest()
                    onSendButtonClick()
                    focusManager.clearFocus()
                }
            }
        }
    }
}

@Composable
private fun SessionTextSkillRow(
    bindings: List<cn.nabr.chatwithchat.data.database.entity.SessionTextSkillBinding>,
    onEnabledChanged: (cn.nabr.chatwithchat.data.database.entity.SessionTextSkillBinding, Boolean) -> Unit,
    onRemove: (cn.nabr.chatwithchat.data.database.entity.SessionTextSkillBinding) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)
    ) {
        bindings.forEach { binding ->
            androidx.compose.material3.FilterChip(
                selected = binding.isEnabled,
                onClick = { onEnabledChanged(binding, !binding.isEnabled) },
                label = { Text(binding.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = {
                    IconButton(onClick = { onRemove(binding) }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.remove), modifier = Modifier.size(16.dp))
                    }
                }
            )
        }
    }
}

@Composable
private fun ChatMessagePair(
    messageIndex: Int,
    message: MessageV2,
    assistantMessages: List<MessageV2>,
    sessionTokenUsages: List<TokenUsageRecord>,
    platformIndexState: Int,
    loadingStates: List<ChatViewModel.LoadingState>,
    toolProgressStates: Map<String, List<ChatViewModel.ToolProgressState>>,
    thinkingSlots: Set<String>,
    enabledPlatformLookup: Map<String, PlatformV2>,
    canUseChat: Boolean,
    isIdle: Boolean,
    canSubmitOrEdit: Boolean,
    isActiveMessage: Boolean,
    maximumUserChatBubbleWidth: Dp,
    maximumOpponentChatBubbleWidth: Dp,
    onEditQuestion: (MessageV2) -> Unit,
    onEditAssistant: (Int, Int) -> Unit,
    onCopyText: (String) -> Unit,
    onPlatformClick: (Int, Int) -> Unit,
    onSelectText: (String) -> Unit,
    onRetry: (Int, Int) -> Unit,
    onShowPreviousRevision: (Int, Int) -> Unit,
    onShowNextRevision: (Int, Int) -> Unit,
    stickerAssetResolver: StickerAssetResolver,
    onStreamingContentDisplayed: () -> Unit = {},
    bindRichInteraction: (Int, Int) -> RichInteractionHostBinding? = { _, _ -> null },
    onRichInteractionEvent: (RichInteractionIdentity, RichInteractionEvent) -> Unit = { _, _ -> },
    bindOpenUi: (Int, Int) -> OpenUiHostBinding? = { _, _ -> null },
    onOpenUiAction: (OpenUiHostAction) -> Unit = {},
    showMetadata: Boolean = true
) {
    val selectedAssistantMessage = assistantMessages.getOrNull(platformIndexState)
    val selectedAssistantRevisionIndex = selectedAssistantMessage?.activeRevisionIndex ?: ACTIVE_REVISION_LATEST
    // Keyed on the raw text so recompositions that do not change it (tool progress, loading flags)
    // skip the cleanup. While streaming the raw text changes on every publish, so the cleanup itself
    // has a fast path for text that needs no rewriting.
    val rawAssistantContent = selectedAssistantMessage?.effectiveContent().orEmpty()
    val rawAssistantThoughts = selectedAssistantMessage?.effectiveThoughts().orEmpty()
    val assistantContent = remember(rawAssistantContent) { rawAssistantContent.stripInternalStickerMarkers() }
    val assistantThoughts = remember(rawAssistantThoughts) { rawAssistantThoughts.stripInternalStickerMarkers() }
    val assistantStickerRefs = selectedAssistantMessage?.effectiveStickerRefs().orEmpty()
    val selectedTokenUsage = selectedAssistantMessage?.effectiveTokenUsage()
    // Gated on `canSubmitOrEdit` for the same reason editing is: switching revisions rewrites the
    // message list and persists a snapshot, and both are unsafe while a turn is streaming into that
    // same list or a completed turn is being saved. Nothing stops the user scrolling up to an older
    // turn mid-stream, so without this the arrows were reachable exactly when they must not be.
    val canShowPreviousRevision = canSubmitOrEdit &&
        (
            selectedAssistantMessage?.let { assistantMessage ->
                assistantMessage.revisions.isNotEmpty() &&
                    assistantMessage.activeRevisionIndex < assistantMessage.revisions.lastIndex
            } ?: false
            )
    val canShowNextRevision = canSubmitOrEdit &&
        (
            selectedAssistantMessage?.let { assistantMessage ->
                assistantMessage.revisions.isNotEmpty() &&
                    assistantMessage.activeRevisionIndex != ACTIVE_REVISION_LATEST
            } ?: false
            )
    val selectedPlatformUid = selectedAssistantMessage?.platformType.orEmpty()
    // One instance per identity. The bubble passes this down as `Any`, which strong skipping compares by
    // reference: a fresh string on every publish kept every committed Markdown block of the active turn,
    // including long-finished thinking paragraphs, recomposing 20 times a second.
    val bubbleContentIdentity = remember(messageIndex, selectedPlatformUid, selectedAssistantRevisionIndex) {
        "$messageIndex:$selectedPlatformUid:$selectedAssistantRevisionIndex"
    }
    val selectedToolProgressStates = toolProgressStates[ChatViewModel.toolProgressKey(messageIndex, platformIndexState)].orEmpty()
    val isSelectedPlatformThinking = ChatViewModel.toolProgressKey(messageIndex, platformIndexState) in thinkingSlots
    val isCurrentPlatformLoading =
        loadingStates.getOrElse(platformIndexState) { ChatViewModel.LoadingState.Idle } == ChatViewModel.LoadingState.Loading
    val isInterruptedInitialRequest = shouldShowInterruptedInitialRequest(
        initialRequestId = message.linkedMessageId,
        assistantContent = assistantContent,
        assistantThoughts = assistantThoughts,
        hasAttachments = selectedAssistantMessage?.attachments?.isNotEmpty() == true,
        hasStickerRefs = assistantStickerRefs.isNotEmpty(),
        isLoading = isCurrentPlatformLoading
    )
    val displayedAssistantContent = if (isInterruptedInitialRequest) {
        stringResource(R.string.initial_request_interrupted)
    } else {
        assistantContent
    }
    var isDropDownMenuExpanded by remember { mutableStateOf(false) }

    // A layer per turn: the per-frame follow scroll then moves recorded turns instead of walking their
    // whole node tree to redraw it.
    Column(modifier = Modifier.fillMaxWidth().graphicsLayer()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            horizontalAlignment = Alignment.End
        ) {
            Box {
                UserChatBubble(
                    modifier = Modifier.widthIn(max = maximumUserChatBubbleWidth),
                    text = message.content,
                    files = message.attachments.map { it.filePathForDisplay },
                    onLongPress = { isDropDownMenuExpanded = true }
                )
                ChatBubbleDropdownMenu(
                    isChatBubbleDropdownMenuExpanded = isDropDownMenuExpanded,
                    canEdit = canUseChat && canSubmitOrEdit,
                    onDismissRequest = { isDropDownMenuExpanded = false },
                    onEditItemClick = { onEditQuestion(message) },
                    onCopyItemClick = { onCopyText(message.content) }
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = if (assistantMessages.size > 1) 8.dp else 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (assistantMessages.size > 1) {
                    Row(
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        assistantMessages.forEachIndexed { platformIndex, assistantMessage ->
                            val platformUid = assistantMessage.platformType.orEmpty()
                            val platformLoadingState = loadingStates.getOrElse(platformIndex) { ChatViewModel.LoadingState.Idle }
                            PlatformButton(
                                isLoading = isActiveMessage && platformLoadingState == ChatViewModel.LoadingState.Loading,
                                name = assistantCandidateLabel(
                                    assistantMessage = assistantMessage,
                                    platform = enabledPlatformLookup[platformUid],
                                    unknownPlatformName = stringResource(R.string.unknown)
                                ),
                                selected = platformIndexState == platformIndex,
                                onPlatformClick = { onPlatformClick(messageIndex, platformIndex) }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                    }
                }
            }
            if (selectedToolProgressStates.isNotEmpty()) {
                ToolActivityBlock(
                    progressStates = selectedToolProgressStates,
                    modifier = Modifier.padding(bottom = 4.dp),
                    onRetryAfterPermission = { onRetry(messageIndex, platformIndexState) }
                )
            }
            OpponentChatBubble(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = maximumOpponentChatBubbleWidth),
                canEdit = canUseChat && canSubmitOrEdit && !isInterruptedInitialRequest,
                canRetry = canUseChat && isActiveMessage && !isCurrentPlatformLoading,
                isLoading = isActiveMessage && isCurrentPlatformLoading,
                isThinking = isActiveMessage && isCurrentPlatformLoading && isSelectedPlatformThinking,
                showPendingIndicator = selectedToolProgressStates.none { state ->
                    state.status == ChatViewModel.ToolProgressStatus.Running
                },
                isError = isInterruptedInitialRequest,
                text = displayedAssistantContent,
                thoughts = assistantThoughts,
                attachments = selectedAssistantMessage?.attachments.orEmpty().map { it.filePathForDisplay },
                stickerRefs = assistantStickerRefs,
                stickerAssetResolver = stickerAssetResolver,
                sourceMetadata = if (showMetadata) {
                    selectedAssistantMessage?.sourceMetadata.orEmpty()
                } else {
                    emptyList()
                },
                contentIdentity = bubbleContentIdentity,
                renderRichContent = !isInterruptedInitialRequest && displayedAssistantContent.contains("<ui-"),
                interactionBinding = if (!isInterruptedInitialRequest && displayedAssistantContent.contains("<ui-")) {
                    bindRichInteraction(messageIndex, platformIndexState)
                } else {
                    null
                },
                onInteractionEvent = onRichInteractionEvent,
                openUiBinding = if (!isInterruptedInitialRequest && OpenUiEnvelope.containsOpenUi(displayedAssistantContent)) {
                    bindOpenUi(messageIndex, platformIndexState)
                } else {
                    null
                },
                onOpenUiAction = onOpenUiAction,
                onVisibleContentChanged = onStreamingContentDisplayed,
                revisionIndexLabel = selectedAssistantMessage?.takeUnless { isInterruptedInitialRequest }?.let { assistantMessage ->
                    val totalRevisions = assistantMessage.revisions.size + 1
                    if (assistantMessage.activeRevisionIndex == ACTIVE_REVISION_LATEST) {
                        stringResource(
                            R.string.revision_counter,
                            totalRevisions,
                            totalRevisions
                        )
                    } else {
                        stringResource(
                            R.string.revision_counter,
                            assistantMessage.revisions.size - assistantMessage.activeRevisionIndex,
                            totalRevisions
                        )
                    }
                },
                canShowPreviousRevision = canShowPreviousRevision,
                canShowNextRevision = canShowNextRevision,
                // 只有当前消息整轮结束（含持久化窗口）后才显示操作/版本，历史消息不受新一轮影响。
                canShowActions = canSubmitOrEdit || !isActiveMessage,
                onCopyClick = {
                    onCopyText(
                        if (isInterruptedInitialRequest) displayedAssistantContent else AssistantContentProjection.toMarkdown(assistantContent)
                    )
                },
                onSelectClick = {
                    onSelectText(
                        if (isInterruptedInitialRequest) displayedAssistantContent else AssistantContentProjection.toMarkdown(assistantContent)
                    )
                },
                onRetryClick = { onRetry(messageIndex, platformIndexState) },
                onEditClick = { onEditAssistant(messageIndex, platformIndexState) },
                onShowPreviousRevision = { onShowPreviousRevision(messageIndex, platformIndexState) },
                onShowNextRevision = { onShowNextRevision(messageIndex, platformIndexState) }
            )
            if (showMetadata) {
                TokenUsageRow(
                    usage = selectedTokenUsage,
                    sessionUsages = sessionTokenUsages,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .widthIn(max = maximumOpponentChatBubbleWidth)
                )
            }
        }
    }
}

internal data class SessionTokenUsageKey(
    val platformUid: String,
    val model: String
)

private val NoStreamingCallback: () -> Unit = {}

internal fun buildSessionTokenUsageIndex(
    allAssistantMessages: List<List<MessageV2>>,
    previous: Map<SessionTokenUsageKey, List<TokenUsageRecord>>? = null
): Map<SessionTokenUsageKey, List<TokenUsageRecord>> {
    val grouped = linkedMapOf<SessionTokenUsageKey, MutableList<TokenUsageRecord>>()
    allAssistantMessages.asSequence()
        .flatten()
        .mapNotNull { assistantMessage -> assistantMessage.effectiveTokenUsage() }
        .filter { usage -> usage.platformUid.isNotBlank() && usage.model.isNotBlank() }
        .forEach { usage ->
            grouped.getOrPut(SessionTokenUsageKey(usage.platformUid, usage.model)) { mutableListOf() }
                .add(usage)
        }
    return grouped.mapValues { (key, usages) ->
        previous?.get(key)?.takeIf { it == usages } ?: usages.toList()
    }
}

internal fun sessionTokenUsagesFor(
    index: Map<SessionTokenUsageKey, List<TokenUsageRecord>>,
    platformUid: String,
    model: String
): List<TokenUsageRecord> = if (platformUid.isBlank() || model.isBlank()) {
    emptyList()
} else {
    index[SessionTokenUsageKey(platformUid, model)].orEmpty()
}

internal fun sessionTokenUsagesFor(
    index: Map<SessionTokenUsageKey, List<TokenUsageRecord>>,
    assistantMessages: List<MessageV2>,
    platformIndex: Int
): List<TokenUsageRecord> {
    val assistantMessage = assistantMessages.getOrNull(platformIndex) ?: return emptyList()
    val usage = assistantMessage.effectiveTokenUsage() ?: return emptyList()
    return sessionTokenUsagesFor(index, usage.platformUid, usage.model)
}

@Composable
private fun StreamingAssistantMetadataFooter(
    tokenUsage: TokenUsageRecord?,
    sessionUsages: List<TokenUsageRecord>,
    sourceMetadata: List<MessageSourceMetadata>
) {
    if (tokenUsage == null && sourceMetadata.isEmpty()) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 16.dp, top = 2.dp, bottom = 4.dp)
    ) {
        SourceMetadataBlock(
            sources = sourceMetadata,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        TokenUsageRow(
            usage = tokenUsage,
            sessionUsages = sessionUsages,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private fun assistantCandidateLabel(
    assistantMessage: MessageV2,
    platform: PlatformV2?,
    unknownPlatformName: String
): String {
    val platformName = platform?.name ?: assistantMessage.platformType.orEmpty().ifBlank { unknownPlatformName }
    val modelName = assistantMessage.effectiveTokenUsage()?.model.orEmpty()

    return if (modelName.isBlank()) platformName else "$platformName / $modelName"
}

private const val CHAT_BOTTOM_KEY = "chat-bottom"

private data class ChatScrollViewport(
    val isScrollInProgress: Boolean,
    val canScrollForward: Boolean,
    val anchor: ChatScrollAnchor?
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ChatTopBar(
    title: String,
    currentModelLabel: String,
    currentModelOptions: List<ModelSelectionOption>,
    currentReasoningMode: ReasoningMode,
    roundCount: Int,
    isRoundNavigatorOpen: Boolean,
    isMenuItemEnabled: Boolean,
    isContextCompacted: Boolean,
    onBackAction: () -> Unit,
    navigationIcon: ImageVector,
    navigationIconContentDescription: String,
    scrollBehavior: TopAppBarScrollBehavior,
    onRoundCountClick: () -> Unit,
    onChatTitleItemClick: () -> Unit,
    onContextRangeItemClick: () -> Unit,
    onModelOptionSelected: (ModelSelectionOption) -> Unit,
    onReasoningModeSelected: (ReasoningMode) -> Unit,
    onExportChatItemClick: () -> Unit
) {
    var isDropDownMenuExpanded by remember { mutableStateOf(false) }

    CenterAlignedTopAppBar(
        modifier = Modifier.chatTopBarBackground(),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface,
            titleContentColor = MaterialTheme.colorScheme.onSurface
        ),
        title = {
            ModelSelectionMenu(
                label = currentModelLabel,
                options = currentModelOptions,
                selectedReasoningMode = currentReasoningMode,
                enabled = currentModelOptions.isNotEmpty(),
                onOptionSelected = onModelOptionSelected,
                onReasoningModeSelected = onReasoningModeSelected
            )
        },
        navigationIcon = {
            ChatGlassIconButton(
                onClick = onBackAction
            ) {
                Icon(imageVector = navigationIcon, contentDescription = navigationIconContentDescription)
            }
        },
        actions = {
            if (roundCount > 0) {
                CompletedRoundButton(
                    roundCount = roundCount,
                    isExpanded = isRoundNavigatorOpen,
                    onClick = onRoundCountClick
                )
            }
            Box(contentAlignment = Alignment.Center) {
                ChatGlassIconButton(
                    onClick = { isDropDownMenuExpanded = isDropDownMenuExpanded.not() }
                ) {
                    Icon(
                        modifier = Modifier.size(22.dp),
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = stringResource(R.string.options)
                    )
                }

                ChatDropdownMenu(
                    isDropdownMenuExpanded = isDropDownMenuExpanded,
                    isMenuItemEnabled = isMenuItemEnabled,
                    isContextCompacted = isContextCompacted,
                    onDismissRequest = { isDropDownMenuExpanded = false },
                    onChatTitleItemClick = {
                        onChatTitleItemClick()
                        isDropDownMenuExpanded = false
                    },
                    onContextRangeItemClick = {
                        onContextRangeItemClick()
                        isDropDownMenuExpanded = false
                    },
                    onExportChatItemClick = onExportChatItemClick
                )
            }
        },
        scrollBehavior = scrollBehavior
    )
}

@Composable
fun ChatDropdownMenu(
    isDropdownMenuExpanded: Boolean,
    isMenuItemEnabled: Boolean,
    isContextCompacted: Boolean,
    onDismissRequest: () -> Unit,
    onChatTitleItemClick: () -> Unit,
    onContextRangeItemClick: () -> Unit,
    onExportChatItemClick: () -> Unit
) {
    val materialColors = settingsMaterialColors()
    DropdownMenu(
        modifier = Modifier.widthIn(min = 216.dp, max = 280.dp).chatSelectionGlass(RoundedCornerShape(14.dp)),
        expanded = isDropdownMenuExpanded,
        onDismissRequest = onDismissRequest,
        offset = DpOffset(x = (-8).dp, y = 4.dp),
        shape = RoundedCornerShape(14.dp),
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        DropdownMenuItem(
            modifier = Modifier.heightIn(min = 52.dp),
            enabled = isMenuItemEnabled,
            colors = settingsDropdownMenuItemColors(),
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = null
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.update_chat_title),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
            },
            onClick = onChatTitleItemClick
        )
        HorizontalDivider(
            modifier = Modifier.padding(start = 56.dp, end = 12.dp),
            thickness = 0.5.dp,
            color = materialColors.separator
        )
        DropdownMenuItem(
            modifier = Modifier.heightIn(min = 52.dp),
            enabled = isMenuItemEnabled,
            colors = settingsDropdownMenuItemColors(),
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.context_range),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    // The threshold status lives here rather than in a dialog: compaction is
                    // automatic and must never interrupt the user to be acknowledged.
                    if (isContextCompacted) {
                        Text(
                            text = stringResource(R.string.context_range_compacted_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = materialColors.secondaryLabel
                        )
                    }
                }
            },
            onClick = onContextRangeItemClick
        )
        HorizontalDivider(
            modifier = Modifier.padding(start = 56.dp, end = 12.dp),
            thickness = 0.5.dp,
            color = materialColors.separator
        )
        DropdownMenuItem(
            modifier = Modifier.heightIn(min = 52.dp),
            enabled = isMenuItemEnabled,
            colors = settingsDropdownMenuItemColors(),
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.IosShare,
                    contentDescription = null
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.export_chat),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
            },
            onClick = {
                onExportChatItemClick()
                onDismissRequest()
            }
        )
    }
}

@Composable
fun ChatBubbleDropdownMenu(
    isChatBubbleDropdownMenuExpanded: Boolean,
    canEdit: Boolean,
    onDismissRequest: () -> Unit,
    onEditItemClick: () -> Unit,
    onCopyItemClick: () -> Unit
) {
    val materialColors = settingsMaterialColors()
    DropdownMenu(
        modifier = Modifier.wrapContentSize().chatSelectionGlass(RoundedCornerShape(12.dp)),
        expanded = isChatBubbleDropdownMenuExpanded,
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(12.dp),
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        DropdownMenuItem(
            enabled = canEdit,
            colors = settingsDropdownMenuItemColors(),
            leadingIcon = {
                Icon(
                    Icons.Outlined.Edit,
                    contentDescription = stringResource(R.string.edit)
                )
            },
            text = { Text(text = stringResource(R.string.edit)) },
            onClick = {
                onEditItemClick.invoke()
                onDismissRequest.invoke()
            }
        )
        DropdownMenuItem(
            colors = settingsDropdownMenuItemColors(),
            leadingIcon = {
                Icon(
                    imageVector = ImageVector.vectorResource(id = R.drawable.ic_copy),
                    contentDescription = stringResource(R.string.copy_text)
                )
            },
            text = { Text(text = stringResource(R.string.copy_text)) },
            onClick = {
                onCopyItemClick.invoke()
                onDismissRequest.invoke()
            }
        )
    }
}

private fun exportChat(context: Context, chatViewModel: ChatViewModel) {
    try {
        val (fileName, fileContent) = chatViewModel.exportChat()
        val file = File(context.getExternalFilesDir(null), fileName)
        file.writeText(fileContent)
        val uri = getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/markdown"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, context.getString(R.string.share_chat_export)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val resInfo = context.packageManager.queryIntentActivities(chooser, PackageManager.MATCH_DEFAULT_ONLY)
        resInfo.forEach { res ->
            context.grantUriPermission(res.activityInfo.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    } catch (e: Exception) {
        Log.e("ChatExport", "导出会话失败", e)
        Toast.makeText(context, context.getString(R.string.export_chat_failed), Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun ScrollToBottomButton(onClick: () -> Unit) {
    SmallFloatingActionButton(
        modifier = Modifier.size(40.dp),
        onClick = onClick,
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = stringResource(R.string.scroll_to_bottom_icon),
            modifier = Modifier.size(20.dp)
        )
    }
}
