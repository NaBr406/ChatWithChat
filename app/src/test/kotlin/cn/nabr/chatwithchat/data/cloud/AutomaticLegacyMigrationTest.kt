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
    fun progressCountsWholeChatsAndSurvivesRetryWithoutRescanning() = runBlocking {
        val progress = mutableListOf<LegacyProgress>()
        val start = LegacyProgress(0, 1, 0, 1)
        val notesDone = LegacyProgress(0, 1, 1, 1)
        val done = LegacyProgress(1, 1, 1, 1)
        val partial = AutomaticLegacyMigration(marker).run(first, sources, progress::add) {
            if (it.part == 2) throw IOException("offline")
            false // The server already has this part.
        }
        assertTrue(partial.pending)
        assertEquals(listOf(start, notesDone), progress)
        assertEquals(0.5f, notesDone.fraction, 0f)
        progress.clear()
        AutomaticLegacyMigration(marker).run(second, sources, progress::add) { error("wrong account") }
        assertTrue(progress.isEmpty())
        AutomaticLegacyMigration(marker).run(first, sources, progress::add) {
            assertEquals(2, it.part)
            true
        }
        assertEquals(listOf(notesDone, done), progress)
        assertEquals(1f, done.fraction, 0f)
        assertEquals(1, sources.scans)
        progress.clear()
        AutomaticLegacyMigration(marker).run(first, sources, progress::add) { error("already imported") }
        assertTrue(progress.isEmpty())
    }

    @Test
    fun oldCheckpointCountsOnlyRemainingWorkAndFailuresStayPending() = runBlocking {
        marker.writeText(
            """{"owner":"$first","batch":{"lastMessage":50,"pending":[{"id":"note"},{"id":"room","room":7,"next":2}]}}"""
        )
        val progress = mutableListOf<LegacyProgress>()
        val result = AutomaticLegacyMigration(marker).run(first, sources, progress::add) {
            if (it.kind == "note") throw CloudChatHttpException(400)
            assertEquals(2, it.part)
            true
        }
        assertTrue(result.pending)
        assertEquals(listOf(LegacyProgress(0, 1, 0, 1), LegacyProgress(1, 1, 0, 1)), progress)
        assertEquals(0, sources.scans)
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
