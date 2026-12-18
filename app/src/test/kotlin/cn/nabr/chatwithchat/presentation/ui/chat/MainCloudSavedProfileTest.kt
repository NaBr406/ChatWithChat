package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatOrigin
import cn.nabr.chatwithchat.data.cloud.CloudChatTlsTrust
import cn.nabr.chatwithchat.data.cloud.MainCloudProfileRead
import cn.nabr.chatwithchat.data.cloud.MainCloudProfileStore
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MainCloudSavedProfileTest {
    @get:Rule val folder = TemporaryFolder()
    private fun cert(name: String) = checkNotNull(javaClass.getResourceAsStream("/main-cloud-profile/$name.pem"))
        .use { it.readBytes() }
    private fun rechecksum(lines: List<String>): String {
        val body = lines.take(5).joinToString("\n", postfix = "\n")
        return body + Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.US_ASCII))) + "\n"
    }

    @Test fun pinnedProfileColdReloadDoesNotConnectAndOnlyExplicitLoginUsesOriginalOrigin() = runBlocking<Unit> {
        val file = File(folder.root, "profile")
        val trust = CloudChatTlsTrust.parse(cert("live"))
        val first = MainCloudConversation(this, MainCloudProfileStore(file))
        assertTrue(first.configureOrigin("https://CWC.EXAMPLE.INVALID:9443", trust, trust.fingerprint))
        first.close()
        var calls = 0
        val reloaded = MainCloudConversation(this, MainCloudProfileStore(file)) { email, password, origin, pin, hash ->
            calls++
            assertEquals("owner@example.invalid", email)
            assertEquals("secret-for-test-only", password)
            assertEquals("https://cwc.example.invalid:9443", origin.canonical)
            assertEquals(trust.fingerprint, hash)
            assertEquals(trust.fingerprint, pin?.fingerprint)
            throw IOException("Synthetic, no network")
        }
        try {
            assertTrue(reloaded.state.value.restoredProfile)
            assertTrue(reloaded.state.value.privateTrust)
            assertFalse(reloaded.state.value.selected)
            assertFalse(reloaded.state.value.connected)
            assertTrue(reloaded.state.value.runs.isEmpty())
            reloaded.selectCloud()
            assertEquals(0, calls)
            assertFalse(reloaded.send("unsolicited test send"))
            assertFalse(reloaded.configureOrigin("https://different.example.invalid:9443", trust, trust.fingerprint))
            assertFalse(reloaded.configureOrigin("https://cwc.example.invalid:8443", trust, "0".repeat(64)))
            assertEquals("https://cwc.example.invalid:9443", reloaded.state.value.origin)
            val onDisk = file.readBytes()
            reloaded.connect("owner@example.invalid", "secret-for-test-only")
            yield()
            assertEquals(1, calls)
            assertArrayEquals(onDisk, file.readBytes())
            assertFalse(file.readText().contains("owner@example.invalid"))
            assertFalse(file.readText().contains("secret-for-test-only"))
        } finally { reloaded.close() }
    }

    @Test fun invalidProfilesBlockLoginUntilExplicitSystemTrustRepair() = runBlocking<Unit> {
        val file = File(folder.root, "profile")
        val store = MainCloudProfileStore(file)
        val trust = CloudChatTlsTrust.parse(cert("live"))
        val origin = "https://127.0.0.1:9443"
        val first = MainCloudConversation(this, store)
        assertTrue(first.configureOrigin(origin, trust, trust.fingerprint))
        first.close()
        val original = file.readText().split('\n')
        val expired = cert("expired")
        val expiredDer = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(expired)).encoded
        val expiredPin = MessageDigest.getInstance("SHA-256").digest(expiredDer).joinToString(":") { "%02X".format(it) }
        val invalid = listOf(
            "unknown version\n",
            original.toMutableList().apply { this[1] = "https://127.0.0.1:8443" }.joinToString("\n"),
            rechecksum(original.toMutableList().apply { this[3] = "0".repeat(64) }),
            rechecksum(original.toMutableList().apply { this[2] = "system" }),
            rechecksum(original.toMutableList().apply { this[2] = "unknown" }),
            rechecksum(original.toMutableList().apply { this[1] = "https://foreign.example.invalid:9443" }),
            rechecksum(original.toMutableList().apply { this[3] = expiredPin; this[4] = Base64.getEncoder().encodeToString(expired) }),
            "a".repeat(13000)
        )
        for (corrupted in invalid) {
            file.writeText(corrupted)
            var calls = 0
            val controller = MainCloudConversation(this, store) { _, _, _, _, _ ->
                calls++
                throw IOException("Synthetic, no network")
            }
            try {
                assertEquals(MainCloudProfileRead.Invalid, store.read())
                assertTrue(controller.state.value.profileInvalid)
                controller.selectCloud()
                controller.connect("synthetic@example.invalid", "synthetic-only")
                yield()
                assertEquals(0, calls)
                assertEquals(corrupted, file.readText())
                assertTrue(controller.configureOrigin(origin))
                assertFalse(controller.state.value.profileInvalid)
                assertFalse(controller.state.value.privateTrust)
                assertEquals(MainCloudProfileRead.Valid::class, store.read()::class)
                assertEquals(0, calls)
            } finally { controller.close() }
        }
    }

    @Test fun failedAtomicWriteKeepsPreviouslyAppliedProfileAndDoesNotAuthenticateNewOrigin() = runBlocking<Unit> {
        val directory = folder.newFolder("store")
        val file = File(directory, "profile")
        val trust = CloudChatTlsTrust.parse(cert("live"))
        val firstOrigin = "https://127.0.0.1:9443"
        var calledOrigin: String? = null
        var calledPin: String? = null
        val controller = MainCloudConversation(this, MainCloudProfileStore(file)) { _, _, origin, _, pin ->
            calledOrigin = origin.canonical
            calledPin = pin
            throw IOException("Synthetic, no network")
        }
        try {
            assertTrue(controller.configureOrigin(firstOrigin, trust, trust.fingerprint))
            val bytes = file.readBytes()
            val preserved = File(folder.root, "preserved")
            assertTrue(directory.renameTo(preserved))
            directory.writeText("forces local staging failure")
            assertFalse(controller.configureOrigin("https://127.0.0.1:8443"))
            assertEquals(firstOrigin, controller.state.value.origin)
            assertTrue(controller.state.value.privateTrust)
            assertNull(calledOrigin)
            assertArrayEquals(bytes, File(preserved, "profile").readBytes())
            assertTrue(directory.delete())
            assertTrue(preserved.renameTo(directory))
            controller.selectCloud()
            controller.connect("synthetic@example.invalid", "synthetic-only")
            yield()
            assertEquals(firstOrigin, calledOrigin)
            assertEquals(trust.fingerprint, calledPin)
        } finally { controller.close() }
    }

    @Test fun explicitPortChangeUsesOnlyNewProfileAndDoesNotInheritPriorPin() = runBlocking<Unit> {
        val file = File(folder.root, "profile")
        val store = MainCloudProfileStore(file)
        assertEquals(MainCloudProfileRead.Missing, store.read())
        val trust = CloudChatTlsTrust.parse(cert("live"))
        val initial = MainCloudConversation(this, store)
        assertTrue(initial.configureOrigin("https://127.0.0.1:9443", trust, trust.fingerprint))
        assertTrue(initial.configureOrigin("https://127.0.0.1:8443"))
        initial.close()
        val selected = (store.read() as MainCloudProfileRead.Valid).profile
        assertEquals(CloudChatOrigin.parse("https://127.0.0.1:8443"), selected.origin)
        assertNull(selected.trust)
        assertFalse(file.readText().contains("9443"))
        assertFalse(file.readText().contains(trust.fingerprint))
    }
}
