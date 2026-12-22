package cn.nabr.chatwithchat.data.repository

import cn.nabr.chatwithchat.data.database.InMemoryMemoryTurnBatchDao
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.memory.MemoryCompletedTurnInput
import cn.nabr.chatwithchat.data.memory.MemoryFilePaths
import cn.nabr.chatwithchat.data.memory.MemoryFileStore
import cn.nabr.chatwithchat.data.memory.MemoryPromptBuilder
import cn.nabr.chatwithchat.data.memory.MemoryTurnBatchCoordinator
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RetiredLocalMemoryRepositoryTest {
    @Test
    fun `completed turn is persisted and local context is prepared`() = runBlocking {
        val paths = MemoryFilePaths(Files.createTempDirectory("retired-local-memory").toFile())
        paths.longTermMemoryFile.writeText("# ChatWithChat Memory\n\n- The user prefers local execution.\n")
        paths.memorySummaryFile.writeText("- The user prefers local execution.\n")
        val turnBatchDao = InMemoryMemoryTurnBatchDao()
        val repository = RetiredLocalMemoryRepository(
            memoryPromptBuilder = MemoryPromptBuilder(),
            memoryFileStore = MemoryFileStore(paths),
            memoryTurnBatchCoordinator = MemoryTurnBatchCoordinator(turnBatchDao)
        )

        repository.recordUserActivity(chatId = 1, activityAt = 100L)
        assertEquals(100L, turnBatchDao.getCheckpoint(1)?.lastUserActivityAt)

        val result = repository.recordCompletedTurn(
            MemoryCompletedTurnInput(
                chatRoom = ChatRoomV2(id = 1, title = "Chat", enabledPlatform = listOf("platform")),
                userMessage = MessageV2(
                    id = 10,
                    chatId = 1,
                    content = "Remember this local turn.",
                    platformType = null,
                    createdAt = 100L
                ),
                assistantMessages = listOf(
                    MessageV2(
                        id = 11,
                        chatId = 1,
                        content = "Stored in the local batch.",
                        platformType = "platform"
                    )
                ),
                preferredPlatformUid = "platform",
                stablePlatformOrder = listOf("platform"),
                completedAt = 101L
            )
        )

        assertTrue(result.recorded)
        assertEquals(1, turnBatchDao.getPendingTurnsForChat(1).size)

        val context = repository.prepareMemoryContext(
            chatRoom = ChatRoomV2(id = 1, title = "Chat", enabledPlatform = listOf("platform")),
            userMessages = listOf(MessageV2(id = 12, chatId = 1, content = "What do you know?", platformType = null)),
            assistantMessages = listOf(emptyList())
        )

        assertTrue(context.prompt.orEmpty().contains("The user prefers local execution."))
        assertEquals(paths.longTermMemoryFile.readText(), repository.getLongTermMarkdown())
        assertEquals(paths.longTermMemoryFile.readText(), repository.observeLongTermMarkdown().first())
    }
}
