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
internal data class LegacyBatch(
    val lastMessage: Int,
    val pending: List<LegacySource>,
    val completedChats: Int = 0,
    val completedNotes: Int = 0
)

internal data class LegacyProgress(
    val completedChats: Int,
    val totalChats: Int,
    val completedNotes: Int,
    val totalNotes: Int
) {
    val fraction: Float
        get() = (completedChats + completedNotes).toFloat() / (totalChats + totalNotes).coerceAtLeast(1)
}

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

    suspend fun run(
        owner: String,
        sources: LegacySources,
        onProgress: (LegacyProgress) -> Unit = {},
        upload: suspend (LegacyPart) -> Boolean
    ): LegacyResult = lock.withLock {
        val state = claimOrRead(owner)
        if (state.owner != owner) return@withLock LegacyResult()
        val batch = state.batch ?: sources.discover().also { save(Checkpoint(owner, it)) }
        if (batch.pending.isEmpty()) return@withLock LegacyResult()
        val pending = batch.pending.associateBy { it.id }.toMutableMap()
        var changed = false
        val remainingChats = pending.values.count { it.room != null }
        var progress = LegacyProgress(
            batch.completedChats,
            batch.completedChats + remainingChats,
            batch.completedNotes,
            batch.completedNotes + pending.size - remainingChats
        )
        fun checkpoint() {
            val updated = batch.copy(
                pending = pending.values.toList(),
                completedChats = progress.completedChats,
                completedNotes = progress.completedNotes
            )
            save(Checkpoint(owner, updated))
        }
        // Count a room once, after all of its parts have been acknowledged. A skipped
        // or already imported source is resolved; retryable failures stay outstanding.
        fun resolve(source: LegacySource) {
            pending.remove(source.id)
            progress = if (source.room == null) {
                progress.copy(completedNotes = progress.completedNotes + 1)
            } else {
                progress.copy(completedChats = progress.completedChats + 1)
            }
            onProgress(progress)
        }
        onProgress(progress)
        var processed = 0
        for (source in batch.pending) {
            try {
                currentCoroutineContext().ensureActive()
                val parts = sources.parts(source, batch.lastMessage)
                for (part in parts) {
                    if (part.part < source.next) continue
                    currentCoroutineContext().ensureActive()
                    if (upload(part)) changed = true
                    pending[source.id] = source.copy(next = part.part + 1)
                }
                resolve(source)
            } catch (cancel: CancellationException) {
                checkpoint()
                throw cancel
            } catch (error: CloudChatHttpException) {
                when {
                    error.code == "idempotency_conflict" -> resolve(source) // previous manual import
                    error.status == 401 || error.code == "account_changed" -> {
                        checkpoint()
                        throw error
                    }
                    error.status == 429 || error.status >= 500 -> break
                }
            } catch (_: java.io.IOException) {
                break // no network: do not attempt every remaining chat
            } catch (_: Exception) {
                // A malformed local source must not prevent unrelated chats from migrating.
                continue
            }
            if (++processed % 16 == 0) checkpoint()
        }
        checkpoint()
        LegacyResult(changed, pending.isNotEmpty())
    }
}
