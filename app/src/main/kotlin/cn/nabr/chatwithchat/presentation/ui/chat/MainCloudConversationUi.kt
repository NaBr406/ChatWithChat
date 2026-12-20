package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudChatTlsTrust
import cn.nabr.chatwithchat.data.cloud.CloudDeviceInfo
import cn.nabr.chatwithchat.data.cloud.CloudRegistrationOffer
import cn.nabr.chatwithchat.data.cloud.CloudChatSourceRef
import cn.nabr.chatwithchat.data.cloud.validSourceQuestion
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun MainCloudConversationControls(vm: ChatViewModel, state: MainCloudState, directIdle: Boolean) {
    val session = vm.cloudConversation
    var settings by remember { mutableStateOf(false) }
    LaunchedEffect(state.selected) {
        if (state.selected && !state.connected && !state.restorePending) settings = true
    }
    var clearConfirmation by remember(state.selected, state.connected, state.profileRevision, state.accountRecall) {
        mutableStateOf<AccountRecallConfirmation?>(null)
    }
    var recallConfirmation by remember(state.selected, state.connected, state.profileRevision, state.accountRecall) {
        mutableStateOf<AccountRecallConfirmation?>(null)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row {
            TextButton(enabled = directIdle && !state.busy, onClick = {
                if (state.selected) session.selectDirect() else vm.selectCloudMode()
            }) { Text(if (state.selected) "本机直连" else "云聊天") }
            if (state.selected) TextButton(enabled = !state.busy, onClick = { settings = true }) {
                Text("云账号")
            }
        }
        if (state.selected) {
            Text(if (state.profileInvalid) "云端连接设置无效，请先修复。" else
                "云聊天 · 仅文字，不发送本机历史、附件或工具。",
                style = MaterialTheme.typography.bodySmall)
            when {
                !state.connected -> Text("尚未登录云端，未改走直连。")
                !state.conversation && state.createUnconfirmed -> Text("新建结果未确认，未再次创建。请退出后再处理。")
                !state.conversation -> TextButton(enabled = !state.busy, onClick = session::create) { Text("新建独立云会话") }
                state.unresolved && !state.busy -> {
                    Row {
                        TextButton(onClick = { session.recover(false) }) { Text("核对本次发送") }
                        TextButton(onClick = { session.recover(true) }) { Text("核对并重试同一次") }
                    }
                    TextButton(onClick = session::stop) { Text("停止已知的云端回合") }
                }
            }
            if (state.connected && state.byok && !state.cloudModelReady) {
                Text(if (state.cloudModels.isEmpty()) "还没有云端模型。到现有平台设置选择要同步的模型。"
                    else "从顶部模型菜单选择一个云端模型。")
                TextButton(enabled = !state.busy, onClick = session::refreshCloudModels) { Text("刷新模型") }
            }
            if (state.connected && state.memoryAvailable == false && !state.accountRecallAvailable) {
                if (state.nativeMemoryRoles.isEmpty()) Text("该云端未开放 AI 记忆。文字聊天可用，不会切回旧手机记忆。")
                else Text(when (state.nativeMemory?.enabled) {
                    true -> "账号云记忆已开启，可在模型管理里调整。"
                    false -> "账号云记忆已关闭，可在模型管理里启用。"
                    null -> "账号云记忆状态未确认，可在模型管理里刷新。"
                })
            }
            if (state.connected && state.accountRecallAvailable) {
                val configured = state.nativeMemoryRoles.isEmpty() || state.nativeMemory?.enabled == true
                val confirmed = state.accountRecall
                if (!configured) Text("到模型管理选择观察模型，开启账号记忆。")
                else Text(when (confirmed?.enabled) {
                    true -> "账号云端召回：上次核对为开启"
                    false -> if (state.nativeMemory?.paused == true) "账号记忆已暂停" else "账号云端召回：上次核对为关闭"
                    null -> "账号云端召回：状态未确认"
                })
                Row {
                    TextButton(enabled = !state.busy, onClick = session::refreshAccountRecall) { Text("核对召回状态") }
                    if (configured && confirmed != null) TextButton(enabled = !state.busy, onClick = {
                        session.accountRecallConfirmation()?.let {
                            if (it.previous.enabled) session.changeAccountRecall(it) else recallConfirmation = it
                        }
                    }) {
                        Text(when {
                            state.nativeMemory?.paused == true -> "恢复账号记忆"
                            !confirmed.enabled -> "开启账号召回"
                            state.accountMemoryControls -> "暂停账号记忆"
                            else -> "关闭账号召回"
                        })
                    }
                }
                if (state.accountMemoryControls) {
                    Row {
                        TextButton(enabled = !state.busy && !state.unresolved && !state.createUnconfirmed && !state.deleteUnconfirmed,
                            onClick = session::createTemporary) { Text("新建临时云会话") }
                        TextButton(enabled = configured && !state.busy && confirmed != null, onClick = {
                            clearConfirmation = session.accountRecallConfirmation()
                        }) { Text("清空账号记忆", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            if (state.connected && state.deleteUnconfirmed) Text("删除结果未确认，请刷新云会话。")
            state.composerContinuation?.let { grant ->
                state.conversationId?.let { target ->
                    TextButton(
                        enabled = directIdle && validSourceQuestion(vm.cloudQuestion.text.toString()),
                        onClick = { vm.askScopedContinuationFromComposer(target, grant) }
                    ) { Text("本轮用已授权续聊") }
                }
            }
        }
        if (state.selected && state.note.isNotBlank()) Text(state.note, style = MaterialTheme.typography.bodySmall)
    }
    clearConfirmation?.let { confirmation ->
        AlertDialog(
            onDismissRequest = { clearConfirmation = null },
            title = { Text("清空账号记忆并停止召回？") },
            text = { Text("将删除自动纳入的会话摘要和用户画像。云端聊天记录和单独开启的会话记忆保留。重新开启后不会回填旧记录。") },
            confirmButton = {
                TextButton(enabled = !state.busy, onClick = {
                    clearConfirmation = null
                    session.changeAccountRecall(confirmation, clear = true)
                }) { Text("清空账号记忆", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { clearConfirmation = null }) { Text("取消") } }
        )
    }
    recallConfirmation?.let { confirmation ->
        AlertDialog(onDismissRequest = { recallConfirmation = null },
            title = { Text("开启此账号的云端召回？") },
            text = {
                Text(if (state.nativeMemory?.paused == true) {
                    "恢复此前授权的记忆。暂停期间和临时会话里的内容不会补录。"
                } else if (state.accountMemoryControls) {
                    "普通云端聊天会查找同账号已授权会话的相关原文和长期偏好，发送给云端模型。暂停期间不读写账号记忆，恢复后不会补录。本机旧记录会在登录后自动迁移。"
                } else {
                    "开启后，云端模型可使用此后获得授权的账号记忆。本机旧记录会在登录后自动迁移。"
                })
            },
            confirmButton = {
                TextButton(enabled = !state.busy, onClick = {
                    recallConfirmation = null
                    session.changeAccountRecall(confirmation)
                }) { Text("确认开启") }
            },
            dismissButton = { TextButton(onClick = { recallConfirmation = null }) { Text("取消") } })
    }
    if (settings && state.selected) MainCloudProfileDialog(state, session) { settings = false }
}

@Composable
private fun MainCloudProfileDialog(state: MainCloudState, session: MainCloudConversation, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by remember(state.profileRevision) { mutableStateOf("") }
    var password by remember(state.profileRevision) { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var registering by remember(state.profileRevision, state.connected) { mutableStateOf(false) }
    var name by remember(state.profileRevision, state.connected) { mutableStateOf("") }
    var invite by remember(state.profileRevision, state.connected) { mutableStateOf("") }
    var deviceToRevoke by remember(state.profileRevision, state.connected) { mutableStateOf<CloudDeviceInfo?>(null) }
    var registrationChecked by remember(state.profileRevision) { mutableStateOf(false) }
    LaunchedEffect(state.profileRevision, state.connected, editing, state.busy, state.restorePending) {
        if (!registrationChecked && !state.connected && !editing && !state.restorePending && !state.busy) {
            registrationChecked = true
            session.discoverAccountOptions()
        }
    }
    var originInput by remember(state.profileRevision) { mutableStateOf(state.origin) }
    var privateTrust by remember { mutableStateOf<Boolean?>(null) }
    var fingerprint by remember { mutableStateOf("") }
    var trust by remember { mutableStateOf<CloudChatTlsTrust?>(null) }
    var certNote by remember { mutableStateOf("") }
    var formNote by remember { mutableStateOf("") }
    var certificateRead by remember { mutableStateOf<Job?>(null) }

    fun clearCertificate() {
        certificateRead?.cancel()
        certificateRead = null
        trust = null
        fingerprint = ""
        certNote = ""
    }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        clearCertificate()
        if (uri == null || !editing || privateTrust != true) return@rememberLauncherForActivityResult
        certificateRead = scope.launch {
            try {
                val certificate = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (true) {
                            val size = stream.read(buffer)
                            if (size < 0) break
                            if (out.size() + size > 16 * 1024) throw IOException("Certificate too large")
                            out.write(buffer, 0, size)
                        }
                        CloudChatTlsTrust.parse(out.toByteArray())
                    } ?: throw IOException("No certificate")
                }
                if (editing && privateTrust == true) {
                    trust = certificate
                    certNote = "已读取叶证书，请独立取得服务证书指纹。"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                certNote = "未读取有效的预览证书。"
            }
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("云账号") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                if (state.profileInvalid) {
                    Text("已保存的连接设置损坏或证书失效。登录已停用，请重新选择地址和信任方式。")
                } else {
                    Text("当前地址：${state.origin}")
                    Text(if (state.privateTrust) "使用已核验的叶证书" else "使用系统证书信任")
                    if (state.restoredProfile) Text("此设备会记住服务器设置。支持设备登录的服务器可保留会话，不保存密码。")
                }
                Text("只连接明确应用的 HTTPS 主机和端口；不回退至 HTTP、直连或跳过校验。")
                if (editing) {
                    OutlinedTextField(originInput, { originInput = it.take(512); clearCertificate(); formNote = "" },
                        label = { Text("HTTPS 地址（主机和可选端口）") }, singleLine = true)
                    Row {
                        TextButton(onClick = { privateTrust = false; clearCertificate() }) {
                            Text(if (privateTrust == false) "✓ 系统信任" else "系统信任")
                        }
                        TextButton(onClick = { privateTrust = true }) {
                            Text(if (privateTrust == true) "✓ 显式核对叶证书" else "显式核对叶证书")
                        }
                    }
                    if (privateTrust == true) {
                        TextButton(onClick = { choose.launch(arrayOf("*/*")) }) { Text("选择公开叶证书") }
                        if (certNote.isNotBlank()) Text(certNote)
                        OutlinedTextField(fingerprint, { fingerprint = it.take(128); formNote = "" },
                            label = { Text("可信渠道提供的证书 SHA-256") }, singleLine = true)
                    }
                    Text("应用不同的地址或信任会清空旧账号、未确认发送和续聊视图。再次登录才发送请求。")
                    if (formNote.isNotBlank()) Text(formNote)
                } else {
                    TextButton(enabled = !state.busy, onClick = {
                        originInput = if (state.profileInvalid) "" else state.origin
                        privateTrust = if (state.privateTrust || state.profileInvalid) null else false
                        clearCertificate()
                        email = ""
                        password = ""
                        formNote = ""
                        editing = true
                    }) { Text("更改地址或信任") }
                    if (state.connected) {
                        Text("已登录当前地址。退出不删除服务器数据。")
                        if (state.legacyPending) Text(stringResource(R.string.legacy_pending))
                        if (state.devicesAvailable) {
                            TextButton(enabled = !state.busy, onClick = session::refreshDevices) { Text("查看登录设备") }
                            state.devices?.forEach { device ->
                                if (device.current) Text("此设备")
                                else Row {
                                    Text("设备 · 登录于 " + device.createdAt.substringBefore('T'))
                                    TextButton(enabled = !state.busy, onClick = { deviceToRevoke = device }) {
                                        Text("退出此设备")
                                    }
                                }
                            }
                        }
                    } else if (!state.profileInvalid) {
                        Text(stringResource(R.string.legacy_login_notice), style = MaterialTheme.typography.bodyMedium)
                        if (state.restorePending) {
                            Text("上次登录还在此设备。网络恢复后可以重连，或改用其他账号。")
                            TextButton(enabled = !state.busy, onClick = session::restoreSavedSession) { Text("重连") }
                            TextButton(enabled = !state.busy, onClick = session::disconnect) { Text("退出已保存的账号") }
                        }
                        if (state.registrationOffer != null) {
                            TextButton(enabled = !state.busy, onClick = {
                                registering = !registering
                                password = ""
                                invite = ""
                            }) { Text(if (registering) "已有账号，去登录" else "创建账号") }
                        }
                        if (registering) OutlinedTextField(name, { name = it.take(80) },
                            label = { Text("名字") }, singleLine = true)
                        OutlinedTextField(email, { email = it.take(254) }, label = { Text("邮箱") }, singleLine = true)
                        OutlinedTextField(password, { password = it.take(128) }, label = { Text("密码") },
                            visualTransformation = PasswordVisualTransformation(), singleLine = true)
                        if (registering && state.registrationOffer == CloudRegistrationOffer.Invite)
                            OutlinedTextField(invite, { invite = it.take(128) }, label = { Text("邀请码") },
                                visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    }
                }
            }
        },
        confirmButton = {
            if (editing) {
                val cert = trust
                TextButton(enabled = !state.busy && originInput.isNotBlank() &&
                    (privateTrust == false || privateTrust == true && cert != null && fingerprint.isNotBlank()), onClick = {
                    if (session.configureOrigin(originInput, if (privateTrust == true) cert else null,
                            if (privateTrust == true) fingerprint else null)) {
                        clearCertificate()
                        email = ""
                        password = ""
                        editing = false
                    } else formNote = session.state.value.note
                }) { Text("应用连接设置") }
            } else TextButton(enabled = !state.busy && !state.profileInvalid && (
                state.connected || email.isNotBlank() && password.isNotBlank() && (!registering ||
                    state.registrationOffer != null && name.isNotBlank() && password.length >= 12 &&
                    (state.registrationOffer != CloudRegistrationOffer.Invite || invite.length >= 32))),
                onClick = {
                    when {
                        state.connected -> session.disconnect()
                        registering -> session.register(name, email, password,
                            invite.takeIf { state.registrationOffer == CloudRegistrationOffer.Invite })
                        else -> session.connect(email, password)
                    }
                    email = ""
                    password = ""
                    invite = ""
                    close()
                }) { Text(if (state.connected) "退出" else if (registering) "创建账号并登录" else "登录") }
        },
        dismissButton = { TextButton(onClick = {
            if (editing) { clearCertificate(); editing = false } else close()
        }) { Text(if (editing) "取消更改" else "关闭") } }
    )
    deviceToRevoke?.let { device ->
        AlertDialog(onDismissRequest = { deviceToRevoke = null },
            title = { Text("让此设备退出？") },
            text = { Text("此设备需要重新登录。不影响当前手机的登录或聊天历史。") },
            confirmButton = { TextButton(onClick = {
                deviceToRevoke = null
                session.revokeDevice(device)
            }) { Text("退出设备") } },
            dismissButton = { TextButton(onClick = { deviceToRevoke = null }) { Text("取消") } })
    }
}

@Composable
internal fun MainCloudTranscript(state: MainCloudState, session: MainCloudConversation) {
    var showCatalog by remember(state.connected) { mutableStateOf(false) }
    var askDelete by remember(state.conversationId) { mutableStateOf(false) }
    var enableMemory by remember(state.conversationId, state.profileRevision, state.connected) {
        mutableStateOf<CloudMemoryEnableConfirmation?>(null)
    }
    val canDelete = state.conversation && state.snapshotFresh && !state.busy && !state.unresolved &&
        !state.peerRunActive && !state.deleteUnconfirmed
    val ready = canDelete && !state.archived
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text("云端会话 · 仅服务器内容",style=MaterialTheme.typography.titleSmall)
        if (state.connected) {
            TextButton(enabled=!state.busy,onClick={showCatalog=true;session.refreshThreadList()}){Text("查看或刷新云会话列表")}
            if (showCatalog && state.threadsLoaded) {
                if (state.threads.isEmpty()) Text("这个账号没有可打开的云会话。")
                for (thread in state.threads) TextButton(
                    enabled=!state.busy&&!state.unresolved&&!state.deleteUnconfirmed,
                    onClick={session.openThread(thread.id);showCatalog=false}
                ){Text("${thread.title} · ${thread.id.take(8)}" + if(thread.archived)"（只读）" else "")}
                TextButton(onClick={showCatalog=false}){Text("关闭列表")}
            }
            if(state.conversation&&!state.createUnconfirmed) TextButton(
                enabled=!state.busy&&!state.unresolved&&!state.deleteUnconfirmed,onClick=session::create
            ){Text("另建独立云会话")}
        }
        if(state.conversation){
            Text("当前云会话：${state.conversationTitle.orEmpty()} · ${state.conversationId.orEmpty().take(8)}")
            if(!state.snapshotFresh)Text("当前显示未经最新核对，刷新后才能发送、授权或删除。")
            if(state.archived)Text("只读云会话。")
            if (state.temporary) Text("此会话不参与账号记忆，聊天记录仍保存在云端。")
            if(state.peerRunActive)Text("其他客户端的回合可能在生成，可明确刷新，不会自动发送。")
            Row{
                TextButton(enabled=!state.busy&&!state.unresolved,onClick=session::refreshOpenedThread){Text("刷新当前云会话")}
                if(state.deleteAvailable ?: (state.memoryEnabled!=null))TextButton(enabled=canDelete,onClick={askDelete=true}){Text("删除云会话")}
            }
            state.memoryEnabled?.let { enabled ->
                TextButton(enabled=ready,onClick={
                    if (enabled) session.changeMemory(false) else enableMemory = session.prepareMemoryEnable()
                }){
                    Text(if(enabled)"关闭此会话的云端记忆" else "明确开启此会话的云端记忆")
                }
                if(enabled&&!state.archived && state.allowsContinuation)MainCloudContinuationPanel(state,session,ready)
                if (!state.archived && state.continuationAvailable == false) {
                    Text("该云端不支持手动授权续聊。")
                }
            }
        }
        state.runs.forEach{run->
            if (run.clientTurnId.startsWith("legacy_note_")) {
                Text(stringResource(R.string.legacy_fact, run.input))
                return@forEach
            }
            Text("你：${run.input}")
            val label=when(run.status){"queued"->"排队";"running"->"生成中";"succeeded"->"完成";"cancelled"->"停止";else->"中断"}
            Text("云端助手 · $label")
            cloudRunMemoryLabel(run, state.memoryAvailable)?.let { Text(it) }
            if(run.text.isNotEmpty())Text(run.text)
        }
    }
    enableMemory?.let { confirmation ->
        AlertDialog(
            onDismissRequest = { enableMemory = null },
            title = { Text("为这个云会话开启 AI 记忆？") },
            text = {
                Text("从下一条被服务器接收的消息起，这个会话后续被接收的原文可能发送给服务配置的观察模型，生成的观察可能发送给应答模型。不会把之前的聊天补送去做观察。关闭后停止观察，但不会撤回之前已发送的内容。")
            },
            confirmButton = {
                TextButton(enabled = ready && state.memoryEnabled == false, onClick = {
                    enableMemory = null
                    session.confirmMemoryEnable(confirmation)
                }) { Text("确认开启此会话记忆") }
            },
            dismissButton = { TextButton(onClick = { enableMemory = null }) { Text("取消") } }
        )
    }
    if(askDelete)AlertDialog(
        onDismissRequest={askDelete=false},title={Text("确认删除云会话？")},
        text={Text("删除服务器上的当前云会话，不删除本机聊天。应用会另行核对服务器结果。")},
        confirmButton={TextButton(enabled=canDelete,onClick={askDelete=false;session.deleteOpenedThread(state.conversationId)}){Text("确认删除云会话")}},
        dismissButton={TextButton(onClick={askDelete=false}){Text("取消")}}
    )
}
@Composable
private fun MainCloudContinuationPanel(state:MainCloudState, session:MainCloudConversation, ready:Boolean) {
    var grant by remember(state.conversationId, state.profileRevision, state.connected) { mutableStateOf<CloudChatSourceRef?>(null) }
    Text("跨会话续聊")
    Row{
        TextButton(enabled=ready,onClick=session::loadContinuation){Text("核对续聊授权")}
        if(state.continuationOpen)TextButton(onClick={grant=null;session.dismissContinuation()}){Text("关闭续聊面板")}
    }
    if(!state.continuationOpen)return
    val selected=state.memorySelection
    if(state.selectionKnown&&selected!=null){
        val title=state.threads.firstOrNull{it.id==selected.sourceThreadId}?.title?:selected.sourceThreadId.take(8)
        Text("已授权来源：$title")
        Text("用主输入框写本轮纯文字，再点「本轮用已授权续聊」。普通发送不会使用这项授权。")
        TextButton(enabled=ready,onClick=session::revokeContinuation){Text("撤销续聊授权")}
        state.continuationAnswer?.takeIf{it.grantId==selected.grantId}?.let { reply ->
            Text("临时续聊答复 · 不写入聊天记录", style = MaterialTheme.typography.titleSmall)
            Text(reply.answer)
            Text(cloudContinuationCitationNotice(reply.source))
            continuationCitation(selected,reply)?.let { ref ->
                TextButton(enabled=ready,onClick={session.inspectContinuationCitation(reply)}){
                    Text("查看这条来源原文")
                }
                state.continuationQuote?.takeIf{it.source==ref}?.let{quote->
                    Text("服务器核对的用户原文",style=MaterialTheme.typography.titleSmall)
                    Text(quote.text)
                }
            }
        }
    }else{
        Text(if(state.selectionKnown)"尚未授权来源会话。" else "可核对已有授权或明确查看来源。")
        TextButton(enabled=ready,onClick=session::discoverSources){Text("查找可核对的原文")}
        if(state.sourceRefs?.isEmpty()==true)Text("没有合格原文。")
        for(ref in state.sourceRefs.orEmpty()){
            val title=state.threads.firstOrNull{it.id==ref.threadId}?.title?:ref.threadId.take(8)
            TextButton(enabled=ready,onClick={session.inspectSource(ref)}){
                Text("$title · " + if(ref.role=="user")"用户"
                    else "助手")
            }
            state.sourceQuote?.takeIf{it.source==ref}?.let{quote->
                Text("服务器核对的来源原文", style = MaterialTheme.typography.titleSmall)
                Text(quote.text)
                TextButton(enabled=ready,onClick={grant=ref}){Text("授权此会话用于续聊")}
            }
        }
    }
    grant?.let { ref ->
        val sourceName = state.threads.firstOrNull { it.id == ref.threadId }?.title ?: "会话 ${ref.threadId.take(8)}"
        val destinationName = state.conversationTitle ?: "当前云会话"
        AlertDialog(onDismissRequest={grant=null},title={Text("确认授权这个续聊来源")},
            text={Text(cloudContinuationConsentNotice(sourceName, destinationName))},
            confirmButton={TextButton(enabled=ready&&state.sourceQuote?.source==ref,onClick={grant=null;session.grantContinuation(ref)}){Text("授权此来源会话")}},
            dismissButton={TextButton(onClick={grant=null}){Text("取消")}})
    }
}
