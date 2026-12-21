package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudModelRef
import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.AvailableChatModel
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.model.ReasoningCapability
import cn.nabr.chatwithchat.data.model.ReasoningMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelSelectionMenuTest {
    @Test
    fun `popup width stays inside compact and freeform viewports`() {
        assertEquals(208, modelSelectionPopupWidthDp(screenWidthDp = 240))
        assertEquals(224, modelSelectionPopupWidthDp(screenWidthDp = 320))
        assertEquals(264, modelSelectionPopupWidthDp(screenWidthDp = 360))
        assertEquals(264, modelSelectionPopupWidthDp(screenWidthDp = 600))
    }

    @Test
    fun `shared options select exact provider model pair and retain duplicate subtitles`() {
        val first = availableModel("provider-a", "Provider A", "shared-model")
        val second = availableModel("provider-b", "Provider B", "shared-model")

        val options = buildModelSelectionOptions(
            models = listOf(first, second),
            selectedPlatformUid = "provider-b",
            selectedModel = "shared-model"
        )

        assertFalse(options[0].selected)
        assertTrue(options[1].selected)
        assertEquals("Provider A", options[0].subtitle)
        assertEquals("Provider B", options[1].subtitle)
    }

    @Test
    fun `shared options expose default-only reasoning capability`() {
        val options = buildModelSelectionOptions(
            models = listOf(availableModel("provider-a", "Provider A", "deepseek-v4")),
            selectedPlatformUid = "provider-a",
            selectedModel = "deepseek-v4"
        )

        assertEquals(ReasoningCapability.DEFAULT_ONLY, options.single().reasoningCapability.capability)
        assertTrue(options.single().reasoningCapability.supportedModes.isEmpty())
    }

    @Test
    fun richCloudTurnsUseProtocolEndpointAndUpstreamModel() {
        val models = listOf(
            CloudModelRef("a", "A", "claude-sonnet-4", 1, "https://example.test/v1", "anthropic"),
            CloudModelRef("b", "B", "gemini-2.5-pro", 1, "https://example.test/v1beta", "gemini"),
            CloudModelRef("c", "C", "deepseek-v4", 1, "https://api.deepseek.com/v1"),
            CloudModelRef("d", "D", "gpt-5", 1, "https://api.openai.com/v1"),
            CloudModelRef("e", "E", "glm-5.3", 1, "https://open.bigmodel.cn/api/paas/v4"),
            CloudModelRef("f", "DeepSeek", "deepseek-v4", 1, "https://example.test/v1"),
            CloudModelRef("g", "gpt-5", "unknown", 1, "https://api.openai.com/v1"),
            CloudModelRef("h", "H", "gemini-1.5-pro", 1, "https://example.test/v1beta", "gemini")
        )
        val state = MainCloudState(connected = true, byok = true, cloudModels = models, richTurns = true, cloudModelId = "e")
        val options = state.chatModelOptions(emptyList(), true)
        assertEquals(listOf("a", "b", "c", "d", "e"), options.filter { it.reasoningCapability.isConfigurable }.map { it.platformUid })
        assertTrue(ReasoningMode.MAX in options.first().reasoningCapability.supportedModes)
        assertFalse(ReasoningMode.OFF in options.single { it.selected }.reasoningCapability.supportedModes)
        assertEquals("C", options[2].subtitle)
        assertEquals(null, options[0].subtitle)
        assertFalse(state.copy(richTurns = false).chatModelOptions(emptyList(), true).any { it.reasoningCapability.isConfigurable })
        assertFalse(state.copy(byok = false).chatModelOptions(emptyList(), true).single().reasoningCapability.isConfigurable)
    }

    private fun availableModel(
        platformUid: String,
        platformName: String,
        modelId: String
    ): AvailableChatModel {
        val platform = PlatformV2(
            uid = platformUid,
            name = platformName,
            compatibleType = ClientType.CUSTOM,
            apiUrl = "https://example.test",
            model = modelId
        )
        return AvailableChatModel(
            platform = platform,
            model = PlatformModelV2(
                platformUid = platformUid,
                modelId = modelId,
                displayName = modelId
            )
        )
    }
}
