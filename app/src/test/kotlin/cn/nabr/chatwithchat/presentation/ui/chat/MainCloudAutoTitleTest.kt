package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CLOUD_SESSION_COOKIE_NAME
import cn.nabr.chatwithchat.data.cloud.CloudChatOrigin
import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import cn.nabr.chatwithchat.data.cloud.CloudChatThread
import cn.nabr.chatwithchat.data.cloud.CloudChatTlsTrust
import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.cloud.CloudThreadCacheStore
import cn.nabr.chatwithchat.data.cloud.InMemoryCloudThreadCacheBackend
import cn.nabr.chatwithchat.data.cloud.InMemorySessionKeys
import cn.nabr.chatwithchat.data.cloud.MainCloudProfile
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.InetSocketAddress
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MainCloudAutoTitleTest {
    @get:Rule val temporary = TemporaryFolder()

    private val accountScope = "account:auto-title-test"
    private val threadId = "00000000-0000-4000-8000-000000000031"
    private val run1Id = "00000000-0000-4000-8000-000000000311"
    private val run2Id = "00000000-0000-4000-8000-000000000312"
    private val model = CloudModelRef(
        id = "11111111-1111-4111-8111-111111111111",
        label = "Test Model",
        upstreamModel = "gpt-5-mini",
        revision = 1,
        baseUrl = "https://api.openai.com/v1",
        protocol = "openai"
    )

    private fun testTls(folder: File, password: String): Pair<CloudChatTlsTrust, SSLContext> {
        val keytool = File(
            System.getProperty("java.home"),
            if (System.getProperty("os.name").orEmpty().startsWith("Windows")) "bin/keytool.exe" else "bin/keytool"
        )
        val file = File(folder, "autotitle-tls-${System.nanoTime()}.p12")
        val process = ProcessBuilder(
            keytool.absolutePath, "-genkeypair", "-alias", "fixture",
            "-keyalg", "RSA", "-keysize", "2048", "-validity", "1", "-dname", "CN=Local synthetic test",
            "-ext", "san=ip:127.0.0.1", "-ext", "eku=serverAuth", "-ext", "bc=ca:false",
            "-storetype", "PKCS12", "-keystore", file.absolutePath,
            "-storepass", password, "-keypass", password, "-noprompt"
        ).redirectErrorStream(true).redirectOutput(File(folder, "keytool-out.txt")).start()
        val ended = process.waitFor(15, TimeUnit.SECONDS)
        if (!ended) process.destroyForcibly()
        assertTrue(ended && process.exitValue() == 0)
        val keys = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, password.toCharArray()) } }
        val pem = "-----BEGIN CERTIFICATE-----\n" +
            Base64.getMimeEncoder(64, byteArrayOf(10)).encodeToString(keys.getCertificate("fixture").encoded) +
            "\n-----END CERTIFICATE-----\n"
        val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keys, password.toCharArray())
        }
        return CloudChatTlsTrust.parse(pem.toByteArray()) to SSLContext.getInstance("TLS").apply {
            init(manager.keyManagers, null, null)
        }
    }

    private fun respondJson(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
        exchange.close()
    }

    private suspend fun MainCloudConversation.awaitCondition(
        timeoutMs: Long = 10_000L,
        predicate: (MainCloudState) -> Boolean
    ): MainCloudState {
        withTimeout(timeoutMs) {
            while (!predicate(state.value)) delay(15L)
        }
        return state.value
    }

    private fun startServer(
        password: String,
        handler: (HttpExchange, String) -> Unit
    ): Triple<HttpsServer, CloudChatTlsTrust, java.util.concurrent.ExecutorService> {
        val (trust, tls) = testTls(temporary.root, password)
        val pool = Executors.newCachedThreadPool()
        val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 16)
        server.httpsConfigurator = HttpsConfigurator(tls)
        server.executor = pool
        server.createContext("/") { exchange ->
            val key = "${exchange.requestMethod} ${exchange.requestURI.path}"
            when (key) {
                "GET /auth-mode" -> respondJson(
                    exchange,
                    200,
                    """{"mode":"account","registration":"closed","renameAvailable":true,"accountAuth":"better-auth-device-v1","accountBootstrap":"v1","accountByok":"openai-compatible-v1","chatTurnContext":"v1","autoTitle":"v1","accountByokRoles":["answer"]}"""
                )
                "POST /api/auth/sign-in/email" -> {
                    exchange.responseHeaders.add(
                        "Set-Cookie",
                        "$CLOUD_SESSION_COOKIE_NAME=test-session-token; Max-Age=2592000; Path=/; HttpOnly; Secure"
                    )
                    respondJson(exchange, 200, """{"ok":true}""")
                }
                "GET /v1/me" -> respondJson(
                    exchange,
                    200,
                    """{"accountScope":"$accountScope","email":"autotitle@example.invalid","name":"AutoTitle Tester"}"""
                )
                "GET /v1/models" -> respondJson(
                    exchange,
                    200,
                    """{"models":[${Json.encodeToString(model)}]}"""
                )
                "GET /v1/model-roles/answer" -> respondJson(
                    exchange,
                    200,
                    """{"modelConfigId":"${model.id}","revision":1}"""
                )
                else -> handler(exchange, key)
            }
        }
        server.start()
        return Triple(server, trust, pool)
    }

    @Test
    fun isDefaultCloudThreadTitle_matchesPlaceholdersAndTruncationsOnly() {
        assertTrue(isDefaultCloudThreadTitle("新会话", "任意提问"))
        assertTrue(isDefaultCloudThreadTitle("临时会话", "任意提问"))
        assertTrue(isDefaultCloudThreadTitle("New Chat", "Hello"))

        val longPrompt = "这是一段超过三十二个字符的提问内容，用来验证默认标题匹配逻辑是否覆盖客户端截断"
        assertTrue(isDefaultCloudThreadTitle(longPrompt.take(32), longPrompt))
        assertTrue(isDefaultCloudThreadTitle(longPrompt.take(50), longPrompt))
        assertFalse(isDefaultCloudThreadTitle("自定义标题", longPrompt))
    }

    @Test
    fun firstTurnCompletion_refreshesServerAutoGeneratedTitleAndUpdatesCache() = runBlocking(Dispatchers.Default) {
        val threadTitle = AtomicReference("新会话")
        val threadRevision = AtomicInteger(0)
        val storedRuns = AtomicReference<List<CloudChatRun>>(emptyList())
        val threadGetCount = AtomicInteger(0)
        val cacheStore = CloudThreadCacheStore(
            backend = InMemoryCloudThreadCacheBackend(),
            keys = InMemorySessionKeys()
        )
        val (server, trust, pool) = startServer("auto-title-pass") { exchange, key ->
            when (key) {
                "GET /v1/bootstrap" -> {
                    val thread = CloudChatThread(threadId, threadTitle.get(), threadRevision.get(), updatedAt = 100L)
                    respondJson(
                        exchange,
                        200,
                        """{"accountScope":"$accountScope","account":{"accountScope":"$accountScope","email":"autotitle@example.invalid","name":"AutoTitle Tester","avatarEditable":false},"threads":[${Json.encodeToString(thread)}],"models":{"models":[${Json.encodeToString(model)}],"customHeadersSupported":true,"fullOpenAiUrlSupported":true},"answerRole":{"modelConfigId":"${model.id}","revision":1}}"""
                    )
                }
                "GET /v1/threads/$threadId" -> {
                    val gets = threadGetCount.incrementAndGet()
                    // First GET is opening the thread, second GET is terminal confirmation (still default title),
                    // third GET reflects async server-side LLM title generation without bumping revision.
                    if (gets >= 3 && storedRuns.get().isNotEmpty()) {
                        threadTitle.set("Kotlin 协程取消示例")
                    }
                    val thread = CloudChatThread(threadId, threadTitle.get(), threadRevision.get(), updatedAt = 100L)
                    respondJson(
                        exchange,
                        200,
                        """{"thread":${Json.encodeToString(thread)},"runs":${Json.encodeToString(storedRuns.get())}}"""
                    )
                }
                "POST /v1/threads/$threadId/runs" -> {
                    val body = exchange.requestBody.bufferedReader().readText()
                    val json = Json.parseToJsonElement(body).jsonObject
                    val clientTurnId = json["clientTurnId"]!!.jsonPrimitive.content
                    val input = json["input"]!!.jsonPrimitive.content
                    threadRevision.set(1)
                    val queued = CloudChatRun(
                        id = run1Id,
                        clientTurnId = clientTurnId,
                        status = "queued",
                        input = input,
                        text = "",
                        lastSeq = 1,
                        modelConfigId = model.id
                    )
                    storedRuns.set(listOf(queued.copy(status = "succeeded", text = "使用 try/finally 处理取消。", lastSeq = 3)))
                    respondJson(
                        exchange,
                        202,
                        """{"run":${Json.encodeToString(queued)},"runs":[${Json.encodeToString(queued)}],"revision":1}"""
                    )
                }
                "GET /v1/runs/$run1Id/events" -> {
                    exchange.responseHeaders.set("Content-Type", "text/event-stream; charset=utf-8")
                    exchange.sendResponseHeaders(200, 0L)
                    exchange.responseBody.use { out ->
                        out.write("id: 2\ndata: {\"runId\":\"$run1Id\",\"seq\":2,\"type\":\"delta\",\"payload\":{\"text\":\"使用 try/finally 处理取消。\"}}\n\n".toByteArray())
                        out.write("id: 3\ndata: {\"runId\":\"$run1Id\",\"seq\":3,\"type\":\"status\",\"payload\":{\"status\":\"succeeded\"}}\n\n".toByteArray())
                        out.flush()
                    }
                    exchange.close()
                }
                else -> respondJson(exchange, 404, """{"error":"not_found"}""")
            }
        }

        val conversation = MainCloudConversation(
            scope = this,
            threadCacheStore = cacheStore,
            autoTitleRefreshDelaysMs = listOf(30L, 60L, 120L)
        )
        try {
            assertTrue(conversation.configureOrigin("https://127.0.0.1:${server.address.port}", trust, trust.fingerprint))
            conversation.selectCloud()
            conversation.connect("autotitle@example.invalid", "pw")
            conversation.awaitCondition { it.connected && !it.busy && it.threads.isNotEmpty() }

            conversation.openThread(threadId)
            conversation.awaitCondition { it.conversationId == threadId && it.snapshotFresh && !it.busy }
            assertEquals("新会话", conversation.state.value.conversationTitle)

            assertTrue(conversation.send("帮我写一段 Kotlin 协程取消示例", context = JsonObject(emptyMap())))
            val updated = conversation.awaitCondition {
                it.conversationTitle == "Kotlin 协程取消示例" &&
                    it.threads.firstOrNull { t -> t.id == threadId }?.title == "Kotlin 协程取消示例"
            }
            assertEquals("Kotlin 协程取消示例", updated.conversationTitle)
            assertEquals(1, updated.runs.size)

            // Verify persisted thread cache also updated with the generated title
            val profile = MainCloudProfile(
                CloudChatOrigin.parse("https://127.0.0.1:${server.address.port}"),
                trust
            )
            withTimeout(5_000L) {
                while (cacheStore.readThreads(profile, accountScope).firstOrNull()?.title != "Kotlin 协程取消示例") {
                    delay(20L)
                }
            }
            val cachedSnap = cacheStore.readSnapshot(profile, accountScope, threadId)
            assertEquals("Kotlin 协程取消示例", cachedSnap?.thread?.title)
        } finally {
            conversation.close()
            server.stop(0)
            pool.shutdownNow()
        }
    }

    @Test
    fun autoTitleRefresh_duringActiveTurn2UpdatesTitleWithoutClobberingStream() = runBlocking(Dispatchers.Default) {
        val threadTitle = AtomicReference("新会话")
        val threadRevision = AtomicInteger(0)
        val storedRuns = AtomicReference<List<CloudChatRun>>(emptyList())
        val turn2Started = CountDownLatch(1)
        val releaseTurn2 = CountDownLatch(1)
        val runCount = AtomicInteger(0)
        val (server, trust, pool) = startServer("auto-title-turn2") { exchange, key ->
            when (key) {
                "GET /v1/bootstrap" -> {
                    val thread = CloudChatThread(threadId, threadTitle.get(), threadRevision.get(), updatedAt = 100L)
                    respondJson(
                        exchange,
                        200,
                        """{"accountScope":"$accountScope","account":{"accountScope":"$accountScope","email":"autotitle@example.invalid","name":"AutoTitle Tester","avatarEditable":false},"threads":[${Json.encodeToString(thread)}],"models":{"models":[${Json.encodeToString(model)}],"customHeadersSupported":true,"fullOpenAiUrlSupported":true},"answerRole":{"modelConfigId":"${model.id}","revision":1}}"""
                    )
                }
                "GET /v1/threads/$threadId" -> {
                    if (turn2Started.count == 0L) {
                        threadTitle.set("服务端异步标题")
                    }
                    val thread = CloudChatThread(threadId, threadTitle.get(), threadRevision.get(), updatedAt = 100L)
                    respondJson(
                        exchange,
                        200,
                        """{"thread":${Json.encodeToString(thread)},"runs":${Json.encodeToString(storedRuns.get())}}"""
                    )
                }
                "POST /v1/threads/$threadId/runs" -> {
                    val body = exchange.requestBody.bufferedReader().readText()
                    val json = Json.parseToJsonElement(body).jsonObject
                    val clientTurnId = json["clientTurnId"]!!.jsonPrimitive.content
                    val input = json["input"]!!.jsonPrimitive.content
                    val n = runCount.incrementAndGet()
                    threadRevision.set(n)
                    val id = if (n == 1) run1Id else run2Id
                    val queued = CloudChatRun(
                        id = id,
                        clientTurnId = clientTurnId,
                        status = "queued",
                        input = input,
                        text = "",
                        lastSeq = 1,
                        modelConfigId = model.id
                    )
                    if (n == 1) {
                        storedRuns.set(listOf(queued.copy(status = "succeeded", text = "第一轮回答", lastSeq = 3)))
                    } else {
                        storedRuns.set(storedRuns.get() + queued.copy(status = "running", text = "第二轮进行中", lastSeq = 2))
                    }
                    respondJson(
                        exchange,
                        202,
                        """{"run":${Json.encodeToString(queued)},"runs":[${Json.encodeToString(queued)}],"revision":$n}"""
                    )
                }
                "GET /v1/runs/$run1Id/events" -> {
                    exchange.responseHeaders.set("Content-Type", "text/event-stream; charset=utf-8")
                    exchange.sendResponseHeaders(200, 0L)
                    exchange.responseBody.use { out ->
                        out.write("id: 2\ndata: {\"runId\":\"$run1Id\",\"seq\":2,\"type\":\"delta\",\"payload\":{\"text\":\"第一轮回答\"}}\n\n".toByteArray())
                        out.write("id: 3\ndata: {\"runId\":\"$run1Id\",\"seq\":3,\"type\":\"status\",\"payload\":{\"status\":\"succeeded\"}}\n\n".toByteArray())
                        out.flush()
                    }
                    exchange.close()
                }
                "GET /v1/runs/$run2Id/events" -> {
                    exchange.responseHeaders.set("Content-Type", "text/event-stream; charset=utf-8")
                    exchange.sendResponseHeaders(200, 0L)
                    exchange.responseBody.use { out ->
                        out.write("id: 2\ndata: {\"runId\":\"$run2Id\",\"seq\":2,\"type\":\"delta\",\"payload\":{\"text\":\"第二轮进行中\"}}\n\n".toByteArray())
                        out.flush()
                        turn2Started.countDown()
                        releaseTurn2.await(5, TimeUnit.SECONDS)
                        storedRuns.set(storedRuns.get().map {
                            if (it.id == run2Id) it.copy(status = "succeeded", text = "第二轮进行中完成", lastSeq = 4) else it
                        })
                        out.write("id: 3\ndata: {\"runId\":\"$run2Id\",\"seq\":3,\"type\":\"delta\",\"payload\":{\"text\":\"完成\"}}\n\n".toByteArray())
                        out.write("id: 4\ndata: {\"runId\":\"$run2Id\",\"seq\":4,\"type\":\"status\",\"payload\":{\"status\":\"succeeded\"}}\n\n".toByteArray())
                        out.flush()
                    }
                    exchange.close()
                }
                else -> respondJson(exchange, 404, """{"error":"not_found"}""")
            }
        }

        val conversation = MainCloudConversation(
            scope = this,
            autoTitleRefreshDelaysMs = listOf(80L, 120L, 200L)
        )
        try {
            assertTrue(conversation.configureOrigin("https://127.0.0.1:${server.address.port}", trust, trust.fingerprint))
            conversation.selectCloud()
            conversation.connect("autotitle@example.invalid", "pw")
            conversation.awaitCondition { it.connected && !it.busy && it.threads.isNotEmpty() }

            conversation.openThread(threadId)
            conversation.awaitCondition { it.conversationId == threadId && it.snapshotFresh && !it.busy }

            assertTrue(conversation.send("第一轮问题", context = JsonObject(emptyMap())))
            conversation.awaitCondition { !it.generating && !it.busy && it.runs.size == 1 && it.runs[0].status == "succeeded" }

            // Immediately start Turn 2 while auto-title refresh is pending
            assertTrue(conversation.send("第二轮追问", context = JsonObject(emptyMap())))
            assertTrue(turn2Started.await(5, TimeUnit.SECONDS))

            // Title refresh arrives while Turn 2 is actively streaming!
            val midStream = conversation.awaitCondition { it.conversationTitle == "服务端异步标题" }
            assertTrue(midStream.generating)
            assertEquals("第二轮进行中", midStream.runs.last().text)

            releaseTurn2.countDown()
            val finalState = conversation.awaitCondition { !it.generating && it.runs.last().status == "succeeded" }
            assertEquals("服务端异步标题", finalState.conversationTitle)
            assertEquals("第二轮进行中完成", finalState.runs.last().text)
        } finally {
            releaseTurn2.countDown()
            conversation.close()
            server.stop(0)
            pool.shutdownNow()
        }
    }

    @Test
    fun manualRename_cancelsPendingAutoTitleRefreshAndPreventsOverwrite() = runBlocking(Dispatchers.Default) {
        val threadTitle = AtomicReference("新会话")
        val threadRevision = AtomicInteger(0)
        val storedRuns = AtomicReference<List<CloudChatRun>>(emptyList())
        val (server, trust, pool) = startServer("auto-title-manual-rename") { exchange, key ->
            when (key) {
                "GET /v1/bootstrap" -> {
                    val thread = CloudChatThread(threadId, threadTitle.get(), threadRevision.get(), updatedAt = 100L)
                    respondJson(
                        exchange,
                        200,
                        """{"accountScope":"$accountScope","account":{"accountScope":"$accountScope","email":"autotitle@example.invalid","name":"AutoTitle Tester","avatarEditable":false},"threads":[${Json.encodeToString(thread)}],"models":{"models":[${Json.encodeToString(model)}],"customHeadersSupported":true,"fullOpenAiUrlSupported":true},"answerRole":{"modelConfigId":"${model.id}","revision":1}}"""
                    )
                }
                "GET /v1/threads/$threadId" -> {
                    // Even if the server returned an auto-title on a later poll, manual rename must win.
                    val thread = CloudChatThread(threadId, threadTitle.get(), threadRevision.get(), updatedAt = 100L)
                    respondJson(
                        exchange,
                        200,
                        """{"thread":${Json.encodeToString(thread)},"runs":${Json.encodeToString(storedRuns.get())}}"""
                    )
                }
                "POST /v1/threads/$threadId/runs" -> {
                    val body = exchange.requestBody.bufferedReader().readText()
                    val json = Json.parseToJsonElement(body).jsonObject
                    val clientTurnId = json["clientTurnId"]!!.jsonPrimitive.content
                    val input = json["input"]!!.jsonPrimitive.content
                    threadRevision.set(1)
                    val queued = CloudChatRun(
                        id = run1Id,
                        clientTurnId = clientTurnId,
                        status = "queued",
                        input = input,
                        text = "",
                        lastSeq = 1,
                        modelConfigId = model.id
                    )
                    storedRuns.set(listOf(queued.copy(status = "succeeded", text = "回答完成", lastSeq = 3)))
                    respondJson(
                        exchange,
                        202,
                        """{"run":${Json.encodeToString(queued)},"runs":[${Json.encodeToString(queued)}],"revision":1}"""
                    )
                }
                "GET /v1/runs/$run1Id/events" -> {
                    exchange.responseHeaders.set("Content-Type", "text/event-stream; charset=utf-8")
                    exchange.sendResponseHeaders(200, 0L)
                    exchange.responseBody.use { out ->
                        out.write("id: 2\ndata: {\"runId\":\"$run1Id\",\"seq\":2,\"type\":\"delta\",\"payload\":{\"text\":\"回答完成\"}}\n\n".toByteArray())
                        out.write("id: 3\ndata: {\"runId\":\"$run1Id\",\"seq\":3,\"type\":\"status\",\"payload\":{\"status\":\"succeeded\"}}\n\n".toByteArray())
                        out.flush()
                    }
                    exchange.close()
                }
                "POST /v1/threads/$threadId/title" -> {
                    val body = exchange.requestBody.bufferedReader().readText()
                    val json = Json.parseToJsonElement(body).jsonObject
                    val nextTitle = json["title"]!!.jsonPrimitive.content
                    val nextRevision = threadRevision.incrementAndGet()
                    threadTitle.set(nextTitle)
                    val updated = CloudChatThread(threadId, nextTitle, nextRevision, updatedAt = 100L)
                    respondJson(exchange, 200, """{"thread":${Json.encodeToString(updated)}}""")
                }
                else -> respondJson(exchange, 404, """{"error":"not_found"}""")
            }
        }

        val conversation = MainCloudConversation(
            scope = this,
            autoTitleRefreshDelaysMs = listOf(120L, 200L)
        )
        try {
            assertTrue(conversation.configureOrigin("https://127.0.0.1:${server.address.port}", trust, trust.fingerprint))
            conversation.selectCloud()
            conversation.connect("autotitle@example.invalid", "pw")
            conversation.awaitCondition { it.connected && !it.busy && it.threads.isNotEmpty() }

            conversation.openThread(threadId)
            conversation.awaitCondition { it.conversationId == threadId && it.snapshotFresh && !it.busy }

            assertTrue(conversation.send("第一轮问题", context = JsonObject(emptyMap())))
            conversation.awaitCondition { !it.generating && !it.busy && it.runs.size == 1 && it.runs[0].status == "succeeded" }

            // User immediately renames the thread manually before the refresh timer fires
            conversation.renameOpenedThread("我的自定义标题")
            conversation.awaitCondition { it.conversationTitle == "我的自定义标题" && !it.busy }

            // Simulate server returning a different title if polled; must never overwrite user's rename
            threadTitle.set("不该覆盖的自动标题")
            delay(350L)
            assertEquals("我的自定义标题", conversation.state.value.conversationTitle)
            assertEquals(
                "我的自定义标题",
                conversation.state.value.threads.firstOrNull { it.id == threadId }?.title
            )
        } finally {
            conversation.close()
            server.stop(0)
            pool.shutdownNow()
        }
    }
}
