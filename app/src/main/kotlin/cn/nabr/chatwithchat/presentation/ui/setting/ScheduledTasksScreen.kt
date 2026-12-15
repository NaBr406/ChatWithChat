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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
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
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.data.schedule.ChatTaskStore
import cn.nabr.chatwithchat.data.schedule.ScheduleSpec
import cn.nabr.chatwithchat.data.schedule.parseChatTaskSchedule
import cn.nabr.chatwithchat.presentation.common.AppleBlue
import cn.nabr.chatwithchat.presentation.common.AppleOrange
import cn.nabr.chatwithchat.presentation.common.ApplePurple
import cn.nabr.chatwithchat.presentation.common.AppleRed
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
import cn.nabr.chatwithchat.presentation.ui.chat.TaskEditErrors
import cn.nabr.chatwithchat.presentation.ui.chat.scheduledTimeSummary
import cn.nabr.chatwithchat.presentation.ui.chat.taskNextRun
import java.time.ZoneId
import java.time.format.TextStyle

@Composable
internal fun ScheduledTasksScreen(
    onBack: () -> Unit,
    openNewChat: () -> Unit,
    openChat: (Int) -> Unit,
    viewModel: ChatTasksViewModel = hiltViewModel()
) {
    val tasks by remember(viewModel) { viewModel.observe(null) }.collectAsStateWithLifecycle(emptyList())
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
                TaskDialog.Details -> ScheduledTaskDetails(selectedTask, dismiss)
                TaskDialog.Edit -> ScheduledTaskEditor(
                    task = selectedTask,
                    onDismiss = dismiss,
                    onSave = { title, prompt, schedule -> viewModel.edit(selectedTask, prompt, schedule, title, dismiss) }
                )
                TaskDialog.Delete -> HigActionDialog(
                    title = stringResource(R.string.task_delete, selectedTask.title),
                    message = null,
                    primaryActionLabel = stringResource(R.string.delete),
                    primaryActionColor = AppleRed,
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
private fun ScheduledTaskDetails(task: ChatScheduledTask, onDismiss: () -> Unit) {
    val colors = settingsMaterialColors()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.grouped,
        title = { Text(task.title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(taskNextRun(task), color = colors.secondaryLabel)
                Text("${task.schedule} · ${task.zoneId}", color = colors.secondaryLabel)
                task.lastStatus?.let { Text(it, color = colors.secondaryLabel) }
                if (task.chatId == null) Text(stringResource(R.string.task_chat_deleted), color = colors.secondaryLabel)
                Spacer(Modifier.height(4.dp))
                Text(task.prompt)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } }
    )
}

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
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = settingsMaterialColors().grouped,
        title = { Text(stringResource(R.string.edit)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.task_title)) },
                    singleLine = true,
                    colors = colors
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.task_prompt)) },
                    minLines = 2,
                    maxLines = 6,
                    colors = colors
                )
                OutlinedTextField(
                    value = schedule,
                    onValueChange = { schedule = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.task_schedule)) },
                    supportingText = { Text(stringResource(R.string.task_schedule_examples)) },
                    singleLine = true,
                    colors = colors
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && prompt.isNotBlank() && schedule.isNotBlank(),
                onClick = { onSave(title, prompt, schedule) }
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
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
