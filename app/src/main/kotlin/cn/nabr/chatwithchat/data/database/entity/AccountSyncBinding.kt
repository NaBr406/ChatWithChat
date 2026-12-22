package cn.nabr.chatwithchat.data.database.entity

import androidx.room.Entity

@Entity(tableName = "account_sync_binding", primaryKeys = ["accountKey", "localChatId"])
data class AccountSyncBinding(
    val accountKey: String,
    val localChatId: Int,
    val resourceType: String,
    val resourceId: String
)
