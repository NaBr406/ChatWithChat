package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CLOUD_SESSION_COOKIE_NAME
import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import cn.nabr.chatwithchat.data.cloud.CloudChatThread
import cn.nabr.chatwithchat.data.cloud.CloudChatTlsTrust
import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.cloud.CloudThreadCacheStore
import cn.nabr.chatwithchat.data.cloud.InMemoryCloudThreadCacheBackend
import cn.nabr.chatwithchat.data.cloud.InMemorySessionKeys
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MainCloudThreadSwitchingTest {
    @get:Rule val temporary = TemporaryFolder()

    private val accountScope = "account:switch-test"
    private val threadAId = "00000000-0000-4000-8000-000000000011"
    private val threadBId = "00000000-0000-4000-8000-000000000022"
    private val runAId = "00000000-0000-4000-8000-000000000111"
    private val runBId = "00000000-0000-4000-8000-000000000222"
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
        val file = File(folder, "switch-tls-${System.nanoTime()}.p12")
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
                    """{"mode":"account","registration":"closed","accountAuth":"better-auth-device-v1","accountBootstrap":"v1","accountByok":"openai-compatible-v1","accountByokRoles":["answer"]}"""
                )
                "POST /api/auth/sign-in/email" -> {
                    exchange.responseHeaders.add(
                        "Set-Cookie",
                        "$CLOUD_SESSION_COOKIE_NAME=synthetic-cookie; Max-Age=2592000; Path=/; Secure; HttpOnly"
                    )
                    respondJson(exchange, 200, """{"ok":true}""")
                }
                "GET /v1/me" -> respondJson(
                    exchange,
                    200,
                    """{"accountScope":"$accountScope","email":"user@example.invalid","name":"Test User","avatarEditable":false}"""
                )
                else -> handler(exchange, key)
            }
        }
        server.start()
        return Triple(server, trust, pool)
    }

    @Test
    fun switchingAwayWhileGeneratingKeepsBackgroundRunAliveAndReattachesOnReturn() = runBlocking(Dispatchers.Default) {
        val password = "synthetic-switch-pass"
        val firstChunkDelivered = CountDownLatch(1)
        val finishStream = CountDownLatch(1)
        val clientTurnA = AtomicReference<String>("")
        val streamCompleted = AtomicBoolean(false)

        val threadAInitial = CloudChatThread(threadAId, "Thread A", 1, archived = false, memoryEnabled = false)
        val threadB = CloudChatThread(threadBId, "Thread B", 1, archived = false, memoryEnabled = false)
        val existingRunB = CloudChatRun(
            id = runBId,
            clientTurnId = "00000000-0000-4000-8000-000000000999",
            status = "succeeded",
            input = "Hello B",
            text = "Reply from B",
            lastSeq = 2,
            modelConfigId = model.id
        )

        val (server, trust, pool) = startServer(password) { exchange, key ->
            when (key) {
                "GET /v1/bootstrap" -> {
                    val body = """{"accountScope":"$accountScope","account":{"accountScope":"$accountScope","email":"user@example.invalid","name":"Test User","avatarEditable":false},"threads":${Json.encodeToString(listOf(threadAInitial, threadB))},"models":{"models":${Json.encodeToString(listOf(model))},"customHeadersSupported":true,"fullOpenAiUrlSupported":true},"answerRole":{"modelConfigId":"${model.id}","revision":1}}"""
                    respondJson(exchange, 200, body)
                }
                "GET /v1/threads/$threadAId" -> {
                    val snapshot = if (streamCompleted.get()) {
                        val doneRun = CloudChatRun(
                            id = runAId,
                            clientTurnId = clientTurnA.get(),
                            status = "succeeded",
                            input = "Question for A",
                            text = "Part 1 + Part 2",
                            lastSeq = 4,
                            modelConfigId = model.id
                        )
                        """{"thread":${Json.encodeToString(threadAInitial.copy(revision = 2))},"runs":${Json.encodeToString(listOf(doneRun))}}"""
                    } else {
                        """{"thread":${Json.encodeToString(threadAInitial)},"runs":[]}"""
                    }
                    respondJson(exchange, 200, snapshot)
                }
                "GET /v1/threads/$threadBId" -> {
                    respondJson(
                        exchange,
                        200,
                        """{"thread":${Json.encodeToString(threadB)},"runs":${Json.encodeToString(listOf(existingRunB))}}"""
                    )
                }
                "POST /v1/threads/$threadAId/runs" -> {
                    val reqBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
                    val parsed = Json.parseToJsonElement(reqBody).jsonObject
                    val turnId = parsed["clientTurnId"]!!.jsonPrimitive.content
                    val input = parsed["input"]!!.jsonPrimitive.content
                    clientTurnA.set(turnId)
                    val accepted = CloudChatRun(
                        id = runAId,
                        clientTurnId = turnId,
                        status = "running",
                        input = input,
                        text = "",
                        lastSeq = 1,
                        modelConfigId = model.id
                    )
                    respondJson(exchange, 202, """{"revision":2,"run":${Json.encodeToString(accepted)}}""")
                }
                "GET /v1/runs/$runAId/events" -> {
                    exchange.responseHeaders.set("Content-Type", "text/event-stream")
                    exchange.sendResponseHeaders(200, 0L)
                    exchange.responseBody.use { out ->
                        val event1 = """id: 2
data: {"runId":"$runAId","seq":2,"type":"delta","payload":{"text":"Part 1"}}

"""
                        out.write(event1.toByteArray(Charsets.UTF_8))
                        out.flush()
                        firstChunkDelivered.countDown()
                        assertTrue(finishStream.await(10, TimeUnit.SECONDS))
                        streamCompleted.set(true)
                        val event2 = """id: 3
data: {"runId":"$runAId","seq":3,"type":"delta","payload":{"text":" + Part 2"}}

id: 4
data: {"runId":"$runAId","seq":4,"type":"status","payload":{"status":"succeeded"}}

"""
                        out.write(event2.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                    exchange.close()
                }
                else -> respondJson(exchange, 404, """{"code":"not_found"}""")
            }
        }

        val controller = MainCloudConversation(
            scope = this,
            threadCacheStore = CloudThreadCacheStore(InMemoryCloudThreadCacheBackend(), InMemorySessionKeys())
        )
        try {
            assertTrue(controller.configureOrigin("https://127.0.0.1:${server.address.port}", trust, trust.fingerprint))
            controller.selectCloud()
            controller.connect("user@example.invalid", password)
            controller.awaitCondition { it.connected && !it.busy }

            // Open Thread A and start generating.
            controller.openThread(threadAId)
            controller.awaitCondition { it.conversationId == threadAId && it.snapshotFresh && !it.busy }
            assertTrue(controller.send("Question for A"))
            assertTrue(firstChunkDelivered.await(10, TimeUnit.SECONDS))
            val runningA = controller.awaitCondition {
                it.conversationId == threadAId && it.generating && it.runs.lastOrNull()?.text == "Part 1"
            }
            assertEquals(setOf(threadAId), runningA.runningThreadIds)

            // Switch directly to Thread B while Thread A is still streaming.
            controller.openThread(threadBId)
            val viewingB = controller.awaitCondition {
                it.conversationId == threadBId && it.snapshotFresh && !it.busy
            }
            assertFalse(viewingB.generating)
            assertFalse(viewingB.unresolved)
            assertEquals(listOf("Reply from B"), viewingB.runs.map { it.text })
            assertEquals(setOf(threadAId), viewingB.runningThreadIds)

            // Switch back to Thread A and verify seamless reattachment to the in-progress stream.
            controller.openThread(threadAId)
            val backInA = controller.awaitCondition { it.conversationId == threadAId }
            assertTrue(backInA.generating)
            assertTrue(backInA.busy)
            assertEquals("Part 1", backInA.runs.last().text)

            // Allow Thread A's stream to complete and verify final state.
            finishStream.countDown()
            val finishedA = controller.awaitCondition {
                it.conversationId == threadAId && !it.generating && !it.busy && !it.unresolved
            }
            assertEquals("Part 1 + Part 2", finishedA.runs.last().text)
            assertTrue(finishedA.runningThreadIds.isEmpty())
        } finally {
            finishStream.countDown()
            controller.close()
            server.stop(0)
            pool.shutdownNow()
        }
    }

    @Test
    fun unresolvedSendInOneThreadDoesNotBlockSwitchingOrStartingNewChat() = runBlocking(Dispatchers.Default) {
        val password = "synthetic-unresolved-pass"
        val threadA = CloudChatThread(threadAId, "Thread A", 1, archived = false, memoryEnabled = false)
        val threadB = CloudChatThread(threadBId, "Thread B", 1, archived = false, memoryEnabled = false)
        val runB = CloudChatRun(
            id = runBId,
            clientTurnId = "00000000-0000-4000-8000-000000000888",
            status = "succeeded",
            input = "Hello B",
            text = "B is unaffected",
            lastSeq = 1,
            modelConfigId = model.id
        )

        val (server, trust, pool) = startServer(password) { exchange, key ->
            when (key) {
                "GET /v1/bootstrap" -> {
                    val body = """{"accountScope":"$accountScope","account":{"accountScope":"$accountScope","email":"user@example.invalid","name":"Test User","avatarEditable":false},"threads":${Json.encodeToString(listOf(threadA, threadB))},"models":{"models":${Json.encodeToString(listOf(model))},"customHeadersSupported":true,"fullOpenAiUrlSupported":true},"answerRole":{"modelConfigId":"${model.id}","revision":1}}"""
                    respondJson(exchange, 200, body)
                }
                "GET /v1/threads/$threadAId" -> respondJson(
                    exchange,
                    200,
                    """{"thread":${Json.encodeToString(threadA)},"runs":[]}"""
                )
                "GET /v1/threads/$threadBId" -> respondJson(
                    exchange,
                    200,
                    """{"thread":${Json.encodeToString(threadB)},"runs":${Json.encodeToString(listOf(runB))}}"""
                )
                "POST /v1/threads/$threadAId/runs" -> respondJson(exchange, 500, """{"code":"internal_error"}""")
                else -> respondJson(exchange, 404, """{"code":"not_found"}""")
            }
        }

        val controller = MainCloudConversation(scope = this)
        try {
            assertTrue(controller.configureOrigin("https://127.0.0.1:${server.address.port}", trust, trust.fingerprint))
            controller.selectCloud()
            controller.connect("user@example.invalid", password)
            controller.awaitCondition { it.connected && !it.busy }

            // Trigger an unresolved send in Thread A.
            controller.openThread(threadAId)
            controller.awaitCondition { it.conversationId == threadAId && it.snapshotFresh && !it.busy }
            assertTrue(controller.send("Uncertain message"))
            val unresolvedA = controller.awaitCondition { it.conversationId == threadAId && !it.busy && it.unresolved }
            assertEquals("Uncertain message", unresolvedA.pendingInput)

            // Switching to Thread B must succeed with clean state.
            controller.openThread(threadBId)
            val viewingB = controller.awaitCondition { it.conversationId == threadBId && it.snapshotFresh && !it.busy }
            assertFalse(viewingB.unresolved)
            assertEquals(listOf("B is unaffected"), viewingB.runs.map { it.text })

            // Leaving to new-chat screen must allow starting a new cloud chat.
            controller.leaveConversation()
            val home = controller.state.value
            assertFalse(home.conversation)
            assertFalse(home.unresolved)
            assertTrue(home.canStartCloud)

            // Returning to Thread A must preserve its unresolved state for explicit user verification.
            controller.openThread(threadAId)
            val backInA = controller.awaitCondition { it.conversationId == threadAId }
            assertTrue(backInA.unresolved)
            assertFalse(backInA.busy)
            assertEquals("Uncertain message", backInA.pendingInput)
        } finally {
            controller.close()
            server.stop(0)
            pool.shutdownNow()
        }
    }

    @Test
    fun unconfirmedDeleteInOneThreadDoesNotBlockSwitchingAndClearsOnReopen() = runBlocking(Dispatchers.Default) {
        val password = "synthetic-delete-pass"
        val threadA = CloudChatThread(threadAId, "Thread A", 1, archived = false, memoryEnabled = false)
        val threadB = CloudChatThread(threadBId, "Thread B", 1, archived = false, memoryEnabled = false)

        val (server, trust, pool) = startServer(password) { exchange, key ->
            when (key) {
                "GET /v1/bootstrap" -> {
                    val body = """{"accountScope":"$accountScope","account":{"accountScope":"$accountScope","email":"user@example.invalid","name":"Test User","avatarEditable":false},"threads":${Json.encodeToString(listOf(threadA, threadB))},"models":{"models":${Json.encodeToString(listOf(model))},"customHeadersSupported":true,"fullOpenAiUrlSupported":true},"answerRole":{"modelConfigId":"${model.id}","revision":1}}"""
                    respondJson(exchange, 200, body)
                }
                "GET /v1/threads/$threadAId" -> respondJson(
                    exchange,
                    200,
                    """{"thread":${Json.encodeToString(threadA)},"runs":[]}"""
                )
                "GET /v1/threads/$threadBId" -> respondJson(
                    exchange,
                    200,
                    """{"thread":${Json.encodeToString(threadB)},"runs":[]}"""
                )
                "POST /v1/threads/$threadAId/delete" -> respondJson(exchange, 500, """{"code":"internal_error"}""")
                else -> respondJson(exchange, 404, """{"code":"not_found"}""")
            }
        }

        val controller = MainCloudConversation(scope = this)
        try {
            assertTrue(controller.configureOrigin("https://127.0.0.1:${server.address.port}", trust, trust.fingerprint))
            controller.selectCloud()
            controller.connect("user@example.invalid", password)
            controller.awaitCondition { it.connected && !it.busy }

            controller.openThread(threadAId)
            controller.awaitCondition { it.conversationId == threadAId && it.snapshotFresh && !it.busy }
            controller.deleteOpenedThread(threadAId)
            controller.awaitCondition { it.conversationId == threadAId && it.deleteUnconfirmed && it.note.isNotBlank() }

            // Switching to Thread B must not be blocked by Thread A's unconfirmed delete.
            controller.openThread(threadBId)
            val viewingB = controller.awaitCondition { it.conversationId == threadBId && it.snapshotFresh && !it.busy }
            assertFalse(viewingB.deleteUnconfirmed)

            // Reopening Thread A reconciles via server snapshot and clears deleteUnconfirmed.
            controller.openThread(threadAId)
            val reopenedA = controller.awaitCondition { it.conversationId == threadAId && it.snapshotFresh && !it.busy }
            assertFalse(reopenedA.deleteUnconfirmed)
        } finally {
            controller.close()
            server.stop(0)
            pool.shutdownNow()
        }
    }

    @Test
    fun rapidThreadSwitchCancelsStaleLoadWithoutBlocking() = runBlocking(Dispatchers.Default) {
        val password = "synthetic-rapid-pass"
        val threadAStarted = CountDownLatch(1)
        val releaseThreadA = CountDownLatch(1)
        val threadA = CloudChatThread(threadAId, "Slow Thread A", 1, archived = false, memoryEnabled = false)
        val threadB = CloudChatThread(threadBId, "Fast Thread B", 1, archived = false, memoryEnabled = false)

        val (server, trust, pool) = startServer(password) { exchange, key ->
            when (key) {
                "GET /v1/bootstrap" -> {
                    val body = """{"accountScope":"$accountScope","account":{"accountScope":"$accountScope","email":"user@example.invalid","name":"Test User","avatarEditable":false},"threads":${Json.encodeToString(listOf(threadA, threadB))},"models":{"models":${Json.encodeToString(listOf(model))},"customHeadersSupported":true,"fullOpenAiUrlSupported":true},"answerRole":{"modelConfigId":"${model.id}","revision":1}}"""
                    respondJson(exchange, 200, body)
                }
                "GET /v1/threads/$threadAId" -> {
                    threadAStarted.countDown()
                    releaseThreadA.await(10, TimeUnit.SECONDS)
                    respondJson(exchange, 200, """{"thread":${Json.encodeToString(threadA)},"runs":[]}""")
                }
                "GET /v1/threads/$threadBId" -> respondJson(
                    exchange,
                    200,
                    """{"thread":${Json.encodeToString(threadB)},"runs":[]}"""
                )
                else -> respondJson(exchange, 404, """{"code":"not_found"}""")
            }
        }

        val controller = MainCloudConversation(scope = this)
        try {
            assertTrue(controller.configureOrigin("https://127.0.0.1:${server.address.port}", trust, trust.fingerprint))
            controller.selectCloud()
            controller.connect("user@example.invalid", password)
            controller.awaitCondition { it.connected && !it.busy }

            // Start loading slow Thread A, then immediately switch to Thread B.
            controller.openThread(threadAId)
            assertTrue(threadAStarted.await(10, TimeUnit.SECONDS))
            controller.openThread(threadBId)
            val viewingB = controller.awaitCondition { it.conversationId == threadBId && it.snapshotFresh && !it.busy }
            assertEquals("Fast Thread B", viewingB.conversationTitle)

            // Releasing stale Thread A response must not hijack Thread B.
            releaseThreadA.countDown()
            delay(150L)
            assertEquals(threadBId, controller.state.value.conversationId)
            assertEquals("Fast Thread B", controller.state.value.conversationTitle)
        } finally {
            releaseThreadA.countDown()
            controller.close()
            server.stop(0)
            pool.shutdownNow()
        }
    }
}
