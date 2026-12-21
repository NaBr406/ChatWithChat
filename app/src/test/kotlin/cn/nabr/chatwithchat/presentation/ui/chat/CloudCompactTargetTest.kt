package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import cn.nabr.chatwithchat.data.cloud.CloudChatThread
import cn.nabr.chatwithchat.data.cloud.CloudCompactReceipt
import cn.nabr.chatwithchat.data.cloud.CloudCompactRequest
import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.cloud.DEVICE_BASE
import java.io.IOException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CloudCompactTargetTest {
    private val model = CloudModelRef("model", "Example", "example-chat", 3, "https://provider.example.com/v1")
    private val thread = CloudChatThread("thread", "Conversation", 7)
    private val run = CloudChatRun("r1", "turn1", "succeeded", "question", "reply", 4, modelConfigId = model.id)
    private val ready = MainCloudState(
        accountEpoch = 3,
        selected = true,
        connected = true,
        conversation = true,
        conversationId = thread.id,
        snapshotFresh = true,
        richTurns = true,
        contextCheckpoints = true,
        cloudModels = listOf(model),
        cloudModelId = model.id,
        threads = listOf(thread),
        runs = listOf(run, run.copy(id = "r2", clientTurnId = "turn2"))
    )

    @Test
    fun manualActionRequiresSupportedModelAndAtLeastTwoCompleteTurns() {
        val target = CloudCompactTarget(ready.accountEpoch, thread.id, thread.revision, model)
        assertEquals(target, ready.compactTarget())
        assertEquals(
            target,
            ready.copy(runs = listOf(run.copy(modelConfigId = null), run.copy(id = "r2", clientTurnId = "turn2", modelConfigId = null))).compactTarget()
        )
        val local = model.copy(baseUrl = DEVICE_BASE)
        assertEquals(local, ready.copy(deviceCompaction = true, cloudModels = listOf(local)).compactTarget()?.model)
        assertNotEquals(target, ready.copy(accountEpoch = 4).compactTarget())
        assertNotEquals(target, ready.copy(threads = listOf(thread.copy(revision = 8))).compactTarget())
        assertNotEquals(target, ready.copy(cloudModels = listOf(model.copy(revision = 4))).compactTarget())
        listOf(
            ready.copy(contextCheckpoints = false),
            ready.copy(connected = false),
            ready.copy(cloudModels = listOf(model.copy(baseUrl = DEVICE_BASE))),
            ready.copy(runs = listOf(run)),
            ready.copy(runs = listOf(run, run.copy(status = "interrupted"))),
            ready.copy(archived = true),
            ready.copy(snapshotFresh = false),
            ready.copy(busy = true),
            ready.copy(unresolved = true),
            ready.copy(peerRunActive = true),
            ready.copy(deleteUnconfirmed = true)
        ).forEach { assertNull(it.compactTarget()) }
    }

    @Test
    fun requestHasNoChatContentAndReceiptMustMatchSelection() {
        val request = Json.encodeToString(CloudCompactRequest(thread.revision, model.id))
        assertEquals("""{"expectedRevision":7,"modelConfigId":"model"}""", request)
        val receipt = Json.decodeFromString<CloudCompactReceipt>(
            """{"threadId":"thread","revision":7,"modelConfigId":"model","covered":1}"""
        )
        assertEquals(1, receipt.checkedCount(thread, model.id))
        assertEquals(0, receipt.copy(covered = 0).checkedCount(thread, model.id))
        listOf(
            receipt.copy(threadId = "other"),
            receipt.copy(revision = 6),
            receipt.copy(modelConfigId = "other"),
            receipt.copy(covered = -1)
        ).forEach { assertThrows(IOException::class.java) { it.checkedCount(thread, model.id) } }
    }
}
