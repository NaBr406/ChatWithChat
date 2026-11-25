package cn.nabr.chatwithchat.data.schedule

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatScheduledTaskDao {
    @Query("SELECT * FROM chat_scheduled_tasks WHERE chatId = :chatId ORDER BY rowid")
    suspend fun list(chatId: Int): List<ChatScheduledTask>

    @Query("SELECT * FROM chat_scheduled_tasks WHERE :chatId IS NULL OR chatId = :chatId ORDER BY chatId DESC, rowid")
    fun observe(chatId: Int?): Flow<List<ChatScheduledTask>>

    @Query("SELECT * FROM chat_scheduled_tasks WHERE chatId IS NOT NULL AND enabled = 1 AND nextRunAt IS NOT NULL")
    suspend fun pending(): List<ChatScheduledTask>

    @Query("SELECT * FROM chat_scheduled_tasks WHERE taskId = :id")
    suspend fun get(id: String): ChatScheduledTask?

    @Insert
    suspend fun insert(task: ChatScheduledTask)

    @Update
    suspend fun update(task: ChatScheduledTask)

    @Query("DELETE FROM chat_scheduled_tasks WHERE chatId IS :chatId AND taskId = :id")
    suspend fun delete(chatId: Int?, id: String)

    @Query("UPDATE chats_v2 SET updated_at = :now WHERE chat_id = :chatId")
    suspend fun touchChat(chatId: Int, now: Long)
}
