package cn.nabr.chatwithchat.data.cloud

import android.content.Context
import androidx.room.withTransaction
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.memory.MarkdownMemoryCodec
import cn.nabr.chatwithchat.data.memory.MemoryFileStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface LegacyMigrationEntryPoint {
    fun legacySources(): RoomLegacySources
    fun accountConnections(): AccountConnections
    fun accountSyncDao(): cn.nabr.chatwithchat.data.database.dao.AccountSyncDao
    fun cloudThreadCacheDao(): cn.nabr.chatwithchat.data.database.dao.CloudThreadCacheDao
    fun accountSyncLocalRecorder(): AccountSyncLocalRecorder
    fun accountSyncMaterializer(): AccountSyncMaterializer
}

internal class RoomLegacySources @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val database: ChatDatabaseV2,
    private val files: MemoryFileStore,
    private val codec: MarkdownMemoryCodec
) : LegacySources {
    private var notes: Map<String, LegacyPreview>? = null

    private suspend fun activeNotes(): Map<String, LegacyPreview> {
        notes?.let { return it }
        val markdown = files.readExistingLongTermCorpus().getOrThrow().files.singleOrNull()?.bytes
            ?.decodeToString(throwOnInvalidSequence = true) ?: return emptyMap()
        val chats = database.chatRoomDao().getChatRooms().map { it.id }.toSet()
        val now = System.currentTimeMillis()
        return codec.parse(markdown).entries.asSequence().filter { it.migratable(now, chats) }
            .map { it.legacyNote() }.associateBy { it.source + it.snapshot }.also { notes = it }
    }

    override suspend fun discover(): LegacyBatch {
        val history = database.withTransaction {
            val rooms = database.chatRoomDao()
            LegacyBatch(rooms.lastLocalMessageId(), rooms.getChatRooms().asReversed().map {
                LegacySource(legacyDigest("room:${it.id}:${it.createdAt}"), it.id)
            })
        }
        return history.copy(pending = activeNotes().keys.map { LegacySource(it) } + history.pending)
    }

    override suspend fun parts(source: LegacySource, lastMessage: Int): List<LegacyPart> {
        val id = source.room
        if (id == null) {
            val note = activeNotes()[source.id] ?: return emptyList()
            return listOf(note.notePart(context.getString(R.string.legacy_note), System.currentTimeMillis()))
        }
        val chat = database.withTransaction {
            val room = database.chatRoomDao().getHistoryByIds(listOf(id)).singleOrNull() ?: return@withTransaction null
            if (legacyDigest("room:${room.id}:${room.createdAt}") != source.id) return@withTransaction null
            val transcript = LegacyTranscript(room)
            var offset = 0
            while (true) {
                val page = database.messageDao().getHistoryMessages(id, offset)
                if (page.isEmpty()) break
                page.filter { it.id <= lastMessage }.forEach(transcript::append)
                offset += page.size
            }
            transcript.finish()
        }
        return chat?.parts(context.getString(R.string.legacy_chat)).orEmpty()
    }
}
