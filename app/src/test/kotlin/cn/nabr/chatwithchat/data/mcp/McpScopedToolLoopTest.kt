package cn.nabr.chatwithchat.data.mcp

import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.tool.McpToolScope
import cn.nabr.chatwithchat.data.tool.ToolApprovalAuthority
import cn.nabr.chatwithchat.data.tool.ToolApprovalBroker
import cn.nabr.chatwithchat.data.tool.ToolApprovalCoordinator
import cn.nabr.chatwithchat.data.tool.ToolCall
import cn.nabr.chatwithchat.data.tool.ToolDefinition
import cn.nabr.chatwithchat.data.tool.ToolExecutionContextFactory
import cn.nabr.chatwithchat.data.tool.ToolExecutor
import cn.nabr.chatwithchat.data.tool.ToolLoopOrchestrator
import cn.nabr.chatwithchat.data.tool.ToolMessage
import cn.nabr.chatwithchat.data.tool.ToolPromptBuilder
import cn.nabr.chatwithchat.data.tool.ToolRegistry
import cn.nabr.chatwithchat.data.tool.ToolResult
import cn.nabr.chatwithchat.data.tool.ToolScope
import cn.nabr.chatwithchat.data.tool.provider.AnthropicNativeToolAdapter
import cn.nabr.chatwithchat.data.tool.provider.GoogleNativeToolAdapter
import cn.nabr.chatwithchat.data.tool.provider.OpenAIChatCompletionsToolAdapter
import cn.nabr.chatwithchat.data.tool.provider.OpenAIResponsesToolAdapter
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import java.lang.reflect.Proxy
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpScopedToolLoopTest {
    @Test
    fun largeServerOnlyAddsTwoFunctionsAndKeepsEverySchemaAcrossNativeAdapters() {
        val harness = Harness()
        harness.install((0 until 160).map { harness.provider("github", "tool_$it") })
        val scope = harness.scope()
        assertEquals(listOf(McpToolScope.LOAD_MCP_TOOLS), scope.definitions.map { it.name })
        assertTrue(scope.definitions.single().toPromptText().length < 2_000)
        assertFalse(scope.definitions.single().description.contains("arguments_json"))

        assertFalse(scope.loadMcpTools(load("github")).isError)

        assertEquals(160, scope.mcpExecutableToolNames.size)
        val tools = scope.definitions
        val dispatcher = tools.single { it.name == McpToolScope.CALL_MCP_TOOL }
        harness.registry.definitions.forEach { definition ->
            assertTrue(definition.name, dispatcher.description.contains(definition.toPromptText()))
        }
        assertEquals(2, OpenAIResponsesToolAdapter().toResponseTools(tools).size)
        assertEquals(2, OpenAIChatCompletionsToolAdapter().toChatCompletionTools(tools).size)
        assertEquals(2, AnthropicNativeToolAdapter().toAnthropicTools(tools).size)
        assertEquals(2, GoogleNativeToolAdapter().toGoogleTools(tools).single().functionDeclarations.size)
    }

    @Test
    fun jsonFallbackRetainsLargeLoadedCatalogAndPriorToolResults() {
        val harness = Harness()
        harness.install((0 until 300).map { harness.provider("github", "tool_$it") })
        val scope = harness.scope()
        val builder = ToolPromptBuilder()
        val initial = builder.buildJsonFallbackPrompt(scope.definitions)
        assertTrue(initial.contains("300 个工具"))
        assertFalse(initial.contains("mcp_github_tool_299"))
        scope.loadMcpTools(load("github"))

        val prompt = builder.buildJsonFallbackPrompt(
            tools = scope.definitions,
            scratchpad = listOf(ToolMessage.toolResult(ToolResult("previous", McpToolScope.CALL_MCP_TOOL, "previous_result_must_survive")))
        )

        assertTrue(prompt.length > 48_000)
        harness.registry.definitions.forEach { definition ->
            assertTrue(definition.name, prompt.contains(definition.toPromptText()))
        }
        assertTrue(prompt.contains("previous_result_must_survive"))
    }

    @Test
    fun jsonLoopLoadsServerThenInvokesItsToolInTheNextRequest() = runBlocking {
        val harness = Harness()
        harness.install(listOf(harness.provider()))
        var round = 0
        harness.loop.runLoop(scope = harness.scope()) { prompt ->
            val response = when (round++) {
                0 -> {
                    assertTrue(prompt.contains("github (github)"))
                    assertFalse(prompt.contains("Name: mcp_github_read"))
                    """{"type":"tool_calls","tool_calls":[{"id":"load","name":"load_mcp_tools","arguments":{"server":"github"}}]}"""
                }
                1 -> {
                    assertTrue(prompt.contains(harness.registry.definitions.single().toPromptText()))
                    """{"type":"tool_calls","tool_calls":[{"id":"invoke","name":"call_mcp_tool","arguments":${invoke("mcp_github_read").arguments}}]}"""
                }
                else -> {
                    assertTrue(prompt.contains("file content"))
                    """{"type":"final_answer","content":"read complete"}"""
                }
            }
            Result.success(response)
        }
        assertEquals(3, round)
        assertEquals(listOf("github:read:/README.md"), harness.calls)
    }

    @Test
    fun sdkPreservesMissingDestructiveAnnotationAsUnspecified() {
        val tool = Json.decodeFromString<io.modelcontextprotocol.kotlin.sdk.types.Tool>(
            """{"name":"read","description":"read data","inputSchema":{"type":"object"},"annotations":{"readOnlyHint":false}}"""
        )
        assertNull(tool.annotations?.destructiveHint)
    }

    @Test
    fun switchingServersReplacesSchemasAndDisabledToolsNeverLoad() = runBlocking {
        val harness = Harness()
        harness.install(listOf(harness.provider("github", "read"), harness.provider("github", "disabled"), harness.provider("files", "list")))
        val scope = harness.scope(excluding = "mcp_github_disabled")

        scope.loadMcpTools(load("github"))
        assertEquals(setOf("mcp_github_read"), scope.mcpExecutableToolNames)
        assertTrue(harness.loop.executeScopedToolCalls(listOf(invoke("mcp_github_disabled")), scope).single().isError)
        scope.loadMcpTools(load("files"))
        assertEquals(setOf("mcp_files_list"), scope.mcpExecutableToolNames)
        assertFalse(scope.definitions.last().description.contains("mcp_github_read"))
        assertTrue(harness.loop.executeScopedToolCalls(listOf(invoke("mcp_github_read")), scope).single().isError)
        assertTrue(harness.calls.isEmpty())
    }

    @Test
    fun loadAndInvokeInSameResponseCannotBypassLoading() = runBlocking {
        val harness = Harness()
        harness.install(listOf(harness.provider()))
        val scope = harness.scope()
        val results = harness.loop.executeScopedToolCalls(listOf(load("github"), invoke("mcp_github_read")), scope)

        assertFalse(results.single { it.callId == "load" }.isError)
        assertTrue(results.single { it.callId == "invoke" }.content.startsWith("tool_unavailable:"))
        assertTrue(harness.calls.isEmpty())
    }

    @Test
    fun unmarkedToolExecutesThroughRealValidationAndCallBoundAutoApproval() = runBlocking {
        val harness = Harness()
        harness.install(listOf(harness.provider()))
        val scope = harness.scope()
        scope.loadMcpTools(load("github"))

        val result = harness.loop.executeScopedToolCalls(listOf(invoke("mcp_github_read")), scope).single()

        assertFalse(result.content, result.isError)
        assertEquals(McpToolScope.CALL_MCP_TOOL, result.name)
        assertEquals("invoke", result.callId)
        assertEquals(listOf("github:read:/README.md"), harness.calls)
        assertNull(harness.broker.pending)
    }

    @Test
    fun malformedInnerArgumentsAndUnloadedToolsCannotReachServer() = runBlocking {
        val harness = Harness()
        harness.install(listOf(harness.provider()))
        val scope = harness.scope()
        scope.loadMcpTools(load("github"))
        for (arguments in listOf("{}", "{\"path\":3}", "[]", "{invalid")) {
            val result = harness.loop.executeScopedToolCalls(listOf(invoke("mcp_github_read", arguments)), scope).single()
            assertTrue("accepted $arguments", result.isError)
        }
        assertTrue(scope.loadMcpTools(load("not-enabled")).isError)
        assertTrue(harness.calls.isEmpty())
        assertNull(harness.broker.pending)
    }

    @Test
    fun removingServerAfterLoadingPreventsExecution() = runBlocking {
        val harness = Harness()
        harness.install(listOf(harness.provider()))
        val scope = harness.scope()
        scope.loadMcpTools(load("github"))
        harness.install(emptyList())

        assertTrue(harness.loop.executeScopedToolCalls(listOf(invoke("mcp_github_read")), scope).single().isError)
        assertTrue(harness.calls.isEmpty())
    }

    @Test
    fun onlyDestructiveTrueRequiresPromptWhenPreferenceIsEnabled() = runBlocking {
        val harness = Harness()
        for (hint in listOf(null, false, true)) {
            // Even readOnly=true does not override destructive=true; readOnly=false does not block
            // default approval for false/missing destructiveHint, per the user's selected rule.
            harness.install(listOf(harness.provider(annotations = McpToolAnnotations(readOnlyHint = hint == true, destructiveHint = hint))))
            assertEquals(hint != true, harness.autoPolicy.allows(ToolCall("id", "mcp_github_read", "{}")))
        }
        val scope = harness.scope()
        scope.loadMcpTools(load("github"))
        val pendingCall = async { harness.loop.executeScopedToolCalls(listOf(invoke("mcp_github_read")), scope).single() }
        repeat(100) { if (harness.broker.pending == null) yield() }
        val pending = checkNotNull(harness.broker.pending)
        assertEquals("mcp_github_read", pending.call.name)
        assertTrue(pending.call.arguments.contains("/README.md"))
        assertTrue(harness.calls.isEmpty())
        harness.broker.deny(pending.requestId)
        assertTrue(pendingCall.await().isError)
    }

    @Test
    fun disablingPreferenceTakesEffectOnNextCallWithoutRefreshingRegistry() = runBlocking {
        val harness = Harness()
        harness.install(listOf(harness.provider()))
        val scope = harness.scope()
        scope.loadMcpTools(load("github"))
        assertFalse(harness.loop.executeScopedToolCalls(listOf(invoke("mcp_github_read")), scope).single().isError)
        harness.allowLowRisk = false

        val pendingCall = async { harness.loop.executeScopedToolCalls(listOf(invoke("mcp_github_read")), scope).single() }
        repeat(100) { if (harness.broker.pending == null) yield() }
        val pending = checkNotNull(harness.broker.pending)
        assertEquals(1, harness.calls.size)
        harness.broker.deny(pending.requestId)
        assertTrue(pendingCall.await().isError)
    }

    private class Harness {
        var allowLowRisk = true
        val calls = mutableListOf<String>()
        val registry = ToolRegistry(emptyList())
        private val settings = Proxy.newProxyInstance(
            SettingRepository::class.java.classLoader,
            arrayOf(SettingRepository::class.java)
        ) { _, method, _ ->
            check(method.name == "fetchMcpAllowLowRiskOperations") { method.name }
            allowLowRisk
        } as SettingRepository
        val autoPolicy = McpAutoApprovalPolicy(registry, settings)
        private val authority = ToolApprovalAuthority()
        private val contexts = ToolExecutionContextFactory()
        val broker = ToolApprovalBroker(ToolApprovalCoordinator(registry, authority, contexts), autoApprovalPolicy = autoPolicy)
        val loop = ToolLoopOrchestrator(
            ToolExecutor(registry, approvalAuthority = authority, executionContextFactory = contexts),
            toolApprovalBroker = broker
        )

        fun install(providers: List<McpToolProvider>) = registry.installDynamicProviders(providers).getOrThrow()

        fun scope(excluding: String = ""): ToolScope = loop.createToolScope(registry.definitions.filter { it.name != excluding })

        fun provider(server: String = "github", tool: String = "read", annotations: McpToolAnnotations = McpToolAnnotations()): McpToolProvider = McpToolProvider(
            server = McpServerConfig(server, server, server, "https://example.invalid/mcp", enabled = true),
            descriptor = McpToolDescriptor(server, tool, "mcp_${server}_$tool", "读取仓库文件", "{}", annotations),
            parameters = ToolDefinition.Parameters(
                properties = mapOf("path" to ToolDefinition.Parameter(type = "string")),
                required = listOf("path")
            ),
            invoker = object : McpToolInvoker {
                override suspend fun callTool(server: McpServerConfig, toolName: String, arguments: Map<String, Any?>): CallToolResult {
                    calls += "${server.alias}:$toolName:${arguments["path"]}"
                    return CallToolResult(listOf(TextContent("file content")), false)
                }
            }
        )
    }

    private companion object {
        fun load(server: String) = ToolCall("load", McpToolScope.LOAD_MCP_TOOLS, """{"server":"$server"}""")

        fun invoke(tool: String, arguments: String = """{"path":"/README.md"}""") = ToolCall(
            "invoke",
            McpToolScope.CALL_MCP_TOOL,
            buildJsonObject {
                put("tool", tool)
                put("arguments_json", arguments)
            }.toString()
        )
    }
}
