package cn.nabr.chatwithchat.debug.cloud

import java.io.IOException
import kotlinx.serialization.json.Json
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudLabClientTest {
    @Test
    fun resumeCursorAndChineseText() {
        val source = Buffer().writeUtf8(
            ": keepalive\r\n\r\n" +
                "id: 8\r\ndata: {\"runId\":\"fixture\",\"seq\":8,\"type\":\"delta\",\"payload\":{\"text\":\"片段\"}}\r\n\r\n"
        )
        val events = mutableListOf<CloudLabEvent>()
        readCloudLabEvents(source, "fixture", 7) { events.add(it) }
        assertEquals(8, events.single().seq)
        assertEquals("\"片段\"", events.single().payload["text"].toString())
    }

    @Test
    fun ordinarySnapshotAndArchiveDoNotInferMemoryUsage() {
        val snapshot = Json.decodeFromString<CloudLabSnapshot>(
            """{"thread":{"id":"t","title":"旧服务","revision":1},"runs":[{"id":"r","clientTurnId":"c","status":"succeeded","input":"合成问题","text":"回复","lastSeq":4}]}"""
        )
        val run = snapshot.runs.single()
        assertNull(snapshot.thread.memoryLabel())
        assertNull(snapshot.thread.memoryLabel(run))
        val enabled = snapshot.thread.copy(memoryEnabled = true)
        assertNull(enabled.memoryLabel(run))
        assertNull(enabled.memoryLabel(run.copy(memoryState = "future-state")))
        assertNull(snapshot.thread.memoryLabel(run.copy(memoryState = "unavailable")))
        val archived = enabled.copy(archived = true)
        assertNull(archived.memoryLabel())
        assertNull(archived.memoryLabel(run.copy(memoryState = "observed")))
    }

    @Test
    fun currentConsentDoesNotRewriteEarlierTurnStatus() {
        val snapshot = Json.decodeFromString<CloudLabSnapshot>(
            """{"thread":{"id":"t","title":"合成","revision":4,"memoryEnabled":false},"runs":[{"id":"r","clientTurnId":"c","status":"succeeded","input":"输入","text":"答复","lastSeq":5,"memoryState":"observed"}]}"""
        )
        val thread = snapshot.thread
        val run = snapshot.runs.single()
        assertTrue(thread.memoryLabel().orEmpty().contains("已关闭"))
        assertTrue(thread.memoryLabel(run).orEmpty().contains("包含"))
        val states = listOf("off", "recent", "observed", "unavailable", "budget", "backlog", "catching-up")
        val labels = states.mapNotNull { thread.memoryLabel(run.copy(memoryState = it)) }
        assertEquals(states.size, labels.distinct().size)
        assertTrue(labels.takeLast(4).all { it.contains("未使用") })
    }

    @Test
    fun resumedStreamKeepsDecisionSeparateFromTextAndTerminalStatus() {
        val frame = Buffer().writeUtf8(
            "id: 3\ndata: {\"runId\":\"r\",\"seq\":3,\"type\":\"status\",\"payload\":{\"status\":\"running\",\"memoryState\":\"unavailable\"}}\n\n" +
                "id: 4\ndata: {\"runId\":\"r\",\"seq\":4,\"type\":\"delta\",\"payload\":{\"text\":\"原样  🟦\"}}\n\n" +
                "id: 5\ndata: {\"runId\":\"r\",\"seq\":5,\"type\":\"status\",\"payload\":{\"status\":\"succeeded\"}}\n\n"
        )
        var run = CloudLabRun("r", "c", "running", "问题", "", 2)
        readCloudLabEvents(frame, "r", 2) { run = run.applyEvent(it) }
        assertEquals("原样  🟦", run.text)
        assertEquals("unavailable", run.memoryState)
        assertEquals("succeeded", run.status)
        assertEquals(5, run.lastSeq)
        val label = CloudLabThread("t", "合成", 2, memoryEnabled = true).memoryLabel(run)
        assertTrue(label.orEmpty().contains("不可用"))
    }

    @Test
    fun cancelWithoutDecisionPreservesKnownStateAndRejectsStaleOrUnrelatedReplies() {
        val run = CloudLabRun("r", "c", "running", "问题", "部分", 4, memoryState = "recent")
        val reply = run.copy(status = "cancelled", lastSeq = 5, memoryState = null)
        val result = run.applyCancellation(reply)
        assertEquals("recent", result.memoryState)
        assertEquals("cancelled", result.status)
        assertEquals(run, run.applyCancellation(reply.copy(id = "another")))
        assertEquals(run, run.applyCancellation(reply.copy(lastSeq = 3)))
    }

    @Test
    fun rejectsGapAndWrongRun() {
        fun frame(id: String) = Buffer().writeUtf8(
            "id: 8\ndata: {\"runId\":\"$id\",\"seq\":8,\"type\":\"delta\",\"payload\":{}}\n\n"
        )
        assertThrows(IOException::class.java) { readCloudLabEvents(frame("fixture"), "fixture", 6) {} }
        assertThrows(IOException::class.java) { readCloudLabEvents(frame("wrong"), "fixture", 7) {} }
    }
}
