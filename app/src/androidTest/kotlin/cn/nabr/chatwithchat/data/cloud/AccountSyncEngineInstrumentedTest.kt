package cn.nabr.chatwithchat.data.cloud

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.database.entity.AccountSyncBinding
import cn.nabr.chatwithchat.data.database.entity.AccountSyncMaterializationIssue
import cn.nabr.chatwithchat.data.database.entity.AccountSyncOutbox
import cn.nabr.chatwithchat.data.database.entity.AccountSyncRemote
import cn.nabr.chatwithchat.data.database.entity.AccountSyncResourceBinding
import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.schedule.ChatScheduledTask
import cn.nabr.chatwithchat.data.schedule.ChatTaskStore
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountSyncEngineInstrumentedTest {
    private lateinit var database: ChatDatabaseV2
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), ChatDatabaseV2::class.java
        ).build()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun synchronize_remoteScheduledTaskTombstone_materializesDeletionAndKeepsUnrelatedResources() = runBlocking {
        val accountKey = "origin#account"
        val deletedTaskId = UUID.randomUUID().toString()
        val keptTaskId = UUID.randomUUID().toString()
        val deletedResourceId = deletedTaskId
        val keptResourceId = keptTaskId
        val dao = database.accountSyncDao()
        val taskStore = ChatTaskStore(database, ApplicationProvider.getApplicationContext(), null)
        val chatId = database.chatRoomDao().addChatRoom(
            ChatRoomV2(title = "scheduled", enabledPlatform = emptyList())
        ).toInt()
        taskStore.applyMaterializedRemote(
            ChatScheduledTask(
                taskId = deletedTaskId,
                chatId = chatId,
                title = "delete me",
                prompt = "old prompt",
                schedule = "every 1 hour",
                zoneId = "UTC",
                enabled = false,
                nextRunAt = null
            )
        )
        taskStore.applyMaterializedRemote(
            ChatScheduledTask(
                taskId = keptTaskId,
                chatId = chatId,
                title = "keep me",
                prompt = "keep prompt",
                schedule = "every 1 hour",
                zoneId = "UTC",
                enabled = false,
                nextRunAt = null
            )
        )
        dao.saveBinding(AccountSyncBinding(accountKey, chatId, "scheduled_task", deletedResourceId))
        dao.saveResourceBinding(
            AccountSyncResourceBinding(accountKey, "scheduled_task", deletedResourceId, chatId, null)
        )
        dao.saveResourceBinding(
            AccountSyncResourceBinding(accountKey, "scheduled_task", keptResourceId, chatId, null)
        )
        dao.saveRemote(
            AccountSyncRemote(accountKey, "scheduled_task", deletedResourceId, "8", 2, "upsert", "{}", Instant.now().toString())
        )
        dao.saveRemote(
            AccountSyncRemote(accountKey, "scheduled_task", keptResourceId, "7", 1, "upsert", "{}", Instant.now().toString())
        )
        dao.saveMaterializationIssue(
            AccountSyncMaterializationIssue(accountKey, "scheduled_task", deletedResourceId, "8", "old_issue", null)
        )
        dao.enqueue(
            AccountSyncOutbox(UUID.randomUUID().toString(), accountKey, "scheduled_task", deletedResourceId, "upsert", 2, "{}")
        )
        dao.enqueue(
            AccountSyncOutbox(UUID.randomUUID().toString(), accountKey, "scheduled_task", keptResourceId, "upsert", 1, "{}")
        )

        val client = object : AccountSyncTransport {
            override suspend fun syncPull(after: String) = AccountSyncPullReply(
                changes = listOf(
                    AccountSyncChange(
                        seq = "9",
                        opId = "remote-delete",
                        resourceType = "scheduled_task",
                        resourceId = deletedResourceId,
                        operation = "delete",
                        revision = 3,
                        value = null,
                        modifiedAt = Instant.now().toString()
                    )
                ),
                cursor = "9"
            )

            override suspend fun syncPush(operations: List<AccountSyncOperation>) =
                AccountSyncPushReply(accepted = emptyList(), conflicts = emptyList(), cursor = "8")
        }

        AccountSyncEngine(
            dao,
            AccountSyncMaterializer(database, dao, database.messageDao(), taskStore)
        ).synchronize(accountKey, client)

        assertNull(database.scheduledTaskDao().get(deletedTaskId))
        assertEquals("keep me", database.scheduledTaskDao().get(keptTaskId)!!.title)
        assertNull(dao.bindingForResource(accountKey, "scheduled_task", deletedResourceId))
        assertNull(dao.resourceBinding(accountKey, "scheduled_task", deletedResourceId))
        assertNull(dao.remoteById(accountKey, "scheduled_task", deletedResourceId))
        assertNull(dao.materializationIssue(accountKey, "scheduled_task", deletedResourceId, "8"))
        assertTrue(dao.pending(accountKey).none { it.resourceType == "scheduled_task" && it.resourceId == deletedResourceId })
        assertEquals(1, dao.pending(accountKey).count { it.resourceId == keptResourceId })
        assertEquals(1, dao.remote(accountKey, "scheduled_task").count { it.resourceId == keptResourceId })
        assertEquals("9", dao.state(accountKey)!!.cursor)
    }

    @Test
    fun acceptRemoteCurrentNull_deletesThreadBindingsOutboxAndCachedRemote() = runBlocking {
        val accountKey = "origin#account"
        val threadId = "remote-thread"
        val otherThreadId = "other-thread"
        val chatId = database.chatRoomDao().addChatRoom(ChatRoomV2(title = "local", enabledPlatform = emptyList())).toInt()
        val otherChatId = database.chatRoomDao().addChatRoom(ChatRoomV2(title = "keep", enabledPlatform = emptyList())).toInt()
        val dao = database.accountSyncDao()
        dao.saveBinding(AccountSyncBinding(accountKey, chatId, "thread", threadId))
        dao.saveResourceBinding(AccountSyncResourceBinding(accountKey, "thread", threadId, localChatId = chatId))
        dao.saveRemote(AccountSyncRemote(accountKey, "thread", threadId, "10", 3, "upsert", "{\"title\":\"stale\"}", Instant.now().toString()))
        dao.saveMaterializationIssue(
            AccountSyncMaterializationIssue(accountKey, "thread", threadId, "10", "stale_issue", null)
        )
        val conflictOpId = enqueueConflict(dao, accountKey, "thread", threadId)
        dao.enqueue(AccountSyncOutbox(UUID.randomUUID().toString(), accountKey, "thread", threadId, "upsert", 3, "{}"))
        dao.enqueue(AccountSyncOutbox(UUID.randomUUID().toString(), accountKey, "thread", otherThreadId, "upsert", null, "{}"))

        val resolved = engine().resolveConflict(accountKey, conflictOpId, AccountSyncConflictResolution.ACCEPT_REMOTE)

        assertTrue(resolved)
        assertNull(database.chatRoomDao().getChatRoom(chatId))
        assertEquals("keep", database.chatRoomDao().getChatRoom(otherChatId)!!.title)
        assertNull(dao.bindingForResource(accountKey, "thread", threadId))
        assertNull(dao.resourceBinding(accountKey, "thread", threadId))
        assertNull(dao.remoteById(accountKey, "thread", threadId))
        assertNull(dao.materializationIssue(accountKey, "thread", threadId, "10"))
        assertTrue(dao.pending(accountKey).none { it.resourceType == "thread" && it.resourceId == threadId })
        assertTrue(dao.conflicts(accountKey).none { it.resourceType == "thread" && it.resourceId == threadId })
        assertEquals(1, dao.pending(accountKey).count { it.resourceId == otherThreadId })
    }

    @Test
    fun acceptRemoteCurrentNull_deletesMessageAndKeepsOtherResource() = runBlocking {
        val accountKey = "origin#account"
        val threadId = "remote-thread"
        val messageId = "remote-message"
        val otherMessageId = "other-message"
        val chatId = database.chatRoomDao().addChatRoom(ChatRoomV2(title = "local", enabledPlatform = emptyList())).toInt()
        val dao = database.accountSyncDao()
        dao.saveBinding(AccountSyncBinding(accountKey, chatId, "thread", threadId))
        val messageLocalId = database.messageDao().addMessage(
            MessageV2(chatId = chatId, content = "remote content", platformType = "cloud")
        ).toInt()
        val otherLocalId = database.messageDao().addMessage(
            MessageV2(chatId = chatId, content = "keep", platformType = "cloud")
        ).toInt()
        dao.saveResourceBinding(
            AccountSyncResourceBinding(accountKey, "message_version", messageId, chatId, messageLocalId)
        )
        dao.saveRemote(AccountSyncRemote(accountKey, "message_version", messageId, "20", 4, "upsert", "{}", Instant.now().toString()))
        val conflictOpId = enqueueConflict(dao, accountKey, "message_version", messageId)
        dao.enqueue(AccountSyncOutbox(UUID.randomUUID().toString(), accountKey, "message_version", messageId, "upsert", 4, "{}"))
        dao.enqueue(AccountSyncOutbox(UUID.randomUUID().toString(), accountKey, "message_version", otherMessageId, "upsert", null, "{}"))

        val resolved = engine().resolveConflict(accountKey, conflictOpId, AccountSyncConflictResolution.ACCEPT_REMOTE)

        assertTrue(resolved)
        assertNull(database.messageDao().getMessage(messageLocalId))
        assertFalse(database.messageDao().getMessage(otherLocalId) == null)
        assertEquals("local", database.chatRoomDao().getChatRoom(chatId)!!.title)
        assertNull(dao.resourceBinding(accountKey, "message_version", messageId))
        assertNull(dao.remoteById(accountKey, "message_version", messageId))
        assertTrue(dao.pending(accountKey).none { it.resourceType == "message_version" && it.resourceId == messageId })
        assertEquals(1, dao.pending(accountKey).count { it.resourceId == otherMessageId })
    }

    private suspend fun enqueueConflict(
        dao: cn.nabr.chatwithchat.data.database.dao.AccountSyncDao,
        accountKey: String,
        resourceType: String,
        resourceId: String
    ): String {
        val opId = UUID.randomUUID().toString()
        val conflict = AccountSyncConflict(opId, resourceType, resourceId, "revision_conflict", null)
        dao.enqueue(
            AccountSyncOutbox(
                opId = opId,
                accountKey = accountKey,
                resourceType = resourceType,
                resourceId = resourceId,
                operation = "upsert",
                baseRevision = 3,
                valueJson = "{}",
                conflictJson = json.encodeToString(AccountSyncConflict.serializer(), conflict)
            )
        )
        return opId
    }

    private fun engine(): AccountSyncEngine {
        val taskStore = ChatTaskStore(
            database,
            ApplicationProvider.getApplicationContext(),
            null
        )
        return AccountSyncEngine(
            database.accountSyncDao(),
            AccountSyncMaterializer(database, database.accountSyncDao(), database.messageDao(), taskStore)
        )
    }
}
