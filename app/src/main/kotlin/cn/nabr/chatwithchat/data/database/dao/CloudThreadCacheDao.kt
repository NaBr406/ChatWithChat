package cn.nabr.chatwithchat.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import cn.nabr.chatwithchat.data.database.entity.CloudThreadCacheEntity
import cn.nabr.chatwithchat.data.database.entity.CloudThreadSnapshotCacheEntity

data class CloudThreadSnapshotCacheMeta(
    val threadId: String,
    val payloadBytes: Int,
    val lastOpenedAtMs: Long
)

@Dao
abstract class CloudThreadCacheDao {
    @Query("SELECT * FROM cloud_thread_cache WHERE accountKeyHash = :accountKeyHash ORDER BY sortOrder ASC")
    abstract suspend fun listThreads(accountKeyHash: String): List<CloudThreadCacheEntity>

    @Query("DELETE FROM cloud_thread_cache WHERE accountKeyHash = :accountKeyHash")
    abstract suspend fun clearThreadsForAccount(accountKeyHash: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertThreads(threads: List<CloudThreadCacheEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertThread(thread: CloudThreadCacheEntity)

    @Query("DELETE FROM cloud_thread_cache WHERE accountKeyHash = :accountKeyHash AND threadId = :threadId")
    abstract suspend fun deleteThreadRow(accountKeyHash: String, threadId: String)

    @Transaction
    open suspend fun replaceThreads(accountKeyHash: String, threads: List<CloudThreadCacheEntity>) {
        clearThreadsForAccount(accountKeyHash)
        if (threads.isNotEmpty()) insertThreads(threads)
    }

    @Query("SELECT * FROM cloud_thread_snapshot_cache WHERE accountKeyHash = :accountKeyHash AND threadId = :threadId LIMIT 1")
    abstract suspend fun readSnapshot(accountKeyHash: String, threadId: String): CloudThreadSnapshotCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertSnapshot(snapshot: CloudThreadSnapshotCacheEntity)

    @Query("DELETE FROM cloud_thread_snapshot_cache WHERE accountKeyHash = :accountKeyHash AND threadId = :threadId")
    abstract suspend fun deleteSnapshotRow(accountKeyHash: String, threadId: String)

    @Query("SELECT threadId, payloadBytes, lastOpenedAtMs FROM cloud_thread_snapshot_cache WHERE accountKeyHash = :accountKeyHash ORDER BY lastOpenedAtMs DESC")
    abstract suspend fun listSnapshotMeta(accountKeyHash: String): List<CloudThreadSnapshotCacheMeta>

    @Query("DELETE FROM cloud_thread_snapshot_cache WHERE accountKeyHash = :accountKeyHash AND threadId IN (:threadIds)")
    abstract suspend fun deleteSnapshotsByIds(accountKeyHash: String, threadIds: List<String>)

    @Query("DELETE FROM cloud_thread_snapshot_cache WHERE accountKeyHash = :accountKeyHash")
    abstract suspend fun clearSnapshotsForAccount(accountKeyHash: String)

    @Query("DELETE FROM cloud_thread_cache")
    abstract suspend fun clearAllThreads()

    @Query("DELETE FROM cloud_thread_snapshot_cache")
    abstract suspend fun clearAllSnapshots()

    @Transaction
    open suspend fun deleteThreadAndSnapshot(accountKeyHash: String, threadId: String) {
        deleteThreadRow(accountKeyHash, threadId)
        deleteSnapshotRow(accountKeyHash, threadId)
    }

    @Transaction
    open suspend fun clearAll() {
        clearAllThreads()
        clearAllSnapshots()
    }
}
