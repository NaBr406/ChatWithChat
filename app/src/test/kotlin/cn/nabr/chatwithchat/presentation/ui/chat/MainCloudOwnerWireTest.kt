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

class MainCloudOwnerWireTest {
    @Test fun ownerOriginsAndStreams() = runBlocking {
        val fixture=System.getenv("CWC_M37_OWNER_WIRE_FIXTURE")
        assumeTrue(fixture!=null)
        val root=Paths.get(requireNotNull(fixture))
        fun field(key:String)=Files.readAllBytes(root.resolve(key)).toString(Charsets.UTF_8)
        fun MainCloudConversation.profile(lane:String) {
            val trust=CloudChatTlsTrust.parse(Files.readAllBytes(root.resolve(lane+".pem")))
            assertTrue(configureOrigin(field(lane+"-origin"),trust,trust.fingerprint))
        }
        suspend fun MainCloudConversation.settled()=withTimeout(20_000){
            delay(40)
            while(state.value.busy||state.value.generating)delay(20)
        }
        suspend fun MainCloudConversation.login(lane:String){
            connect(field(lane+"-email"),field(lane+"-pass"));settled()
        }
        suspend fun MainCloudConversation.sendChecked(lane:String,text:String) {
            assertTrue(send(text));settled()
            with(state.value.runs.last()) {
                assertEquals("succeeded",status)
                assertEquals("合成 "+lane+" 流式结果。",this.text)
            }
        }
        val view=MainCloudConversation(this)
        val peer=MainCloudConversation(this)
        try {
            for(c in listOf(view,peer)){ c.selectCloud();c.profile("A");c.login("A");assertTrue(c.state.value.note,c.state.value.connected) }
            assertEquals(false,view.state.value.memoryAvailable)
            view.create();view.settled()
            val idA=checkNotNull(view.state.value.conversationId)
            assertNull(view.state.value.memoryEnabled)
            view.changeMemory(true);view.settled()
            assertNull(view.state.value.memoryEnabled)
            view.sendChecked("A","安卓原入口合成 A")
            val runA=view.state.value.runs.single()
            peer.refreshThreadList();peer.settled();peer.openThread(idA);peer.settled()
            assertEquals(runA.id,peer.state.value.runs.single().id)
            assertEquals(runA.input,peer.state.value.runs.single().input)
            view.profile("B")
            assertFalse(view.state.value.connected);assertTrue(view.state.value.runs.isEmpty())
            assertNull(view.state.value.conversationId);assertFalse(view.send("不发送旧站草稿"))
            view.login("A");assertFalse(view.state.value.connected)
            view.login("B");assertTrue(view.state.value.connected)
            view.refreshThreadList();view.settled()
            assertTrue(view.state.value.threads.none{it.id==idA})
            view.create();view.settled()
            assertNotEquals(idA,view.state.value.conversationId)
            view.sendChecked("B","安卓原入口合成 B")
            peer.refreshOpenedThread();peer.settled()
            assertEquals(runA.id,peer.state.value.runs.single().id)
            view.deleteOpenedThread();view.settled()
            assertNull(view.state.value.conversationId)
            view.disconnect();view.settled()
            assertFalse(view.state.value.connected)
        } finally {peer.close();view.close()}
    }
}
