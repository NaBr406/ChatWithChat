package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.Button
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.cloud.CloudScheduledSkillBinding
import cn.nabr.chatwithchat.data.cloud.CloudScheduledTask
import cn.nabr.chatwithchat.data.cloud.CloudTaskRecommendation
import cn.nabr.chatwithchat.data.cloud.onDevice
import cn.nabr.chatwithchat.presentation.common.SettingsFieldTitle
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.SettingsTopAppBar
import cn.nabr.chatwithchat.presentation.common.settingsButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsCanvasBackground
import cn.nabr.chatwithchat.presentation.common.settingsCheckboxColors
import cn.nabr.chatwithchat.presentation.common.settingsDropdownMenuItemColors
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import cn.nabr.chatwithchat.presentation.ui.chat.ChatTasksViewModel
import cn.nabr.chatwithchat.presentation.ui.chat.CloudScheduledTaskCapabilities
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import cn.nabr.chatwithchat.presentation.ui.chat.TaskEditErrors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal val TaskEditorFieldShape = RoundedCornerShape(10.dp)

@Composable
internal fun ScheduledTaskEditorScreen(
    scopeType: String,
    taskId: String?,
    recommendationId: String? = null,
    onBack: () -> Unit,
    viewModel: ChatTasksViewModel = hiltViewModel()
) {
    TaskEditErrors(viewModel)
    val normalizedId = taskId?.takeIf { it.isNotBlank() }
    val normalizedRecId = recommendationId?.takeIf { it.isNotBlank() }
    when {
        scopeType == SCHEDULED_TASK_SCOPE_CLOUD && normalizedId == null -> {
            CloudScheduledTaskCreateScreenContent(
                recommendationId = normalizedRecId,
                onBack = onBack
            )
        }
        scopeType == SCHEDULED_TASK_SCOPE_CLOUD && normalizedId != null -> {
            CloudScheduledTaskEditScreenContent(taskId = normalizedId, onBack = onBack)
        }
        normalizedId != null -> {
            LocalScheduledTaskEditScreenContent(
                taskId = normalizedId,
                viewModel = viewModel,
                onBack = onBack
            )
        }
        else -> {
            LaunchedEffect(Unit) { onBack() }
        }
    }
}

internal fun recommendationInitialScheduleText(rec: CloudTaskRecommendation): String {
    val zone = runCatching { ZoneId.of(rec.timezone) }.getOrElse { ZoneId.systemDefault() }
    if (rec.schedule.equals("@once", ignoreCase = true)) {
        val local = rec.nextRunAt?.let { raw ->
            runCatching {
                Instant.parse(raw).atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"))
            }.getOrNull()
        } ?: rec.scheduleSpec.date?.let { "${it}T${rec.scheduleSpec.time}" }
        if (!local.isNullOrBlank()) return "once $local"
    }
    return rec.schedule
}

internal fun recommendationInitialEndDateText(rec: CloudTaskRecommendation): String {
    rec.scheduleSpec.endDate?.takeIf { it.isNotBlank() }?.let { return it }
    val raw = rec.endAt ?: return ""
    val zone = runCatching { ZoneId.of(rec.timezone) }.getOrElse { ZoneId.systemDefault() }
    return runCatching {
        Instant.parse(raw).atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    }.getOrDefault("")
}

@Composable
private fun CloudScheduledTaskCreateScreenContent(
    recommendationId: String?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val session = remember(context) { MainCloudConversationHost.forApplication(context) }
    val cloudState by session.state.collectAsStateWithLifecycle()
    val availableCloudThreads = remember(cloudState.threads) { cloudState.threads.filterNot { it.archived } }
    val cloudOnlyModels = remember(cloudState.cloudModels) { cloudState.cloudModels.filterNot { it.onDevice } }
    val recommendation = remember(cloudState.taskRecommendations, recommendationId) {
        recommendationId?.let { id -> cloudState.taskRecommendations.firstOrNull { it.id == id } }
    }
    val colors = settingsMaterialColors()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var prompt by rememberSaveable(recommendationId) {
        mutableStateOf(recommendation?.prompt.orEmpty())
    }
    var schedule by rememberSaveable(recommendationId) {
        mutableStateOf(recommendation?.let(::recommendationInitialScheduleText) ?: "daily 09:00")
    }
    var endDate by rememberSaveable(recommendationId) {
        mutableStateOf(recommendation?.let(::recommendationInitialEndDateText).orEmpty())
    }
    var selectedModelId by rememberSaveable(recommendationId) { mutableStateOf<String?>(null) }
    var selectedThreadId by rememberSaveable(recommendationId) {
        mutableStateOf(
            recommendation?.sourceThreadId?.takeIf { id -> availableCloudThreads.any { it.id == id } }
        )
    }
    var capabilities by remember { mutableStateOf<CloudScheduledTaskCapabilities?>(null) }
    var capabilityState by remember { mutableStateOf(CloudTaskCapabilityLoadState.IDLE) }
    var capabilityRetry by remember { mutableIntStateOf(0) }
    // Explicit empty selection by default (never silently auto-select all available MCP tools & skills).
    var mcpTools by remember(recommendationId) { mutableStateOf<List<String>>(emptyList()) }
    var skills by remember(recommendationId) { mutableStateOf<List<CloudScheduledSkillBinding>>(emptyList()) }
    var initializedRecommendedTools by remember(recommendationId) { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var creatingThread by remember { mutableStateOf(false) }
    val acceptClientRequestId = remember(recommendationId) { UUID.randomUUID().toString() }

    LaunchedEffect(cloudState.connected) {
        if (!cloudState.connected) onBack()
    }

    LaunchedEffect(cloudState.connected, cloudState.accountEpoch, cloudState.threadsLoaded) {
        if (cloudState.connected && !cloudState.threadsLoaded) {
            session.refreshDrawer()
        }
    }

    LaunchedEffect(cloudState.accountEpoch, cloudState.conversationId, availableCloudThreads, recommendation?.sourceThreadId) {
        if (selectedThreadId != null && selectedThreadId !in availableCloudThreads.map { it.id }) {
            selectedThreadId = null
        }
        if (selectedThreadId == null) {
            val recSource = recommendation?.sourceThreadId?.takeIf { id -> availableCloudThreads.any { it.id == id } }
            selectedThreadId = when {
                recSource != null -> recSource
                // When creating from a recommendation without a valid source thread, do not silently bind to an unrelated thread.
                recommendation != null -> null
                else -> cloudState.conversationId?.takeIf { id -> availableCloudThreads.any { it.id == id } }
                    ?: availableCloudThreads.firstOrNull()?.id
            }
        }
    }

    LaunchedEffect(selectedThreadId, cloudState.accountEpoch, cloudState.threadsLoaded, capabilityRetry) {
        val threadId = selectedThreadId
        if (threadId == null) {
            capabilities = null
            capabilityState = if (recommendation != null) {
                CloudTaskCapabilityLoadState.IDLE
            } else if (cloudState.threadsLoaded) {
                CloudTaskCapabilityLoadState.FAILED
            } else {
                CloudTaskCapabilityLoadState.LOADING
            }
            return@LaunchedEffect
        }
        capabilityState = CloudTaskCapabilityLoadState.LOADING
        capabilities = null
        runCatching { session.scheduledTaskCapabilities(threadId) }
            .onSuccess { loaded ->
                capabilities = loaded
                if (recommendation != null && !initializedRecommendedTools) {
                    val availableRefs = loaded.tools.mapTo(HashSet()) { it.ref }
                    mcpTools = recommendation.suggestedMcpTools.filter { it in availableRefs }
                    skills = emptyList()
                    initializedRecommendedTools = true
                }
                capabilityState = CloudTaskCapabilityLoadState.LOADED
            }
            .onFailure {
                capabilityState = CloudTaskCapabilityLoadState.FAILED
            }
    }

    val canSubmit = !isSaving && !creatingThread &&
        cloudScheduledTaskCreateAllowed(prompt, selectedThreadId, capabilityState) &&
        schedule.isNotBlank()

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = colors.primaryLabel,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            SettingsTopAppBar(
                title = recommendation?.title ?: stringResource(R.string.cloud_task_create_title),
                onNavigationClick = onBack,
                navigationEnabled = !isSaving
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            SettingsMaterialGroup {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TaskSelectorField(
                        title = stringResource(R.string.cloud_task_choose_thread),
                        selectedLabel = availableCloudThreads.firstOrNull { it.id == selectedThreadId }?.title
                            ?: stringResource(R.string.cloud_task_select_or_create_thread),
                        options = availableCloudThreads.map { it.id to it.title },
                        selectedKey = selectedThreadId,
                        enabled = !isSaving && !creatingThread && availableCloudThreads.isNotEmpty(),
                        onSelect = { selectedThreadId = it }
                    )

                    TextButton(
                        enabled = !isSaving && !creatingThread,
                        colors = settingsTextButtonColors(),
                        onClick = {
                            creatingThread = true
                            scope.launch {
                                val title = recommendation?.title?.take(48)
                                    ?: context.getString(R.string.cloud_task_new_thread_title_default)
                                runCatching { session.createCloudThreadForTask(title) }
                                    .onSuccess { created ->
                                        selectedThreadId = created.id
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(
                                            err.localizedMessage ?: context.getString(R.string.cloud_task_create_failed)
                                        )
                                    }
                                creatingThread = false
                            }
                        }
                    ) {
                        Text(stringResource(R.string.cloud_task_create_new_thread))
                    }

                    Column {
                        SettingsFieldTitle(title = stringResource(R.string.cloud_task_prompt))
                        OutlinedTextField(
                            value = prompt,
                            onValueChange = { prompt = it },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isSaving,
                            minLines = 4,
                            maxLines = 10,
                            shape = TaskEditorFieldShape,
                            colors = settingsTextFieldColors()
                        )
                    }

                    Column {
                        SettingsFieldTitle(
                            title = stringResource(R.string.cloud_task_schedule),
                            helpText = stringResource(R.string.task_schedule_examples)
                        )
                        OutlinedTextField(
                            value = schedule,
                            onValueChange = { schedule = it },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isSaving,
                            singleLine = true,
                            shape = TaskEditorFieldShape,
                            colors = settingsTextFieldColors()
                        )
                    }

                    if (!schedule.trim().startsWith("once", ignoreCase = true) &&
                        !schedule.trim().equals("@once", ignoreCase = true)
                    ) {
                        Column {
                            SettingsFieldTitle(
                                title = stringResource(R.string.cloud_task_end_date_label),
                                helpText = stringResource(R.string.cloud_task_end_date_help)
                            )
                            OutlinedTextField(
                                value = endDate,
                                onValueChange = { endDate = it },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !isSaving,
                                singleLine = true,
                                placeholder = {
                                    Text(
                                        text = stringResource(R.string.cloud_task_end_date_placeholder),
                                        color = colors.tertiaryLabel
                                    )
                                },
                                shape = TaskEditorFieldShape,
                                colors = settingsTextFieldColors()
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            SettingsMaterialGroup {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val defaultModelLabel = stringResource(R.string.cloud_task_account_default_model)
                    TaskSelectorField(
                        title = stringResource(R.string.cloud_task_choose_model),
                        selectedLabel = cloudOnlyModels.firstOrNull { it.id == selectedModelId }?.label
                            ?: defaultModelLabel,
                        options = listOf<Pair<String?, String>>(null to defaultModelLabel) +
                            cloudOnlyModels.map { it.id to it.label },
                        selectedKey = selectedModelId,
                        enabled = !isSaving,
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
                            enabled = !isSaving,
                            onToggle = { key -> mcpTools = if (key in mcpTools) mcpTools - key else mcpTools + key }
                        )
                        CloudTaskCapabilityPicker(
                            title = stringResource(R.string.cloud_task_skills_label),
                            options = loaded.skills.map { skillBindingKey(it.binding) to it.label },
                            selected = skills.map(::skillBindingKey).toSet(),
                            enabled = !isSaving,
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

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                enabled = canSubmit,
                shape = TaskEditorFieldShape,
                colors = settingsButtonColors(),
                onClick = {
                    val threadId = selectedThreadId ?: return@Button
                    isSaving = true
                    val trimmedEndDate = endDate.trim().takeIf { it.isNotEmpty() }
                    scope.launch {
                        runCatching {
                            if (recommendation != null) {
                                session.acceptTaskRecommendation(
                                    recommendationId = recommendation.id,
                                    threadId = threadId,
                                    prompt = prompt.trim(),
                                    schedule = schedule.trim(),
                                    timezone = ZoneId.systemDefault().id,
                                    endAt = trimmedEndDate,
                                    modelConfigId = selectedModelId,
                                    mcpTools = mcpTools,
                                    skillBindings = skills,
                                    clientRequestId = acceptClientRequestId
                                )
                            } else {
                                session.createScheduledTask(
                                    threadId = threadId,
                                    prompt = prompt.trim(),
                                    schedule = schedule.trim(),
                                    timezone = ZoneId.systemDefault().id,
                                    endAt = trimmedEndDate,
                                    modelConfigId = selectedModelId,
                                    mcpTools = mcpTools,
                                    skillBindings = skills
                                )
                            }
                        }.onSuccess {
                            isSaving = false
                            onBack()
                        }.onFailure { err ->
                            isSaving = false
                            snackbarHostState.showSnackbar(
                                err.localizedMessage ?: context.getString(R.string.cloud_task_create_failed)
                            )
                        }
                    }
                }
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = colors.canvas
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(stringResource(R.string.cloud_task_create_short))
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CloudScheduledTaskEditScreenContent(
    taskId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val session = remember(context) { MainCloudConversationHost.forApplication(context) }
    val cloudState by session.state.collectAsStateWithLifecycle()
    val colors = settingsMaterialColors()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val task = remember(cloudState.cloudScheduledTasks, taskId) {
        cloudState.cloudScheduledTasks.firstOrNull { it.id == taskId }
    }
    var taskHydrating by remember(taskId) { mutableStateOf(task == null && cloudState.connected) }
    var taskLoadError by remember(taskId) { mutableStateOf<String?>(null) }
    var taskRetry by remember(taskId) { mutableIntStateOf(0) }
    var isSaving by remember { mutableStateOf(false) }

    LaunchedEffect(cloudState.connected) {
        if (!cloudState.connected) onBack()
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
            .onSuccess { taskHydrating = false }
            .onFailure {
                taskHydrating = false
                taskLoadError = context.getString(R.string.cloud_task_load_failed)
            }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = colors.primaryLabel,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.cloud_task_edit_title),
                onNavigationClick = onBack,
                navigationEnabled = !isSaving
            )
        }
    ) { innerPadding ->
        when {
            task == null && taskHydrating -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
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
                        .padding(innerPadding)
                )
            }
            task == null -> {
                TaskUnavailableMessage(
                    message = stringResource(R.string.task_unavailable),
                    onRetry = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                )
            }
            else -> {
                CloudScheduledTaskEditForm(
                    task = task,
                    modelOptions = cloudState.cloudModels,
                    isSaving = isSaving,
                    loadCapabilities = { session.scheduledTaskCapabilities(task.threadId) },
                    onSave = { editedPrompt, editedSchedule, editedEndDate, modelId, mcpTools, skillBindings ->
                        isSaving = true
                        scope.launch {
                            val patch = buildJsonObject {
                                put("prompt", editedPrompt)
                                put("schedule", editedSchedule)
                                put("endAt", editedEndDate?.let(::JsonPrimitive) ?: JsonNull)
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
                            runCatching { session.updateScheduledTask(task, patch) }
                                .onSuccess {
                                    isSaving = false
                                    onBack()
                                }
                                .onFailure { err ->
                                    isSaving = false
                                    snackbarHostState.showSnackbar(
                                        err.localizedMessage ?: context.getString(R.string.cloud_task_update_failed)
                                    )
                                }
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding()
                        .padding(horizontal = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun CloudScheduledTaskEditForm(
    task: CloudScheduledTask,
    modelOptions: List<CloudModelRef>,
    isSaving: Boolean,
    loadCapabilities: suspend () -> CloudScheduledTaskCapabilities,
    onSave: (String, String, String?, String?, List<String>, List<CloudScheduledSkillBinding>) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = settingsMaterialColors()
    val safeZone = remember(task.timezone) {
        runCatching { ZoneId.of(task.timezone) }.getOrElse { ZoneId.systemDefault() }
    }
    var prompt by rememberSaveable(task.id) { mutableStateOf(task.prompt) }
    var schedule by rememberSaveable(task.id) { mutableStateOf(task.schedule) }
    var endDate by rememberSaveable(task.id) {
        mutableStateOf(
            task.endAt?.let { raw ->
                runCatching { Instant.parse(raw).atZone(safeZone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) }.getOrDefault("")
            }.orEmpty()
        )
    }
    var modelId by rememberSaveable(task.id) { mutableStateOf(task.modelConfigId) }
    var mcpTools by remember(task.id) { mutableStateOf(task.mcpTools) }
    var skillBindings by remember(task.id) { mutableStateOf(task.skillBindings) }
    var capabilities by remember(task.id) { mutableStateOf<CloudScheduledTaskCapabilities?>(null) }
    var capabilityState by remember(task.id) { mutableStateOf(CloudTaskCapabilityLoadState.LOADING) }
    var capabilityRetry by remember(task.id) { mutableIntStateOf(0) }

    LaunchedEffect(task.id, capabilityRetry) {
        capabilityState = CloudTaskCapabilityLoadState.LOADING
        runCatching { loadCapabilities() }
            .onSuccess {
                capabilities = it
                capabilityState = CloudTaskCapabilityLoadState.LOADED
            }
            .onFailure {
                capabilities = null
                capabilityState = CloudTaskCapabilityLoadState.FAILED
            }
    }

    Column(modifier = modifier) {
        Spacer(modifier = Modifier.height(12.dp))

        SettingsMaterialGroup {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column {
                    SettingsFieldTitle(title = stringResource(R.string.cloud_task_prompt))
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isSaving,
                        minLines = 4,
                        maxLines = 10,
                        shape = TaskEditorFieldShape,
                        colors = settingsTextFieldColors()
                    )
                }

                Column {
                    SettingsFieldTitle(
                        title = stringResource(R.string.cloud_task_schedule),
                        helpText = stringResource(R.string.task_schedule_examples)
                    )
                    OutlinedTextField(
                        value = schedule,
                        onValueChange = { schedule = it },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isSaving,
                        singleLine = true,
                        shape = TaskEditorFieldShape,
                        colors = settingsTextFieldColors()
                    )
                }

                if (!schedule.trim().startsWith("once", ignoreCase = true) &&
                    !schedule.trim().equals("@once", ignoreCase = true)
                ) {
                    Column {
                        SettingsFieldTitle(
                            title = stringResource(R.string.cloud_task_end_date_label),
                            helpText = stringResource(R.string.cloud_task_end_date_help)
                        )
                        OutlinedTextField(
                            value = endDate,
                            onValueChange = { endDate = it },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isSaving,
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.cloud_task_end_date_placeholder),
                                    color = colors.tertiaryLabel
                                )
                            },
                            shape = TaskEditorFieldShape,
                            colors = settingsTextFieldColors()
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        SettingsMaterialGroup {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val defaultModelLabel = stringResource(R.string.cloud_task_account_default_model)
                TaskSelectorField(
                    title = stringResource(R.string.cloud_task_choose_model),
                    selectedLabel = modelOptions.firstOrNull { it.id == modelId }?.label ?: defaultModelLabel,
                    options = listOf<Pair<String?, String>>(null to defaultModelLabel) +
                        modelOptions.map { it.id to it.label },
                    selectedKey = modelId,
                    enabled = !isSaving,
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
                    enabled = !isSaving,
                    onToggle = { key -> mcpTools = if (key in mcpTools) mcpTools - key else mcpTools + key }
                )
                CloudTaskCapabilityPicker(
                    title = stringResource(R.string.cloud_task_skills_label),
                    options = options.skills.map { skillBindingKey(it.binding) to it.label } +
                        task.skillBindings
                            .filter { saved -> options.skills.none { skillBindingKey(it.binding) == skillBindingKey(saved) } }
                            .map { skillBindingKey(it) to stringResource(R.string.cloud_task_unavailable_skill) },
                    selected = skillBindings.map(::skillBindingKey).toSet(),
                    enabled = !isSaving,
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

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            enabled = !isSaving && prompt.isNotBlank() && schedule.isNotBlank(),
            shape = TaskEditorFieldShape,
            colors = settingsButtonColors(),
            onClick = { onSave(prompt.trim(), schedule.trim(), endDate.trim().takeIf { it.isNotEmpty() }, modelId, mcpTools, skillBindings) }
        ) {
            if (isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = colors.canvas
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(stringResource(R.string.save))
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun LocalScheduledTaskEditScreenContent(
    taskId: String,
    viewModel: ChatTasksViewModel,
    onBack: () -> Unit
) {
    val localTasks by remember(viewModel) { viewModel.observe(null) }.collectAsStateWithLifecycle(null)
    val task = remember(localTasks, taskId) { localTasks?.firstOrNull { it.taskId == taskId } }
    val colors = settingsMaterialColors()

    var title by rememberSaveable(task?.taskId) { mutableStateOf(task?.title.orEmpty()) }
    var prompt by rememberSaveable(task?.taskId) { mutableStateOf(task?.prompt.orEmpty()) }
    var schedule by rememberSaveable(task?.taskId) { mutableStateOf(task?.schedule.orEmpty()) }
    var isSaving by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .settingsCanvasBackground(),
        containerColor = Color.Transparent,
        contentColor = colors.primaryLabel,
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.task_menu_edit),
                onNavigationClick = onBack,
                navigationEnabled = !isSaving
            )
        }
    ) { innerPadding ->
        if (localTasks == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.5.dp,
                    color = colors.primaryLabel
                )
            }
            return@Scaffold
        }
        if (task == null || task.chatId == null) {
            TaskUnavailableMessage(
                message = stringResource(R.string.task_unavailable),
                onRetry = null,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            SettingsMaterialGroup {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column {
                        SettingsFieldTitle(title = stringResource(R.string.task_title))
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isSaving,
                            singleLine = true,
                            shape = TaskEditorFieldShape,
                            colors = settingsTextFieldColors()
                        )
                    }

                    Column {
                        SettingsFieldTitle(title = stringResource(R.string.task_prompt))
                        OutlinedTextField(
                            value = prompt,
                            onValueChange = { prompt = it },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isSaving,
                            minLines = 4,
                            maxLines = 10,
                            shape = TaskEditorFieldShape,
                            colors = settingsTextFieldColors()
                        )
                    }

                    Column {
                        SettingsFieldTitle(
                            title = stringResource(R.string.task_schedule),
                            helpText = stringResource(R.string.task_schedule_examples)
                        )
                        OutlinedTextField(
                            value = schedule,
                            onValueChange = { schedule = it },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isSaving,
                            singleLine = true,
                            shape = TaskEditorFieldShape,
                            colors = settingsTextFieldColors()
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                enabled = !isSaving && title.isNotBlank() && prompt.isNotBlank() && schedule.isNotBlank(),
                shape = TaskEditorFieldShape,
                colors = settingsButtonColors(),
                onClick = {
                    isSaving = true
                    viewModel.edit(
                        task = task,
                        prompt = prompt.trim(),
                        schedule = schedule.trim(),
                        title = title.trim(),
                        onError = { isSaving = false },
                        onSaved = {
                            isSaving = false
                            onBack()
                        }
                    )
                }
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = colors.canvas
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(stringResource(R.string.save))
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> TaskSelectorField(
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
                shape = TaskEditorFieldShape,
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
    enabled: Boolean,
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
                    .toggleable(
                        value = isSelected,
                        enabled = enabled,
                        role = Role.Checkbox,
                        onValueChange = { onToggle(key) }
                    )
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = null,
                        enabled = enabled,
                        colors = settingsCheckboxColors()
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled) colors.primaryLabel else colors.tertiaryLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
