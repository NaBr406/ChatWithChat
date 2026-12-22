package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import cn.nabr.chatwithchat.data.cloud.CloudScheduledSkillBinding
import cn.nabr.chatwithchat.presentation.ui.chat.CloudScheduledTaskCapabilities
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
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.presentation.ui.chat.ChatTasksViewModel
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import cn.nabr.chatwithchat.presentation.ui.chat.TaskEditErrors
import cn.nabr.chatwithchat.presentation.ui.chat.scheduledTimeSummary
import cn.nabr.chatwithchat.presentation.ui.chat.taskNextRun
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

@Composable
internal fun ScheduledTasksScreen(
    onBack: () -> Unit,
    openNewChat: () -> Unit,
    openChat: (Int) -> Unit,
    viewModel: ChatTasksViewModel = hiltViewModel()
) {
    val tasks by remember(viewModel) { viewModel.observe(null) }.collectAsStateWithLifecycle(emptyList())
    val unreadTaskIds by viewModel.unreadTaskIds.collectAsStateWithLifecycle()
    val colors = settingsMaterialColors()
    val backdrop = rememberLayerBackdrop()
    var filter by rememberSaveable { mutableStateOf(TaskFilter.Enabled) }
    var selectedTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var taskDialog by rememberSaveable { mutableStateOf(TaskDialog.Details) }
    val tasksByFilter = remember(tasks) {
        tasks.map { task -> TaskListEntry(task) }.groupBy { it.filter }
    }
    val visibleTasks = tasksByFilter[filter].orEmpty()
    TaskEditErrors(viewModel)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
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
                onClick = openNewChat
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
                    item {
                        CloudScheduledTasksSection()
                    }
                    val attentionTasks = tasks.filter { it.taskId in unreadTaskIds }
                    if (attentionTasks.isNotEmpty()) {
                        item {
                            ScheduledTaskAttentionBanner(
                                tasks = attentionTasks,
                                onOpen = { task ->
                                    viewModel.markAttentionRead(task.taskId)
                                    selectedTaskId = task.taskId
                                    taskDialog = TaskDialog.Details
                                }
                            )
                        }
                    }
                    if (visibleTasks.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(filter.emptyLabel),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryLabel
                            )
                        }
                    }
                    items(visibleTasks, key = { it.task.taskId }) { entry ->
                        ScheduledTaskCard(
                            entry = entry,
                            onDialog = {
                                selectedTaskId = entry.task.taskId
                                taskDialog = it
                            },
                            onToggle = { viewModel.toggle(entry.task) },
                            openChat = openChat
                        )
                    }
                    if (filter == TaskFilter.Enabled) {
                        item {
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

    val selectedTask = tasks.firstOrNull { it.taskId == selectedTaskId }
    if (selectedTask != null) {
        key(selectedTask.taskId) {
            val dismiss = { selectedTaskId = null }
            when (taskDialog) {
                TaskDialog.Details -> ScheduledTaskDetails(selectedTask, viewModel, dismiss)
                TaskDialog.Edit -> ScheduledTaskEditor(
                    task = selectedTask,
                    onDismiss = dismiss,
                    onSave = { title, prompt, schedule -> viewModel.edit(selectedTask, prompt, schedule, title, dismiss) }
                )
                TaskDialog.Delete -> HigActionDialog(
                    title = stringResource(R.string.task_delete, selectedTask.title),
                    message = null,
                    primaryActionLabel = stringResource(R.string.delete),
                    primaryActionColor = MaterialTheme.colorScheme.error,
                    onPrimaryAction = {
                        viewModel.delete(selectedTask)
                        dismiss()
                    },
                    onDismissRequest = dismiss,
                    secondaryActionLabel = stringResource(R.string.cancel),
                    onSecondaryAction = dismiss
                )
            }
        }
    }
}


internal enum class CloudTaskCapabilityLoadState { IDLE, LOADING, LOADED, FAILED }

internal fun cloudScheduledTaskCreateAllowed(prompt: String, threadId: String?, state: CloudTaskCapabilityLoadState): Boolean =
    prompt.isNotBlank() && threadId != null && state == CloudTaskCapabilityLoadState.LOADED

@Composable
private fun CloudScheduledTasksSection() {
    val context = LocalContext.current
    val session = remember(context) { MainCloudConversationHost.forApplication(context) }
    val cloudState by session.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var tasks by remember { mutableStateOf<List<CloudScheduledTask>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var prompt by rememberSaveable { mutableStateOf("") }
    var schedule by rememberSaveable { mutableStateOf("@every 1d") }
    var selectedModelId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedThreadId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingTask by remember { mutableStateOf<CloudScheduledTask?>(null) }
    var executionTask by remember { mutableStateOf<CloudScheduledTask?>(null) }
    var executionText by remember { mutableStateOf("") }
    var createCapabilities by remember { mutableStateOf<CloudScheduledTaskCapabilities?>(null) }
    var createCapabilityState by remember { mutableStateOf(CloudTaskCapabilityLoadState.IDLE) }
    var createCapabilityRetry by remember { mutableStateOf(0) }
    var createMcpTools by remember { mutableStateOf<List<String>>(emptyList()) }
    var createSkills by remember { mutableStateOf<List<CloudScheduledSkillBinding>>(emptyList()) }

    fun reload() {
        if (!cloudState.connected) {
            tasks = emptyList()
            return
        }
        scope.launch {
            runCatching { session.listScheduledTasks() }
                .onSuccess { tasks = it; error = null }
                .onFailure { error = it.localizedMessage ?: context.getString(R.string.cloud_task_update_failed) }
        }
    }

    val availableCloudThreads = remember(cloudState.threads) { cloudState.threads.filterNot { it.archived } }
    LaunchedEffect(cloudState.connected, cloudState.accountEpoch) { reload() }
    LaunchedEffect(cloudState.accountEpoch, cloudState.conversationId, availableCloudThreads) {
        val current = selectedThreadId
        if (current !in availableCloudThreads.map { it.id }) {
            selectedThreadId = cloudState.conversationId?.takeIf { id -> availableCloudThreads.any { it.id == id } }
                ?: availableCloudThreads.firstOrNull()?.id
        }
    }
    LaunchedEffect(showCreate, selectedThreadId, cloudState.accountEpoch, createCapabilityRetry) {
        val threadId = selectedThreadId
        if (showCreate && threadId != null) {
            createCapabilityState = CloudTaskCapabilityLoadState.LOADING
            createCapabilities = null
            runCatching { session.scheduledTaskCapabilities(threadId) }
                .onSuccess { capabilities ->
                    createCapabilities = capabilities
                    createMcpTools = capabilities.tools.map { it.ref }
                    createSkills = capabilities.skills.map { it.binding }
                    createCapabilityState = CloudTaskCapabilityLoadState.LOADED
                }
                .onFailure { createCapabilityState = CloudTaskCapabilityLoadState.FAILED }
        } else if (!showCreate) {
            createCapabilities = null
            createCapabilityState = CloudTaskCapabilityLoadState.IDLE
        } else {
            createCapabilityState = CloudTaskCapabilityLoadState.FAILED
        }
    }
    if (!cloudState.connected && tasks.isEmpty()) return

    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.cloud_task_section), style = MaterialTheme.typography.titleSmall, color = settingsMaterialColors().secondaryLabel)
            if (availableCloudThreads.isNotEmpty()) {
                Button(onClick = { showCreate = true }) { Text(stringResource(R.string.cloud_task_create_short)) }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (cloudState.connected && availableCloudThreads.isEmpty()) {
            Text(stringResource(R.string.cloud_task_no_thread), style = MaterialTheme.typography.bodySmall, color = settingsMaterialColors().secondaryLabel)
        }
        if (tasks.isEmpty()) {
            Text(stringResource(R.string.cloud_task_empty), style = MaterialTheme.typography.bodySmall, color = settingsMaterialColors().secondaryLabel)
        } else tasks.forEach { task ->
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(task.prompt, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    CloudScheduledTaskStatus(task)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.cloud_task_edit_short), Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable { editingTask = task }.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(if (task.enabled) R.string.task_pause else R.string.task_enable), Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable {
                            scope.launch { runCatching { session.toggleScheduledTask(task, !task.enabled) }
                                .onSuccess { updated -> tasks = tasks.map { if (it.id == updated.id) updated else it } }
                                .onFailure { error = it.localizedMessage ?: context.getString(R.string.cloud_task_update_failed) } }
                        }.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.cloud_task_history), Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable {
                            scope.launch { runCatching { session.listScheduledTaskRuns(task) }.onSuccess { runs -> executionTask = task; executionText = runs.joinToString("\n\n") { run -> cloudScheduledTaskExecutionSummary(run) }
                                    .ifBlank { context.getString(R.string.cloud_task_history_empty) } }.onFailure { error = it.localizedMessage ?: context.getString(R.string.cloud_task_update_failed) } }
                        }.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.cloud_task_run_now), Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable {
                            scope.launch { runCatching { session.runScheduledTask(task) }
                                .onSuccess { updated -> tasks = tasks.map { if (it.id == updated.id) updated else it } }
                                .onFailure { error = it.localizedMessage ?: context.getString(R.string.cloud_task_run_failed) } }
                        }.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.task_menu_delete), Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable {
                            scope.launch { runCatching { session.deleteScheduledTask(task) }
                                .onSuccess { deleted -> if (deleted) tasks = tasks.filterNot { it.id == task.id } }
                                .onFailure { error = it.localizedMessage ?: context.getString(R.string.cloud_task_delete_failed) } }
                        }.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (executionTask != null) {
        HigActionDialog(
            title = stringResource(R.string.cloud_task_history_title),
            message = executionText,
            primaryActionLabel = stringResource(R.string.close),
            onPrimaryAction = { executionTask = null },
            onDismissRequest = { executionTask = null }
        )
    }

    if (showCreate) {
        var expanded by remember { mutableStateOf(false) }
        HigActionDialog(
            title = stringResource(R.string.cloud_task_create_title),
            message = null,
            primaryActionLabel = stringResource(R.string.cloud_task_create_short),
            onPrimaryAction = {
                val threadId = selectedThreadId ?: return@HigActionDialog
                val modelId = selectedModelId
                scope.launch {
                    runCatching {
                        session.createScheduledTask(
                            threadId,
                            prompt.trim(),
                            schedule.trim(),
                            ZoneId.systemDefault().id,
                            modelConfigId = modelId,
                            mcpTools = createMcpTools,
                            skillBindings = createSkills
                        )
                    }.onSuccess { created ->
                        tasks = tasks + created
                        prompt = ""
                        selectedModelId = null
                        showCreate = false
                        error = null
                    }.onFailure { error = it.localizedMessage ?: context.getString(R.string.cloud_task_create_failed) }
                }
            },
            onDismissRequest = { showCreate = false },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { showCreate = false },
            isPrimaryActionEnabled = cloudScheduledTaskCreateAllowed(prompt, selectedThreadId, createCapabilityState),
            maxWidth = 400.dp
        ) {
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                var threadMenuExpanded by remember { mutableStateOf(false) }
                Box {
                    val selectedThread = availableCloudThreads.firstOrNull { it.id == selectedThreadId }
                    Button(onClick = { threadMenuExpanded = true }, enabled = availableCloudThreads.isNotEmpty()) {
                        Text(selectedThread?.title ?: stringResource(R.string.cloud_task_choose_thread))
                    }
                    DropdownMenu(expanded = threadMenuExpanded, onDismissRequest = { threadMenuExpanded = false }) {
                        availableCloudThreads.forEach { thread ->
                            DropdownMenuItem(
                                text = { Text(thread.title) },
                                onClick = { selectedThreadId = thread.id; threadMenuExpanded = false }
                            )
                        }
                    }
                }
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
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = settingsTextFieldColors()
                )
                Box {
                    val selected = cloudState.cloudModels.firstOrNull { it.id == selectedModelId }
                    Button(onClick = { expanded = true }) {
                        Text(selected?.label ?: stringResource(R.string.cloud_task_account_default_model))
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.cloud_task_account_default_model)) },
                            onClick = { selectedModelId = null; expanded = false }
                        )
                        cloudState.cloudModels.forEach { model ->
                            DropdownMenuItem(
                                text = { Text(model.label) },
                                onClick = { selectedModelId = model.id; expanded = false }
                            )
                        }
                    }
                }
                when (createCapabilityState) {
                    CloudTaskCapabilityLoadState.LOADING -> Text(stringResource(R.string.cloud_task_capabilities_loading), style = MaterialTheme.typography.bodySmall, color = settingsMaterialColors().secondaryLabel)
                    CloudTaskCapabilityLoadState.FAILED -> Column {
                        Text(stringResource(R.string.cloud_task_capabilities_create_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { createCapabilityRetry++ }) { Text(stringResource(R.string.retry)) }
                    }
                    else -> Unit
                }
                createCapabilities?.let { capabilities ->
                    CloudTaskCapabilityPicker(
                        title = stringResource(R.string.cloud_task_tools_label),
                        options = capabilities.tools.map { it.ref to it.label },
                        selected = createMcpTools.toSet(),
                        onToggle = { key -> createMcpTools = if (key in createMcpTools) createMcpTools - key else createMcpTools + key }
                    )
                    CloudTaskCapabilityPicker(
                        title = stringResource(R.string.cloud_task_skills_label),
                        options = capabilities.skills.map { skillBindingKey(it.binding) to it.label },
                        selected = createSkills.map(::skillBindingKey).toSet(),
                        onToggle = { key ->
                            val binding = capabilities.skills.firstOrNull { skillBindingKey(it.binding) == key }?.binding ?: return@CloudTaskCapabilityPicker
                            createSkills = if (key in createSkills.map(::skillBindingKey)) createSkills.filterNot { skillBindingKey(it) == key } else createSkills + binding
                        }
                    )
                }
            }
        }
    }

    editingTask?.let { task ->
        CloudScheduledTaskEditor(task, cloudState.cloudModels, session, onDismiss = { editingTask = null }) { editedPrompt, editedSchedule, modelId, mcpTools, skillBindings ->
            scope.launch {
                val patch = buildJsonObject {
                    put("prompt", editedPrompt)
                    put("schedule", editedSchedule)
                    put("modelConfigId", modelId?.let(::JsonPrimitive) ?: JsonNull)
                    put("mcpTools", kotlinx.serialization.json.JsonArray(mcpTools.map(::JsonPrimitive)))
                    put("skillBindings", buildJsonArray {
                        skillBindings.forEach { binding -> add(buildJsonObject {
                            put("id", binding.id)
                            put("digest", binding.digest)
                            put("index", binding.index)
                            put("enabled", binding.enabled)
                        }) }
                    })
                }
                runCatching { session.updateScheduledTask(task, patch) }
                    .onSuccess { updated -> tasks = tasks.map { if (it.id == updated.id) updated else it }; editingTask = null; error = null }
                    .onFailure { error = it.localizedMessage ?: context.getString(R.string.cloud_task_update_failed) }
            }
        }
    }
}

@Composable
private fun CloudScheduledTaskEditor(task: CloudScheduledTask, modelOptions: List<cn.nabr.chatwithchat.data.cloud.CloudModelRef>, session: cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation, onDismiss: () -> Unit, onSave: (String, String, String?, List<String>, List<CloudScheduledSkillBinding>) -> Unit) {
    var prompt by rememberSaveable(task.id) { mutableStateOf(task.prompt) }
    var schedule by rememberSaveable(task.id) { mutableStateOf(task.schedule) }
    var modelId by rememberSaveable(task.id) { mutableStateOf(task.modelConfigId) }
    var mcpTools by remember(task.id) { mutableStateOf(task.mcpTools) }
    var skillBindings by remember(task.id) { mutableStateOf(task.skillBindings) }
    var capabilities by remember(task.id) { mutableStateOf<CloudScheduledTaskCapabilities?>(null) }
    var capabilityState by remember(task.id) { mutableStateOf(CloudTaskCapabilityLoadState.LOADING) }
    var capabilityRetry by remember(task.id) { mutableStateOf(0) }
    LaunchedEffect(task.id, capabilityRetry) {
        capabilityState = CloudTaskCapabilityLoadState.LOADING
        runCatching { session.scheduledTaskCapabilities(task.threadId) }
            .onSuccess { capabilities = it; capabilityState = CloudTaskCapabilityLoadState.LOADED }
            .onFailure { capabilities = null; capabilityState = CloudTaskCapabilityLoadState.FAILED }
    }
    var expanded by remember { mutableStateOf(false) }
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
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = settingsTextFieldColors()
            )
            Box {
                Button(onClick = { expanded = true }) {
                    Text(modelOptions.firstOrNull { it.id == modelId }?.label ?: stringResource(R.string.cloud_task_account_default_model))
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cloud_task_account_default_model)) },
                        onClick = { modelId = null; expanded = false }
                    )
                    modelOptions.forEach { model ->
                        DropdownMenuItem(
                            text = { Text(model.label) },
                            onClick = { modelId = model.id; expanded = false }
                        )
                    }
                }
            }
            when (capabilityState) {
                CloudTaskCapabilityLoadState.LOADING -> Text(stringResource(R.string.cloud_task_capabilities_loading), style = MaterialTheme.typography.bodySmall, color = settingsMaterialColors().secondaryLabel)
                CloudTaskCapabilityLoadState.FAILED -> Column {
                    Text(stringResource(R.string.cloud_task_capabilities_edit_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { capabilityRetry++ }) { Text(stringResource(R.string.retry)) }
                }
                else -> Unit
            }
            val options = capabilities ?: CloudScheduledTaskCapabilities(emptyList(), emptyList())
            CloudTaskCapabilityPicker(
                title = stringResource(R.string.cloud_task_tools_label),
                options = options.tools.map { it.ref to it.label } + task.mcpTools.filter { saved -> options.tools.none { it.ref == saved } }.map { it to stringResource(R.string.cloud_task_unavailable_tool) },
                selected = mcpTools.toSet(),
                onToggle = { key -> mcpTools = if (key in mcpTools) mcpTools - key else mcpTools + key }
            )
            CloudTaskCapabilityPicker(
                title = stringResource(R.string.cloud_task_skills_label),
                options = options.skills.map { skillBindingKey(it.binding) to it.label } + task.skillBindings.filter { saved -> options.skills.none { skillBindingKey(it.binding) == skillBindingKey(saved) } }.map { skillBindingKey(it) to stringResource(R.string.cloud_task_unavailable_skill) },
                selected = skillBindings.map(::skillBindingKey).toSet(),
                onToggle = { key ->
                    val found = options.skills.firstOrNull { skillBindingKey(it.binding) == key }?.binding
                        ?: task.skillBindings.firstOrNull { skillBindingKey(it) == key }
                        ?: return@CloudTaskCapabilityPicker
                    skillBindings = if (key in skillBindings.map(::skillBindingKey)) skillBindings.filterNot { skillBindingKey(it) == key } else skillBindings + found
                }
            )
        }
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
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = settingsMaterialColors().secondaryLabel)
        options.distinctBy { it.first }.forEach { (key, label) ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { onToggle(key) }.padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked = key in selected, onCheckedChange = { onToggle(key) })
                Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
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

internal data class CloudScheduledTaskTimes(val next: String?, val last: String?)

internal fun cloudScheduledTaskExecutionSummary(
    execution: cn.nabr.chatwithchat.data.cloud.CloudScheduledTaskExecution,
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
private fun CloudScheduledTaskStatus(task: CloudScheduledTask) {
    val stateRes = when (cloudScheduledTaskState(task)) {
        CloudScheduledTaskState.RUNNING -> R.string.cloud_task_status_running
        CloudScheduledTaskState.FAILED -> R.string.cloud_task_status_failed
        CloudScheduledTaskState.SUCCEEDED -> R.string.cloud_task_status_succeeded
        CloudScheduledTaskState.CANCELLED -> R.string.cloud_task_status_cancelled
        CloudScheduledTaskState.ENABLED -> R.string.task_filter_enabled
        CloudScheduledTaskState.PAUSED -> R.string.task_filter_paused
    }
    val times = cloudScheduledTaskTimes(task)
    Text(
        text = stringResource(
            R.string.cloud_task_summary,
            stringResource(stateRes),
            task.schedule,
            task.timezone,
            times.next ?: stringResource(R.string.cloud_task_none),
            times.last ?: stringResource(R.string.cloud_task_none)
        ) + (task.lastRunStatus?.let { " · 最近执行：$it" } ?: "") + (task.lastRunError?.let { " · $it" } ?: ""),
        style = MaterialTheme.typography.bodySmall,
        color = settingsMaterialColors().secondaryLabel
    )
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
                            color = colors.secondaryLabel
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

private enum class TaskFilter(@param:StringRes val label: Int, @param:StringRes val emptyLabel: Int) {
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
