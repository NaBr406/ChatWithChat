package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.dao.AccountSyncDao
import cn.nabr.chatwithchat.data.database.entity.AccountSyncBinding
import cn.nabr.chatwithchat.data.database.entity.AccountSyncMaterializationIssue
import cn.nabr.chatwithchat.data.database.entity.AccountSyncOutbox
import cn.nabr.chatwithchat.data.database.entity.AccountSyncRemote
import cn.nabr.chatwithchat.data.database.entity.AccountSyncResourceBinding
import cn.nabr.chatwithchat.data.database.entity.AccountSyncState
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSyncStabilityTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun sameSyncedResourcePayload_ignoresRevisionAndServerOnlyFields() {
        val localThread = buildJsonObject {
            put("id", "thread-1")
            put("title", "Test Chat")
            put("revision", 2)
            put("archived", false)
        }
        val remoteThreadJson = """{"id":"thread-1","title":"Test Chat","revision":1,"archived":false}"""
        assertTrue(sameSyncedResourcePayload("thread", localThread, remoteThreadJson, json))

        val renamedThread = buildJsonObject {
            put("id", "thread-1")
            put("title", "Renamed")
            put("revision", 2)
            put("archived", false)
        }
        assertFalse(sameSyncedResourcePayload("thread", renamedThread, remoteThreadJson, json))

        val localMessage = buildJsonObject {
            put("id", "msg-1")
            put("threadId", "thread-1")
            put("input", "hello")
            put("text", "world")
            put("modelConfigId", "00000000-0000-4000-8000-000000000001")
            putJsonObject("detail") {
                put("reasoning", "thought")
            }
        }
        val remoteMessageJson = """{
            "id":"msg-1",
            "threadId":"thread-1",
            "turnGroupId":"00000000-0000-4000-8000-000000000099",
            "lastSeq":7,
            "input":"hello",
            "text":"world",
            "modelConfigId":"00000000-0000-4000-8000-000000000001",
            "detail":{"reasoning":"thought","toolEvents":[],"attachments":[]}
        }"""
        assertTrue(sameSyncedResourcePayload("message_version", localMessage, remoteMessageJson, json))
    }

    @Test
    fun isRemoteThreadArchived_parsesBooleanSafely() {
        assertTrue(isRemoteThreadArchived("""{"archived":true}""", json))
        assertFalse(isRemoteThreadArchived("""{"archived":false}""", json))
        assertFalse(isRemoteThreadArchived(null, json))
        assertFalse(isRemoteThreadArchived("not-json", json))
    }

    @Test
    fun synchronize_persistsAcceptedRemoteAndDeduplicatesConflictsPerResource() = runBlocking {
        val dao = InMemoryAccountSyncDao()
        val accountKey = "https://example.com#acct"
        val acceptedOp = AccountSyncOutbox(
            opId = "op-accept",
            accountKey = accountKey,
            resourceType = "thread",
            resourceId = "thread-ok",
            operation = "upsert",
            baseRevision = null,
            valueJson = """{"id":"thread-ok","title":"Local","revision":1,"archived":false}"""
        )
        val existingConflict = AccountSyncOutbox(
            opId = "op-old-conflict",
            accountKey = accountKey,
            resourceType = "thread",
            resourceId = "thread-conflict",
            operation = "upsert",
            baseRevision = 1,
            valueJson = """{"id":"thread-conflict","title":"Old","revision":2,"archived":false}""",
            conflictJson = """{"opId":"op-old-conflict","resourceType":"thread","resourceId":"thread-conflict","reason":"revision_conflict"}"""
        )
        val newConflictOp = AccountSyncOutbox(
            opId = "op-new-conflict",
            accountKey = accountKey,
            resourceType = "thread",
            resourceId = "thread-conflict",
            operation = "upsert",
            baseRevision = 1,
            valueJson = """{"id":"thread-conflict","title":"New","revision":2,"archived":false}"""
        )
        dao.enqueue(acceptedOp)
        dao.enqueue(existingConflict)
        dao.enqueue(newConflictOp)

        val transport = object : AccountSyncTransport {
            override suspend fun syncPull(after: String) = AccountSyncPullReply(
                changes = emptyList(),
                cursor = "5",
                hasMore = false
            )

            override suspend fun syncPush(operations: List<AccountSyncOperation>) = AccountSyncPushReply(
                accepted = listOf(
                    AccountSyncChange(
                        seq = "4",
                        opId = "op-accept",
                        resourceType = "thread",
                        resourceId = "thread-ok",
                        operation = "upsert",
                        revision = 1,
                        value = json.parseToJsonElement("""{"id":"thread-ok","title":"Local","revision":1,"archived":false}"""),
                        modifiedAt = "2026-12-24T00:00:00Z"
                    )
                ),
                conflicts = listOf(
                    AccountSyncConflict(
                        opId = "op-new-conflict",
                        resourceType = "thread",
                        resourceId = "thread-conflict",
                        reason = "revision_conflict",
                        current = null
                    )
                ),
                cursor = "5"
            )
        }

        AccountSyncEngine(dao, materializer = null).synchronize(accountKey, transport)

        val savedRemote = dao.remoteById(accountKey, "thread", "thread-ok")
        assertNotNull(savedRemote)
        assertEquals(1, savedRemote!!.revision)

        val conflicts = dao.conflicts(accountKey)
        assertEquals(1, conflicts.size)
        assertEquals("op-new-conflict", conflicts.single().opId)
    }

    private class InMemoryAccountSyncDao : AccountSyncDao() {
        private val bindings = mutableListOf<AccountSyncBinding>()
        private val resourceBindings = mutableListOf<AccountSyncResourceBinding>()
        private val states = mutableMapOf<String, AccountSyncState>()
        private val outboxRows = mutableListOf<AccountSyncOutbox>()
        private val remoteRows = mutableListOf<AccountSyncRemote>()
        private val issues = mutableListOf<AccountSyncMaterializationIssue>()

        override suspend fun binding(accountKey: String, localChatId: Int) =
            bindings.firstOrNull { it.accountKey == accountKey && it.localChatId == localChatId }

        override suspend fun bindingForResource(accountKey: String, resourceType: String, resourceId: String) =
            bindings.firstOrNull { it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId }

        override suspend fun saveBinding(binding: AccountSyncBinding) {
            bindings.removeAll { it.accountKey == binding.accountKey && it.localChatId == binding.localChatId }
            bindings.add(binding)
        }

        override suspend fun bindings(accountKey: String) = bindings.filter { it.accountKey == accountKey }

        override suspend fun deleteBindingForResource(accountKey: String, resourceType: String, resourceId: String) {
            bindings.removeAll { it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId }
        }

        override suspend fun deleteBindingForChat(accountKey: String, localChatId: Int) {
            bindings.removeAll { it.accountKey == accountKey && it.localChatId == localChatId }
        }

        override suspend fun saveResourceBinding(binding: AccountSyncResourceBinding) {
            resourceBindings.removeAll {
                it.accountKey == binding.accountKey && it.resourceType == binding.resourceType && it.resourceId == binding.resourceId
            }
            resourceBindings.add(binding)
        }

        override suspend fun resourceBinding(accountKey: String, resourceType: String, resourceId: String) =
            resourceBindings.firstOrNull {
                it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId
            }

        override suspend fun resourceBindingByLocalMessage(accountKey: String, resourceType: String, localMessageId: Int) =
            resourceBindings.firstOrNull {
                it.accountKey == accountKey && it.resourceType == resourceType && it.localMessageId == localMessageId
            }

        override suspend fun resourceBindingsForChat(accountKey: String, localChatId: Int) =
            resourceBindings.filter { it.accountKey == accountKey && it.localChatId == localChatId }

        override suspend fun deleteResourceBinding(accountKey: String, resourceType: String, resourceId: String) {
            resourceBindings.removeAll {
                it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId
            }
        }

        override suspend fun deleteResourceBindingsForChat(accountKey: String, localChatId: Int) {
            resourceBindings.removeAll { it.accountKey == accountKey && it.localChatId == localChatId }
        }

        override suspend fun state(accountKey: String) = states[accountKey]

        override suspend fun putState(state: AccountSyncState) {
            states[state.accountKey] = state
        }

        override suspend fun enqueue(operation: AccountSyncOutbox) {
            outboxRows.add(operation)
        }

        override suspend fun pending(accountKey: String, limit: Int) =
            outboxRows.filter { it.accountKey == accountKey && it.conflictJson == null }.take(limit)

        override suspend fun outboxForResource(accountKey: String, resourceType: String, resourceId: String) =
            outboxRows.filter { it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId }

        override suspend fun deletePendingForResource(accountKey: String, resourceType: String, resourceId: String) {
            outboxRows.removeAll {
                it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId && it.conflictJson == null
            }
        }

        override suspend fun deleteOutboxForResource(accountKey: String, resourceType: String, resourceId: String) {
            outboxRows.removeAll { it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId }
        }

        override suspend fun deleteOtherConflictsForResource(
            accountKey: String,
            resourceType: String,
            resourceId: String,
            keepOpId: String
        ) {
            outboxRows.removeAll {
                it.accountKey == accountKey &&
                    it.resourceType == resourceType &&
                    it.resourceId == resourceId &&
                    it.conflictJson != null &&
                    it.opId != keepOpId
            }
        }

        override suspend fun deleteAccepted(opIds: List<String>) {
            outboxRows.removeAll { it.opId in opIds }
        }

        override suspend fun markRetry(opIds: List<String>, error: String) {
            outboxRows.replaceAll { row ->
                if (row.opId in opIds) row.copy(attempts = row.attempts + 1, lastError = error) else row
            }
        }

        override suspend fun markConflict(opId: String, conflict: String, reason: String) {
            outboxRows.replaceAll { row ->
                if (row.opId == opId) row.copy(conflictJson = conflict, lastError = reason) else row
            }
        }

        override suspend fun saveRemote(change: AccountSyncRemote) {
            remoteRows.removeAll {
                it.accountKey == change.accountKey && it.resourceType == change.resourceType && it.resourceId == change.resourceId
            }
            remoteRows.add(change)
        }

        override suspend fun remoteById(accountKey: String, resourceType: String, resourceId: String) =
            remoteRows.firstOrNull {
                it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId
            }

        override suspend fun deleteRemoteById(accountKey: String, resourceType: String, resourceId: String) {
            remoteRows.removeAll {
                it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId
            }
        }

        override suspend fun remote(accountKey: String, resourceType: String) =
            remoteRows.filter { it.accountKey == accountKey && it.resourceType == resourceType }

        override suspend fun clearRemote(accountKey: String) {
            remoteRows.removeAll { it.accountKey == accountKey }
        }

        override suspend fun conflicts(accountKey: String) =
            outboxRows.filter { it.accountKey == accountKey && it.conflictJson != null }

        override suspend fun outbox(accountKey: String, opId: String) =
            outboxRows.firstOrNull { it.accountKey == accountKey && it.opId == opId }

        override suspend fun deleteOutbox(opId: String) {
            outboxRows.removeAll { it.opId == opId }
        }

        override suspend fun saveMaterializationIssue(issue: AccountSyncMaterializationIssue) {
            issues.removeAll {
                it.accountKey == issue.accountKey &&
                    it.resourceType == issue.resourceType &&
                    it.resourceId == issue.resourceId &&
                    it.remoteSeq == issue.remoteSeq
            }
            issues.add(issue)
        }

        override suspend fun materializationIssues(accountKey: String) =
            issues.filter { it.accountKey == accountKey && !it.resolved }

        override suspend fun materializationIssue(accountKey: String, resourceType: String, resourceId: String, remoteSeq: String) =
            issues.firstOrNull {
                it.accountKey == accountKey &&
                    it.resourceType == resourceType &&
                    it.resourceId == resourceId &&
                    it.remoteSeq == remoteSeq
            }

        override suspend fun resolveMaterializationIssue(accountKey: String, resourceType: String, resourceId: String, remoteSeq: String) {
            issues.replaceAll {
                if (it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId && it.remoteSeq == remoteSeq) {
                    it.copy(resolved = true)
                } else {
                    it
                }
            }
        }

        override suspend fun deleteMaterializationIssue(accountKey: String, resourceType: String, resourceId: String, remoteSeq: String) {
            issues.removeAll {
                it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId && it.remoteSeq == remoteSeq
            }
        }

        override suspend fun deleteMaterializationIssuesForResource(accountKey: String, resourceType: String, resourceId: String) {
            issues.removeAll { it.accountKey == accountKey && it.resourceType == resourceType && it.resourceId == resourceId }
        }

        override suspend fun deleteMaterializationIssuesByReasons(accountKey: String, reasons: List<String>) {
            issues.removeAll { it.accountKey == accountKey && it.reason in reasons }
        }
    }
}
