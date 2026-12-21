package cn.nabr.chatwithchat.presentation.ui.chat

import android.icu.text.DateFormat
import android.icu.util.TimeZone
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.presentation.common.AppleRed
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.common.settingsTextButtonColors
import cn.nabr.chatwithchat.presentation.common.settingsTextFieldColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

@Composable
internal fun WithConversationTaskHeader(
    chatId: Int,
    viewModel: ChatTasksViewModel? = null,
    content: @Composable ((@Composable () -> Unit)?) -> Unit
) {
    val taskViewModel = if (chatId > 0) viewModel ?: hiltViewModel<ChatTasksViewModel>() else null
    val tasks = if (taskViewModel != null) {
        TaskEditErrors(taskViewModel)
        key(chatId, taskViewModel) {
            remember { taskViewModel.observe(chatId) }.collectAsStateWithLifecycle(emptyList()).value
        }
    } else {
        emptyList()
    }
    val header: (@Composable () -> Unit)? = if (taskViewModel != null && tasks.isNotEmpty()) {
        { key(chatId) { ConversationTaskHeader(tasks, taskViewModel) } }
    } else {
        null
    }
    content(header)
}

@Composable
private fun ConversationTaskHeader(tasks: List<ChatScheduledTask>, viewModel: ChatTasksViewModel) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    val orderedTasks = remember(tasks) { tasks.sortedBy { it.nextRunAt ?: Long.MAX_VALUE } }
    val task = orderedTasks.first()
    val colors = settingsMaterialColors()
    val rotation = animateFloatAsState(if (isExpanded) 0f else 180f, tween(200), label = "taskChevron")
    val clickLabel = stringResource(if (isExpanded) R.string.collapse else R.string.expand)
    val summaryStyle = MaterialTheme.typography.bodyMedium

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = clickLabel) { isExpanded = !isExpanded }
                .heightIn(min = 44.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.secondaryLabel)
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = task.title,
                    modifier = Modifier.weight(1f, fill = false),
                    color = colors.secondaryLabel,
                    style = summaryStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text("·", color = colors.secondaryLabel, style = summaryStyle)
                Text(
                    text = taskRunSummary(task),
                    color = colors.secondaryLabel,
                    style = summaryStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = rotation.value },
                tint = colors.secondaryLabel
            )
        }
        AnimatedVisibility(
            visible = isExpanded,
            modifier = Modifier.weight(1f, fill = false),
            enter = expandVertically(tween(220), expandFrom = Alignment.Top) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(180), shrinkTowards = Alignment.Top) + fadeOut(tween(120))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 152.dp)
                    .padding(horizontal = 1.dp)
                    .background(colors.canvas.copy(alpha = 0.75f))
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                orderedTasks.forEachIndexed { index, entry ->
                    key(entry.taskId) {
                        if (index > 0) {
                            HorizontalDivider(color = colors.separator)
                            Text(entry.title, style = MaterialTheme.typography.labelLarge, color = colors.primaryLabel)
                        }
                        Text(taskNextRun(entry), style = MaterialTheme.typography.bodySmall, color = colors.secondaryLabel)
                        entry.lastStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.secondaryLabel) }
                        TaskDetails(entry, viewModel)
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = colors.separator)
    }
}

@Composable
private fun taskRunSummary(task: ChatScheduledTask): String {
    val nextRun = task.nextRunAt ?: return stringResource(R.string.task_inactive)
    return scheduledTimeSummary(nextRun, task.zoneId)
}

@Composable
internal fun scheduledTimeSummary(runAt: Long, zoneId: String): String {
    val nextRun = Instant.ofEpochSecond(runAt)
    val zone = ZoneId.of(zoneId)
    val today = Instant.now().atZone(zone).toLocalDate()
    val date = nextRun.atZone(zone).toLocalDate()
    val locale = LocalConfiguration.current.locales[0]
    val uses24HourTime = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    return remember(nextRun, zone, today, locale, uses24HourTime) {
        val timeSkeleton = if (uses24HourTime) "Hm" else "hm"
        val skeleton = when {
            date == today || date == today.plusDays(1) -> timeSkeleton
            date.year == today.year -> "MMMd$timeSkeleton"
            else -> "yMMMd$timeSkeleton"
        }
        DateFormat.getInstanceForSkeleton(skeleton, locale).apply {
            timeZone = TimeZone.getTimeZone(zone.id)
        }.format(Date.from(nextRun))
    }.let { formatted ->
        when (date) {
            today -> stringResource(R.string.task_summary_today, formatted)
            today.plusDays(1) -> stringResource(R.string.task_summary_tomorrow, formatted)
            else -> formatted
        }
    }
}

@Composable
internal fun TaskEditErrors(viewModel: ChatTasksViewModel) {
    val error by viewModel.error.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(error) {
        error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearError()
        }
    }
}

@Composable
internal fun taskNextRun(task: ChatScheduledTask): String {
    val nextRun = task.nextRunAt?.let(Instant::ofEpochSecond) ?: return stringResource(R.string.task_inactive)
    val locale = LocalConfiguration.current.locales[0]
    val formatted = remember(nextRun, task.zoneId, locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale).format(nextRun.atZone(ZoneId.of(task.zoneId)))
    }
    return stringResource(R.string.task_next_run, formatted, task.zoneId)
}

@Composable
private fun TaskDetails(
    task: ChatScheduledTask,
    viewModel: ChatTasksViewModel
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    Column {
        Text(task.schedule + " · " + task.zoneId, style = MaterialTheme.typography.labelMedium)
        Text(task.prompt, Modifier.padding(vertical = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(enabled = task.chatId != null, onClick = { editing = true }, colors = settingsTextButtonColors()) {
                Text(stringResource(R.string.edit))
            }
            TextButton(enabled = task.chatId != null, onClick = { viewModel.toggle(task) }, colors = settingsTextButtonColors()) {
                Text(stringResource(if (task.enabled) R.string.task_pause else R.string.task_enable))
            }
            TextButton(onClick = { deleting = true }, colors = settingsTextButtonColors()) {
                Text(stringResource(R.string.delete), color = AppleRed)
            }
        }
    }
    if (editing) {
        var prompt by rememberSaveable { mutableStateOf(task.prompt) }
        var schedule by rememberSaveable { mutableStateOf(task.schedule) }
        val textFieldColors = settingsTextFieldColors()
        HigActionDialog(
            title = task.title,
            message = null,
            primaryActionLabel = stringResource(R.string.save),
            onPrimaryAction = { viewModel.edit(task, prompt, schedule) { editing = false } },
            onDismissRequest = { editing = false },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { editing = false },
            isPrimaryActionEnabled = prompt.isNotBlank() && schedule.isNotBlank(),
            maxWidth = 400.dp
        ) {
            Spacer(modifier = Modifier.height(14.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 8,
                    shape = RoundedCornerShape(10.dp),
                    colors = textFieldColors,
                    label = { Text(stringResource(R.string.task_prompt)) }
                )
                OutlinedTextField(
                    value = schedule,
                    onValueChange = { schedule = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = textFieldColors,
                    label = { Text(stringResource(R.string.task_schedule)) },
                    supportingText = { Text(stringResource(R.string.task_schedule_examples)) }
                )
            }
        }
    }
    if (deleting) {
        HigActionDialog(
            title = stringResource(R.string.task_delete, task.title),
            message = null,
            primaryActionLabel = stringResource(R.string.delete),
            primaryActionColor = AppleRed,
            onPrimaryAction = {
                viewModel.delete(task)
                deleting = false
            },
            onDismissRequest = { deleting = false },
            secondaryActionLabel = stringResource(R.string.cancel),
            onSecondaryAction = { deleting = false }
        )
    }
}
