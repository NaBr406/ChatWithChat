package cn.nabr.chatwithchat.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import cn.nabr.chatwithchat.data.database.entity.AccountSyncBinding
import cn.nabr.chatwithchat.data.database.entity.AccountSyncMaterializationIssue
import cn.nabr.chatwithchat.data.database.entity.AccountSyncOutbox
import cn.nabr.chatwithchat.data.database.entity.AccountSyncRemote
import cn.nabr.chatwithchat.data.database.entity.AccountSyncResourceBinding
import cn.nabr.chatwithchat.data.database.entity.AccountSyncState

@Dao
abstract class AccountSyncDao {
    @Query("SELECT * FROM account_sync_binding WHERE accountKey = :accountKey AND localChatId = :localChatId")
    abstract suspend fun binding(accountKey: String, localChatId: Int): AccountSyncBinding?

    @Query("SELECT * FROM account_sync_binding WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId")
    abstract suspend fun bindingForResource(accountKey: String, resourceType: String, resourceId: String): AccountSyncBinding?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveBinding(binding: AccountSyncBinding)

    @Query("SELECT * FROM account_sync_binding WHERE accountKey = :accountKey")
    abstract suspend fun bindings(accountKey: String): List<AccountSyncBinding>

    @Query("DELETE FROM account_sync_binding WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId")
    abstract suspend fun deleteBindingForResource(accountKey: String, resourceType: String, resourceId: String)

    @Query("DELETE FROM account_sync_binding WHERE accountKey = :accountKey AND localChatId = :localChatId")
    abstract suspend fun deleteBindingForChat(accountKey: String, localChatId: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveResourceBinding(binding: AccountSyncResourceBinding)

    @Query("SELECT * FROM account_sync_resource_binding WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId LIMIT 1")
    abstract suspend fun resourceBinding(accountKey: String, resourceType: String, resourceId: String): AccountSyncResourceBinding?

    @Query("SELECT * FROM account_sync_resource_binding WHERE accountKey = :accountKey AND resourceType = :resourceType AND localMessageId = :localMessageId LIMIT 1")
    abstract suspend fun resourceBindingByLocalMessage(accountKey: String, resourceType: String, localMessageId: Int): AccountSyncResourceBinding?

    @Query("SELECT * FROM account_sync_resource_binding WHERE accountKey = :accountKey AND localChatId = :localChatId")
    abstract suspend fun resourceBindingsForChat(accountKey: String, localChatId: Int): List<AccountSyncResourceBinding>

    @Query("DELETE FROM account_sync_resource_binding WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId")
    abstract suspend fun deleteResourceBinding(accountKey: String, resourceType: String, resourceId: String)

    @Query("DELETE FROM account_sync_resource_binding WHERE accountKey = :accountKey AND localChatId = :localChatId")
    abstract suspend fun deleteResourceBindingsForChat(accountKey: String, localChatId: Int)

    @Query("SELECT * FROM account_sync_state WHERE accountKey = :accountKey")
    abstract suspend fun state(accountKey: String): AccountSyncState?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putState(state: AccountSyncState)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun enqueue(operation: AccountSyncOutbox)

    @Query("SELECT * FROM account_sync_outbox WHERE accountKey = :accountKey AND conflictJson IS NULL ORDER BY createdAt, opId LIMIT :limit")
    abstract suspend fun pending(accountKey: String, limit: Int = 100): List<AccountSyncOutbox>

    @Query("SELECT * FROM account_sync_outbox WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId ORDER BY createdAt, opId")
    abstract suspend fun outboxForResource(accountKey: String, resourceType: String, resourceId: String): List<AccountSyncOutbox>

    @Query("DELETE FROM account_sync_outbox WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId AND conflictJson IS NULL")
    abstract suspend fun deletePendingForResource(accountKey: String, resourceType: String, resourceId: String)

    @Query("DELETE FROM account_sync_outbox WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId")
    abstract suspend fun deleteOutboxForResource(accountKey: String, resourceType: String, resourceId: String)

    @Query("DELETE FROM account_sync_outbox WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId AND conflictJson IS NOT NULL AND opId <> :keepOpId")
    abstract suspend fun deleteOtherConflictsForResource(accountKey: String, resourceType: String, resourceId: String, keepOpId: String)

    @Query("DELETE FROM account_sync_outbox WHERE opId IN (:opIds)")
    abstract suspend fun deleteAccepted(opIds: List<String>)

    @Query("UPDATE account_sync_outbox SET attempts = attempts + 1, lastError = :error WHERE opId IN (:opIds)")
    abstract suspend fun markRetry(opIds: List<String>, error: String)

    @Query("UPDATE account_sync_outbox SET conflictJson = :conflict, lastError = :reason WHERE opId = :opId")
    abstract suspend fun markConflict(opId: String, conflict: String, reason: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveRemote(change: AccountSyncRemote)

    @Query("SELECT * FROM account_sync_remote WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId LIMIT 1")
    abstract suspend fun remoteById(accountKey: String, resourceType: String, resourceId: String): AccountSyncRemote?

    @Query("DELETE FROM account_sync_remote WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId")
    abstract suspend fun deleteRemoteById(accountKey: String, resourceType: String, resourceId: String)

    @Query("SELECT * FROM account_sync_remote WHERE accountKey = :accountKey AND resourceType = :resourceType ORDER BY modifiedAt DESC")
    abstract suspend fun remote(accountKey: String, resourceType: String): List<AccountSyncRemote>

    @Query("DELETE FROM account_sync_remote WHERE accountKey = :accountKey")
    abstract suspend fun clearRemote(accountKey: String)

    @Query("SELECT * FROM account_sync_outbox WHERE accountKey = :accountKey AND conflictJson IS NOT NULL ORDER BY createdAt, opId")
    abstract suspend fun conflicts(accountKey: String): List<AccountSyncOutbox>

    @Query("SELECT * FROM account_sync_outbox WHERE accountKey = :accountKey AND opId = :opId LIMIT 1")
    abstract suspend fun outbox(accountKey: String, opId: String): AccountSyncOutbox?

    @Query("DELETE FROM account_sync_outbox WHERE opId = :opId")
    abstract suspend fun deleteOutbox(opId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveMaterializationIssue(issue: AccountSyncMaterializationIssue)

    @Query("SELECT * FROM account_sync_materialization_issue WHERE accountKey = :accountKey AND resolved = 0 ORDER BY createdAt, remoteSeq")
    abstract suspend fun materializationIssues(accountKey: String): List<AccountSyncMaterializationIssue>

    @Query("SELECT * FROM account_sync_materialization_issue WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId AND remoteSeq = :remoteSeq LIMIT 1")
    abstract suspend fun materializationIssue(accountKey: String, resourceType: String, resourceId: String, remoteSeq: String): AccountSyncMaterializationIssue?

    @Query("UPDATE account_sync_materialization_issue SET resolved = 1 WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId AND remoteSeq = :remoteSeq")
    abstract suspend fun resolveMaterializationIssue(accountKey: String, resourceType: String, resourceId: String, remoteSeq: String)

    @Query("DELETE FROM account_sync_materialization_issue WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId AND remoteSeq = :remoteSeq")
    abstract suspend fun deleteMaterializationIssue(accountKey: String, resourceType: String, resourceId: String, remoteSeq: String)

    @Query("DELETE FROM account_sync_materialization_issue WHERE accountKey = :accountKey AND resourceType = :resourceType AND resourceId = :resourceId")
    abstract suspend fun deleteMaterializationIssuesForResource(accountKey: String, resourceType: String, resourceId: String)

    @Query("DELETE FROM account_sync_materialization_issue WHERE accountKey = :accountKey AND reason IN (:reasons)")
    abstract suspend fun deleteMaterializationIssuesByReasons(accountKey: String, reasons: List<String>)

    @Transaction
    open suspend fun replaceConflictWithPending(oldOpId: String, replacement: AccountSyncOutbox) {
        deleteOutbox(oldOpId)
        enqueue(replacement)
    }

    @Transaction
    open suspend fun replaceSnapshot(accountKey: String, changes: List<AccountSyncRemote>, cursor: String) {
        clearRemote(accountKey)
        changes.forEach { saveRemote(it) }
        putState(AccountSyncState(accountKey = accountKey, cursor = cursor))
    }
    @Transaction
    open suspend fun applyPull(accountKey: String, changes: List<AccountSyncRemote>, cursor: String) {
        changes.forEach { saveRemote(it) }
        putState(AccountSyncState(accountKey = accountKey, cursor = cursor))
    }
}






