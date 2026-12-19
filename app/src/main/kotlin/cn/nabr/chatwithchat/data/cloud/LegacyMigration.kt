package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.database.entity.effectiveContent
import cn.nabr.chatwithchat.data.memory.MarkdownMemoryEntry
import cn.nabr.chatwithchat.data.memory.MemoryFreshnessPolicy
import cn.nabr.chatwithchat.data.memory.MemoryRecallState
import cn.nabr.chatwithchat.data.memory.MemorySensitivity
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class LegacyGrant(val revision: Int, val modelId: String, val modelRevision: Int)

@Serializable
internal data class LegacyTurn(val input: String, val text: String, val at: Long, val end: Long)

@Serializable
internal data class LegacyPart(
    val kind: String,
    val source: String,
    val snapshot: String,
    val part: Int,
    val title: String,
    val turns: List<LegacyTurn>,
    val grant: LegacyGrant? = null
)

@Serializable
internal data class LegacyReceipt(val imported: Boolean)

internal data class LegacyPreview(
    val source: String,
    val snapshot: String,
    val label: String,
    val chatId: Int?,
    val count: Int
)

private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.encodeToByteArray()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal fun MarkdownMemoryEntry.migratable(now: Long, existingChats: Set<Int>): Boolean =
    text.isNotBlank() && sensitivity == MemorySensitivity.NORMAL && supersededBy == null &&
        recallState in setOf(MemoryRecallState.CORE, MemoryRecallState.QUERY) &&
        (chatId == null || chatId in existingChats) && MemoryFreshnessPolicy.allowsQuery(this, now) &&
        MemoryFreshnessPolicy.allowsCore(this, now)

internal fun MarkdownMemoryEntry.legacyNote(): LegacyPreview =
    LegacyPreview(digest("note:$id"), digest(text), text, null, 1)

internal fun LegacyPreview.notePart(title: String, grant: LegacyGrant, now: Long): LegacyPart {
    require(chatId == null)
    return LegacyPart("note", source, snapshot, 1, title, listOf(LegacyTurn(label, "", now, now + 1)), grant)
}

// Room stores seconds. Preserve that clock and break ties by the existing (created_at, message_id) order.
// Each user message starts a turn, including empty attachment-only questions. Never attach their
// answers to the previous question. Only the currently visible revision is portable.
internal class LegacyTranscript(private val room: ChatRoomV2) {
    private val turns = mutableListOf<LegacyTurn>()
    private var input = ""
    private val answers = mutableListOf<String>()
    private var start = 0L
    private var end = 0L

    fun append(message: MessageV2) {
        require(message.chatId == room.id)
        val at = message.createdAt * 1000L
        if (message.platformType == null) flush()
        if (start == 0L) start = maxOf(at, end + 1)
        val text = message.effectiveContent()
        if (message.platformType == null) {
            input = text
        } else if (text.isNotBlank()) {
            answers.add(text)
        }
        end = maxOf(start + 1, at)
    }

    private fun flush() {
        if (input.isNotBlank() || answers.isNotEmpty()) {
            val response = if (answers.size <= 1) answers.firstOrNull().orEmpty() else
                answers.mapIndexed { i, reply -> "[${i + 1}]\n$reply" }.joinToString("\n\n")
            turns.add(LegacyTurn(input, response, start, end))
        }
        input = ""
        answers.clear()
        start = 0L
    }

    fun finish(): LegacyChat? {
        flush()
        if (turns.isEmpty()) return null
        val source = digest("room:${room.id}:${room.createdAt}")
        val snapshot = digest(turns.joinToString(":") { digest(Json.encodeToString(it)) })
        return LegacyChat(LegacyPreview(source, snapshot, room.title, room.id, turns.size), turns)
    }
}

internal class LegacyChat(val preview: LegacyPreview, private val turns: List<LegacyTurn>) {
    fun parts(fallback: String, grant: LegacyGrant?): List<LegacyPart> {
        // Existing Android snapshot UI shows 50 turns. Keep every volume independently readable
        // and leave room in the 1 MiB request for the title, grant and envelope.
        val groups = mutableListOf<MutableList<LegacyTurn>>()
        var bytes = 0
        for (turn in turns) {
            val size = Json.encodeToString(turn).encodeToByteArray().size + 1
            require(size <= PART_BYTES)
            if (groups.isEmpty() || groups.last().size == 50 || bytes + size > PART_BYTES) {
                groups.add(mutableListOf())
                bytes = 0
            }
            groups.last().add(turn)
            bytes += size
        }
        val title = preview.label.ifBlank { fallback }.take(200).dropLastWhile { it.isHighSurrogate() }
        return groups.mapIndexed { i, chunk ->
            val name = if (groups.size == 1) title else "$title (${i + 1}/${groups.size})"
            LegacyPart("chat", preview.source, preview.snapshot, i + 1, name, chunk, grant)
        }
    }

    private companion object {
        const val PART_BYTES = 1024 * 1024 - 4096
    }
}
