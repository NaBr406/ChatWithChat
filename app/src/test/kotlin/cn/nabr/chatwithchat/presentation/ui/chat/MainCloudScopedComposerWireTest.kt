package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatTlsTrust
import cn.nabr.chatwithchat.data.cloud.CloudMemorySelection
import cn.nabr.chatwithchat.data.cloud.applyCancellation
import cn.nabr.chatwithchat.data.cloud.applyEvent
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.InetSocketAddress
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MainCloudScopedComposerWireTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun negotiatedRunInputHonorsStrictCapabilityAndEncodedBody() {
        fun limit(raw: String) = cn.nabr.chatwithchat.data.cloud.negotiatedRunInputLimit(Json.parseToJsonElement(raw))
        for (invalid in listOf("null","true","{}","[]","15999","20001","20000.0",JsonPrimitive("20000").toString())) {
            assertNull(limit(invalid))
        }
        assertEquals(20_000, limit("20000"))
        assertFalse(supportsMainCloudDraft("字".repeat(4001),false,false))
        assertTrue(supportsMainCloudDraft("字".repeat(6666),false,false,20_000))
        assertFalse(supportsMainCloudDraft("字".repeat(6667),false,false,20_000))
        assertTrue(supportsMainCloudDraft("😀".repeat(5000),false,false,20_000))
        assertFalse(supportsMainCloudDraft("😀".repeat(5001),false,false,20_000))
        assertFalse(supportsMainCloudDraft("a\u0000",false,false,20_000))
        assertFalse(supportsMainCloudDraft("a\uD800",false,false,20_000))
        val draft = cn.nabr.chatwithchat.data.cloud.CloudChatDraft(
            "00000000-0000-0000-0000-000000000000", 20, "字".repeat(6666))
        assertNotNull(cn.nabr.chatwithchat.data.cloud.encodeCloudRunDraft(draft,20_000))
        assertNull(cn.nabr.chatwithchat.data.cloud.encodeCloudRunDraft(draft.copy(input=34.toChar().toString().repeat(13_000)),20_000))
    }

    @Test fun liveServerEvidenceLabelsOnlyTheSuccessfulMatchingRun() {
        val run = cn.nabr.chatwithchat.data.cloud.CloudChatRun("same","turn","queued","question","",1)
        fun status(seq: Int, value: String, decision: JsonPrimitive? = null, id: String = "same") =
            cn.nabr.chatwithchat.data.cloud.CloudChatEvent(id,seq,"status",
                JsonObject(buildMap {
                    put("status",JsonPrimitive(value))
                    put("memoryState",JsonPrimitive("recent"))
                    decision?.let { put("accountMemoryUsed",it) }
                }))
        assertEquals("本轮上下文已按模型窗口节选", cloudRunMemoryLabel(run.copy(memoryState = "partial"), true))
        assertEquals("记忆整理暂不可用，本轮优先使用近期原文", cloudRunMemoryLabel(run.copy(memoryState = "degraded"), true))
        assertFalse(MainCloudState().accountMemoryControls)
        val running = run.applyEvent(status(2,"running",JsonPrimitive(true)))
        assertNull(cloudRunMemoryLabel(running,true))
        assertEquals("本轮已提供账号记忆",cloudRunMemoryLabel(running.applyEvent(status(3,"succeeded")),true))
        assertNull(cloudRunMemoryLabel(running.applyEvent(status(3,"cancelled")),true))
        assertNull(cloudRunMemoryLabel(running.applyEvent(status(3,"interrupted")),true))
        assertNull(cloudRunMemoryLabel(running.applyCancellation(run.copy(status="cancelled",lastSeq=3)),true))
        for (missing in listOf(null,JsonPrimitive(false),JsonPrimitive("true"))) {
            assertEquals("本轮使用此会话近期原文",cloudRunMemoryLabel(run.applyEvent(status(2,"succeeded",missing)),true))
        }
        assertThrows(IllegalStateException::class.java) { run.applyEvent(status(2,"succeeded",JsonPrimitive(true),"other")) }
        val cold = Json { ignoreUnknownKeys = true }.decodeFromString<cn.nabr.chatwithchat.data.cloud.CloudChatRun>(
            """{"id":"same","clientTurnId":"turn","status":"succeeded","input":"question","text":"answer","lastSeq":3,"accountMemoryUsed":true}""")
        assertNull(cloudRunMemoryLabel(cold,true))
    }

    @Test fun explicitActionRejectsUnsupportedOrStaleDraftAndLeavesOrdinarySendIndependent() {
        val grant = CloudMemorySelection("grant", "source")
        val state = MainCloudState(selected=true,connected=true,conversation=true,conversationId="dest",
            snapshotFresh=true,memoryEnabled=true,continuationOpen=true,selectionKnown=true,memorySelection=grant)
        fun submit(s:MainCloudState=state,d:String="dest",g:CloudMemorySelection=grant,
                   text:String="续聊本轮",attachment:Boolean=false,skill:Boolean=false) =
            submitScopedComposerDraft(s,d,g,text,attachment,skill){ error("unsupported draft dispatched") }
        assertFalse(submit(state.copy(selected=false)))
        assertFalse(submit(state.copy(selectionKnown=false)))
        assertFalse(submit(state.copy(snapshotFresh=false)))
        assertFalse(submit(state.copy(busy=true)))
        assertFalse(submit(state.copy(memoryEnabled=false)))
        assertFalse(submit(state.copy(continuationOpen=false)))
        assertFalse(submit(d="other"))
        assertFalse(submit(g=grant.copy(grantId="other")))
        assertFalse(submit(attachment=true))
        assertFalse(submit(skill=true))
        assertFalse(submit(text="甲".repeat(513)))
        val steps=mutableListOf<String>()
        routeMainComposer(true,"普通发送",false,false,{error("direct")},{steps.add("ordinary:"+it)},{error("blocked")})
        assertTrue(submitScopedComposerDraft(state,"dest",grant,"本轮明确续聊",false,false){steps.add("scoped:"+it)})
        assertEquals(listOf("ordinary:普通发送","scoped:本轮明确续聊"),steps)
    }

    @Test fun exactCorrectionOriginalAndRevocationUseMainControllerAndIndependentPeer() = runBlocking<Unit> {
        val password="synthetic-fixture-only"
        val keystore=File(temp.root,"local.p12")
        val keytool=File(System.getProperty("java.home"),
            if(System.getProperty("os.name").startsWith("Windows")) "bin/keytool.exe" else "bin/keytool")
        val generation=ProcessBuilder(keytool.absolutePath,"-genkeypair","-alias","fixture","-keyalg","RSA",
            "-keysize","2048","-validity","10","-dname","CN=Synthetic loopback","-ext","san=ip:127.0.0.1",
            "-ext","eku=serverAuth","-ext","bc=ca:false","-storetype","PKCS12","-keystore",keystore.absolutePath,
            "-storepass",password,"-keypass",password,"-noprompt").redirectErrorStream(true)
            .redirectOutput(File(temp.root,"keytool.txt")).start()
        val generated=generation.waitFor(15,TimeUnit.SECONDS)
        if(!generated)generation.destroyForcibly()
        assertTrue("local certificate generation",generated && generation.exitValue()==0)
        val ks=KeyStore.getInstance("PKCS12").apply { keystore.inputStream().use{load(it,password.toCharArray())} }
        val pem="-----BEGIN CERTIFICATE-----\n"+
            Base64.getMimeEncoder(64,byteArrayOf(10)).encodeToString(ks.getCertificate("fixture").encoded)+
            "\n-----END CERTIFICATE-----\n"
        val trust=CloudChatTlsTrust.parse(pem.toByteArray())
        val km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply{init(ks,password.toCharArray())}
        val tls=SSLContext.getInstance("TLS").apply{init(km.keyManagers,null,null)}
        val dest="00000000-0000-0000-0000-000000000011"
        val source="00000000-0000-0000-0000-000000000012"
        val run="00000000-0000-0000-0000-000000000013"
        val grant="00000000-0000-0000-0000-000000000014"
        val olderRun="00000000-0000-0000-0000-000000000015"
        val old="合成用户旧角度：41.25 度，稍后复测。"
        val original="  合成用户最终更正：港灯平面角确定为 42.75 度。\n校验词碧针。  "
        val question="按旧会话最终决定，港灯最后角度是多少？"
        val requests=ConcurrentLinkedQueue<String>()
        val errors=ConcurrentLinkedQueue<String>()
        val sourceThread="""{"id":"$source","title":"合成源","revision":7,"memoryEnabled":true}"""
        val ref="""{"threadId":"$source","runId":"$run","role":"user","revision":7}"""
        val cookieName="__Secure-cwc_private_owner.session_token"
        var revision=3
        var enabled=false
        var granted=false
        var signins=0
        var recallRevision=0
        var recallEnabled=false
        val recallAvailable=java.util.concurrent.atomic.AtomicBoolean(true)
        val dropRecallRead=java.util.concurrent.atomic.AtomicBoolean(false)
        fun recall() = """{"enabled":$recallEnabled,"revision":$recallRevision}"""
        fun target()="""{"id":"$dest","title":"合成目标","revision":$revision,"memoryEnabled":$enabled}"""
        val net=HttpsServer.create(InetSocketAddress("127.0.0.1",0),5).apply{
            httpsConfigurator=HttpsConfigurator(tls)
            createContext("/") { exchange ->
                var status=200
                val route=exchange.requestMethod+" "+exchange.requestURI.path
                val wire=try{
                    val text=exchange.requestBody.use{it.readBytes().toString(Charsets.UTF_8)}
                    val body=text.takeIf{it.isNotEmpty()}?.let{Json.parseToJsonElement(it) as JsonObject}
                    val cookie=exchange.requestHeaders.getFirst("Cookie")
                    val side=when(cookie){"$cookieName=session1"->"A";"$cookieName=session2"->"B";"$cookieName=session3"->"A-relogin";else->"unsigned"}
                    requests.add("$side $route")
                    if(exchange.requestURI.path.startsWith("/v1"))check(side!="unsigned")
                    fun field(k:String,v:Any)=body?.get(k)==when(v){
                        is Int->JsonPrimitive(v);is Boolean->JsonPrimitive(v);else->JsonPrimitive(v.toString())
                    }
                    when(route){
                        "GET /auth-mode" -> """{"mode":"account","memoryAvailable":true,"continuationAvailable":true,"accountRecallAvailable":${recallAvailable.get()},"runInputMaxUtf8Bytes":${if(recallAvailable.get()) "20000" else "null"}}"""
                        "POST /api/auth/sign-in/email" -> {
                            check(field("email","synthetic@example.invalid"))
                            exchange.responseHeaders.add("Set-Cookie","$cookieName=session"+(++signins)+"; Path=/; Secure; HttpOnly")
                            """{"ok":true}"""
                        }
                        "GET /v1/account-memory" -> {
                            check(body==null && recallAvailable.get())
                            if(dropRecallRead.get()){status=503;"""{"error":"memory_unavailable"}"""} else recall()
                        }
                        "POST /v1/account-memory" -> {
                            check(recallAvailable.get() && body?.keys==setOf("enabled","expectedRevision"))
                            if (!field("expectedRevision",recallRevision)) {
                                status=409;"""{"error":"revision_conflict"}"""
                            } else {
                                check(field("enabled",!recallEnabled))
                                recallEnabled=!recallEnabled;recallRevision++;recall()
                            }
                        }
                        "GET /v1/threads" -> """{"threads":["""+target()+""",$sourceThread],"accountScope":"account:synthetic"}"""
                        "GET /v1/threads/$dest" -> """{"thread":"""+target()+""","runs":[]}"""
                        "GET /v1/threads/$source" -> """{"thread":$sourceThread,"runs":[
                            {"id":"$olderRun","clientTurnId":"test-old","status":"succeeded","input":"$old",
                             "text":"合成助手未采纳建议：77.25 度","lastSeq":2},
                            {"id":"$run","clientTurnId":"test-turn","status":"succeeded","input":"""+JsonPrimitive(original)+
                            ""","text":"合成助手未采纳建议：77.25 度","lastSeq":2}]}"""
                        "POST /v1/threads/$dest/memory" -> {
                            check(side=="A"&&field("expectedRevision",revision)&&field("enabled",true));revision++;enabled=true
                            """{"thread":"""+target()+"}"
                        }
                        "GET /v1/threads/$dest/memory-sources" -> {
                            check(enabled&&exchange.requestURI.rawQuery=="expectedRevision=$revision")
                            """{"sources":[$ref]}"""
                        }
                        "POST /v1/threads/$dest/memory-source" -> {
                            check(field("expectedRevision",revision)&&field("sourceThreadId",source)&&
                                field("sourceRunId",run)&&field("sourceRevision",7)&&field("role","user"))
                            """{"source":$ref,"text":"""+JsonPrimitive(original)+"}"
                        }
                        "GET /v1/threads/$dest/memory-selection" -> """{"selection":"""+
                            (if(granted) """{"grantId":"$grant","sourceThreadId":"$source"}""" else "null")+"}"
                        "POST /v1/threads/$dest/memory-selection" -> {
                            check(side=="A"&&enabled&&!granted&&field("sourceThreadId",source)&&
                                field("sourceRevision",7)&&field("expectedRevision",revision))
                            granted=true;"""{"grantId":"$grant"}"""
                        }
                        "POST /v1/threads/$dest/memory-question" -> {
                            check(side=="A"&&granted&&field("grantId",grant)&&field("expectedRevision",revision)&&field("question",question)&&
                                !text.contains("42.75")&&!text.contains(old)&&!text.contains(original))
                            """{"grantId":"$grant","source":$ref,"answer":"港灯平面角是 42.75 度。"}"""
                        }
                        "POST /v1/threads/$dest/memory-selection/revoke" -> {
                            check(side=="B"&&granted&&field("grantId",grant))
                            granted=false;revision++;"""{"revoked":true}"""
                        }
                        else -> error("unexpected route")
                    }
                }catch(e:Exception){status=500;errors.add(route+":"+e.message);"""{"error":"fixture_refused"}"""}
                try{
                    val bytes=wire.toByteArray()
                    exchange.responseHeaders.set("Content-Type","application/json")
                    exchange.sendResponseHeaders(status,bytes.size.toLong())
                    exchange.responseBody.use{it.write(bytes)}
                }finally{exchange.close()}
            }
            start()
        }
        val controller=MainCloudConversation(this)
        val peer=MainCloudConversation(this)
        suspend fun MainCloudConversation.settled()=withTimeout(5000){state.first{!it.busy}}
        suspend fun MainCloudConversation.login(){
            val origin="https://127.0.0.1:"+net.address.port
            assertTrue(configureOrigin(origin,trust,trust.fingerprint))
            selectCloud();connect("synthetic@example.invalid","no-live-credentials");assertTrue(settled().connected)
            refreshThreadList();assertTrue(settled().threadsLoaded)
        }
        try{
            controller.login();peer.login()
            peer.openThread(source);assertEquals(listOf(old,original),peer.settled().runs.map{it.input})
            controller.openThread(dest);assertEquals(false,controller.settled().memoryEnabled)
            assertNull(controller.state.value.composerContinuation)
            controller.confirmMemoryEnable(checkNotNull(controller.prepareMemoryEnable()))
            assertEquals(true,controller.settled().memoryEnabled)
            controller.loadContinuation();assertNull(controller.settled().memorySelection)
            controller.discoverSources();val sourceRef=checkNotNull(controller.settled().sourceRefs).single()
            controller.inspectSource(sourceRef);assertEquals(original,controller.settled().sourceQuote?.text)
            controller.grantContinuation(sourceRef);val active=checkNotNull(controller.settled().composerContinuation)
            assertTrue(submitScopedComposerDraft(controller.state.value,dest,active,question,
                false,false,controller::askContinuation))
            val answer=checkNotNull(controller.settled().continuationAnswer)
            assertEquals("港灯平面角是 42.75 度。",answer.answer)
            assertEquals(sourceRef,answer.source)
            assertTrue(cloudContinuationCitationNotice(answer.source).contains(run))
            controller.inspectContinuationCitation(answer)
            val quoted=controller.settled()
            assertEquals(original,quoted.continuationQuote?.text)
            assertEquals(answer,quoted.continuationAnswer)
            assertTrue(quoted.runs.isEmpty())
            peer.openThread(dest);assertTrue(peer.settled().runs.isEmpty())
            peer.loadContinuation();assertEquals(active,peer.settled().composerContinuation)
            peer.revokeContinuation();assertNull(peer.settled().memorySelection)
            // A did not refresh yet; its stale button must recheck grant and never fetch a quote.
            controller.inspectContinuationCitation(answer)
            assertNull(controller.settled().continuationQuote)
            assertNull(controller.state.value.continuationAnswer)
            controller.refreshOpenedThread();val refreshed=controller.settled()
            assertNull(refreshed.continuationAnswer);assertNull(refreshed.continuationQuote)
            controller.loadContinuation();assertNull(controller.settled().composerContinuation)
            assertFalse(submitScopedComposerDraft(controller.state.value,dest,active,question,
                false,false,controller::askContinuation))
            controller.inspectContinuationCitation(answer)
            assertNull(controller.state.value.continuationQuote)
            assertTrue(errors.toString(),errors.isEmpty())
            assertEquals(1,requests.count{it.endsWith("/memory-question")})
            assertEquals(2,requests.count{it.endsWith("/memory-source")})
            assertEquals(1,requests.count{it.endsWith("/memory-selection/revoke")})
            assertTrue(requests.none{it.contains("/runs")})
            assertEquals(20_000,controller.state.value.runInputMaxUtf8Bytes)
            assertEquals(false,controller.state.value.accountRecall?.enabled)
            assertEquals(false,peer.state.value.accountRecall?.enabled)
            val enable=checkNotNull(controller.accountRecallConfirmation())
            controller.changeAccountRecall(enable);assertEquals(true,controller.settled().accountRecall?.enabled)
            val afterEnable=requests.size
            controller.changeAccountRecall(enable)
            assertEquals(afterEnable,requests.size)
            peer.changeAccountRecall(checkNotNull(peer.accountRecallConfirmation()))
            assertEquals(true,peer.settled().accountRecall?.enabled)
            assertEquals(listOf("B POST /v1/account-memory","B GET /v1/account-memory"),requests.drop(afterEnable))
            dropRecallRead.set(true);peer.refreshAccountRecall()
            assertNull(peer.settled().accountRecall);assertNull(peer.accountRecallConfirmation())
            dropRecallRead.set(false);peer.refreshAccountRecall()
            assertEquals(true,peer.settled().accountRecall?.enabled)
            peer.changeAccountRecall(checkNotNull(peer.accountRecallConfirmation()))
            assertEquals(false,peer.settled().accountRecall?.enabled)
            controller.refreshAccountRecall();assertEquals(false,controller.settled().accountRecall?.enabled)
            val stale=checkNotNull(controller.accountRecallConfirmation())
            controller.close()
            val reads=requests.count{it.endsWith("GET /v1/account-memory")}
            recallAvailable.set(false)
            controller.login()
            assertFalse(controller.state.value.accountRecallAvailable)
            assertNull(controller.state.value.runInputMaxUtf8Bytes)
            assertTrue(controller.configureOrigin("https://127.0.0.1:65530",trust,trust.fingerprint))
            assertNull(controller.state.value.runInputMaxUtf8Bytes)
            assertNull(controller.state.value.accountRecall)
            controller.changeAccountRecall(stale)
            assertEquals(reads,requests.count{it.endsWith("GET /v1/account-memory")})
            assertEquals(3,requests.count{it.endsWith("POST /v1/account-memory")})
            assertTrue(errors.toString(),errors.isEmpty())
        }finally{controller.close();peer.close();net.stop(0)}
    }
}
