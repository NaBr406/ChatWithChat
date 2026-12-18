package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatClient
import cn.nabr.chatwithchat.data.cloud.CloudChatHttpException
import cn.nabr.chatwithchat.data.cloud.CloudChatTlsTrust
import java.nio.file.Files
import java.nio.file.Paths
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class MainCloudCrossDeviceWireTest {
    @Test fun independentLoginsRefreshReopenAndRevokeAfterRealPgRestart() = runBlocking<Unit> {
        val path=System.getenv("CWC_M36_WIRE_FIXTURE")
        assumeTrue("isolated owner stage required",path!=null)
        val root=Paths.get(checkNotNull(path))
        fun field(key:String)=Files.readAllBytes(root.resolve(key)).toString(Charsets.UTF_8)
        val trust=CloudChatTlsTrust.parse(Files.readAllBytes(root.resolve("leaf.pem")))
        suspend fun MainCloudConversation.settled()=withTimeout(20_000){
            delay(35)
            while(state.value.busy||state.value.generating)delay(20)
        }
        suspend fun MainCloudConversation.login(principal:String){
            selectCloud()
            connect(field("email"+principal),field("password"+principal),trust,field("fingerprint"))
            settled()
            assertTrue(state.value.connected)
        }
        suspend fun MainCloudConversation.openListed(id:String){
            refreshThreadList();settled()
            assertTrue(state.value.threads.any{it.id==id})
            openThread(id);settled()
            assertEquals(id,state.value.conversationId)
        }
        suspend fun MainCloudConversation.newThread():String{
            create();settled()
            return checkNotNull(state.value.conversationId)
        }
        suspend fun MainCloudConversation.ask(input:String){
            assertTrue(send(input));settled()
            assertEquals("succeeded",state.value.runs.last().status)
        }
        val a=MainCloudConversation(this)
        val peer=MainCloudConversation(this)
        val b=MainCloudConversation(this)
        val dest=MainCloudConversation(this)
        try {
            assertFalse(a.state.value.selected)
            assertFalse(a.send("合成草稿不应默认上送"))
            a.login("A");peer.login("A");b.login("B")
            val source=a.newThread()
            assertEquals(false,a.state.value.memoryEnabled)
            a.changeMemory(true);a.settled()
            assertEquals(true,a.state.value.memoryEnabled)
            val orange="合成用户确认：灯塔颜色为橘色。"
            a.ask(orange)
            val original=a.state.value.runs.single()

            peer.openListed(source)
            assertEquals(listOf(original.id to orange),peer.state.value.runs.map{it.id to it.input})
            b.refreshThreadList();b.settled()
            assertTrue(b.state.value.threads.none{it.id==source})
            b.openThread(source);b.settled()
            assertNull(b.state.value.conversationId)
            val actualB=CloudChatClient.signInPrivateAccount(field("emailB"),field("passwordB"),trust,field("fingerprint"))
            try {
                val denied=runCatching{actualB.getThread(source)}.exceptionOrNull() as? CloudChatHttpException
                assertEquals(404,denied?.status)
            } finally {actualB.signOut()}
            val other=b.newThread()
            b.ask("只有账号 B 拥有这段合成历史")
            a.refreshThreadList();a.settled()
            assertTrue(a.state.value.threads.none{it.id==other})
            a.disconnect();a.settled()
            assertTrue(a.state.value.threads.isEmpty())
            assertTrue(a.state.value.runs.isEmpty())
            assertNull(a.state.value.conversationId)
            a.login("A");a.openListed(source)
            assertEquals(original.id,a.state.value.runs.single().id)

            dest.login("A")
            val target=dest.newThread()
            dest.changeMemory(true);dest.settled()
            dest.loadContinuation();dest.settled()
            assertTrue(dest.state.value.selectionKnown)
            assertNull(dest.state.value.memorySelection)
            dest.discoverSources();dest.settled()
            val sourceRef=checkNotNull(dest.state.value.sourceRefs).single{
                it.threadId==source&&it.runId==original.id&&it.role=="user"}
            dest.inspectSource(sourceRef);dest.settled()
            assertEquals(orange,dest.state.value.sourceQuote?.text)
            dest.grantContinuation(sourceRef);dest.settled()
            val consent=checkNotNull(dest.state.value.memorySelection)
            assertEquals(source,consent.sourceThreadId)
            val question="灯塔的最终颜色是什么？"
            dest.askContinuation(question);dest.settled()
            assertEquals("灯塔的最终颜色是橘色。",dest.state.value.continuationAnswer?.answer)
            assertTrue(dest.state.value.runs.isEmpty())
            val blue="合成用户确认：灯塔颜色为蓝色。"
            peer.ask(blue)
            peer.ask("合成用户：请提出另一个颜色建议。")
            assertEquals("合成助手建议：把灯塔改成红色。",peer.state.value.runs.last().text)
            val correction=peer.state.value.runs.first{it.input==blue}
            a.refreshOpenedThread();a.settled()
            assertEquals(correction.id,a.state.value.runs.first{it.input==blue}.id)
            dest.askContinuation(question);dest.settled()
            assertEquals("灯塔的最终颜色是蓝色。",dest.state.value.continuationAnswer?.answer)
            assertEquals(correction.id,dest.state.value.continuationAnswer?.source?.runId)
            assertEquals("user",dest.state.value.continuationAnswer?.source?.role)
            assertTrue(dest.state.value.runs.isEmpty())

            Files.write(root.resolve("restart-request"),"go".toByteArray())
            withTimeout(12_000){while(!Files.exists(root.resolve("stage-stopped")))delay(50)}
            a.refreshOpenedThread();a.settled()
            assertFalse(a.state.value.snapshotFresh)
            assertFalse(a.state.value.note.contains("已删除"))
            assertFalse(a.state.value.note.contains("不可访问"))
            assertFalse(a.send("不使用陈旧版本直接发送"))
            for(client in listOf(a,peer,b,dest)){client.disconnect();client.settled()}
            Files.write(root.resolve("restart-resume"),"go".toByteArray())
            withTimeout(12_000){while(!Files.exists(root.resolve("restart-ready")))delay(50)}

            dest.login("A");dest.openListed(target)
            dest.loadContinuation();dest.settled()
            assertEquals(consent,dest.state.value.memorySelection)
            dest.askContinuation(question);dest.settled()
            assertEquals(correction.id,dest.state.value.continuationAnswer?.source?.runId)
            dest.revokeContinuation();dest.settled()
            assertTrue(dest.state.value.selectionKnown)
            assertNull(dest.state.value.memorySelection)
            assertNull(dest.state.value.continuationAnswer)
            dest.discoverSources();dest.settled()
            val correctionRef=checkNotNull(dest.state.value.sourceRefs).single{
                it.threadId==source&&it.runId==correction.id&&it.role=="user"}
            dest.inspectSource(correctionRef);dest.settled()
            dest.grantContinuation(correctionRef);dest.settled()
            assertNotEquals(consent,checkNotNull(dest.state.value.memorySelection))
            dest.askContinuation(question);dest.settled()
            assertEquals(correction.id,dest.state.value.continuationAnswer?.source?.runId)
            peer.login("A");peer.openListed(source)
            peer.changeMemory(false);peer.settled()
            dest.askContinuation(question);dest.settled()
            assertNull(dest.state.value.continuationAnswer)
            dest.loadContinuation();dest.settled()
            assertTrue(dest.state.value.selectionKnown)
            assertNull(dest.state.value.memorySelection)
            peer.deleteOpenedThread();peer.settled()
            assertNull(peer.state.value.conversationId)
            peer.refreshThreadList();peer.settled()
            assertTrue(peer.state.value.threads.none{it.id==source})
            assertTrue(dest.state.value.runs.isEmpty())
            b.login("B");b.refreshThreadList();b.settled()
            assertTrue(b.state.value.threads.any{it.id==other})
            assertTrue(b.state.value.threads.none{it.id==source||it.id==target})
        } finally {listOf(a,peer,b,dest).forEach{it.close()}}
    }
}
