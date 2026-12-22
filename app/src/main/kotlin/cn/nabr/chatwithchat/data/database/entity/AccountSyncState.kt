package cn.nabr.chatwithchat.data.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "account_sync_state")
data class AccountSyncState(
    @PrimaryKey val accountKey: String,
    val cursor: String = "0",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "account_sync_outbox", indices = [Index(value = ["accountKey", "createdAt"])])
data class AccountSyncOutbox(
    @PrimaryKey val opId: String,
    val accountKey: String,
    val resourceType: String,
    val resourceId: String,
    val operation: String,
    val baseRevision: Int?,
    val valueJson: String?,
    val createdAt: Long = System.currentTimeMillis(),
    val attempts: Int = 0,
    val lastError: String? = null,
    val conflictJson: String? = null
)

@Entity(tableName = "account_sync_remote", primaryKeys = ["accountKey", "resourceType", "resourceId"])
data class AccountSyncRemote(
    val accountKey: String,
    val resourceType: String,
    val resourceId: String,
    val seq: String,
    val revision: Int,
    val operation: String,
    val valueJson: String?,
    val modifiedAt: String
)
