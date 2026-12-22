package cn.nabr.chatwithchat.data.database.entity

import androidx.room.Entity
import androidx.room.Index

/** Maps a server resource id to the local row created for it. */
@Entity(
    tableName = "account_sync_resource_binding",
    primaryKeys = ["accountKey", "resourceType", "resourceId"],
    indices = [Index(value = ["accountKey", "resourceType", "localChatId", "localMessageId"])]
)
data class AccountSyncResourceBinding(
    val accountKey: String,
    val resourceType: String,
    val resourceId: String,
    val localChatId: Int? = null,
    val localMessageId: Int? = null,
    val updatedAt: Long = System.currentTimeMillis()
)
