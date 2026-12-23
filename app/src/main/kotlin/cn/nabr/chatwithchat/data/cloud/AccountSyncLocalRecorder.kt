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
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal fun syncThreadResourceId(localChatId: Int): String =
    UUID.nameUUIDFromBytes("cwc:local-chat:$localChatId".toByteArray(StandardCharsets.UTF_8)).toString()

internal fun syncMessageResourceId(localChatId: Int, localMessageId: Int): String =
    UUID.nameUUIDFromBytes("cwc:local-message:$localChatId:$localMessageId".toByteArray(StandardCharsets.UTF_8)).toString()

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

    suspend fun recordChat(chatRoom: ChatRoomV2) {
        val accountKey = accountStore.current() ?: return
        recordChat(accountKey, chatRoom)
        workScheduler.schedule()
    }

    suspend fun deleteChat(chatRoom: ChatRoomV2) {
        val accountKey = accountStore.current() ?: return
        val binding = dao.binding(accountKey, chatRoom.id) ?: return
        messageDao.loadMessages(chatRoom.id).forEach { message ->
            if (message.platformType != null && message.id > 0) {
                dao.deletePendingForResource(accountKey, "message_version", syncMessageResourceId(chatRoom.id, message.id))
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
        chatRoomDao.getChatRooms().forEach { recordChat(accountKey, it) }
    }

    /** Records the message rows that are the local equivalent of persisted assistant runs. */
    suspend fun recordMessages(chatId: Int) {
        val accountKey = accountStore.current() ?: return
        val chat = chatRoomDao.getChatRoom(chatId) ?: return
        val thread = ensureThreadBinding(accountKey, chat)
        val messages = messageDao.loadMessages(chatId)
        messages.filter { it.platformType != null && it.id > 0 }.forEach { message ->
            recordMessage(accountKey, thread, message, messages)
        }
        workScheduler.schedule()
    }

    suspend fun recordScheduledTask(task: ChatScheduledTask) {
        val accountKey = accountStore.current() ?: return
        recordScheduledTask(accountKey, task)
        workScheduler.schedule()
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

    private suspend fun recordChat(accountKey: String, chatRoom: ChatRoomV2) {
        if (chatRoom.id <= 0) return
        val binding = ensureThreadBinding(accountKey, chatRoom)
        val current = dao.remoteById(accountKey, binding.resourceType, binding.resourceId)
        val value = buildJsonObject {
            put("id", binding.resourceId)
            put("title", chatRoom.title.replace('\u0000', ' ').take(512))
            put("revision", (current?.revision ?: 0) + 1)
            put("archived", false)
        }
        enqueueLatest(accountKey, "thread", binding.resourceId, current?.revision, value)

        val messages = messageDao.loadMessages(chatRoom.id)
        messages.filter { it.platformType != null && it.id > 0 }.forEach { message ->
            recordMessage(accountKey, binding, message, messages)
        }
        scheduledTaskDao.list(chatRoom.id).forEach { recordScheduledTask(accountKey, it) }
    }

    private suspend fun recordMessage(
        accountKey: String,
        thread: AccountSyncBinding,
        message: MessageV2,
        messages: List<MessageV2>
    ) {
        val resourceId = syncMessageResourceId(message.chatId, message.id)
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
        dao.saveResourceBinding(
            AccountSyncResourceBinding(
                accountKey = accountKey,
                resourceType = "message_version",
                resourceId = resourceId,
                localChatId = message.chatId,
                localMessageId = message.id
            )
        )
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
        enqueueLatest(accountKey, "message_version", resourceId, current?.revision, value)
    }

    private suspend fun recordScheduledTask(accountKey: String, task: ChatScheduledTask) {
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
            return
        }
        val chat = chatRoomDao.getChatRoom(task.chatId) ?: return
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
            return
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
        enqueueLatest(accountKey, "scheduled_task", task.taskId, current?.revision, value)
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
