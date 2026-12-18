package cn.nabr.chatwithchat.presentation.ui.chat

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class MainCloudOriginProfileTest {
    @Test fun changingAddressIsLocalAndInvalidOrEquivalentSelectionsNeverAuthenticate() = runBlocking<Unit> {
        var calls = 0
        val controller = MainCloudConversation(this) { _, _, _, _, _ ->
            calls++
            throw IOException("Synthetic transport")
        }
        try {
            assertFalse(controller.state.value.selected)
            controller.selectCloud()
            assertEquals("https://127.0.0.1:8787", controller.state.value.origin)
            assertFalse(controller.state.value.privateTrust)
            assertFalse(controller.configureOrigin("http://one.example:8787"))
            assertFalse(controller.configureOrigin("https://private@example.com:8787"))
            assertFalse(controller.configureOrigin("https://one.example/api"))
            assertFalse(controller.configureOrigin("https://one.example", expectedFingerprint = "0".repeat(64)))
            assertEquals(0L, controller.state.value.profileRevision)
            assertTrue(controller.configureOrigin("https://One.Example:443"))
            assertEquals("https://one.example", controller.state.value.origin)
            assertEquals(1L, controller.state.value.profileRevision)
            assertTrue(controller.configureOrigin("https://one.example"))
            assertEquals(1L, controller.state.value.profileRevision)
            assertFalse(controller.send("不能在未登录时提交"))
            assertEquals(0, calls)
        } finally { controller.close() }
    }

    @Test fun switchingPortDuringLoginCancelsOldProjectionAndRequiresFreshExplicitNewLogin() = runBlocking<Unit> {
        val requests = Channel<String>(Channel.UNLIMITED)
        val permitLateFailure = CompletableDeferred<Unit>()
        val lateFailure = CompletableDeferred<Unit>()
        val controller = MainCloudConversation(this) { email, _, origin, trust, fingerprint ->
            assertNull(trust)
            assertNull(fingerprint)
            requests.send("${origin.canonical}|$email")
            if (origin.canonical.endsWith(":8787")) {
                withContext(NonCancellable) {
                    permitLateFailure.await()
                    lateFailure.complete(Unit)
                    throw IOException("expected stale synthetic failure")
                }
            } else awaitCancellation()
        }
        try {
            controller.selectCloud()
            assertTrue(controller.configureOrigin("https://example.invalid:8787"))
            controller.connect("old@example.invalid", "synthetic-old-password")
            assertEquals("https://example.invalid:8787|old@example.invalid", withTimeout(1000) { requests.receive() })
            assertTrue(controller.state.value.busy)

            assertTrue(controller.configureOrigin("https://example.invalid:9443"))
            assertEquals("https://example.invalid:9443", controller.state.value.origin)
            assertNull(requests.tryReceive().getOrNull())
            val reset = controller.state.value
            assertFalse(reset.connected)
            assertFalse(reset.unresolved)
            assertFalse(reset.busy)
            assertTrue(reset.threads.isEmpty())
            assertTrue(reset.runs.isEmpty())
            assertNull(reset.continuationAnswer)

            controller.connect("new@example.invalid", "synthetic-new-password")
            assertEquals("https://example.invalid:9443|new@example.invalid", withTimeout(1000) { requests.receive() })
            permitLateFailure.complete(Unit)
            withTimeout(1000) { lateFailure.await() }
            assertTrue(controller.state.value.busy)
            assertEquals("https://example.invalid:9443", controller.state.value.origin)
            assertNull(requests.tryReceive().getOrNull())
        } finally {
            permitLateFailure.complete(Unit)
            controller.close()
            requests.close()
        }
    }
}
