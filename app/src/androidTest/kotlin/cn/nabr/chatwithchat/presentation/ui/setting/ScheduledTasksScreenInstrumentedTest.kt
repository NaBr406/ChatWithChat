package cn.nabr.chatwithchat.presentation.ui.setting

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.notification.ScheduledTaskAttentionStore
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.data.schedule.ChatTaskStore
import cn.nabr.chatwithchat.presentation.ui.chat.ChatTasksViewModel
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScheduledTasksScreenInstrumentedTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun newTaskOpensChatAndExistingTasksRemainManageable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ChatDatabaseV2::class.java).build()
        val store = ChatTaskStore(db, context)
        val viewModel = ChatTasksViewModel(store, ScheduledTaskAttentionStore(context))
        val title = "Active task"
        val taskId = UUID.randomUUID().toString()
        var taskChatId: Int? = null
        var openedChatId: Int? = null
        var openNewChatCount = 0
        try {
            val chatId = runBlocking {
                val chatId = db.chatRoomDao().addChatRoom(ChatRoomV2(title = "Old chat", enabledPlatform = emptyList())).toInt()
                taskChatId = chatId
                val yesterday = LocalDateTime.now(ZoneOffset.UTC).minusDays(1).withNano(0)
                val lastRun = yesterday.toEpochSecond(ZoneOffset.UTC)
                db.scheduledTaskDao().insert(
                    ChatScheduledTask("once", chatId, "One-shot task", "Prompt", "once $yesterday", "UTC", false, null, lastRun, "已完成")
                )
                db.scheduledTaskDao().insert(
                    ChatScheduledTask("recurring", chatId, "Recurring task", "Prompt", "daily 08:00", "UTC", false, null, lastRun, "已完成")
                )
                store.create(chatId, taskId, title, "Prompt", "interval 60")
                chatId
            }
            compose.setContent {
                ScheduledTasksScreen(
                    onBack = {},
                    openNewChat = { openNewChatCount++ },
                    openChat = { openedChatId = it },
                    viewModel = viewModel
                )
            }

            compose.onNodeWithText(context.getString(R.string.task_filter_completed)).performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText("One-shot task").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("One-shot task").assertIsDisplayed()
            compose.onNodeWithText("Recurring task").assertDoesNotExist()
            compose.onNodeWithText(context.getString(R.string.task_filter_paused)).performClick()
            compose.onNodeWithText("Recurring task").assertIsDisplayed()
            compose.onNodeWithText("One-shot task").assertDoesNotExist()

            compose.onNodeWithText(context.getString(R.string.task_filter_enabled)).performClick()
            compose.onNodeWithText(context.getString(R.string.task_template_morning)).assertIsDisplayed().assertHasNoClickAction()
            compose.onNodeWithText(context.getString(R.string.task_create), useUnmergedTree = true).performClick()
            compose.runOnIdle { assertEquals(1, openNewChatCount) }
            compose.onNodeWithText(context.getString(R.string.save)).assertDoesNotExist()
            val actions = context.getString(R.string.task_actions, title)
            compose.onNodeWithContentDescription(actions).performClick()
            compose.onNodeWithText(context.getString(R.string.task_open_chat)).performClick()
            assertEquals(chatId, openedChatId)
            compose.onNodeWithContentDescription(actions).performClick()
            compose.onNodeWithText(context.getString(R.string.task_menu_pause)).performClick()
            compose.waitUntil(5000) { runBlocking { store.get(taskId)?.enabled == false } }
            compose.onNodeWithText(context.getString(R.string.task_filter_paused)).performClick()
            compose.onNodeWithText(title).assertIsDisplayed()
            compose.onNodeWithContentDescription(actions).performClick()
            compose.onNodeWithText(context.getString(R.string.task_menu_resume)).performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithText(context.getString(R.string.task_filter_enabled)).performClick()
            compose.onNodeWithContentDescription(actions).performClick()
            compose.onNodeWithText(context.getString(R.string.task_menu_delete)).performClick()
            compose.onNodeWithText(context.getString(R.string.task_delete, title)).assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.delete)).performClick()
            compose.waitUntil(5000) { runBlocking { store.get(taskId) == null } }
        } finally {
            runBlocking { store.delete(taskChatId, taskId) }
            db.close()
        }
    }
}
