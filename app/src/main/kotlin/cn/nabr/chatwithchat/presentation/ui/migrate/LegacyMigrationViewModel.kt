package cn.nabr.chatwithchat.presentation.ui.migrate

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.cloud.LegacyChat
import cn.nabr.chatwithchat.data.cloud.LegacyGrant
import cn.nabr.chatwithchat.data.cloud.LegacyPreview
import cn.nabr.chatwithchat.data.cloud.LegacyTranscript
import cn.nabr.chatwithchat.data.cloud.legacyNote
import cn.nabr.chatwithchat.data.cloud.migratable
import cn.nabr.chatwithchat.data.cloud.notePart
import cn.nabr.chatwithchat.data.database.ChatDatabaseV2
import cn.nabr.chatwithchat.data.memory.MarkdownMemoryCodec
import cn.nabr.chatwithchat.data.memory.MemoryFileStore
import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversationHost
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class LegacyConsent(val epoch: Long, val account: String, val memory: LegacyGrant?, val recallChats: Boolean)

internal data class LegacyState(
    val items: List<LegacyPreview> = emptyList(),
    val excluded: Int = 0,
    val loading: Boolean = false,
    val running: Boolean = false,
    val error: Boolean = false,
    val imported: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val completed: Int = 0,
    val total: Int = 0,
    val external: Boolean = false
)

@HiltViewModel
internal class LegacyMigrationViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val database: ChatDatabaseV2,
    private val files: MemoryFileStore
) : ViewModel() {
    val session = MainCloudConversationHost.forApplication(context)
    private val data = MutableStateFlow(LegacyState())
    val state = data.asStateFlow()
    private var document: Uri? = null
    private var work: Job? = null

    init {
        viewModelScope.launch {
            session.state.map { it.accountEpoch to it.connected }.distinctUntilChanged().collectLatest {
                work?.cancel()
                document = null
                data.value = LegacyState()
                if (it.second) load()
            }
        }
    }

    private suspend fun chat(id: Int): LegacyChat? = database.withTransaction {
        val room = database.chatRoomDao().getHistoryByIds(listOf(id)).singleOrNull() ?: return@withTransaction null
        val transcript = LegacyTranscript(room)
        var offset = 0
        while (true) {
            val page = database.messageDao().getHistoryMessages(id, offset)
            if (page.isEmpty()) break
            page.forEach(transcript::append)
            offset += page.size
        }
        transcript.finish()
    }

    private fun notes(uri: Uri?, chats: Set<Int>): Pair<List<LegacyPreview>, Int> {
        val codec = MarkdownMemoryCodec()
        val markdown = if (uri == null) {
            files.readExistingLongTermCorpus().getOrThrow().files.singleOrNull()?.bytes?.decodeToString(throwOnInvalidSequence = true)
                ?: return emptyList<LegacyPreview>() to 0
        } else {
            require(uri.scheme == "content")
            val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val n = stream.read(buffer)
                    if (n == -1) break
                    require(output.size() + n <= 8 * 1024 * 1024)
                    output.write(buffer, 0, n)
                }
                output.toByteArray()
            }
            bytes.decodeToString(throwOnInvalidSequence = true).also { require(codec.isValidLongTermDocument(it)) }
        }
        val parsed = codec.parse(markdown)
        val now = System.currentTimeMillis()
        val accepted = parsed.entries.filter { it.migratable(now, chats) }.map { it.legacyNote() }
        require(accepted.distinctBy { it.source }.size == accepted.size)
        return accepted to (parsed.entries.size + parsed.skippedEntries.size - accepted.size)
    }

    fun load(uri: Uri? = null) {
        if (data.value.running) return
        work?.cancel()
        document = uri
        data.value = LegacyState(loading = true, external = uri != null)
        work = viewModelScope.launch {
            try {
                data.value = withContext(Dispatchers.IO) {
                    val rooms = database.chatRoomDao().getChatRooms()
                    var unreadable = false
                    val chats = rooms.mapNotNull { room ->
                        try {
                            chat(room.id)?.preview
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            unreadable = true
                            null
                        }
                    }
                    val (notes, excluded) = try {
                        notes(uri, rooms.map { it.id }.toSet())
                    } catch (_: Exception) {
                        unreadable = true
                        emptyList<LegacyPreview>() to 0
                    }
                    LegacyState(
                        items = notes + chats,
                        excluded = excluded + rooms.size - chats.size,
                        external = uri != null,
                        error = unreadable
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                data.value = LegacyState(error = true)
            }
        }
    }

    fun migrate(selected: Set<String>, consent: LegacyConsent) {
        val before = data.value
        val items = before.items.filter { it.source in selected }
        if (before.running || before.loading || items.isEmpty() || session.migrationAccount(consent.epoch) != consent.account) return
        val uri = document
        data.value = LegacyState(items = before.items, excluded = before.excluded, external = before.external, running = true, total = items.size)
        work = viewModelScope.launch {
            try {
                val currentNotes = if (items.none { it.chatId == null }) emptySet() else withContext(Dispatchers.IO) {
                    try {
                        notes(uri, database.chatRoomDao().getChatRooms().map { it.id }.toSet()).first.toSet()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        emptySet()
                    }
                }
                for (item in items) {
                    try {
                        val parts = withContext(Dispatchers.IO) {
                            if (item.chatId == null) {
                                check(item in currentNotes)
                                listOf(item.notePart(context.getString(R.string.legacy_note), checkNotNull(consent.memory), System.currentTimeMillis()))
                            } else {
                                val current = checkNotNull(chat(item.chatId))
                                check(current.preview == item)
                                current.parts(context.getString(R.string.legacy_chat), if (consent.recallChats) checkNotNull(consent.memory) else null)
                            }
                        }
                        for (part in parts) {
                            val added = session.importLegacy(consent.epoch, consent.account, part)
                            val s = data.value
                            data.value = if (added) s.copy(imported = s.imported + 1) else s.copy(skipped = s.skipped + 1)
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        data.value = data.value.copy(failed = data.value.failed + 1)
                    }
                    data.value = data.value.copy(completed = data.value.completed + 1)
                }
                if (session.migrationAccount(consent.epoch) == consent.account) session.refreshThreadList()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                data.value = data.value.copy(error = true)
            } finally {
                if (work == coroutineContext[Job]) data.value = data.value.copy(running = false)
            }
        }
    }
}
