package cn.nabr.chatwithchat.data.cloud

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Explicitly opt in on owned clean AVDs with adb reverse to the CWC synthetic fixture. */
@RunWith(AndroidJUnit4::class)
class AndroidCloudAccountRuntimeTest {
    @Test
    fun actualAndroidTlsAndSecureDeviceSession() = runBlocking<Unit> {
        val params = InstrumentationRegistry.getArguments()
        assumeTrue(params.getString("cwcQaMode") == "synthetic-local-only")
        val phase = checkNotNull(params.getString("cwcQaPhase"))
        check(phase in setOf("owner", "peer", "owner-cold"))
        val runId = checkNotNull(params.getString("cwcQaRun"))
        UUID.fromString(runId)
        val email = "android-fixture-" + runId + "@example.invalid"
        val password = "synthetic-test-not-a-real-password-" + runId
        val bytes = Base64.getUrlDecoder().decode(checkNotNull(params.getString("cwcQaPem")))
        val trust = CloudChatTlsTrust.parse(bytes)
        assertTrue(trust.isLegacyLoopbackLeaf)
        assertTrue(trust.matchesFingerprint(checkNotNull(params.getString("cwcQaPin"))))
        val account = MainCloudProfile(CloudChatOrigin.parse("https://127.0.0.1:28787"), trust)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.noBackupFilesDir, "isolated-instrumentation-session-" + runId)
        val keys = AndroidCloudSessionKeys("cwc.qa.android." + runId)
        val vault = MainCloudSessionStore(file, keys)
        withTimeout(90_000) {
            when (phase) {
                "owner" -> {
                    val client = CloudChatClient.registerAccount(account, "Synthetic Android owner", email, password,
                        null, CloudRegistrationOffer.Open)
                    try {
                        client.addModel(CloudModelUploadPlan("synthetic-provider", "Synthetic Android model",
                            "https://provider.example.com/openai/v1", "synthetic-chat"),
                            "not-a-real-provider-key-" + runId)
                        client.createThread("Android CWC " + runId)
                        vault.write(account, checkNotNull(client.resumableSession()))
                        assertTrue(vault.read(account) is MainCloudSessionRead.Valid)
                    } finally { client.clearSession() }
                }
                "peer" -> {
                    val client = CloudChatClient.signInAccount(email, password, account.origin, trust, trust.fingerprint)
                    try {
                        assertEquals(2, client.listDevices().size)
                        val model = client.listModels().single()
                        assertEquals("synthetic-chat", model.upstreamModel)
                        val room = client.listThreads().single()
                        val draft = CloudChatDraft(UUID.randomUUID().toString(), room.revision, "Second synthetic Android", model.id)
                        val run = client.createRun(room.id, draft).run
                        if (run.status in setOf("queued", "running")) client.followRun(run.id, run.lastSeq) { }
                        val result = client.getThread(room.id).runs.single()
                        assertEquals("succeeded", result.status)
                        assertEquals("CWC-SYNTHETIC-OK", result.text.trim())
                        assertEquals(model.id, result.modelConfigId)
                    } finally { client.clearSession() }
                }
                "owner-cold" -> {
                    val saved = (vault.read(account) as MainCloudSessionRead.Valid).value
                    val client = CloudChatClient.resumeAccount(account, saved)
                    try {
                        val room = client.listThreads().single()
                        val result = client.getThread(room.id).runs.single()
                        assertEquals("Second synthetic Android", result.input)
                        assertEquals("CWC-SYNTHETIC-OK", result.text.trim())
                        val other = client.listDevices().single { !it.current }
                        client.revokeDevice(other)
                        assertFalse(client.listDevices().any { it.id == other.id })
                    } finally {
                        vault.clear()
                        client.signOut()
                    }
                }
            }
        }
    }
}
