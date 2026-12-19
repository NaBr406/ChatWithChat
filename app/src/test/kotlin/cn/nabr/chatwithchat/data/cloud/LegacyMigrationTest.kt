package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import cn.nabr.chatwithchat.data.database.entity.MessageV2
import cn.nabr.chatwithchat.data.memory.MarkdownMemoryEntry
import cn.nabr.chatwithchat.data.memory.MemoryRecallState
import cn.nabr.chatwithchat.data.memory.MemorySensitivity
import cn.nabr.chatwithchat.data.memory.MemorySource
import cn.nabr.chatwithchat.data.memory.MemoryValidity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyMigrationTest {
    private val room = ChatRoomV2(42, "A", listOf("p"), 1000, 1001)
    private fun row(text: String, model: String? = null) = MessageV2(
        chatId = room.id, content = text, thoughts = "never upload", platformType = model, createdAt = 1001
    )

    @Test
    fun multiAnswerAndIncompleteTurnsPreserveVisibleText() {
        val source = LegacyTranscript(room)
        listOf(row("one"), row("a", "provider1"), row("b", "provider2"), row(""), row("orphan", "provider1"), row("two"))
            .forEach(source::append)
        val part = source.finish()!!.parts("chat", null).single()
        assertEquals(listOf("one", "", "two"), part.turns.map { it.input })
        assertEquals("[1]\na\n\n[2]\nb", part.turns.first().text)
        assertTrue(part.turns.zipWithNext().all { (a, b) -> a.at < a.end && a.end < b.at })
        val wire = Json.encodeToString(part)
        assertFalse(wire.contains("provider1") || wire.contains("never upload") || wire.contains("grant"))
    }

    @Test
    fun stableSourceAndFrozenSnapshotAcrossVolumes() {
        fun build(last: String): List<LegacyPart> {
            val source = LegacyTranscript(room)
            repeat(120) { source.append(row("turn $it")) }
            source.append(row(last))
            return source.finish()!!.parts("chat", null)
        }
        val original = build("last")
        assertEquals(listOf(50, 50, 21), original.map { it.turns.size })
        assertEquals(original, build("last"))
        val changed = build("changed")
        assertEquals(changed.last().source, original.first().source)
        assertFalse(changed.first().snapshot == original.first().snapshot)
    }

    @Test
    fun bytesNotCharactersControlChunking() {
        val source = LegacyTranscript(room)
        repeat(3) { source.append(row("忆".repeat(200000))) }
        val parts = source.finish()!!.parts("chat", null)
        assertEquals(3, parts.size)
        assertTrue(parts.all { Json.encodeToString(it).encodeToByteArray().size < 1024 * 1024 })
    }

    @Test
    fun skipDeletedStalePrivateOrInferredFacts() {
        val note = MarkdownMemoryEntry("key", "preference", "preference", MemorySensitivity.NORMAL,
            MemorySource.USER_CONFIRMED, chatId = 42, updatedAt = 1000)
        val now = 1_800_000_000_000L
        assertTrue(note.migratable(now, setOf(42)))
        assertFalse(note.migratable(now, emptySet()))
        listOf(
            note.copy(sensitivity = MemorySensitivity.PRIVATE), note.copy(validity = MemoryValidity.OBSOLETE),
            note.copy(supersededBy = "next"), note.copy(recallState = MemoryRecallState.MAINTENANCE_ONLY),
            note.copy(source = MemorySource.ASSISTANT_INFERRED), note.copy(refreshAfterDays = 1)
        ).forEach { assertFalse(it.migratable(now, setOf(42))) }
    }
}
