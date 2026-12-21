package cn.nabr.chatwithchat.presentation.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import cn.nabr.chatwithchat.data.cloud.CloudChatEvent
import cn.nabr.chatwithchat.data.cloud.CloudChatHttpException
import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import cn.nabr.chatwithchat.data.cloud.CloudChatSnapshot
import cn.nabr.chatwithchat.data.cloud.CloudChatThread
import cn.nabr.chatwithchat.data.cloud.CloudToolEvent
import cn.nabr.chatwithchat.data.database.entity.ToolProgressStatus
import cn.nabr.chatwithchat.data.tool.ToolSource
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class CloudRunRecoveryTest {
    private val thread = CloudChatThread("00000000-0000-0000-0000-000000000001", "Conversation", 5)
    private val run = CloudChatRun(
        "00000000-0000-0000-0000-000000000002", "turn", "running", "question", "", 3, reasoning = "one"
    )

    @Test
    fun peerReattachesAtConfirmedCursorAndNeverReplaysTheInitialText() = runBlocking<Unit> {
        val cursors = mutableListOf<Int>()
        val visible = mutableListOf<CloudChatRun>()
        val approvals = mutableListOf<String>()
        var reads = 0
        val result = recoverCloudPeerRun(
            thread = thread,
            base = run,
            follow = { id, after, emit ->
                assertEquals(run.id, id)
                cursors.add(after)
                when (after) {
                    3 -> {
                        emit(CloudChatEvent(id, 4, "reasoning", buildJsonObject { put("text", " two") }))
                        throw IOException("connection closed")
                    }
                    5 -> {
                        emit(CloudChatEvent(id, 6, "delta", buildJsonObject { put("text", " B") }))
                        emit(CloudChatEvent(id, 7, "status", buildJsonObject {
                            put("status", "succeeded")
                            put("accountMemoryUsed", true)
                        }))
                    }
                    else -> error("Unexpected cursor")
                }
            },
            snapshot = { id ->
                assertEquals(thread.id, id)
                val saved = run.copy(reasoning = "one two", text = "A", lastSeq = 5)
                val current = if (++reads == 1) saved else saved.copy(status = "succeeded", lastSeq = 7, text = "A B")
                CloudChatSnapshot(thread.copy(revision = 6), listOf(current))
            },
            resumeApproval = { approvals.add("resume:$it") },
            onEvent = { approvals.add(it.type) },
            endApproval = { approvals.add("end:$it") },
            publish = { visible.add(it) }
        )
        assertEquals(listOf(3, 5), cursors)
        assertEquals(
            listOf(
                "resume:${run.id}", "reasoning", "end:${run.id}",
                "resume:${run.id}", "delta", "status", "end:${run.id}"
            ),
            approvals
        )
        assertEquals(listOf(4, 5, 6, 7), visible.map { it.lastSeq })
        assertEquals("one two", result.runs.single().reasoning)
        assertEquals("A B", result.runs.single().text)
        assertEquals(true, result.runs.single().accountMemoryUsed)
        assertFalse(result.runs.single().isStreaming)
    }

    @Test
    fun cancelledOrRevokedSubscriptionDoesNotRetry() {
        for (cause in listOf(CancellationException(), CloudChatHttpException(401))) {
            var follows = 0
            assertThrows(cause.javaClass) {
                runBlocking {
                    recoverCloudPeerRun(thread, run, { _, _, _ ->
                        follows++
                        throw cause
                    }, { error("Unexpected snapshot") }) { error("Unexpected update") }
                }
            }
            assertEquals(1, follows)
        }
    }

    @Test
    fun snapshotMustConfirmTheSameRunAndNeverGoBackwards() {
        val terminal = run.copy(status = "succeeded")
        listOf(
            terminal.copy(lastSeq = 2),
            terminal.copy(input = "different"),
            terminal.copy(id = "other"),
            terminal.copy(clientTurnId = "other"),
            terminal.copy(modelConfigId = "other"),
            terminal.copy(status = "running")
        ).forEach { changed ->
            assertThrows(IOException::class.java) { changed.withLiveDetails(terminal) }
        }
    }

    @Test
    fun toolUpdatesStayAtFirstOffsetAndUnfinishedCallsStopAtTerminal() {
        val waiting = CloudToolEvent("A", "search", "waiting", thoughtOffset = 1)
        val running = CloudToolEvent("B", "search", "running", thoughtOffset = 2)
        val active = run.copy(toolEvents = listOf(waiting, running))
        assertEquals(listOf(ToolProgressStatus.Waiting, ToolProgressStatus.Running), active.cloudToolProgress().map { it.status })
        val finished = active.copy(
            status = "interrupted",
            toolEvents = active.toolEvents + listOf(
                waiting.copy(status = "succeeded", result = "found", thoughtOffset = 3),
                CloudToolEvent("C", "search", "failed", "tool_budget_exceeded:internal", thoughtOffset = 3)
            )
        )
        val saved = finished.copy(toolEvents = finished.toolEvents.map { it.copy(thoughtOffset = null) })
        val cards = saved.withLiveDetails(finished).cloudToolProgress()
        assertEquals(listOf(1, 2, 3), cards.map { it.thoughtOffset })
        assertEquals(listOf(ToolProgressStatus.Finished, ToolProgressStatus.Interrupted, ToolProgressStatus.Failed), cards.map { it.status })
        assertTrue(cards.first().label.contains("found"))
        assertFalse(cards.last().label.contains("internal"))
        assertEquals(listOf(3, 3, 3), saved.cloudToolProgress().map { it.thoughtOffset })
    }

    @Test
    fun persistedOffsetsAndValidatedSourcesReachTheSharedCitationRenderer() {
        val source = ToolSource.PublicUrl("Article", "https://www.example.com/story")
        val done = CloudToolEvent(
            id = "A",
            name = "web_search",
            status = "succeeded",
            sources = listOf(source, source, ToolSource.PublicUrl("Unsafe", "javascript:void(0)")),
            thoughtOffset = 3
        )
        val saved = run.copy(
            reasoning = "查🌕之后",
            toolEvents = listOf(done, done.copy(id = "B", status = "failed", sources = listOf(source.copy(url = "https://other.org"))))
        )
        assertEquals("查🌕".length, saved.cloudToolProgress().first().thoughtOffset)
        val metadata = saved.cloudSources()
        assertTrue(metadata.all { it.sourceToolName == "web_search" && it.url == source.url })
        val citations = CitationSources.of(metadata)
        assertEquals("Article", citations.items.single().title)
        assertEquals(0, citations.indexOfUrl(source.url))
        assertNull(citations.indexOfUrl("https://other.org"))
    }

    @Test
    fun peerStopTargetIsStableAcrossDeltasButNeverCrossesAccountsThreadsOrRuns() {
        val state = MainCloudState(
            connected = true,
            selected = true,
            conversation = true,
            conversationId = thread.id,
            snapshotFresh = true,
            peerRunActive = true,
            runs = listOf(run)
        )
        val target = PeerRunTarget(state.accountEpoch, thread.id, run.id)
        assertEquals(target, state.peerStopTarget)
        assertEquals(target, state.copy(runs = listOf(run.copy(lastSeq = 4))).peerStopTarget)
        listOf(
            state.copy(accountEpoch = 1),
            state.copy(conversationId = "different"),
            state.copy(runs = listOf(run.copy(id = "different"))),
            state.copy(runs = listOf(run.copy(status = "succeeded"))),
            state.copy(runs = listOf(run, run.copy(id = "second"))),
            state.copy(connected = false),
            state.copy(selected = false),
            state.copy(busy = true),
            state.copy(unresolved = true),
            state.copy(snapshotFresh = false),
            state.copy(peerRunActive = false)
        ).forEach { assertFalse(target == it.peerStopTarget) }
    }

    @Test
    fun retryEditAndBranchShareTheSameGuard() {
        val ready = MainCloudState(richTurns = true, snapshotFresh = true)
        assertTrue(ready.canActOnCloudTurn)
        listOf(
            ready.copy(richTurns = false),
            ready.copy(busy = true),
            ready.copy(snapshotFresh = false),
            ready.copy(archived = true),
            ready.copy(peerRunActive = true),
            ready.copy(unresolved = true)
        ).forEach { assertFalse(it.canActOnCloudTurn) }
    }
}
