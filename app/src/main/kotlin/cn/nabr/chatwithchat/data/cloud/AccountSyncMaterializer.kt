package cn.nabr.chatwithchat.data.cloud

import androidx.room.withTransaction
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.database.dao.AccountSyncDao
import cn.nabr.chatwithchat.data.database.dao.MessageV2Dao
import cn.nabr.chatwithchat.data.database.entity.AccountSyncBinding
import cn.nabr.chatwithchat.data.database.entity.AccountSyncMaterializationIssue
import cn.nabr.chatwithchat.data.database.entity.AccountSyncRemote
import cn.nabr.chatwithchat.data.database.entity.AccountSyncResourceBinding
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.data.schedule.ChatTaskStore
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

@Singleton
class AccountSyncMaterializer @Inject constructor(
    private val database: ChatDatabaseV2,
    private val syncDao: AccountSyncDao,
    private val messageDao: MessageV2Dao,
    private val taskStore: ChatTaskStore
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun retryIssue(accountKey: String, issue: AccountSyncMaterializationIssue): Boolean {
        syncDao.deleteMaterializationIssue(accountKey, issue.resourceType, issue.resourceId, issue.remoteSeq)
        val remote = syncDao.remoteById(accountKey, issue.resourceType, issue.resourceId)
        if (remote == null || remote.seq != issue.remoteSeq) return false
        apply(accountKey, listOf(remote))
        return syncDao.materializationIssue(accountKey, issue.resourceType, issue.resourceId, issue.remoteSeq) == null
    }

    suspend fun apply(accountKey: String, changes: List<AccountSyncRemote>) {
        if (changes.isEmpty()) return
        val threads = changes.filter { it.resourceType == "thread" }
        val messages = changes.filter { it.resourceType == "message_version" }
        if (threads.isNotEmpty() || messages.isNotEmpty()) {
            database.withTransaction {
                threads.forEach { applyThread(accountKey, it) }
                messages.forEach { applyMessage(accountKey, it) }
            }
        }
        changes.filter { it.resourceType == "scheduled_task" }.forEach { applyScheduledTask(accountKey, it) }
        changes.filter { it.resourceType == "attachment" }.forEach {
            if (it.operation == "delete") remove(accountKey, it.resourceType, it.resourceId)
            else issue(it, accountKey, "attachment_reference_requires_local_file_materialization")
        }
        changes.filter { it.resourceType == "tool" }.forEach {
            if (it.operation == "delete") remove(accountKey, it.resourceType, it.resourceId)
            else issue(it, accountKey, "hosted_mcp_reference_requires_local_credentials")
        }
    }

    suspend fun cancelCloudDelegatedLocalTask(taskId: String) {
        taskStore.cancelLocalWork(taskId)
    }

    suspend fun restoreLocalTasksAfterSignOut() {
        taskStore.restorePendingWork()
    }

    /** Removes exactly one remote resource without creating a local outbox operation. */
    suspend fun remove(accountKey: String, resourceType: String, resourceId: String) {
        when (resourceType) {
            "thread" -> database.withTransaction {
                syncDao.bindingForResource(accountKey, resourceType, resourceId)?.let { binding ->
                    database.chatRoomDao().getChatRoom(binding.localChatId)?.let { chatRoom ->
                        database.chatRoomDao().deleteChatRooms(chatRoom)
                    }
                    syncDao.deleteBindingForResource(accountKey, resourceType, resourceId)
                }
            }
            "message_version" -> database.withTransaction {
                syncDao.resourceBinding(accountKey, resourceType, resourceId)?.localMessageId?.let { messageId ->
                    messageDao.getMessage(messageId)?.let { messageDao.deleteMessages(it) }
                }
                syncDao.deleteResourceBinding(accountKey, resourceType, resourceId)
            }
            "scheduled_task" -> taskStore.removeMaterializedRemote(resourceId)
            else -> {
                syncDao.deleteBindingForResource(accountKey, resourceType, resourceId)
                syncDao.deleteResourceBinding(accountKey, resourceType, resourceId)
            }
        }
        syncDao.deleteMaterializationIssuesForResource(accountKey, resourceType, resourceId)
    }

    /**
     * Removes local shadow rooms previously materialized from cloud-only threads (`enabledPlatform`
     * empty) and prunes duplicate or orphaned conflict rows created by sync echo loops.
     *
     * Never writes to [AccountSyncLocalRecorder], so remote cloud threads stay intact on the server.
     */
    suspend fun cleanupShadowMaterializations(accountKey: String): Int = database.withTransaction {
        var purgedRooms = 0
        syncDao.bindings(accountKey)
            .filter { it.resourceType == "thread" }
            .forEach { binding ->
                val localRoom = database.chatRoomDao().getChatRoom(binding.localChatId)
                when {
                    localRoom == null -> {
                        syncDao.deleteResourceBindingsForChat(accountKey, binding.localChatId)
                        syncDao.deleteBindingForChat(accountKey, binding.localChatId)
                    }
                    isShadowCloudRoom(localRoom) -> {
                        purgeShadowChat(accountKey, binding, localRoom)
                        purgedRooms += 1
                    }
                }
            }

        syncDao.deleteMaterializationIssuesByReasons(
            accountKey,
            listOf("message_version_missing_local_thread", "scheduled_task_missing_local_thread")
        )

        val conflicts = syncDao.conflicts(accountKey)
        if (conflicts.isNotEmpty()) {
            val staleConflictIds = mutableListOf<String>()
            conflicts.groupBy { it.resourceType to it.resourceId }.forEach { (_, group) ->
                val latest = group.maxWithOrNull(compareBy({ it.createdAt }, { it.opId })) ?: return@forEach
                group.filter { it.opId != latest.opId }.forEach { staleConflictIds.add(it.opId) }
                if (isObsoleteUpsertConflict(accountKey, latest)) {
                    staleConflictIds.add(latest.opId)
                }
            }
            if (staleConflictIds.isNotEmpty()) {
                syncDao.deleteAccepted(staleConflictIds)
            }
        }
        purgedRooms
    }

    private suspend fun isShadowCloudRoom(room: ChatRoomV2): Boolean =
        room.enabledPlatform.isEmpty() && database.chatPlatformModelDao().getByChatId(room.id).isEmpty()

    private suspend fun purgeShadowChat(
        accountKey: String,
        binding: AccountSyncBinding,
        localRoom: ChatRoomV2
    ) {
        val messageResourceIds = linkedSetOf<String>()
        syncDao.resourceBindingsForChat(accountKey, localRoom.id).forEach { resourceBinding ->
            if (resourceBinding.resourceType == "message_version") {
                messageResourceIds.add(resourceBinding.resourceId)
            }
        }
        messageDao.loadMessages(localRoom.id).forEach { message ->
            if (message.id > 0) {
                messageResourceIds.add(syncMessageResourceId(localRoom.id, message.id))
            }
        }
        syncDao.deleteOutboxForResource(accountKey, "thread", binding.resourceId)
        syncDao.deleteMaterializationIssuesForResource(accountKey, "thread", binding.resourceId)
        messageResourceIds.forEach { messageResourceId ->
            syncDao.deleteOutboxForResource(accountKey, "message_version", messageResourceId)
            syncDao.deleteMaterializationIssuesForResource(accountKey, "message_version", messageResourceId)
        }
        syncDao.deleteResourceBindingsForChat(accountKey, localRoom.id)
        syncDao.deleteBindingForChat(accountKey, localRoom.id)
        database.chatRoomDao().deleteChatRooms(localRoom)
    }

    private suspend fun isObsoleteUpsertConflict(
        accountKey: String,
        row: cn.nabr.chatwithchat.data.database.entity.AccountSyncOutbox
    ): Boolean {
        if (row.operation != "upsert") return false
        val localValue = row.valueJson?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
        val remote = syncDao.remoteById(accountKey, row.resourceType, row.resourceId)
        if (localValue != null && sameSyncedResourcePayload(row.resourceType, localValue, remote?.valueJson, json)) {
            return true
        }
        return when (row.resourceType) {
            "thread" -> {
                val binding = syncDao.bindingForResource(accountKey, "thread", row.resourceId) ?: return true
                val room = database.chatRoomDao().getChatRoom(binding.localChatId) ?: return true
                room.enabledPlatform.isEmpty()
            }
            "message_version" -> {
                val binding = syncDao.resourceBinding(accountKey, "message_version", row.resourceId) ?: return true
                val messageId = binding.localMessageId ?: return true
                val message = messageDao.getMessage(messageId) ?: return true
                val room = database.chatRoomDao().getChatRoom(message.chatId) ?: return true
                room.enabledPlatform.isEmpty()
            }
            else -> false
        }
    }

    private suspend fun applyThread(accountKey: String, change: AccountSyncRemote) {
        val binding = syncDao.bindingForResource(accountKey, "thread", change.resourceId)
        if (change.operation == "delete") {
            remove(accountKey, "thread", change.resourceId)
            return
        }
        if (binding == null) {
            // Cloud-only threads are served directly by MainCloudConversation and CloudThreadCacheStore.
            // Do not materialize duplicate empty-platform shadow rooms into the local direct chat table.
            return
        }
        val localRoom = database.chatRoomDao().getChatRoom(binding.localChatId)
        if (localRoom == null) {
            syncDao.deleteBindingForResource(accountKey, "thread", change.resourceId)
            return
        }
        if (isShadowCloudRoom(localRoom)) {
            purgeShadowChat(accountKey, binding, localRoom)
            return
        }
        val value = parseObject(change, accountKey) ?: return
        val title = value["title"]?.jsonPrimitive?.content?.replace('\u0000', ' ')?.take(50)
        if (title.isNullOrBlank()) {
            issue(change, accountKey, "thread_missing_title")
            return
        }
        if (localRoom.title != title) database.chatRoomDao().updateChatRoomTitle(localRoom.id, title)
    }

    private suspend fun applyMessage(accountKey: String, change: AccountSyncRemote) {
        val binding = syncDao.resourceBinding(accountKey, "message_version", change.resourceId)
        if (change.operation == "delete") {
            remove(accountKey, "message_version", change.resourceId)
            return
        }
        val value = parseObject(change, accountKey) ?: return
        val threadId = value["threadId"]?.jsonPrimitive?.content
        val thread = threadId?.let { syncDao.bindingForResource(accountKey, "thread", it) }
        val localRoom = thread?.let { database.chatRoomDao().getChatRoom(it.localChatId) }
        if (thread == null || localRoom == null || localRoom.enabledPlatform.isEmpty()) {
            // Belongs to a cloud-only thread (or a purged shadow room), not a local direct chat.
            return
        }
        val text = value["text"]?.jsonPrimitive?.content?.replace('\u0000', ' ') ?: ""
        val input = value["input"]?.jsonPrimitive?.content?.replace('\u0000', ' ').orEmpty()
        val reasoning = value["detail"]?.jsonObject?.get("reasoning")?.jsonPrimitive?.content
            ?.replace('\u0000', ' ').orEmpty()
        val model = value["modelConfigId"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: "cloud"
        val localMessageId = binding?.localMessageId
        val local = if (localMessageId != null) messageDao.getMessage(localMessageId) else null
        if (local != null) {
            messageDao.editMessages(local.copy(content = text, thoughts = reasoning, platformType = model))
        } else {
            val timestamp = change.modifiedAt.toEpochSecondOrNow()
            val userId = messageDao.addMessage(
                MessageV2(
                    chatId = thread.localChatId,
                    content = input,
                    platformType = null,
                    createdAt = timestamp
                )
            ).toInt()
            val localId = messageDao.addMessage(
                MessageV2(
                    chatId = thread.localChatId,
                    content = text,
                    thoughts = reasoning,
                    linkedMessageId = userId,
                    platformType = model,
                    createdAt = timestamp
                )
            ).toInt()
            syncDao.saveResourceBinding(
                AccountSyncResourceBinding(
                    accountKey = accountKey,
                    resourceType = "message_version",
                    resourceId = change.resourceId,
                    localChatId = thread.localChatId,
                    localMessageId = localId
                )
            )
        }
        val detail = value["detail"]?.jsonObject
        if (detail?.get("attachments")?.jsonArray?.isNotEmpty() == true) {
            issue(change, accountKey, "remote_attachment_reference_only", detail.toString())
        }
        if (detail?.get("toolEvents")?.jsonArray?.isNotEmpty() == true) {
            issue(change, accountKey, "remote_tool_events_not_materialized", detail.toString())
        }
    }

    private suspend fun applyScheduledTask(accountKey: String, change: AccountSyncRemote) {
        if (change.operation == "delete") {
            remove(accountKey, "scheduled_task", change.resourceId)
            return
        }
        val value = parseObject(change, accountKey) ?: return
        val taskId = value["id"]?.jsonPrimitive?.content
        val threadId = value["threadId"]?.jsonPrimitive?.content
        if (taskId != change.resourceId || runCatching { UUID.fromString(taskId) }.isFailure) {
            issue(change, accountKey, "scheduled_task_invalid_id")
            return
        }
        val thread = threadId?.let { syncDao.bindingForResource(accountKey, "thread", it) }
        val localRoom = thread?.let { database.chatRoomDao().getChatRoom(it.localChatId) }
        if (thread == null || localRoom == null || localRoom.enabledPlatform.isEmpty()) {
            // Cloud-only thread tasks are managed natively via CloudScheduledTask.
            return
        }
        val prompt = value["prompt"]?.jsonPrimitive?.content?.replace('\u0000', ' ')
        val schedule = value["schedule"]?.jsonPrimitive?.content?.replace('\u0000', ' ')
        val zoneId = value["timezone"]?.jsonPrimitive?.content
        if (prompt.isNullOrBlank() || schedule.isNullOrBlank() || zoneId.isNullOrBlank()) {
            issue(change, accountKey, "scheduled_task_missing_required_value")
            return
        }
        val enabled = value["enabled"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
        val status = value["status"]?.jsonPrimitive?.content.orEmpty()
        val nextRunAt = value["nextRunAt"]?.jsonPrimitive?.contentOrNull?.toEpochSecondOrNull()
        val localSchedule = serverToLocalSchedule(schedule, zoneId, nextRunAt)
        if (localSchedule == null) {
            issue(change, accountKey, "scheduled_task_unsupported_local_schedule")
            return
        }
        val task = ChatScheduledTask(
            taskId = taskId,
            chatId = thread.localChatId,
            title = prompt.take(200),
            prompt = prompt.take(8000),
            schedule = localSchedule.take(128),
            zoneId = zoneId,
            enabled = enabled,
            nextRunAt = nextRunAt,
            lastRunAt = value["lastRunAt"]?.jsonPrimitive?.contentOrNull?.toEpochSecondOrNull(),
            lastStatus = when (status) {
                "running" -> ChatTaskStore.RUNNING
                "failed" -> "failed"
                "paused" -> "paused"
                else -> null
            }
        )
        taskStore.applyMaterializedRemote(task)
    }

    private fun serverToLocalSchedule(schedule: String, zoneId: String, nextRunAt: Long?): String? {
        val trimmed = schedule.trim()
        val parts = trimmed.split(Regex("\\s+"))
        if (parts.firstOrNull() in setOf("once", "daily", "weekly", "interval")) return trimmed
        if (trimmed.equals("@once", ignoreCase = true)) {
            val epoch = nextRunAt ?: java.time.Instant.now().epochSecond
            val zone = runCatching { java.time.ZoneId.of(zoneId) }.getOrElse { java.time.ZoneOffset.UTC }
            val dt = java.time.Instant.ofEpochSecond(epoch).atZone(zone).toLocalDateTime().withSecond(0).withNano(0)
            return "once $dt"
        }
        val every = Regex("^@every\\s+(\\d+)\\s*([smhd])$", RegexOption.IGNORE_CASE).matchEntire(trimmed)
        if (every != null) {
            val amount = every.groupValues[1].toLongOrNull() ?: return null
            val minutes = when (every.groupValues[2].lowercase()) {
                "s" -> ((amount + 59) / 60).coerceAtLeast(1)
                "m" -> amount
                "h" -> amount * 60
                "d" -> amount * 1440
                else -> return null
            }
            return if (minutes in 1..525600) "interval $minutes" else null
        }
        if (parts.size == 5) {
            val minute = parts[0].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
            val hour = parts[1].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
            if (parts[2] == "*" && parts[3] == "*") {
                val time = "%02d:%02d".format(hour, minute)
                if (parts[4] == "*") return "daily $time"
                val dowNum = parts[4].toIntOrNull() ?: return null
                val dow = when (dowNum) {
                    0, 7 -> java.time.DayOfWeek.SUNDAY
                    in 1..6 -> java.time.DayOfWeek.of(dowNum)
                    else -> return null
                }
                return "weekly ${dow.name} $time"
            }
        }
        return null
    }

    private suspend fun parseObject(change: AccountSyncRemote, accountKey: String): JsonObject? = try {
        requireNotNull(change.valueJson) { "missing value" }
        json.parseToJsonElement(change.valueJson).jsonObject
    } catch (_: Exception) {
        issue(change, accountKey, "sync_value_is_not_an_object")
        null
    }

    private suspend fun issue(
        change: AccountSyncRemote,
        accountKey: String,
        reason: String,
        valueJson: String? = change.valueJson
    ) {
        // Ignore is a durable user choice. Replaying the same remote sequence must not
        // silently reopen an item the user explicitly dismissed.
        if (syncDao.materializationIssue(accountKey, change.resourceType, change.resourceId, change.seq)?.resolved == true) return
        syncDao.saveMaterializationIssue(
            AccountSyncMaterializationIssue(
                accountKey = accountKey,
                resourceType = change.resourceType,
                resourceId = change.resourceId,
                remoteSeq = change.seq,
                reason = reason,
                valueJson = valueJson
            )
        )
    }

    private fun String.toEpochSecondOrNull(): Long? = runCatching { Instant.parse(this).epochSecond }.getOrNull()

    private fun String.toEpochSecondOrNow(): Long = toEpochSecondOrNull() ?: System.currentTimeMillis() / 1000
}
