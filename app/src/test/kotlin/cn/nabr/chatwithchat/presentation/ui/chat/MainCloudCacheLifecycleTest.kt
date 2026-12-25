package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CLOUD_SESSION_COOKIE_NAME
import cn.nabr.chatwithchat.data.cloud.CloudAnswerRole
import cn.nabr.chatwithchat.data.cloud.CloudBootstrapCache
import cn.nabr.chatwithchat.data.cloud.CloudCapabilitiesCache
import cn.nabr.chatwithchat.data.cloud.CloudChatOrigin
import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import cn.nabr.chatwithchat.data.cloud.CloudChatSnapshot
import cn.nabr.chatwithchat.data.cloud.CloudChatThread
import cn.nabr.chatwithchat.data.cloud.CloudChatTlsTrust
import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.cloud.CloudThreadCacheStore
import cn.nabr.chatwithchat.data.cloud.InMemoryCloudThreadCacheBackend
import cn.nabr.chatwithchat.data.cloud.InMemorySessionKeys
import cn.nabr.chatwithchat.data.cloud.MAIN_CLOUD_AVATAR_CACHE_FILE
import cn.nabr.chatwithchat.data.cloud.MAIN_CLOUD_BOOTSTRAP_CACHE_FILE
import cn.nabr.chatwithchat.data.cloud.MainCloudBootstrapCacheStore
import cn.nabr.chatwithchat.data.cloud.MainCloudProfile
import cn.nabr.chatwithchat.data.cloud.MainCloudProfileStore
import cn.nabr.chatwithchat.data.cloud.MainCloudSavedSession
import cn.nabr.chatwithchat.data.cloud.MainCloudSessionStore
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.InetSocketAddress
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MainCloudCacheLifecycleTest {
    @get:Rule val temporary = TemporaryFolder()

    private val unreachableOrigin = CloudChatOrigin.parse("https://127.0.0.1:1")
    private val profile = MainCloudProfile(unreachableOrigin)
    private val accountScope = "account:offline-user"
    private val threadId = "00000000-0000-4000-8000-000000000001"
    private val model = CloudModelRef(
        id = "11111111-1111-4111-8111-111111111111",
        label = "Cached Model",
        upstreamModel = "gpt-5-mini",
        revision = 1,
        baseUrl = "https://api.openai.com/v1",
        protocol = "openai"
    )

    private fun savedSession(): MainCloudSavedSession {
        val cookie = Cookie.Builder()
            .name(CLOUD_SESSION_COOKIE_NAME)
            .value("synthetic-device-cookie-value")
            .hostOnlyDomain(unreachableOrigin.host)
            .path("/")
            .secure()
            .httpOnly()
            .expiresAt(System.currentTimeMillis() + 3_600_000L)
            .build()
        return MainCloudSavedSession(accountScope, cookie)
    }

    private suspend fun MainCloudConversation.awaitIdle(): MainCloudState {
        withTimeout(10_000L) {
            while (state.value.busy) delay(15L)
        }
        return state.value
    }

    @Test
    fun offlineRestoreHydratesCachesReadOnlyAndBlocksMutations() = runBlocking(Dispatchers.Default) {
        val profileStore = MainCloudProfileStore(File(temporary.root, "profile")).apply { write(profile) }
        val sessionKeys = InMemorySessionKeys()
        val sessionStore = MainCloudSessionStore(File(temporary.root, "session"), sessionKeys).apply {
            write(profile, savedSession())
        }
        val bootstrapKeys = InMemorySessionKeys()
        val bootstrapStore = MainCloudBootstrapCacheStore(
            File(temporary.root, MAIN_CLOUD_BOOTSTRAP_CACHE_FILE),
            File(temporary.root, MAIN_CLOUD_AVATAR_CACHE_FILE),
            bootstrapKeys
        )
        val threadBackend = InMemoryCloudThreadCacheBackend()
        val threadStore = CloudThreadCacheStore(threadBackend, InMemorySessionKeys())

        val cachedBootstrap = CloudBootstrapCache(
            cachedAtMs = System.currentTimeMillis(),
            etag = "\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\"",
            capabilities = CloudCapabilitiesCache(
                supportsDeviceSessions = true,
                byok = true,
                richTurns = true,
                answerRoleAvailable = true,
                byokProtocols = setOf("openai")
            ),
            accountEmail = "offline@example.invalid",
            accountName = "Offline User",
            cloudModels = listOf(model),
            answerRole = CloudAnswerRole(model.id, 1),
            selectedCloudModelId = model.id,
            selectedCloudModelIds = listOf(model.id)
        )
        assertTrue(bootstrapStore.write(profile, accountScope, cachedBootstrap))
        val cachedThread = CloudChatThread(threadId, "Cached Conversation", 3, archived = false, memoryEnabled = true)
        val cachedSnapshot = CloudChatSnapshot(
            thread = cachedThread,
            runs = listOf(
                CloudChatRun(
                    id = "22222222-2222-4222-8222-222222222222",
                    clientTurnId = "turn_1",
                    status = "succeeded",
                    input = "Offline question",
                    text = "Offline cached reply",
                    lastSeq = 2,
                    modelConfigId = model.id
                )
            )
        )
        threadStore.writeThreads(profile, accountScope, listOf(cachedThread))
        assertTrue(threadStore.writeSnapshot(profile, accountScope, cachedSnapshot))

        val controller = MainCloudConversation(
            scope = this,
            profileStore = profileStore,
            sessionStore = sessionStore,
            bootstrapCacheStore = bootstrapStore,
            threadCacheStore = threadStore
        )
        try {
            controller.restoreSavedSession()
            val settled = controller.awaitIdle()

            // Offline restore keeps hydrated config and thread list, while remaining read-only.
            assertFalse(settled.connected)
            assertTrue(settled.cacheHydrated)
            assertTrue(settled.isOfflineCached)
            assertFalse(settled.canStartCloud)
            assertEquals("offline@example.invalid", settled.accountEmail)
            assertEquals(listOf(model), settled.cloudModels)
            assertEquals(listOf(cachedThread), settled.threads)

            // Opening a cached thread offline renders cached messages read-only.
            controller.selectCloud(restore = false)
            controller.openThread(threadId)
            val opened = controller.awaitIdle()
            assertTrue(opened.conversation)
            assertFalse(opened.snapshotFresh)
            assertFalse(opened.threadLoading)
            assertEquals("Offline cached reply", opened.runs.single().text)

            // Mutations remain strictly blocked while offline.
            assertFalse(controller.send("must not send offline"))

            // Disconnecting wipes L1 and L2 persistent caches completely.
            controller.disconnect()
            controller.awaitIdle()
            assertNull(bootstrapStore.read(profile, accountScope))
            assertTrue(threadStore.readThreads(profile, accountScope).isEmpty())
            assertNull(threadStore.readSnapshot(profile, accountScope, threadId))
        } finally {
            controller.close()
        }
    }

    @Test
    fun bootstrap200PopulatesCachesAndColdRestartUses304NotModified() = runBlocking(Dispatchers.Default) {
        val password = "synthetic-bootstrap-pass"
        val (trust, tls) = testTls(temporary.root, password)
        val observed = CopyOnWriteArrayList<String>()
        val etag = "\"0123456789abcdef0123456789abcdef\""
        val cachedThread = CloudChatThread(threadId, "Bootstrap Thread", 2, archived = false)
        val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 4)
        server.httpsConfigurator = HttpsConfigurator(tls)
        server.createContext("/") { request ->
            val path = request.requestURI.path
            observed.add("${request.requestMethod} $path")
            var status = 200
            val response = when ("${request.requestMethod} $path") {
                "GET /auth-mode" -> """{"mode":"account","registration":"closed","accountAuth":"better-auth-device-v1","accountBootstrap":"v1","accountByok":"openai-compatible-v1","accountByokRoles":["answer"]}"""
                "POST /api/auth/sign-in/email" -> {
                    request.responseHeaders.add("Set-Cookie", "$CLOUD_SESSION_COOKIE_NAME=synthetic-loopback; Max-Age=2592000; Path=/; Secure; HttpOnly")
                    """{"ok":true}"""
                }
                "GET /v1/me" -> """{"accountScope":"$accountScope","email":"boot@example.invalid","name":"Boot User","avatarEditable":true}"""
                "GET /v1/bootstrap" -> {
                    val incoming = request.requestHeaders.getFirst("If-None-Match")
                    request.responseHeaders.set("ETag", etag)
                    if (incoming == etag) {
                        status = 304
                        ""
                    } else {
                        """{"accountScope":"$accountScope","account":{"accountScope":"$accountScope","email":"boot@example.invalid","name":"Boot User","avatarEditable":true},"threads":${Json.encodeToString(listOf(cachedThread))},"models":{"models":${Json.encodeToString(listOf(model))},"customHeadersSupported":true,"fullOpenAiUrlSupported":true},"answerRole":{"modelConfigId":"${model.id}","revision":1}}"""
                    }
                }
                else -> {
                    status = 404
                    "{}"
                }
            }
            if (status == 304) {
                request.sendResponseHeaders(304, -1)
            } else {
                val bytes = response.toByteArray()
                request.responseHeaders.set("Content-Type", "application/json")
                request.sendResponseHeaders(status, bytes.size.toLong())
                request.responseBody.use { it.write(bytes) }
            }
            request.close()
        }
        server.start()
        try {
            val profileStore = MainCloudProfileStore(File(temporary.root, "boot-profile"))
            val sessionStore = MainCloudSessionStore(File(temporary.root, "boot-session"), InMemorySessionKeys())
            val bootstrapStore = MainCloudBootstrapCacheStore(
                File(temporary.root, "boot-cache"),
                File(temporary.root, "boot-avatar"),
                InMemorySessionKeys()
            )
            val threadStore = CloudThreadCacheStore(InMemoryCloudThreadCacheBackend(), InMemorySessionKeys())

            val first = MainCloudConversation(
                scope = this,
                profileStore = profileStore,
                sessionStore = sessionStore,
                bootstrapCacheStore = bootstrapStore,
                threadCacheStore = threadStore
            )
            try {
                assertTrue(first.configureOrigin("https://127.0.0.1:${server.address.port}", trust, trust.fingerprint))
                first.selectCloud()
                first.connect("boot@example.invalid", password)
                val signedIn = first.awaitIdle()
                assertTrue(signedIn.note, signedIn.connected && signedIn.canStartCloud)
                assertEquals("boot@example.invalid", signedIn.accountEmail)
                assertEquals(listOf(model), signedIn.cloudModels)
                assertEquals(listOf(cachedThread), signedIn.threads)
                // Give async cache persistence a moment to flush on Dispatchers.IO.
                withTimeout(5_000L) {
                    val activeProfile = (profileStore.read() as cn.nabr.chatwithchat.data.cloud.MainCloudProfileRead.Valid).profile
                    while (bootstrapStore.read(activeProfile, accountScope)?.etag != etag) delay(15L)
                }
            } finally {
                first.close()
            }

            val beforeRestart = observed.size
            val second = MainCloudConversation(
                scope = this,
                profileStore = profileStore,
                sessionStore = sessionStore,
                bootstrapCacheStore = bootstrapStore,
                threadCacheStore = threadStore
            )
            try {
                second.restoreSavedSession()
                val restored = second.awaitIdle()
                assertTrue(restored.note, restored.connected && restored.canStartCloud)
                assertFalse(restored.cacheHydrated)
                assertEquals("boot@example.invalid", restored.accountEmail)
                assertEquals(listOf(model), restored.cloudModels)
                assertEquals(listOf(cachedThread), restored.threads)
                // Cold restart should only hit /auth-mode and /v1/bootstrap (304), never /v1/models or /v1/threads.
                assertEquals(listOf("GET /auth-mode", "GET /v1/bootstrap"), observed.drop(beforeRestart))
            } finally {
                second.close()
            }
        } finally {
            server.stop(0)
        }
    }

    private fun testTls(folder: File, password: String): Pair<CloudChatTlsTrust, SSLContext> {
        val keytool = File(System.getProperty("java.home"),
            if (System.getProperty("os.name").orEmpty().startsWith("Windows")) "bin/keytool.exe" else "bin/keytool")
        val file = File(folder, "boot-tls.p12")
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
