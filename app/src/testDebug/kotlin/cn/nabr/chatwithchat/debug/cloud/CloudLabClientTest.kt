package cn.nabr.chatwithchat.debug.cloud

import java.io.IOException
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
    fun rejectsGapAndWrongRun() {
        fun frame(id: String) = Buffer().writeUtf8(
            "id: 8\ndata: {\"runId\":\"$id\",\"seq\":8,\"type\":\"delta\",\"payload\":{}}\n\n"
        )
        assertThrows(IOException::class.java) { readCloudLabEvents(frame("fixture"), "fixture", 6) {} }
        assertThrows(IOException::class.java) { readCloudLabEvents(frame("wrong"), "fixture", 7) {} }
    }
}
