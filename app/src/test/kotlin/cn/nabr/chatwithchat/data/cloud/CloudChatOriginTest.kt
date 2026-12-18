package cn.nabr.chatwithchat.data.cloud

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class CloudChatOriginTest {
    @Test fun canonicalOriginRejectsNonOriginInput() {
        assertEquals("https://cloud.example.test", CloudChatOrigin.parse("HTTPS://Cloud.Example.Test:443").canonical)
        assertEquals("cloud.example.test:8443", CloudChatOrigin.parse("https://cloud.example.test:8443").authority)
        assertEquals("https://[::1]:8443", CloudChatOrigin.parse("https://[::1]:8443").canonical)
        for (bad in listOf("http://example.test", "https://example.test/", "https://example.test/a",
            "https://example.test?", "https://example.test#", "https://@example.test", "https://example.test%2e",
            "https://example.test:", "https://example.test:65536", "https://example.test.", "https://example.test\\a")) {
            assertThrows(bad, IllegalArgumentException::class.java) { CloudChatOrigin.parse(bad) }
        }
    }

    @Test fun cookieJarNeverSharesWithAnotherOrigin() {
        val origin = CloudChatOrigin.parse("https://cloud.example.test:8443")
        val jar = CloudChatSessionJar(origin)
        val login = (origin.canonical + "/api/auth/sign-in/email").toHttpUrl()
        fun cookie(attrs: String) = checkNotNull(Cookie.parse(login,
            "__Secure-cwc_auth_lab.session_token=synthetic; Path=/; $attrs"))
        jar.saveFromResponse(login, listOf(cookie("Secure; HttpOnly; Domain=cloud.example.test")))
        assertTrue(jar.loadForRequest(login).isEmpty())
        val token = cookie("Secure; HttpOnly")
        jar.saveFromResponse(login, listOf(token))
        assertEquals(listOf(token), jar.loadForRequest((origin.canonical + "/v1/threads").toHttpUrl()))
        for (elsewhere in listOf("http://cloud.example.test:8443", "https://cloud.example.test",
            "https://other.example.test:8443", "https://someone@cloud.example.test:8443")) {
            assertTrue(jar.loadForRequest(elsewhere.toHttpUrl()).isEmpty())
        }
        jar.clear()
        jar.saveFromResponse(login, listOf(token))
        assertTrue(jar.loadForRequest(login).isEmpty())
    }

    @Test fun realLoopbackTlsChecksPinAndSanAndRefusesRedirect() {
        val scratch = Files.createTempDirectory("cwc-m37-tls")
        var server: HttpsServer? = null
        try {
            val keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString()
            fun fixture(name: String, san: String): Pair<SSLContext, CloudChatTlsTrust> {
                val store = scratch.resolve("$name.p12")
                val pem = scratch.resolve("$name.pem")
                val common = listOf("-alias", "synthetic", "-keystore", store.toString(), "-storepass", "fixture-only")
                fun keys(vararg args: String) {
                    val command = ProcessBuilder(listOf(keytool) + args + common).redirectErrorStream(true).start()
                    val log = command.inputStream.bufferedReader().use { it.readText() }
                    check(command.waitFor() == 0) { log }
                }
                keys("-genkeypair", "-keyalg", "RSA", "-dname", "CN=synthetic", "-ext", san,
                    "-ext", "EKU=serverAuth", "-validity", "1")
                keys("-exportcert", "-rfc", "-file", pem.toString())
                val keyStore = KeyStore.getInstance("PKCS12").apply {
                    Files.newInputStream(store).use { load(it, "fixture-only".toCharArray()) }
                }
                val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
                    .apply { init(keyStore, "fixture-only".toCharArray()) }
                return SSLContext.getInstance("TLS").apply { init(km.keyManagers, null, null) } to
                    CloudChatTlsTrust.parse(Files.readAllBytes(pem))
            }
            fun connect(to: CloudChatOrigin, pin: CloudChatTlsTrust? = null, fingerprint: String? = pin?.fingerprint) {
                runBlocking {
                    CloudChatClient.signInAccount("fixture@example.invalid", "synthetic-test-password", to, pin, fingerprint)
                        .clearSession()
                }
            }
            val (wrongSsl, wrongTrust) = fixture("wrong", "SAN=DNS:wrong.example.test")
            val wrong = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            try {
                wrong.httpsConfigurator = HttpsConfigurator(wrongSsl)
                wrong.start()
                val wrongOrigin = CloudChatOrigin.parse("https://127.0.0.1:" + wrong.address.port)
                assertThrows(CloudChatTlsException::class.java) { connect(wrongOrigin, wrongTrust) }
            } finally { wrong.stop(0) }
            val (ssl, trust) = fixture("right", "SAN=IP:127.0.0.1")
            server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.httpsConfigurator = HttpsConfigurator(ssl)
            val origin = CloudChatOrigin.parse("https://127.0.0.1:" + server.address.port)
            val normal = AtomicBoolean(false)
            val descriptor = AtomicReference("""{"mode":"account","memoryAvailable":false}""")
            val visits = AtomicInteger()
            val redirected = AtomicInteger()
            server.createContext("/auth-mode") { exchange ->
                try {
                    visits.incrementAndGet()
                    val body = descriptor.get().toByteArray()
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.write(body)
                } finally { exchange.close() }
            }
            server.createContext("/api/auth/sign-in/email") { exchange ->
                try {
                    visits.incrementAndGet()
                    if (exchange.requestHeaders.getFirst("Origin") != origin.canonical) {
                        exchange.sendResponseHeaders(400, -1)
                    } else if (normal.get()) {
                        val body = """{"ok":true}""".toByteArray()
                        exchange.responseHeaders.set("Set-Cookie",
                            "__Secure-cwc_auth_lab.session_token=synthetic; Path=/; Secure; HttpOnly")
                        exchange.sendResponseHeaders(200, body.size.toLong())
                        exchange.responseBody.write(body)
                    } else {
                        exchange.responseHeaders.set("Location", origin.canonical + "/never")
                        exchange.sendResponseHeaders(307, -1)
                    }
                } finally { exchange.close() }
            }
            server.createContext("/v1/threads") { exchange ->
                try {
                    if (exchange.requestHeaders.getFirst("Cookie") != "__Secure-cwc_auth_lab.session_token=synthetic") {
                        exchange.sendResponseHeaders(401, -1)
                    } else {
                        val body = """{"accountScope":"account:fixture","threads":[]}""".toByteArray()
                        exchange.sendResponseHeaders(200, body.size.toLong())
                        exchange.responseBody.write(body)
                    }
                } finally { exchange.close() }
            }
            server.createContext("/never") { exchange ->
                try { redirected.incrementAndGet(); exchange.sendResponseHeaders(200, -1) }
                finally { exchange.close() }
            }
            server.start()
            assertThrows(CloudChatTlsException::class.java) { connect(origin) }
            assertThrows(CloudChatTlsException::class.java) { connect(origin, trust, "0".repeat(64)) }
            assertEquals(0, visits.get())
            val rejected = assertThrows(CloudChatHttpException::class.java) { connect(origin, trust) }
            assertEquals(307, rejected.status)
            assertEquals(2, visits.get())
            assertEquals(0, redirected.get())
            normal.set(true)
            runBlocking {
                val client = CloudChatClient.signInAccount("fixture@example.invalid", "synthetic-test-password",
                    origin, trust, trust.fingerprint)
                try {
                    assertEquals(false, client.memoryAvailable)
                    assertNull(client.continuationAvailable)
                    assertTrue(client.listThreads().isEmpty())
                } finally { client.clearSession() }
                descriptor.set("""{"mode":"account","memoryAvailable":true,"continuationAvailable":false}""")
                val threadOnly = CloudChatClient.signInAccount("fixture@example.invalid", "synthetic-test-password",
                    origin, trust, trust.fingerprint)
                try {
                    assertEquals(true, threadOnly.memoryAvailable)
                    assertEquals(false, threadOnly.continuationAvailable)
                } finally { threadOnly.clearSession() }
            }
        } finally {
            server?.stop(0)
            scratch.toFile().deleteRecursively()
        }
    }
}
