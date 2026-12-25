package cn.nabr.chatwithchat.data.schedule

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatScheduledTaskRunDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(run: ChatScheduledTaskRun)

    @Query("SELECT * FROM chat_scheduled_task_runs WHERE taskId = :taskId ORDER BY startedAt DESC LIMIT :limit")
    fun observe(taskId: String, limit: Int = 50): Flow<List<ChatScheduledTaskRun>>

    @Query(
        "SELECT r.* FROM chat_scheduled_task_runs r " +
            "INNER JOIN chat_scheduled_tasks t ON t.taskId = r.taskId " +
            "WHERE t.chatId = :chatId AND r.finishedAt IS NOT NULL " +
            "ORDER BY r.startedAt DESC LIMIT :limit"
    )
    suspend fun recentRunsForChat(chatId: Int, limit: Int = 64): List<ChatScheduledTaskRun>

    @Query("UPDATE chat_scheduled_task_runs SET finishedAt = :finishedAt, status = :status, error = :error, resultText = :resultText WHERE runId = :runId")
    suspend fun updateOutcome(
        runId: String,
        finishedAt: Long,
        status: String,
        error: String?,
        resultText: String?
    ): Int
}
