package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.mcp.McpServerConfig
import cn.nabr.chatwithchat.data.mcp.McpTransport
import cn.nabr.chatwithchat.data.model.ApiProtocol
import cn.nabr.chatwithchat.data.model.ClientType
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HostedConnectionsTest {
    @get:Rule val files = TemporaryFolder()
    private val local = PlatformV2(uid = "local", name = "Fixture", compatibleType = ClientType.CUSTOM,
        apiProtocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS, apiUrl = "https://provider.example.com/v1",
        model = "example-chat", enabled = true, token = "synthetic-unused-token")

    @Test
    fun importOnlyEnabledModelsWithoutCredentialsInThePlan() {
        val model = PlatformModelV2(local.uid, local.model, "Test")
        val models = listOf(model, model.copy(modelId = "other", enabled = false))
        val plans = modelImportPlans(listOf(local, local.copy(enabled = false, uid = "off")), models, setOf("openai"), emptyList())
        assertEquals(listOf(local.model), plans.map { it.upstreamModel })
        assertFalse(plans.toString().contains(checkNotNull(local.token)))
        assertTrue(modelImportPlans(listOf(local.copy(customHeaders = "X-Test: test")), models, setOf("openai"), emptyList()).isEmpty())
        val existing = CloudModelRef("unused", plans.single().label, local.model, 1, local.apiUrl)
        assertTrue(modelImportPlans(listOf(local), models, setOf("openai"), listOf(existing)).isEmpty())
        assertEquals(64, modelImportPlans(listOf(local), (1..80).map { model.copy(modelId = "m$it") }, setOf("openai"), emptyList()).size)
    }

    @Test
    fun connectionOwnershipPersistsAcrossLoginAndReopen() = runBlocking {
        val file = File(files.root, "checkpoint")
        assertTrue(AutomaticLegacyMigration(file).claim("owner-a"))
        assertFalse(AutomaticLegacyMigration(file).claim("owner-b"))
        assertTrue(AutomaticLegacyMigration(file).claim("owner-a"))
        assertNotEquals(importId("a", "mcp", "x"), importId("b", "mcp", "x"))
        assertEquals(importId("a", "mcp", "x"), importId("a", "mcp", "x"))
    }

    @Test
    fun excludesLocalOrUnrepresentableMcpConnections() {
        val cfg = McpServerConfig("source", "books", "Books", "https://docs.example.com/mcp", authToken = local.token)
        assertTrue(cfg.hostable())
        for (url in listOf("https://127.0.0.1/mcp", "http://docs.example.com/mcp", "https://host.local/mcp",
            "https://docs.example.com/?key=x", "https://docs.example.com/a/../mcp")) assertFalse(cfg.copy(url = url).hostable())
        assertFalse(cfg.copy(allowPrivateNetwork = true).hostable())
        assertFalse(cfg.copy(extraHeaders = mapOf("X-Test" to "test")).hostable())
        assertFalse(cfg.copy(transport = McpTransport.SSE).hostable())
        assertFalse(HostedUpload("x", "books", cfg.url, cfg.authToken).toString().contains(checkNotNull(cfg.authToken)))
    }

    @Test
    fun ordinaryDraftDoesNotSendToolsUnlessSelected() {
        val draft = CloudChatDraft(importId("a", "turn"), 0, "lookup")
        assertFalse(checkNotNull(encodeCloudRunDraft(draft, null)).contains("mcpTools"))
        val ref = importId("a", "mcp", "x") + ":2:0"
        assertTrue(checkNotNull(encodeCloudRunDraft(draft.copy(mcpTools = listOf(ref)), null)).contains(ref))
    }
}
