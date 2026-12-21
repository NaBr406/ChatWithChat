package cn.nabr.chatwithchat.data.cloud

import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class CloudRunEventTest {
    private val id = "00000000-0000-0000-0000-000000000011"
    private val old = """{"id":"$id","clientTurnId":"turn","input":"question","status":"running","text":"","lastSeq":1}"""

    private fun frame(seq: Int, type: String, payload: String, wireId: Int = seq) =
        "id: $wireId\ndata: {\"runId\":\"$id\",\"seq\":$seq,\"type\":\"$type\",\"payload\":$payload}\n\n"

    @Test
    fun oldSnapshotAndMixedStreamKeepAnswerReasoningAndAllToolEventsSeparate() {
        var run = Json.decodeFromString<CloudChatRun>(old)
        assertTrue(run.reasoning.isEmpty() && run.toolEvents.isEmpty() && run.attachments.isEmpty())
        val stream = Buffer()
            .writeUtf8(frame(2, "reasoning", """{"text":"查🌕"}"""))
            .writeUtf8(frame(3, "tool", """{"id":"A","name":"search","status":"waiting"}"""))
            .writeUtf8(frame(4, "status", """{"status":"running","memoryState":"recent"}"""))
            .writeUtf8(frame(5, "tool", """{"id":"A","name":"search","status":"running"}"""))
            .writeUtf8(frame(6, "reasoning", """{"text":"\n核实"}"""))
            .writeUtf8(frame(7, "tool", """{"id":"A","name":"search","status":"succeeded","result":"OK","thoughtOffset":3,"sources":[{"title":"Example","url":"https://example.com/story"}]}"""))
            .writeUtf8(frame(8, "delta", """{"text":"answer"}"""))
            .writeUtf8(frame(9, "status", """{"status":"succeeded","accountMemoryUsed":true}"""))
        readCloudChatEvents(stream, id, run.lastSeq) { run = run.applyEvent(it) }
        assertEquals("查🌕\n核实", run.reasoning)
        assertEquals("answer", run.text)
        assertEquals(listOf("waiting", "running", "succeeded"), run.toolEvents.map { it.status })
        assertEquals("查🌕".length, run.toolEvents.first().thoughtOffset)
        assertEquals("OK", run.toolEvents.last().result)
        assertEquals(9, run.lastSeq)
        assertEquals("recent", run.memoryState)
        assertEquals(true, run.accountMemoryUsed)
        val saved = Json.encodeToString(run)
        val restored = Json.decodeFromString<CloudChatRun>(saved)
        assertEquals("查🌕".length, restored.toolEvents.last().thoughtOffset)
        assertEquals("https://example.com/story", restored.toolEvents.last().sources.single().url)
        assertEquals(run.toolEvents, restored.toolEvents)
        assertFalse(saved.contains("accountMemoryUsed"))
    }

    @Test
    fun restoredRunCanResumeAndCancelWithoutDroppingVisibleContent() {
        val metadata = """[{"name":"scan.png","mimeType":"image/png"}]"""
        val run = Json.decodeFromString<CloudChatRun>(
            old.dropLast(1) + """, "reasoning":"partial", "attachments":$metadata,
            "toolEvents":[{"id":"A","name":"search","status":"running"}]}"""
        )
        var resumed = run
        readCloudChatEvents(Buffer().writeUtf8(frame(2, "reasoning", """{"text":" more"}""")), id, 1) {
            resumed = resumed.applyEvent(it)
        }
        val reply = Json.decodeFromString<CloudChatRun>(old).copy(status = "cancelled", lastSeq = 3)
        val stopped = resumed.applyCancellation(reply)
        assertEquals("partial more", stopped.reasoning)
        assertEquals(resumed.toolEvents, stopped.toolEvents)
        assertEquals("partial".length, stopped.toolEvents.single().thoughtOffset)
        assertEquals(Json.parseToJsonElement(metadata), stopped.attachments)
        assertEquals(resumed, resumed.applyCancellation(reply.copy(lastSeq = 1)))
    }

    @Test
    fun invalidStreamCannotAdvanceTheCursor() {
        val run = Json.decodeFromString<CloudChatRun>(old)
        listOf(
            frame(3, "reasoning", """{"text":"gap"}"""),
            frame(2, "reasoning", """{"text":"bad id"}""", wireId = 1),
            frame(2, "reasoning", """{"text":null}"""),
            frame(2, "tool", """{"id":"A","name":"search","status":"unknown"}"""),
            frame(2, "other", "{}")
        ).forEach { source ->
            assertThrows(IOException::class.java) {
                readCloudChatEvents(Buffer().writeUtf8(source), id, 1) { run.applyEvent(it) }
            }
        }
    }
}
