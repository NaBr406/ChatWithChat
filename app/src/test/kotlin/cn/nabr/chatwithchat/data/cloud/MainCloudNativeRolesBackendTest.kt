package cn.nabr.chatwithchat.data.cloud

import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in exact backend qa fixture, local TLS/PG only and no provider socket. */
class MainCloudNativeRolesBackendTest {
    @Test
    fun sameAccountSharesExplicitModelRolesAndRevokeRemovesOrdinaryRecall() = runBlocking<Unit> {
        assumeTrue(System.getenv("CWC_ANDROID_NATIVE_QA") == "synthetic-local")
        val cert = File(checkNotNull(System.getenv("CWC_ANDROID_ACCOUNT_QA_CERT")))
        val fingerprint = checkNotNull(System.getenv("CWC_ANDROID_ACCOUNT_QA_FINGERPRINT"))
        val trust = CloudChatTlsTrust.parse(cert.readBytes())
        check(trust.matchesFingerprint(fingerprint) && trust.isLegacyLoopbackLeaf)
        val origin = CloudChatOrigin.parse("https://127.0.0.1:28787")
        val profile = MainCloudProfile(origin, trust)
        withTimeout(80_000) {
            fun testEmail() = "native-" + UUID.randomUUID() + "@example.invalid"
            val email = testEmail()
            val password = "Synthetic-only-" + UUID.randomUUID()
            val a = CloudChatClient.registerAccount(profile, "Synthetic A", email, password, null, CloudRegistrationOffer.Open)
            val peer = CloudChatClient.signInAccount(email, password, origin, trust, fingerprint)
            val b = CloudChatClient.registerAccount(profile, "Synthetic B", testEmail(), password, null, CloudRegistrationOffer.Open)
            suspend fun CloudChatClient.upload(model: String) =
                addModel(CloudModelUploadPlan("synthetic-id", model, "https://provider.example.com/openai/v1", model),
                    "not-a-provider-key-" + UUID.randomUUID())
            suspend fun CloudChatClient.runTurn(thread: CloudChatThread, input: String): CloudChatRun {
                val body = CloudChatDraft(UUID.randomUUID().toString(), thread.revision, input)
                var run = createRun(thread.id, body).run
                if (run.status in setOf("queued", "running")) followRun(run.id, run.lastSeq) { event ->
                    run = run.applyEvent(event)
                }
                assertEquals("succeeded", run.status)
                return run
            }
            try {
                assertTrue(a.answerRoleAvailable)
                assertEquals(setOf("observer", "reflector"), a.nativeMemoryRoles)
                val answer = a.upload("synthetic-chat")
                val observer = a.upload("synthetic-observer")
                val reflector = a.upload("synthetic-reflector")
                val bAnswer = b.upload("synthetic-chat")
                val previousAnswer = a.getAnswerRole()
                assertEquals(CloudAnswerRole(null, 0), previousAnswer)
                assertEquals(CloudAnswerRole(answer.id, 1), a.changeAnswerRole(previousAnswer, answer.id))
                assertEquals(CloudAnswerRole(answer.id, 1), peer.getAnswerRole())
                expectStatus(404) { b.changeAnswerRole(b.getAnswerRole(), answer.id) }
                b.changeAnswerRole(b.getAnswerRole(), bAnswer.id)
                expectStatus(409) { peer.changeAnswerRole(previousAnswer, observer.id) }

                val unset = a.getNativeMemory()
                assertEquals(CloudNativeMemory(false, 0, null, null), unset)
                expectStatus(404) { b.changeNativeMemory(b.getNativeMemory(), observer.id, null) }
                assertEquals(CloudNativeMemoryReceipt(true, 1), a.changeNativeMemory(unset, observer.id, reflector.id))
                val active = peer.getNativeMemory()
                assertEquals(CloudNativeMemory(true, 1, observer.id, reflector.id), active)
                expectStatus(409) { peer.changeNativeMemory(unset, observer.id, null) }

                val initial = a.createThread("Synthetic source")
                assertEquals(answer.id, a.runTurn(initial, "A synthetic range " + "token ".repeat(1100)).modelConfigId)
                a.runTurn(a.getThread(initial.id).thread, "I correct the value: FIXTURE-LATEST=42.75 " + "signal ".repeat(1100))
                a.runTurn(a.getThread(initial.id).thread, "Continue using the current correction")
                val bRecall = b.runTurn(b.createThread("Isolated"), "FIXTURE-RECALL")
                assertTrue(bRecall.accountMemoryUsed != true)
                assertEquals("CWC-SYNTHETIC-NO-RECALL", bRecall.text.trim())
                val recalled = peer.runTurn(peer.createThread("Shared"), "FIXTURE-RECALL")
                assertEquals(answer.id, recalled.modelConfigId)
                assertEquals(true, recalled.accountMemoryUsed)
                assertEquals("CWC-SYNTHETIC-42.75", recalled.text.trim())

                assertEquals(CloudNativeMemoryReceipt(false, 2), peer.changeNativeMemory(active, null, null))
                assertEquals(CloudNativeMemory(false, 2, null, null), a.getNativeMemory())
                val cleared = a.runTurn(a.createThread("After clearing"), "FIXTURE-RECALL")
                assertFalse(cleared.accountMemoryUsed == true)
                assertEquals("CWC-SYNTHETIC-NO-RECALL", cleared.text.trim())
            } finally {
                a.signOut()
                peer.signOut()
                b.signOut()
            }
        }
    }

    private suspend fun expectStatus(expected: Int, req: suspend () -> Unit) {
        try {
            req()
            throw AssertionError("Cloud mutation unexpectedly succeeded")
        } catch (problem: CloudChatHttpException) {
            assertEquals(expected, problem.status)
        }
    }
}
