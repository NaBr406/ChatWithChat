package cn.nabr.chatwithchat.data.repository

import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.memory.MemoryCompletedTurnInput
import cn.nabr.chatwithchat.data.memory.MemoryTurnRecordingResult
import cn.nabr.chatwithchat.data.memory.PreparedMemoryContext
import kotlinx.coroutines.flow.flowOf

/** Production compatibility adapter: old files, rows, preferences and indices are untouched. */
internal object RetiredLocalMemoryRepository : MemoryRepository {
    override suspend fun onMemoryEnabledChanged(enabled: Boolean) = Unit
    override suspend fun recordUserActivity(chatId: Int, activityAt: Long) = Unit
    override suspend fun recordCompletedTurn(input: MemoryCompletedTurnInput) =
        MemoryTurnRecordingResult.skipped("local_ai_memory_retired")
    override suspend fun prepareMemoryContext(
        chatRoom: ChatRoomV2,
        userMessages: List<MessageV2>,
        assistantMessages: List<List<MessageV2>>,
        memoryPlatform: PlatformV2?
    ) = PreparedMemoryContext()
    override suspend fun getLongTermMarkdown() = ""
    override fun observeLongTermMarkdown() = flowOf("")
}
