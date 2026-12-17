package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatTlsTrust
import java.nio.file.Files
import java.nio.file.Paths
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Test the actual original ChatViewModel's private cloud controller, not CloudLab. */
class MainCloudConversationWireTest {
    @Test fun originalMainControllerThroughSealedStage() = runBlocking<Unit> {
        val fixture = System.getenv("CWC_ORIGINAL_MAIN_WIRE_FIXTURE")
        assumeTrue("isolated synthetic stage required", fixture != null)
        val dir = Paths.get(checkNotNull(fixture))
        fun field(name:String) = Files.readAllBytes(dir.resolve(name)).toString(Charsets.UTF_8)
        val trust = CloudChatTlsTrust.parse(Files.readAllBytes(dir.resolve("leaf.pem")))
        val cloud = MainCloudConversation(this)
        suspend fun settled() = withTimeout(20_000) {
            delay(30)
            while (cloud.state.value.busy || cloud.state.value.generating) delay(20)
        }
        try {
            assertFalse(cloud.state.value.selected)
            assertFalse(cloud.send("合成文本不应默认上送"))
            cloud.selectCloud()
            cloud.connect(field("email"), field("password"), trust, "0".repeat(64))
            settled()
            assertFalse(cloud.state.value.connected)
            assertFalse(cloud.send("应先核对证书"))
            cloud.connect(field("email"), field("password"), trust, field("fingerprint"))
            settled()
            assertTrue(cloud.state.value.connected)
            assertFalse(cloud.send("必须明确新建，不能隐式上传旧聊天"))
            cloud.create()
            settled()
            assertTrue(cloud.state.value.conversation)
            assertEquals(false, cloud.state.value.memoryEnabled)
            val input = "合成原 App 主聊天验证 004.031400 λ"
            assertTrue(cloud.send(input))
            settled()
            val turn = cloud.state.value.runs.single()
            assertEquals(input, turn.input)
            assertEquals("succeeded", turn.status)
            assertEquals("合成 HTTPS 上游答复：连接成功。", turn.text)
            assertEquals("off", turn.memoryState)
            assertFalse(cloud.state.value.unresolved)
            cloud.changeMemory(true)
            settled()
            assertEquals(true, cloud.state.value.memoryEnabled)
            assertTrue(cloud.send("合成核验历史：橘色的灯塔。".repeat(210)))
            settled()
            assertTrue(cloud.send("请按已开启云记忆核对合成记录"))
            settled()
            assertEquals("observed", cloud.state.value.runs.last().memoryState)
            assertEquals("succeeded", cloud.state.value.runs.last().status)
            cloud.changeMemory(false)
            settled()
            assertEquals(false, cloud.state.value.memoryEnabled)
            val failed = "合成上游失败控制"
            assertTrue(cloud.send(failed))
            settled()
            val interrupted = cloud.state.value.runs.last()
            assertEquals(failed, interrupted.input)
            assertEquals("interrupted", interrupted.status)
            assertNotEquals("合成持久预览答复。", interrupted.text)
            assertTrue(cloud.state.value.selected)
            cloud.selectDirect()
            assertFalse(cloud.state.value.selected)
            assertFalse(cloud.send("直接模式绝不调用云"))
            cloud.disconnect()
            settled()
            assertNull(cloud.state.value.runs.firstOrNull())
            assertFalse(cloud.state.value.connected)
            assertFalse(cloud.state.value.conversation)
        } finally { cloud.close() }
    }
}
