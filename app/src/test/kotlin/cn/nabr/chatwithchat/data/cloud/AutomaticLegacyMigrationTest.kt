package cn.nabr.chatwithchat.data.cloud

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AutomaticLegacyMigrationTest {
    @get:Rule val folder = TemporaryFolder()
    private val marker get() = File(folder.root, "batch")
    private val first = legacyDigest("https://one\naccount:A")
    private val second = legacyDigest("https://one\naccount:B")
    private val sources = object : LegacySources {
        var scans = 0
        var deleted = false
        override suspend fun discover(): LegacyBatch {
            scans++
            return LegacyBatch(50, listOf(LegacySource("note"), LegacySource("room", 7)))
        }
        override suspend fun parts(source: LegacySource, lastMessage: Int): List<LegacyPart> {
            assertEquals(50, lastMessage)
            if (source.room != null && deleted) return emptyList()
            return (1..if (source.room == null) 1 else 2).map {
                LegacyPart(if (source.room == null) "note" else "chat", legacyDigest(source.id), legacyDigest("body"),
                    it, "secret title", listOf(LegacyTurn("private text", "", 1, 2)), automatic = true)
            }
        }
    }

    @Test
    fun automaticBatchResumesWithoutRescanningOrTransferringOwnership() = runBlocking {
        val sent = mutableListOf<String>()
        val partial = AutomaticLegacyMigration(marker).run(first, sources) {
            if (it.part == 2) throw IOException("offline")
            assertTrue(Json.encodeToString(it).contains("\"automatic\":true"))
            sent.add(it.kind + it.part)
        }
        assertTrue(partial.pending)
        assertFalse(marker.readText().contains("private text") || marker.readText().contains("secret title"))
        for (wrong in listOf(second, legacyDigest("https://other\naccount:A"))) {
            AutomaticLegacyMigration(marker).run(wrong, sources) { error("wrong account") }
        }
        val complete = AutomaticLegacyMigration(marker).run(first, sources) { sent.add(it.kind + it.part) }
        assertFalse(complete.pending)
        assertEquals(listOf("note1", "chat1", "chat2"), sent)
        AutomaticLegacyMigration(marker).run(first, sources) { error("already imported") }
        assertEquals(1, sources.scans)
    }

    @Test
    fun cancellationDoesNotReleaseAccountClaimAndDeletedChatIsNotReplayed() = runBlocking {
        try {
            AutomaticLegacyMigration(marker).run(first, sources) { throw CancellationException() }
            error("expected cancellation")
        } catch (_: CancellationException) {
            // Sign out in flight.
        }
        val sent = mutableListOf<String>()
        AutomaticLegacyMigration(marker).run(second, sources) { sent.add(it.kind) }
        sources.deleted = true
        AutomaticLegacyMigration(marker).run(first, sources) { sent.add(it.kind) }
        assertEquals(listOf("note"), sent)
    }

    @Test
    fun emptyInstallDoesNotLaterUploadDirectChats() = runBlocking {
        val empty = object : LegacySources by sources {
            override suspend fun discover() = LegacyBatch(0, emptyList())
        }
        AutomaticLegacyMigration(marker).run(first, empty) { error("empty") }
        AutomaticLegacyMigration(marker).run(first, sources) { error("new local chat") }
        assertEquals(0, sources.scans)
    }
}
