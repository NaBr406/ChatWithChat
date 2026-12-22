package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.database.entity.ACTIVE_REVISION_LATEST
import cn.nabr.chatwithchat.data.database.entity.AssistantRevision
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.effectiveContent
import cn.nabr.chatwithchat.data.database.entity.effectiveThoughts
import cn.nabr.chatwithchat.data.database.entity.resetActiveRevision
import cn.nabr.chatwithchat.data.database.entity.selectRevision
import cn.nabr.chatwithchat.data.memory.PreparedMemoryContext
import cn.nabr.chatwithchat.data.memory.TurnRecallSnapshot
import cn.nabr.chatwithchat.data.model.ChatAttachment
import cn.nabr.chatwithchat.data.token.TokenUsageRecord
import cn.nabr.chatwithchat.data.repository.hasSendableAssistantPayload
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatViewModelRetryTest {

    @Test
    fun `memory disabled skips retrieval and prompt injection`() = runBlocking {
        var retrievalCalls = 0

        val context = prepareMemoryContextWhenEnabled(memoryEnabled = false) {
            retrievalCalls += 1
            PreparedMemoryContext(snapshot = TurnRecallSnapshot(prompt = "Should not be injected"))
        }

        assertNull(context.prompt)
        assertEquals(0, retrievalCalls)
    }

    @Test
    fun `memory enabled prepares one immutable turn snapshot`() = runBlocking {
        var retrievalCalls = 0
        val expected = PreparedMemoryContext(
            snapshot = TurnRecallSnapshot(
                recallProjectionHash = "projection",
                prompt = "Frozen memory prompt"
            )
        )

        val context = prepareMemoryContextWhenEnabled(memoryEnabled = true) {
            retrievalCalls += 1
            expected
        }

        assertEquals(1, retrievalCalls)
        assertEquals(expected, context)
        assertEquals("Frozen memory prompt", context.prompt)
    }

    @Test
    fun `same user turn reuses one frozen memory snapshot across retry`() = runBlocking {
        val cache = TurnMemoryContextCache()
        val key = MemoryTurnSnapshotKey(
            chatId = 7,
            turnIndex = 2,
            createdAt = 100,
            content = "Retry this turn",
            attachmentSemantics = emptyList()
        )
        var retrievalCalls = 0

        val first = cache.getOrPrepare(key) {
            retrievalCalls += 1
            PreparedMemoryContext(
                snapshot = TurnRecallSnapshot(
                    recallProjectionHash = "projection-$retrievalCalls",
                    prompt = "prompt-$retrievalCalls"
                )
            )
        }
        val retry = cache.getOrPrepare(key) {
            retrievalCalls += 1
            PreparedMemoryContext(
                snapshot = TurnRecallSnapshot(
                    recallProjectionHash = "projection-$retrievalCalls",
                    prompt = "prompt-$retrievalCalls"
                )
            )
        }

        assertEquals(1, retrievalCalls)
        assertEquals(first, retry)
        assertEquals("prompt-1", retry.prompt)
        assertEquals("projection-1", retry.snapshot.recallProjectionHash)
    }

    @Test
    fun `edited or new user turn prepares a new memory snapshot`() = runBlocking {
        val cache = TurnMemoryContextCache()
        var retrievalCalls = 0
        suspend fun prepare(key: MemoryTurnSnapshotKey): PreparedMemoryContext = cache.getOrPrepare(key) {
            retrievalCalls += 1
            PreparedMemoryContext(snapshot = TurnRecallSnapshot(prompt = "prompt-$retrievalCalls"))
        }
        val original = MemoryTurnSnapshotKey(7, 0, 100, "Original", emptyList())
        val edited = original.copy(content = "Edited")
        val nextTurn = original.copy(turnIndex = 1, createdAt = 200)

        assertEquals("prompt-1", prepare(original).prompt)
        assertEquals("prompt-2", prepare(edited).prompt)
        assertEquals("prompt-3", prepare(nextTurn).prompt)
        assertEquals(3, retrievalCalls)
    }

    @Test
    fun `normalizeAssistantRow pads sparse rows and preserves overflow messages`() {
        val sparseAssistantRow = listOf(
            MessageV2(chatId = 7, content = "Platform 2 answer", platformType = "platform-2"),
            MessageV2(chatId = 7, content = "Legacy answer", platformType = "legacy-platform")
        )

        val normalizedRow = normalizeAssistantRow(
            assistantMessages = sparseAssistantRow,
            enabledPlatformsInChat = listOf("platform-1", "platform-2"),
            chatId = 7
        )

        assertEquals(3, normalizedRow.size)
        assertEquals("platform-1", normalizedRow[0].platformType)
        assertEquals("", normalizedRow[0].content)
        assertEquals("Platform 2 answer", normalizedRow[1].content)
        assertEquals("legacy-platform", normalizedRow[2].platformType)
        assertEquals("Legacy answer", normalizedRow[2].content)
    }

    @Test
    fun `updateAssistantSlot only resets the targeted turn and platform`() {
        val groupedMessages = ChatViewModel.GroupedMessages(
            userMessages = listOf(
                MessageV2(chatId = 7, content = "First", platformType = null),
                MessageV2(chatId = 7, content = "Second", platformType = null)
            ),
            assistantMessages = listOf(
                listOf(
                    MessageV2(chatId = 7, content = "Keep me", platformType = "platform-1"),
                    MessageV2(chatId = 7, content = "Keep me too", platformType = "platform-2")
                ),
                listOf(
                    MessageV2(chatId = 7, content = "Other turn", platformType = "platform-1"),
                    MessageV2(
                        chatId = 7,
                        content = "Partial answer\n\n[Response stopped: timeout]",
                        platformType = "platform-2"
                    )
                )
            )
        )

        val updatedMessages = updateAssistantSlot(
            groupedMessages = groupedMessages,
            turnIndex = 1,
            platformIndex = 1
        ) {
            createEmptyAssistantMessage(chatId = 7, platformUid = "platform-2")
        }

        assertEquals("Keep me", updatedMessages.assistantMessages[0][0].content)
        assertEquals("Keep me too", updatedMessages.assistantMessages[0][1].content)
        assertEquals("Other turn", updatedMessages.assistantMessages[1][0].content)
        assertEquals("", updatedMessages.assistantMessages[1][1].content)
        assertEquals("platform-2", updatedMessages.assistantMessages[1][1].platformType)
    }

    @Test
    fun `retry assistant replacement preserves historical revisions`() {
        val currentMessage = MessageV2(
            chatId = 7,
            content = "Current answer",
            revisions = listOf(
                AssistantRevision(content = "Older answer", createdAt = 100L)
            ),
            platformType = "platform-1"
        )

        val retryMessage = createRetryAssistantMessage(
            currentMessage = currentMessage,
            chatId = 7,
            platformUid = "platform-1"
        )

        assertEquals("", retryMessage.content)
        assertEquals("", retryMessage.thoughts)
        assertEquals(listOf(AssistantRevision(content = "Older answer", createdAt = 100L)), retryMessage.revisions)
        assertEquals(ACTIVE_REVISION_LATEST, retryMessage.activeRevisionIndex)
    }

    @Test
    fun `normalizeAssistantRow keeps known slots addressable when duplicates exist`() {
        val rebuiltRow = listOf(
            MessageV2(chatId = 9, content = "Primary answer", platformType = "platform-1"),
            MessageV2(chatId = 9, content = "Duplicate answer", platformType = "platform-1"),
            MessageV2(chatId = 9, content = "Second platform", platformType = "platform-2")
        )

        val normalizedRow = normalizeAssistantRow(
            assistantMessages = rebuiltRow,
            enabledPlatformsInChat = listOf("platform-1", "platform-2"),
            chatId = 9
        )

        assertEquals("Primary answer", normalizedRow[0].content)
        assertEquals("Second platform", normalizedRow[1].content)
        assertTrue(normalizedRow.drop(2).any { it.content == "Duplicate answer" })
    }

    @Test
    fun `assistant candidate identity includes model for same provider`() {
        val firstModel = MessageV2(
            chatId = 9,
            content = "Answer from model A",
            platformType = "provider-1",
            tokenUsage = TokenUsageRecord(platformUid = "provider-1", model = "model-a")
        )
        val secondModel = MessageV2(
            chatId = 9,
            content = "Answer from model B",
            platformType = "provider-1",
            tokenUsage = TokenUsageRecord(platformUid = "provider-1", model = "model-b")
        )

        assertTrue(assistantCandidateMatchesModel(firstModel, "provider-1", "model-a"))
        assertTrue(!assistantCandidateMatchesModel(firstModel, "provider-1", "model-b"))
        assertTrue(assistantCandidateMatchesModel(secondModel, "provider-1", "model-b"))
    }

    @Test
    fun `blank candidate can be reused for selected model but completed unknown candidate cannot`() {
        val blank = createEmptyAssistantMessage(chatId = 9, platformUid = "provider-1")
        val legacyAnswer = MessageV2(
            chatId = 9,
            content = "Legacy answer",
            platformType = "provider-1"
        )

        assertTrue(assistantCandidateMatchesModel(blank, "provider-1", "model-a"))
        assertTrue(!assistantCandidateMatchesModel(legacyAnswer, "provider-1", "model-a"))
    }

    @Test
    fun `effective assistant content follows selected revision`() {
        val assistantMessage = MessageV2(
            chatId = 3,
            content = "Latest answer",
            thoughts = "Latest thoughts",
            revisions = listOf(
                AssistantRevision(
                    content = "Previous answer",
                    thoughts = "Previous thoughts",
                    createdAt = 100L
                )
            ),
            activeRevisionIndex = 0,
            platformType = "platform-1"
        )

        assertEquals("Previous answer", assistantMessage.effectiveContent())
        assertEquals("Previous thoughts", assistantMessage.effectiveThoughts())
        assertEquals("Latest answer", assistantMessage.resetActiveRevision().effectiveContent())
        assertEquals(ACTIVE_REVISION_LATEST, assistantMessage.resetActiveRevision().activeRevisionIndex)
    }

    @Test
    fun `retry context trims future turns`() {
        val groupedMessages = ChatViewModel.GroupedMessages(
            userMessages = listOf(
                MessageV2(chatId = 7, content = "First", platformType = null),
                MessageV2(chatId = 7, content = "Second", platformType = null),
                MessageV2(chatId = 7, content = "Future", platformType = null)
            ),
            assistantMessages = listOf(
                listOf(MessageV2(chatId = 7, content = "First answer", platformType = "platform-1")),
                listOf(MessageV2(chatId = 7, content = "", platformType = "platform-1")),
                listOf(MessageV2(chatId = 7, content = "Future answer", platformType = "platform-1"))
            )
        )

        val retryContext = groupedMessagesThroughTurn(groupedMessages, turnIndex = 1)

        assertEquals(listOf("First", "Second"), retryContext.userMessages.map { it.content })
        assertEquals(2, retryContext.assistantMessages.size)
        assertEquals("", retryContext.assistantMessages[1][0].content)
    }

    @Test
    fun `editing creates a new path and retains the replaced turn and future history`() {
        val first = MessageV2(id = 11, chatId = 7, content = "First", platformType = null, createdAt = 10)
        val edited = MessageV2(id = 12, chatId = 7, content = "Original question", linkedMessageId = 11, platformType = null, createdAt = 20)
        val later = MessageV2(id = 13, chatId = 7, content = "Later question", linkedMessageId = 12, platformType = null, createdAt = 30)
        val grouped = ChatViewModel.GroupedMessages(
            userMessages = listOf(first, edited, later),
            assistantMessages = listOf(
                listOf(MessageV2(id = 21, chatId = 7, content = "First answer", platformType = "p", createdAt = 11)),
                listOf(MessageV2(id = 22, chatId = 7, content = "Original answer", platformType = "p", createdAt = 21)),
                listOf(MessageV2(id = 23, chatId = 7, content = "Later answer", platformType = "p", createdAt = 31))
            )
        )

        val branch = requireNotNull(
            buildEditedLocalMessageBranch(
                groupedMessages = grouped,
                editedMessage = edited.copy(content = "Edited question"),
                attachments = emptyList(),
                createdAt = 40,
                platformUid = "p"
            )
        )

        assertEquals(listOf("First", "Original question", "Later question"), branch.retainedMessages.filter { it.platformType == null && it.id > 0 }.map { it.content })
        assertEquals(listOf("First", "Original question", "Later question", "Edited question"), branch.retainedMessages.filter { it.platformType == null }.map { it.content })
        assertEquals(listOf("First", "Edited question"), branch.activeMessages.userMessages.map { it.content })
        assertEquals(2, branch.activeMessages.assistantMessages.size)
        assertEquals(11, branch.activeMessages.userMessages.last().linkedMessageId)
        assertEquals(0, branch.branchHeadMessageId)
    }

    @Test
    fun `branch head selects only its path and older head restores archived future`() {
        val first = MessageV2(id = 11, chatId = 7, content = "First", platformType = null, createdAt = 10)
        val original = MessageV2(id = 12, chatId = 7, content = "Original", linkedMessageId = 11, platformType = null, createdAt = 20)
        val later = MessageV2(id = 13, chatId = 7, content = "Later", linkedMessageId = 12, platformType = null, createdAt = 30)
        val replacement = MessageV2(id = 14, chatId = 7, content = "Edited", linkedMessageId = 11, platformType = null, createdAt = 40)
        val messages = listOf(
            first,
            MessageV2(id = 21, chatId = 7, content = "First answer", platformType = "p", createdAt = 11, linkedMessageId = 11),
            original,
            MessageV2(id = 22, chatId = 7, content = "Original answer", platformType = "p", createdAt = 21, linkedMessageId = 12),
            later,
            MessageV2(id = 23, chatId = 7, content = "Later answer", platformType = "p", createdAt = 31, linkedMessageId = 13),
            replacement,
            MessageV2(id = 24, chatId = 7, content = "Edited answer", platformType = "p", createdAt = 41, linkedMessageId = 14)
        )

        val editedPath = selectLocalMessageBranchPath(messages, branchHeadMessageId = replacement.id)
        val restoredPath = selectLocalMessageBranchPath(messages, branchHeadMessageId = later.id)

        assertEquals(listOf("First", "Edited"), editedPath.userMessages.map { it.content })
        assertEquals(listOf("First answer", "Edited answer"), editedPath.assistantMessages.flatten().map { it.content })
        assertEquals(listOf("First", "Original", "Later"), restoredPath.userMessages.map { it.content })
        assertEquals(listOf("First answer", "Original answer", "Later answer"), restoredPath.assistantMessages.flatten().map { it.content })
    }

    @Test
    fun `edited branch remains active after save reload and excludes archived future from next context`() {
        val first = MessageV2(id = 11, chatId = 7, content = "First", platformType = null, createdAt = 10)
        val original = MessageV2(id = 12, chatId = 7, content = "Original", linkedMessageId = 11, platformType = null, createdAt = 20)
        val later = MessageV2(id = 13, chatId = 7, content = "Later", linkedMessageId = 12, platformType = null, createdAt = 30)
        val editedHead = MessageV2(id = 14, chatId = 7, content = "Edited", linkedMessageId = 11, platformType = null, createdAt = 40)
        val rowsRetainedBySave = listOf(
            first,
            MessageV2(id = 21, chatId = 7, content = "First answer", platformType = "p", createdAt = 11, linkedMessageId = 11),
            original,
            MessageV2(id = 22, chatId = 7, content = "Original answer", platformType = "p", createdAt = 21, linkedMessageId = 12),
            later,
            MessageV2(id = 23, chatId = 7, content = "Later answer", platformType = "p", createdAt = 31, linkedMessageId = 13),
            editedHead,
            MessageV2(id = 24, chatId = 7, content = "Edited answer", platformType = "p", createdAt = 41, linkedMessageId = 14)
        )

        // Mirrors the production save/reload contract: sibling rows are retained and the selected
        // activeBranchHeadId is used to rebuild only the path for context and subsequent sends.
        val reloadedActivePath = selectLocalMessageBranchPath(rowsRetainedBySave, branchHeadMessageId = 14)
        val nextUserMessage = MessageV2(
            chatId = 7,
            content = "Continue from edited answer",
            linkedMessageId = reloadedActivePath.userMessages.last().id,
            platformType = null,
            createdAt = 50
        )
        val nextRequestContext = reloadedActivePath.copy(
            userMessages = reloadedActivePath.userMessages + nextUserMessage,
            assistantMessages = reloadedActivePath.assistantMessages + listOf(emptyList())
        )

        assertEquals(listOf("First", "Edited"), reloadedActivePath.userMessages.map { it.content })
        assertEquals(listOf("First answer", "Edited answer"), reloadedActivePath.assistantMessages.flatten().map { it.content })
        assertEquals(14, nextUserMessage.linkedMessageId)
        assertEquals(listOf("First", "Edited", "Continue from edited answer"), nextRequestContext.userMessages.map { it.content })
        assertTrue(rowsRetainedBySave.any { it.id == later.id })
        assertTrue(rowsRetainedBySave.any { it.id == 23 })
    }

    @Test
    fun `persistable messages keep thought only assistant messages`() {
        val groupedMessages = ChatViewModel.GroupedMessages(
            userMessages = listOf(MessageV2(chatId = 7, content = "Question", platformType = null, createdAt = 1L)),
            assistantMessages = listOf(
                listOf(
                    MessageV2(chatId = 7, content = "", thoughts = "Internal reasoning", platformType = "platform-1", createdAt = 2L),
                    MessageV2(
                        chatId = 7,
                        content = "",
                        thoughts = "",
                        attachments = listOf(
                            ChatAttachment(
                                localFilePath = "/tmp/a.png",
                                preparedFilePath = "/tmp/a.png",
                                displayName = "a.png",
                                mimeType = "image/png",
                                sizeBytes = 1L
                            )
                        ),
                        platformType = "platform-2",
                        createdAt = 3L
                    ),
                    MessageV2(chatId = 7, content = "", thoughts = "", platformType = "platform-2", createdAt = 3L)
                )
            )
        )

        val messages = persistableMessages(groupedMessages)

        assertEquals(3, messages.size)
        assertEquals("Question", messages[0].content)
        assertEquals("Internal reasoning", messages[1].thoughts)
        assertEquals(1, messages[2].attachments.size)
    }

    @Test
    fun `selectRevision falls back to latest when index is invalid`() {
        val assistantMessage = MessageV2(
            chatId = 5,
            content = "Latest",
            revisions = listOf(
                AssistantRevision(content = "Older", createdAt = 10L)
            ),
            platformType = "platform-1"
        )

        assertEquals(0, assistantMessage.selectRevision(0).activeRevisionIndex)
        assertEquals(ACTIVE_REVISION_LATEST, assistantMessage.selectRevision(9).activeRevisionIndex)
    }

    @Test
    fun `sendable assistant payload ignores synthetic error only content`() {
        val errorOnlyMessage = MessageV2(
            chatId = 5,
            content = "Error: Request timed out.",
            platformType = "platform-1"
        )
        val partialErrorMessage = MessageV2(
            chatId = 5,
            content = "Partial answer\n\n[Response stopped: Request timed out.]",
            platformType = "platform-1"
        )
        val attachmentOnlyMessage = MessageV2(
            chatId = 5,
            content = "Error: Request timed out.",
            attachments = listOf(
                ChatAttachment(
                    localFilePath = "/tmp/image.png",
                    preparedFilePath = "/tmp/image.png",
                    displayName = "image.png",
                    mimeType = "image/png",
                    sizeBytes = 12L
                )
            ),
            platformType = "platform-1"
        )

        assertEquals(false, errorOnlyMessage.hasSendableAssistantPayload())
        assertEquals(true, partialErrorMessage.hasSendableAssistantPayload())
        assertEquals(true, attachmentOnlyMessage.hasSendableAssistantPayload())
    }
}
