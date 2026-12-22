package cn.nabr.chatwithchat.data.cloud

import android.content.Context
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.dto.ApiState
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.data.websearch.WebSearchMode
import cn.nabr.chatwithchat.debug.ParityEntryPoint
import cn.nabr.chatwithchat.data.textskill.PendingTextSkillSelection
import cn.nabr.chatwithchat.data.textskill.TextSkillSelectionScope
import cn.nabr.chatwithchat.presentation.ui.chat.AccountSkillPack
import cn.nabr.chatwithchat.presentation.ui.chat.AccountSkillText
import cn.nabr.chatwithchat.presentation.ui.chat.AccountSkillVariant
import cn.nabr.chatwithchat.presentation.ui.chat.ChatAttachmentDraft
import cn.nabr.chatwithchat.presentation.ui.chat.cloudCandidates
import cn.nabr.chatwithchat.presentation.ui.chat.CloudComposerEntryPoint
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation
import cn.nabr.chatwithchat.presentation.ui.chat.prepareCloudTurn
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.buffer
import okio.source

/** Opt-in, dedicated empty emulator only. Two requests to one real, tool-free loopback model. */
internal suspend fun compareRealModel(app: Context, profile: MainCloudProfile, email: String, password: String) = coroutineScope {
    check(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
    val profileFile = File(app.noBackupFilesDir, MAIN_CLOUD_PROFILE_FILE)
    val sessionFile = File(app.noBackupFilesDir, "cloud-session-v1")
    val prior = (MainCloudProfileStore(profileFile).read() as? MainCloudProfileRead.Valid)?.profile
    val repeat = prior?.trust?.fingerprint == profile.trust?.fingerprint && prior?.origin?.canonical == profile.origin.canonical
    check(repeat || (!profileFile.exists() && !sessionFile.exists()))
    val settings = EntryPointAccessors.fromApplication(app, CloudComposerEntryPoint::class.java).skillSettings()
    val direct = EntryPointAccessors.fromApplication(app, ParityEntryPoint::class.java).directChat()
    val previous = settings.fetchPlatformV2s()
    check((previous.isEmpty() || repeat && previous.singleOrNull()?.apiUrl == "http://127.0.0.1:28790") && direct.fetchChatListV2().isEmpty())
    val user = "What is 18 times 4? Give just the label and the number."
    val platform = previous.singleOrNull() ?: PlatformV2(name = "Ollama", compatibleType = ClientType.OLLAMA, enabled = true,
        apiUrl = "http://127.0.0.1:28790", model = "Qwen3-0.6B", temperature = 0f, topP = 0.9f, timeout = 120,
        systemPrompt = "Use CWC-REAL-72 as the label for this arithmetic check.")
    val controller = MainCloudConversation(this, MainCloudProfileStore(profileFile), MainCloudSessionStore(sessionFile), initialProfile = { profile })
    val probe = ServerSocket(28790, 2, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 220000 }
    try {
        File(app.noBackupFilesDir, "account-intro-v1").createNewFile()
        val observed = async(Dispatchers.IO) { List(2) { probe.passToTestModel(user) } }
        settings.updateToolCallingMode(ToolCallingMode.Off)
        settings.updateWebSearchMode(WebSearchMode.Off)
        settings.updateAutomaticStickerRepliesEnabled(false)
        if (previous.isEmpty()) settings.addPlatformV2(platform)
        EntryPointAccessors.fromApplication(app, ParityEntryPoint::class.java).windows().setContextWindowOverride(platform.uid, 32768)
        controller.selectCloud(restore = false)
        controller.connect(email, password)
        val signedIn = controller.state.first { !it.busy }
        check(signedIn.connected && signedIn.deviceInference) { signedIn.note }
        controller.pairOllama(platform, platform.model, signedIn.accountEpoch)
        val ready = controller.state.first { !it.busy }
        check(ready.cloudModels.any { it.onDevice && it.id == ready.displayedCloudModelId }) { ready.note }
        var text = ""
        var thought = 0
        var chunks = 0
        direct.completeChat(listOf(MessageV2(content = user, platformType = null)), emptyList(), platform).collect {
            when (it) {
                is ApiState.Success -> { text += it.textChunk; chunks++ }
                is ApiState.Thinking -> thought++
                is ApiState.Error -> error("Direct error: ${it.message.take(160)}")
                else -> Unit
            }
        }
        check(text.isNotBlank())
        android.util.Log.i("CwcParity", "Direct: $chunks text chunks, $thought thought chunks. ${text.take(100)}")
        check(controller.prepareCloudTurn(app, ready, user, emptyList(), emptyList()) { input, options ->
            android.util.Log.i("CwcParity", "Budget=${options?.get("inputBudgetTokens")}, system estimate=${options?.get("systemPromptEstimate")}")
            controller.startCloudChat(input, ready, options)
        }) { controller.state.value.note }
        val result = controller.state.first { !it.busy }
        val run = result.runs.singleOrNull()
        check(run != null && run.status == "succeeded" && run.text.isNotBlank()) { "${result.note} ${run?.status}" }
        android.util.Log.i("CwcParity", "Cloud: ${run.lastSeq} events, ${run.reasoning.length} thought chars, ${run.usage}. ${run.text.take(100)}")
        val (local, remote) = observed.await()
        for (k in listOf("model", "temperature", "top_p", "stream")) {
            val equal = if (k == "temperature" || k == "top_p") {
                local.getValue(k).jsonPrimitive.content.toDouble() == remote.getValue(k).jsonPrimitive.content.toDouble()
            } else local[k] == remote[k]
            check(equal) { "Different $k: ${local[k]} vs ${remote[k]}" }
        }
        val messages = listOf(local, remote).map { it.getValue("messages").jsonArray }
        val same = messages[0] == messages[1]
        val normalized = messages.map { it.toString().replace(Regex("[0-9]{2}:[0-9]{2} "), "HH:mm ") }
        android.util.Log.i("CwcParity", "Same messages ignoring clock: ${normalized[0] == normalized[1]}")
        android.util.Log.i("CwcParity", "Same messages: $same, lengths ${messages.map { it.toString().length }}, differing keys: ${(local.keys + remote.keys).filter { local[it] != remote[it] }}")
        check(messages.all { it.first().toString().contains("CWC-REAL-72") })
        check(messages[0].last() == messages[1].last())
        val index = normalized[0].commonPrefixWith(normalized[1]).length
        check(normalized[0] == normalized[1]) { "System prompts differ at $index" }
    } finally {
        probe.close()
        controller.close()
    }
}

// Only this test's fixed, non-secret prompts. No headers, private messages or keys are recorded.
private fun ServerSocket.passToTestModel(question: String): JsonObject = accept().use { request ->
    request.soTimeout = 15000
    val wire = request.source().buffer()
    check(wire.readUtf8LineStrict() == "POST /v1/chat/completions HTTP/1.1")
    var length = -1L
    while (true) {
        val header = wire.readUtf8LineStrict(8192)
        if (header.isEmpty()) break
        if (header.startsWith("content-length:", true)) length = header.substringAfter(':').trim().toLong()
    }
    require(length in 1..1_000_000L)
    val bytes = wire.readByteArray(length)
    val body = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
    check(body["model"]?.jsonPrimitive?.content == "Qwen3-0.6B")
    check(body.getValue("messages").jsonArray.last().toString().contains(question))
    android.util.Log.i("CwcParity", "Model request: ${body.keys}; temperature=${body["temperature"]}, top_p=${body["top_p"]}, stream=${body["stream"]}")
    Socket("127.0.0.1", 28789).use { model ->
        model.soTimeout = 170000
        model.getOutputStream().apply {
            write("POST /v1/chat/completions HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\nConnection: close\r\nContent-Length: $length\r\n\r\n".encodeToByteArray())
            write(bytes)
            flush()
        }
        model.getInputStream().copyTo(request.getOutputStream())
    }
    body
}

private const val DOC_QUESTION = "Read the nine notes. Return the last item's code."

internal suspend fun uploadRealDocuments(app: Context, profile: MainCloudProfile, runId: String) = coroutineScope {
    check(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
    val saved = MainCloudProfileStore(File(app.noBackupFilesDir, MAIN_CLOUD_PROFILE_FILE))
    check((saved.read() as MainCloudProfileRead.Valid).profile.trust?.fingerprint == profile.trust?.fingerprint)
    val controller = MainCloudConversation(this, saved, MainCloudSessionStore(File(app.noBackupFilesDir, "isolated-instrumentation-session-" + runId), AndroidCloudSessionKeys("cwc.qa.android." + runId)))
    val probe = ServerSocket(28790, 1, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 190000 }
    try {
        controller.selectCloud(restore = false)
        controller.restoreSavedSession()
        val signedIn = controller.state.first { !it.busy }
        check(signedIn.connected && signedIn.accountEmail?.endsWith("@example.invalid") == true) { signedIn.note }
        val settings = EntryPointAccessors.fromApplication(app, CloudComposerEntryPoint::class.java).skillSettings()
        val platform = settings.fetchPlatformV2s().singleOrNull { it.enabled && it.apiUrl == "http://127.0.0.1:28790" }
            ?: error("Local Ollama parity platform not found")
        controller.pairOllama(platform, platform.model, signedIn.accountEpoch)
        val model = controller.state.first { !it.busy && it.cloudModels.any { model -> model.onDevice } }.cloudModels.single { it.onDevice }
        controller.chooseCloudModel(model.id)
        val sync = checkNotNull(controller.accountSkills)
        sync.refresh()
        val library = checkNotNull(controller.state.value.skillLibrary)
        val sample = AccountSkillVariant("Notes", "Use the short note format.",
            listOf(AccountSkillText("references/notes.md", "Use the prefix NOTE-PARITY in the answer.")), emptyList())
        if (library.packages.isEmpty()) sync.upload(library, AccountSkillPack("Notes", listOf(sample)).checkedContent(), null)
        val ready = controller.state.first { !it.busy && it.displayedCloudModelId == model.id }
        val grant = checkNotNull(ready.skillLibrary).packages.single()
        val skills = listOf(PendingTextSkillSelection(grant.pick(0), TextSkillSelectionScope.SESSION))
        val documents = (1..9).map { i ->
            val file = File(app.cacheDir, "note-$i.txt").apply { writeText("Item $i: CODE-$i") }
            ChatAttachmentDraft(file.path, mimeType = "text/plain", status = ChatAttachmentDraft.Status.Ready)
        }
        val observed = async(Dispatchers.IO) { probe.passToTestModel(DOC_QUESTION) }
        check(controller.prepareCloudTurn(app, ready, DOC_QUESTION, documents, skills.cloudCandidates()) { input, options ->
            controller.startCloudChat(input, ready, options, skills)
        }) { controller.state.value.note }
        val result = controller.state.first { !it.busy }
        val answer = result.runs.singleOrNull()
        check(answer != null && answer.status == "succeeded" && answer.attachments.size == 9) { "${result.note} ${answer?.status}" }
        val messages = observed.await().getValue("messages").jsonArray
        check(messages.first().toString().contains("NOTE-PARITY"))
        check((1..9).all { messages.last().toString().contains("CODE-$it") })
        android.util.Log.i("CwcParity", "Account skill reference and all nine documents reached model. ${answer.text.take(130)}")
    } finally {
        probe.close()
        controller.close()
    }
}

internal suspend fun checkPeerVersion(profile: MainCloudProfile, email: String, password: String, restore: Boolean) {
    val client = CloudChatClient.signInAccount(email, password, profile.origin, profile.trust, profile.trust?.fingerprint)
    try {
        // The thread title is chosen when the thread is created and may be an
        // earlier conversation title. Locate the document run by its persisted
        // input instead of assuming the title was rewritten by the send path.
        var match: Pair<CloudChatThread, CloudChatSnapshot>? = null
        for (thread in client.listThreads()) {
            val candidate = client.getThread(thread.id)
            if (candidate.runs.any { it.input == DOC_QUESTION }) {
                match = thread to candidate
                break
            }
        }
        val found = match ?: error("Document parity run not found")
        val thread = found.first
        val snapshot = found.second
        val run = snapshot.runs.single { it.input == DOC_QUESTION }
        check(client.accountSkillSession(thread.id).getValue("bindings").jsonArray.size == 1)
        val files = client.attachments(run.id)
        check(files.size == 9)
        val last = files.last().jsonObject
        val bytes = java.io.ByteArrayOutputStream()
        client.readAttachment(last.getValue("fileId").jsonPrimitive.content, false, last.getValue("sizeBytes").jsonPrimitive.content.toInt(), bytes)
        check(bytes.toString("UTF-8") == "Item 9: CODE-9")
        if (restore) {
            check(run.text == "Updated on a second device")
            client.changeVersion(thread, run.id, checkNotNull(run.versions?.previous), null, null)
            val original = client.getThread(thread.id).runs.single()
            check(original.versions?.next == run.id && original.usage?.input != null && original.reasoning.isNotBlank())
        } else {
            client.changeVersion(thread, run.id, null, "Updated on a second device", "")
            check(client.getThread(thread.id).runs.single().versions?.previous == run.id)
        }
    } finally {
        client.signOut()
    }
}

