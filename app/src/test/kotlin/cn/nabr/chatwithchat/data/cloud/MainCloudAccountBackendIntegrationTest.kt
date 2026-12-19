package cn.nabr.chatwithchat.data.cloud

import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * This fixture is opt-in, binds credentials to an exact throw-away loopback
 * certificate and only registers new synthetic addresses. It is not an Android
 * instrumentation run and the server's provider transport is a non-network double.
 */
class MainCloudAccountBackendIntegrationTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun separateDeviceCanUseCloudReferenceWithoutAStoredProviderKey() = runBlocking<Unit> {
        assumeTrue(System.getenv("CWC_ANDROID_ACCOUNT_QA") == "synthetic-local")
        val cert = checkNotNull(System.getenv("CWC_ANDROID_ACCOUNT_QA_CERT"))
        val fingerprint = checkNotNull(System.getenv("CWC_ANDROID_ACCOUNT_QA_FINGERPRINT"))
        val trust = CloudChatTlsTrust.parse(File(cert).readBytes())
        check(trust.matchesFingerprint(fingerprint) && trust.isLegacyLoopbackLeaf)
        val origin = CloudChatOrigin.parse("https://127.0.0.1:28787")
        val profile = MainCloudProfile(origin, trust)
        withTimeout(45_000) {
            fun freshEmail() = "fixture-" + UUID.randomUUID() + "@example.invalid"
            val email = freshEmail()
            val password = "unusable-synthetic-" + UUID.randomUUID()
            val a = CloudChatClient.registerAccount(profile, "Synthetic A", email, password, null, CloudRegistrationOffer.Open)
            val peer = CloudChatClient.signInAccount(email, password, origin, trust, fingerprint)
            val b = CloudChatClient.registerAccount(profile, "Synthetic B", freshEmail(), password, null, CloudRegistrationOffer.Open)
            try {
                assertTrue(a.supportsDeviceSessions)
                assertEquals(a.resumableSession()?.accountScope, peer.resumableSession()?.accountScope)
                assertTrue(a.resumableSession()?.accountScope != b.resumableSession()?.accountScope)
                assertEquals(2, a.listDevices().size)
                val model = a.addModel(CloudModelUploadPlan("synthetic-local-id", "Synthetic model",
                    "https://provider.example.com/openai/v1", "synthetic-chat"), "synthetic-not-a-key-" + UUID.randomUUID())
                assertEquals(listOf(model), peer.listModels())
                assertTrue(b.listModels().isEmpty())
                val thread = a.createThread("isolated through actual CWC server")
                val draft = CloudChatDraft(UUID.randomUUID().toString(), thread.revision, "synthetic wire check", model.id)
                val run = peer.createRun(thread.id, draft).run
                assertEquals(model.id, run.modelConfigId)
                if (run.status in setOf("queued", "running")) peer.followRun(run.id, run.lastSeq) { }
                val stored = a.getThread(thread.id).runs.single()
                assertEquals("succeeded", stored.status)
                assertEquals("CWC-SYNTHETIC-OK", stored.text.trim())
                assertEquals(draft.input, stored.input)
                assertFalse(b.listThreads().any { it.id == thread.id })

                val encrypted = MainCloudSessionStore(File(temp.root, "device-a-vault"), InMemorySessionKeys())
                encrypted.write(profile, checkNotNull(a.resumableSession()))
                val saved = (encrypted.read(profile) as MainCloudSessionRead.Valid).value
                val cold = CloudChatClient.resumeAccount(profile, saved)
                try {
                    val remoteDevice = cold.listDevices().single { !it.current }
                    cold.revokeDevice(remoteDevice)
                    try {
                        peer.listThreads()
                        throw AssertionError("Revoked device read was accepted")
                    } catch (expected: CloudChatHttpException) { assertEquals(401, expected.status) }
                    assertEquals(1, cold.listDevices().size)
                    assertEquals(thread.id, cold.listThreads().single().id)
                } finally { cold.signOut() }
            } finally {
                a.clearSession()
                peer.clearSession()
                b.signOut()
            }
        }
    }
}
