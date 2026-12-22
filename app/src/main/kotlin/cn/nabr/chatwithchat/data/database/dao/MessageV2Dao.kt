package cn.nabr.chatwithchat.data.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import cn.nabr.chatwithchat.data.database.entity.MessageV2

@Dao
interface MessageV2Dao {

    @Query("SELECT * FROM messages_v2 WHERE chat_id = :chatId ORDER BY created_at ASC, message_id ASC LIMIT 21 OFFSET :offset")
    suspend fun getHistoryMessages(chatId: Int, offset: Int): List<MessageV2>

    @Query("SELECT * FROM messages_v2 WHERE chat_id=:chatInt")
    suspend fun loadMessages(chatInt: Int): List<MessageV2>

    @Query("SELECT * FROM messages_v2 WHERE message_id = :messageId LIMIT 1")
    suspend fun getMessage(messageId: Int): MessageV2?

    @Query(
        "SELECT chat_id FROM messages_v2 " +
            "WHERE linked_message_id=:initialRequestId AND platform_type IS NULL " +
            "ORDER BY message_id DESC LIMIT 1"
    )
    suspend fun findChatIdByInitialRequestId(initialRequestId: Int): Int?

    @Query(
        "SELECT DISTINCT chat_id FROM messages_v2 " +
            "WHERE content LIKE '%' || :query || '%' OR " +
            "revisions LIKE '%' || :query || '%'"
    )
    suspend fun searchMessagesByContent(query: String): List<Int>

    @Query(
        "SELECT COUNT(*) FROM messages_v2 " +
            "WHERE sticker_refs LIKE '%' || :assetKey || '%' OR " +
            "revisions LIKE '%' || :assetKey || '%'"
    )
    suspend fun countStickerAssetReferences(assetKey: String): Int

    @Insert
    suspend fun addMessages(vararg messages: MessageV2)

    @Insert
    suspend fun addMessage(message: MessageV2): Long

    @Update
    suspend fun editMessages(vararg message: MessageV2)

    @Delete
    suspend fun deleteMessages(vararg message: MessageV2)
}
