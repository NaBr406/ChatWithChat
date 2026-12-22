package cn.nabr.chatwithchat.presentation.ui.chat

import org.junit.Assert.assertEquals
import cn.nabr.chatwithchat.data.notification.scheduledTaskNotificationId
import org.junit.Test

class ScheduledChatRunnerTest {
    @Test
    fun notificationIdIsStableAndScopedToScheduledTasks() {
        assertEquals(scheduledTaskNotificationId("task-1"), scheduledTaskNotificationId("task-1"))
        assertEquals(false, scheduledTaskNotificationId("task-1") == scheduledTaskNotificationId("task-2"))
    }

    @Test
    fun failureDetailIsTrimmedAndBoundedForNotification() {
        assertEquals("连接失败", scheduledTaskFailureDetail("  连接失败  "))
        assertEquals("执行失败", scheduledTaskFailureDetail("   "))
        assertEquals(240, scheduledTaskFailureDetail("x".repeat(300)).length)
    }
}
