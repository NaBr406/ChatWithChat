package cn.nabr.chatwithchat.data.cloud

import java.io.IOException
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class CloudChatClientTest {
    private val id = "00000000-0000-0000-0000-000000000011"
    private val turn = "00000000-0000-0000-0000-000000000012"
    private val raw = "  样例 0.031400\n🟦  "
    private val draft = CloudChatDraft(turn, 3, raw)
    private val accepted = CloudChatStart(CloudChatRun(id, turn, "queued", raw, "", 1), 4)

    @Test fun scheduledTaskSelectionsRoundTripInRequestAndTaskResponse() {
        val skill = CloudScheduledSkillBinding(
            id = "00000000-0000-0000-0000-000000000031",
            digest = "a".repeat(64),
            index = 2,
            enabled = true
        )
        val toolRef = "00000000-0000-0000-0000-000000000041:7:3"
        val payload = cloudScheduledTaskSelectionPayload(listOf(toolRef), listOf(skill))
        assertEquals(kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(toolRef))), payload.getValue("mcpTools"))
        val encodedBinding = payload.getValue("skillBindings") as kotlinx.serialization.json.JsonArray
        assertEquals(1, encodedBinding.size)
        val bindingObject = encodedBinding.single() as kotlinx.serialization.json.JsonObject
        assertEquals(skill.id, bindingObject.getValue("id").let { (it as kotlinx.serialization.json.JsonPrimitive).content })
        assertEquals(skill.digest, bindingObject.getValue("digest").let { (it as kotlinx.serialization.json.JsonPrimitive).content })
        assertEquals(skill.index, bindingObject.getValue("index").let { (it as kotlinx.serialization.json.JsonPrimitive).content.toInt() })
        assertTrue(bindingObject.getValue("enabled").let { (it as kotlinx.serialization.json.JsonPrimitive).content.toBoolean() })

        val task = CloudScheduledTask(
            id = "task", owner = "owner", threadId = "thread", prompt = "do work", schedule = "@every 1h",
            timezone = "UTC", enabled = true, revision = 1, status = "enabled",
            mcpTools = listOf(toolRef), skillBindings = listOf(skill)
        )
        val encoded = kotlinx.serialization.json.Json.encodeToString(CloudScheduledTask.serializer(), task)
        val decoded = kotlinx.serialization.json.Json.decodeFromString(CloudScheduledTask.serializer(), encoded)
        assertEquals(task.mcpTools, decoded.mcpTools)
        assertEquals(task.skillBindings, decoded.skillBindings)
    }

    @Test fun cloudArchiveUsesServerCanonicalPayloadAndRejectsTampering() {
        val archive = makeCloudArchive(listOf(
            CloudArchiveThread(
                title = "迁移会话",
                runs = listOf(CloudArchiveRun("问题", "回答", "succeeded"))
            )
        ))
        assertEquals("cwc.account-archive.v1", archive.format)
        val encoded = encodeCloudArchiveText(archive)
        assertEquals(archive, parseCloudArchiveText(encoded))
        assertThrows(IOException::class.java) {
            parseCloudArchiveText(encoded.replace("回答", "篡改"))
        }
        val longInput = "x".repeat(4_001)
        assertEquals(
            "cwc.account-archive.v2",
            makeCloudArchive(listOf(CloudArchiveThread("long", listOf(CloudArchiveRun(longInput, "answer", "failed"))))).format
        )
    }

    @Test fun cloudArchiveFileRoundTripRejectsEmptyAndMalformedContent() {
        val archive = makeCloudArchive(listOf(
            CloudArchiveThread("文件导入", listOf(CloudArchiveRun("问题", "答案", "succeeded")))
        ))
        val fileText = encodeCloudArchiveText(archive)
        assertEquals(archive, parseCloudArchiveText(fileText))
        assertThrows(IOException::class.java) { parseCloudArchiveText("") }
        assertThrows(IOException::class.java) { parseCloudArchiveText("{\"format\":\"cwc.account-archive.v1\"}") }
    }

    @Test fun cloudArchiveMutationRequiresRevisionAndPreservesThreadIdentity() {
        val original = CloudChatThread(id, "fixture", 4, archived = false, temporary = false)
        val archived = original.copy(revision = 5, archived = true)
        assertEquals(archived, checkedArchiveChange(original, true, archived))
        assertEquals(original, checkedArchiveChange(original, false, original))
        for (bad in listOf(
            archived.copy(id = turn),
            archived.copy(revision = 4),
            archived.copy(title = "changed"),
            archived.copy(temporary = true),
            archived.copy(archived = false)
        )) assertThrows(IOException::class.java) { checkedArchiveChange(original, true, bad) }
    }

    @Test fun stableDraftAcknowledgementAndTerminalReplay() {
        assertEquals(accepted, checkedCloudStart(draft, accepted))
        val replay = accepted.copy(run = accepted.run.copy(status = "succeeded", text = "已完成", lastSeq = 5), revision = 8)
        assertEquals(replay, checkedCloudStart(draft, replay))
        for (bad in listOf(
            accepted.copy(revision = 3),
            accepted.copy(run = accepted.run.copy(clientTurnId = id)),
            accepted.copy(run = accepted.run.copy(input = raw.trim())),
            accepted.copy(run = accepted.run.copy(id = "wrong")),
            accepted.copy(run = accepted.run.copy(lastSeq = 0))
        )) assertThrows(IOException::class.java) { checkedCloudStart(draft, bad) }
    }


    @Test fun multiModelReceiptChecksEveryIndependentRunAndContinuationSource() {
        val models = listOf("00000000-0000-0000-0000-000000000021", "00000000-0000-0000-0000-000000000022")
        val source = "00000000-0000-0000-0000-000000000023"
        val multiDraft = draft.copy(modelConfigIds = models, sourceRunId = source)
        val runs = models.mapIndexed { index, model ->
            CloudChatRun("00000000-0000-0000-0000-00000000003${index + 1}", turn,
                if (index == 0) "queued" else "failed", raw, "", 1, modelConfigId = model)
        }
        val receipt = CloudChatStart(revision = 4, runs = runs, turnGroupId = source)
        assertEquals(runs, checkedCloudStart(multiDraft, receipt).acceptedRuns)
        assertThrows(IOException::class.java) { checkedCloudStart(multiDraft, receipt.copy(runs = runs.dropLast(1))) }
        assertThrows(IOException::class.java) { checkedCloudStart(multiDraft, receipt.copy(runs = runs + runs.first())) }
        assertThrows(IOException::class.java) { checkedCloudStart(multiDraft, receipt.copy(turnGroupId = "bad")) }
    }

    @Test fun memoryConsentRequiresExactThreadFlagAndCasVersion() {
        val original = CloudChatThread(id, "fixture", 4, memoryEnabled = false)
        val enabled = original.copy(revision = 5, memoryEnabled = true)
        assertEquals(enabled, checkedMemoryChange(original, true, enabled))
        assertEquals(enabled, checkedMemoryChange(enabled, true, enabled))
        for (bad in listOf(
            enabled.copy(id = turn), enabled.copy(revision = 4), enabled.copy(revision = 6),
            enabled.copy(memoryEnabled = null), enabled.copy(memoryEnabled = false), enabled.copy(archived = true)
        )) assertThrows(IOException::class.java) { checkedMemoryChange(original, true, bad) }
        assertThrows(IOException::class.java) { checkedMemoryChange(original.copy(memoryEnabled = null), true, enabled) }
    }

    @Test fun titleRenameRequiresExactTitleAndCasVersion() {
        val original = CloudChatThread(id, "old title", 2, temporary = false)
        val renamed = original.copy(title = "new title", revision = 3)
        assertEquals(renamed, checkedTitleChange(original, "  new title  ", renamed))
        for (bad in listOf(
            renamed.copy(id = turn),
            renamed.copy(title = "old title"),
            renamed.copy(revision = 2),
            renamed.copy(revision = 4),
            renamed.copy(archived = true),
            renamed.copy(temporary = true)
        )) assertThrows(IOException::class.java) { checkedTitleChange(original, "new title", bad) }
        assertThrows(IOException::class.java) { checkedTitleChange(original.copy(archived = true), "new title", renamed) }
    }

    @Test fun resumeAndCancellationKeepPartialTextAndMemoryDecision() {
        val buffer = Buffer().writeUtf8(
            "id: 2\ndata: {\"runId\":\"$id\",\"seq\":2,\"type\":\"status\",\"payload\":{\"status\":\"running\",\"memoryState\":\"recent\"}}\n\n" +
                "id: 3\ndata: {\"runId\":\"$id\",\"seq\":3,\"type\":\"delta\",\"payload\":{\"text\":\"一段\"}}\n\n"
        )
        var run = accepted.run
        readCloudChatEvents(buffer, id, 1) { run = run.applyEvent(it) }
        assertEquals("一段", run.text)
        assertEquals("recent", run.memoryState)
        val cancelled = run.copy(status = "cancelled", lastSeq = 4, memoryState = null)
        assertEquals("recent", run.applyCancellation(cancelled).memoryState)
        assertEquals("一段", run.applyCancellation(cancelled).text)
        assertThrows(IOException::class.java) {
            readCloudChatEvents(Buffer().writeUtf8(
                "id: 5\ndata: {\"runId\":\"$id\",\"seq\":5,\"type\":\"delta\",\"payload\":{\"text\":\"跳号\"}}\n\n"
            ), id, 3) { fail("missing events may not be delivered") }
        }
    }
}
