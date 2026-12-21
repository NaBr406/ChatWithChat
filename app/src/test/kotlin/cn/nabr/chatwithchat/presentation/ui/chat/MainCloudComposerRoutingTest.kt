package cn.nabr.chatwithchat.presentation.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainCloudComposerRoutingTest {
    @Test
    fun accountAvailabilityAndCurrentRoomAreIndependent() {
        val guest = MainCloudState()
        assertFalse(guest.cloudHome)
        assertTrue(guest.copy(restorePending = true).cloudHome)
        assertTrue(guest.copy(needsLogin = true).cloudHome)
        assertFalse(guest.copy(needsLogin = true).canStartCloud)
        val signedIn = guest.copy(connected = true, selected = false)
        assertTrue(signedIn.cloudHome)
        assertTrue(signedIn.canStartCloud)
        assertFalse(signedIn.copy(homeDirect = true).cloudHome)
        assertFalse(signedIn.copy(busy = true).canStartCloud)
        assertFalse(signedIn.copy(createUnconfirmed = true).canStartCloud)
        assertFalse(signedIn.copy(deleteUnconfirmed = true).canStartCloud)
        assertFalse(signedIn.copy(unresolved = true).canStartCloud)
    }

    @Test
    fun missingCloudModelNeverSelectsTheLocalModel() {
        val local = ModelSelectionOption("local", "Local", "model", selected = true)
        val state = MainCloudState(connected = true, byok = true)
        assertTrue(state.cloudHome)
        assertFalse(state.canStartCloud)
        assertFalse(state.chatModelOptions(listOf(local), true).single().selected)
        assertTrue(state.chatModelOptions(listOf(local), false).single().selected)
    }

    @Test fun unsupportedCloudDraftDoesNotCallCloudOrDirectExecutor() {
        for ((text, attachment, skill) in listOf(
            Triple("文字加一个本机附件", true, false),
            Triple("本机 Skill 不得上传", false, true),
            Triple("甲".repeat(4001), false, false),
            Triple("断开的高代理项\uD800", false, false)
        )) {
            val actions = mutableListOf<String>()
            routeMainComposer(true, text, attachment, skill, { actions += "direct" },
                { actions += "cloud:$it" }, { actions += "blocked" })
            assertEquals(listOf("blocked"), actions)
        }
    }

    @Test fun oneDirectOrCloudDispatchPreservesExplicitChoice() {
        val actions = mutableListOf<String>()
        routeMainComposer(false, "本机带附件和技能", true, true, { actions += "direct" },
            { actions += "cloud:$it" }, { actions += "blocked" })
        routeMainComposer(true, "仅此轮纯文字", false, false, { actions += "direct" },
            { actions += "cloud:$it" }, { actions += "blocked" })
        assertEquals(listOf("direct", "cloud:仅此轮纯文字"), actions)
    }
}
