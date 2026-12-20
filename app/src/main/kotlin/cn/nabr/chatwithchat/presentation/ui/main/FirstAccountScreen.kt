package cn.nabr.chatwithchat.presentation.ui.main

import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.CloudRegistrationOffer
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost

@Composable
internal fun FirstAccountScreen(onContinue: (Boolean) -> Unit) {
    val context = LocalContext.current.applicationContext
    val session = remember(context) { MainCloudConversationHost.forApplication(context) }
    val state by session.state.collectAsStateWithLifecycle()
    var registering by rememberSaveable { mutableStateOf(false) }
    var submitting by rememberSaveable { mutableStateOf(false) }
    var checking by rememberSaveable { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var invitation by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val invite = registering && state.registrationOffer == CloudRegistrationOffer.Invite
    val valid = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches() && password.isNotEmpty() &&
        (!registering || (name.isNotBlank() && password.length >= 12 && state.registrationOffer != null &&
            (!invite || invitation.matches(Regex("[A-Za-z0-9_-]{32,128}")))))
    val skip = {
        session.selectDirect()
        onContinue(false)
    }
    BackHandler { if (!submitting && !state.connected) skip() }
    LaunchedEffect(state.connected, state.busy) {
        if (state.connected) onContinue(true)
        else if (!state.busy) {
            submitting = false
            checking = false
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.systemBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(enabled = !submitting && !state.connected, onClick = skip) { Text("跳过") }
            }
            if (state.connected || (state.busy && !checking && !submitting)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }
            Column(
                modifier = Modifier.widthIn(max = 464.dp).fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
            ) {
                Image(painterResource(R.drawable.chatwithchat_icon_safe), null, Modifier.size(64.dp))
                Text(if (registering) "创建 ChatWithChat 账号" else "登录 ChatWithChat", style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.legacy_login_notice), style = MaterialTheme.typography.bodyMedium)
                if (state.profileInvalid) {
                    Text("云端地址或证书无效。请跳过，进入云聊天修复连接设置。", color = MaterialTheme.colorScheme.error)
                } else if (state.restorePending) {
                    Text("上次登录暂时无法验证。可以重试，也可以跳过使用本机功能。")
                    Button(onClick = session::restoreSavedSession, modifier = Modifier.fillMaxWidth()) { Text("重新连接") }
                    TextButton(onClick = session::disconnect) { Text("退出已保存的账号") }
                } else {
                    Text(state.origin, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (registering) {
                        OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), enabled = !submitting,
                            label = { Text("昵称") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                    }
                    OutlinedTextField(email, { email = it.take(254) }, Modifier.fillMaxWidth(), enabled = !submitting,
                        label = { Text("邮箱") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next))
                    OutlinedTextField(password, { password = it.take(128) }, Modifier.fillMaxWidth(), enabled = !submitting,
                        label = { Text(if (registering) "密码（至少 12 个字符）" else "密码") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = if (invite) ImeAction.Next else ImeAction.Done),
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = { TextButton(onClick = { visible = !visible }) { Text(if (visible) "隐藏" else "显示") } })
                    if (invite) {
                        OutlinedTextField(invitation, { invitation = it.trim().take(128) }, Modifier.fillMaxWidth(),
                            enabled = !submitting, label = { Text("邀请码") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    }
                    if (registering && !state.busy && state.registrationOffer == null) {
                        Text("暂时无法注册。请检查网络或确认当前服务器已开放注册。")
                        TextButton(onClick = { checking = true; session.discoverAccountOptions() }) { Text("重新检查") }
                    }
                    if (state.note.isNotBlank()) Text(state.note, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    Button(enabled = valid && !state.busy, modifier = Modifier.fillMaxWidth().height(52.dp), onClick = {
                        submitting = true
                        session.selectCloud()
                        if (registering) session.register(name, email, password, invitation.takeIf { invite })
                        else session.connect(email, password)
                        password = ""
                        visible = false
                    }) {
                        Text(when {
                            checking -> "正在检查注册方式…"
                            submitting -> "正在提交…"
                            registering -> "注册并登录"
                            else -> "登录"
                        })
                    }
                    TextButton(enabled = !state.busy, modifier = Modifier.align(Alignment.CenterHorizontally), onClick = {
                        registering = !registering
                        password = ""
                        visible = false
                        invitation = ""
                        session.explain("")
                        if (registering) {
                            checking = true
                            session.discoverAccountOptions()
                        }
                    }) { Text(if (registering) "已有账号？去登录" else "没有账号？注册") }
                }
                Spacer(Modifier.height(4.dp))
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Text("跳过后可使用本机聊天和已配置的模型。未登录无法使用云端会话、跨设备访问、账号记忆和云端模型管理。稍后可在聊天页点击「云聊天」登录。",
                        modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
