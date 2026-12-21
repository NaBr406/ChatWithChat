package cn.nabr.chatwithchat.presentation.ui.main

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.attachment.DocumentTextExtractor
import cn.nabr.chatwithchat.data.cloud.AccountConnections
import cn.nabr.chatwithchat.data.cloud.ApprovalPrompt
import cn.nabr.chatwithchat.data.cloud.DeviceConsent
import cn.nabr.chatwithchat.data.cloud.DeviceModelChoice
import cn.nabr.chatwithchat.data.cloud.taskNames
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.LocalToolPermissionRequester
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

@Composable
internal fun CloudDeviceApproval(connections: AccountConnections, prompt: ApprovalPrompt) {
    val request = prompt.approval
    val permissions = LocalToolPermissionRequester.current
    val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        connections.decide(prompt, uri != null, DeviceConsent(document = uri))
    }
    val needsModel = request.name == "create_scheduled_task"
    var choices by remember { mutableStateOf<List<DeviceModelChoice>?>(null) }
    var selected by remember { mutableStateOf<DeviceModelChoice?>(null) }
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(prompt) {
        if (needsModel) {
            choices = try {
                connections.modelChoices(prompt)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                emptyList()
            }
            selected = choices?.singleOrNull()
        }
    }
    val title = when (request.name) {
        "web_search" -> R.string.cloud_device_search_title
        "fetch_url" -> R.string.cloud_device_page_title
        "device_location" -> R.string.cloud_device_location_title
        "add_schedule" -> R.string.cloud_device_calendar_title
        "set_alarm" -> R.string.cloud_device_alarm_title
        "create_scheduled_task" -> R.string.cloud_device_create_task_title
        "update_scheduled_task" -> R.string.cloud_device_update_task_title
        "list_scheduled_tasks" -> R.string.cloud_device_list_tasks_title
        "read_device_document" -> R.string.cloud_device_document_title
        "ask_user_question" -> R.string.cloud_device_question_title
        else -> R.string.cloud_device_time_title
    }
    val message = when (request.name) {
        "web_search" -> R.string.cloud_device_search_message
        "fetch_url" -> R.string.cloud_device_page_message
        "device_location" -> R.string.cloud_device_location_message
        "add_schedule", "set_alarm" -> R.string.cloud_device_write_message
        "list_scheduled_tasks" -> R.string.cloud_device_list_message
        in taskNames -> R.string.cloud_device_task_message
        "read_device_document" -> R.string.cloud_device_document_message
        "ask_user_question" -> R.string.cloud_device_question_message
        else -> R.string.cloud_device_time_message
    }
    val lines = mutableListOf<String>()
    for ((field, value) in request.arguments) {
        val label = when (field) {
            "title" -> R.string.cloud_device_title
            "start_time" -> R.string.cloud_device_start
            "end_time" -> R.string.cloud_device_end
            "duration_minutes" -> R.string.cloud_device_minutes
            "description" -> R.string.cloud_device_notes
            "location" -> R.string.cloud_device_place
            "all_day" -> R.string.cloud_device_all_day
            "message" -> R.string.cloud_device_label
            "hour" -> R.string.cloud_device_hour
            "minute" -> R.string.cloud_device_minute
            "days" -> R.string.cloud_device_days
            "schedule" -> R.string.cloud_device_schedule
            "enabled" -> R.string.cloud_device_enabled
            "taskId" -> R.string.cloud_device_task_number
            "prompt" -> R.string.cloud_device_prompt
            "offset" -> R.string.cloud_device_offset
            else -> null
        }
        val text = when {
            field == "questions" -> (value as JsonArray).joinToString("\n") { question ->
                (question as kotlinx.serialization.json.JsonObject).getValue("question").jsonPrimitive.content
            }
            value is JsonArray -> value.joinToString(", ") { it.jsonPrimitive.content }
            value is JsonPrimitive && !value.isString && value.content in setOf("true", "false") ->
                stringResource(if (value.content == "true") R.string.cloud_device_yes else R.string.cloud_device_no)
            else -> value.jsonPrimitive.content
        }
        lines.add(if (label == null) text else stringResource(R.string.cloud_device_field, stringResource(label), text))
    }
    HigActionDialog(
        title = stringResource(title),
        message = stringResource(message),
        detail = lines.joinToString("\n"),
        primaryActionLabel = stringResource(if (request.name == "read_device_document") R.string.cloud_device_choose else R.string.mcp_cloud_allow),
        isPrimaryActionEnabled = !waiting && (!needsModel || selected != null),
        onPrimaryAction = {
            if (!waiting) {
                waiting = true
                when (request.name) {
                    "read_device_document" -> document.launch(arrayOf("text/*", DocumentTextExtractor.PDF_MIME_TYPE, DocumentTextExtractor.DOCX_MIME_TYPE))
                    "device_location", "set_alarm", "add_schedule" -> permissions.requestToolPermissions(request.name) { granted ->
                        connections.decide(prompt, true, DeviceConsent(permissionGranted = granted))
                    }
                    else -> connections.decide(prompt, true, DeviceConsent(model = selected))
                }
            }
        },
        onDismissRequest = { connections.decide(prompt, false) },
        secondaryActionLabel = stringResource(R.string.mcp_cloud_deny),
        onSecondaryAction = { connections.decide(prompt, false) }
    ) {
        if (needsModel && choices?.isEmpty() == true) Text(stringResource(R.string.cloud_device_model_missing))
        choices.orEmpty().forEach { choice ->
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected === choice, role = Role.RadioButton, onClick = { selected = choice }),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = selected === choice, onClick = null)
                Text(choice.label)
            }
        }
    }
}
