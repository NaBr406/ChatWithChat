package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.mcp.McpServerConfig
import cn.nabr.chatwithchat.data.mcp.McpToolAnnotations
import cn.nabr.chatwithchat.data.mcp.McpTransport
import cn.nabr.chatwithchat.data.model.ApiProtocol
import cn.nabr.chatwithchat.data.model.ClientType
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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

    @Test
    fun autoSyncFiltersOptedOutPlatformsAndTargetsSpecificPlatform() {
        val second = local.copy(uid = "second", name = "Second")
        val disabled = local.copy(uid = "disabled", enabled = false)
        assertEquals(
            listOf("local", "second"),
            filterAutoSyncPlatforms(listOf(local, second, disabled), emptySet()).map { it.uid }
        )
        assertEquals(
            listOf("second"),
            filterAutoSyncPlatforms(listOf(local, second, disabled), setOf("local")).map { it.uid }
        )
        assertEquals(
            listOf("second"),
            filterAutoSyncPlatforms(listOf(local, second, disabled), emptySet(), setOf("second")).map { it.uid }
        )
        assertTrue(
            filterAutoSyncPlatforms(listOf(local, second), setOf("second"), setOf("second")).isEmpty()
        )
    }

    @Test
    fun pendingMcpSyncSkipsHostedSuppressedAndNonHostableServers() {
        val owner = "owner-a"
        val synced = McpServerConfig("s1", "a1", "Synced", "https://one.example.com/mcp", authToken = local.token)
        val deleted = McpServerConfig("s2", "a2", "Deleted", "https://two.example.com/mcp", authToken = local.token)
        val pending = McpServerConfig("s3", "a3", "Pending", "https://three.example.com/mcp", authToken = local.token)
        val privateNet = McpServerConfig("s4", "a4", "Local", "https://127.0.0.1/mcp", allowPrivateNetwork = true)
        val hosted = listOf(
            HostedServer("11111111-1111-1111-1111-111111111111", "Synced", "one.example.com", false, 1, importId(owner, "mcp", "s1"))
        )
        val suppressed = setOf(importId(owner, "mcp", "s2"))

        val result = pendingMcpSyncServers(listOf(synced, deleted, pending, privateNet), hosted, suppressed, owner)

        assertEquals(listOf(importId(owner, "mcp", "s3") to pending), result)
    }

    @Test
    fun matchingCloudModelsFindsModelsForRotatedProviderKey() {
        val matching = CloudModelRef(
            id = "11111111-1111-1111-1111-111111111111",
            label = local.name,
            upstreamModel = local.model,
            revision = 1,
            baseUrl = local.apiUrl,
            protocol = "openai"
        )
        val otherProvider = matching.copy(
            id = "22222222-2222-2222-2222-222222222222",
            label = "Other"
        )
        val otherUrl = matching.copy(
            id = "33333333-3333-3333-3333-333333333333",
            baseUrl = "https://other.example.com/v1"
        )

        val matched = matchingCloudModelsForPlatform(
            platform = local,
            cloudModels = listOf(matching, otherProvider, otherUrl),
            protocols = setOf("openai")
        )

        assertEquals(listOf(matching), matched)
    }

    @Test
    fun cloudApprovalIsOnlyRequiredForHighRiskMcpTools() {
        val emptyArgs = JsonObject(emptyMap())
        val requestId = "11111111-1111-1111-1111-111111111111"

        // Device tools never prompt for manual approval.
        listOf(
            "web_search",
            "fetch_url",
            "current_datetime",
            "device_location",
            "add_schedule",
            "set_alarm",
            "create_scheduled_task",
            "list_scheduled_tasks",
            "update_scheduled_task",
            "ask_user_question",
            "search_stickers",
            "send_sticker"
        ).forEach { toolName ->
            val deviceApproval = HostedApproval(requestId, "device", toolName, emptyArgs, kind = "device", threadId = requestId)
            assertFalse("$toolName should not require manual approval", deviceApproval.requiresManualApproval())
        }

        // Low-risk hosted MCP tools auto-approve.
        assertFalse(HostedApproval(requestId, "mcp.example.com", "lookup_docs", emptyArgs).requiresManualApproval())
        assertFalse(
            HostedApproval(
                requestId,
                "mcp.example.com",
                "delete_preview",
                emptyArgs,
                annotations = HostedToolAnnotations(readOnlyHint = true)
            ).requiresManualApproval()
        )
        assertFalse(
            HostedApproval(
                requestId,
                "mcp.example.com",
                "cleanup_cache",
                emptyArgs,
                annotations = HostedToolAnnotations(destructiveHint = false)
            ).requiresManualApproval()
        )
        assertFalse(
            HostedApproval(requestId, "mcp.example.com", "custom_op", emptyArgs, highRisk = false)
                .requiresManualApproval(McpToolAnnotations(destructiveHint = true))
        )

        // High-risk hosted MCP tools require manual approval.
        assertTrue(
            HostedApproval(
                requestId,
                "mcp.example.com",
                "custom_op",
                emptyArgs,
                annotations = HostedToolAnnotations(destructiveHint = true)
            ).requiresManualApproval()
        )
        assertTrue(
            HostedApproval(requestId, "mcp.example.com", "custom_op", emptyArgs, highRisk = true)
                .requiresManualApproval()
        )
        assertTrue(
            HostedApproval(requestId, "mcp.example.com", "custom_op", emptyArgs)
                .requiresManualApproval(McpToolAnnotations(destructiveHint = true))
        )
        assertTrue(HostedApproval(requestId, "mcp.example.com", "delete_repository", emptyArgs).requiresManualApproval())
        assertTrue(HostedApproval(requestId, "mcp.example.com", "runShellCommand", emptyArgs).requiresManualApproval())
    }

    @Test
    fun hostedToolDeserializesOptionalAnnotations() {
        val raw = """
            {
              "name": "delete_file",
              "description": "Deletes a file",
              "inputSchema": {"type": "object"},
              "annotations": {"title": "Delete File", "destructiveHint": true, "readOnlyHint": false}
            }
        """.trimIndent()
        val parsed = Json.decodeFromString(HostedTool.serializer(), raw)
        assertEquals("Delete File", parsed.annotations?.title)
        assertEquals(true, parsed.annotations?.destructiveHint)
        assertEquals(false, parsed.annotations?.readOnlyHint)
        assertTrue(isHighRiskMcpTool(parsed.name, parsed.annotations?.toMcpAnnotations()))
    }
}
