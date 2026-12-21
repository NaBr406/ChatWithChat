package cn.nabr.chatwithchat.data.cloud

import java.io.IOException
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class CloudChatClientTest {
    private val id = "00000000-0000-0000-0000-000000000011"
    private val turn = "00000000-0000-0000-0000-000000000012"
    private val raw = "  样例 0.031400\n🟦  "
    private val draft = CloudChatDraft(turn, 3, raw)
    private val accepted = CloudChatStart(CloudChatRun(id, turn, "queued", raw, "", 1), 4)

    @Test fun stableDraftAcknowledgementAndTerminalReplay() {
        assertEquals(accepted, checkedCloudStart(draft, accepted))
        val replay = accepted.copy(run = accepted.run.copy(status = "succeeded", text = "已完成", lastSeq = 5), revision = 8)
        assertEquals(replay, checkedCloudStart(draft, replay))
        for (bad in listOf(
            accepted.copy(revision = 3),
            accepted.copy(run = accepted.run.copy(clientTurnId = id)),
            accepted.copy(run = accepted.run.copy(input = raw.trim())),
            accepted.copy(run = accepted.run.copy(id = "wrong")),
            accepted.copy(run = accepted.run.copy(lastSeq = 0))
        )) assertThrows(IOException::class.java) { checkedCloudStart(draft, bad) }
    }

    @Test fun memoryConsentRequiresExactThreadFlagAndCasVersion() {
        val original = CloudChatThread(id, "fixture", 4, memoryEnabled = false)
        val enabled = original.copy(revision = 5, memoryEnabled = true)
        assertEquals(enabled, checkedMemoryChange(original, true, enabled))
        assertEquals(enabled, checkedMemoryChange(enabled, true, enabled))
        for (bad in listOf(
            enabled.copy(id = turn), enabled.copy(revision = 4), enabled.copy(revision = 6),
            enabled.copy(memoryEnabled = null), enabled.copy(memoryEnabled = false), enabled.copy(archived = true)
        )) assertThrows(IOException::class.java) { checkedMemoryChange(original, true, bad) }
        assertThrows(IOException::class.java) { checkedMemoryChange(original.copy(memoryEnabled = null), true, enabled) }
    }

    @Test fun titleRenameRequiresExactTitleAndCasVersion() {
        val original = CloudChatThread(id, "old title", 2, temporary = false)
        val renamed = original.copy(title = "new title", revision = 3)
        assertEquals(renamed, checkedTitleChange(original, "  new title  ", renamed))
        for (bad in listOf(
            renamed.copy(id = turn),
            renamed.copy(title = "old title"),
            renamed.copy(revision = 2),
            renamed.copy(revision = 4),
            renamed.copy(archived = true),
            renamed.copy(temporary = true)
        )) assertThrows(IOException::class.java) { checkedTitleChange(original, "new title", bad) }
        assertThrows(IOException::class.java) { checkedTitleChange(original.copy(archived = true), "new title", renamed) }
    }

    @Test fun resumeAndCancellationKeepPartialTextAndMemoryDecision() {
        val buffer = Buffer().writeUtf8(
            "id: 2\ndata: {\"runId\":\"$id\",\"seq\":2,\"type\":\"status\",\"payload\":{\"status\":\"running\",\"memoryState\":\"recent\"}}\n\n" +
                "id: 3\ndata: {\"runId\":\"$id\",\"seq\":3,\"type\":\"delta\",\"payload\":{\"text\":\"一段\"}}\n\n"
        )
        var run = accepted.run
        readCloudChatEvents(buffer, id, 1) { run = run.applyEvent(it) }
        assertEquals("一段", run.text)
        assertEquals("recent", run.memoryState)
        val cancelled = run.copy(status = "cancelled", lastSeq = 4, memoryState = null)
        assertEquals("recent", run.applyCancellation(cancelled).memoryState)
        assertEquals("一段", run.applyCancellation(cancelled).text)
        assertThrows(IOException::class.java) {
            readCloudChatEvents(Buffer().writeUtf8(
                "id: 5\ndata: {\"runId\":\"$id\",\"seq\":5,\"type\":\"delta\",\"payload\":{\"text\":\"跳号\"}}\n\n"
            ), id, 3) { fail("missing events may not be delivered") }
        }
    }
}
