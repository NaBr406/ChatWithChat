package cn.nabr.chatwithchat.data.database.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * A durable record for a sync resource that was received but could not be mapped to
 * an Android business entity without losing information or credentials.
 *
 * This is deliberately separate from the outbox conflict column: a remote resource
 * can be valid on the server and still need an explicit local decision.
 */
@Entity(
    tableName = "account_sync_materialization_issue",
    primaryKeys = ["accountKey", "resourceType", "resourceId", "remoteSeq"],
    indices = [Index(value = ["accountKey", "resolved", "createdAt"])]
)
data class AccountSyncMaterializationIssue(
    val accountKey: String,
    val resourceType: String,
    val resourceId: String,
    val remoteSeq: String,
    val reason: String,
    val valueJson: String?,
    val createdAt: Long = System.currentTimeMillis(),
    val resolved: Boolean = false
)

