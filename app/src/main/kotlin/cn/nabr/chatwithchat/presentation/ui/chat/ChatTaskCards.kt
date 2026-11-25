package cn.nabr.chatwithchat.presentation.ui.chat

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun ConversationTaskCards(chatId: Int, viewModel: ChatTasksViewModel = hiltViewModel()) {
    val tasks by remember(chatId, viewModel) { viewModel.observe(chatId) }.collectAsStateWithLifecycle(emptyList())
    TaskEditErrors(viewModel)
    Column {
        tasks.forEach { task -> androidx.compose.runtime.key(task.taskId) { TaskCard(task, viewModel) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduledTasksScreen(onBack: () -> Unit, openChat: (Int) -> Unit, viewModel: ChatTasksViewModel = hiltViewModel()) {
    val tasks by remember(viewModel) { viewModel.observe(null) }.collectAsStateWithLifecycle(emptyList())
    TaskEditErrors(viewModel)
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.scheduled_tasks)) }, navigationIcon = {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
        })
    }) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            if (tasks.isEmpty()) item { Text(stringResource(R.string.scheduled_tasks_empty), Modifier.padding(16.dp)) }
            items(tasks, key = { it.taskId }) { TaskCard(it, viewModel, openChat) }
        }
    }
}

@Composable
private fun TaskEditErrors(viewModel: ChatTasksViewModel) {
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
private fun TaskCard(task: ChatScheduledTask, viewModel: ChatTasksViewModel, openChat: ((Int) -> Unit)? = null) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val next = task.nextRunAt?.let {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(Instant.ofEpochSecond(it).atZone(ZoneId.of(task.zoneId)))
    }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(12.dp)) {
            Text(task.title, style = MaterialTheme.typography.titleMedium)
            Text(next?.let { stringResource(R.string.task_next_run, it, task.zoneId) } ?: stringResource(R.string.task_inactive))
            if (task.chatId == null) Text(stringResource(R.string.task_chat_deleted))
            task.lastStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        if (expanded) {
            Column(Modifier.padding(horizontal = 12.dp)) {
                Text(task.schedule + " · " + task.zoneId, style = MaterialTheme.typography.labelMedium)
                Text(task.prompt, Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(enabled = task.chatId != null, onClick = { editing = true }) { Text(stringResource(R.string.edit)) }
                    TextButton(enabled = task.chatId != null, onClick = { viewModel.toggle(task) }) {
                        Text(stringResource(if (task.enabled) R.string.task_pause else R.string.task_enable))
                    }
                    TextButton(onClick = { deleting = true }) { Text(stringResource(R.string.delete)) }
                }
                if (openChat != null && task.chatId != null) TextButton(onClick = { openChat(task.chatId) }) { Text(stringResource(R.string.task_open_chat)) }
            }
        }
    }
    if (editing) {
        var prompt by rememberSaveable { mutableStateOf(task.prompt) }
        var schedule by rememberSaveable { mutableStateOf(task.schedule) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text(task.title) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    maxLines = 8,
                    label = { Text(stringResource(R.string.task_prompt)) }
                )
                OutlinedTextField(
                    value = schedule,
                    onValueChange = { schedule = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.task_schedule)) },
                    supportingText = { Text(stringResource(R.string.task_schedule_examples)) }
                )
            }
        }, confirmButton = {
            TextButton(enabled = prompt.isNotBlank() && schedule.isNotBlank(), onClick = {
                viewModel.edit(task, prompt, schedule) { editing = false }
            }) { Text(stringResource(R.string.save)) }
        }, dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.task_delete, task.title)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(task)
                    deleting = false
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
