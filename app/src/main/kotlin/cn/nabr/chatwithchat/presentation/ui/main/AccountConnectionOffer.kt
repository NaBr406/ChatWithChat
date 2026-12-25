package cn.nabr.chatwithchat.presentation.ui.main

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CLOUD_QUESTION_CHAT_ID
import cn.nabr.chatwithchat.presentation.ui.chat.AskUserQuestionDialog
import cn.nabr.chatwithchat.presentation.common.HigActionDialog
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import java.net.URI

@Composable
internal fun AccountConnectionOffer() {
    val session = MainCloudConversationHost.forApplication(LocalContext.current)
    val connections = session.connections ?: return
    val state by connections.state.collectAsStateWithLifecycle()
    val cloud by session.state.collectAsStateWithLifecycle()
    if (!cloud.connected) return
    val context = LocalContext.current
    LaunchedEffect(state.generation, state.deviceToolsUnavailable) {
        if (state.deviceToolsUnavailable && connections.consumeDeviceToolsNotice(state.generation)) {
            Toast.makeText(context, R.string.cloud_device_tools_unavailable, Toast.LENGTH_LONG).show()
        }
    }
    val questions by connections.questions.queued.collectAsStateWithLifecycle()
    questions.firstOrNull { it.chatId == CLOUD_QUESTION_CHAT_ID }?.let { question ->
        AskUserQuestionDialog(
            pending = question,
            onSubmit = { answers -> connections.questions.submit(question.requestId, answers) },
            onCancel = { connections.questions.cancel(question.requestId) }
        )
        return
    }
    state.prompt?.let { prompt ->
        val request = prompt.approval
        if (request.kind == "device") {
            if (request.threadId != null && request.threadId != cloud.conversationId) return
            key(prompt) { CloudDeviceApproval(connections, prompt) }
        } else {
            HigActionDialog(
                title = stringResource(R.string.mcp_cloud_high_risk_request),
                message = stringResource(R.string.mcp_cloud_target, request.host, request.name),
                detail = request.arguments.toString(),
                primaryActionLabel = stringResource(R.string.mcp_cloud_allow),
                onPrimaryAction = { connections.decide(prompt, true) },
                onDismissRequest = { connections.decide(prompt, false) },
                secondaryActionLabel = stringResource(R.string.mcp_cloud_deny),
                onSecondaryAction = { connections.decide(prompt, false) }
            )
        }
        return
    }
    val offer = state.offer ?: return
    val summary = stringResource(R.string.connection_import_scope, offer.origin, offer.account, offer.models.size, offer.servers.size)
    val detail = buildList {
        offer.models.groupBy { URI(it.baseUrl).host }.forEach { (host, models) ->
            add("$host · ${models.joinToString { it.upstreamModel }}")
        }
        offer.servers.forEach { add("MCP · ${it.host} · ${it.label}") }
    }.joinToString("\n")
    HigActionDialog(
        title = stringResource(R.string.connection_import_title),
        message = summary + "\n" + stringResource(if (state.failed) R.string.connection_import_retry else R.string.connection_import_info),
        detail = detail,
        isDismissible = !state.busy,
        isPrimaryActionEnabled = !state.busy && !cloud.busy,
        primaryActionLabel = stringResource(if (state.busy) R.string.connection_import_busy else R.string.connection_import_confirm),
        onPrimaryAction = { connections.approve(offer, session::refreshCloudModels) },
        onDismissRequest = { connections.dismiss(offer) },
        secondaryActionLabel = stringResource(R.string.connection_import_skip),
        onSecondaryAction = { connections.dismiss(offer) }
    )
}
