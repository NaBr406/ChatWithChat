package cn.nabr.chatwithchat.data.notification

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduledTaskAttentionStoreTest {
    @Test
    fun `failure adds task to durable attention set`() {
        assertEquals(
            setOf("task-1"),
            updateScheduledTaskAttention(emptySet(), "task-1", unread = true)
        )
    }

    @Test
    fun `opening task removes only that task from attention set`() {
        assertEquals(
            setOf("task-2"),
            updateScheduledTaskAttention(setOf("task-1", "task-2"), "task-1", unread = false)
        )
    }

    @Test
    fun `blocked or missing channel disables scheduled notifications`() {
        assertTrue(notificationChannelAllowsPosting(true, NotificationManager.IMPORTANCE_DEFAULT))
        assertFalse(notificationChannelAllowsPosting(false, NotificationManager.IMPORTANCE_DEFAULT))
        assertFalse(notificationChannelAllowsPosting(true, NotificationManager.IMPORTANCE_NONE))
    }

    @Test
    fun `repeating the same state is idempotent`() {
        val unread = setOf("task-1")
        assertEquals(unread, updateScheduledTaskAttention(unread, "task-1", unread = true))
        assertEquals(emptySet<String>(), updateScheduledTaskAttention(emptySet(), "task-1", unread = false))
    }
}
