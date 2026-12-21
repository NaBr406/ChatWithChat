package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yogesharc.thinkingorbs.OrbState
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.database.entity.ToolProgressState
import cn.nabr.chatwithchat.data.database.entity.ToolProgressStatus
import cn.nabr.chatwithchat.data.tool.TOOL_ARGUMENTS_TOO_LARGE
import cn.nabr.chatwithchat.data.tool.TOOL_BUDGET_EXCEEDED_PREFIX
import cn.nabr.chatwithchat.presentation.common.AppleGreen
import cn.nabr.chatwithchat.presentation.common.AppleRed
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.common.LocalToolPermissionRequester
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors

private const val WEB_SEARCH_TOOL = "web_search"
private const val FETCH_URL_TOOL = "fetch_url"
private const val CURRENT_DATETIME_TOOL = "current_datetime"
private const val DEVICE_LOCATION_TOOL = "device_location"
private const val ADD_SCHEDULE_TOOL = "add_schedule"
private const val SET_ALARM_TOOL = "set_alarm"
private const val ASK_USER_QUESTION_TOOL = "ask_user_question"
private const val TOOL_PERMISSION_DENIED = "tool_permission_denied"

internal fun ToolProgressState.orbState(): OrbState {
    if (status == ToolProgressStatus.Waiting) return OrbState.Waiting
    return when (toolName) {
        WEB_SEARCH_TOOL, "search_memory", "search_conversations", "discover_tools" -> OrbState.Searching
        ASK_USER_QUESTION_TOOL -> OrbState.Waiting
        else -> OrbState.Working
    }
}

@Composable
internal fun RequestToolPermissionsForLiveFailure(
    toolProgress: List<ToolProgressState>,
    contentIdentity: Any,
    isRetryReady: Boolean,
    onRetry: () -> Unit
) {
    val latestFailureIndex = toolProgress.indexOfLast { state ->
        state.errorCode == TOOL_PERMISSION_DENIED &&
            (state.toolName == ADD_SCHEDULE_TOOL || state.toolName == SET_ALARM_TOOL)
    }
    val latestFailure = toolProgress.getOrNull(latestFailureIndex) ?: return
    val requester = LocalToolPermissionRequester.current
    var shouldRetry by remember(contentIdentity, latestFailureIndex, latestFailure) { mutableStateOf(false) }
    LaunchedEffect(contentIdentity, latestFailureIndex, latestFailure) {
        requester.requestToolPermissions(latestFailure.toolName) { granted ->
            shouldRetry = granted
        }
    }
    val retry by rememberUpdatedState(onRetry)
    LaunchedEffect(shouldRetry, isRetryReady) {
        if (shouldRetry && isRetryReady) {
            shouldRetry = false
            retry()
        }
    }
}

@Composable
internal fun ToolActivityLine(
    state: ToolProgressState,
    onRetryAfterPermission: (() -> Unit)?,
    asCard: Boolean = false
) {
    if (asCard) {
        SettingsMaterialGroup {
            Text(
                text = state.annotationText(isPermissionGranted = false),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = if (state.status == ToolProgressStatus.Failed) {
                    MaterialTheme.colorScheme.error
                } else settingsMaterialColors().secondaryLabel,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        return
    }
    val toolPermissionRequester = LocalToolPermissionRequester.current
    var showPermissionRationale by remember(state.toolName, state.label) { mutableStateOf(false) }
    var isPermissionGranted by remember(state.toolName, state.label, state.errorCode) { mutableStateOf(false) }
    val isPermissionFailure = state.errorCode == TOOL_PERMISSION_DENIED
    val canOpenPermissionRationale = isPermissionFailure && !isPermissionGranted && onRetryAfterPermission != null

    Text(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = canOpenPermissionRationale) { showPermissionRationale = true }
            .padding(vertical = 2.dp),
        text = state.annotationText(isPermissionGranted),
        style = MaterialTheme.typography.labelSmall,
        color = state.annotationColor(isPermissionGranted),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )

    if (showPermissionRationale && onRetryAfterPermission != null) {
        HigActionDialog(
            title = stringResource(
                R.string.tool_permission_rationale_title,
                state.toolDisplayName()
            ),
            message = stringResource(R.string.tool_permission_chat_description),
            primaryActionLabel = stringResource(R.string.next),
            onPrimaryAction = {
                showPermissionRationale = false
                toolPermissionRequester.requestToolPermissions(state.toolName) { granted ->
                    isPermissionGranted = granted
                    if (granted) onRetryAfterPermission()
                }
            },
            onDismissRequest = {},
            isDismissible = false
        )
    }
}

@Composable
private fun ToolProgressState.annotationText(isPermissionGranted: Boolean): String {
    val primary = primaryText()
    val detail = secondaryText(isPermissionGranted)
    return if (detail.isNullOrBlank()) primary else "$primary · $detail"
}

@Composable
private fun ToolProgressState.annotationColor(isPermissionGranted: Boolean): Color = when {
    isPermissionGranted -> AppleGreen
    status == ToolProgressStatus.Failed -> AppleRed
    else -> settingsMaterialColors().tertiaryLabel
}

@Composable
internal fun ToolProgressState.primaryText(): String = when (status) {
    ToolProgressStatus.Waiting -> stringResource(R.string.cloud_tool_waiting)
    ToolProgressStatus.Running -> when (toolName) {
        WEB_SEARCH_TOOL -> stringResource(R.string.tool_web_search_running)
        FETCH_URL_TOOL -> stringResource(R.string.tool_fetch_url_running)
        CURRENT_DATETIME_TOOL -> stringResource(R.string.tool_current_datetime_running)
        DEVICE_LOCATION_TOOL -> stringResource(R.string.tool_device_location_running)
        ADD_SCHEDULE_TOOL -> stringResource(R.string.tool_add_schedule_running)
        SET_ALARM_TOOL -> stringResource(R.string.tool_set_alarm_running)
        ASK_USER_QUESTION_TOOL -> stringResource(R.string.tool_ask_user_question_running)
        else -> stringResource(R.string.tool_running)
    }
    ToolProgressStatus.Finished -> when (toolName) {
        WEB_SEARCH_TOOL -> stringResource(R.string.tool_web_search_finished)
        FETCH_URL_TOOL -> stringResource(R.string.tool_fetch_url_finished)
        CURRENT_DATETIME_TOOL -> stringResource(R.string.tool_current_datetime_finished)
        DEVICE_LOCATION_TOOL -> stringResource(R.string.tool_device_location_finished)
        ADD_SCHEDULE_TOOL -> stringResource(R.string.tool_add_schedule_finished)
        SET_ALARM_TOOL -> stringResource(R.string.tool_set_alarm_finished)
        ASK_USER_QUESTION_TOOL -> stringResource(R.string.tool_ask_user_question_finished)
        else -> stringResource(R.string.tool_finished)
    }
    ToolProgressStatus.Failed -> when (toolName) {
        WEB_SEARCH_TOOL -> stringResource(R.string.tool_web_search_failed)
        FETCH_URL_TOOL -> stringResource(R.string.tool_fetch_url_failed)
        CURRENT_DATETIME_TOOL -> stringResource(R.string.tool_current_datetime_failed)
        DEVICE_LOCATION_TOOL -> stringResource(R.string.tool_device_location_failed)
        ADD_SCHEDULE_TOOL -> stringResource(R.string.tool_add_schedule_failed)
        SET_ALARM_TOOL -> stringResource(R.string.tool_set_alarm_failed)
        ASK_USER_QUESTION_TOOL -> stringResource(R.string.tool_ask_user_question_failed)
        else -> stringResource(R.string.tool_failed)
    }
    ToolProgressStatus.Interrupted -> stringResource(R.string.tool_interrupted)
}

@Composable
private fun ToolProgressState.secondaryText(isPermissionGranted: Boolean): String? = when (status) {
    ToolProgressStatus.Failed -> when {
        isPermissionGranted -> stringResource(R.string.tool_permission_granted_retry)
        errorCode == TOOL_PERMISSION_DENIED -> stringResource(R.string.tool_permission_required)
        // A budget refusal is not a tool malfunction, and `tool_budget_exceeded:max_tool_calls_per_chat`
        // means nothing to the person reading it.
        message.orEmpty().contains(TOOL_BUDGET_EXCEEDED_PREFIX) ->
            stringResource(R.string.tool_error_budget_exhausted)
        message.orEmpty().contains(TOOL_ARGUMENTS_TOO_LARGE) ->
            stringResource(R.string.tool_error_arguments_too_large)
        else -> message ?: label.ifBlank { toolDisplayName() }
    }
    ToolProgressStatus.Running,
    ToolProgressStatus.Finished -> label.ifBlank { if (hasSpecificStatusText()) "" else toolDisplayName() }
    ToolProgressStatus.Waiting,
    ToolProgressStatus.Interrupted -> label.ifBlank { toolDisplayName() }
}

@Composable
private fun ToolProgressState.toolDisplayName(): String = when (toolName) {
    WEB_SEARCH_TOOL -> stringResource(R.string.tool_web_search_title)
    FETCH_URL_TOOL -> stringResource(R.string.tool_fetch_url_title)
    CURRENT_DATETIME_TOOL -> stringResource(R.string.tool_current_datetime_title)
    DEVICE_LOCATION_TOOL -> stringResource(R.string.tool_device_location_title)
    ADD_SCHEDULE_TOOL -> stringResource(R.string.tool_add_schedule_title)
    SET_ALARM_TOOL -> stringResource(R.string.tool_set_alarm_title)
    ASK_USER_QUESTION_TOOL -> stringResource(R.string.tool_ask_user_question_title)
    else -> toolName.replace('_', ' ')
}

private fun ToolProgressState.hasSpecificStatusText(): Boolean = when (toolName) {
    WEB_SEARCH_TOOL, FETCH_URL_TOOL, CURRENT_DATETIME_TOOL, DEVICE_LOCATION_TOOL,
    ADD_SCHEDULE_TOOL, SET_ALARM_TOOL, ASK_USER_QUESTION_TOOL -> true
    else -> false
}
