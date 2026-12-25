package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.dao.CloudThreadSnapshotCacheMeta
import cn.nabr.chatwithchat.data.database.entity.CloudThreadCacheEntity
import cn.nabr.chatwithchat.data.database.entity.CloudThreadSnapshotCacheEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal class InMemoryCloudThreadCacheBackend : CloudThreadCacheBackend {
    private val threads = mutableMapOf<Pair<String, String>, CloudThreadCacheEntity>()
    private val snapshots = mutableMapOf<Pair<String, String>, CloudThreadSnapshotCacheEntity>()

    override suspend fun listThreads(accountKeyHash: String): List<CloudThreadCacheEntity> =
        threads.values.filter { it.accountKeyHash == accountKeyHash }.sortedBy { it.sortOrder }

    override suspend fun replaceThreads(accountKeyHash: String, threads: List<CloudThreadCacheEntity>) {
        this.threads.keys.removeAll { it.first == accountKeyHash }
        threads.forEach { this.threads[it.accountKeyHash to it.threadId] = it }
    }

    override suspend fun upsertThread(thread: CloudThreadCacheEntity) {
        threads[thread.accountKeyHash to thread.threadId] = thread
    }

    override suspend fun deleteThreadAndSnapshot(accountKeyHash: String, threadId: String) {
        threads.remove(accountKeyHash to threadId)
        snapshots.remove(accountKeyHash to threadId)
    }

    override suspend fun readSnapshot(accountKeyHash: String, threadId: String): CloudThreadSnapshotCacheEntity? =
        snapshots[accountKeyHash to threadId]

    override suspend fun upsertSnapshot(snapshot: CloudThreadSnapshotCacheEntity) {
        snapshots[snapshot.accountKeyHash to snapshot.threadId] = snapshot
    }

    override suspend fun listSnapshotMeta(accountKeyHash: String): List<CloudThreadSnapshotCacheMeta> =
        snapshots.values.filter { it.accountKeyHash == accountKeyHash }
            .sortedByDescending { it.lastOpenedAtMs }
            .map { CloudThreadSnapshotCacheMeta(it.threadId, it.payloadBytes, it.lastOpenedAtMs) }

    override suspend fun deleteSnapshotsByIds(accountKeyHash: String, threadIds: List<String>) {
        threadIds.forEach { snapshots.remove(accountKeyHash to it) }
    }

    override suspend fun clearAll() {
        threads.clear()
        snapshots.clear()
    }
}

class CloudThreadCacheStoreTest {
    private val origin = CloudChatOrigin.parse("https://account.example.invalid:8443")
    private val profile = MainCloudProfile(origin)
    private val accountA = "account:user-a"
    private val accountB = "account:user-b"

    private fun threadId(n: Int) = "00000000-0000-4000-8000-%012d".format(n)
    private fun runId(n: Int) = "10000000-0000-4000-8000-%012d".format(n)

    private fun snapshot(id: String, revision: Int, text: String, temporary: Boolean = false): CloudChatSnapshot =
        CloudChatSnapshot(
            thread = CloudChatThread(id = id, title = "Thread $revision", revision = revision, temporary = temporary),
            runs = listOf(
                CloudChatRun(
                    id = runId(revision),
                    clientTurnId = "turn_$revision",
                    status = "succeeded",
                    input = "Hello $revision",
                    text = text,
                    lastSeq = 2
                )
            )
        )

    @Test
    fun temporaryThreadsAndSnapshotsAreNeverPersisted() = runBlocking {
        val backend = InMemoryCloudThreadCacheBackend()
        val store = CloudThreadCacheStore(backend, InMemorySessionKeys())
        val normal = CloudChatThread(threadId(1), "Normal", 1, temporary = false)
        val temp = CloudChatThread(threadId(2), "Temporary", 1, temporary = true)

        store.writeThreads(profile, accountA, listOf(normal, temp))
        assertEquals(listOf(normal), store.readThreads(profile, accountA))

        assertFalse(store.writeSnapshot(profile, accountA, snapshot(threadId(2), 1, "secret", temporary = true)))
        assertNull(store.readSnapshot(profile, accountA, threadId(2)))
    }

    @Test
    fun snapshotIsAccountIsolatedMonotonicAndPrunedByLru() = runBlocking {
        val backend = InMemoryCloudThreadCacheBackend()
        var clock = 100L
        val store = CloudThreadCacheStore(
            backend = backend,
            keys = InMemorySessionKeys(),
            now = { ++clock },
            maxCachedSnapshots = 2
        )

        val snap1 = snapshot(threadId(1), 2, "Answer v2")
        assertTrue(store.writeSnapshot(profile, accountA, snap1))
        assertEquals(snap1, store.readSnapshot(profile, accountA, threadId(1)))
        assertNull(store.readSnapshot(profile, accountB, threadId(1)))

        // Stale revision must not overwrite newer snapshot.
        assertFalse(store.writeSnapshot(profile, accountA, snapshot(threadId(1), 1, "Stale v1")))
        assertEquals("Answer v2", store.readSnapshot(profile, accountA, threadId(1))?.runs?.single()?.text)

        // LRU keeps 2 most recently opened snapshots (thread 2 and thread 3 evict thread 1).
        assertTrue(store.writeSnapshot(profile, accountA, snapshot(threadId(2), 1, "Second")))
        assertTrue(store.writeSnapshot(profile, accountA, snapshot(threadId(3), 1, "Third")))
        assertNull(store.readSnapshot(profile, accountA, threadId(1)))
        assertNotNull(store.readSnapshot(profile, accountA, threadId(2)))
        assertNotNull(store.readSnapshot(profile, accountA, threadId(3)))

        store.deleteThread(profile, accountA, threadId(2))
        assertNull(store.readSnapshot(profile, accountA, threadId(2)))

        assertTrue(store.clearAll())
        assertNull(store.readSnapshot(profile, accountA, threadId(3)))
    }
}
