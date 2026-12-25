package cn.nabr.chatwithchat.data.cloud

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.InetSocketAddress
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CloudMemoryOverviewWireTest {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun negotiatesMemoryOverviewAndToolsAndExecutesFullWireLifecycle() = runBlocking {
        withTimeout(30_000) {
            val password = "synthetic-memory-wire-pass"
            val (trusted, tls) = memoryTestTls(files.root, password)
            val sessionCookie = "$CLOUD_SESSION_COOKIE_NAME=synthetic-mem-cookie"
            val noteId = "11111111-1111-4111-8111-111111111111"
            val threadId = "22222222-2222-4222-8222-222222222222"
            val clearedIncludeNotes = AtomicBoolean(false)
            val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 1)
            try {
                server.httpsConfigurator = HttpsConfigurator(tls)
                server.createContext("/") { h ->
                    var status = 200
                    val body = h.requestBody.use { it.readBytes().toString(Charsets.UTF_8) }
                    val cookie = h.requestHeaders.getFirst("Cookie")
                    val scope = h.requestHeaders.getFirst("X-CWC-Account-Scope")
                    val route = "${h.requestMethod} ${h.requestURI.path}"
                    val response = when (route) {
                        "GET /auth-mode" -> """{
                            "mode":"account",
                            "registration":"closed",
                            "accountAuth":"better-auth-device-v1",
                            "accountByok":"openai-compatible-v1",
                            "chatTurnContext":"v1",
                            "accountMcp":"streamable-http-v1",
                            "accountRecallAvailable":true,
                            "accountMemoryControls":true,
                            "accountNativeMemory":"byok-mastra-v1",
                            "accountNativeRoles":["observer","reflector"],
                            "accountMemoryOverview":"v1",
                            "cloudMemoryTools":"v1"
                        }"""
                        "POST /api/auth/sign-in/email" -> {
                            h.responseHeaders.add("Set-Cookie", "$sessionCookie; Max-Age=2592000; Path=/; Secure; HttpOnly")
                            """{"ok":true}"""
                        }
                        "GET /v1/me" -> {
                            check(cookie == sessionCookie)
                            """{"accountScope":"account:mem-1","email":"mem@example.invalid","avatarEditable":false}"""
                        }
                        "GET /v1/account-memory/summary" -> {
                            check(cookie == sessionCookie && scope == "account:mem-1")
                            """{
                                "enabled":true,
                                "paused":false,
                                "sourceRecall":true,
                                "revision":2,
                                "fingerprint":"0123456789abcdef0123456789abcdef",
                                "canGenerateOverview":true,
                                "notes":[{"id":"$noteId","kind":"correction","content":"Use Chinese","revision":1,"createdAt":"2026-12-25T00:00:00Z","updatedAt":"2026-12-25T00:00:00Z"}],
                                "sources":[{"threadId":"$threadId","title":"Aurora Plan","updatedAt":"2026-12-25T00:00:00Z","hasProfile":true,"hasObservations":true,"excerpt":"Works on Aurora"}],
                                "hasLegacyProfile":false
                            }"""
                        }
                        "POST /v1/account-memory/overview" -> {
                            check(cookie == sessionCookie && scope == "account:mem-1")
                            val parsed = Json.decodeFromString<JsonObject>(body)
                            check(parsed["language"]?.jsonPrimitive?.content == "zh")
                            """{
                                "fingerprint":"0123456789abcdef0123456789abcdef",
                                "generatedAt":"2026-12-25T01:00:00Z",
                                "overview":"正在推进 Aurora 项目。",
                                "sections":[{"title":"偏好","items":["使用中文回答"]}],
                                "sourceCount":1,
                                "noteCount":1
                            }"""
                        }
                        "POST /v1/account-memory/notes" -> {
                            check(cookie == sessionCookie && scope == "account:mem-1")
                            status = 201
                            val parsed = Json.decodeFromString<JsonObject>(body)
                            check(parsed["kind"]?.jsonPrimitive?.content == "fact")
                            """{"note":{"id":"$noteId","kind":"fact","content":"Likes Kotlin","revision":1,"createdAt":"2026-12-25T00:00:00Z","updatedAt":"2026-12-25T00:00:00Z"},"fingerprint":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}"""
                        }
                        "POST /v1/account-memory/notes/$noteId" -> {
                            check(cookie == sessionCookie && scope == "account:mem-1")
                            val parsed = Json.decodeFromString<JsonObject>(body)
                            check(parsed["expectedRevision"]?.jsonPrimitive?.intOrNull == 1)
                            """{"note":{"id":"$noteId","kind":"correction","content":"Updated","revision":2,"createdAt":"2026-12-25T00:00:00Z","updatedAt":"2026-12-25T00:00:00Z"},"fingerprint":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"}"""
                        }
                        "POST /v1/account-memory/notes/$noteId/delete" -> {
                            check(cookie == sessionCookie && scope == "account:mem-1")
                            val parsed = Json.decodeFromString<JsonObject>(body)
                            check(parsed["expectedRevision"]?.jsonPrimitive?.intOrNull == 2)
                            """{"deleted":true,"fingerprint":"cccccccccccccccccccccccccccccccc"}"""
                        }
                        "POST /v1/account-memory/sources/$threadId/remove" -> {
                            check(cookie == sessionCookie && scope == "account:mem-1")
                            """{"removed":true,"fingerprint":"dddddddddddddddddddddddddddddddd"}"""
                        }
                        "POST /v1/account-memory/clear" -> {
                            check(cookie == sessionCookie && scope == "account:mem-1")
                            val parsed = Json.decodeFromString<JsonObject>(body)
                            clearedIncludeNotes.set(parsed["includeNotes"]?.jsonPrimitive?.booleanOrNull == true)
                            """{"enabled":false,"revision":3}"""
                        }
                        else -> {
                            status = 404
                            """{"error":"not_found"}"""
                        }
                    }
                    val bytes = response.toByteArray()
                    h.responseHeaders.add("Content-Type", "application/json")
                    h.sendResponseHeaders(status, bytes.size.toLong())
                    h.responseBody.use { it.write(bytes) }
                }
                server.start()
                val origin = CloudChatOrigin.parse("https://127.0.0.1:${server.address.port}")
                val client = CloudChatClient.signInAccount("mem@example.invalid", password, origin, trusted, trusted.fingerprint)
                try {
                    assertTrue(client.supportsAccountMemoryOverview)
                    assertTrue(client.supportsCloudMemoryTools)

                    val summary = client.getAccountMemorySummary()
                    assertEquals(1, summary.notes.size)
                    assertEquals(1, summary.sources.size)
                    assertEquals("0123456789abcdef0123456789abcdef", summary.fingerprint)

                    val overview = client.generateAccountMemoryOverview("zh")
                    assertEquals("正在推进 Aurora 项目。", overview.overview)
                    assertEquals(1, overview.sections.size)

                    val created = client.createAccountMemoryNote("fact", "Likes Kotlin")
                    assertEquals(1, created.note.revision)

                    val updated = client.updateAccountMemoryNote(noteId, 1, "correction", "Updated")
                    assertEquals(2, updated.note.revision)

                    val deleted = client.deleteAccountMemoryNote(noteId, 2)
                    assertTrue(deleted.deleted)

                    val removed = client.removeAccountMemorySource(threadId)
                    assertTrue(removed.removed)

                    val cleared = client.setAccountRecall(CloudAccountRecall(true, 2), enabled = false, clear = true, includeNotes = true)
                    assertEquals(3, cleared.revision)
                    assertTrue(clearedIncludeNotes.get())
                } finally {
                    client.clearSession()
                }
            } finally {
                server.stop(0)
            }
        }
    }

    private fun memoryTestTls(dir: File, password: String): Pair<CloudChatTlsTrust, SSLContext> {
        val storeFile = File(dir, "memory-wire-test.p12")
        val keytool = File(
            System.getProperty("java.home"),
            if (System.getProperty("os.name").orEmpty().startsWith("Windows")) "bin/keytool.exe" else "bin/keytool"
        )
        val process = ProcessBuilder(
            keytool.absolutePath, "-genkeypair", "-alias", "mem", "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "2", "-dname", "CN=127.0.0.1",
            "-ext", "san=ip:127.0.0.1", "-ext", "eku=serverAuth", "-ext", "bc=ca:false",
            "-storetype", "PKCS12", "-keystore", storeFile.path, "-storepass", password, "-keypass", password, "-noprompt"
        ).redirectErrorStream(true).start()
        check(process.waitFor(20, TimeUnit.SECONDS) && process.exitValue() == 0) {
            process.inputStream.bufferedReader().readText()
        }
        val ks = KeyStore.getInstance("PKCS12").apply {
            storeFile.inputStream().use { load(it, password.toCharArray()) }
        }
        val pem = "-----BEGIN CERTIFICATE-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(ks.getCertificate("mem").encoded) +
            "\n-----END CERTIFICATE-----\n"
        val trust = CloudChatTlsTrust.parse(pem.toByteArray())
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(ks, password.toCharArray())
        }
        val ctx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
        return trust to ctx
    }
}
