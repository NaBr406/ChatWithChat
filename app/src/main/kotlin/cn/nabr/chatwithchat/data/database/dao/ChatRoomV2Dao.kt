package cn.nabr.chatwithchat.data.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2

@Dao
interface ChatRoomV2Dao {

    @Query("SELECT COALESCE(MAX(message_id), 0) FROM messages_v2")
    suspend fun lastLocalMessageId(): Int

    @Query("SELECT * FROM chats_v2 WHERE (:query = '' OR instr(lower(title), lower(:query)) > 0) AND (:start IS NULL OR updated_at >= :start) AND (:end IS NULL OR updated_at < :end) ORDER BY updated_at DESC, chat_id DESC LIMIT :limit OFFSET :offset")
    suspend fun searchHistory(query: String, start: Long?, end: Long?, limit: Int, offset: Int): List<ChatRoomV2>

    @Query("SELECT * FROM chats_v2 WHERE chat_id = :id LIMIT 1")
    suspend fun getChatRoom(id: Int): ChatRoomV2?

    @Query("SELECT * FROM chats_v2 WHERE chat_id IN (:ids)")
    suspend fun getHistoryByIds(ids: List<Int>): List<ChatRoomV2>

    @Query("SELECT * FROM chats_v2 ORDER BY updated_at DESC")
    suspend fun getChatRooms(): List<ChatRoomV2>

    @Query("SELECT * FROM chats_v2 WHERE title LIKE '%' || :query || '%' ORDER BY updated_at DESC")
    suspend fun searchChatRoomsByTitle(query: String): List<ChatRoomV2>

    @Insert
    suspend fun addChatRoom(chatRoom: ChatRoomV2): Long

    @Update
    suspend fun editChatRoom(chatRoom: ChatRoomV2)

    /**
     * Renames without touching any other column.
     *
     * A rename must not reorder the chat list, and writing the whole row back through
     * [editChatRoom] would also push the caller's in-memory `updated_at` — which is typically the
     * value read when the screen opened — over the newer one already stored.
     */
    @Query("UPDATE chats_v2 SET title = :title WHERE chat_id = :chatId")
    suspend fun updateChatRoomTitle(chatId: Int, title: String)

    @Transaction
    suspend fun deleteChatRooms(vararg chatRooms: ChatRoomV2) {
        if (chatRooms.isEmpty()) return
        // The foreign key detaches tasks on deletion. Keep the instructions in the global task list.
        chatRooms.forEach { pauseTasksForDeletedChat(it.id) }
        deleteRoomRows(*chatRooms)
    }

    @Query("UPDATE chat_scheduled_tasks SET enabled = 0, nextRunAt = NULL, lastStatus = NULL WHERE chatId = :id")
    suspend fun pauseTasksForDeletedChat(id: Int)

    @Delete
    suspend fun deleteRoomRows(vararg chatRooms: ChatRoomV2)
}
