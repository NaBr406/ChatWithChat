package cn.nabr.chatwithchat.data.cloud

import android.content.Context
import android.net.Uri
import cn.nabr.chatwithchat.data.attachment.DocumentTextExtractor
import cn.nabr.chatwithchat.data.attachment.DocumentTextLimits
import cn.nabr.chatwithchat.data.database.dao.ChatPlatformModelV2Dao
import cn.nabr.chatwithchat.data.database.dao.ChatRoomV2Dao
import cn.nabr.chatwithchat.data.database.entity.ChatPlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.model.AvailableChatModel
import cn.nabr.chatwithchat.data.model.ReasoningMode
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.tool.ToolApprovalAuthority
import cn.nabr.chatwithchat.data.tool.ToolCall
import cn.nabr.chatwithchat.data.tool.ToolExecutionContextFactory
import cn.nabr.chatwithchat.util.FileUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonPrimitive

/** Local choices are never deserialized from an approval, persisted in its wire body, or shown to the model. */
internal class DeviceModelChoice(val model: AvailableChatModel) {
    val label = "${model.platformName} · ${model.displayName}"
}

internal class DeviceConsent(
    val permissionGranted: Boolean = true,
    val document: Uri? = null,
    val model: DeviceModelChoice? = null
)

internal fun deviceRoomKey(origin: String, owner: String, threadId: String): String {
    require(origin.isNotBlank() && owner.isNotBlank() && threadId.matches(deviceIdPattern))
    return legacyDigest("device-task-room-v1\u0000$origin\u0000$owner\u0000$threadId")
}

internal class CloudDeviceActions @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val tools: CloudDeviceTools,
    private val settings: SettingRepository,
    private val rooms: ChatRoomV2Dao,
    private val models: ChatPlatformModelV2Dao,
    private val approval: ToolApprovalAuthority,
    private val contexts: ToolExecutionContextFactory
) {
    private val links = context.getSharedPreferences("device-task-rooms-v1", Context.MODE_PRIVATE)
    private val roomMutex = Mutex()

    suspend fun choices(prompt: ApprovalPrompt, key: String): List<DeviceModelChoice> {
        val available = settings.fetchEnabledChatModels()
        return when (prompt.approval.name) {
            "create_scheduled_task" -> boundRoom(key)?.let { room ->
                val config = models.getByChatId(room.id).singleOrNull() ?: return emptyList()
                available.filter { it.platformUid == config.platformUid && it.modelId == config.model }
            } ?: available
            else -> emptyList()
        }.map(::DeviceModelChoice)
    }

    suspend fun perform(
        prompt: ApprovalPrompt,
        key: String,
        state: DeviceRunState,
        consent: DeviceConsent
    ): DeviceToolResult {
        val request = prompt.approval
        if (!consent.permissionGranted) throw DeviceFailure("permission_denied")
        if (!tools.validArguments(request) || !tools.allowedNow(request.name)) throw DeviceFailure("unavailable")
        val call = ToolCall(request.id, request.name, request.arguments.toString())
        val result = when (request.name) {
            "read_device_document" -> DeviceToolResult(readDocument(requireNotNull(consent.document)))
            else -> {
                val chatId = when (request.name) {
                    "create_scheduled_task" -> {
                        val model = verifyChoice(prompt, key, consent)
                        taskRoom(key, model, request.arguments.getValue("title").jsonPrimitive.content)
                    }
                    "list_scheduled_tasks" -> boundRoom(key)?.id ?: return DeviceToolResult("""{"tasks":[]}""")
                    "update_scheduled_task" -> requireNotNull(boundRoom(key)).id
                    "ask_user_question" -> CLOUD_QUESTION_CHAT_ID
                    else -> 0
                }
                val execution = contexts.create(call, approval.approve(call).getOrThrow(), chatId, prompt.run).getOrThrow()
                tools.execute(request, state, execution)
            }
        }
        if (!tools.allowedNow(call.name) || !safeDeviceOutput(result.text)) throw DeviceFailure("unavailable")
        if (call.name in setOf("read_device_document", "list_scheduled_tasks", "ask_user_question")) {
            // Free text can contain a copied credential with no identifying prefix. Compare in memory;
            // do not include the offending value or the local settings in the error receipt.
            val copied = settings.fetchPlatformV2s().any { platform ->
                val token = platform.token?.trim().orEmpty()
                (token.isNotEmpty() && token in result.text) || platform.customHeaders.lineSequence().any { header ->
                    val value = header.substringAfter(':', "").trim()
                    value.length >= 8 && value in result.text
                }
            }
            val searchKey = settings.fetchWebSearchAnySearchApiKey().trim()
            if (copied || (searchKey.isNotEmpty() && searchKey in result.text)) throw DeviceFailure("unavailable")
        }
        return result
    }

    private suspend fun verifyChoice(prompt: ApprovalPrompt, key: String, consent: DeviceConsent): AvailableChatModel {
        val available = choices(prompt, key)
        if (available.isEmpty()) throw DeviceFailure("unavailable")
        consent.model?.let { explicit ->
            return available.single { it.model == explicit.model }.model
        }
        val preferred = settings.resolveDefaultChatModel()
        return available.firstOrNull { choice ->
            preferred != null &&
                choice.model.platformUid == preferred.platformUid &&
                choice.model.modelId == preferred.modelId
        }?.model ?: available.first().model
    }

    private suspend fun boundRoom(key: String): ChatRoomV2? {
        val link = links.getString(key, null)?.split(':') ?: return null
        val id = link.first().toIntOrNull() ?: return null
        return rooms.getHistoryByIds(listOf(id)).singleOrNull()?.takeIf {
            it.createdAt.toString() == link.getOrNull(1) && it.enabledPlatform.singleOrNull() == link.getOrNull(2)
        }
    }

    // ChatTaskStore and ScheduledChatRunner require a real Room chat. The server never picks its ID.
    // Bind only a newly created local room, never the active local chat or an arbitrary existing one.
    private suspend fun taskRoom(key: String, model: AvailableChatModel, title: String): Int = roomMutex.withLock {
        boundRoom(key)?.let { return@withLock it.id }
        val room = ChatRoomV2(title = title.trim().take(80), enabledPlatform = listOf(model.platformUid))
        val id = rooms.addChatRoom(room).toInt()
        models.upsertAll(ChatPlatformModelV2(id, model.platformUid, model.modelId, ReasoningMode.AUTO.storageValue))
        withContext(Dispatchers.IO) {
            check(links.edit().putString(key, "$id:${room.createdAt}:${model.platformUid}").commit())
        }
        id
    }

    private suspend fun readDocument(uri: Uri): String = withContext(Dispatchers.IO) {
        require(uri.scheme == "content" && !uri.authority.isNullOrBlank())
        val resolver = context.contentResolver
        val mime = requireNotNull(resolver.getType(uri))
        require(FileUtils.isTextDocumentMimeType(mime))
        val tmp = File.createTempFile("selected-document-", ".tmp", context.cacheDir)
        try {
            requireNotNull(resolver.openInputStream(uri)).use { input ->
                tmp.outputStream().use { out ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= DocumentTextLimits.MAX_PDF_BYTES)
                        out.write(buffer, 0, n)
                    }
                }
            }
            val document = requireNotNull(DocumentTextExtractor.extract(context, tmp.path, mime))
            require(!document.truncated && safeDeviceOutput(document.text))
            document.text
        } finally {
            tmp.delete()
        }
    }
}

internal const val CLOUD_QUESTION_CHAT_ID = Int.MIN_VALUE

internal fun safeDeviceOutput(text: String): Boolean = text.isNotBlank() && '\u0000' !in text &&
    text.encodeToByteArray().size <= 32_768 && Charsets.UTF_8.newEncoder().canEncode(text) &&
    !Regex("""(?i)\bbearer\s+\S+|(?:api[_-]?key|token|password|secret)\s*[:=]\s*\S+|\bsk-[\w-]{16,}|-----BEGIN [A-Z ]*PRIVATE KEY-----""").containsMatchIn(text)
