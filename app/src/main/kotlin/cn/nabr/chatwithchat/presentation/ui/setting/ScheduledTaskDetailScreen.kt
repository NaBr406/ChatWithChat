package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudScheduledTask
import cn.nabr.chatwithchat.data.cloud.CloudScheduledTaskExecution
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTaskRun
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.OverflowMenuButton
import cn.nabr.chatwithchat.presentation.common.OverflowMenuDivider
import cn.nabr.chatwithchat.presentation.common.OverflowMenuItem
import cn.nabr.chatwithchat.presentation.common.SettingsFieldTitle
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.ui.chat.ChatTasksViewModel
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import cn.nabr.chatwithchat.presentation.ui.chat.TaskEditErrors
import cn.nabr.chatwithchat.presentation.ui.chat.taskNextRun
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

internal const val SCHEDULED_TASK_SCOPE_CLOUD = "cloud"
internal const val SCHEDULED_TASK_SCOPE_LOCAL = "local"

@Composable
internal fun ScheduledTaskDetailScreen(
    scopeType: String,
    taskId: String,
    onBack: () -> Unit,
    onEditCloudTask: (String) -> Unit,
    onEditLocalTask: (String) -> Unit,
    openChat: (Int) -> Unit,
    viewModel: ChatTasksViewModel = hiltViewModel()
) {
    LaunchedEffect(taskId) {
        viewModel.markAttentionRead(taskId)
    }
    TaskEditErrors(viewModel)
    if (scopeType == SCHEDULED_TASK_SCOPE_CLOUD) {
        CloudScheduledTaskDetailContent(
            taskId = taskId,
            viewModel = viewModel,
            onBack = onBack,
            onEdit = { onEditCloudTask(taskId) },
            openChat = openChat
        )
    } else {
        LocalScheduledTaskDetailContent(
            taskId = taskId,
            viewModel = viewModel,
            onBack = onBack,
            onEdit = { onEditLocalTask(taskId) },
            openChat = openChat
        )
    }
}

@Composable
private fun CloudScheduledTaskDetailContent(
    taskId: String,
    viewModel: ChatTasksViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    openChat: (Int) -> Unit
) {
    val context = LocalContext.current
    val session = remember(context) { MainCloudConversationHost.forApplication(context) }
    val cloudState by session.state.collectAsStateWithLifecycle()
    val localTasks by remember(viewModel) { viewModel.observe(null) }.collectAsStateWithLifecycle(emptyList())
    val colors = settingsMaterialColors()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val task = remember(cloudState.cloudScheduledTasks, taskId) {
        cloudState.cloudScheduledTasks.firstOrNull { it.id == taskId }
    }
    val localMatch = remember(localTasks, taskId) {
        localTasks.firstOrNull { it.taskId == taskId }
    }

    var taskHydrating by remember(taskId) { mutableStateOf(task == null && cloudState.connected) }
    var taskLoadError by remember(taskId) { mutableStateOf<String?>(null) }
    var taskRetry by remember(taskId) { mutableIntStateOf(0) }
    var confirmDelete by rememberSaveable(taskId) { mutableStateOf(false) }

    fun showMessage(text: String) {
        scope.launch { snackbarHostState.showSnackbar(text) }
    }

    LaunchedEffect(taskId, cloudState.connected, cloudState.accountEpoch, taskRetry) {
        if (!cloudState.connected) {
            taskHydrating = false
            return@LaunchedEffect
        }
        if (cloudState.cloudScheduledTasks.any { it.id == taskId } && taskRetry == 0) {
            taskHydrating = false
            taskLoadError = null
            return@LaunchedEffect
        }
        taskHydrating = true
        taskLoadError = null
        runCatching { session.listScheduledTasks() }
            .onSuccess {
                taskHydrating = false
            }
            .onFailure {
                taskHydrating = false
                taskLoadError = context.getString(R.string.cloud_task_load_failed)
            }
    }

    val displayTitle = task?.let { cloudScheduledTaskDisplayTitle(it, localMatch) }.orEmpty()
    val filter = task?.let(::cloudScheduledTaskFilter)

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = colors.primaryLabel,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.task_detail_title),
                onNavigationClick = onBack,
                actions = {
                    if (task != null && cloudState.connected) {
                        IconButton(onClick = onEdit) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = stringResource(R.string.task_menu_edit),
                                tint = colors.primaryLabel
                            )
                        }
                        OverflowMenuButton(stringResource(R.string.task_actions, displayTitle)) { dismiss ->
                            OverflowMenuItem(R.string.cloud_task_run_now, Icons.Rounded.PlayArrow) {
                                dismiss()
                                scope.launch {
                                    runCatching { session.runScheduledTask(task) }
                                        .onSuccess {
                                            showMessage(context.getString(R.string.cloud_task_run_started))
                                        }
                                        .onFailure {
                                            showMessage(it.localizedMessage ?: context.getString(R.string.cloud_task_run_failed))
                                        }
                                }
                            }
                            OverflowMenuItem(R.string.task_menu_edit, Icons.Outlined.Edit) {
                                dismiss()
                                onEdit()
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
                                    scope.launch {
                                        runCatching { session.toggleScheduledTask(task, !task.enabled) }
                                            .onFailure {
                                                showMessage(it.localizedMessage ?: context.getString(R.string.cloud_task_update_failed))
                                            }
                                    }
                                }
                            }
                            OverflowMenuItem(R.string.task_menu_delete, Icons.Outlined.DeleteOutline, isDestructive = true) {
                                dismiss()
                                confirmDelete = true
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        when {
            task == null && taskHydrating -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = colors.primaryLabel
                    )
                }
            }
            task == null && taskLoadError != null -> {
                TaskUnavailableMessage(
                    message = taskLoadError.orEmpty(),
                    onRetry = { taskRetry++ },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                )
            }
            task == null -> {
                TaskUnavailableMessage(
                    message = stringResource(R.string.task_unavailable),
                    onRetry = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                )
            }
            else -> {
                CloudTaskDetailBody(
                    task = task,
                    displayTitle = displayTitle,
                    session = session,
                    padding = padding
                )
            }
        }
    }

    if (confirmDelete && task != null) {
        HigActionDialog(
            title = stringResource(R.string.task_delete, displayTitle),
            message = null,
            primaryActionLabel = stringResource(R.string.delete),
            primaryActionColor = MaterialTheme.colorScheme.error,
            onPrimaryAction = {
                confirmDelete = false
                scope.launch {
                    runCatching { session.deleteScheduledTask(task) }
                        .onSuccess { deleted ->
                            if (deleted) {
                                if (localMatch != null) {
                                    viewModel.removeSyncedMirror(task.id)
                                }
                                onBack()
                            }
                        }
                        .onFailure {
                            showMessage(it.localizedMessage ?: context.getString(R.string.cloud_task_delete_failed))
                        }
                }
            },
            onDismissRequest = { confirmDelete = false },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { confirmDelete = false }
        )
    }
}

@Composable
private fun CloudTaskDetailBody(
    task: CloudScheduledTask,
    displayTitle: String,
    session: MainCloudConversation,
    padding: PaddingValues
) {
    val context = LocalContext.current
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

    LaunchedEffect(task.id, task.revision, task.lastRunAt, runsRetry) {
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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .consumeWindowInsets(padding),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "overview") {
            SettingsMaterialGroup {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.primaryLabel
                    )
                    Text(
                        text = stringResource(
                            R.string.task_summary_with_cadence,
                            stringResource(stateRes),
                            stringResource(R.string.cloud_source)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state == CloudScheduledTaskState.FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            colors.secondaryLabel
                        }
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
                    task.endAt?.let { rawEnd ->
                        val endLabel = remember(rawEnd, safeZone) {
                            runCatching {
                                Instant.parse(rawEnd).atZone(safeZone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                            }.getOrDefault(rawEnd)
                        }
                        Text(
                            text = stringResource(R.string.cloud_task_end_date_summary, endLabel),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryLabel
                        )
                    }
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
                }
            }
        }

        item(key = "prompt") {
            SettingsMaterialGroup {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SettingsFieldTitle(title = stringResource(R.string.cloud_task_prompt))
                    Text(
                        text = task.prompt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primaryLabel
                    )
                }
            }
        }

        item(key = "history-header") {
            Text(
                text = stringResource(R.string.cloud_task_history_title),
                modifier = Modifier
                    .padding(start = 8.dp, top = 8.dp)
                    .semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = colors.secondaryLabel
            )
        }

        item(key = "history-body") {
            SettingsMaterialGroup {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    when {
                        runsLoading -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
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
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryLabel
                            )
                        }
                        else -> {
                            runs.forEachIndexed { index, run ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(vertical = 10.dp),
                                        thickness = 0.5.dp,
                                        color = colors.separator
                                    )
                                }
                                CloudExecutionHistoryRow(run, safeZone)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalScheduledTaskDetailContent(
    taskId: String,
    viewModel: ChatTasksViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    openChat: (Int) -> Unit
) {
    val localTasks by remember(viewModel) { viewModel.observe(null) }.collectAsStateWithLifecycle(null)
    val task = remember(localTasks, taskId) { localTasks?.firstOrNull { it.taskId == taskId } }
    val runs by remember(taskId, viewModel) { viewModel.observeRuns(taskId) }.collectAsStateWithLifecycle(emptyList())
    val colors = settingsMaterialColors()
    var confirmDelete by rememberSaveable(taskId) { mutableStateOf(false) }

    val entry = remember(task) { task?.let(::TaskListEntry) }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = colors.primaryLabel,
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.task_detail_title),
                onNavigationClick = onBack,
                actions = {
                    if (task != null) {
                        if (task.chatId != null) {
                            IconButton(onClick = onEdit) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = stringResource(R.string.task_menu_edit),
                                    tint = colors.primaryLabel
                                )
                            }
                        }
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
                                if (entry?.filter != TaskFilter.Completed) {
                                    OverflowMenuItem(
                                        label = if (task.enabled) R.string.task_menu_pause else R.string.task_menu_resume,
                                        icon = if (task.enabled) Icons.Outlined.Pause else Icons.Rounded.PlayArrow
                                    ) {
                                        dismiss()
                                        viewModel.toggle(task)
                                    }
                                }
                            }
                            OverflowMenuItem(R.string.task_menu_delete, Icons.Outlined.DeleteOutline, isDestructive = true) {
                                dismiss()
                                confirmDelete = true
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        when {
            localTasks == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = colors.primaryLabel
                    )
                }
            }
            task == null -> {
                TaskUnavailableMessage(
                    message = stringResource(R.string.task_unavailable),
                    onRetry = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                )
            }
            else -> {
                LocalTaskDetailBody(
                    task = task,
                    runs = runs,
                    padding = padding
                )
            }
        }
    }

    if (confirmDelete && task != null) {
        HigActionDialog(
            title = stringResource(R.string.task_delete, task.title),
            message = null,
            primaryActionLabel = stringResource(R.string.delete),
            primaryActionColor = MaterialTheme.colorScheme.error,
            onPrimaryAction = {
                confirmDelete = false
                viewModel.delete(task)
                onBack()
            },
            onDismissRequest = { confirmDelete = false },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { confirmDelete = false }
        )
    }
}

@Composable
private fun LocalTaskDetailBody(
    task: ChatScheduledTask,
    runs: List<ChatScheduledTaskRun>,
    padding: PaddingValues
) {
    val colors = settingsMaterialColors()
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .consumeWindowInsets(padding),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "overview") {
            SettingsMaterialGroup {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.primaryLabel
                    )
                    Text(
                        text = taskNextRun(task),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryLabel
                    )
                    Text(
                        text = "${task.schedule} · ${task.zoneId}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryLabel
                    )
                    task.lastStatus?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryLabel
                        )
                    }
                    if (task.chatId == null) {
                        Text(
                            text = stringResource(R.string.task_chat_deleted),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryLabel
                        )
                    }
                }
            }
        }

        item(key = "prompt") {
            SettingsMaterialGroup {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SettingsFieldTitle(title = stringResource(R.string.task_prompt))
                    Text(
                        text = task.prompt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primaryLabel
                    )
                }
            }
        }

        item(key = "history-header") {
            Text(
                text = stringResource(R.string.task_execution_history),
                modifier = Modifier
                    .padding(start = 8.dp, top = 8.dp)
                    .semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = colors.secondaryLabel
            )
        }

        item(key = "history-body") {
            SettingsMaterialGroup {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    if (runs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.task_execution_history_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryLabel
                        )
                    } else {
                        runs.forEachIndexed { index, run ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    thickness = 0.5.dp,
                                    color = colors.separator
                                )
                            }
                            TaskExecutionHistoryRow(run, task.zoneId)
                        }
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
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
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
                color = colors.primaryLabel
            )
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
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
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
                color = colors.primaryLabel
            )
        }
    }
}

@Composable
internal fun TaskUnavailableMessage(
    message: String,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val colors = settingsMaterialColors()
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.secondaryLabel,
            textAlign = TextAlign.Center
        )
        if (onRetry != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onRetry,
                shape = TaskEditorFieldShape,
                colors = settingsButtonColors(),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.retry))
            }
        }
    }
}

private fun Long.toInstantAtZone(zoneId: String) =
    runCatching { Instant.ofEpochSecond(this).atZone(ZoneId.of(zoneId)) }.getOrNull()
