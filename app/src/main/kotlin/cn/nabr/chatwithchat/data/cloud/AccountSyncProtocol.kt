package cn.nabr.chatwithchat.data.cloud

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
internal data class AccountSyncOperation(val opId: String, val resourceType: String, val resourceId: String, val operation: String, val baseRevision: Int?, val value: JsonElement? = null)

@Serializable
internal data class AccountSyncChange(val seq: String, val opId: String, val resourceType: String, val resourceId: String, val operation: String, val revision: Int, val value: JsonElement? = null, val modifiedAt: String)

@Serializable
internal data class AccountSyncConflict(val opId: String, val resourceType: String, val resourceId: String, val reason: String, val current: AccountSyncChange? = null)

@Serializable
internal data class AccountSyncPushRequest(val operations: List<AccountSyncOperation>)

@Serializable
internal data class AccountSyncPushReply(val accepted: List<AccountSyncChange>, val conflicts: List<AccountSyncConflict>, val cursor: String)

@Serializable
internal data class AccountSyncSnapshot(
    val threads: List<AccountSyncChange> = emptyList(),
    val messageVersions: List<AccountSyncChange> = emptyList(),
    val attachments: List<AccountSyncChange> = emptyList(),
    val tools: List<AccountSyncChange> = emptyList(),
    val scheduledTasks: List<AccountSyncChange> = emptyList()
) { fun all() = threads + messageVersions + attachments + tools + scheduledTasks }

@Serializable
internal data class AccountSyncPullReply(val changes: List<AccountSyncChange> = emptyList(), val cursor: String, val hasMore: Boolean = false, val resetRequired: Boolean = false, val snapshot: AccountSyncSnapshot? = null)
