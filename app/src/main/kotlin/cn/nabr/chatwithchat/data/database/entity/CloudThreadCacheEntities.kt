package cn.nabr.chatwithchat.data.database.entity

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "cloud_thread_cache",
    primaryKeys = ["accountKeyHash", "threadId"],
    indices = [Index(value = ["accountKeyHash", "sortOrder"])]
)
data class CloudThreadCacheEntity(
    val accountKeyHash: String,
    val threadId: String,
    val title: String,
    val revision: Int,
    val archived: Boolean,
    val memoryEnabled: Boolean?,
    val sortOrder: Int,
    val updatedAtMs: Long
)

@Entity(
    tableName = "cloud_thread_snapshot_cache",
    primaryKeys = ["accountKeyHash", "threadId"],
    indices = [Index(value = ["accountKeyHash", "lastOpenedAtMs"])]
)
data class CloudThreadSnapshotCacheEntity(
    val accountKeyHash: String,
    val threadId: String,
    val revision: Int,
    val encryptedPayload: ByteArray,
    val payloadBytes: Int,
    val lastOpenedAtMs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CloudThreadSnapshotCacheEntity) return false
        return accountKeyHash == other.accountKeyHash &&
            threadId == other.threadId &&
            revision == other.revision &&
            encryptedPayload.contentEquals(other.encryptedPayload) &&
            payloadBytes == other.payloadBytes &&
            lastOpenedAtMs == other.lastOpenedAtMs
    }

    override fun hashCode(): Int {
        var result = accountKeyHash.hashCode()
        result = 31 * result + threadId.hashCode()
        result = 31 * result + revision
        result = 31 * result + encryptedPayload.contentHashCode()
        result = 31 * result + payloadBytes
        result = 31 * result + lastOpenedAtMs.hashCode()
        return result
    }
}
