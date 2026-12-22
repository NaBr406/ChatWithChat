package cn.nabr.chatwithchat.data.schedule

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.tool.ChatTaskAction
import cn.nabr.chatwithchat.data.tool.ChatTaskToolProvider
import cn.nabr.chatwithchat.data.tool.ToolCall
import cn.nabr.chatwithchat.data.tool.ToolExecutionContextFactory
import cn.nabr.chatwithchat.data.tool.ToolLoopConfig
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatTaskInstrumentedTest {
    @get:Rule
    val migration = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), ChatDatabaseV2::class.java)

    @Test
    fun upgradeKeepsConversations() {
        val name = "scheduled-migration"
        migration.createDatabase(name, 30).use {
            it.execSQL("INSERT INTO chats_v2 VALUES (7, 'existing room', '', 10, 20)")
        }
        migration.runMigrationsAndValidate(name, 31, true).use {
            it.query("SELECT title FROM chats_v2 WHERE chat_id=7").use { rows ->
                assertTrue(rows.moveToFirst())
                assertEquals("existing room", rows.getString(0))
            }
        }
    }

    @Test
    fun restoreMarksClaimedOccurrenceInterruptedWhenWorkManagerLostTheJob() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ChatDatabaseV2::class.java).build()
        try {
            val chatId = db.chatRoomDao().addChatRoom(ChatRoomV2(title = "recovery", enabledPlatform = emptyList())).toInt()
            val taskId = "recovery-${UUID.randomUUID()}"
            val due = Instant.now().epochSecond - 2
            db.scheduledTaskDao().insert(
                ChatScheduledTask(taskId, chatId, "Recovery", "Prompt", "interval 60", "UTC", true, due)
            )
            val store = ChatTaskStore(db, context)
            assertNotNull(store.claim(taskId, due))

            val recovered = store.restorePendingWork()

            assertEquals(listOf(taskId), recovered.map { it.taskId })
            assertEquals(ChatTaskStore.STATUS_INTERRUPTED, store.get(taskId)?.lastStatus)
            assertEquals(1, db.scheduledTaskRunDao().observe(taskId).first().size)
            assertEquals(ChatTaskStore.STATUS_INTERRUPTED, db.scheduledTaskRunDao().observe(taskId).first().single().status)
        } finally {
            db.close()
        }
    }

    @Test
    fun editPromptIsScopedAndRunningOccurrenceCommitsOnlyOnce() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ChatDatabaseV2::class.java).build()
        try {
            val chatId = db.chatRoomDao().addChatRoom(ChatRoomV2(title = "test", enabledPlatform = emptyList())).toInt()
            val store = ChatTaskStore(db, context)
            suspend fun call(action: ChatTaskAction, room: Int, vararg fields: Pair<String, String>): String {
                val provider = ChatTaskToolProvider(action, store)
                val args = buildJsonObject { fields.forEach { (k, v) -> put(k, v) } }
                val call = ToolCall(UUID.randomUUID().toString(), action.toolName, args.toString())
                assertNotNull(provider.approvalArgumentSummary(call))
                return provider.execute(call, ToolLoopConfig.Default, ToolExecutionContextFactory().create(call, chatId = room).getOrThrow()).content
            }
            val result = call(ChatTaskAction.CREATE, chatId, "title" to "Daily", "prompt" to "First instructions", "schedule" to "daily 08:00")
            val id = Json.parseToJsonElement(result).jsonObject.getValue("taskId").jsonPrimitive.content
            val due = requireNotNull(store.get(id)?.nextRunAt)
            assertTrue(call(ChatTaskAction.LIST, chatId).contains("First instructions"))
            assertFalse(call(ChatTaskAction.LIST, chatId + 1).contains(id))
            assertTrue(runCatching { call(ChatTaskAction.UPDATE, chatId + 1, "taskId" to id, "prompt" to "foreign") }.isFailure)
            call(ChatTaskAction.UPDATE, chatId, "taskId" to id, "prompt" to "Revised instructions")
            val task = requireNotNull(store.claim(id, due))
            assertEquals("Revised instructions", task.prompt)
            assertEquals("daily 08:00", task.schedule)
            assertEquals(null, store.claim(id, due))
            val pair = listOf(
                MessageV2(chatId = chatId, platformType = null, content = task.prompt),
                MessageV2(chatId = chatId, platformType = "test-model", content = "Answer")
            )
            assertTrue(store.finish(id, due, "已完成", pair))
            assertFalse(store.finish(id, due, "已完成", pair))
            assertEquals(pair.map { it.content }, db.messageDao().loadMessages(chatId).map { it.content })
            assertTrue(requireNotNull(store.get(id)?.nextRunAt) > due)
            store.update(chatId, id, enabled = false)
            assertEquals(null, store.get(id)?.nextRunAt)
            store.update(chatId, id, enabled = true)
            assertNotNull(store.get(id)?.nextRunAt)
            db.chatRoomDao().deleteChatRooms(*db.chatRoomDao().getChatRooms().toTypedArray())
            val detached = requireNotNull(store.get(id))
            assertEquals(null, detached.chatId)
            assertFalse(detached.enabled)
            assertEquals(null, detached.nextRunAt)
            store.delete(null, id)
            assertEquals(null, store.get(id))
        } finally {
            db.close()
        }
    }
}
