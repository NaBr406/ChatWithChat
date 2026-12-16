package cn.nabr.chatwithchat.debug.cloud

import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.util.UUID
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CloudLabActivity : ComponentActivity() {
    private val lab by viewModels<CloudLabViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { CloudLabScreen(lab) }
            }
        }
    }
}

private val activeStatuses = setOf("queued", "running")
private const val CERTIFICATE_LIMIT = 16 * 1024
private enum class LabMode(val label: String) {
    Token("测试令牌"),
    PlaintextAccount("明文账号（ADB）"),
    PrivateHttps("私有 HTTPS（ADB）")
}

private class CertificateTooLarge : IOException()

private suspend fun readCertificate(resolver: ContentResolver, uri: Uri): CloudLabTlsTrust =
    withContext(Dispatchers.IO) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw IOException()
        val bytes = resolver.openInputStream(uri)?.use { source ->
            val buffer = ByteArray(CERTIFICATE_LIMIT + 1)
            var offset = 0
            while (offset < buffer.size) {
                val size = source.read(buffer, offset, buffer.size - offset)
                if (size == -1) break
                if (size == 0) throw IOException()
                offset += size
            }
            if (offset > CERTIFICATE_LIMIT) throw CertificateTooLarge()
            buffer.copyOf(offset)
        } ?: throw IOException()
        CloudLabTlsTrust.parse(bytes)
    }

internal fun CloudLabThread.memoryLabel(): String? = when {
    archived || memoryEnabled == null -> null
    memoryEnabled -> "云端记忆已开启，只处理开启后发到本会话的消息。"
    else -> "云端记忆已关闭，普通聊天仍可使用最近最多 4 轮原文。"
}

// Never infer an earlier turn from the current switch or display a raw server
// string. Ordinary, archived and unknown protocol versions show no extra label.
internal fun CloudLabThread.memoryLabel(run: CloudLabRun): String? {
    if (archived || memoryEnabled == null) return null
    return when (run.memoryState) {
        "off" -> "本轮记忆已关闭，使用普通聊天上下文"
        "recent" -> "本轮仅使用本会话近期原文"
        "observed" -> "本轮上下文包含本会话的云端记忆"
        "unavailable" -> "云端记忆不可用，本轮未使用"
        "budget" -> "超出上下文预算，本轮未使用云端记忆"
        "backlog" -> "有待处理记录，本轮未使用云端记忆"
        "catching-up" -> "正在补处理记录，本轮未使用云端记忆"
        else -> null
    }
}

internal class CloudLabViewModel : ViewModel {
    constructor() : super()
    internal constructor(scope: CoroutineScope) : super(scope)

    var connected by mutableStateOf(false)
        private set
    var threads by mutableStateOf(emptyList<CloudLabThread>())
        private set
    var thread by mutableStateOf<CloudLabThread?>(null)
        private set
    var runs by mutableStateOf(emptyList<CloudLabRun>())
        private set
    var note by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var streaming by mutableStateOf(false)
        private set
    var pending by mutableStateOf<CloudLabDraft?>(null)
        private set
    val activeRun get() = if (thread?.archived == true) null
        else runs.lastOrNull { it.status in activeStatuses }
    private var privateHttps = false

    private var client: CloudLabClient? = null
    private var request: Job? = null
    private var stream: Job? = null
    private var epoch = 0L
    private var streamEpoch = 0L

    private fun stopWatching() {
        ++streamEpoch
        stream?.cancel()
        stream = null
        streaming = false
    }

    override fun onCleared() {
        client?.clearSession()
        super.onCleared()
    }

    private fun reset() {
        ++epoch
        request?.cancel()
        stopWatching()
        client = null
        connected = false
        privateHttps = false
        busy = false
        threads = emptyList()
        thread = null
        runs = emptyList()
        pending = null
        note = ""
    }

    fun logout() {
        val previous = client
        reset()
        if (previous?.isAccount != true) return
        action {
            try {
                previous.signOut()
                note = "已退出本机合成账号。"
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                note = "已清除本机会话，未能确认服务端退出。"
            }
        }
    }

    fun connectPrivateAccount(
        email: String,
        password: String,
        trust: CloudLabTlsTrust,
        expectedFingerprint: String
    ) {
        if (!trust.matchesFingerprint(expectedFingerprint)) {
            note = "证书指纹不匹配，未连接。"
            return
        }
        connectAccount(email, password, trust, expectedFingerprint)
    }

    fun connectAccount(email: String, password: String) =
        connectAccount(email, password, null, "")

    private fun connectAccount(
        email: String,
        password: String,
        trust: CloudLabTlsTrust?,
        expectedFingerprint: String
    ) {
        if (busy) return
        val address = email.trim()
        if (!Regex("[a-z0-9][a-z0-9._-]{0,62}@example[.]invalid").matches(address) ||
            password.length !in 16..100
        ) {
            note = "请仅使用本机生成的合成邮箱和密码。"
            return
        }
        reset()
        privateHttps = trust != null
        action { owner ->
            val next = if (trust == null) CloudLabClient.signInAccount(address, password)
                else CloudLabClient.signInPrivateAccount(address, password, trust, expectedFingerprint)
            try {
                val result = next.listThreads()
                if (owner == epoch) {
                    client = next
                    threads = result
                    connected = true
                    note = if (privateHttps) "已通过私有 HTTPS 连接本机合成账号。"
                        else "已连接本机合成账号。"
                }
            } finally {
                if (client !== next) next.clearSession()
            }
        }
    }

    private fun clearExpiredSession(error: Exception): Boolean {
        val previous = client ?: return false
        if (!previous.isAccount || error !is CloudLabHttpException || error.status != 401) return false
        previous.clearSession()
        reset()
        note = "会话已失效，请重新登录。"
        return true
    }

    private fun action(task: suspend (Long) -> Unit) {
        if (busy) return
        val owner = epoch
        busy = true
        request = viewModelScope.launch {
            try {
                task(owner)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (owner == epoch && !clearExpiredSession(error)) {
                    note = if (pending != null) {
                        "发送结果未确认。请在当前会话重试同一次发送。"
                    } else if (error is CloudLabHttpException) {
                        "请求失败（HTTP ${error.status}）。可刷新后再试。"
                    } else if (privateHttps) {
                        "HTTPS 连接失败。请检查 ADB 端口和预览证书；不会退回明文。"
                    } else {
                        "连接失败。请检查本机调试服务。"
                    }
                }
            } finally {
                if (owner == epoch) busy = false
            }
        }
    }

    fun connect(target: CloudLabTarget, token: String) {
        if (busy) return
        val trimmed = token.trim()
        if (!Regex("[A-Za-z0-9_-]{32,128}").matches(trimmed)) {
            note = "请输入本机服务生成的临时测试令牌。"
            return
        }
        reset()
        action { owner ->
            val next = CloudLabClient(target, trimmed)
            val result = next.listThreads()
            if (owner == epoch) {
                client = next
                threads = result
                connected = true
                note = "已连接测试账号。请选择会话或新建。"
            }
        }
    }

    private fun showSnapshot(snapshot: CloudLabSnapshot) {
        thread = snapshot.thread
        runs = snapshot.runs
        if (snapshot.thread.archived || runs.any { it.clientTurnId == pending?.clientTurnId }) pending = null
    }

    private fun unavailableThread(id: String) {
        threads = threads.filterNot { it.id == id }
        if (thread?.id == id) {
            stopWatching()
            thread = null
            runs = emptyList()
            pending = null
        }
        note = "该云端会话已不可用，已从调试列表移除。"
    }

    private suspend fun snapshotOrUnavailable(api: CloudLabClient, id: String, owner: Long): CloudLabSnapshot? =
        try {
            api.getThread(id).takeIf { owner == epoch }
        } catch (error: CloudLabHttpException) {
            if (error.status != 404) throw error
            if (epoch == owner) unavailableThread(id)
            null
        }

    fun refresh() {
        val api = client ?: return
        val selected = thread
        if (busy) return
        stopWatching()
        action { owner ->
            val all = api.listThreads()
            if (epoch != owner) return@action
            threads = all
            if (selected != null) {
                val snapshot = snapshotOrUnavailable(api, selected.id, owner) ?: return@action
                showSnapshot(snapshot)
            }
            note = if (pending != null) "上次发送仍未确认。" else "已刷新。"
        }
    }

    fun select(id: String) {
        val api = client ?: return
        if (busy || pending != null) return
        stopWatching()
        action { owner ->
            val result = snapshotOrUnavailable(api, id, owner) ?: return@action
            showSnapshot(result)
            note = if (result.thread.archived) "已打开只读备份。" else "会话已打开。"
        }
    }

    fun create(title: String) {
        val api = client ?: return
        if (busy || pending != null || title.isBlank()) return
        stopWatching()
        action { owner ->
            val result = api.createThread(title.trim())
            if (epoch == owner) {
                threads = listOf(result) + threads
                thread = result
                runs = emptyList()
                note = "已新建会话。"
            }
        }
    }

    fun send(text: String) {
        val api = client ?: return
        val selected = thread ?: return
        if (selected.archived || busy || activeRun != null || (pending == null && text.isBlank())) return
        val draft = pending ?: CloudLabDraft(UUID.randomUUID().toString(), selected.revision, text.trim())
        val retry = pending != null
        pending = draft
        action { owner ->
            if (retry) {
                val snapshot = snapshotOrUnavailable(api, selected.id, owner) ?: return@action
                showSnapshot(snapshot)
                if (snapshot.thread.archived) return@action
                if (pending == null) {
                    note = "上次发送已确认。"
                    follow()
                    return@action
                }
            }
            val result = try {
                api.createRun(selected.id, draft)
            } catch (error: CloudLabHttpException) {
                if (owner == epoch && error.status in 400..499 && error.status != 408) {
                    // A missing run endpoint does not prove the thread is gone.
                    if (error.status == 404 || error.status == 409) {
                        val snapshot = snapshotOrUnavailable(api, selected.id, owner) ?: return@action
                        showSnapshot(snapshot)
                    }
                    if (owner == epoch) pending = null
                }
                throw error
            }
            if (epoch == owner) {
                pending = null
                thread = (thread ?: selected).copy(revision = result.revision)
                runs = runs.filterNot { it.id == result.run.id } + result.run
                follow()
            }
        }
    }

    fun disconnect() {
        if (thread?.archived == true) return
        stopWatching()
        note = "已断开接收；服务端可能仍在生成。"
    }

    fun follow() {
        val api = client ?: return
        val run = activeRun ?: return
        stopWatching()
        val owner = epoch
        val watching = streamEpoch
        streaming = true
        stream = viewModelScope.launch {
            try {
                coroutineScope {
                    val events = Channel<CloudLabEvent>(64)
                    launch {
                        try {
                            api.followRun(run.id, run.lastSeq) { event ->
                                check(events.trySend(event).isSuccess)
                            }
                        } finally {
                            events.close()
                        }
                    }
                    for (event in events) {
                        if (epoch != owner || watching != streamEpoch || event.runId != run.id) continue
                        val previous = runs.firstOrNull { it.id == run.id } ?: continue
                        if (event.seq <= previous.lastSeq) continue
                        val revised = previous.applyEvent(event)
                        runs = runs.map { if (it.id == run.id) revised else it }
                    }
                }
                if (owner == epoch && watching == streamEpoch) {
                    note = if (activeRun == null) "生成已结束。" else "接收已断开，可以续看。"
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (owner == epoch && watching == streamEpoch && !clearExpiredSession(error)) {
                    note = if (privateHttps && generateSequence<Throwable>(error) { it.cause }
                        .take(8).any { it is CloudLabTlsException || it is SSLException }) {
                        "HTTPS 接收失败。请检查 ADB 端口和预览证书；不会退回明文。"
                    } else "接收中断，请续看或刷新。"
                }
            } finally {
                if (owner == epoch && watching == streamEpoch) streaming = false
            }
        }
    }

    fun cancel() {
        val api = client ?: return
        val run = activeRun ?: return
        action { owner ->
            val result = api.cancelRun(run.id)
            if (owner == epoch) {
                stopWatching()
                runs = runs.map { if (it.id == run.id) it.applyCancellation(result) else it }
                note = "已收到停止结果，已生成片段仍保留。"
            }
        }
    }
}

@Composable
private fun CloudLabScreen(lab: CloudLabViewModel) {
    var mode by remember { mutableStateOf(LabMode.Token) }
    val resolver = LocalContext.current.applicationContext.contentResolver
    val pickerScope = rememberCoroutineScope()
    var trust by remember { mutableStateOf<CloudLabTlsTrust?>(null) }
    var fingerprintInput by remember { mutableStateOf("") }
    var certNote by remember { mutableStateOf("") }
    var choosingCert by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || mode != LabMode.PrivateHttps || !choosingCert) {
            choosingCert = false
        } else {
            pickerScope.launch {
                try {
                    trust = readCertificate(resolver, uri)
                    certNote = ""
                } catch (error: CancellationException) {
                    throw error
                } catch (_: CertificateTooLarge) {
                    certNote = "证书文件超过 16 KiB。请选择公开证书 PEM。"
                } catch (_: CloudLabTlsException) {
                    certNote = "证书无效。请选择本机预览的公开 PEM 证书。"
                } catch (_: Exception) {
                    certNote = "无法读取证书文件。请选择本机预览的公开 PEM 证书。"
                } finally {
                    choosingCert = false
                }
            }
        }
    }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var target by remember { mutableStateOf(CloudLabTarget.AdbReverse) }
    var title by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    LaunchedEffect(lab.thread?.id, lab.connected) {
        title = ""
        input = ""
    }
    LazyColumn(
        Modifier.fillMaxSize().systemBarsPadding().imePadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("CWC 云会话 · 调试", style = MaterialTheme.typography.headlineSmall)
            Text("仅连接本机合成服务。请勿输入模型密钥或真实聊天。默认直连聊天不受影响。")
            if (!lab.connected) {
                LabMode.entries.forEach { choice ->
                    FilterChip(
                        selected = mode == choice,
                        enabled = !lab.busy && !choosingCert,
                        onClick = {
                            if (mode != choice) {
                                mode = choice
                                email = ""
                                password = ""
                                token = ""
                                trust = null
                                fingerprintInput = ""
                                certNote = ""
                            }
                        },
                        label = { Text(choice.label) }
                    )
                }
                if (mode != LabMode.Token) {
                    val privateMode = mode == LabMode.PrivateHttps
                    val selectedTrust = trust
                    val fingerprintVerified = selectedTrust?.matchesFingerprint(fingerprintInput) == true
                    Text("仅使用 adb reverse tcp:8787 tcp:8787 和 @example.invalid 合成账号。")
                    if (privateMode) {
                        Text("固定连接 https://127.0.0.1:8787，不会退回 HTTP。")
                        TextButton(
                            enabled = !lab.busy && !choosingCert,
                            onClick = {
                                trust = null
                                fingerprintInput = ""
                                certNote = ""
                                choosingCert = true
                                try {
                                    // SAF providers vary in the MIME type they use for PEM.
                                    picker.launch(arrayOf("*/*"))
                                } catch (_: Exception) {
                                    choosingCert = false
                                    certNote = "无法打开文件选择器。"
                                }
                            }
                        ) { Text(if (choosingCert) "正在选择或读取证书…" else "选择公开 certificate.pem") }
                        if (certNote.isNotEmpty()) Text(certNote)
                        if (selectedTrust != null) {
                            Text("所选证书 SHA-256 指纹：")
                            Text(selectedTrust.fingerprint)
                            Text("请在可信电脑执行以下命令。把 SHA-256 指纹值复制到下方，不要直接照抄此页面显示的值。")
                            Text("openssl x509 -in certificate.pem -noout -fingerprint -sha256")
                            OutlinedTextField(
                                value = fingerprintInput,
                                onValueChange = { fingerprintInput = it.take(140) },
                                label = { Text("从可信电脑取得的指纹") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (fingerprintInput.isNotBlank()) Text(
                                if (fingerprintVerified) "指纹匹配。" else "指纹不匹配，未授权连接。"
                            )
                        }
                    } else {
                        Text("这是明文 HTTP 实验，只用于本机合成账号。")
                    }
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.take(80) },
                        label = { Text("合成邮箱") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it.take(100) },
                        label = { Text("合成密码") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        enabled = !lab.busy && !choosingCert && email.isNotBlank() && password.isNotEmpty() &&
                            (!privateMode || fingerprintVerified),
                        onClick = {
                            if (privateMode) {
                                if (selectedTrust != null && fingerprintVerified) {
                                    lab.connectPrivateAccount(email, password, selectedTrust, fingerprintInput)
                                    trust = null
                                    fingerprintInput = ""
                                }
                            } else {
                                lab.connectAccount(email, password)
                            }
                            email = ""
                            password = ""
                        }
                    ) { Text("登录合成账号") }
                } else {
                    Row {
                        FilterChip(
                            selected = target == CloudLabTarget.AdbReverse,
                            onClick = { target = CloudLabTarget.AdbReverse },
                            label = { Text("ADB 反向") }
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = target == CloudLabTarget.Emulator,
                            onClick = { target = CloudLabTarget.Emulator },
                            label = { Text("模拟器") }
                        )
                    }
                    Text(if (target == CloudLabTarget.AdbReverse) "adb reverse tcp:8787 tcp:8787" else "使用模拟器的宿主回环映射")
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it.take(128) },
                        label = { Text("一次性测试令牌") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(enabled = !lab.busy && token.isNotBlank(), onClick = {
                        lab.connect(target, token)
                        token = ""
                    }) { Text("连接测试令牌") }
                }
            } else {
                Row {
                    TextButton(enabled = !lab.busy, onClick = lab::refresh) { Text("刷新") }
                    TextButton(onClick = {
                        email = ""
                        password = ""
                        token = ""
                        trust = null
                        fingerprintInput = ""
                        certNote = ""
                        lab.logout()
                    }) { Text("退出账号") }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    label = { Text("会话标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = !lab.busy && lab.pending == null && title.isNotBlank(),
                    onClick = { lab.create(title) }
                ) { Text("新建会话") }
            }
            if (lab.note.isNotBlank()) Text(lab.note)
        }

        items(lab.threads, key = { "thread:" + it.id }) { item ->
            TextButton(enabled = !lab.busy && lab.pending == null, onClick = { lab.select(item.id) }) {
                val displayTitle = if (item.archived) "${item.title}（只读备份）" else item.title
                Text(if (item.id == lab.thread?.id) "当前：$displayTitle" else displayTitle)
            }
        }

        val currentThread = lab.thread
        if (currentThread != null) {
            if (currentThread.archived) item { Text("只读备份，不可发送或续接生成。") }
            currentThread.memoryLabel()?.let { label ->
                item { Text(label, style = MaterialTheme.typography.bodySmall) }
            }
            items(lab.runs, key = { "run:" + it.id }) { run ->
                val status = when (run.status) {
                    "queued" -> "排队"
                    "running" -> "生成中"
                    "succeeded" -> "已完成"
                    "cancelled" -> "已停止"
                    else -> "已中断"
                }
                Column {
                    Text("你：${run.input}")
                    if (currentThread.archived) Text("备份记录 · $status")
                    else Text("模拟助手 · $status · 游标 ${run.lastSeq}")
                    currentThread.memoryLabel(run)?.let { label ->
                        Text(label, style = MaterialTheme.typography.bodySmall)
                    }
                    if (run.text.isNotEmpty()) Text(run.text)
                }
            }
            if (!currentThread.archived) item {
                Row {
                    TextButton(enabled = lab.streaming, onClick = lab::disconnect) { Text("断开流") }
                    TextButton(
                        enabled = !lab.busy && !lab.streaming && lab.activeRun != null,
                        onClick = lab::follow
                    ) { Text("续看") }
                    TextButton(enabled = !lab.busy && lab.activeRun != null, onClick = lab::cancel) { Text("停止") }
                }
                OutlinedTextField(
                    value = lab.pending?.input ?: input,
                    onValueChange = { input = it.take(4000) },
                    enabled = !lab.busy && lab.pending == null && lab.activeRun == null,
                    label = { Text("合成消息") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = !lab.busy && lab.activeRun == null && (lab.pending != null || input.isNotBlank()),
                    onClick = {
                        lab.send(input)
                        input = ""
                    }
                ) {
                    Text(if (lab.pending != null) "重试同一次发送" else "发送")
                }
            }
        }
    }
}
