package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudScheduledTask
import cn.nabr.chatwithchat.data.cloud.CloudScheduledTaskExecution
import cn.nabr.chatwithchat.data.cloud.CloudTaskRecommendation
import cn.nabr.chatwithchat.data.cloud.onDevice
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.data.schedule.ChatTaskStore
import cn.nabr.chatwithchat.data.schedule.ScheduleSpec
import cn.nabr.chatwithchat.data.schedule.parseChatTaskSchedule
import cn.nabr.chatwithchat.presentation.common.AppleBlue
import cn.nabr.chatwithchat.presentation.common.AppleOrange
import cn.nabr.chatwithchat.presentation.common.ApplePurple
import cn.nabr.chatwithchat.presentation.common.AppleTeal
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.OverflowMenuButton
import cn.nabr.chatwithchat.presentation.common.OverflowMenuDivider
import cn.nabr.chatwithchat.presentation.common.OverflowMenuItem
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.ui.chat.ChatTasksViewModel
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import cn.nabr.chatwithchat.presentation.ui.chat.TaskEditErrors
import cn.nabr.chatwithchat.presentation.ui.chat.scheduledTimeSummary
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import kotlinx.coroutines.launch

@Composable
internal fun ScheduledTasksScreen(
    onBack: () -> Unit,
    openNewChat: () -> Unit,
    openChat: (Int) -> Unit,
    openCloudChat: () -> Unit = {},
    onOpenCloudTaskCreate: () -> Unit,
    onOpenCloudRecommendationCreate: (String) -> Unit = {},
    onOpenCloudTaskDetail: (String) -> Unit,
    onOpenCloudTaskEditor: (String) -> Unit,
    onOpenLocalTaskDetail: (String) -> Unit,
    onOpenLocalTaskEditor: (String) -> Unit,
    onOpenModelManagement: () -> Unit = {},
    viewModel: ChatTasksViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val session = remember(context) { MainCloudConversationHost.forApplication(context) }
    val cloudState by session.state.collectAsStateWithLifecycle()
    val availableCloudThreads = remember(cloudState.threads) { cloudState.threads.filterNot { it.archived } }
    val localTasks by remember(viewModel) { viewModel.observe(null) }.collectAsStateWithLifecycle(emptyList())
    val unreadTaskIds by viewModel.unreadTaskIds.collectAsStateWithLifecycle()
    val colors = settingsMaterialColors()
    val backdrop = rememberLayerBackdrop()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var filter by rememberSaveable { mutableStateOf(TaskFilter.Enabled) }
    var deleteLocalTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteCloudTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var whyRecommendation by remember { mutableStateOf<CloudTaskRecommendation?>(null) }
    var confirmEnableRecommendations by remember { mutableStateOf(false) }

    var cloudLoadError by remember { mutableStateOf<String?>(null) }
    var cloudReloadTrigger by remember { mutableIntStateOf(0) }

    val cloudTasks = cloudState.cloudScheduledTasks
    val recSettings = cloudState.taskRecommendationSettings
    val personalizedRecommendations = remember(
        cloudState.connected,
        cloudState.taskRecommendationsAvailable,
        recSettings?.enabled,
        cloudState.taskRecommendations
    ) {
        if (cloudState.connected && cloudState.taskRecommendationsAvailable && recSettings?.enabled == true) {
            cloudState.taskRecommendations.take(3)
        } else {
            emptyList()
        }
    }

    fun showMessage(text: String) {
        scope.launch { snackbarHostState.showSnackbar(text) }
    }

    LaunchedEffect(cloudState.connected, cloudState.accountEpoch, cloudReloadTrigger) {
        if (!cloudState.connected) {
            cloudLoadError = null
            deleteCloudTaskId = null
            return@LaunchedEffect
        }
        runCatching { session.listScheduledTasks() }
            .onSuccess {
                cloudLoadError = null
            }
            .onFailure {
                cloudLoadError = context.getString(R.string.cloud_task_load_failed)
            }
    }

    LaunchedEffect(cloudState.connected, cloudState.accountEpoch, cloudState.taskRecommendationsAvailable) {
        if (cloudState.connected && cloudState.taskRecommendationsAvailable) {
            // Best-effort non-blocking load; failures must never put ScheduledTasksScreen into error state.
            runCatching { session.loadTaskRecommendations(trigger = true) }
        }
    }

    LaunchedEffect(cloudState.connected, cloudState.accountEpoch, cloudState.threadsLoaded) {
        if (cloudState.connected && !cloudState.threadsLoaded) {
            session.refreshDrawer()
        }
    }

    val localById = remember(localTasks) { localTasks.associateBy { it.taskId } }
    val visibleCloudTasks = remember(cloudTasks, filter, cloudState.connected) {
        if (!cloudState.connected) emptyList() else cloudTasks.filter { cloudScheduledTaskFilter(it) == filter }
    }
    val nonDuplicateLocalTasks = remember(localTasks, cloudTasks, cloudState.connected) {
        filterNonDuplicateLocalTasks(localTasks, cloudTasks, cloudState.connected)
    }
    val localTasksByFilter = remember(nonDuplicateLocalTasks) {
        nonDuplicateLocalTasks.map { task -> TaskListEntry(task) }.groupBy { it.filter }
    }
    val visibleLocalTasks = localTasksByFilter[filter].orEmpty()
    TaskEditErrors(viewModel)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                SettingsTopAppBar(
                    title = stringResource(R.string.scheduled_tasks),
                    onNavigationClick = onBack,
                    actions = {
                        if (cloudState.connected && cloudState.taskRecommendationsAvailable) {
                            OverflowMenuButton(stringResource(R.string.task_recommendation_settings_title)) { dismiss ->
                                val enabled = recSettings?.enabled == true
                                if (enabled) {
                                    OverflowMenuItem(R.string.task_recommendation_refresh, Icons.Outlined.Refresh) {
                                        dismiss()
                                        scope.launch {
                                            runCatching { session.refreshTaskRecommendations(ZoneId.systemDefault().id) }
                                                .onSuccess { reply ->
                                                    val msgRes = when (reply.status) {
                                                        "started" -> R.string.task_recommendation_refresh_started
                                                        "already_running" -> R.string.task_recommendation_refresh_busy
                                                        else -> R.string.task_recommendation_refresh_cooldown
                                                    }
                                                    showMessage(context.getString(msgRes))
                                                }
                                                .onFailure {
                                                    showMessage(context.getString(R.string.task_recommendation_settings_failed))
                                                }
                                        }
                                    }
                                }
                                OverflowMenuItem(R.string.task_recommendation_settings_title, Icons.Outlined.Tune) {
                                    dismiss()
                                    val current = recSettings
                                    if (current == null || !current.enabled) {
                                        val hasCloudModel = current?.hasAvailableModel == true ||
                                            cloudState.cloudModels.any { !it.onDevice }
                                        if (!hasCloudModel) {
                                            showMessage(context.getString(R.string.task_recommendation_need_cloud_model))
                                            onOpenModelManagement()
                                        } else {
                                            confirmEnableRecommendations = true
                                        }
                                    } else {
                                        onOpenModelManagement()
                                    }
                                }
                            }
                        }
                    }
                )
                TaskFilters(filter, backdrop) { filter = it }
            }
        },
        floatingActionButton = {
            SettingsGlassFab(
                backdrop = backdrop,
                label = stringResource(R.string.task_create),
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                onClick = {
                    when (resolveScheduledTaskAddAction(cloudState.connected, availableCloudThreads.isNotEmpty())) {
                        ScheduledTaskAddAction.OPEN_LOCAL_CHAT -> openNewChat()
                        ScheduledTaskAddAction.OPEN_CLOUD_CREATE -> onOpenCloudTaskCreate()
                        ScheduledTaskAddAction.REQUIRE_CLOUD_THREAD -> {
                            showMessage(context.getString(R.string.cloud_task_no_thread))
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop).settingsCanvasBackground()) {
            key(filter) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
                    contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    cloudLoadError?.let { errorMessage ->
                        item(key = "cloud-load-error") {
                            CloudTaskLoadErrorCard(
                                message = errorMessage,
                                onRetry = { cloudReloadTrigger++ }
                            )
                        }
                    }
                    val attentionTasks = localTasks.filter { it.taskId in unreadTaskIds }
                    if (attentionTasks.isNotEmpty()) {
                        item(key = "attention-banner") {
                            ScheduledTaskAttentionBanner(
                                tasks = attentionTasks,
                                onOpen = { task ->
                                    viewModel.markAttentionRead(task.taskId)
                                    val cloudMatch = cloudTasks.firstOrNull { it.id == task.taskId }
                                    if (cloudState.connected && cloudMatch != null) {
                                        onOpenCloudTaskDetail(cloudMatch.id)
                                    } else {
                                        onOpenLocalTaskDetail(task.taskId)
                                    }
                                }
                            )
                        }
                    }
                    if (visibleCloudTasks.isEmpty() && visibleLocalTasks.isEmpty() && cloudLoadError == null) {
                        item(key = "empty-state") {
                            Text(
                                text = stringResource(filter.emptyLabel),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryLabel
                            )
                        }
                    }
                    items(visibleCloudTasks, key = { "cloud:${it.id}" }) { task ->
                        val localMatch = localById[task.id]
                        CloudScheduledTaskCard(
                            task = task,
                            localMatch = localMatch,
                            filter = filter,
                            onDetail = { onOpenCloudTaskDetail(task.id) },
                            onEdit = { onOpenCloudTaskEditor(task.id) },
                            onDelete = { deleteCloudTaskId = task.id },
                            onToggle = {
                                scope.launch {
                                    runCatching { session.toggleScheduledTask(task, !task.enabled) }
                                        .onFailure {
                                            showMessage(it.localizedMessage ?: context.getString(R.string.cloud_task_update_failed))
                                        }
                                }
                            },
                            onRunNow = {
                                scope.launch {
                                    runCatching { session.runScheduledTask(task) }
                                        .onSuccess {
                                            showMessage(context.getString(R.string.cloud_task_run_started))
                                        }
                                        .onFailure {
                                            showMessage(it.localizedMessage ?: context.getString(R.string.cloud_task_run_failed))
                                        }
                                }
                            },
                            openChat = openChat
                        )
                    }
                    items(visibleLocalTasks, key = { "local:${it.task.taskId}" }) { entry ->
                        ScheduledTaskCard(
                            entry = entry,
                            onDetail = { onOpenLocalTaskDetail(entry.task.taskId) },
                            onEdit = { onOpenLocalTaskEditor(entry.task.taskId) },
                            onDelete = { deleteLocalTaskId = entry.task.taskId },
                            onToggle = { viewModel.toggle(entry.task) },
                            openChat = openChat
                        )
                    }
                    if (filter == TaskFilter.Enabled) {
                        if (personalizedRecommendations.isNotEmpty()) {
                            item(key = "personalized-recommendations-header") {
                                Text(
                                    text = stringResource(R.string.task_recommendations_for_you),
                                    modifier = Modifier.padding(start = 8.dp, top = 16.dp).semantics { heading() },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.secondaryLabel
                                )
                            }
                            items(personalizedRecommendations, key = { "rec:${it.id}" }) { rec ->
                                PersonalizedRecommendationCard(
                                    recommendation = rec,
                                    onAdd = { onOpenCloudRecommendationCreate(rec.id) },
                                    onWhy = { whyRecommendation = rec },
                                    onDismiss = {
                                        scope.launch {
                                            runCatching { session.dismissTaskRecommendation(rec.id) }
                                                .onSuccess { dismissed ->
                                                    if (dismissed) {
                                                        showMessage(context.getString(R.string.task_recommendation_dismissed))
                                                    }
                                                }
                                        }
                                    }
                                )
                            }
                        } else {
                            item(key = "templates-header") {
                                Text(
                                    text = stringResource(R.string.task_recommendations_templates),
                                    modifier = Modifier.padding(start = 8.dp, top = 16.dp).semantics { heading() },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.secondaryLabel
                                )
                            }
                            items(TaskRecommendation.entries, key = { it.name }) { recommendation ->
                                TaskListCard(
                                    title = stringResource(recommendation.title),
                                    icon = recommendation.icon,
                                    iconTint = recommendation.tint
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val pendingDeleteLocal = localTasks.firstOrNull { it.taskId == deleteLocalTaskId }
    if (pendingDeleteLocal != null) {
        HigActionDialog(
            title = stringResource(R.string.task_delete, pendingDeleteLocal.title),
            message = null,
            primaryActionLabel = stringResource(R.string.delete),
            primaryActionColor = MaterialTheme.colorScheme.error,
            onPrimaryAction = {
                viewModel.delete(pendingDeleteLocal)
                deleteLocalTaskId = null
            },
            onDismissRequest = { deleteLocalTaskId = null },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { deleteLocalTaskId = null }
        )
    }

    val pendingDeleteCloud = cloudTasks.firstOrNull { it.id == deleteCloudTaskId }
    if (pendingDeleteCloud != null && cloudState.connected) {
        val localMatch = localById[pendingDeleteCloud.id]
        val displayTitle = cloudScheduledTaskDisplayTitle(pendingDeleteCloud, localMatch)
        HigActionDialog(
            title = stringResource(R.string.task_delete, displayTitle),
            message = null,
            primaryActionLabel = stringResource(R.string.delete),
            primaryActionColor = MaterialTheme.colorScheme.error,
            onPrimaryAction = {
                scope.launch {
                    runCatching { session.deleteScheduledTask(pendingDeleteCloud) }
                        .onSuccess { deleted ->
                            if (deleted && localMatch != null) {
                                viewModel.removeSyncedMirror(pendingDeleteCloud.id)
                            }
                            deleteCloudTaskId = null
                        }
                        .onFailure {
                            showMessage(it.localizedMessage ?: context.getString(R.string.cloud_task_delete_failed))
                            deleteCloudTaskId = null
                        }
                }
            },
            onDismissRequest = { deleteCloudTaskId = null },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { deleteCloudTaskId = null }
        )
    }

    whyRecommendation?.let { rec ->
        val sourceThreadId = rec.sourceThreadId?.takeIf { id -> availableCloudThreads.any { it.id == id } }
        TaskRecommendationWhyDialog(
            recommendation = rec,
            canOpenSourceThread = sourceThreadId != null,
            onOpenSourceThread = sourceThreadId?.let { tid ->
                {
                    session.openThread(tid)
                    openCloudChat()
                }
            },
            onDismissRequest = { whyRecommendation = null }
        )
    }

    if (confirmEnableRecommendations) {
        val current = recSettings
        HigActionDialog(
            title = stringResource(R.string.task_recommendation_enable_title),
            message = stringResource(R.string.task_recommendation_enable_notice),
            primaryActionLabel = stringResource(R.string.confirm),
            onPrimaryAction = {
                confirmEnableRecommendations = false
                scope.launch {
                    val fallbackModelId = if (current?.hasAvailableModel == true) {
                        null
                    } else {
                        cloudState.cloudModels.firstOrNull { !it.onDevice }?.id
                    }
                    runCatching {
                        session.updateTaskRecommendationSettings(
                            expectedRevision = current?.revision ?: 0,
                            enabled = true,
                            modelConfigId = fallbackModelId,
                            includeModelConfigId = fallbackModelId != null,
                            timezone = ZoneId.systemDefault().id
                        )
                    }.onSuccess {
                        showMessage(context.getString(R.string.task_recommendation_settings_updated))
                    }.onFailure {
                        showMessage(context.getString(R.string.task_recommendation_settings_failed))
                    }
                }
            },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { confirmEnableRecommendations = false },
            onDismissRequest = { confirmEnableRecommendations = false }
        )
    }
}

internal enum class ScheduledTaskAddAction {
    OPEN_LOCAL_CHAT,
    OPEN_CLOUD_CREATE,
    REQUIRE_CLOUD_THREAD
}

internal fun resolveScheduledTaskAddAction(
    cloudConnected: Boolean,
    hasCloudThreads: Boolean
): ScheduledTaskAddAction = when {
    !cloudConnected -> ScheduledTaskAddAction.OPEN_LOCAL_CHAT
    hasCloudThreads -> ScheduledTaskAddAction.OPEN_CLOUD_CREATE
    else -> ScheduledTaskAddAction.REQUIRE_CLOUD_THREAD
}

internal enum class CloudTaskCapabilityLoadState { IDLE, LOADING, LOADED, FAILED }

internal fun cloudScheduledTaskCreateAllowed(
    prompt: String,
    threadId: String?,
    state: CloudTaskCapabilityLoadState
): Boolean = prompt.isNotBlank() && threadId != null && state == CloudTaskCapabilityLoadState.LOADED

internal fun cloudScheduledTaskFilter(task: CloudScheduledTask): TaskFilter {
    val state = cloudScheduledTaskState(task)
    return when {
        task.enabled -> TaskFilter.Enabled
        !task.enabled && task.nextRunAt == null && state == CloudScheduledTaskState.SUCCEEDED -> TaskFilter.Completed
        else -> TaskFilter.Paused
    }
}

internal fun filterNonDuplicateLocalTasks(
    localTasks: List<ChatScheduledTask>,
    cloudTasks: List<CloudScheduledTask>,
    cloudConnected: Boolean
): List<ChatScheduledTask> {
    if (!cloudConnected || cloudTasks.isEmpty()) return localTasks
    val cloudTaskIds = cloudTasks.mapTo(HashSet()) { it.id }
    return localTasks.filterNot { it.taskId in cloudTaskIds }
}

internal fun cloudScheduledTaskDisplayTitle(
    task: CloudScheduledTask,
    localMatch: ChatScheduledTask?
): String = localMatch?.title?.takeIf { it.isNotBlank() } ?: task.prompt

internal sealed interface CloudScheduleCadence {
    data object Once : CloudScheduleCadence
    data object Daily : CloudScheduleCadence
    data class Weekly(val dayOfWeek: DayOfWeek) : CloudScheduleCadence
    data class IntervalMinutes(val minutes: Int) : CloudScheduleCadence
    data class Raw(val value: String) : CloudScheduleCadence
}

internal fun parseCloudScheduleCadence(schedule: String, timezone: String): CloudScheduleCadence {
    val trimmed = schedule.trim()
    val zone = runCatching { ZoneId.of(timezone) }.getOrElse { ZoneId.systemDefault() }
    val localSpec = runCatching { parseChatTaskSchedule(trimmed, zone) }.getOrNull()
    if (localSpec != null) {
        return when (localSpec) {
            is ScheduleSpec.OneShotAt -> CloudScheduleCadence.Once
            is ScheduleSpec.DailyLocalTime -> CloudScheduleCadence.Daily
            is ScheduleSpec.WeeklyLocalTime -> CloudScheduleCadence.Weekly(localSpec.dayOfWeek)
            is ScheduleSpec.Interval -> CloudScheduleCadence.IntervalMinutes((localSpec.everySeconds / 60).toInt().coerceAtLeast(1))
            is ScheduleSpec.CronExpression -> CloudScheduleCadence.Raw(trimmed)
        }
    }
    if (trimmed.equals("@once", ignoreCase = true)) return CloudScheduleCadence.Once
    val everyMatch = Regex("^@every\\s+(\\d+)\\s*([smhd])$", RegexOption.IGNORE_CASE).matchEntire(trimmed)
    if (everyMatch != null) {
        val amount = everyMatch.groupValues[1].toLongOrNull()
        val unit = everyMatch.groupValues[2].lowercase()
        if (amount != null && amount > 0) {
            return when {
                unit == "d" && amount == 1L -> CloudScheduleCadence.Daily
                unit == "h" && amount == 24L -> CloudScheduleCadence.Daily
                unit == "d" -> CloudScheduleCadence.IntervalMinutes((amount * 24 * 60).toInt())
                unit == "h" -> CloudScheduleCadence.IntervalMinutes((amount * 60).toInt())
                unit == "m" -> CloudScheduleCadence.IntervalMinutes(amount.toInt())
                unit == "s" && amount >= 60 && amount % 60 == 0L -> CloudScheduleCadence.IntervalMinutes((amount / 60).toInt())
                else -> CloudScheduleCadence.Raw(trimmed)
            }
        }
    }
    return CloudScheduleCadence.Raw(trimmed)
}

@Composable
private fun CloudTaskLoadErrorCard(
    message: String,
    onRetry: () -> Unit
) {
    SettingsMaterialGroup(showBorder = true) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            TextButton(
                onClick = onRetry,
                colors = settingsTextButtonColors()
            ) {
                Text(stringResource(R.string.retry))
            }
        }
    }
}

@Composable
private fun CloudScheduledTaskCard(
    task: CloudScheduledTask,
    localMatch: ChatScheduledTask?,
    filter: TaskFilter,
    onDetail: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggle: () -> Unit,
    onRunNow: () -> Unit,
    openChat: (Int) -> Unit
) {
    val displayTitle = cloudScheduledTaskDisplayTitle(task, localMatch)
    val subtitle = cloudTaskCardSubtitle(task, filter)
    TaskListCard(
        title = displayTitle,
        subtitle = subtitle,
        icon = R.drawable.ic_settings_scheduled,
        iconTint = AppleOrange,
        onClick = onDetail,
        trailing = {
            OverflowMenuButton(stringResource(R.string.task_actions, displayTitle)) { dismiss ->
                OverflowMenuItem(R.string.cloud_task_run_now, Icons.Rounded.PlayArrow) {
                    dismiss()
                    onRunNow()
                }
                OverflowMenuItem(R.string.task_menu_edit, Icons.Outlined.Edit) {
                    dismiss()
                    onEdit()
                }
                OverflowMenuItem(R.string.cloud_task_history, Icons.Outlined.History) {
                    dismiss()
                    onDetail()
                }
                if (localMatch?.chatId != null) {
                    OverflowMenuItem(R.string.task_open_chat, Icons.Outlined.ChatBubbleOutline) {
                        dismiss()
                        openChat(localMatch.chatId)
                    }
                }
                OverflowMenuDivider()
                if (filter != TaskFilter.Completed) {
                    OverflowMenuItem(
                        label = if (task.enabled) R.string.task_menu_pause else R.string.task_menu_resume,
                        icon = if (task.enabled) Icons.Outlined.Pause else Icons.Rounded.PlayArrow
                    ) {
                        dismiss()
                        onToggle()
                    }
                }
                OverflowMenuItem(R.string.task_menu_delete, Icons.Outlined.DeleteOutline, isDestructive = true) {
                    dismiss()
                    onDelete()
                }
            }
        }
    )
}

@Composable
private fun cloudTaskCardSubtitle(task: CloudScheduledTask, filter: TaskFilter): String {
    val cadence = cloudTaskCadenceLabel(task.schedule, task.timezone)
    val cloudLabel = stringResource(R.string.cloud_source)
    val state = cloudScheduledTaskState(task)
    val safeZoneId = remember(task.timezone) {
        runCatching { ZoneId.of(task.timezone).id }.getOrElse { ZoneId.systemDefault().id }
    }
    val nextRunEpoch = remember(task.nextRunAt) {
        task.nextRunAt?.let { raw -> runCatching { Instant.parse(raw).epochSecond }.getOrNull() }
    }
    val primary = when {
        state == CloudScheduledTaskState.RUNNING -> {
            stringResource(R.string.task_summary_with_cadence, stringResource(R.string.cloud_task_status_running), cadence)
        }
        state == CloudScheduledTaskState.FAILED -> {
            stringResource(R.string.task_summary_with_cadence, stringResource(R.string.cloud_task_status_failed), cadence)
        }
        filter == TaskFilter.Enabled && nextRunEpoch != null -> {
            stringResource(R.string.task_summary_with_cadence, scheduledTimeSummary(nextRunEpoch, safeZoneId), cadence)
        }
        filter == TaskFilter.Completed -> {
            stringResource(R.string.cloud_task_status_succeeded)
        }
        else -> cadence
    }
    return stringResource(R.string.task_summary_with_cadence, primary, cloudLabel)
}

@Composable
private fun cloudTaskCadenceLabel(schedule: String, timezone: String): String =
    when (val cadence = parseCloudScheduleCadence(schedule, timezone)) {
        CloudScheduleCadence.Once -> stringResource(R.string.task_cadence_once)
        CloudScheduleCadence.Daily -> stringResource(R.string.task_cadence_daily)
        is CloudScheduleCadence.Weekly -> stringResource(
            R.string.task_cadence_weekly,
            cadence.dayOfWeek.getDisplayName(TextStyle.FULL, LocalConfiguration.current.locales[0])
        )
        is CloudScheduleCadence.IntervalMinutes -> pluralStringResource(
            R.plurals.task_cadence_interval,
            cadence.minutes,
            cadence.minutes
        )
        is CloudScheduleCadence.Raw -> cadence.value.ifBlank { stringResource(R.string.task_schedule) }
    }

internal enum class CloudScheduledTaskState {
    RUNNING,
    FAILED,
    SUCCEEDED,
    CANCELLED,
    ENABLED,
    PAUSED
}

@StringRes
internal fun cloudScheduledTaskStateLabel(state: CloudScheduledTaskState): Int = when (state) {
    CloudScheduledTaskState.RUNNING -> R.string.cloud_task_status_running
    CloudScheduledTaskState.FAILED -> R.string.cloud_task_status_failed
    CloudScheduledTaskState.SUCCEEDED -> R.string.cloud_task_status_succeeded
    CloudScheduledTaskState.CANCELLED -> R.string.cloud_task_status_cancelled
    CloudScheduledTaskState.ENABLED -> R.string.task_filter_enabled
    CloudScheduledTaskState.PAUSED -> R.string.task_filter_paused
}

internal data class CloudScheduledTaskTimes(val next: String?, val last: String?)

internal fun cloudScheduledTaskExecutionSummary(
    execution: CloudScheduledTaskExecution,
    zone: ZoneId = ZoneId.systemDefault()
): String {
    fun format(raw: String?): String? = raw?.let {
        runCatching { Instant.parse(it).atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) }
            .getOrDefault(it)
    }

    val header = listOfNotNull(
        execution.status,
        format(execution.scheduledAt),
        execution.startedAt?.let { "开始 ${format(it)}" },
        execution.finishedAt?.let { "结束 ${format(it)}" },
        execution.runId?.let { "Run $it" }
    ).joinToString(" · ")
    val detail = execution.error?.takeIf { it.isNotBlank() } ?: execution.resultText.takeIf { it.isNotBlank() }
    return listOfNotNull(header.takeIf { it.isNotBlank() }, detail?.take(300)).joinToString("\n")
}

internal fun cloudScheduledTaskState(task: CloudScheduledTask): CloudScheduledTaskState = when (task.status.lowercase()) {
    "queued", "running" -> CloudScheduledTaskState.RUNNING
    "failed" -> CloudScheduledTaskState.FAILED
    "succeeded", "completed" -> CloudScheduledTaskState.SUCCEEDED
    "cancelled" -> CloudScheduledTaskState.CANCELLED
    else -> if (task.enabled) CloudScheduledTaskState.ENABLED else CloudScheduledTaskState.PAUSED
}

internal fun cloudScheduledTaskTimes(task: CloudScheduledTask, zone: ZoneId = ZoneId.systemDefault()): CloudScheduledTaskTimes {
    fun format(value: String?): String? = value?.let { raw ->
        runCatching { Instant.parse(raw).atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) }.getOrDefault(raw)
    }
    return CloudScheduledTaskTimes(format(task.nextRunAt), format(task.lastRunAt))
}

@Composable
private fun TaskFilters(selected: TaskFilter, backdrop: LayerBackdrop, onSelect: (TaskFilter) -> Unit) {
    val colors = settingsMaterialColors()
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        TaskFilter.entries.forEach { filter ->
            val isSelected = filter == selected
            Box(
                modifier = Modifier
                    .settingsLiquidGlass(backdrop, emphasized = isSelected)
                    .clip(CircleShape)
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(filter) })
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(filter.label),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) colors.primaryLabel else colors.secondaryLabel
                )
            }
        }
    }
}

@Composable
private fun ScheduledTaskCard(
    entry: TaskListEntry,
    onDetail: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggle: () -> Unit,
    openChat: (Int) -> Unit
) {
    val task = entry.task
    val cadence = taskCadence(entry.schedule)
    val subtitle = when (entry.filter) {
        TaskFilter.Enabled -> task.nextRunAt?.let {
            stringResource(R.string.task_summary_with_cadence, scheduledTimeSummary(it, task.zoneId), cadence)
        } ?: cadence
        TaskFilter.Paused -> if (task.chatId == null) stringResource(R.string.task_chat_deleted) else cadence
        TaskFilter.Completed -> task.lastStatus ?: cadence
    }
    TaskListCard(
        title = task.title,
        subtitle = subtitle,
        icon = R.drawable.ic_settings_scheduled,
        iconTint = AppleOrange,
        onClick = onDetail,
        trailing = {
            OverflowMenuButton(stringResource(R.string.task_actions, task.title)) { dismiss ->
                if (task.chatId != null) {
                    OverflowMenuItem(R.string.task_menu_edit, Icons.Outlined.Edit) {
                        dismiss()
                        onEdit()
                    }
                    OverflowMenuItem(R.string.task_open_chat, Icons.Outlined.ChatBubbleOutline) {
                        dismiss()
                        openChat(task.chatId)
                    }
                    OverflowMenuDivider()
                    if (entry.filter != TaskFilter.Completed) {
                        OverflowMenuItem(
                            label = if (task.enabled) R.string.task_menu_pause else R.string.task_menu_resume,
                            icon = if (task.enabled) Icons.Outlined.Pause else Icons.Rounded.PlayArrow
                        ) {
                            dismiss()
                            onToggle()
                        }
                    }
                }
                OverflowMenuItem(R.string.task_menu_delete, Icons.Outlined.DeleteOutline, isDestructive = true) {
                    dismiss()
                    onDelete()
                }
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PersonalizedRecommendationCard(
    recommendation: CloudTaskRecommendation,
    onAdd: () -> Unit,
    onWhy: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = settingsMaterialColors()
    val visual = recommendationVisualForCategory(recommendation.category)
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = colors.grouped,
            border = BorderStroke(0.5.dp, colors.separatorStrong)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .combinedClickable(
                            role = Role.Button,
                            onClick = onAdd,
                            onLongClick = { menuExpanded = true }
                        )
                        .heightIn(min = 68.dp)
                        .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(visual.tint.copy(alpha = 0.13f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painterResource(visual.icon),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = visual.tint
                        )
                    }
                    Text(
                        text = recommendation.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.primaryLabel,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onAdd,
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.task_recommendation_add),
                        tint = colors.secondaryLabel
                    )
                }
            }
        }
        TaskRecommendationContextMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            onWhyRecommended = onWhy,
            onNotInterested = onDismiss
        )
    }
}

@Composable
private fun TaskListCard(
    title: String,
    @DrawableRes icon: Int,
    iconTint: Color,
    onClick: (() -> Unit)? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val colors = settingsMaterialColors()
    val clickModifier = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.grouped,
        border = BorderStroke(0.5.dp, colors.separatorStrong)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .then(clickModifier)
                    .heightIn(min = if (subtitle != null) 76.dp else 68.dp)
                    .padding(start = 16.dp, end = if (trailing == null) 16.dp else 4.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier.size(36.dp).background(iconTint.copy(alpha = 0.13f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp), tint = iconTint)
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.primaryLabel,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (trailing != null) Box(Modifier.padding(end = 4.dp)) { trailing() }
        }
    }
}

@Composable
private fun taskCadence(schedule: ScheduleSpec?): String = when (schedule) {
    is ScheduleSpec.OneShotAt -> stringResource(R.string.task_cadence_once)
    is ScheduleSpec.DailyLocalTime -> stringResource(R.string.task_cadence_daily)
    is ScheduleSpec.WeeklyLocalTime -> stringResource(
        R.string.task_cadence_weekly,
        schedule.dayOfWeek.getDisplayName(TextStyle.FULL, LocalConfiguration.current.locales[0])
    )
    is ScheduleSpec.Interval -> {
        val minutes = (schedule.everySeconds / 60).toInt()
        pluralStringResource(R.plurals.task_cadence_interval, minutes, minutes)
    }
    else -> stringResource(R.string.task_schedule)
}

@Composable
private fun ScheduledTaskAttentionBanner(
    tasks: List<ChatScheduledTask>,
    onOpen: (ChatScheduledTask) -> Unit
) {
    val colors = settingsMaterialColors()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(R.string.scheduled_task_attention_title),
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = stringResource(R.string.scheduled_task_attention_count, tasks.size),
                style = MaterialTheme.typography.bodySmall
            )
            tasks.take(3).forEach { task ->
                Text(
                    text = task.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpen(task) }
                        .padding(vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.primaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = stringResource(R.string.scheduled_task_attention_hint),
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

internal class TaskListEntry(val task: ChatScheduledTask) {
    val schedule = runCatching { parseChatTaskSchedule(task.schedule, ZoneId.of(task.zoneId)) }.getOrNull()
    val filter = when {
        task.chatId != null && task.enabled -> TaskFilter.Enabled
        schedule is ScheduleSpec.OneShotAt && task.nextRunAt == null &&
            task.lastRunAt == schedule.runAtEpochSeconds && task.lastStatus != null &&
            task.lastStatus != ChatTaskStore.RUNNING -> TaskFilter.Completed
        else -> TaskFilter.Paused
    }
}

internal enum class TaskFilter(@param:StringRes val label: Int, @param:StringRes val emptyLabel: Int) {
    Enabled(R.string.task_filter_enabled, R.string.task_empty_enabled),
    Paused(R.string.task_filter_paused, R.string.task_empty_paused),
    Completed(R.string.task_filter_completed, R.string.task_empty_completed)
}

private enum class TaskRecommendation(
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
    val tint: Color
) {
    MorningPlan(R.string.task_template_morning, R.drawable.ic_settings_event, AppleBlue),
    WeeklyReview(R.string.task_template_review, R.drawable.ic_settings_memory, ApplePurple),
    WeekendReading(R.string.task_template_reading, R.drawable.ic_settings_search, AppleTeal)
}
