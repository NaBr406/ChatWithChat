package cn.nabr.chatwithchat.presentation.ui.chat

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudAccountArchive
import cn.nabr.chatwithchat.data.cloud.CloudArchiveSummary
import cn.nabr.chatwithchat.data.cloud.encodeCloudArchiveText
import cn.nabr.chatwithchat.data.cloud.parseCloudArchiveText
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.textskill.PendingTextSkillSelection
import cn.nabr.chatwithchat.presentation.common.LegacyMigrationProgress
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.ui.home.ChatHistoryDrawer
import cn.nabr.chatwithchat.presentation.ui.home.CloudHistoryEntry
import cn.nabr.chatwithchat.presentation.ui.home.DeleteWarningDialog
import cn.nabr.chatwithchat.presentation.ui.home.HomeModelsState
import cn.nabr.chatwithchat.presentation.ui.home.HomeViewModel
import cn.nabr.chatwithchat.presentation.ui.home.modelsOrEmpty
import cn.nabr.chatwithchat.presentation.ui.home.shouldResetSelectionAfterDrawerTransition
import java.util.UUID
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 抽屉和它身后的聊天页在同一个窗口里，因此 IME insets 是全窗口共享的：抽屉里的搜索框弹出键盘时，
 * 聊天页若照常响应，输入框会跟着一起上浮。抽屉打开（含开合动画）期间该值为 true，聊天页据此忽略键盘。
 */
internal val LocalChatDrawerImeSuppressed = compositionLocalOf { false }

private data class PendingCloudArchiveImport(
    val archive: CloudAccountArchive,
    val summary: CloudArchiveSummary
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatShellScreen(
    homeViewModel: HomeViewModel = hiltViewModel(),
    settingOnClick: () -> Unit,
    onAboutClick: () -> Unit,
    onCloudChat: () -> Unit,
    onNewConversation: () -> Unit,
    onExistingChatClick: (ChatRoomV2) -> Unit,
    navigateToNewChat: (
        enabledPlatforms: List<String>,
        initialQuestion: String?,
        initialModel: String?,
        initialAttachmentPaths: List<String>,
        initialRequestId: Int,
        initialTextSkills: List<PendingTextSkillSelection>
    ) -> Unit,
    content: @Composable (
        openDrawer: () -> Unit,
        homeViewModel: HomeViewModel,
        startNewChat: (
            initialQuestion: String?,
            initialAttachmentPaths: List<String>,
            initialTextSkills: List<PendingTextSkillSelection>,
            preferPrimaryPlatform: Boolean
        ) -> Boolean
    ) -> Unit
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val session = MainCloudConversationHost.forApplication(context)
    val cloud by session.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val chatListState by homeViewModel.chatListState.collectAsStateWithLifecycle()
    val platformState by homeViewModel.platformState.collectAsStateWithLifecycle()
    val searchQuery by homeViewModel.searchQuery.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val materialColors = settingsMaterialColors()
    var showCloudDeleteWarning by remember { mutableStateOf(false) }
    var pendingCloudArchiveImport by remember { mutableStateOf<PendingCloudArchiveImport?>(null) }
    var pendingCloudArchiveExport by remember { mutableStateOf<String?>(null) }
    val cloudArchiveExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val text = pendingCloudArchiveExport
        pendingCloudArchiveExport = null
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                output.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("Unable to open export destination")
        }.onSuccess {
            Toast.makeText(context, context.getString(R.string.cloud_archive_exported), Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, context.getString(R.string.cloud_archive_export_failed), Toast.LENGTH_SHORT).show()
        }
    }
    val cloudArchiveImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readBytes()
                        if (bytes.size > 2_000_000) error("Cloud archive is too large")
                        bytes.toString(Charsets.UTF_8)
                    } ?: error("Unable to open archive")
                }
                val archive = parseCloudArchiveText(text)
                session.previewCloudArchive(archive) { summary ->
                    pendingCloudArchiveImport = PendingCloudArchiveImport(archive, summary)
                }
            }.onFailure {
                Toast.makeText(context, context.getString(R.string.cloud_archive_import_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }
    // 打开中、已打开、关闭中三个阶段都算抽屉持有键盘：这期间聊天页都不该跟着 IME 变形。
    val drawerImeSuppressed = drawerState.currentValue == DrawerValue.Open ||
        drawerState.targetValue == DrawerValue.Open

    fun openDrawer() {
        homeViewModel.resetDrawerSelection()
        scope.launch { drawerState.open() }
    }

    fun closeDrawer() {
        scope.launch { drawerState.close() }
    }

    fun exportCloudArchive(selectedThreadIds: Set<String>) {
        session.exportSelectedThreads(selectedThreadIds) { archive ->
            pendingCloudArchiveExport = encodeCloudArchiveText(archive)
            cloudArchiveExportLauncher.launch("cwc-cloud-archive.json")
        }
    }

    fun importCloudArchive() {
        cloudArchiveImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
    }

    fun startNewChat(
        initialQuestion: String?,
        initialAttachmentPaths: List<String>,
        initialTextSkills: List<PendingTextSkillSelection>,
        preferPrimaryPlatform: Boolean
    ): Boolean {
        val currentModelsState = homeViewModel.homeModelsState.value
        if (currentModelsState is HomeModelsState.Loading) {
            return false
        }
        val availableChatModels = currentModelsState.modelsOrEmpty()
        val lastSelectedModel = homeViewModel.lastSelectedModel.value
        val model = lastSelectedModel?.let { selectedModel ->
            availableChatModels.firstOrNull { availableModel ->
                availableModel.platformUid == selectedModel.platformUid && availableModel.modelId == selectedModel.model
            }
        } ?: availableChatModels.firstOrNull()
        if (model == null) {
            Toast.makeText(context, context.getString(R.string.empty_chat_no_platforms), Toast.LENGTH_SHORT).show()
            return false
        }

        homeViewModel.updateLastSelectedModel(model.platformUid, model.modelId, lastSelectedModel?.reasoningMode)
        closeDrawer()
        val initialRequestId = if (!initialQuestion.isNullOrBlank() || initialAttachmentPaths.isNotEmpty()) {
            newInitialRequestId()
        } else {
            0
        }
        navigateToNewChat(
            listOf(model.platformUid),
            initialQuestion,
            model.modelId,
            initialAttachmentPaths,
            initialRequestId,
            initialTextSkills
        )
        return true
    }

    LaunchedEffect(lifecycleState) {
        if (lifecycleState == Lifecycle.State.RESUMED && !chatListState.isSelectionMode && !chatListState.isSearchMode) {
            homeViewModel.fetchChats()
            homeViewModel.fetchPlatformStatus()
        }
    }

    // 抽屉每次打开都重读会话列表。会话是在首次发送时才入库的，而抽屉和聊天页在同一个 shell 里，所以
    // "发送 → 拉开抽屉"这条路上根本没有 RESUMED 事件——上面那次刷新早就过去了。不刷新就看不到刚建的
    // 会话，看不到就回不去，回不去就没法处理那一轮的工具审批。挂在 targetValue 上而不是写进
    // openDrawer()，同样是为了覆盖侧滑和返回手势触发的开合。
    LaunchedEffect(drawerState) {
        snapshotFlow { drawerState.targetValue }
            .filter { targetValue -> targetValue == DrawerValue.Open }
            .collect {
                if (!chatListState.isSelectionMode && chatListState.selectedCloudThreadIds.isEmpty() && !chatListState.isSearchMode) {
                    homeViewModel.fetchChats()
                    session.refreshDrawer()
                }
            }
    }

    // 抽屉不是独立窗口，打开它并不会让聊天输入框失焦，键盘于是赖着不走。这里在每次开合抽屉时主动收键盘；
    // 挂在 targetValue 上而不是写进 openDrawer()，是为了同样覆盖侧滑手势和返回手势触发的开合。
    LaunchedEffect(drawerState) {
        snapshotFlow { drawerState.targetValue }
            .drop(1)
            .collect {
                keyboardController?.hide()
                focusManager.clearFocus()
            }
    }

    LaunchedEffect(drawerState) {
        var wasOpenOrOpening = drawerState.currentValue == DrawerValue.Open || drawerState.targetValue == DrawerValue.Open
        snapshotFlow { drawerState.currentValue to drawerState.targetValue }
            .collect { (currentValue, targetValue) ->
                val isOpenOrOpening = currentValue == DrawerValue.Open || targetValue == DrawerValue.Open
                val isFullyClosed = currentValue == DrawerValue.Closed && targetValue == DrawerValue.Closed
                if (shouldResetSelectionAfterDrawerTransition(wasOpenOrOpening, isFullyClosed)) {
                    homeViewModel.resetDrawerSelection()
                }
                wasOpenOrOpening = if (isFullyClosed) false else wasOpenOrOpening || isOpenOrOpening
            }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                // 传 drawerState 才会走到带 DrawerPredictiveBackHandler 的那个重载：抽屉于是随返回
                // 手势缩放位移。不传的重载完全不接预见式返回，只能等松手瞬间关闭。
                drawerState = drawerState,
                drawerContainerColor = materialColors.canvas,
                drawerContentColor = materialColors.primaryLabel,
                drawerTonalElevation = 0.dp
            ) {
                // 只接多选/搜索两态，普通关抽屉交给上面的原生跟手动画。
                // 位置很关键：OnBackPressedDispatcher 是 LIFO 派发，只有组合在 ModalDrawerSheet 内部
                // 才会晚于抽屉自己的 handler 注册，从而在这两态下抢先响应。
                BackHandler(
                    enabled = chatListState.isSelectionMode ||
                        chatListState.selectedCloudThreadIds.isNotEmpty() ||
                        chatListState.isSearchMode
                ) {
                    when {
                        chatListState.isSelectionMode -> homeViewModel.disableSelectionMode()
                        chatListState.selectedCloudThreadIds.isNotEmpty() -> homeViewModel.clearCloudThreadSelection()
                        else -> homeViewModel.disableSearchMode()
                    }
                }
                ChatHistoryDrawer(
                    chatListState = chatListState,
                    platformState = platformState,
                    searchQuery = searchQuery,
                    onSearchQueryChanged = { query ->
                        if (query.isNotBlank() && !chatListState.isSearchMode) {
                            homeViewModel.enableSearchMode()
                        }
                        if (query.isBlank() && chatListState.isSearchMode) {
                            homeViewModel.disableSearchMode()
                        } else {
                            homeViewModel.updateSearchQuery(query)
                        }
                    },
                    onClearSearch = homeViewModel::disableSearchMode,
                    onNewChatClick = {
                        session.leaveConversation()
                        closeDrawer()
                        onNewConversation()
                    },
                    headerStatus = {
                        val progress = cloud.legacyProgress
                        if (cloud.legacyRetrying && progress != null) {
                            LegacyMigrationProgress(
                                progress = progress,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                title = stringResource(
                                    if (cloud.legacyPending) R.string.legacy_progress_retry else R.string.legacy_progress_active
                                )
                            )
                        }
                    },
                    cloudHistory = cloud.threads.map { thread ->
                        CloudHistoryEntry(
                            id = thread.id,
                            title = thread.title,
                            archived = thread.archived,
                            running = thread.id in cloud.runningThreadIds || (cloud.generating && cloud.conversationId == thread.id),
                            updatedAt = thread.updatedAt
                        )
                    },
                    selectedCloudThreadIds = chatListState.selectedCloudThreadIds,
                    onCloudLongClick = homeViewModel::toggleCloudThreadSelection,
                    onCloudSelected = homeViewModel::toggleCloudThreadSelection,
                    onCloudArchiveSelected = {
                        session.archiveSelectedThreads(
                            selectedThreadIds = chatListState.selectedCloudThreadIds,
                            onCompleted = { homeViewModel.clearCloudThreadSelection() },
                            onFailed = { message -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
                        )
                    },
                    onCloudRestoreSelected = {
                        session.restoreSelectedThreads(
                            selectedThreadIds = chatListState.selectedCloudThreadIds,
                            onCompleted = { homeViewModel.clearCloudThreadSelection() },
                            onFailed = { message -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
                        )
                    },
                    onCloudDeleteSelected = { showCloudDeleteWarning = true },
                    onCloudExportSelected = { exportCloudArchive(chatListState.selectedCloudThreadIds) },
                    onCloudImport = ::importCloudArchive,
                    cloudActionsAvailable = cloud.connected,
                    cloudDeleteAvailable = cloud.deleteAvailable != false,
                    onCloudClick = open@{ id ->
                        val current = session.state.value
                        if ((!current.connected && !current.cacheHydrated) || current.accountEpoch != cloud.accountEpoch || current.threads.none { it.id == id }) return@open
                        if (current.accountBusy) {
                            Toast.makeText(context, "请等待当前账号操作结束", Toast.LENGTH_SHORT).show()
                            return@open
                        }
                        closeDrawer()
                        session.selectCloud()
                        if (current.conversationId != id || (!current.snapshotFresh && current.connected && !current.generating && !current.unresolved)) {
                            session.openThread(id)
                        }
                        onCloudChat()
                    },
                    onChatClick = { chatRoom ->
                        closeDrawer()
                        onExistingChatClick(chatRoom)
                    },
                    onChatLongClick = { index ->
                        homeViewModel.enableSelectionMode()
                        homeViewModel.selectChat(index)
                    },
                    onChatSelected = homeViewModel::selectChat,
                    onCloseSelection = {
                        homeViewModel.disableSelectionMode()
                        homeViewModel.clearCloudThreadSelection()
                    },
                    onDuplicateSelected = {
                        homeViewModel.duplicateSelectedChat()
                        Toast.makeText(context, context.getString(R.string.duplicated_chat), Toast.LENGTH_SHORT).show()
                    },
                    onDeleteSelected = homeViewModel::openDeleteWarningDialog,
                    onSettingsClick = {
                        closeDrawer()
                        settingOnClick()
                    },
                    onAboutClick = {
                        closeDrawer()
                        onAboutClick()
                    }
                )
            }
        }
    ) {
        CompositionLocalProvider(LocalChatDrawerImeSuppressed provides drawerImeSuppressed) {
            Box(
                // 抽屉持有键盘时把 IME insets 就地消费掉，聊天页里的 imePadding() 于是解析为 0，
                // 输入框不再跟着抽屉的搜索键盘上浮。
                modifier = if (drawerImeSuppressed) {
                    Modifier
                        .fillMaxSize()
                        .consumeWindowInsets(WindowInsets.ime)
                } else {
                    Modifier.fillMaxSize()
                }
            ) {
                content(
                    ::openDrawer,
                    homeViewModel,
                    ::startNewChat
                )
            }
        }
    }

    if (chatListState.showDeleteWarningDialog) {
        DeleteWarningDialog(
            selectedCount = chatListState.selectedChats.count { it },
            onDismissRequest = homeViewModel::closeDeleteWarningDialog,
            onConfirm = {
                val deletedChatRoomCount = chatListState.selectedChats.count { it }
                homeViewModel.deleteSelectedChats()
                Toast.makeText(context, context.getString(R.string.deleted_chats, deletedChatRoomCount), Toast.LENGTH_SHORT).show()
                homeViewModel.closeDeleteWarningDialog()
            }
        )
    }

    pendingCloudArchiveImport?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingCloudArchiveImport = null },
            title = { Text(stringResource(R.string.cloud_archive_import_preview_title)) },
            text = {
                Text(
                    buildString {
                        append(context.getString(R.string.cloud_archive_import_preview_summary, pending.summary.threads, pending.summary.runs))
                        if (pending.summary.alreadyImported) {
                            append("\n")
                            append(context.getString(R.string.cloud_archive_import_already_imported))
                        }
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingCloudArchiveImport = null
                    session.importCloudArchive(pending.archive)
                }) {
                    Text(stringResource(R.string.cloud_archive_import_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCloudArchiveImport = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showCloudDeleteWarning) {
        val selectedIds = chatListState.selectedCloudThreadIds
        DeleteWarningDialog(
            selectedCount = selectedIds.size,
            onDismissRequest = { showCloudDeleteWarning = false },
            onConfirm = {
                showCloudDeleteWarning = false
                session.deleteSelectedThreads(
                    selectedThreadIds = selectedIds,
                    onCompleted = { deletedCount ->
                        homeViewModel.clearCloudThreadSelection()
                        Toast.makeText(context, context.getString(R.string.deleted_chats, deletedCount), Toast.LENGTH_SHORT).show()
                    },
                    onFailed = { message ->
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                )
            }
        )
    }
}

internal fun newInitialRequestId(): Int {
    val hash = UUID.randomUUID().hashCode()
    return if (hash < 0) hash else -hash.coerceAtLeast(1)
}
