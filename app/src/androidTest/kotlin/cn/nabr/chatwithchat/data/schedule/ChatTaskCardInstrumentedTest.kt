package cn.nabr.chatwithchat.data.schedule

import android.content.Context
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.presentation.ui.chat.ChatTasksViewModel
import cn.nabr.chatwithchat.presentation.ui.chat.ConversationTaskCards
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChatTaskCardInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun editingPromptOnCardKeepsItsSchedule() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ChatDatabaseV2::class.java).build()
        try {
            val store = ChatTaskStore(db, context)
            val chatId = runBlocking { db.chatRoomDao().addChatRoom(ChatRoomV2(title = "Room", enabledPlatform = emptyList())).toInt() }
            val task = runBlocking { store.create(chatId, UUID.randomUUID().toString(), "Daily briefing", "First prompt", "daily 08:00") }
            val model = ChatTasksViewModel(store)
            compose.setContent { ConversationTaskCards(chatId, model) }
            compose.waitUntil(5000) { compose.onAllNodesWithText(task.title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(task.title).performClick()
            compose.onNodeWithText(context.getString(R.string.edit)).performClick()
            compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("Only open-source projects")
            compose.onNodeWithText(context.getString(R.string.save)).performClick()
            compose.waitUntil(5000) { runBlocking { store.get(task.taskId)?.prompt == "Only open-source projects" } }
            assertEquals(task.nextRunAt, runBlocking { store.get(task.taskId)?.nextRunAt })
        } finally {
            db.close()
        }
    }
}
