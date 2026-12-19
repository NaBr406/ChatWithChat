package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.data.cloud.prepareCloudModel
import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.presentation.ui.chat.CloudModelUploadConsent
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost

/** The original platform/model editor remains the only source of device API keys. */
@Composable
internal fun CloudModelSyncSettings(platform: PlatformV2, models: List<PlatformModelV2>, reload: () -> Unit) {
    val context = LocalContext.current
    val session = remember(context.applicationContext) { MainCloudConversationHost.forApplication(context) }
    val status by session.state.collectAsStateWithLifecycle()
    if (!status.connected || !status.byok) return

    var selecting by remember(platform.uid, status.profileRevision) { mutableStateOf(false) }
    var consent by remember(platform, status.profileRevision) { mutableStateOf<CloudModelUploadConsent?>(null) }
    var requested by remember(platform.uid, status.profileRevision) { mutableStateOf(false) }
    var automatic by remember(consent) { mutableStateOf(false) }
    val available = (listOf(platform.model) + models.filter { it.enabled }.map { it.modelId })
        .filter(String::isNotBlank).distinct().mapNotNull { model -> prepareCloudModel(platform, model, status.byokProtocols) }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text("云端模型", style = MaterialTheme.typography.titleSmall)
        if (available.isEmpty()) Text("当前平台配置只在设备使用。此实例尚不支持这个平台的协议或请求设置。自定义请求头不会同步。")
        else {
            Text("本机直连仍使用设备密钥。只在确认后向当前云实例传送所选密钥。")
            TextButton(enabled = !status.busy, onClick = {
                reload()
                requested = false
                selecting = true
            }) { Text("选择要同步到云端的模型") }
        }
        if (platform.uid in status.autoSyncPlatformUids) {
            Text("已允许同步此设备以后修改的密钥，仅限现在已授权的云模型。")
            TextButton(enabled = !status.busy, onClick = {
                requested = true
                session.stopModelAutoSync(platform.uid)
            }) { Text("关闭自动同步") }
        }
        if ((requested || platform.uid in status.autoSyncPlatformUids) && status.note.isNotBlank()) Text(status.note)
    }
    if (selecting) AlertDialog(
        onDismissRequest = { selecting = false },
        title = { Text("选择一个模型") },
        text = {
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                available.forEach { model ->
                    TextButton(enabled = !status.busy, onClick = {
                        consent = session.prepareModelUpload(platform, model.upstreamModel)
                        selecting = false
                    }) { Text(model.upstreamModel) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { selecting = false }) { Text("取消") } }
    )
    consent?.let { confirmation ->
        AlertDialog(
            onDismissRequest = { consent = null },
            title = { Text("同步这个模型的 API 密钥？") },
            text = {
                Column {
                    Text("实例：" + confirmation.origin + "\n模型：" + confirmation.plan.upstreamModel +
                        "\n服务：" + confirmation.plan.baseUrl + " · " + confirmation.plan.protocol +
                        "\n只发送此平台的一个密钥、模型名和服务地址。不会发送聊天记录、系统提示词、自定义请求头或其他密钥。其他登录设备可使用云模型，不会下载密钥。")
                    Row {
                        Checkbox(checked = automatic, onCheckedChange = { automatic = it })
                        Text("此设备以后修改密钥时，同步到同一云模型")
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !status.busy, onClick = {
                    consent = null
                    requested = true
                    session.uploadModel(confirmation, platform, automatic)
                }) { Text("确认同步") }
            },
            dismissButton = { TextButton(onClick = { consent = null }) { Text("取消") } }
        )
    }
}
