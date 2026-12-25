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
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider.getUriForFile
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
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
import cn.nabr.chatwithchat.data.database.entity.effectiveToolProgress
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.richcontent.AssistantContentProjection
import cn.nabr.chatwithchat.data.richcontent.interaction.RichInteractionEvent
import cn.nabr.chatwithchat.data.richcontent.interaction.RichInteractionIdentity
import cn.nabr.chatwithchat.data.richcontent.openui.OpenUiEnvelope
import cn.nabr.chatwithchat.data.token.TokenUsageRecord
import cn.nabr.chatwithchat.presentation.common.OverflowMenu
import cn.nabr.chatwithchat.presentation.common.OverflowMenuButton
import cn.nabr.chatwithchat.presentation.common.OverflowMenuDivider
import cn.nabr.chatwithchat.presentation.common.OverflowMenuItem
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

@OptIn(ExperimentalMaterial3Api::class)
/** Brief quiet window after visual animations finish before suspending the follow loop. */
private const val VISUAL_SETTLE_QUIET_MILLIS = 220f

/** Safety ceiling for post-visual settle so the frame loop never runs indefinitely. */
private const val VISUAL_SETTLE_MAX_MILLIS = 1_500f

@Composable
fun ChatScreen(
    chatViewModel: ChatViewModel = hiltViewModel(),
    stickerAssetViewModel: StickerAssetViewModel = hiltViewModel(),
    onBackAction: () -> Unit,
    onAccount: () -> Unit = {},
    onNewConversation: (ModelSelectionOption) -> Unit = {},
    onEditScheduledTask: (String) -> Unit = {},
    navigationIcon: ImageVector = Icons.AutoMirrored.Filled.ArrowBack,
    navigationIconContentDescription: String? = null
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboard.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val handleOpenUi: (OpenUiHostAction) -> Unit = { event ->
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
    }
    val navigationDescription = navigationIconContentDescription ?: stringResource(R.string.go_back)

    val cloud by chatViewModel.cloudConversation.state.collectAsStateWithLifecycle()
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
    val thinkingSlots by chatViewModel.thinkingSlots.collectAsStateWithLifecycle()
    val pendingToolApproval by chatViewModel.pendingToolApproval.collectAsStateWithLifecycle()
    val pendingUserQuestion by chatViewModel.pendingUserQuestion.collectAsStateWithLifecycle()
    val isChatTitleDialogOpen by chatViewModel.isChatTitleDialogOpen.collectAsStateWithLifecycle()
    val messageEditSession by chatViewModel.messageEditSession.collectAsStateWithLifecycle()
    val isSelectTextSheetOpen by chatViewModel.isSelectTextSheetOpen.collectAsStateWithLifecycle()
    val contextRangeSheet by chatViewModel.contextRangeSheet.collectAsStateWithLifecycle()
    var localBranchChoices by remember { mutableStateOf<List<MessageV2>>(emptyList()) }
    var localBranchMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(chatRoom.id, groupedMessages.userMessages.size) {
        localBranchChoices = chatViewModel.localBranchChoices()
    }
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
    val directIdle = loadingStates.all { it == ChatViewModel.LoadingState.Idle }
    val cloudRoom = chatViewModel.isCloudRoom
    val edit by chatViewModel.cloudEdit.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (cloudRoom && cloud.turnVersions && cloud.conversation && edit == null) {
        LaunchedEffect(lifecycle, cloud.accountEpoch, cloud.conversationId) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    chatViewModel.cloudConversation.refreshIfChanged()
                    kotlinx.coroutines.delay(5000L)
                }
            }
        }
    }
    val richComposer = !cloudRoom || cloud.richTurns
    val peerStop = if (cloudRoom) cloud.peerStopTarget else null
    val isIdle = if (cloudRoom) !cloud.generating && peerStop == null else directIdle
    val canSubmitOrEdit = isIdle && !isPersistingCompletion &&
        (!cloudRoom || (cloud.connected && cloud.cloudModelReady && cloud.conversation && cloud.snapshotFresh && !cloud.busy && (!cloud.unresolved || cloud.generating) && !cloud.archived && !cloud.deleteUnconfirmed))
    val cloudCanType = !cloud.archived && !cloud.deleteUnconfirmed && (cloud.connected || cloud.cacheHydrated)
    val showLoadingSkeleton = if (cloudRoom) {
        (cloud.threadLoading || (!cloud.conversation && cloud.busy)) && cloud.runs.isEmpty() && cloud.pendingInput == null
    } else {
        !isLoaded && groupedMessages.userMessages.isEmpty()
    }
    val directModelOptions = remember(availableChatModels, lastSelectedModel) {
        buildModelSelectionOptions(
            models = availableChatModels,
            selectedPlatformUid = lastSelectedModel?.platformUid,
            selectedModel = lastSelectedModel?.model
        )
    }
    val currentModelOptions = cloud.chatModelOptions(directModelOptions, cloudRoom)
    val canUseChat = directModelOptions.isNotEmpty() && chatPlatformModels.isNotEmpty()
    val currentModelLabel = currentModelOptions.firstOrNull { it.selected }?.label
        ?: if (cloudRoom) {
            if (cloud.byok) stringResource(R.string.chat_models) else stringResource(R.string.cloud_default_model)
        } else currentModelOptions.firstOrNull()?.label ?: stringResource(R.string.chat_models)

    LaunchedEffect(attachmentNotice) {
        attachmentNotice?.let { notice ->
            Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
            chatViewModel.consumeAttachmentNotice()
        }
    }

    val glassPolicy = remember(chatViewModel) { ChatGlassPolicy() }
    val useOffscreenBackdrop = if (cloudRoom) glassPolicy.requiresCloudLayer(cloud.runs)
        else glassPolicy.requiresOffscreenCompositing(groupedMessages.assistantMessages, indexStates)
    // While generating, the list changes on every frame and each glass surface re-renders the whole chat
    // behind it. The small round buttons then sample the ambient canvas; the composer bar stays live.
    ChatGlassScope(liveCompactSurfaces = isIdle) {
        ChatContent(
            title = chatRoom.title,
            useOffscreenBackdrop = useOffscreenBackdrop,
            taskChatId = if (cloudRoom) 0 else chatRoom.id,
            onEditScheduledTask = onEditScheduledTask,
            currentModelLabel = currentModelLabel,
            currentModelOptions = currentModelOptions,
            currentReasoningMode = if (cloudRoom) cloud.cloudReasoning[cloud.displayedCloudModelId] ?: ReasoningMode.AUTO else currentReasoningMode,
            isMenuItemEnabled = !cloudRoom && chatRoom.id > 0,
            isContextCompacted = isContextCompacted,
            groupedMessages = groupedMessages,
            localBranchChoices = localBranchChoices,
            onSelectLocalBranch = chatViewModel::selectLocalBranch,
            indexStates = indexStates,
            loadingStates = loadingStates,
            thinkingSlots = thinkingSlots,
            enabledPlatformLookup = enabledPlatformLookup,
            canUseChat = if (cloudRoom) cloudCanType else canUseChat,
            showLoadingSkeleton = showLoadingSkeleton,
            cloudMode = cloudRoom,
            richComposer = richComposer,
            cloudActions = if (cloudRoom) {
                {
                    CloudThreadMenu(
                        state = cloud,
                        session = chatViewModel.cloudConversation,
                        canCompact = edit == null,
                        onCompact = chatViewModel::compactCloudContext,
                        onChatTitleItemClick = chatViewModel::openChatTitleDialog,
                        onExportChatItemClick = { exportChat(context, chatViewModel) }
                    )
                }
            } else null,
            cloudControls = {
                if (cloudRoom) {
                    MainCloudConversationControls(chatViewModel, cloud, onAccount)
                    CloudAttachmentUploadStatus(chatViewModel.cloudConversation)
                    edit?.let { original ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
                            Text(stringResource(R.string.cloud_editing_branch), style = MaterialTheme.typography.labelMedium)
                            CloudMessageAttachments(original.attachments, modifier = Modifier.weight(1f),
                                client = chatViewModel.cloudConversation.attachmentClient(cloud.accountEpoch))
                            androidx.compose.material3.TextButton(onClick = chatViewModel::cancelCloudEdit) { Text(stringResource(R.string.cancel)) }
                        }
                    }
                }
            },
            cloudCount = cloud.runs.size + if (cloud.pendingInput != null) 1 else 0,
            cloudKey = { index -> cloud.runs.getOrNull(index)?.id ?: "pending-cloud-turn" },
            cloudRounds = { cloud.roundNavigationItems() },
            cloudTranscript = { index ->
                CloudTurn(cloud, index, chatViewModel, handleOpenUi) { markdown ->
                    scope.launch { clipboardManager.setClipEntry(ClipEntry(ClipData.newPlainText(markdown, markdown))) }
                }
            },
            isIdle = isIdle,
            canSubmitOrEdit = canSubmitOrEdit,
            isAttachmentImportInProgress = pendingSelectedAttachmentBatches > 0,
            isLoaded = if (cloudRoom) cloud.conversation else isLoaded,
            inputState = if (cloudRoom) chatViewModel.cloudQuestion else chatViewModel.question,
            selectedAttachments = if (!richComposer) emptyList() else selectedAttachments,
            selectedTextSkills = if (!richComposer) emptyList() else selectedTextSkills,
            availableTextSkills = if (!richComposer) emptyList() else availableTextSkills,
            sessionTextSkills = if (!richComposer) emptyList() else sessionTextSkills,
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
            onOpenUiAction = handleOpenUi,
            onFilesSelected = chatViewModel::addSelectedFiles,
            onFileRemoved = chatViewModel::removeSelectedFile,
            onTextSkillsSelected = chatViewModel::selectTextSkills,
            onTextSkillRemoved = chatViewModel::removeOneShotTextSkill,
            onSessionTextSkillEnabled = chatViewModel::setSessionTextSkillEnabled,
            onSessionTextSkillRemoved = chatViewModel::removeSessionTextSkill,
            onStopButtonClick = {
                if (cloudRoom) chatViewModel.cloudConversation.stop(peerStop) else chatViewModel.stopGeneration()
            },
            onSendButtonClick = chatViewModel::askQuestion,
            onModelOptionSelected = { option ->
                when {
                    !canSubmitOrEdit -> Unit
                    option.isCloud != cloudRoom -> {
                        val hasDraft = (if (cloudRoom) chatViewModel.cloudQuestion.text.isNotBlank() || edit != null else
                            chatViewModel.question.text.isNotBlank()) || selectedAttachments.isNotEmpty() ||
                                pendingSelectedAttachmentBatches > 0 || selectedTextSkills.isNotEmpty()
                        if (hasDraft) {
                            Toast.makeText(context, "切换来源会新建对话，请处理当前草稿后再切换", Toast.LENGTH_SHORT).show()
                        } else if (chatViewModel.cloudConversation.selectHomeModel(option)) {
                            onNewConversation(option)
                        }
                    }
                    cloudRoom -> chatViewModel.cloudConversation.selectHomeModel(option)
                    else -> chatViewModel.updateChatPlatformModelAndRemember(option.platformUid, option.model)
                }
            },
            onReasoningModeSelected = { mode ->
                if (cloudRoom) chatViewModel.cloudConversation.selectReasoning(mode) else chatViewModel.updateChatReasoningModeAndRemember(mode)
            },
            navigationIcon = navigationIcon,
            navigationIconContentDescription = navigationDescription
        )

        if (isChatTitleDialogOpen) {
            ChatTitleDialog(
                initialTitle = if (cloudRoom) cloud.conversationTitle.orEmpty() else chatRoom.title,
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
    useOffscreenBackdrop: Boolean = false,
    taskChatId: Int = 0,
    onEditScheduledTask: (String) -> Unit = {},
    currentModelLabel: String,
    currentModelOptions: List<ModelSelectionOption>,
    currentReasoningMode: ReasoningMode,
    isMenuItemEnabled: Boolean,
    isContextCompacted: Boolean,
    groupedMessages: ChatViewModel.GroupedMessages,
    localBranchChoices: List<MessageV2> = emptyList(),
    onSelectLocalBranch: (Int) -> Unit = {},
    indexStates: List<Int>,
    loadingStates: List<ChatViewModel.LoadingState>,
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
    navigationIconContentDescription: String,
    cloudMode: Boolean = false,
    showLoadingSkeleton: Boolean = false,
    richComposer: Boolean = !cloudMode,
    cloudControls: @Composable () -> Unit = {},
    cloudActions: (@Composable () -> Unit)? = null,
    cloudCount: Int = 0,
    cloudKey: (Int) -> String = { it.toString() },
    cloudRounds: () -> List<RoundNavigationItem> = { emptyList() },
    cloudTranscript: @Composable (Int) -> Unit = {},
    listState: LazyListState = rememberLazyListState()
) {
    val containerSize = LocalWindowInfo.current.containerSize
    val screenWidthDp = with(LocalDensity.current) { containerSize.width.toDp() }
    val screenHeightDp = with(LocalDensity.current) { containerSize.height.toDp() }
    val focusManager = LocalFocusManager.current
    val systemChatMargin = 32.dp
    val maximumUserChatBubbleWidth = ((screenWidthDp - systemChatMargin) * 0.78F).coerceAtMost(560.dp)
    val maximumOpponentChatBubbleWidth = screenWidthDp - systemChatMargin
    val glassContext = LocalChatGlass.current
    val composerBackdrop = glassContext?.backdrop
    val capturedContentBackdrop = glassContext?.captureBackdrop
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val lastMessageIndex = groupedMessages.userMessages.lastIndex
    val bottomItemIndex = if (cloudMode) cloudCount else groupedMessages.userMessages.size
    var isRoundNavigatorOpen by remember { mutableStateOf(false) }
    var localBranchMenuOpen by remember { mutableStateOf(false) }
    val roundCount = bottomItemIndex
    // Built only while the navigator is open: rebuilding it for the whole chat on every token was wasted
    // work, since the top bar needs only the count. The last list is kept for the exit animation.
    val roundItemsCache = remember { arrayOfNulls<List<RoundNavigationItem>>(1) }
    val roundNavigationItems = if (isRoundNavigatorOpen) {
        remember(groupedMessages, loadingStates, enabledPlatformLookup, indexStates, cloudRounds) {
            if (cloudMode) cloudRounds() else buildRoundNavigationItems(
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
    // Build the session usage index once per message snapshot. Message rows must not each
    // flatten and scan the complete conversation while the active response is streaming.
    // Reuses the previous lists for keys whose usage did not change, so older turns keep the same
    // parameter instances and skip recomposition while the active answer streams.
    val tokenUsageIndexCache = remember { arrayOfNulls<Map<SessionTokenUsageKey, List<TokenUsageRecord>>>(1) }
    val sessionTokenUsageIndex = remember(groupedMessages.assistantMessages) {
        buildSessionTokenUsageIndex(groupedMessages.assistantMessages, previous = tokenUsageIndexCache[0])
            .also { tokenUsageIndexCache[0] = it }
    }
    val visualLifecycle = remember { ChatVisualLifecycle() }
    SideEffect {
        visualLifecycle.updateNetworkStreaming(!isIdle)
    }
    val scope = rememberCoroutineScope()
    val programmaticScrollMutex = remember { Mutex() }
    val currentBottomItemIndex by rememberUpdatedState(bottomItemIndex)
    val turnKeyRegistry = remember { ChatTurnKeyRegistry() }
    val turnKeys = if (cloudMode) List(cloudCount, cloudKey) else remember(groupedMessages.userMessages) {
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
    var userDragInProgress by remember { mutableStateOf(false) }
    var previousBottomItemIndex by remember { mutableStateOf(bottomItemIndex) }
    var hasHandledInitialLoad by rememberSaveable { mutableStateOf(false) }
    val scrollSpring = remember(listState) { CriticallyDampedScrollSpring() }
    val readingAnchorCompensator = remember(listState) { ReadingAnchorCompensator() }
    val bottomSpacerHeightPx = with(LocalDensity.current) { 1.dp.toPx() }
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
        scrollSpring.reset()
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

    // Remembered so the active turn gets the same callback instance on every token.
    // Never issues a competing scrollToItem jump; simply signals the unified visual lifecycle.
    val followStreamingContent: () -> Unit = remember(visualLifecycle) {
        { visualLifecycle.notifyContentLayoutChanged() }
    }

    fun requestFollowLatest() {
        readingAnchorCompensator.reset()
        scrollIntent = reduceChatScrollIntent(scrollIntent, ChatScrollEvent.FollowLatestRequested)
    }

    // Detect the user's touch drag immediately on the first drag event, before any fling begins.
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    userDragInProgress = true
                    scrollSpring.reset()
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    userDragInProgress = false
                }
            }
        }
    }

    // Observes user scroll gestures and maintains ReadingHistory anchor compensation.
    // Never triggers competing auto-scroll jumps; all forward following belongs exclusively
    // to the single unified follow loop below.
    LaunchedEffect(listState) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val firstVisibleTurn = layoutInfo.visibleItemsInfo
                .firstOrNull { item -> item.key != CHAT_BOTTOM_KEY }
            ChatScrollViewport(
                isScrollInProgress = listState.isScrollInProgress,
                canScrollForward = listState.canScrollForward,
                anchor = (firstVisibleTurn?.key as? String)?.let { turnKey ->
                    ChatScrollAnchor(
                        turnKey = turnKey,
                        offset = listState.firstVisibleItemScrollOffset
                    )
                },
                firstVisibleOffset = firstVisibleTurn?.offset ?: 0,
                firstVisibleKey = firstVisibleTurn?.key
            )
        }.collect { viewport ->
            val userDriving = !programmaticScrollInProgress && (viewport.isScrollInProgress || userDragInProgress)
            if (userDriving) {
                scrollSpring.reset()
                val nextIntent = reduceChatScrollIntent(
                    current = scrollIntent,
                    event = ChatScrollEvent.UserScrolled(
                        canScrollForward = viewport.canScrollForward,
                        anchor = viewport.anchor
                    )
                )
                scrollIntent = nextIntent
                if (nextIntent is ChatScrollIntent.ReadingHistory) {
                    readingAnchorCompensator.captureFrom(listState.layoutInfo, CHAT_BOTTOM_KEY)
                } else {
                    readingAnchorCompensator.reset()
                }
            } else if (
                scrollIntent is ChatScrollIntent.ReadingHistory &&
                !programmaticScrollInProgress &&
                !viewport.isScrollInProgress
            ) {
                // Compensate for async height changes above the viewport (images, MathJax, OpenUI,
                // tool cards, thinking expand/collapse) so the paragraph being read stays locked.
                val compensation = readingAnchorCompensator.computeCompensationDeltaPx(listState.layoutInfo)
                if (abs(compensation) >= 1f) {
                    listState.dispatchRawDelta(compensation)
                }
                readingAnchorCompensator.captureFrom(listState.layoutInfo, CHAT_BOTTOM_KEY)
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

    // Single authoritative auto-scroll controller for streaming, pacer draining, reveal animations,
    // and async post-idle layout growth (action bars, MathJax, OpenUI).
    //
    // Never calls `requestScrollToItem` while streaming: computes exact remaining distance even when
    // the 1dp bottom spacer moves just below the viewport, and advances smoothly with a refresh-rate-
    // independent critically damped spring via `dispatchRawDelta` (which never trips user-scroll detection).
    // Suspends completely when idle and settled (zero idle frame callbacks).
    LaunchedEffect(listState, visualLifecycle) {
        while (true) {
            snapshotFlow {
                val shouldFollow = scrollIntent == ChatScrollIntent.FollowingLatest &&
                    !programmaticScrollInProgress &&
                    !userDragInProgress &&
                    !listState.isScrollInProgress
                val hasGap = shouldFollow &&
                    estimateRemainingBottomGapPx(listState.layoutInfo, bottomSpacerHeightPx) >
                    CriticallyDampedScrollSpring.SNAP_THRESHOLD_PX
                val layoutSignal = visualLifecycle.layoutMutationSignal
                (shouldFollow && (visualLifecycle.isVisuallyActive || hasGap)) to layoutSignal
            }.first { (active, _) -> active }

            scrollSpring.reset()
            var quietMillis = 0f
            var postVisualElapsedMillis = 0f
            var previousFrameNanos = withFrameNanos { it }

            while (true) {
                val frameNanos = withFrameNanos { it }
                val frameMillis = ((frameNanos - previousFrameNanos) / 1_000_000f).coerceIn(1f, 50f)
                previousFrameNanos = frameNanos

                val userInterrupting = scrollIntent != ChatScrollIntent.FollowingLatest ||
                    programmaticScrollInProgress ||
                    userDragInProgress ||
                    listState.isScrollInProgress
                if (userInterrupting) {
                    scrollSpring.reset()
                    break
                }

                val visuallyActive = visualLifecycle.isVisuallyActive
                val gap = estimateRemainingBottomGapPx(listState.layoutInfo, bottomSpacerHeightPx)

                if (gap <= CriticallyDampedScrollSpring.SNAP_THRESHOLD_PX) {
                    if (gap > 0f) {
                        listState.dispatchRawDelta(gap)
                    }
                    scrollSpring.reset()
                    if (!visuallyActive) {
                        quietMillis += frameMillis
                        postVisualElapsedMillis += frameMillis
                        if (quietMillis >= VISUAL_SETTLE_QUIET_MILLIS || postVisualElapsedMillis >= VISUAL_SETTLE_MAX_MILLIS) {
                            break
                        }
                    } else {
                        quietMillis = 0f
                        postVisualElapsedMillis = 0f
                    }
                    StreamingRenderDebugConfig.metricsObserver?.onScrollControllerStep(
                        state = if (visuallyActive) "ACTIVE_AT_BOTTOM" else "SETTLING_QUIET",
                        gapPx = gap,
                        appliedDeltaPx = gap,
                        velocityPxPerMs = scrollSpring.velocityPxPerMs
                    )
                    continue
                }

                quietMillis = 0f
                if (!visuallyActive) {
                    postVisualElapsedMillis += frameMillis
                    if (postVisualElapsedMillis >= VISUAL_SETTLE_MAX_MILLIS) {
                        listState.dispatchRawDelta(gap)
                        scrollSpring.reset()
                        break
                    }
                } else {
                    postVisualElapsedMillis = 0f
                }

                val stepDelta = scrollSpring.step(gapPx = gap, frameMillis = frameMillis)
                if (stepDelta > 0f) {
                    listState.dispatchRawDelta(stepDelta)
                }
                StreamingRenderDebugConfig.metricsObserver?.onScrollControllerStep(
                    state = if (visuallyActive) "FOLLOWING" else "SETTLING_SPRING",
                    gapPx = gap,
                    appliedDeltaPx = stepDelta,
                    velocityPxPerMs = scrollSpring.velocityPxPerMs
                )
            }
        }
    }

    LaunchedEffect(visualLifecycle.isVisuallyActive) {
        if (!visualLifecycle.isVisuallyActive) {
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
                cloudActions = cloudActions,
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
        CompositionLocalProvider(LocalChatVisualLifecycle provides visualLifecycle) {
            // Single-pass unified measurement: measures the composer stack first, then lays out the
            // LazyColumn and floating overlays with the exact composer height in the SAME frame.
            // Eliminates cross-frame onSizeChanged -> Compose state -> contentPadding layout feedback.
            SubcomposeLayout(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
            ) { constraints ->
                val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
                val composerPlaceables = subcompose("composer") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        cloudControls()
                        if (sessionTextSkills.isNotEmpty()) {
                            SessionTextSkillRow(
                                bindings = sessionTextSkills,
                                onEnabledChanged = onSessionTextSkillEnabled,
                                onRemove = onSessionTextSkillRemoved
                            )
                        }
                        WithConversationTaskHeader(
                            chatId = taskChatId,
                            onEditTask = onEditScheduledTask
                        ) { taskHeader ->
                            ChatComposer(
                                backdrop = composerBackdrop,
                                inputState = inputState,
                                chatEnabled = canUseChat,
                                disabledHint = if (cloudMode) stringResource(R.string.ask_a_question) else null,
                                attachmentMenuAvailable = richComposer,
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
                                onTextSkillRemoved = onTextSkillRemoved,
                                taskHeader = taskHeader
                            ) {
                                requestFollowLatest()
                                onSendButtonClick()
                                focusManager.clearFocus()
                            }
                        }
                    }
                }.map { it.measure(looseConstraints.copy(minWidth = constraints.maxWidth, maxWidth = constraints.maxWidth)) }

                val composerHeightPx = composerPlaceables.maxOfOrNull { it.height } ?: 0
                val composerHeightDp = composerHeightPx.toDp()

                val contentPlaceables = subcompose("content") {
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .captureChatBackdrop(capturedContentBackdrop, useOffscreenBackdrop)
                                .settingsCanvasBackground(),
                            state = listState,
                            contentPadding = PaddingValues(
                                top = innerPadding.calculateTopPadding() + 8.dp,
                                bottom = composerHeightDp + 12.dp
                            )
                        ) {
                            if (!cloudMode && localBranchChoices.size > groupedMessages.userMessages.size) {
                                item(key = "local-branch-selector") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End
                                    ) {
                                        Box {
                                            androidx.compose.material3.TextButton(onClick = { localBranchMenuOpen = true }) {
                                                Text("恢复历史分支")
                                            }
                                            androidx.compose.material3.DropdownMenu(
                                                expanded = localBranchMenuOpen,
                                                onDismissRequest = { localBranchMenuOpen = false }
                                            ) {
                                                localBranchChoices.forEach { branch ->
                                                    androidx.compose.material3.DropdownMenuItem(
                                                        text = { Text(branch.content.lineSequence().firstOrNull().orEmpty().take(48)) },
                                                        onClick = {
                                                            localBranchMenuOpen = false
                                                            onSelectLocalBranch(branch.id)
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            items(
                                count = if (cloudMode) 0 else groupedMessages.userMessages.size,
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
                                    thinkingSlots = thinkingSlots,
                                    enabledPlatformLookup = enabledPlatformLookup,
                                    canUseChat = canUseChat && !cloudMode,
                                    isIdle = isIdle,
                                    canSubmitOrEdit = canSubmitOrEdit && !cloudMode,
                                    isActiveMessage = isLastTurn,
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

                            if (showLoadingSkeleton) {
                                item(key = "chat-loading-skeleton") {
                                    ChatLoadingSkeleton()
                                }
                            } else if (cloudMode) {
                                items(
                                    count = cloudCount,
                                    key = cloudKey,
                                    contentType = { "turn" }
                                ) { index ->
                                    cloudTranscript(index)
                                }
                            }
                            item(key = CHAT_BOTTOM_KEY) {
                                Spacer(modifier = Modifier.height(1.dp))
                            }
                        }

                        if (showScrollToBottomButton) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(bottom = composerHeightDp + 16.dp),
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
                }.map { it.measure(constraints) }

                layout(constraints.maxWidth, constraints.maxHeight) {
                    contentPlaceables.forEach { it.placeRelative(0, 0) }
                    val composerY = (constraints.maxHeight - composerHeightPx).coerceAtLeast(0)
                    composerPlaceables.forEach { it.placeRelative(0, composerY) }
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
    // Keep cleanup keyed on the text. Tool progress and loading updates can reuse the same result.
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
    val selectedToolProgress = selectedAssistantMessage?.effectiveToolProgress().orEmpty()
    val isSelectedPlatformThinking = ChatViewModel.assistantSlotKey(messageIndex, platformIndexState) in thinkingSlots
    val isCurrentPlatformLoading =
        loadingStates.getOrElse(platformIndexState) { ChatViewModel.LoadingState.Idle } == ChatViewModel.LoadingState.Loading
    val isInterruptedInitialRequest = shouldShowInterruptedInitialRequest(
        initialRequestId = message.linkedMessageId,
        assistantContent = assistantContent,
        assistantThoughts = assistantThoughts,
        hasAttachments = selectedAssistantMessage?.attachments?.isNotEmpty() == true,
        hasStickerRefs = assistantStickerRefs.isNotEmpty(),
        hasToolProgress = selectedToolProgress.isNotEmpty(),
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
            OpponentChatBubble(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = maximumOpponentChatBubbleWidth),
                canEdit = canUseChat && canSubmitOrEdit && !isInterruptedInitialRequest,
                canRetry = canUseChat && isActiveMessage && !isCurrentPlatformLoading,
                isLoading = isActiveMessage && isCurrentPlatformLoading,
                isThinking = isActiveMessage && isCurrentPlatformLoading && isSelectedPlatformThinking,
                isError = isInterruptedInitialRequest,
                text = displayedAssistantContent,
                thoughts = assistantThoughts,
                toolProgress = selectedToolProgress,
                isToolPermissionRetryReady = canSubmitOrEdit,
                onRetryAfterToolPermission = if (canUseChat && isActiveMessage && selectedAssistantRevisionIndex == ACTIVE_REVISION_LATEST) {
                    { onRetry(messageIndex, platformIndexState) }
                } else {
                    null
                },
                attachments = selectedAssistantMessage?.attachments.orEmpty().map { it.filePathForDisplay },
                stickerRefs = assistantStickerRefs,
                stickerAssetResolver = stickerAssetResolver,
                sourceMetadata = selectedAssistantMessage?.sourceMetadata.orEmpty(),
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
            TokenUsageRow(
                usage = selectedTokenUsage,
                sessionUsages = sessionTokenUsages,
                reasoningTokens = selectedTokenUsage?.reasoningTokens,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .widthIn(max = maximumOpponentChatBubbleWidth)
            )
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
    val anchor: ChatScrollAnchor?,
    val firstVisibleOffset: Int = 0,
    val firstVisibleKey: Any? = null
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ChatTopBar(
    title: String,
    cloudActions: (@Composable () -> Unit)?,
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
            if (cloudActions != null) {
                cloudActions()
            } else {
                OverflowMenuButton(stringResource(R.string.options)) { dismiss ->
                    ChatDropdownMenuItems(
                        isMenuItemEnabled = isMenuItemEnabled,
                        onDismissRequest = dismiss,
                        onChatTitleItemClick = onChatTitleItemClick,
                        onExportChatItemClick = onExportChatItemClick
                    )
                }
            }
        },
        scrollBehavior = scrollBehavior
    )
}

@Composable
private fun ChatDropdownMenuItems(
    isMenuItemEnabled: Boolean,
    onDismissRequest: () -> Unit,
    onChatTitleItemClick: () -> Unit,
    onExportChatItemClick: () -> Unit
) {
    OverflowMenuItem(R.string.update_chat_title, Icons.Outlined.Edit, enabled = isMenuItemEnabled) {
        onDismissRequest()
        onChatTitleItemClick()
    }
    OverflowMenuDivider()
    OverflowMenuItem(R.string.export_chat, Icons.Outlined.IosShare, enabled = isMenuItemEnabled) {
        onDismissRequest()
        onExportChatItemClick()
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
    OverflowMenu(
        expanded = isChatBubbleDropdownMenuExpanded,
        onDismissRequest = onDismissRequest
    ) {
        OverflowMenuItem(R.string.edit, Icons.Outlined.Edit, enabled = canEdit) {
            onDismissRequest()
            onEditItemClick()
        }
        OverflowMenuItem(R.string.copy_text, ImageVector.vectorResource(R.drawable.ic_copy)) {
            onDismissRequest()
            onCopyItemClick()
        }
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
    val materialColors = settingsMaterialColors()
    ChatGlassIconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = stringResource(R.string.scroll_to_bottom_icon),
            tint = materialColors.primaryLabel,
            modifier = Modifier.size(20.dp)
        )
    }
}
