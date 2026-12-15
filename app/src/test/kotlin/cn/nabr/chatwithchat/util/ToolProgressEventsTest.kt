package cn.nabr.chatwithchat.util

import cn.nabr.chatwithchat.data.database.entity.ToolProgressState
import cn.nabr.chatwithchat.data.database.entity.ToolProgressStatus
import cn.nabr.chatwithchat.data.dto.ApiState
import org.junit.Assert.assertEquals
import org.junit.Test

class ToolProgressEventsTest {
    @Test
    fun `failed tool progress replaces matching running search`() {
        val states = emptyList<ToolProgressState>()
            .appendToolProgress(ApiState.ToolStarted("web_search", "current time now"), thoughtOffset = 4)
            .appendToolProgress(ApiState.ToolFailed("web_search", "timestamp check failed"), thoughtOffset = 8)

        assertEquals(1, states.size)
        assertEquals("web_search", states.single().toolName)
        assertEquals("current time now", states.single().label)
        assertEquals(ToolProgressStatus.Failed, states.single().status)
        assertEquals(4, states.single().thoughtOffset)
        assertEquals("timestamp check failed", states.single().message)
    }

    @Test
    fun `finished fetch keeps only the displayed host`() {
        val url = "https://example.com/private?key=secret"
        val states = emptyList<ToolProgressState>()
            .appendToolProgress(ApiState.ToolStarted("fetch_url", url), thoughtOffset = 0)
            .appendToolProgress(ApiState.ToolFinished("fetch_url", url), thoughtOffset = 0)

        assertEquals(1, states.size)
        assertEquals("fetch_url", states.single().toolName)
        assertEquals("example.com", states.single().label)
        assertEquals(ToolProgressStatus.Finished, states.single().status)
    }

    @Test
    fun `generic tool progress replaces matching running state`() {
        val states = emptyList<ToolProgressState>()
            .appendToolProgress(ApiState.ToolStarted("current_datetime", "current_datetime"), thoughtOffset = 0)
            .appendToolProgress(ApiState.ToolFinished("current_datetime", "current_datetime"), thoughtOffset = 0)

        assertEquals(1, states.size)
        assertEquals("current_datetime", states.single().toolName)
        assertEquals("", states.single().label)
        assertEquals(ToolProgressStatus.Finished, states.single().status)
    }

    @Test
    fun `failed tool progress without matching running state is retained`() {
        val states = emptyList<ToolProgressState>()
            .appendToolProgress(ApiState.ToolFailed("web_search", "web_search_backend_not_configured"), thoughtOffset = 2)

        assertEquals(1, states.size)
        assertEquals("web_search", states.single().toolName)
        assertEquals("web_search_backend_not_configured", states.single().message)
        assertEquals(ToolProgressStatus.Failed, states.single().status)
    }

    @Test
    fun `sticker tool progress is omitted from chat activity state`() {
        val states = emptyList<ToolProgressState>()
            .appendToolProgress(ApiState.ToolStarted("search_stickers", "正在挑选表情"), thoughtOffset = 0)
            .appendToolProgress(ApiState.ToolFinished("search_stickers", "正在挑选表情"), thoughtOffset = 0)
            .appendToolProgress(ApiState.ToolFailed("send_sticker", "sticker_unavailable"), thoughtOffset = 0)

        assertEquals(emptyList<ToolProgressState>(), states)
    }
}
