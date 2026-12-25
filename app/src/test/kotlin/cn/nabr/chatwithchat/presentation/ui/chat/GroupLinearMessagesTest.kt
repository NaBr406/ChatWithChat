package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.database.entity.MessageV2
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupLinearMessagesTest {

    @Test
    fun assistantEarlierThanLinkedUser_pairsWithoutThrowing() {
        val assistant = MessageV2(
            id = 2,
            chatId = 10,
            content = "Cloud answer",
            linkedMessageId = 1,
            platformType = "cloud",
            createdAt = 1_700_000_000L
        )
        val user = MessageV2(
            id = 1,
            chatId = 10,
            content = "Cloud question",
            linkedMessageId = 0,
            platformType = null,
            createdAt = 1_700_000_500L
        )

        val grouped = groupLinearMessages(chatId = 10, sortedMessages = listOf(assistant, user))

        assertEquals(1, grouped.userMessages.size)
        assertEquals("Cloud question", grouped.userMessages[0].content)
        assertEquals(1, grouped.assistantMessages.size)
        assertEquals(listOf("Cloud answer"), grouped.assistantMessages[0].map { it.content })
    }

    @Test
    fun orphanAssistantWithoutUser_synthesizesEmptyUserTurnWithoutThrowing() {
        val orphanAssistant = MessageV2(
            id = 5,
            chatId = 12,
            content = "Answer without input",
            linkedMessageId = 0,
            platformType = "cloud",
            createdAt = 1_700_000_100L
        )

        val grouped = groupLinearMessages(chatId = 12, sortedMessages = listOf(orphanAssistant))

        assertEquals(1, grouped.userMessages.size)
        assertEquals("", grouped.userMessages[0].content)
        assertEquals(1, grouped.assistantMessages.size)
        assertEquals(listOf("Answer without input"), grouped.assistantMessages[0].map { it.content })
    }

    @Test
    fun normalAlternatingTurns_preserveOrderAndMultiPlatformAssistants() {
        val u1 = MessageV2(id = 1, chatId = 3, content = "Hi", platformType = null, createdAt = 10L)
        val a1 = MessageV2(id = 2, chatId = 3, content = "Hello A", linkedMessageId = 1, platformType = "p1", createdAt = 11L)
        val a2 = MessageV2(id = 3, chatId = 3, content = "Hello B", linkedMessageId = 1, platformType = "p2", createdAt = 12L)
        val u2 = MessageV2(id = 4, chatId = 3, content = "Next", platformType = null, createdAt = 20L)
        val a3 = MessageV2(id = 5, chatId = 3, content = "Done", linkedMessageId = 4, platformType = "p1", createdAt = 21L)

        val grouped = groupLinearMessages(chatId = 3, sortedMessages = listOf(u1, a1, a2, u2, a3))

        assertEquals(listOf("Hi", "Next"), grouped.userMessages.map { it.content })
        assertEquals(listOf("Hello A", "Hello B"), grouped.assistantMessages[0].map { it.content })
        assertEquals(listOf("Done"), grouped.assistantMessages[1].map { it.content })
    }
}
