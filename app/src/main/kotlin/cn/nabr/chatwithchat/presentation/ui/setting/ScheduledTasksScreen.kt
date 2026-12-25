package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.rotate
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
import cn.nabr.chatwithchat.data.cloud.CloudChatThread
import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.cloud.CloudScheduledSkillBinding
import cn.nabr.chatwithchat.data.cloud.CloudScheduledTask
import cn.nabr.chatwithchat.data.cloud.CloudScheduledTaskExecution
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTaskRun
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
import cn.nabr.chatwithchat.presentation.common.SettingsFieldTitle
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsCheckboxColors
import cn.nabr.chatwithchat.presentation.common.settingsDropdownMenuItemColors
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.presentation.ui.chat.ChatTasksViewModel
import cn.nabr.chatwithchat.presentation.ui.chat.CloudScheduledTaskCapabilities
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import cn.nabr.chatwithchat.presentation.ui.chat.TaskEditErrors
import cn.nabr.chatwithchat.presentation.ui.chat.scheduledTimeSummary
import cn.nabr.chatwithchat.presentation.ui.chat.taskNextRun
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Composable
internal fun ScheduledTasksScreen(
    onBack: () -> Unit,
    openNewChat: () -> Unit,
    openChat: (Int) -> Unit,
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
    var selectedLocalTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var localDialog by rememberSaveable { mutableStateOf(TaskDialog.Details) }
    var selectedCloudTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var cloudDialog by rememberSaveable { mutableStateOf(TaskDialog.Details) }
    var showCloudCreate by rememberSaveable { mutableStateOf(false) }

    var cloudTasks by remember { mutableStateOf<List<CloudScheduledTask>>(emptyList()) }
    var cloudLoadError by remember { mutableStateOf<String?>(null) }
    var cloudReloadTrigger by remember { mutableIntStateOf(0) }

    fun showMessage(text: String) {
        scope.launch { snackbarHostState.showSnackbar(text) }
    }

    LaunchedEffect(cloudState.connected, cloudState.accountEpoch, cloudReloadTrigger) {
        if (!cloudState.connected) {
            cloudTasks = emptyList()
            cloudLoadError = null
            selectedCloudTaskId = null
            showCloudCreate = false
            return@LaunchedEffect
        }
        runCatching { session.listScheduledTasks() }
            .onSuccess {
                cloudTasks = it
                cloudLoadError = null
            }
            .onFailure {
                cloudLoadError = context.getString(R.string.cloud_task_load_failed)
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
                SettingsTopAppBar(stringResource(R.string.scheduled_tasks), onBack)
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
                        ScheduledTaskAddAction.OPEN_CLOUD_CREATE -> showCloudCreate = true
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
                                        selectedCloudTaskId = cloudMatch.id
                                        cloudDialog = TaskDialog.Details
                                    } else {
                                        selectedLocalTaskId = task.taskId
                                        localDialog = TaskDialog.Details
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
                            onDialog = { dialog ->
                                selectedCloudTaskId = task.id
                                cloudDialog = dialog
                            },
                            onToggle = {
                                scope.launch {
                                    runCatching { session.toggleScheduledTask(task, !task.enabled) }
                                        .onSuccess { updated ->
                                            cloudTasks = cloudTasks.map { if (it.id == updated.id) updated else it }
                                        }
                                        .onFailure {
                                            showMessage(it.localizedMessage ?: context.getString(R.string.cloud_task_update_failed))
                                        }
                                }
                            },
                            onRunNow = {
                                scope.launch {
                                    runCatching { session.runScheduledTask(task) }
                                        .onSuccess { updated ->
                                            cloudTasks = cloudTasks.map { if (it.id == updated.id) updated else it }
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
                            onDialog = {
                                selectedLocalTaskId = entry.task.taskId
                                localDialog = it
                            },
                            onToggle = { viewModel.toggle(entry.task) },
                            openChat = openChat
                        )
                    }
                    if (filter == TaskFilter.Enabled) {
                        item(key = "templates-header") {
                            Text(
                                text = stringResource(R.string.task_templates),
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

    val selectedLocalTask = localTasks.firstOrNull { it.taskId == selectedLocalTaskId }
    if (selectedLocalTask != null) {
        key(selectedLocalTask.taskId) {
            val dismiss = { selectedLocalTaskId = null }
            when (localDialog) {
                TaskDialog.Details -> ScheduledTaskDetails(selectedLocalTask, viewModel, dismiss)
                TaskDialog.Edit -> ScheduledTaskEditor(
                    task = selectedLocalTask,
                    onDismiss = dismiss,
                    onSave = { title, prompt, schedule -> viewModel.edit(selectedLocalTask, prompt, schedule, title, dismiss) }
                )
                TaskDialog.Delete -> HigActionDialog(
                    title = stringResource(R.string.task_delete, selectedLocalTask.title),
                    message = null,
                    primaryActionLabel = stringResource(R.string.delete),
                    primaryActionColor = MaterialTheme.colorScheme.error,
                    onPrimaryAction = {
                        viewModel.delete(selectedLocalTask)
                        dismiss()
                    },
                    onDismissRequest = dismiss,
                    secondaryActionLabel = stringResource(R.string.cancel),
                    onSecondaryAction = dismiss
                )
            }
        }
    }

    val selectedCloudTask = cloudTasks.firstOrNull { it.id == selectedCloudTaskId }
    if (selectedCloudTask != null && cloudState.connected) {
        key(selectedCloudTask.id) {
            val localMatch = localById[selectedCloudTask.id]
            val displayTitle = cloudScheduledTaskDisplayTitle(selectedCloudTask, localMatch)
            val dismiss = { selectedCloudTaskId = null }
            when (cloudDialog) {
                TaskDialog.Details -> CloudScheduledTaskDetailsDialog(
                    task = selectedCloudTask,
                    displayTitle = displayTitle,
                    session = session,
                    onDismiss = dismiss
                )
                TaskDialog.Edit -> CloudScheduledTaskEditor(
                    task = selectedCloudTask,
                    modelOptions = cloudState.cloudModels,
                    session = session,
                    onDismiss = dismiss
                ) { editedPrompt, editedSchedule, modelId, mcpTools, skillBindings ->
                    scope.launch {
                        val patch = buildJsonObject {
                            put("prompt", editedPrompt)
                            put("schedule", editedSchedule)
                            put("modelConfigId", modelId?.let(::JsonPrimitive) ?: JsonNull)
                            put("mcpTools", JsonArray(mcpTools.map(::JsonPrimitive)))
                            put(
                                "skillBindings",
                                buildJsonArray {
                                    skillBindings.forEach { binding ->
                                        add(
                                            buildJsonObject {
                                                put("id", binding.id)
                                                put("digest", binding.digest)
                                                put("index", binding.index)
                                                put("enabled", binding.enabled)
                                            }
                                        )
                                    }
                                }
                            )
                        }
                        runCatching { session.updateScheduledTask(selectedCloudTask, patch) }
                            .onSuccess { updated ->
                                cloudTasks = cloudTasks.map { if (it.id == updated.id) updated else it }
                                dismiss()
                            }
                            .onFailure {
                                showMessage(it.localizedMessage ?: context.getString(R.string.cloud_task_update_failed))
                            }
                    }
                }
                TaskDialog.Delete -> HigActionDialog(
                    title = stringResource(R.string.task_delete, displayTitle),
                    message = null,
                    primaryActionLabel = stringResource(R.string.delete),
                    primaryActionColor = MaterialTheme.colorScheme.error,
                    onPrimaryAction = {
                        scope.launch {
                            runCatching { session.deleteScheduledTask(selectedCloudTask) }
                                .onSuccess { deleted ->
                                    if (deleted) {
                                        cloudTasks = cloudTasks.filterNot { it.id == selectedCloudTask.id }
                                        if (localMatch != null) {
                                            viewModel.removeSyncedMirror(selectedCloudTask.id)
                                        }
                                    }
                                    dismiss()
                                }
                                .onFailure {
                                    showMessage(it.localizedMessage ?: context.getString(R.string.cloud_task_delete_failed))
                                    dismiss()
                                }
                        }
                    },
                    onDismissRequest = dismiss,
                    secondaryActionLabel = stringResource(R.string.cancel),
                    onSecondaryAction = dismiss
                )
            }
        }
    }

    if (showCloudCreate && cloudState.connected) {
        CloudScheduledTaskCreateDialog(
            session = session,
            accountEpoch = cloudState.accountEpoch,
            currentConversationId = cloudState.conversationId,
            availableCloudThreads = availableCloudThreads,
            modelOptions = cloudState.cloudModels,
            onDismiss = { showCloudCreate = false },
            onCreated = { created ->
                cloudTasks = cloudTasks + created
                showCloudCreate = false
            },
            onError = { message -> showMessage(message) }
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
    onDialog: (TaskDialog) -> Unit,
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
        onClick = { onDialog(TaskDialog.Details) },
        trailing = {
            OverflowMenuButton(stringResource(R.string.task_actions, displayTitle)) { dismiss ->
                OverflowMenuItem(R.string.cloud_task_run_now, Icons.Rounded.PlayArrow) {
                    dismiss()
                    onRunNow()
                }
                OverflowMenuItem(R.string.task_menu_edit, Icons.Outlined.Edit) {
                    dismiss()
                    onDialog(TaskDialog.Edit)
                }
                OverflowMenuItem(R.string.cloud_task_history, Icons.Outlined.History) {
                    dismiss()
                    onDialog(TaskDialog.Details)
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
                    onDialog(TaskDialog.Delete)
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

@Composable
private fun CloudScheduledTaskDetailsDialog(
    task: CloudScheduledTask,
    displayTitle: String,
    session: MainCloudConversation,
    onDismiss: () -> Unit
) {
    val colors = settingsMaterialColors()
    val state = cloudScheduledTaskState(task)
    val stateRes = cloudScheduledTaskStateLabel(state)
    val safeZone = remember(task.timezone) {
        runCatching { ZoneId.of(task.timezone) }.getOrElse { ZoneId.systemDefault() }
    }
    val locale = LocalConfiguration.current.locales[0]
    val nextRunLabel = remember(task.nextRunAt, safeZone, locale) {
        task.nextRunAt?.let { raw ->
            runCatching {
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
                    .withLocale(locale)
                    .format(Instant.parse(raw).atZone(safeZone))
            }.getOrNull()
        }
    }
    val times = remember(task.nextRunAt, task.lastRunAt, safeZone) { cloudScheduledTaskTimes(task, safeZone) }

    var runs by remember(task.id) { mutableStateOf<List<CloudScheduledTaskExecution>>(emptyList()) }
    var runsLoading by remember(task.id) { mutableStateOf(true) }
    var runsError by remember(task.id) { mutableStateOf<String?>(null) }
    var runsRetry by remember(task.id) { mutableIntStateOf(0) }
    val context = LocalContext.current

    LaunchedEffect(task.id, runsRetry) {
        runsLoading = true
        runsError = null
        runCatching { session.listScheduledTaskRuns(task) }
            .onSuccess {
                runs = it
                runsLoading = false
            }
            .onFailure {
                runsError = it.localizedMessage ?: context.getString(R.string.cloud_task_update_failed)
                runsLoading = false
            }
    }

    HigActionDialog(
        title = displayTitle,
        message = null,
        primaryActionLabel = stringResource(R.string.close),
        onPrimaryAction = onDismiss,
        onDismissRequest = onDismiss,
        maxWidth = 380.dp
    ) {
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(
                    R.string.task_summary_with_cadence,
                    stringResource(stateRes),
                    stringResource(R.string.cloud_source)
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = if (state == CloudScheduledTaskState.FAILED) MaterialTheme.colorScheme.error else colors.secondaryLabel
            )
            Text(
                text = if (nextRunLabel != null) {
                    stringResource(R.string.task_next_run, nextRunLabel, safeZone.id)
                } else {
                    stringResource(R.string.task_inactive)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryLabel
            )
            Text(
                text = "${task.schedule} · ${task.timezone}",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryLabel
            )
            times.last?.let { lastTime ->
                Text(
                    text = stringResource(R.string.cloud_task_last_run, lastTime),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryLabel
                )
            }
            task.lastRunError?.takeIf { it.isNotBlank() }?.let { err ->
                Text(
                    text = stringResource(R.string.task_execution_error, err),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(task.prompt, style = MaterialTheme.typography.bodyMedium, color = colors.primaryLabel)
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.cloud_task_history_title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.primaryLabel
            )
            when {
                runsLoading -> {
                    Row(
                        modifier = Modifier.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = colors.primaryLabel
                        )
                    }
                }
                runsError != null -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = runsError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        TextButton(
                            onClick = { runsRetry++ },
                            colors = settingsTextButtonColors()
                        ) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
                runs.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.cloud_task_history_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryLabel
                    )
                }
                else -> {
                    runs.forEach { run ->
                        CloudExecutionHistoryRow(run, safeZone)
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudExecutionHistoryRow(
    execution: CloudScheduledTaskExecution,
    zone: ZoneId
) {
    val colors = settingsMaterialColors()
    val formatter = remember(zone) { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm") }
    fun formatTime(raw: String?): String? = raw?.let {
        runCatching { Instant.parse(it).atZone(zone).format(formatter) }.getOrDefault(it)
    }
    val started = formatTime(execution.startedAt ?: execution.scheduledAt)
    val finished = formatTime(execution.finishedAt)
    val statusLabel = when (execution.status.lowercase()) {
        "queued", "running" -> stringResource(R.string.cloud_task_status_running)
        "failed" -> stringResource(R.string.cloud_task_status_failed)
        "succeeded", "completed" -> stringResource(R.string.cloud_task_status_succeeded)
        "cancelled" -> stringResource(R.string.cloud_task_status_cancelled)
        else -> execution.status
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            text = listOfNotNull(started, finished?.let { "→ $it" }).joinToString(" ") + " · " + statusLabel,
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryLabel
        )
        execution.error?.takeIf { it.isNotBlank() }?.let { err ->
            Text(
                text = stringResource(R.string.task_execution_error, err),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        execution.resultText.takeIf { it.isNotBlank() }?.let { result ->
            Text(
                text = stringResource(R.string.task_execution_result, result),
                style = MaterialTheme.typography.bodySmall,
                color = colors.primaryLabel,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CloudScheduledTaskCreateDialog(
    session: MainCloudConversation,
    accountEpoch: Long,
    currentConversationId: String?,
    availableCloudThreads: List<CloudChatThread>,
    modelOptions: List<CloudModelRef>,
    onDismiss: () -> Unit,
    onCreated: (CloudScheduledTask) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var prompt by rememberSaveable { mutableStateOf("") }
    var schedule by rememberSaveable { mutableStateOf("daily 09:00") }
    var selectedModelId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedThreadId by rememberSaveable { mutableStateOf<String?>(null) }
    var capabilities by remember { mutableStateOf<CloudScheduledTaskCapabilities?>(null) }
    var capabilityState by remember { mutableStateOf(CloudTaskCapabilityLoadState.IDLE) }
    var capabilityRetry by remember { mutableIntStateOf(0) }
    var mcpTools by remember { mutableStateOf<List<String>>(emptyList()) }
    var skills by remember { mutableStateOf<List<CloudScheduledSkillBinding>>(emptyList()) }

    LaunchedEffect(accountEpoch, currentConversationId, availableCloudThreads) {
        if (selectedThreadId !in availableCloudThreads.map { it.id }) {
            selectedThreadId = currentConversationId?.takeIf { id -> availableCloudThreads.any { it.id == id } }
                ?: availableCloudThreads.firstOrNull()?.id
        }
    }

    LaunchedEffect(selectedThreadId, accountEpoch, capabilityRetry) {
        val threadId = selectedThreadId
        if (threadId == null) {
            capabilities = null
            capabilityState = CloudTaskCapabilityLoadState.FAILED
            return@LaunchedEffect
        }
        capabilityState = CloudTaskCapabilityLoadState.LOADING
        capabilities = null
        runCatching { session.scheduledTaskCapabilities(threadId) }
            .onSuccess { loaded ->
                capabilities = loaded
                mcpTools = loaded.tools.map { it.ref }
                skills = loaded.skills.map { it.binding }
                capabilityState = CloudTaskCapabilityLoadState.LOADED
            }
            .onFailure {
                capabilityState = CloudTaskCapabilityLoadState.FAILED
            }
    }

    HigActionDialog(
        title = stringResource(R.string.cloud_task_create_title),
        message = null,
        primaryActionLabel = stringResource(R.string.cloud_task_create_short),
        onPrimaryAction = {
            val threadId = selectedThreadId ?: return@HigActionDialog
            scope.launch {
                runCatching {
                    session.createScheduledTask(
                        threadId = threadId,
                        prompt = prompt.trim(),
                        schedule = schedule.trim(),
                        timezone = ZoneId.systemDefault().id,
                        modelConfigId = selectedModelId,
                        mcpTools = mcpTools,
                        skillBindings = skills
                    )
                }.onSuccess { created ->
                    onCreated(created)
                }.onFailure {
                    onError(it.localizedMessage ?: context.getString(R.string.cloud_task_create_failed))
                }
            }
        },
        onDismissRequest = onDismiss,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismiss,
        isPrimaryActionEnabled = cloudScheduledTaskCreateAllowed(prompt, selectedThreadId, capabilityState) && schedule.isNotBlank(),
        maxWidth = 400.dp
    ) {
        Spacer(Modifier.height(14.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TaskDialogSelectorField(
                title = stringResource(R.string.cloud_task_choose_thread),
                selectedLabel = availableCloudThreads.firstOrNull { it.id == selectedThreadId }?.title
                    ?: stringResource(R.string.cloud_task_choose_thread),
                options = availableCloudThreads.map { it.id to it.title },
                selectedKey = selectedThreadId,
                enabled = availableCloudThreads.isNotEmpty(),
                onSelect = { selectedThreadId = it }
            )
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.cloud_task_prompt)) },
                minLines = 2,
                maxLines = 6,
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors()
            )
            OutlinedTextField(
                value = schedule,
                onValueChange = { schedule = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.cloud_task_schedule)) },
                supportingText = { Text(stringResource(R.string.task_schedule_examples)) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors()
            )
            val defaultModelLabel = stringResource(R.string.cloud_task_account_default_model)
            TaskDialogSelectorField(
                title = stringResource(R.string.cloud_task_choose_model),
                selectedLabel = modelOptions.firstOrNull { it.id == selectedModelId }?.label ?: defaultModelLabel,
                options = listOf<Pair<String?, String>>(null to defaultModelLabel) + modelOptions.map { it.id to it.label },
                selectedKey = selectedModelId,
                enabled = true,
                onSelect = { selectedModelId = it }
            )
            CloudCapabilityStateNotice(
                state = capabilityState,
                failureText = stringResource(R.string.cloud_task_capabilities_create_failed),
                onRetry = { capabilityRetry++ }
            )
            capabilities?.let { loaded ->
                CloudTaskCapabilityPicker(
                    title = stringResource(R.string.cloud_task_tools_label),
                    options = loaded.tools.map { it.ref to it.label },
                    selected = mcpTools.toSet(),
                    onToggle = { key -> mcpTools = if (key in mcpTools) mcpTools - key else mcpTools + key }
                )
                CloudTaskCapabilityPicker(
                    title = stringResource(R.string.cloud_task_skills_label),
                    options = loaded.skills.map { skillBindingKey(it.binding) to it.label },
                    selected = skills.map(::skillBindingKey).toSet(),
                    onToggle = { key ->
                        val binding = loaded.skills.firstOrNull { skillBindingKey(it.binding) == key }?.binding
                            ?: return@CloudTaskCapabilityPicker
                        skills = if (key in skills.map(::skillBindingKey)) {
                            skills.filterNot { skillBindingKey(it) == key }
                        } else {
                            skills + binding
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun CloudScheduledTaskEditor(
    task: CloudScheduledTask,
    modelOptions: List<CloudModelRef>,
    session: MainCloudConversation,
    onDismiss: () -> Unit,
    onSave: (String, String, String?, List<String>, List<CloudScheduledSkillBinding>) -> Unit
) {
    var prompt by rememberSaveable(task.id) { mutableStateOf(task.prompt) }
    var schedule by rememberSaveable(task.id) { mutableStateOf(task.schedule) }
    var modelId by rememberSaveable(task.id) { mutableStateOf(task.modelConfigId) }
    var mcpTools by remember(task.id) { mutableStateOf(task.mcpTools) }
    var skillBindings by remember(task.id) { mutableStateOf(task.skillBindings) }
    var capabilities by remember(task.id) { mutableStateOf<CloudScheduledTaskCapabilities?>(null) }
    var capabilityState by remember(task.id) { mutableStateOf(CloudTaskCapabilityLoadState.LOADING) }
    var capabilityRetry by remember(task.id) { mutableIntStateOf(0) }

    LaunchedEffect(task.id, capabilityRetry) {
        capabilityState = CloudTaskCapabilityLoadState.LOADING
        runCatching { session.scheduledTaskCapabilities(task.threadId) }
            .onSuccess {
                capabilities = it
                capabilityState = CloudTaskCapabilityLoadState.LOADED
            }
            .onFailure {
                capabilities = null
                capabilityState = CloudTaskCapabilityLoadState.FAILED
            }
    }

    HigActionDialog(
        title = stringResource(R.string.cloud_task_edit_title),
        message = null,
        primaryActionLabel = stringResource(R.string.save),
        onPrimaryAction = { onSave(prompt.trim(), schedule.trim(), modelId, mcpTools, skillBindings) },
        onDismissRequest = onDismiss,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismiss,
        isPrimaryActionEnabled = prompt.isNotBlank() && schedule.isNotBlank(),
        maxWidth = 400.dp
    ) {
        Spacer(Modifier.height(14.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.cloud_task_prompt)) },
                minLines = 2,
                maxLines = 6,
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors()
            )
            OutlinedTextField(
                value = schedule,
                onValueChange = { schedule = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.cloud_task_schedule)) },
                supportingText = { Text(stringResource(R.string.task_schedule_examples)) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors()
            )
            val defaultModelLabel = stringResource(R.string.cloud_task_account_default_model)
            TaskDialogSelectorField(
                title = stringResource(R.string.cloud_task_choose_model),
                selectedLabel = modelOptions.firstOrNull { it.id == modelId }?.label ?: defaultModelLabel,
                options = listOf<Pair<String?, String>>(null to defaultModelLabel) + modelOptions.map { it.id to it.label },
                selectedKey = modelId,
                enabled = true,
                onSelect = { modelId = it }
            )
            CloudCapabilityStateNotice(
                state = capabilityState,
                failureText = stringResource(R.string.cloud_task_capabilities_edit_failed),
                onRetry = { capabilityRetry++ }
            )
            val options = capabilities ?: CloudScheduledTaskCapabilities(emptyList(), emptyList())
            CloudTaskCapabilityPicker(
                title = stringResource(R.string.cloud_task_tools_label),
                options = options.tools.map { it.ref to it.label } +
                    task.mcpTools
                        .filter { saved -> options.tools.none { it.ref == saved } }
                        .map { it to stringResource(R.string.cloud_task_unavailable_tool) },
                selected = mcpTools.toSet(),
                onToggle = { key -> mcpTools = if (key in mcpTools) mcpTools - key else mcpTools + key }
            )
            CloudTaskCapabilityPicker(
                title = stringResource(R.string.cloud_task_skills_label),
                options = options.skills.map { skillBindingKey(it.binding) to it.label } +
                    task.skillBindings
                        .filter { saved -> options.skills.none { skillBindingKey(it.binding) == skillBindingKey(saved) } }
                        .map { skillBindingKey(it) to stringResource(R.string.cloud_task_unavailable_skill) },
                selected = skillBindings.map(::skillBindingKey).toSet(),
                onToggle = { key ->
                    val found = options.skills.firstOrNull { skillBindingKey(it.binding) == key }?.binding
                        ?: task.skillBindings.firstOrNull { skillBindingKey(it) == key }
                        ?: return@CloudTaskCapabilityPicker
                    skillBindings = if (key in skillBindings.map(::skillBindingKey)) {
                        skillBindings.filterNot { skillBindingKey(it) == key }
                    } else {
                        skillBindings + found
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> TaskDialogSelectorField(
    title: String,
    selectedLabel: String,
    options: List<Pair<T, String>>,
    selectedKey: T,
    enabled: Boolean,
    onSelect: (T) -> Unit
) {
    val colors = settingsMaterialColors()
    var expanded by remember { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "task_selector_chevron"
    )
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsFieldTitle(title = title)
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { if (enabled) expanded = it }
        ) {
            OutlinedTextField(
                value = selectedLabel,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                enabled = enabled,
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = colors.secondaryLabel,
                        modifier = Modifier.rotate(chevronRotation)
                    )
                },
                modifier = Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors()
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                shape = RoundedCornerShape(16.dp),
                containerColor = colors.grouped,
                tonalElevation = 0.dp,
                shadowElevation = 8.dp,
                border = BorderStroke(0.5.dp, colors.separatorStrong)
            ) {
                options.forEach { (key, label) ->
                    val isSelected = key == selectedKey
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingIcon = {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = colors.primaryLabel,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Spacer(Modifier.size(18.dp))
                            }
                        },
                        onClick = {
                            onSelect(key)
                            expanded = false
                        },
                        colors = settingsDropdownMenuItemColors(),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CloudCapabilityStateNotice(
    state: CloudTaskCapabilityLoadState,
    failureText: String,
    onRetry: () -> Unit
) {
    val colors = settingsMaterialColors()
    when (state) {
        CloudTaskCapabilityLoadState.LOADING -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = colors.primaryLabel
                )
                Text(
                    text = stringResource(R.string.cloud_task_capabilities_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryLabel
                )
            }
        }
        CloudTaskCapabilityLoadState.FAILED -> {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = failureText,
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
        else -> Unit
    }
}

private fun skillBindingKey(binding: CloudScheduledSkillBinding): String = "${binding.id}:${binding.digest}:${binding.index}"

@Composable
private fun CloudTaskCapabilityPicker(
    title: String,
    options: List<Pair<String, String>>,
    selected: Set<String>,
    onToggle: (String) -> Unit
) {
    if (options.isEmpty()) return
    val colors = settingsMaterialColors()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = colors.secondaryLabel)
        options.distinctBy { it.first }.forEach { (key, label) ->
            val isSelected = key in selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .toggleable(value = isSelected, role = Role.Checkbox, onValueChange = { onToggle(key) })
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = null,
                        colors = settingsCheckboxColors()
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.primaryLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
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
private fun cloudScheduledTaskStateLabel(state: CloudScheduledTaskState): Int = when (state) {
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
    onDialog: (TaskDialog) -> Unit,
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
        onClick = { onDialog(TaskDialog.Details) },
        trailing = {
            OverflowMenuButton(stringResource(R.string.task_actions, task.title)) { dismiss ->
                if (task.chatId != null) {
                    OverflowMenuItem(R.string.task_menu_edit, Icons.Outlined.Edit) {
                        dismiss()
                        onDialog(TaskDialog.Edit)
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
                    onDialog(TaskDialog.Delete)
                }
            }
        }
    )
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
private fun ScheduledTaskDetails(
    task: ChatScheduledTask,
    viewModel: ChatTasksViewModel,
    onDismiss: () -> Unit
) {
    val colors = settingsMaterialColors()
    val runs by remember(task.taskId, viewModel) { viewModel.observeRuns(task.taskId) }
        .collectAsStateWithLifecycle(emptyList())
    HigActionDialog(
        title = task.title,
        message = null,
        primaryActionLabel = stringResource(R.string.close),
        onPrimaryAction = onDismiss,
        onDismissRequest = onDismiss,
        maxWidth = 380.dp
    ) {
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(taskNextRun(task), style = MaterialTheme.typography.bodyMedium, color = colors.secondaryLabel)
            Text("${task.schedule} · ${task.zoneId}", style = MaterialTheme.typography.bodyMedium, color = colors.secondaryLabel)
            task.lastStatus?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.secondaryLabel) }
            if (task.chatId == null) {
                Text(stringResource(R.string.task_chat_deleted), style = MaterialTheme.typography.bodyMedium, color = colors.secondaryLabel)
            }
            Spacer(Modifier.height(4.dp))
            Text(task.prompt, style = MaterialTheme.typography.bodyMedium, color = colors.primaryLabel)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.task_execution_history),
                style = MaterialTheme.typography.titleSmall,
                color = colors.primaryLabel
            )
            if (runs.isEmpty()) {
                Text(
                    stringResource(R.string.task_execution_history_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryLabel
                )
            } else {
                runs.forEach { run ->
                    TaskExecutionHistoryRow(run, task.zoneId)
                }
            }
        }
    }
}

@Composable
private fun TaskExecutionHistoryRow(
    run: ChatScheduledTaskRun,
    zoneId: String
) {
    val colors = settingsMaterialColors()
    val formatter = remember(zoneId) { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm") }
    val started = run.startedAt.toInstantAtZone(zoneId)?.format(formatter) ?: run.startedAt.toString()
    val finished = run.finishedAt?.toInstantAtZone(zoneId)?.format(formatter)
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            text = listOfNotNull(started, finished?.let { "→ $it" }).joinToString(" ") + " · " + run.status,
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryLabel
        )
        run.error?.let {
            Text(
                text = stringResource(R.string.task_execution_error, it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        run.resultText?.takeIf(String::isNotBlank)?.let {
            Text(
                text = stringResource(R.string.task_execution_result, it),
                style = MaterialTheme.typography.bodySmall,
                color = colors.primaryLabel,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun Long.toInstantAtZone(zoneId: String) =
    runCatching { Instant.ofEpochSecond(this).atZone(ZoneId.of(zoneId)) }.getOrNull()

@Composable
private fun ScheduledTaskEditor(
    task: ChatScheduledTask,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var title by rememberSaveable { mutableStateOf(task.title) }
    var prompt by rememberSaveable { mutableStateOf(task.prompt) }
    var schedule by rememberSaveable { mutableStateOf(task.schedule) }
    val colors = settingsTextFieldColors()
    HigActionDialog(
        title = stringResource(R.string.edit),
        message = null,
        primaryActionLabel = stringResource(R.string.save),
        onPrimaryAction = { onSave(title, prompt, schedule) },
        onDismissRequest = onDismiss,
        secondaryActionLabel = stringResource(R.string.cancel),
        onSecondaryAction = onDismiss,
        isPrimaryActionEnabled = title.isNotBlank() && prompt.isNotBlank() && schedule.isNotBlank(),
        maxWidth = 400.dp
    ) {
        Spacer(Modifier.height(14.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.task_title)) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = colors
            )
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.task_prompt)) },
                minLines = 2,
                maxLines = 6,
                shape = RoundedCornerShape(10.dp),
                colors = colors
            )
            OutlinedTextField(
                value = schedule,
                onValueChange = { schedule = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.task_schedule)) },
                supportingText = { Text(stringResource(R.string.task_schedule_examples)) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = colors
            )
        }
    }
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

private class TaskListEntry(val task: ChatScheduledTask) {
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

private enum class TaskDialog { Details, Edit, Delete }

private enum class TaskRecommendation(
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
    val tint: Color
) {
    MorningPlan(R.string.task_template_morning, R.drawable.ic_settings_event, AppleBlue),
    WeeklyReview(R.string.task_template_review, R.drawable.ic_settings_memory, ApplePurple),
    WeekendReading(R.string.task_template_reading, R.drawable.ic_settings_search, AppleTeal)
}
