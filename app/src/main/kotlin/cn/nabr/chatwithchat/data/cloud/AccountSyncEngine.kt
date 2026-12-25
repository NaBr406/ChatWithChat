package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.dao.AccountSyncDao
import cn.nabr.chatwithchat.data.database.entity.AccountSyncOutbox
import cn.nabr.chatwithchat.data.database.entity.AccountSyncRemote
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

internal interface AccountSyncTransport {
    suspend fun syncPull(after: String): AccountSyncPullReply
    suspend fun syncPush(operations: List<AccountSyncOperation>): AccountSyncPushReply
}

internal enum class AccountSyncConflictResolution {
    KEEP_LOCAL,
    ACCEPT_REMOTE
}

internal class AccountSyncEngine(
    private val dao: AccountSyncDao,
    private val materializer: AccountSyncMaterializer? = null,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    suspend fun enqueue(
        accountKey: String,
        resourceType: String,
        resourceId: String,
        operation: String,
        baseRevision: Int?,
        value: JsonElement?
    ) {
        require(resourceType in RESOURCE_TYPES)
        require(operation in setOf("upsert", "delete"))
        require((operation == "upsert") == (value != null))
        dao.enqueue(
            AccountSyncOutbox(
                UUID.randomUUID().toString(), accountKey, resourceType, resourceId, operation, baseRevision,
                value?.let { json.encodeToString(JsonElement.serializer(), it) }
            )
        )
    }

    /** Resolves one durable conflict without requiring a UI to understand the wire format. */
    suspend fun resolveConflict(
        accountKey: String,
        opId: String,
        resolution: AccountSyncConflictResolution
    ): Boolean {
        val row = dao.outbox(accountKey, opId) ?: return false
        val conflict = row.conflictJson?.let {
            json.decodeFromString(AccountSyncConflict.serializer(), it)
        } ?: return false
        return when (resolution) {
            AccountSyncConflictResolution.ACCEPT_REMOTE -> {
                val current = conflict.current
                if (current == null) {
                    // current=null means the server no longer has this resource. Do not use a
                    // cached remote row as a substitute: it may be the stale local version that
                    // caused the conflict in the first place.
                    dao.deleteRemoteById(accountKey, conflict.resourceType, conflict.resourceId)
                    materializer?.remove(accountKey, conflict.resourceType, conflict.resourceId)
                    dao.deleteBindingForResource(accountKey, conflict.resourceType, conflict.resourceId)
                    dao.deleteResourceBinding(accountKey, conflict.resourceType, conflict.resourceId)
                    dao.deleteMaterializationIssuesForResource(accountKey, conflict.resourceType, conflict.resourceId)
                } else {
                    val remote = current.remote(accountKey)
                    dao.saveRemote(remote)
                    materializer?.apply(accountKey, listOf(remote))
                }
                dao.deleteOutboxForResource(accountKey, conflict.resourceType, conflict.resourceId)
                true
            }
            AccountSyncConflictResolution.KEEP_LOCAL -> {
                val replacement = row.copy(
                    opId = UUID.randomUUID().toString(),
                    baseRevision = conflict.current?.revision,
                    conflictJson = null,
                    attempts = 0,
                    lastError = null,
                    createdAt = System.currentTimeMillis()
                )
                dao.replaceConflictWithPending(opId, replacement)
                true
            }
        }
    }

    suspend fun synchronize(accountKey: String, client: AccountSyncTransport) {
        require(accountKey.isNotBlank())
        materializer?.cleanupShadowMaterializations(accountKey)
        val pending = dao.pending(accountKey)
        if (pending.isNotEmpty()) {
            try {
                val reply = client.syncPush(pending.map { row ->
                    AccountSyncOperation(
                        row.opId,
                        row.resourceType,
                        row.resourceId,
                        row.operation,
                        row.baseRevision,
                        row.valueJson?.let(json::parseToJsonElement)
                    )
                })
                val accepted = reply.accepted.map { it.opId }.toSet()
                if (accepted.isNotEmpty()) {
                    dao.deleteAccepted(accepted.toList())
                }
                reply.accepted.forEach { change ->
                    if (change.operation == "delete") {
                        dao.deleteRemoteById(accountKey, change.resourceType, change.resourceId)
                    } else {
                        dao.saveRemote(change.remote(accountKey))
                        if (change.resourceType == "scheduled_task") {
                            materializer?.cancelCloudDelegatedLocalTask(change.resourceId)
                        }
                    }
                }
                reply.conflicts.forEach { conflict ->
                    dao.deleteOtherConflictsForResource(
                        accountKey,
                        conflict.resourceType,
                        conflict.resourceId,
                        conflict.opId
                    )
                    dao.markConflict(
                        conflict.opId,
                        json.encodeToString(AccountSyncConflict.serializer(), conflict),
                        conflict.reason
                    )
                    conflict.current?.let {
                        val remote = it.remote(accountKey)
                        dao.saveRemote(remote)
                        materializer?.apply(accountKey, listOf(remote))
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                dao.markRetry(pending.map { it.opId }, failure.javaClass.simpleName)
                throw failure
            }
        }

        var cursor = dao.state(accountKey)?.cursor ?: "0"
        repeat(MAX_PULL_PAGES_PER_SYNC) {
            val reply = client.syncPull(cursor)
            require(reply.cursor.matches(Regex("0|[1-9][0-9]*"))) { "Invalid sync cursor" }
            if (reply.resetRequired) {
                val snapshot = requireNotNull(reply.snapshot) { "Missing sync snapshot" }
                val remote = snapshot.all().map { it.remote(accountKey) }
                dao.replaceSnapshot(accountKey, remote, reply.cursor)
                materializer?.apply(accountKey, remote)
                return
            }
            require(reply.changes.all { it.seq.toLongOrNull() != null && it.resourceType in RESOURCE_TYPES }) {
                "Invalid sync change"
            }
            val remote = reply.changes.map { it.remote(accountKey) }
            dao.applyPull(accountKey, remote, reply.cursor)
            materializer?.apply(accountKey, remote)
            remote.filter { it.operation == "delete" }.forEach { change ->
                dao.deleteRemoteById(accountKey, change.resourceType, change.resourceId)
                dao.deleteBindingForResource(accountKey, change.resourceType, change.resourceId)
                dao.deleteResourceBinding(accountKey, change.resourceType, change.resourceId)
                dao.deleteOutboxForResource(accountKey, change.resourceType, change.resourceId)
                dao.deleteMaterializationIssuesForResource(accountKey, change.resourceType, change.resourceId)
            }
            cursor = reply.cursor
            if (!reply.hasMore) return
        }
        error("Sync pull page limit exceeded; cursor retained for recovery")
    }

    private fun AccountSyncChange.remote(accountKey: String) = AccountSyncRemote(
        accountKey,
        resourceType,
        resourceId,
        seq,
        revision,
        operation,
        value?.let { json.encodeToString(JsonElement.serializer(), it) },
        modifiedAt
    )

    companion object {
        private const val MAX_PULL_PAGES_PER_SYNC = 100
        private val RESOURCE_TYPES = setOf("thread", "message_version", "attachment", "tool", "scheduled_task")
    }
}
