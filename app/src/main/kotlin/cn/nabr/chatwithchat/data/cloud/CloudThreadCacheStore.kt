package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.dao.CloudThreadCacheDao
import cn.nabr.chatwithchat.data.database.dao.CloudThreadSnapshotCacheMeta
import cn.nabr.chatwithchat.data.database.entity.CloudThreadCacheEntity
import cn.nabr.chatwithchat.data.database.entity.CloudThreadSnapshotCacheEntity
import cn.nabr.chatwithchat.presentation.ui.chat.checkedMainCloudSnapshot
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.json.Json

internal interface CloudThreadCacheBackend {
    suspend fun listThreads(accountKeyHash: String): List<CloudThreadCacheEntity>
    suspend fun replaceThreads(accountKeyHash: String, threads: List<CloudThreadCacheEntity>)
    suspend fun upsertThread(thread: CloudThreadCacheEntity)
    suspend fun deleteThreadAndSnapshot(accountKeyHash: String, threadId: String)
    suspend fun readSnapshot(accountKeyHash: String, threadId: String): CloudThreadSnapshotCacheEntity?
    suspend fun upsertSnapshot(snapshot: CloudThreadSnapshotCacheEntity)
    suspend fun listSnapshotMeta(accountKeyHash: String): List<CloudThreadSnapshotCacheMeta>
    suspend fun deleteSnapshotsByIds(accountKeyHash: String, threadIds: List<String>)
    suspend fun clearAll()
}

internal class RoomCloudThreadCacheBackend(
    private val dao: CloudThreadCacheDao
) : CloudThreadCacheBackend {
    override suspend fun listThreads(accountKeyHash: String) = dao.listThreads(accountKeyHash)
    override suspend fun replaceThreads(accountKeyHash: String, threads: List<CloudThreadCacheEntity>) =
        dao.replaceThreads(accountKeyHash, threads)
    override suspend fun upsertThread(thread: CloudThreadCacheEntity) = dao.upsertThread(thread)
    override suspend fun deleteThreadAndSnapshot(accountKeyHash: String, threadId: String) =
        dao.deleteThreadAndSnapshot(accountKeyHash, threadId)
    override suspend fun readSnapshot(accountKeyHash: String, threadId: String) =
        dao.readSnapshot(accountKeyHash, threadId)
    override suspend fun upsertSnapshot(snapshot: CloudThreadSnapshotCacheEntity) = dao.upsertSnapshot(snapshot)
    override suspend fun listSnapshotMeta(accountKeyHash: String) = dao.listSnapshotMeta(accountKeyHash)
    override suspend fun deleteSnapshotsByIds(accountKeyHash: String, threadIds: List<String>) =
        dao.deleteSnapshotsByIds(accountKeyHash, threadIds)
    override suspend fun clearAll() = dao.clearAll()
}

private const val SNAPSHOT_WIRE_VERSION = 1
private const val SNAPSHOT_IV_BYTES = 12
private const val SNAPSHOT_GCM_TAG_BITS = 128

internal class CloudThreadCacheStore(
    private val backend: CloudThreadCacheBackend,
    private val keys: CloudSessionKeyStore = AndroidCloudSessionKeys("cwc.cloud.thread.cache.v1"),
    private val now: () -> Long = System::currentTimeMillis,
    private val maxCachedSnapshots: Int = DEFAULT_MAX_SNAPSHOTS,
    private val maxTotalSnapshotBytes: Int = DEFAULT_MAX_TOTAL_BYTES,
    private val maxSingleSnapshotBytes: Int = DEFAULT_MAX_SINGLE_BYTES
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun readThreads(profile: MainCloudProfile, accountScope: String): List<CloudChatThread> {
        if (!accountScope.matches(cloudAccountScopePattern)) return emptyList()
        val keyHash = accountKeyHash(profile, accountScope)
        return runCatching {
            backend.listThreads(keyHash).map { row ->
                CloudChatThread(
                    id = row.threadId,
                    title = row.title,
                    revision = row.revision,
                    archived = row.archived,
                    memoryEnabled = row.memoryEnabled,
                    temporary = false,
                    updatedAt = row.updatedAtMs.takeIf { it > 0L }
                )
            }
        }.getOrDefault(emptyList())
    }

    suspend fun writeThreads(profile: MainCloudProfile, accountScope: String, threads: List<CloudChatThread>) {
        if (!accountScope.matches(cloudAccountScopePattern)) return
        val keyHash = accountKeyHash(profile, accountScope)
        val timestamp = now()
        val persistable = threads.filterNot { it.temporary }.mapIndexed { index, thread ->
            CloudThreadCacheEntity(
                accountKeyHash = keyHash,
                threadId = thread.id,
                title = thread.title,
                revision = thread.revision,
                archived = thread.archived,
                memoryEnabled = thread.memoryEnabled,
                sortOrder = index,
                updatedAtMs = thread.updatedAt ?: 0L
            )
        }
        runCatching { backend.replaceThreads(keyHash, persistable) }
    }

    suspend fun upsertThread(profile: MainCloudProfile, accountScope: String, thread: CloudChatThread) {
        if (!accountScope.matches(cloudAccountScopePattern) || thread.temporary) return
        val keyHash = accountKeyHash(profile, accountScope)
        runCatching {
            val existing = backend.listThreads(keyHash)
            val currentOrder = existing.firstOrNull { it.threadId == thread.id }?.sortOrder ?: -1
            val entity = CloudThreadCacheEntity(
                accountKeyHash = keyHash,
                threadId = thread.id,
                title = thread.title,
                revision = thread.revision,
                archived = thread.archived,
                memoryEnabled = thread.memoryEnabled,
                sortOrder = if (currentOrder >= 0) currentOrder else 0,
                updatedAtMs = thread.updatedAt ?: 0L
            )
            backend.upsertThread(entity)
        }
    }

    suspend fun deleteThread(profile: MainCloudProfile, accountScope: String, threadId: String) {
        if (!accountScope.matches(cloudAccountScopePattern)) return
        val keyHash = accountKeyHash(profile, accountScope)
        runCatching { backend.deleteThreadAndSnapshot(keyHash, threadId) }
    }

    suspend fun readSnapshot(profile: MainCloudProfile, accountScope: String, threadId: String): CloudChatSnapshot? {
        if (!accountScope.matches(cloudAccountScopePattern)) return null
        val keyHash = accountKeyHash(profile, accountScope)
        val row = runCatching { backend.readSnapshot(keyHash, threadId) }.getOrNull() ?: return null
        val plain = decrypt(row.encryptedPayload, snapshotAad(profile, accountScope, threadId)) ?: return null
        return try {
            val decoded = json.decodeFromString(CloudChatSnapshot.serializer(), plain.decodeToString())
            if (decoded.thread.temporary) return null
            checkedMainCloudSnapshot(threadId, null, decoded)
        } catch (_: Exception) {
            null
        } finally {
            plain.fill(0)
        }
    }

    suspend fun writeSnapshot(profile: MainCloudProfile, accountScope: String, snapshot: CloudChatSnapshot): Boolean {
        if (!accountScope.matches(cloudAccountScopePattern)) return false
        if (snapshot.thread.temporary) return false
        val keyHash = accountKeyHash(profile, accountScope)
        val existing = runCatching { backend.readSnapshot(keyHash, snapshot.thread.id) }.getOrNull()
        if (existing != null && snapshot.thread.revision < existing.revision) return false
        val plain = json.encodeToString(CloudChatSnapshot.serializer(), snapshot).encodeToByteArray()
        val encrypted = try {
            if (plain.size > maxSingleSnapshotBytes) return false
            encrypt(plain, snapshotAad(profile, accountScope, snapshot.thread.id)) ?: return false
        } finally {
            plain.fill(0)
        }
        return runCatching {
            backend.upsertSnapshot(
                CloudThreadSnapshotCacheEntity(
                    accountKeyHash = keyHash,
                    threadId = snapshot.thread.id,
                    revision = snapshot.thread.revision,
                    encryptedPayload = encrypted,
                    payloadBytes = encrypted.size,
                    lastOpenedAtMs = now()
                )
            )
            pruneSnapshots(keyHash)
            true
        }.getOrDefault(false)
    }

    suspend fun clearAll(): Boolean {
        val clearedKey = runCatching { keys.clear() }.isSuccess
        val clearedRows = runCatching { backend.clearAll() }.isSuccess
        return clearedKey || clearedRows
    }

    private suspend fun pruneSnapshots(accountKeyHash: String) {
        val metas = backend.listSnapshotMeta(accountKeyHash)
        if (metas.isEmpty()) return
        val toEvict = mutableListOf<String>()
        var keptCount = 0
        var keptBytes = 0
        for (meta in metas) {
            val withinCount = keptCount < maxCachedSnapshots
            val withinBudget = keptBytes + meta.payloadBytes <= maxTotalSnapshotBytes
            if (keptCount == 0 || (withinCount && withinBudget)) {
                keptCount++
                keptBytes += meta.payloadBytes
            } else {
                toEvict.add(meta.threadId)
            }
        }
        if (toEvict.isNotEmpty()) {
            backend.deleteSnapshotsByIds(accountKeyHash, toEvict)
        }
    }

    private fun encrypt(plain: ByteArray, associatedData: ByteArray): ByteArray? = try {
        val key = keys.key(create = true) ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(associatedData)
        val iv = cipher.iv
        if (iv.size != SNAPSHOT_IV_BYTES) return null
        byteArrayOf(SNAPSHOT_WIRE_VERSION.toByte()) + iv + cipher.doFinal(plain)
    } catch (_: Exception) {
        null
    }

    private fun decrypt(wire: ByteArray, associatedData: ByteArray): ByteArray? {
        if (wire.size < 1 + SNAPSHOT_IV_BYTES + SNAPSHOT_GCM_TAG_BITS / 8 + 1 ||
            wire[0].toInt() != SNAPSHOT_WIRE_VERSION
        ) return null
        val key = runCatching { keys.key(create = false) }.getOrNull() ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(SNAPSHOT_GCM_TAG_BITS, wire, 1, SNAPSHOT_IV_BYTES))
                updateAAD(associatedData)
            }
            cipher.doFinal(wire, 1 + SNAPSHOT_IV_BYTES, wire.size - 1 - SNAPSHOT_IV_BYTES)
        } catch (_: Exception) {
            null
        }
    }

    private fun accountKeyHash(profile: MainCloudProfile, accountScope: String): String {
        val material = profile.origin.canonical + "\u0000" + (profile.trust?.fingerprint ?: "system") + "\u0000" + accountScope
        return MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun snapshotAad(profile: MainCloudProfile, accountScope: String, threadId: String): ByteArray =
        (
            "cwc.android.cloud.thread-snapshot.1\u0000" +
                profile.origin.canonical + "\u0000" +
                (profile.trust?.fingerprint ?: "system") + "\u0000" +
                accountScope + "\u0000" +
                threadId
            ).toByteArray(Charsets.US_ASCII)

    companion object {
        const val DEFAULT_MAX_SNAPSHOTS = 30
        const val DEFAULT_MAX_TOTAL_BYTES = 16 * 1024 * 1024
        const val DEFAULT_MAX_SINGLE_BYTES = 2 * 1024 * 1024
    }
}
