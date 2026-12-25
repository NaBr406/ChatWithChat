package cn.nabr.chatwithchat.presentation.ui.main

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import cn.nabr.chatwithchat.data.attachment.DocumentTextExtractor
import cn.nabr.chatwithchat.data.cloud.AccountConnections
import cn.nabr.chatwithchat.data.cloud.ApprovalPrompt
import cn.nabr.chatwithchat.data.cloud.DeviceConsent
import cn.nabr.chatwithchat.presentation.common.LocalToolPermissionRequester

@Composable
internal fun CloudDeviceApproval(connections: AccountConnections, prompt: ApprovalPrompt) {
    val request = prompt.approval
    val permissions = LocalToolPermissionRequester.current
    val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        connections.decide(prompt, uri != null, DeviceConsent(document = uri))
    }
    var launched by remember(prompt) { mutableStateOf(false) }
    LaunchedEffect(prompt) {
        if (launched) return@LaunchedEffect
        launched = true
        when (request.name) {
            "read_device_document" -> document.launch(
                arrayOf("text/*", DocumentTextExtractor.PDF_MIME_TYPE, DocumentTextExtractor.DOCX_MIME_TYPE)
            )
            "device_location", "set_alarm", "add_schedule" -> permissions.requestToolPermissions(request.name) { granted ->
                connections.decide(prompt, true, DeviceConsent(permissionGranted = granted))
            }
            else -> connections.decide(prompt, true, DeviceConsent())
        }
    }
}
