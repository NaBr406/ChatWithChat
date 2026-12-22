package cn.nabr.chatwithchat.data.schedule

import android.content.Context
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.notification.ScheduledTaskAttentionStore
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.presentation.ui.chat.ChatComposer
import cn.nabr.chatwithchat.presentation.ui.chat.ChatTasksViewModel
import cn.nabr.chatwithchat.presentation.ui.chat.WithConversationTaskHeader
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChatTaskCardInstrumentedTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun editingPromptOnCardKeepsItsSchedule() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ChatDatabaseV2::class.java).build()
        try {
            val store = ChatTaskStore(db, context)
            val chatId = runBlocking { db.chatRoomDao().addChatRoom(ChatRoomV2(title = "Room", enabledPlatform = emptyList())).toInt() }
            val task = runBlocking { store.create(chatId, UUID.randomUUID().toString(), "Daily briefing", "First prompt", "daily 08:00") }
            val model = ChatTasksViewModel(store, ScheduledTaskAttentionStore(context))
            compose.setContent {
                Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.BottomCenter) {
                    WithConversationTaskHeader(chatId, model) { header ->
                        ChatComposer(availableTextSkills = emptyList(), taskHeader = header)
                    }
                }
            }
            compose.waitUntil(5000) { compose.onAllNodesWithText(task.title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(task.title).performClick()
            compose.onNodeWithText(context.getString(R.string.edit)).performClick()
            compose.onNode(hasSetTextAction() and hasText(task.prompt)).performTextReplacement("Only open-source projects")
            compose.onNodeWithText(context.getString(R.string.save)).performClick()
            compose.waitUntil(5000) { runBlocking { store.get(task.taskId)?.prompt == "Only open-source projects" } }
            assertEquals(task.nextRunAt, runBlocking { store.get(task.taskId)?.nextRunAt })
        } finally {
            db.close()
        }
    }

    @Test
    fun togglingTaskDetailsPreservesInputFocusAndIsScopedToTheConversation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ChatDatabaseV2::class.java).build()
        try {
            val store = ChatTaskStore(db, context)
            val (firstChatId, secondChatId) = runBlocking {
                val dao = db.chatRoomDao()
                val first = dao.addChatRoom(ChatRoomV2(title = "First room", enabledPlatform = emptyList())).toInt()
                val second = dao.addChatRoom(ChatRoomV2(title = "Second room", enabledPlatform = emptyList())).toInt()
                db.scheduledTaskDao().insert(
                    ChatScheduledTask("first", first, "Morning task", "Morning prompt", "daily 08:00", "Asia/Shanghai", false, null)
                )
                db.scheduledTaskDao().insert(
                    ChatScheduledTask("second", second, "Evening task", "Evening prompt", "daily 20:00", "Asia/Shanghai", false, null)
                )
                first to second
            }
            val chatId = mutableIntStateOf(firstChatId)
            val model = ChatTasksViewModel(store, ScheduledTaskAttentionStore(context))
            val input = TextFieldState()
            compose.setContent {
                Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.BottomCenter) {
                    WithConversationTaskHeader(chatId.intValue, model) { header ->
                        ChatComposer(inputState = input, availableTextSkills = emptyList(), taskHeader = header)
                    }
                }
            }
            compose.waitUntil(5000) { compose.onAllNodesWithText("Morning task").fetchSemanticsNodes().isNotEmpty() }
            val header = compose.onNodeWithText("Morning task")
            val field = compose.onNode(hasSetTextAction())
            compose.onNodeWithText("Morning prompt").assertDoesNotExist()
            header.performTouchInput { click() }
            field.assertIsNotFocused()
            header.performTouchInput { click() }

            field.performTouchInput { click() }
            compose.waitUntil(5000) { isKeyboardVisible() }
            field.performTextReplacement("Draft")
            header.performTouchInput { click() }
            compose.onNodeWithText("Morning prompt").assertExists()
            field.assertIsFocused()
            header.performTouchInput { click() }
            compose.onNodeWithText("Morning prompt").assertDoesNotExist()
            field.assertIsFocused()
            assertEquals("Draft", input.text.toString())
            assertTrue(isKeyboardVisible())

            header.performTouchInput { click() }
            compose.runOnIdle { chatId.intValue = secondChatId }
            compose.waitUntil(5000) { compose.onAllNodesWithText("Evening task").fetchSemanticsNodes().isNotEmpty() }
            header.assertDoesNotExist()
            compose.onNodeWithText("Morning prompt").assertDoesNotExist()
            compose.onNodeWithText("Evening prompt").assertDoesNotExist()

            runBlocking { store.delete(secondChatId, "second") }
            compose.waitUntil(5000) { compose.onAllNodesWithText("Evening task").fetchSemanticsNodes().isEmpty() }
            field.assertIsFocused()
        } finally {
            db.close()
        }
    }

    private fun isKeyboardVisible(): Boolean = compose.activity.window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
}
