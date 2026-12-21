package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.presentation.ui.chat.MainCloudConversation
import cn.nabr.chatwithchat.presentation.ui.chat.ModelSelectionOption
import cn.nabr.chatwithchat.presentation.ui.chat.chatModelOptions
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MainCloudDeviceSessionWireTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun deviceReconnectionDoesNotRepostPasswordAndRejectsRevokedOrDifferentAccount() = runBlocking<Unit> {
        withTimeout(30_000) {
            val password = "synthetic-local-fixture"
            val (trusted, tls) = testTls(files.root, password)
            val owner = AtomicReference("account:fixture-a")
            val meStatus = AtomicInteger(200)
            val capability = AtomicReference("better-auth-device-v1")
            val observed = ConcurrentLinkedQueue<String>()
            val failed = ConcurrentLinkedQueue<String>()
            val sessionCookie = CLOUD_SESSION_COOKIE_NAME + "=synthetic-private-loopback"
            val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 1)
            try {
                server.httpsConfigurator = HttpsConfigurator(tls)
                server.createContext("/") { h ->
                    var status = 200
                    val body = h.requestBody.use { it.readBytes().toString(Charsets.UTF_8) }
                    val cookie = h.requestHeaders.getFirst("Cookie")
                    val scope = h.requestHeaders.getFirst("X-CWC-Account-Scope")
                    val route = h.requestMethod + " " + h.requestURI.path
                    observed.add(route)
                    val response = try {
                        when (route) {
                            "GET /auth-mode" -> {
                                check(cookie == null && scope == null)
                                """{"mode":"account","registration":"closed","accountRecallAvailable":true,"accountMemoryControls":true,"atomicTemporaryThreads":true,"accountAuth":""" + JsonPrimitive(capability.get()) + "}"
                            }
                            "POST /api/auth/sign-in/email" -> {
                                check(cookie == null && body.contains("@example.invalid") && body.contains(password))
                                h.responseHeaders.add("Set-Cookie", sessionCookie + "; Max-Age=2592000; Path=/; Secure; HttpOnly")
                                """{"ok":true}"""
                            }
                            "GET /v1/me" -> {
                                check(cookie == sessionCookie && (scope == null || scope == "account:fixture-a"))
                                status = meStatus.get()
                                if (status == 200) """{"accountScope":""" + JsonPrimitive(owner.get()) + "}"
                                else """{"error":"fixture_unavailable"}"""
                            }
                            "GET /v1/threads" -> {
                                check(cookie == sessionCookie && scope == owner.get())
                                """{"accountScope":""" + JsonPrimitive(owner.get()) + ""","threads":[]}"""
                            }
                            "POST /v1/threads" -> {
                                check(cookie == sessionCookie && scope == owner.get() && body.contains("\"temporary\":true"))
                                status = 201
                                """{"thread":{"id":"7edd63fa-ecaf-4fdc-b7e7-2157111c8aac","title":"temp","revision":0,"temporary":true}}"""
                            }
                            "POST /api/auth/sign-out" -> {
                                check(cookie == sessionCookie && scope == "account:fixture-a")
                                meStatus.set(401)
                                """{"ok":true}"""
                            }
                            else -> error("Unscripted synthetic route")
                        }
                    } catch (_: Exception) {
                        status = 500
                        failed.add(route)
                        """{"error":"fixture_assertion"}"""
                    }
                    try {
                        val encoded = response.toByteArray(Charsets.UTF_8)
                        h.responseHeaders.set("Content-Type", "application/json")
                        h.sendResponseHeaders(status, encoded.size.toLong())
                        h.responseBody.use { it.write(encoded) }
                    } finally { h.close() }
                }
                server.start()
                val origin = CloudChatOrigin.parse("https://127.0.0.1:" + server.address.port)
                val profile = MainCloudProfile(origin, trusted)
                val initial = CloudChatClient.signInAccount("synthetic@example.invalid", password, origin, trusted, trusted.fingerprint)
                val first = checkNotNull(initial.resumableSession())
                assertEquals("account:fixture-a", first.accountScope)
                initial.clearSession()
                val record = File(files.root, "synthetic-session")
                val keys = InMemorySessionKeys()
                MainCloudSessionStore(record, keys).write(profile, first)
                val cold = MainCloudSessionStore(record, keys)
                val saved = (cold.read(profile) as MainCloudSessionRead.Valid).value
                val recovered = CloudChatClient.resumeAccount(profile, saved)
                assertTrue(recovered.listThreads().isEmpty())
                assertTrue(recovered.accountMemoryControls)
                assertTrue(recovered.createThread("temp", temporary = true).temporary)

                suspend fun expectStatus(expected: Int) {
                    try {
                        CloudChatClient.resumeAccount(profile, saved).clearSession()
                        throw AssertionError("Expected device session rejection")
                    } catch (error: CloudChatHttpException) { assertEquals(expected, error.status) }
                }
                meStatus.set(503)
                expectStatus(503)
                assertTrue(cold.read(profile) is MainCloudSessionRead.Valid)
                meStatus.set(200)
                owner.set("account:fixture-b")
                try {
                    CloudChatClient.resumeAccount(profile, saved).clearSession()
                    throw AssertionError("Account changed")
                } catch (_: CloudSessionRejected) { }
                owner.set("account:fixture-a")
                val requests = observed.size
                capability.set("unknown")
                try {
                    CloudChatClient.resumeAccount(profile, saved).clearSession()
                    throw AssertionError("Missing device protocol")
                } catch (error: IOException) { assertFalse(error is CloudSessionRejected) }
                assertEquals(listOf("GET /auth-mode"), observed.drop(requests))
                capability.set("better-auth-device-v1")
                recovered.signOut()
                expectStatus(401)
                assertEquals(1, observed.count { it == "POST /api/auth/sign-in/email" })
                assertEquals(1, observed.count { it == "POST /api/auth/sign-out" })
                assertTrue(failed.isEmpty())
            } finally { server.stop(0) }
        }
    }

    @Test
    fun homeSendCreatesOnceAndRestoredAccountCanReopenWithoutResending() = runBlocking<Unit> {
        withTimeout(30_000) {
            val password = "synthetic-local-fixture"
            val (trust, tls) = testTls(files.root, password)
            val thread = CloudChatThread("7edd63fa-ecaf-4fdc-b7e7-2157111c8aac", "Hello", 0)
            val modelId = "1a70c655-c229-446c-9c41-a419c3e6400b"
            val turn = AtomicReference<CloudChatRun?>()
            val listStatus = AtomicInteger(200)
            val creates = AtomicInteger()
            val sends = AtomicInteger()
            val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 1)
            server.httpsConfigurator = HttpsConfigurator(tls)
            server.createContext("/") { request ->
                val body = request.requestBody.bufferedReader().use { it.readText() }
                var status = 200
                val current = thread.copy(revision = sends.get())
                val response = when (request.requestMethod + " " + request.requestURI.path) {
                    "GET /auth-mode" -> """{"mode":"account","registration":"closed","accountAuth":"better-auth-device-v1","accountByok":"openai-compatible-v1","accountByokRoles":["answer"]}"""
                    "POST /api/auth/sign-in/email" -> {
                        request.responseHeaders.add("Set-Cookie", "$CLOUD_SESSION_COOKIE_NAME=synthetic-loopback; Max-Age=2592000; Path=/; Secure; HttpOnly")
                        """{"ok":true}"""
                    }
                    "GET /v1/me" -> """{"accountScope":"account:fixture-a"}"""
                    "GET /v1/models" -> """{"models":[{"id":"$modelId","label":"Test model","upstreamModel":"fixture","revision":1,"baseUrl":"https://provider.example.com/v1"}]}"""
                    "GET /v1/model-roles/answer" -> """{"modelConfigId":"$modelId","revision":1}"""
                    "GET /v1/threads" -> {
                        status = listStatus.get()
                        val threads = if (creates.get() == 0) emptyList() else listOf(current)
                        """{"accountScope":"account:fixture-a","threads":${Json.encodeToString(threads)}}"""
                    }
                    "POST /v1/threads" -> {
                        creates.incrementAndGet()
                        status = 201
                        """{"thread":${Json.encodeToString(thread)}}"""
                    }
                    "GET /v1/threads/${thread.id}" -> Json.encodeToString(CloudChatSnapshot(current, listOfNotNull(turn.get())))
                    "POST /v1/threads/${thread.id}/runs" -> {
                        val draft = Json.decodeFromString<CloudChatDraft>(body)
                        val result = CloudChatRun("5e30e176-1c99-4562-a5e7-030bcabcaef8", draft.clientTurnId,
                            "succeeded", draft.input, "Reply", 2, modelConfigId = modelId)
                        turn.set(result)
                        status = 202
                        Json.encodeToString(CloudChatStart(result, sends.incrementAndGet()))
                    }
                    else -> { status = 404; "{}" }
                }
                val bytes = response.toByteArray()
                request.responseHeaders.set("Content-Type", "application/json")
                request.sendResponseHeaders(status, bytes.size.toLong())
                request.responseBody.use { it.write(bytes) }
                request.close()
            }
            server.start()
            val profile = MainCloudProfileStore(File(files.root, "profile"))
            val vault = MainCloudSessionStore(File(files.root, "session"), InMemorySessionKeys())
            val home = MainCloudConversation(this, profile, vault)
            try {
                assertTrue(home.configureOrigin("https://127.0.0.1:${server.address.port}", trust, trust.fingerprint))
                home.selectCloud()
                home.connect("fixture@example.invalid", password)
                val signedIn = home.state.first { !it.busy }
                assertTrue(signedIn.note, signedIn.cloudHome && signedIn.canStartCloud)
                assertEquals(0, creates.get())
                val direct = ModelSelectionOption(modelId, "Test model", "fixture", selected = true)
                val options = signedIn.chatModelOptions(listOf(direct), true)
                assertTrue(options.single { it.selected }.isCloud)
                assertTrue(home.selectHomeModel(direct))
                assertFalse(home.startCloudChat("local draft", signedIn))
                assertTrue(home.selectHomeModel(options.single { it.isCloud }))
                assertFalse(home.startCloudChat("stale", signedIn.copy(accountEpoch = -1)))
                assertFalse(home.startCloudChat(" ", signedIn))
                assertTrue(home.startCloudChat("Hello", signedIn))
                assertFalse(home.startCloudChat("Hello", signedIn))
                val sent = home.state.first { !it.busy }
                assertFalse(sent.note, sent.unresolved)
                assertNull(sent.pendingInput)
                assertEquals("Hello", sent.runs.single().input)
                assertEquals(thread.id, sent.threads.single().id)
                home.close()
                val restored = MainCloudConversation(this, profile, vault)
                try {
                    restored.restoreSavedSession()
                    val account = restored.state.first { !it.busy }
                    assertTrue(account.note, account.cloudHome && account.canStartCloud)
                    restored.selectCloud()
                    restored.openThread(account.threads.single().id)
                    assertEquals("Reply", restored.state.first { !it.busy }.runs.single().text)
                    assertEquals(1, creates.get())
                    assertEquals(1, sends.get())
                    listStatus.set(401)
                    restored.refreshDrawer()
                    val expired = restored.state.first { !it.connected }
                    assertTrue(expired.cloudHome && expired.needsLogin)
                    assertTrue(expired.threads.isEmpty() && expired.runs.isEmpty())
                    assertFalse(restored.startCloudChat("stale account", account))
                } finally {
                    restored.close()
                }
            } finally {
                home.close()
                server.stop(0)
            }
        }
    }

    private fun testTls(folder: File, password: String): Pair<CloudChatTlsTrust, SSLContext> {
        val keytool = File(System.getProperty("java.home"),
            if (System.getProperty("os.name").startsWith("Windows")) "bin/keytool.exe" else "bin/keytool")
        val file = File(folder, "temporary.p12")
        val process = ProcessBuilder(keytool.absolutePath, "-genkeypair", "-alias", "fixture",
            "-keyalg", "RSA", "-keysize", "2048", "-validity", "1", "-dname", "CN=Local synthetic test",
            "-ext", "san=ip:127.0.0.1", "-ext", "eku=serverAuth", "-ext", "bc=ca:false",
            "-storetype", "PKCS12", "-keystore", file.absolutePath,
            "-storepass", password, "-keypass", password, "-noprompt")
            .redirectErrorStream(true).redirectOutput(File(folder, "synthetic-keytool.txt")).start()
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
}
