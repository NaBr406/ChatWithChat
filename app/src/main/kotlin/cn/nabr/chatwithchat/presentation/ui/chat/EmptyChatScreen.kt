package cn.nabr.chatwithchat.presentation.ui.chat

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import cn.nabr.chatwithchat.data.textskill.TextSkillSelectionScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudTaskRecommendation
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.textskill.PendingTextSkillSelection
import cn.nabr.chatwithchat.presentation.common.settingsButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.ui.home.HomeModelsState
import cn.nabr.chatwithchat.presentation.ui.home.HomeViewModel
import cn.nabr.chatwithchat.presentation.ui.home.canStartChat
import cn.nabr.chatwithchat.presentation.ui.home.modelsOrEmpty
import cn.nabr.chatwithchat.presentation.ui.home.shouldShowAddProvider
import cn.nabr.chatwithchat.presentation.ui.setting.TaskRecommendationContextMenu
import cn.nabr.chatwithchat.presentation.ui.setting.TaskRecommendationWhyDialog
import cn.nabr.chatwithchat.presentation.ui.setting.recommendationVisualForCategory
import cn.nabr.chatwithchat.util.FileUtils
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmptyChatScreen(
    homeViewModel: HomeViewModel,
    onOpenDrawer: () -> Unit,
    onStartChat: (String, List<String>, List<PendingTextSkillSelection>) -> Boolean,
    onAddProvider: () -> Unit,
    onCloudChat: () -> Unit,
    onAccount: () -> Unit,
    onManageModels: () -> Unit,
    onOpenRecommendationCreate: (String) -> Unit = {}
) {
    val lastSelectedModel by homeViewModel.lastSelectedModel.collectAsStateWithLifecycle()
    val homeModelsState by homeViewModel.homeModelsState.collectAsStateWithLifecycle()
    val availableTextSkills by homeViewModel.availableTextSkills.collectAsStateWithLifecycle()
    val availableChatModels = homeModelsState.modelsOrEmpty()
    val directOptions = remember(availableChatModels, lastSelectedModel) {
        buildModelSelectionOptions(
            models = availableChatModels,
            selectedPlatformUid = lastSelectedModel?.platformUid,
            selectedModel = lastSelectedModel?.model
        )
    }
    val context = LocalContext.current
    val session = remember(context.applicationContext) { MainCloudConversationHost.forApplication(context) }
    val cloud by session.state.collectAsStateWithLifecycle()
    val useCloud = cloud.cloudHome
    val richComposer = !useCloud || cloud.richTurns
    val scope = rememberCoroutineScope()
    var preparing by remember(cloud.accountEpoch) { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    LaunchedEffect(lifecycleState) {
        if (lifecycleState == Lifecycle.State.RESUMED && !preparing) {
            session.leaveConversation()
        }
    }
    val currentModelOptions = cloud.chatModelOptions(directOptions, useCloud)
    val currentModelLabel = currentModelOptions.firstOrNull { it.selected }?.label
        ?: if (useCloud) stringResource(R.string.chat_models) else currentModelOptions.firstOrNull()?.label ?: stringResource(R.string.chat_models)
    val currentReasoningMode = if (useCloud) cloud.cloudReasoning[cloud.displayedCloudModelId] ?: ReasoningMode.AUTO
        else lastSelectedModel?.reasoningMode ?: ReasoningMode.AUTO
    val directInput = rememberTextFieldState()
    val cloudInput = remember(cloud.accountEpoch) { TextFieldState() }
    val inputState = if (useCloud) cloudInput else directInput
    val composerBackdrop = rememberLayerBackdrop()
    val glassSupported = rememberDeviceSupportsChatGlass()
    val composerDensity = LocalDensity.current
    var composerHeight by remember { mutableStateOf(68.dp) }
    val selectedAttachments by homeViewModel.emptyChatAttachments.collectAsStateWithLifecycle()
    val pendingTextSkills by homeViewModel.emptyChatTextSkills.collectAsStateWithLifecycle()
    val restoring = cloud.busy && !cloud.connected && !cloud.cacheHydrated
    val revalidatingCached = useCloud && cloud.isRevalidatingCache
    val offlineCached = useCloud && cloud.isOfflineCached
    val canChat = if (useCloud) cloud.connected && cloud.cloudModelReady else homeModelsState.canStartChat() && directOptions.isNotEmpty()
    val pendingCloud = cloud.unresolved || cloud.createUnconfirmed || cloud.deleteUnconfirmed
    val needsModels = useCloud && cloud.connected && cloud.byok && cloud.cloudModels.isEmpty() && !cloud.busy
    val missingLocalModel = !useCloud && homeModelsState is HomeModelsState.Ready && !canChat && !homeModelsState.shouldShowAddProvider()
    val materialColors = settingsMaterialColors()
    val homeRecommendationReady = useCloud &&
        (cloud.connected || revalidatingCached) &&
        !pendingCloud &&
        !needsModels &&
        !cloud.generating &&
        (canChat || revalidatingCached) &&
        cloud.taskRecommendationsAvailable &&
        cloud.taskRecommendationSettings?.enabled == true
    val topHomeRecommendation = if (homeRecommendationReady) cloud.taskRecommendations.firstOrNull() else null
    var whyHomeRecommendation by remember(cloud.accountEpoch) { mutableStateOf<CloudTaskRecommendation?>(null) }

    ChatGlassScope(backdrop = composerBackdrop) {
        Scaffold(
            modifier = Modifier.settingsCanvasBackground(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = Color.Transparent,
            contentColor = materialColors.primaryLabel,
            topBar = {
                CenterAlignedTopAppBar(
                    modifier = Modifier.chatTopBarBackground(),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                        navigationIconContentColor = materialColors.primaryLabel,
                        titleContentColor = materialColors.primaryLabel
                    ),
                    title = {
                        when {
                            currentModelOptions.isNotEmpty() -> {
                                ModelSelectionMenu(
                                    label = currentModelLabel,
                                    options = currentModelOptions,
                                    selectedReasoningMode = currentReasoningMode,
                                    enabled = !restoring && !cloud.busy,
                                    onOptionSelected = { option ->
                                        if (option.isCloud != useCloud && (selectedAttachments.isNotEmpty() || pendingTextSkills.isNotEmpty())) {
                                            Toast.makeText(context, "请先处理当前附件和技能。", Toast.LENGTH_SHORT).show()
                                        } else if (session.selectHomeModel(option) && !option.isCloud) {
                                            homeViewModel.updateLastSelectedModel(option.platformUid, option.model, currentReasoningMode)
                                        }
                                    },
                                    onReasoningModeSelected = { mode ->
                                        if (useCloud) session.selectReasoning(mode) else homeViewModel.updateLastSelectedReasoningMode(mode)
                                    }
                                )
                            }

                            !useCloud && !restoring && homeModelsState.shouldShowAddProvider() -> {
                                Text(
                                    text = stringResource(R.string.empty_chat_no_platforms),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = materialColors.secondaryLabel
                                )
                            }

                            else -> Unit
                        }
                    },
                    navigationIcon = {
                        ChatGlassIconButton(onClick = onOpenDrawer) {
                            Icon(
                                imageVector = Icons.Rounded.Menu,
                                contentDescription = stringResource(R.string.open_chat_history)
                            )
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (glassSupported) Modifier.layerBackdrop(composerBackdrop) else Modifier)
                        .settingsCanvasBackground()
                        .padding(
                            start = 24.dp,
                            top = innerPadding.calculateTopPadding(),
                            end = 24.dp,
                            bottom = composerHeight + 32.dp
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (restoring || (!useCloud && homeModelsState is HomeModelsState.Loading) || (useCloud && cloud.busy && !cloud.cloudModelReady && !cloud.cacheHydrated)) {
                        CircularProgressIndicator()
                    } else {
                        Text(
                            text = when {
                                revalidatingCached -> stringResource(R.string.empty_chat_title)
                                useCloud && !cloud.connected -> if (cloud.restorePending) "暂时无法连接账号" else "请登录后继续"
                                useCloud && cloud.generating -> "正在生成回复"
                                useCloud && pendingCloud -> "请核对上一次操作的结果"
                                missingLocalModel -> "还没有可用的本机模型"
                                useCloud && !cloud.cloudModelReady -> if (cloud.cloudModels.isEmpty()) stringResource(R.string.cloud_models_empty) else stringResource(R.string.cloud_select_model)
                                else -> stringResource(R.string.empty_chat_title)
                            },
                            style = if ((canChat || revalidatingCached) && !(useCloud && pendingCloud)) MaterialTheme.typography.headlineMedium
                                else MaterialTheme.typography.titleMedium,
                            color = materialColors.primaryLabel,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        if (homeRecommendationReady) {
                            // Reserve a steady compact slot below the greeting so async arrival never jolts the title.
                            Spacer(modifier = Modifier.height(16.dp))
                            Box(
                                modifier = Modifier.heightIn(min = 44.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                topHomeRecommendation?.let { rec ->
                                    HomeRecommendationCapsule(
                                        recommendation = rec,
                                        enabled = cloud.connected,
                                        onClick = { onOpenRecommendationCreate(rec.id) },
                                        onWhy = { whyHomeRecommendation = rec },
                                        onNotInterested = {
                                            scope.launch {
                                                runCatching { session.dismissTaskRecommendation(rec.id) }
                                                    .onSuccess { dismissed ->
                                                        if (dismissed) {
                                                            Toast.makeText(
                                                                context,
                                                                context.getString(R.string.task_recommendation_dismissed),
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        }
                                                    }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (restoring) return@Box
                if (missingLocalModel || needsModels || useCloud && ((!cloud.connected && !revalidatingCached) || pendingCloud)) {
                    Button(
                        modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                        colors = settingsButtonColors(),
                        onClick = {
                            when {
                                !useCloud -> onManageModels()
                                offlineCached -> session.restoreSavedSession()
                                !cloud.connected -> onAccount()
                                pendingCloud -> {
                                    session.selectCloud()
                                    onCloudChat()
                                }
                                else -> onManageModels()
                            }
                        }
                    ) {
                        Text(when {
                            !useCloud -> stringResource(R.string.model_management)
                            offlineCached -> "重试连接"
                            !cloud.connected -> "账号设置"
                            pendingCloud -> "返回会话"
                            else -> stringResource(R.string.model_management)
                        })
                    }
                } else if (canChat || revalidatingCached || (useCloud && cloud.cloudModels.isNotEmpty())) {
                    if (useCloud) CloudAttachmentUploadStatus(
                        session, Modifier.align(Alignment.BottomCenter).padding(bottom = composerHeight + 4.dp)
                    )
                    ChatComposer(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .onSizeChanged { composerHeight = with(composerDensity) { it.height.toDp() } },
                        backdrop = composerBackdrop.takeIf { glassSupported },
                        inputState = inputState,
                        chatEnabled = true,
                        sendButtonEnabled = !useCloud || (cloud.canStartCloud && !preparing),
                        attachmentMenuAvailable = richComposer,
                        selectedAttachments = if (!richComposer) emptyList() else selectedAttachments,
                        selectedTextSkills = if (!richComposer) emptyList() else pendingTextSkills.map(PendingTextSkillSelection::skill),
                        availableTextSkills = if (!richComposer) emptyList() else availableTextSkills,
                        onFilesSelected = { filePaths, copyFailureCount ->
                            val current = homeViewModel.emptyChatAttachments.value
                            val existingCandidates = current.map { attachment ->
                                attachment.sourceFilePath.toEmptyChatAdmissionCandidate(context)
                            }
                            val candidates = filePaths.map { filePath ->
                                filePath.toEmptyChatAdmissionCandidate(context)
                            }
                            val admission = admitAttachmentBatch(
                                existingIdentities = existingCandidates.mapTo(mutableSetOf()) { it.identity },
                                existingBytes = existingCandidates.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                                candidates = candidates,
                                maxBytes = if (useCloud) session.attachmentClient(cloud.accountEpoch)?.attachmentLimits?.turnBytes?.toLong()
                                    ?: FileUtils.MAX_UPLOAD_SIZE_BYTES else FileUtils.MAX_UPLOAD_SIZE_BYTES
                            )

                            val existingPaths = current.mapTo(mutableSetOf()) { it.sourceFilePath }
                            attachmentPathsToDiscard(existingPaths, candidates, admission).forEach { filePath ->
                                File(filePath).delete()
                            }

                            homeViewModel.updateEmptyChatAttachments(
                                current + admission.accepted.map { candidate ->
                                    ChatAttachmentDraft(
                                        sourceFilePath = candidate.path,
                                        status = ChatAttachmentDraft.Status.Ready,
                                        cleanupOnDiscard = true
                                    )
                                }
                            )
                            val totalRejectedCount = admission.totalRejectedCount(copyFailureCount)
                            if (totalRejectedCount > 0) {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.attachment_batch_rejected, totalRejectedCount),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onFileRemoved = { filePath ->
                            homeViewModel.updateEmptyChatAttachments(
                                homeViewModel.emptyChatAttachments.value.filter { it.sourceFilePath != filePath }
                            )
                            File(filePath).delete()
                        },
                        onTextSkillsSelected = { skills, scope ->
                            homeViewModel.updateEmptyChatTextSkills(mergeTextSkillSelection(pendingTextSkills, skills, scope))
                        },
                        onTextSkillRemoved = { skill ->
                            homeViewModel.updateEmptyChatTextSkills(pendingTextSkills.removeTextSkillSelection(skill))
                        },
                        onSendButtonClick = send@{
                            val prompt = inputState.text.toString().trim()
                            if (useCloud) {
                                if (preparing) return@send
                                val target = cloud
                                val files = selectedAttachments
                                val picks = pendingTextSkills
                                val field = cloudInput
                                preparing = true
                                scope.launch {
                                    try {
                                        val sent = session.prepareCloudTurn(context, target, prompt, files, picks.cloudCandidates()) { text, options ->
                                            prompt == field.text.toString().trim() &&
                                                files == homeViewModel.emptyChatAttachments.value &&
                                                picks == homeViewModel.emptyChatTextSkills.value &&
                                                session.startCloudChat(text, target, options, picks.filter { it.scope == TextSkillSelectionScope.SESSION })
                                        }
                                        if (sent) {
                                            files.forEach(::discardDraftFiles)
                                            homeViewModel.releaseEmptyChatDraft()
                                            field.clearText()
                                            onCloudChat()
                                        } else {
                                            Toast.makeText(context, session.state.value.note.ifBlank { "请检查账号和模型后重试" }, Toast.LENGTH_SHORT).show()
                                        }
                                    } finally {
                                        preparing = false
                                    }
                                }
                                return@send
                            }
                            if (session.state.value.cloudHome || session.state.value.accountEpoch != cloud.accountEpoch) return@send
                            val attachmentPaths = selectedAttachments.map { it.sourceFilePath }
                            if (prompt.isNotEmpty() || attachmentPaths.isNotEmpty()) {
                                if (onStartChat(prompt, attachmentPaths, pendingTextSkills)) {
                                    homeViewModel.releaseEmptyChatDraft()
                                    inputState.clearText()
                                }
                            }
                        }
                    )
                } else if (!useCloud && homeModelsState.shouldShowAddProvider()) {
                    Button(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 16.dp)
                            .height(56.dp),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                        colors = settingsButtonColors(),
                        onClick = onAddProvider
                    ) {
                        Text(text = stringResource(R.string.add_platform))
                    }
                }
            }
        }
    }

    whyHomeRecommendation?.let { rec ->
        val sourceThreadId = rec.sourceThreadId?.takeIf { id ->
            cloud.threads.any { it.id == id && !it.archived }
        }
        TaskRecommendationWhyDialog(
            recommendation = rec,
            canOpenSourceThread = sourceThreadId != null,
            onOpenSourceThread = sourceThreadId?.let { tid ->
                {
                    session.openThread(tid)
                    onCloudChat()
                }
            },
            onDismissRequest = { whyHomeRecommendation = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeRecommendationCapsule(
    recommendation: CloudTaskRecommendation,
    enabled: Boolean,
    onClick: () -> Unit,
    onWhy: () -> Unit,
    onNotInterested: () -> Unit
) {
    val colors = settingsMaterialColors()
    val visual = recommendationVisualForCategory(recommendation.category)
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        Surface(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(CircleShape)
                .combinedClickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                    onLongClick = { menuExpanded = true }
                ),
            shape = CircleShape,
            color = colors.grouped,
            border = BorderStroke(0.5.dp, colors.separatorStrong)
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    painter = painterResource(visual.icon),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = visual.tint
                )
                Text(
                    text = recommendation.title,
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.primaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.task_recommendation_add),
                    modifier = Modifier.size(18.dp),
                    tint = colors.secondaryLabel
                )
            }
        }
        TaskRecommendationContextMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            onWhyRecommended = onWhy,
            onNotInterested = onNotInterested
        )
    }
}

private fun String.toEmptyChatAdmissionCandidate(context: android.content.Context): AttachmentAdmissionCandidate {
    val mimeType = FileUtils.getMimeType(context, this)
    return AttachmentAdmissionCandidate(
        path = this,
        identity = attachmentIdentity(this),
        sizeBytes = FileUtils.getFileSize(context, this),
        isSupported = FileUtils.isSupportedAttachmentMimeType(mimeType)
    )
}
