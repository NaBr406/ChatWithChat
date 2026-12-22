package cn.nabr.chatwithchat.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.nabr.chatwithchat.data.database.entity.AccountSyncMaterializationIssue
import cn.nabr.chatwithchat.data.database.entity.AccountSyncOutbox
import cn.nabr.chatwithchat.data.database.entity.AccountSyncRemote
import cn.nabr.chatwithchat.data.database.entity.AccountSyncState
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountSyncDaoInstrumentedTest {
    private lateinit var database: ChatDatabaseV2

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), ChatDatabaseV2::class.java
        ).build()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun outboxAndCursor_areDurableAndConflictRowsAreRetained() = runBlocking {
        val dao = database.accountSyncDao()
        val account = "origin#account"
        val opId = UUID.randomUUID().toString()
        dao.enqueue(AccountSyncOutbox(opId, account, "thread", UUID.randomUUID().toString(), "upsert", null, "{}"))
        assertEquals(1, dao.pending(account).size)

        dao.markRetry(listOf(opId), "offline")
        assertEquals(1, dao.pending(account).single().attempts)
        dao.markConflict(opId, "{\"reason\":\"revision_conflict\"}", "revision_conflict")
        assertTrue(dao.pending(account).isEmpty())
        assertEquals(1, dao.conflicts(account).size)

        dao.applyPull(account, listOf(AccountSyncRemote(account, "thread", UUID.randomUUID().toString(), "7", 2, "upsert", "{}", "2026-12-21T00:00:00Z")), "7")
        assertEquals("7", dao.state(account)!!.cursor)
    }

    @Test
    fun materializationIssue_canBeExplicitlyIgnoredAndIsNotListedAsPending() = runBlocking {
        val dao = database.accountSyncDao()
        val account = "origin#account"
        val issue = AccountSyncMaterializationIssue(
            accountKey = account,
            resourceType = "attachment",
            resourceId = UUID.randomUUID().toString(),
            remoteSeq = "4",
            reason = "attachment_reference_requires_local_file_materialization",
            valueJson = "{\"fileId\":\"remote\"}"
        )
        dao.saveMaterializationIssue(issue)
        assertEquals(1, dao.materializationIssues(account).size)

        dao.resolveMaterializationIssue(account, issue.resourceType, issue.resourceId, issue.remoteSeq)

        assertTrue(dao.materializationIssues(account).isEmpty())
        assertTrue(dao.materializationIssue(account, issue.resourceType, issue.resourceId, issue.remoteSeq)!!.resolved)
    }

    @Test
    fun snapshotReplacement_clearsStaleRemoteRows() = runBlocking {
        val dao = database.accountSyncDao()
        val account = "origin#account"
        dao.saveRemote(AccountSyncRemote(account, "thread", UUID.randomUUID().toString(), "1", 1, "upsert", "{}", "2026-12-21T00:00:00Z"))
        dao.replaceSnapshot(account, emptyList(), "3")
        assertTrue(dao.remote(account, "thread").isEmpty())
        assertEquals("3", dao.state(account)!!.cursor)
    }
}
