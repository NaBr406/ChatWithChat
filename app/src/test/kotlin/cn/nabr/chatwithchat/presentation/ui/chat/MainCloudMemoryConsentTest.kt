package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatThread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test

class MainCloudMemoryConsentTest {
    private val id = "00000000-0000-0000-0000-000000000001"
    private val thread = CloudChatThread(id, "合成会话", 4, memoryEnabled = false)
    private val prompt = CloudMemoryEnableConfirmation(id, 4, 8, 3)

    @Test fun confirmationMatchesOnlyExactlyTheStillDisabledThreadSnapshotAndLogin() {
        assertTrue(matchesCloudMemoryEnable(prompt, thread, 8, 3))
        assertFalse(matchesCloudMemoryEnable(prompt, thread, 9, 3))
        assertFalse(matchesCloudMemoryEnable(prompt, thread, 8, 4))
        assertFalse(matchesCloudMemoryEnable(prompt, thread.copy(revision = 5), 8, 3))
        assertFalse(matchesCloudMemoryEnable(prompt, thread.copy(id = "other"), 8, 3))
        assertFalse(matchesCloudMemoryEnable(prompt, thread.copy(memoryEnabled = true), 8, 3))
    }

    @Test fun proprietaryThreadOnlyCapabilityHidesContinuationWithoutAffectingLegacy() {
        assertTrue(MainCloudState().allowsContinuation)
        assertTrue(MainCloudState(memoryAvailable = true).allowsContinuation)
        assertFalse(MainCloudState(memoryAvailable = true, continuationAvailable = false).allowsContinuation)
        assertFalse(MainCloudState(memoryAvailable = false, continuationAvailable = true).allowsContinuation)
    }

    @Test fun unsignedControllerCannotOfferAConsentObjectOrSubmitArbitraryConfirmation() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val controller = MainCloudConversation(scope)
            controller.selectCloud()
            assertNull(controller.prepareMemoryEnable())
            controller.confirmMemoryEnable(prompt)
            assertFalse(controller.state.value.busy)
            assertFalse(controller.state.value.connected)
            assertNull(controller.state.value.memoryEnabled)
        } finally { scope.cancel() }
    }
}
