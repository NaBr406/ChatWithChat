package cn.nabr.chatwithchat.presentation.ui.setting

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.presentation.common.SettingsMaterialGroup
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudState

/** Shared cloud roles are shown inside the existing model screen, even on a device with no local keys. */
@Composable
internal fun CloudAccountModelRoles(session: MainCloudConversation, state: MainCloudState) {
    LaunchedEffect(state.accountEpoch, state.answerRoleAvailable, state.nativeMemoryRoles) {
        session.refreshCloudModels()
    }
    val epoch = state.accountEpoch
    val answer = state.answerRole
    val memory = state.nativeMemory
    var chooseAnswer by remember(epoch, answer) { mutableStateOf(false) }
    var chooseMemory by remember(epoch, memory) { mutableStateOf(false) }
    var showOutcome by remember(epoch) { mutableStateOf(false) }
    val modelName: (String?) -> String = { id ->
        state.cloudModels.firstOrNull { it.id == id }?.label ?: if (id == null) "未设置" else "需重新核对"
    }

    SettingsMaterialGroup {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("账号云端模型", style = MaterialTheme.typography.titleSmall)
            Text("这里的设置在同账号设备间同步，不影响本机直连，也不下载 API 密钥。")
            if (state.answerRoleAvailable) {
                Text("默认答复：" + (answer?.let { modelName(it.modelConfigId) } ?: "状态未确认"))
                TextButton(enabled = !state.busy && answer != null, onClick = { chooseAnswer = true }) {
                    Text("选择默认答复模型")
                }
                if (state.cloudModelId != null && answer?.modelConfigId != null) {
                    TextButton(enabled = !state.busy, onClick = session::useAccountAnswerModel) {
                        Text("本机聊天改用账号默认")
                    }
                }
            }
            if ("observer" in state.nativeMemoryRoles) {
                Text("账号云记忆：" + when (memory?.enabled) {
                    true -> if (memory.paused) "已暂停" else "开启"
                    false -> "关闭"
                    null -> "状态未确认"
                })
                if (memory?.enabled == true) {
                    if (state.accountMemoryControls) Text(if (memory.sourceRecall) "允许召回相关原文" else "仅共享画像，未授权跨会话原文")
                    Text("观察：" + modelName(memory.observerModelConfigId))
                    if ("reflector" in state.nativeMemoryRoles)
                        Text("反思：" + modelName(memory.reflectorModelConfigId))
                }
                TextButton(enabled = !state.busy && memory != null &&
                    (memory.enabled || state.cloudModels.isNotEmpty()), onClick = { chooseMemory = true }) {
                    Text(if (memory?.enabled == true) "清空并关闭云记忆" else "选择模型并启用云记忆")
                }
            }
            if (state.cloudModels.isEmpty()) Text("没有可用云模型。可在现有平台设置里选择要同步的模型。")
            TextButton(enabled = !state.busy, onClick = {
                showOutcome = true
                session.refreshCloudModels()
            }) { Text("刷新云端设置") }
            if (showOutcome && state.note.isNotBlank()) Text(state.note)
        }
    }

    if (chooseAnswer && answer != null) {
        var choice by remember(epoch, answer) {
            mutableStateOf(state.cloudModels.firstOrNull { it.id == answer.modelConfigId })
        }
        AlertDialog(
            title = { Text("默认答复模型") },
            text = {
                Column {
                    Text("未在聊天里另选模型时，同账号设备使用这个默认模型。")
                    CloudRoleSelection("默认答复", choice, state.cloudModels, true, { choice = it })
                }
            },
            onDismissRequest = { chooseAnswer = false },
            confirmButton = {
                TextButton(enabled = !state.busy && choice?.id != answer.modelConfigId, onClick = {
                    chooseAnswer = false
                    showOutcome = true
                    session.setAccountAnswerModel(epoch, answer, choice)
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { chooseAnswer = false }) { Text("取消") } }
        )
    }

    if (chooseMemory && memory != null) {
        var sourceRecall by remember(epoch, memory) { mutableStateOf(false) }
        var observer by remember(epoch, memory) { mutableStateOf<CloudModelRef?>(null) }
        var reflector by remember(epoch, memory) { mutableStateOf<CloudModelRef?>(null) }
        AlertDialog(
            title = { Text(if (memory.enabled) "清空并关闭此账号的云记忆？" else "为此账号开启云记忆？") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text("当前实例：" + state.origin)
                    if (memory.enabled) {
                        Text("关闭会停止账号级回忆并清除已有的派生记忆，不删原始云聊天，不撤回已发送给模型的内容。再次开启不回填以前的聊天。")
                    } else {
                        Text("开启后，后续符合条件的云聊天会交给所选观察模型提取记忆，可选反思模型整理派生记忆。相关记忆可能交给答复模型。不会上传设备旧聊天，也不会回填之前的云聊天。")
                        if (state.accountMemoryControls) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = sourceRecall, onCheckedChange = { sourceRecall = it })
                                Text("允许同一答复模型版本召回其他会话的相关用户原文")
                            }
                            Text("不勾选时，跨会话只共享用户画像和偏好。可在聊天页暂停或清空。")
                        }
                        CloudRoleSelection("观察模型", observer, state.cloudModels, false, { observer = it })
                        if ("reflector" in state.nativeMemoryRoles) {
                            CloudRoleSelection("反思模型（可选）", reflector, state.cloudModels, true, { reflector = it })
                        }
                        observer?.let { Text("观察服务：" + it.baseUrl) }
                        reflector?.let { Text("反思服务：" + it.baseUrl) }
                    }
                }
            },
            onDismissRequest = { chooseMemory = false },
            confirmButton = {
                TextButton(enabled = !state.busy && (memory.enabled || observer != null), onClick = {
                    chooseMemory = false
                    showOutcome = true
                    session.setNativeMemory(epoch, memory, observer, reflector, sourceRecall)
                }) { Text(if (memory.enabled) "确认关闭" else "确认启用") }
            },
            dismissButton = { TextButton(onClick = { chooseMemory = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun CloudRoleSelection(
    label: String,
    selected: CloudModelRef?,
    models: List<CloudModelRef>,
    optional: Boolean,
    onSelect: (CloudModelRef?) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(label + "：" + (selected?.label ?: if (optional) "不设置" else "选择"))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false },
            modifier = Modifier.heightIn(max = 260.dp)) {
            if (optional) DropdownMenuItem(text = { Text("不设置") }, onClick = {
                open = false
                onSelect(null)
            })
            models.forEach { model ->
                DropdownMenuItem(text = { Text(model.label + " · " + model.upstreamModel) }, onClick = {
                    open = false
                    onSelect(model)
                })
            }
        }
    }
}
