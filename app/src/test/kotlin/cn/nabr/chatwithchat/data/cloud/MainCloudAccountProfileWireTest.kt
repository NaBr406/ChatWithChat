package cn.nabr.chatwithchat.data.cloud

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.InetSocketAddress
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MainCloudAccountProfileWireTest {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun verifyAccountReadsProfileUpdatesDisplayNameAndChangesPassword() = runBlocking {
        withTimeout(30_000) {
            val password = "synthetic-local-fixture"
            val (trusted, tls) = testTls(files.root, password)
            val avatar = AtomicReference<String?>(null)
            val currentName = AtomicReference("Alice")
            val currentPassword = AtomicReference(password)
            val sessionCookie = "$CLOUD_SESSION_COOKIE_NAME=synthetic-profile-cookie"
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
                        "GET /auth-mode" -> """{"mode":"account","registration":"closed","accountAuth":"better-auth-device-v1","devicesAvailable":true}"""
                        "POST /api/auth/sign-in/email" -> {
                            h.responseHeaders.add("Set-Cookie", "$sessionCookie; Max-Age=2592000; Path=/; Secure; HttpOnly")
                            """{"ok":true}"""
                        }
                        "GET /v1/me" -> {
                            check(cookie == sessionCookie)
                            """{"accountScope":"account:profile-1","email":"alice@example.invalid","name":${JsonPrimitive(currentName.get())},"avatarEditable":true,"profileEditable":true,"passwordChangeAvailable":true}"""
                        }
                        "POST /v1/me" -> {
                            check(cookie == sessionCookie && scope == "account:profile-1")
                            val parsed = Json.decodeFromString<JsonObject>(body)
                            val updated = parsed["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            currentName.set(updated)
                            """{"accountScope":"account:profile-1","email":"alice@example.invalid","name":${JsonPrimitive(updated)},"avatarEditable":true,"profileEditable":true,"passwordChangeAvailable":true}"""
                        }
                        "GET /v1/me/avatar" -> {
                            check(cookie == sessionCookie && scope == "account:profile-1")
                            """{"accountScope":"account:profile-1","avatarPng":${JsonPrimitive(avatar.get())}}"""
                        }
                        "POST /v1/me/avatar" -> {
                            check(cookie == sessionCookie && scope == "account:profile-1")
                            val parsed = Json.decodeFromString<JsonObject>(body)
                            avatar.set(parsed.getValue("avatarPng").jsonPrimitive.contentOrNull)
                            """{"ok":true}"""
                        }
                        "POST /v1/me/password" -> {
                            check(cookie == sessionCookie && scope == "account:profile-1")
                            val parsed = Json.decodeFromString<JsonObject>(body)
                            val cur = parsed["currentPassword"]?.jsonPrimitive?.contentOrNull
                            val next = parsed["newPassword"]?.jsonPrimitive?.contentOrNull
                            if (cur != currentPassword.get()) {
                                status = 400
                                """{"error":"invalid_password"}"""
                            } else {
                                currentPassword.set(requireNotNull(next))
                                """{"ok":true}"""
                            }
                        }
                        else -> {
                            status = 404
                            """{"error":"not_found"}"""
                        }
                    }
                    val encoded = response.toByteArray(Charsets.UTF_8)
                    h.responseHeaders.set("Content-Type", "application/json")
                    h.sendResponseHeaders(status, encoded.size.toLong())
                    h.responseBody.use { it.write(encoded) }
                    h.close()
                }
                server.start()
                val origin = CloudChatOrigin.parse("https://127.0.0.1:${server.address.port}")
                val client = CloudChatClient.signInAccount("alice@example.invalid", password, origin, trusted, trusted.fingerprint)
                try {
                    assertEquals("alice@example.invalid", client.email)
                    assertEquals("Alice", client.displayName)
                    assertTrue(client.profileEditable)
                    assertTrue(client.passwordChangeAvailable)

                    assertTrue(client.avatarEditable)
                    assertNull(client.getAvatar())
                    val bytes = ByteArray(307_200) { it.toByte() }
                    client.updateAvatar(bytes)
                    assertArrayEquals(bytes, client.getAvatar())
                    client.updateAvatar(null)
                    assertNull(client.getAvatar())
                    assertTrue(runCatching { client.updateAvatar(ByteArray(307_201)) }.isFailure)

                    val renamed = client.updateDisplayName("Alice Chen")
                    assertEquals("Alice Chen", renamed)
                    assertEquals("Alice Chen", client.displayName)

                    try {
                        client.changePassword("wrong-password", "new-password-1234", false)
                        fail("Expected invalid_password error")
                    } catch (error: CloudChatHttpException) {
                        assertEquals(400, error.status)
                        assertEquals("invalid_password", error.code)
                    }

                    assertTrue(runCatching { client.changePassword(password, "1234567", false) }.isFailure)

                    client.changePassword(password, "pass1234", true)
                    assertEquals("pass1234", currentPassword.get())
                } finally {
                    client.clearSession()
                }
            } finally {
                server.stop(0)
            }
        }
    }

    @Test
    fun legacyServerWithoutProfileFieldsRemainsBackwardsCompatible() = runBlocking {
        withTimeout(30_000) {
            val password = "synthetic-local-fixture"
            val (trusted, tls) = testTls(files.root, password)
            val sessionCookie = "$CLOUD_SESSION_COOKIE_NAME=synthetic-legacy-cookie"
            val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 1)
            try {
                server.httpsConfigurator = HttpsConfigurator(tls)
                server.createContext("/") { h ->
                    val route = "${h.requestMethod} ${h.requestURI.path}"
                    val response = when (route) {
                        "GET /auth-mode" -> """{"mode":"account","registration":"closed","accountAuth":"better-auth-device-v1"}"""
                        "POST /api/auth/sign-in/email" -> {
                            h.responseHeaders.add("Set-Cookie", "$sessionCookie; Max-Age=2592000; Path=/; Secure; HttpOnly")
                            """{"ok":true}"""
                        }
                        "GET /v1/me" -> """{"accountScope":"account:legacy-1","email":"legacy@example.invalid"}"""
                        else -> """{}"""
                    }
                    val encoded = response.toByteArray(Charsets.UTF_8)
                    h.responseHeaders.set("Content-Type", "application/json")
                    h.sendResponseHeaders(200, encoded.size.toLong())
                    h.responseBody.use { it.write(encoded) }
                    h.close()
                }
                server.start()
                val origin = CloudChatOrigin.parse("https://127.0.0.1:${server.address.port}")
                val client = CloudChatClient.signInAccount("legacy@example.invalid", password, origin, trusted, trusted.fingerprint)
                try {
                    assertEquals("legacy@example.invalid", client.email)
                    assertNull(client.displayName)
                    assertFalse(client.avatarEditable)
                    assertFalse(client.profileEditable)
                    assertFalse(client.passwordChangeAvailable)
                } finally {
                    client.clearSession()
                }
            } finally {
                server.stop(0)
            }
        }
    }

    private fun testTls(folder: File, password: String): Pair<CloudChatTlsTrust, SSLContext> {
        val keytool = File(
            System.getProperty("java.home"),
            if (System.getProperty("os.name").startsWith("Windows")) "bin/keytool.exe" else "bin/keytool"
        )
        val file = File(folder, "profile-test.p12")
        val process = ProcessBuilder(
            keytool.absolutePath, "-genkeypair", "-alias", "fixture",
            "-keyalg", "RSA", "-keysize", "2048", "-validity", "1", "-dname", "CN=Local profile test",
            "-ext", "san=ip:127.0.0.1", "-ext", "eku=serverAuth", "-ext", "bc=ca:false",
            "-storetype", "PKCS12", "-keystore", file.absolutePath,
            "-storepass", password, "-keypass", password, "-noprompt"
        ).redirectErrorStream(true).redirectOutput(File(folder, "keytool.txt")).start()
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
