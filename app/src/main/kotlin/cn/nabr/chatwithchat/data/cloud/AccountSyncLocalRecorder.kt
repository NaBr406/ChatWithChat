package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.dao.AccountSyncDao
import cn.nabr.chatwithchat.data.database.dao.ChatRoomV2Dao
import cn.nabr.chatwithchat.data.database.dao.MessageV2Dao
import cn.nabr.chatwithchat.data.database.entity.AccountSyncBinding
import cn.nabr.chatwithchat.data.database.entity.AccountSyncMaterializationIssue
import cn.nabr.chatwithchat.data.database.entity.AccountSyncOutbox
import cn.nabr.chatwithchat.data.database.entity.AccountSyncResourceBinding
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.effectiveContent
import cn.nabr.chatwithchat.data.database.entity.effectiveThoughts
import cn.nabr.chatwithchat.data.database.entity.effectiveTokenUsage
import cn.nabr.chatwithchat.data.database.entity.effectiveToolProgress
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTaskDao
import dagger.hilt.android.scopes.ViewModelScoped
import java.nio.charset.StandardCharsets
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal fun syncThreadResourceId(localChatId: Int): String =
    UUID.nameUUIDFromBytes("cwc:local-chat:$localChatId".toByteArray(StandardCharsets.UTF_8)).toString()

internal fun syncMessageResourceId(localChatId: Int, localMessageId: Int): String =
    UUID.nameUUIDFromBytes("cwc:local-message:$localChatId:$localMessageId".toByteArray(StandardCharsets.UTF_8)).toString()

internal fun isRemoteThreadArchived(remoteValueJson: String?, json: Json): Boolean =
    remoteValueJson?.let { raw ->
        runCatching { json.parseToJsonElement(raw).jsonObject["archived"]?.jsonPrimitive?.booleanOrNull }.getOrNull()
    } == true

internal fun sameSyncedResourcePayload(
    resourceType: String,
    localValue: JsonObject,
    remoteValueJson: String?,
    json: Json
): Boolean {
    if (remoteValueJson.isNullOrBlank()) return false
    val remoteValue = runCatching { json.parseToJsonElement(remoteValueJson).jsonObject }.getOrNull() ?: return false
    return when (resourceType) {
        "thread" -> {
            localValue["title"]?.jsonPrimitive?.contentOrNull?.trim() ==
                remoteValue["title"]?.jsonPrimitive?.contentOrNull?.trim() &&
                localValue["archived"]?.jsonPrimitive?.booleanOrNull ==
                remoteValue["archived"]?.jsonPrimitive?.booleanOrNull
        }
        "message_version" -> {
            localValue["threadId"]?.jsonPrimitive?.contentOrNull ==
                remoteValue["threadId"]?.jsonPrimitive?.contentOrNull &&
                localValue["input"]?.jsonPrimitive?.contentOrNull.orEmpty() ==
                remoteValue["input"]?.jsonPrimitive?.contentOrNull.orEmpty() &&
                localValue["text"]?.jsonPrimitive?.contentOrNull.orEmpty() ==
                remoteValue["text"]?.jsonPrimitive?.contentOrNull.orEmpty() &&
                localValue["modelConfigId"]?.jsonPrimitive?.contentOrNull ==
                remoteValue["modelConfigId"]?.jsonPrimitive?.contentOrNull &&
                localValue["detail"]?.jsonObject?.get("reasoning")?.jsonPrimitive?.contentOrNull.orEmpty() ==
                remoteValue["detail"]?.jsonObject?.get("reasoning")?.jsonPrimitive?.contentOrNull.orEmpty()
        }
        "scheduled_task" -> {
            localValue["threadId"]?.jsonPrimitive?.contentOrNull ==
                remoteValue["threadId"]?.jsonPrimitive?.contentOrNull &&
                localValue["prompt"]?.jsonPrimitive?.contentOrNull ==
                remoteValue["prompt"]?.jsonPrimitive?.contentOrNull &&
                localValue["schedule"]?.jsonPrimitive?.contentOrNull ==
                remoteValue["schedule"]?.jsonPrimitive?.contentOrNull &&
                localValue["timezone"]?.jsonPrimitive?.contentOrNull ==
                remoteValue["timezone"]?.jsonPrimitive?.contentOrNull &&
                localValue["enabled"]?.jsonPrimitive?.booleanOrNull ==
                remoteValue["enabled"]?.jsonPrimitive?.booleanOrNull &&
                localValue["status"]?.jsonPrimitive?.contentOrNull ==
                remoteValue["status"]?.jsonPrimitive?.contentOrNull
        }
        else -> false
    }
}

@Singleton
class AccountSyncLocalRecorder @Inject constructor(
    private val dao: AccountSyncDao,
    private val chatRoomDao: ChatRoomV2Dao,
    private val messageDao: MessageV2Dao,
    private val scheduledTaskDao: ChatScheduledTaskDao,
    private val accountStore: AccountSyncAccountStore,
    private val workScheduler: AccountSyncWorkScheduler
) {
    private val json = Json { encodeDefaults = true; explicitNulls = false }

    fun activeAccountKey(): String? = accountStore.current()

    fun clearActiveAccount(accountKey: String? = null) {
        accountStore.clear(accountKey)
    }

    suspend fun recordChat(chatRoom: ChatRoomV2) {
        val accountKey = accountStore.current() ?: return
        if (chatRoom.id <= 0 || chatRoom.enabledPlatform.isEmpty()) return
        if (recordChat(accountKey, chatRoom, fromStartupScan = false)) {
            workScheduler.schedule()
        }
    }

    suspend fun deleteChat(chatRoom: ChatRoomV2) {
        val accountKey = accountStore.current() ?: return
        if (chatRoom.enabledPlatform.isEmpty()) return
        val binding = dao.binding(accountKey, chatRoom.id) ?: return
        messageDao.loadMessages(chatRoom.id).forEach { message ->
            if (message.platformType != null && message.id > 0) {
                val messageResourceId = dao.resourceBindingByLocalMessage(accountKey, "message_version", message.id)?.resourceId
                    ?: syncMessageResourceId(chatRoom.id, message.id)
                dao.deletePendingForResource(accountKey, "message_version", messageResourceId)
            }
        }
        scheduledTaskDao.list(chatRoom.id).forEach { task ->
            dao.deletePendingForResource(accountKey, "scheduled_task", task.taskId)
        }
        dao.deletePendingForResource(accountKey, binding.resourceType, binding.resourceId)
        dao.enqueue(
            AccountSyncOutbox(
                opId = UUID.randomUUID().toString(),
                accountKey = accountKey,
                resourceType = binding.resourceType,
                resourceId = binding.resourceId,
                operation = "delete",
                baseRevision = dao.remoteById(accountKey, binding.resourceType, binding.resourceId)?.revision,
                valueJson = null
            )
        )
        workScheduler.schedule()
    }

    suspend fun recordExistingChats(accountKey: String) {
        accountStore.set(accountKey)
        chatRoomDao.getChatRooms()
            .filter { it.enabledPlatform.isNotEmpty() }
            .forEach { recordChat(accountKey, it, fromStartupScan = true) }
    }

    /** Records the message rows that are the local equivalent of persisted assistant runs. */
    suspend fun recordMessages(chatId: Int) {
        val accountKey = accountStore.current() ?: return
        val chat = chatRoomDao.getChatRoom(chatId) ?: return
        if (chat.enabledPlatform.isEmpty()) return
        val thread = ensureThreadBinding(accountKey, chat)
        val currentThread = dao.remoteById(accountKey, "thread", thread.resourceId)
        if (isRemoteThreadArchived(currentThread?.valueJson, json)) return
        val messages = messageDao.loadMessages(chatId)
        var enqueued = false
        messages.filter { it.platformType != null && it.id > 0 }.forEach { message ->
            if (recordMessage(accountKey, thread, message, messages, fromStartupScan = false)) {
                enqueued = true
            }
        }
        if (enqueued) workScheduler.schedule()
    }

    suspend fun recordScheduledTask(task: ChatScheduledTask) {
        val accountKey = accountStore.current() ?: return
        if (recordScheduledTask(accountKey, task, fromStartupScan = false)) {
            workScheduler.schedule()
        }
    }

    suspend fun deleteScheduledTask(task: ChatScheduledTask) {
        val accountKey = accountStore.current() ?: return
        dao.deletePendingForResource(accountKey, "scheduled_task", task.taskId)
        val current = dao.remoteById(accountKey, "scheduled_task", task.taskId)
        dao.enqueue(
            AccountSyncOutbox(
                opId = UUID.randomUUID().toString(),
                accountKey = accountKey,
                resourceType = "scheduled_task",
                resourceId = task.taskId,
                operation = "delete",
                baseRevision = current?.revision,
                valueJson = null
            )
        )
        workScheduler.schedule()
    }

    private suspend fun recordChat(
        accountKey: String,
        chatRoom: ChatRoomV2,
        fromStartupScan: Boolean
    ): Boolean {
        if (chatRoom.id <= 0 || chatRoom.enabledPlatform.isEmpty()) return false
        val binding = ensureThreadBinding(accountKey, chatRoom)
        val current = dao.remoteById(accountKey, binding.resourceType, binding.resourceId)
        val archived = isRemoteThreadArchived(current?.valueJson, json)
        val value = buildJsonObject {
            put("id", binding.resourceId)
            put("title", chatRoom.title.replace('\u0000', ' ').trim().ifEmpty { "Untitled" }.take(120))
            put("revision", (current?.revision ?: 0) + 1)
            put("archived", archived)
        }
        var enqueued = enqueueIfChanged(
            accountKey = accountKey,
            resourceType = "thread",
            resourceId = binding.resourceId,
            current = current,
            value = value,
            skipIfOutboxExists = fromStartupScan
        )

        if (!archived) {
            val messages = messageDao.loadMessages(chatRoom.id)
            messages.filter { it.platformType != null && it.id > 0 }.forEach { message ->
                if (recordMessage(accountKey, binding, message, messages, fromStartupScan = fromStartupScan)) {
                    enqueued = true
                }
            }
        }
        scheduledTaskDao.list(chatRoom.id).forEach { task ->
            if (recordScheduledTask(accountKey, task, fromStartupScan = fromStartupScan)) {
                enqueued = true
            }
        }
        return enqueued
    }

    private suspend fun recordMessage(
        accountKey: String,
        thread: AccountSyncBinding,
        message: MessageV2,
        messages: List<MessageV2>,
        fromStartupScan: Boolean
    ): Boolean {
        val existingBinding = dao.resourceBindingByLocalMessage(accountKey, "message_version", message.id)
        val resourceId = existingBinding?.resourceId ?: syncMessageResourceId(message.chatId, message.id)
        val current = dao.remoteById(accountKey, "message_version", resourceId)
        val input = messages.firstOrNull { it.id == message.linkedMessageId }?.content.orEmpty()
        val modelUuid = message.platformType?.takeIf { runCatching { UUID.fromString(it) }.isSuccess }
        val value = buildJsonObject {
            put("id", resourceId)
            put("threadId", thread.resourceId)
            put("clientTurnId", "android_${message.chatId}_${message.id}")
            put("originalRevision", 0)
            put("input", input.replace('\u0000', ' '))
            put("text", message.effectiveContent().replace('\u0000', ' '))
            put("status", "succeeded")
            put("lastSeq", 1)
            if (modelUuid != null) {
                put("modelConfigId", modelUuid)
                put("modelRevision", 1)
            } else {
                put("modelConfigId", JsonNull)
                put("modelRevision", JsonNull)
            }
            putJsonObject("detail") {
                put("context", buildJsonObject {})
                put("reasoning", message.effectiveThoughts().replace('\u0000', ' '))
                put("toolEvents", json.encodeToJsonElement(message.effectiveToolProgress()))
                putJsonArray("attachments") {
                    message.attachments.forEach { attachment ->
                        add(buildJsonObject {
                            put("name", attachment.resolvedDisplayName.replace('\u0000', ' '))
                            put("mimeType", attachment.mimeType)
                            put("sizeBytes", attachment.sizeBytes)
                            put("source", "local")
                        })
                    }
                }
                put("usage", message.effectiveTokenUsage()?.let(json::encodeToJsonElement) ?: JsonNull)
            }
        }
        if (existingBinding == null) {
            dao.saveResourceBinding(
                AccountSyncResourceBinding(
                    accountKey = accountKey,
                    resourceType = "message_version",
                    resourceId = resourceId,
                    localChatId = message.chatId,
                    localMessageId = message.id
                )
            )
        }
        if (message.attachments.isNotEmpty()) {
            saveIssue(
                accountKey = accountKey,
                resourceType = "message_version",
                resourceId = resourceId,
                remoteSeq = "local-attachment-${message.id}",
                reason = "local_attachment_requires_cloud_upload",
                valueJson = json.encodeToString(JsonElement.serializer(), value["detail"]!!)
            )
        }
        return enqueueIfChanged(
            accountKey = accountKey,
            resourceType = "message_version",
            resourceId = resourceId,
            current = current,
            value = value,
            skipIfOutboxExists = fromStartupScan
        )
    }

    private suspend fun recordScheduledTask(
        accountKey: String,
        task: ChatScheduledTask,
        fromStartupScan: Boolean
    ): Boolean {
        val taskId = runCatching { UUID.fromString(task.taskId) }.getOrNull()
        if (taskId == null || task.chatId == null) {
            saveIssue(
                accountKey = accountKey,
                resourceType = "scheduled_task",
                resourceId = task.taskId,
                remoteSeq = "local-task-${task.taskId}",
                reason = if (task.chatId == null) "scheduled_task_has_no_local_thread" else "scheduled_task_id_is_not_uuid",
                valueJson = null
            )
            return false
        }
        val chat = chatRoomDao.getChatRoom(task.chatId) ?: return false
        if (chat.enabledPlatform.isEmpty()) return false
        val thread = ensureThreadBinding(accountKey, chat)
        val current = dao.remoteById(accountKey, "scheduled_task", task.taskId)
        val serverSchedule = localToServerSchedule(task.schedule)
        if (serverSchedule == null) {
            saveIssue(
                accountKey = accountKey,
                resourceType = "scheduled_task",
                resourceId = task.taskId,
                remoteSeq = "local-task-${task.taskId}",
                reason = "scheduled_task_unsupported_schedule",
                valueJson = null
            )
            return false
        }
        val status = if (!task.enabled) "paused" else taskStatus(task).takeIf { it != "running" } ?: "idle"
        val value = buildJsonObject {
            put("id", task.taskId)
            put("threadId", thread.resourceId)
            put("prompt", task.prompt.replace('\u0000', ' '))
            put("schedule", serverSchedule)
            put("timezone", task.zoneId.replace('\u0000', ' '))
            put("enabled", task.enabled)
            put("revision", (current?.revision ?: 0) + 1)
            put("status", status)
            task.nextRunAt?.let { put("nextRunAt", java.time.Instant.ofEpochSecond(it).toString()) }
            task.lastRunAt?.let { put("lastRunAt", java.time.Instant.ofEpochSecond(it).toString()) }
        }
        return enqueueIfChanged(
            accountKey = accountKey,
            resourceType = "scheduled_task",
            resourceId = task.taskId,
            current = current,
            value = value,
            skipIfOutboxExists = fromStartupScan
        )
    }

    private fun localToServerSchedule(schedule: String): String? {
        val parts = schedule.trim().split(Regex("\\s+"))
        return when (parts.firstOrNull()) {
            "once" -> "@once"
            "interval" -> parts.getOrNull(1)?.toLongOrNull()?.takeIf { it in 1..525600 }?.let { "@every ${it}m" }
            "daily" -> {
                val time = parts.getOrNull(1)?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() } ?: return null
                "${time.minute} ${time.hour} * * *"
            }
            "weekly" -> {
                val dow = parts.getOrNull(1)?.let { runCatching { java.time.DayOfWeek.valueOf(it.uppercase()) }.getOrNull() } ?: return null
                val time = parts.getOrNull(2)?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() } ?: return null
                val cronDow = if (dow == java.time.DayOfWeek.SUNDAY) 0 else dow.value
                "${time.minute} ${time.hour} * * $cronDow"
            }
            else -> schedule.trim().takeIf { it == "@once" || it.startsWith("@every ") || parts.size == 5 }
        }
    }

    private suspend fun ensureThreadBinding(accountKey: String, chatRoom: ChatRoomV2): AccountSyncBinding {
        return dao.binding(accountKey, chatRoom.id) ?: AccountSyncBinding(
            accountKey = accountKey,
            localChatId = chatRoom.id,
            resourceType = "thread",
            resourceId = syncThreadResourceId(chatRoom.id)
        ).also { dao.saveBinding(it) }
    }

    private suspend fun enqueueIfChanged(
        accountKey: String,
        resourceType: String,
        resourceId: String,
        current: cn.nabr.chatwithchat.data.database.entity.AccountSyncRemote?,
        value: JsonObject,
        skipIfOutboxExists: Boolean
    ): Boolean {
        if (sameSyncedResourcePayload(resourceType, value, current?.valueJson, json)) {
            dao.deletePendingForResource(accountKey, resourceType, resourceId)
            return false
        }
        if (skipIfOutboxExists && dao.outboxForResource(accountKey, resourceType, resourceId).isNotEmpty()) {
            return false
        }
        enqueueLatest(accountKey, resourceType, resourceId, current?.revision, value)
        return true
    }

    private suspend fun enqueueLatest(
        accountKey: String,
        resourceType: String,
        resourceId: String,
        baseRevision: Int?,
        value: JsonElement
    ) {
        dao.deletePendingForResource(accountKey, resourceType, resourceId)
        dao.enqueue(
            AccountSyncOutbox(
                opId = UUID.randomUUID().toString(),
                accountKey = accountKey,
                resourceType = resourceType,
                resourceId = resourceId,
                operation = "upsert",
                baseRevision = baseRevision,
                valueJson = json.encodeToString(JsonElement.serializer(), value)
            )
        )
    }

    private suspend fun saveIssue(
        accountKey: String,
        resourceType: String,
        resourceId: String,
        remoteSeq: String,
        reason: String,
        valueJson: String?
    ) {
        dao.saveMaterializationIssue(
            AccountSyncMaterializationIssue(accountKey, resourceType, resourceId, remoteSeq, reason, valueJson)
        )
    }

    private fun taskStatus(task: ChatScheduledTask): String = when {
        task.lastStatus == "执行中" -> "running"
        task.lastStatus?.contains("失败") == true -> "failed"
        !task.enabled -> "paused"
        else -> "idle"
    }
}
