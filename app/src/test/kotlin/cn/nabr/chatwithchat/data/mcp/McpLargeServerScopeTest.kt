package cn.nabr.chatwithchat.data.mcp

import cn.nabr.chatwithchat.data.tool.McpToolScope
import cn.nabr.chatwithchat.data.tool.ToolCall
import cn.nabr.chatwithchat.data.tool.ToolCatalogEntry
import cn.nabr.chatwithchat.data.tool.ToolRegistry
import cn.nabr.chatwithchat.data.tool.ToolScopePlanner
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A realistically large MCP server must stay usable end to end.
 *
 * The fixture is the tool list of a production ordering server (麦当劳 / McDonald's China), captured
 * verbatim from `mcp_tools` on a device on 2026-08-20: 29 tools, Chinese descriptions, deeply nested
 * baskets. It is here because every earlier test used a 2–3 tool server, and the failure this catches only
 * appears at scale — a server whose tools do not all fit the advertisement budget.
 *
 * The property under test is not "all 29 fit". It is that the tools a task actually needs are reachable,
 * without advertising their schemas until the model selects the server.
 */
class McpLargeServerScopeTest {

    @Test
    fun everyToolInTheFixtureTranslates() {
        val rejected = fixtures().mapNotNull { fixture ->
            (fixture.translate() as? McpSchemaTranslation.Rejected)
                ?.let { rejection -> "${fixture.name}:${rejection.reason.code}@${rejection.path}" }
        }

        // A non-string `enum` used to reject 7 of these outright. Narrowing keywords are dropped, not fatal.
        assertEquals(
            "no tool in a production ordering server should be untranslatable",
            emptyList<String>(),
            rejected
        )
    }

    @Test
    fun theWholeServerInstallsIntoTheRegistry() {
        val registry = ToolRegistry(emptyList())

        val outcome = registry.installDynamicProviders(providers())

        assertTrue("install failed: ${outcome.exceptionOrNull()?.message}", outcome.isSuccess)
        assertEquals(FIXTURE_COUNT, registry.catalog.count { entry -> entry.definition.name.startsWith("mcp_") })
    }

    @Test
    fun initialRequestOnlyAdvertisesServerSummary() {
        val scope = ToolScopePlanner().createScope(catalogEntries(), initialIntent = "帮我点一份巨无霸套餐")

        assertEquals(setOf(McpToolScope.LOAD_MCP_TOOLS), scope.advertisedToolNames)
        val catalog = scope.definitions.single()
        assertTrue(catalog.description.contains("29 个工具"))
        assertTrue(catalog.toPromptText().length < 2_000)
        assertTrue(ORDERING_PATH.none { catalog.description.contains(namespaced(it)) })
    }

    @Test
    fun loadingServerMakesEverySchemaAvailableEvenWithTightInitialBudget() {
        val scope = ToolScopePlanner(maxAdvertisedTools = 4, maxAdvertisedSchemaChars = 2_000)
            .createScope(catalogEntries(), initialIntent = "点餐")

        val result = scope.loadMcpTools(ToolCall("load", McpToolScope.LOAD_MCP_TOOLS, """{"server":"mcd"}"""))

        assertTrue(result.content, !result.isError)
        assertEquals(FIXTURE_COUNT, scope.mcpExecutableToolNames.size)
        assertEquals(2, scope.definitions.size)
        val dispatcher = scope.definitions.single { it.name == McpToolScope.CALL_MCP_TOOL }
        catalogEntries().forEach { entry ->
            assertTrue(entry.definition.name, dispatcher.description.contains(entry.definition.toPromptText()))
        }
        assertTrue(ORDERING_PATH.all { namespaced(it) in scope.mcpExecutableToolNames })
    }

    private fun catalogEntries(): List<ToolCatalogEntry> {
        val registry = ToolRegistry(emptyList())
        registry.installDynamicProviders(providers()).getOrThrow()
        return registry.catalog
    }

    private fun providers(): List<McpToolProvider> = fixtures().mapNotNull { fixture ->
        val parameters = (fixture.translate() as? McpSchemaTranslation.Accepted)?.parameters ?: return@mapNotNull null
        McpToolProvider(
            server = SERVER,
            descriptor = fixture.descriptor(),
            parameters = parameters,
            invoker = NoopInvoker
        )
    }

    private data class Fixture(val name: String, val description: String, val schemaJson: String) {
        fun descriptor(): McpToolDescriptor = McpToolDescriptor(
            serverId = SERVER_ID,
            toolName = name,
            namespacedName = namespaced(name),
            description = description,
            inputSchemaJson = schemaJson
        )

        fun translate(): McpSchemaTranslation {
            val schema = fixtureJson.parseToJsonElement(schemaJson).jsonObject
            return McpSchemaTranslator.translate(
                properties = schema["properties"] as? JsonObject,
                required = (schema["required"] as? JsonArray)
                    ?.mapNotNull { entry -> (entry as? JsonPrimitive)?.contentOrNull }
                    .orEmpty(),
                rawSchema = schema
            )
        }
    }

    private object NoopInvoker : McpToolInvoker {
        override suspend fun callTool(
            server: McpServerConfig,
            toolName: String,
            arguments: Map<String, Any?>
        ): CallToolResult? = null
    }

    private companion object {
        private const val SERVER_ID = "mcd-fixture"
        private const val FIXTURE_COUNT = 29

        private val ORDERING_PATH =
            listOf("query-nearby-stores", "query-meals", "calculate-price", "create-order")

        private val fixtureJson = Json {
            isLenient = true
            ignoreUnknownKeys = true
        }

        private val SERVER = McpServerConfig(
            serverId = SERVER_ID,
            alias = "mcd",
            displayName = "麦当劳MCP",
            url = "https://mcp.mcd.cn",
            enabled = true
        )

        private fun namespaced(toolName: String): String =
            "mcp_mcd_${toolName.replace('-', '_')}"

        /**
         * Rows are `name<<>>description<<>>schema`, one tool per record. Split on the record boundary
         * rather than on newlines, because both descriptions and schemas contain newlines.
         */
        private fun fixtures(): List<Fixture> {
            val raw = checkNotNull(
                McpLargeServerScopeTest::class.java.getResourceAsStream("/mcp/mcdonalds_tools.txt")
            ) { "fixture missing" }.use { stream -> stream.readBytes().decodeToString() }

            return raw.split(Regex("\\n(?=[a-z][a-z0-9-]*<<>>)"))
                .map { record -> record.trim() }
                .filter { record -> record.isNotEmpty() }
                .map { record ->
                    val parts = record.split("<<>>")
                    require(parts.size == 3) { "malformed fixture record: ${record.take(60)}" }
                    Fixture(parts[0].trim(), parts[1].trim(), parts[2].trim())
                }
        }
    }
}
