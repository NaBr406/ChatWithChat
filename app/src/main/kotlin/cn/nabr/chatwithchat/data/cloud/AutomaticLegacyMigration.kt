package cn.nabr.chatwithchat.data.cloud

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class LegacySource(val id: String, val room: Int? = null, val next: Int = 1)

@Serializable
internal data class LegacyBatch(val lastMessage: Int, val pending: List<LegacySource>)

internal interface LegacySources {
    suspend fun discover(): LegacyBatch
    suspend fun parts(source: LegacySource, lastMessage: Int): List<LegacyPart>
}

internal data class LegacyResult(val changed: Boolean = false, val pending: Boolean = false)

/** This marker travels with the local data, not the login cookie. A completed batch
 * never scans again: chats created after sign-in stay local. No raw text is persisted here. */
internal class AutomaticLegacyMigration(private val file: File) {
    @Serializable
    private data class Checkpoint(val owner: String, val batch: LegacyBatch? = null)

    private val lock = Mutex()

    private fun save(state: Checkpoint) {
        val temp = Files.createTempFile(file.parentFile!!.toPath(), ".legacy-", ".tmp")
        try {
            temp.toFile().outputStream().use { out ->
                out.write(Json.encodeToString(state).encodeToByteArray())
                out.fd.sync()
            }
            Files.move(temp, file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun claimOrRead(owner: String): Checkpoint {
        val path = file.toPath()
        return if (Files.notExists(path, NOFOLLOW_LINKS)) {
            Checkpoint(owner).also(::save)
        } else {
            check(Files.isRegularFile(path, NOFOLLOW_LINKS))
            Json.decodeFromString<Checkpoint>(file.readText())
        }
    }

    internal suspend fun claim(owner: String): Boolean = lock.withLock { claimOrRead(owner).owner == owner }

    suspend fun run(owner: String, sources: LegacySources, upload: suspend (LegacyPart) -> Boolean): LegacyResult = lock.withLock {
        val state = claimOrRead(owner)
        if (state.owner != owner) return@withLock LegacyResult()
        val batch = state.batch ?: sources.discover().also { save(Checkpoint(owner, it)) }
        if (batch.pending.isEmpty()) return@withLock LegacyResult()
        val pending = batch.pending.associateBy { it.id }.toMutableMap()
        var changed = false
        var completed = 0
        fun checkpoint() = save(Checkpoint(owner, batch.copy(pending = pending.values.toList())))
        for (source in batch.pending) {
            currentCoroutineContext().ensureActive()
            try {
                val parts = sources.parts(source, batch.lastMessage)
                for (part in parts) {
                    if (part.part < source.next) continue
                    currentCoroutineContext().ensureActive()
                    if (upload(part)) changed = true
                    pending[source.id] = source.copy(next = part.part + 1)
                }
                pending.remove(source.id)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: CloudChatHttpException) {
                when {
                    error.code == "idempotency_conflict" -> pending.remove(source.id) // previous manual import
                    error.status == 401 || error.code == "account_changed" -> throw error
                    error.status == 429 || error.status >= 500 -> break
                }
            } catch (_: java.io.IOException) {
                break // no network: do not attempt every remaining chat
            } catch (_: Exception) {
                // A malformed local source must not prevent unrelated chats from migrating.
                continue
            }
            if (++completed % 16 == 0) checkpoint()
        }
        checkpoint()
        LegacyResult(changed, pending.isNotEmpty())
    }
}
