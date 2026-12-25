package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.sticker.StickerPresentationArtifact
import cn.nabr.chatwithchat.data.sticker.StickerRepository
import cn.nabr.chatwithchat.data.sticker.StickerResolution
import cn.nabr.chatwithchat.data.sticker.StickerSearchCandidate
import cn.nabr.chatwithchat.data.tool.AddScheduleToolProvider
import cn.nabr.chatwithchat.data.tool.AlarmLauncher
import cn.nabr.chatwithchat.data.tool.AskUserQuestionBroker
import cn.nabr.chatwithchat.data.tool.AskUserQuestionToolProvider
import cn.nabr.chatwithchat.data.tool.ChatTaskAction
import cn.nabr.chatwithchat.data.tool.ChatTaskToolProvider
import cn.nabr.chatwithchat.data.tool.CurrentDateTimeToolProvider
import cn.nabr.chatwithchat.data.tool.ScheduleEventLauncher
import cn.nabr.chatwithchat.data.tool.SearchStickersToolProvider
import cn.nabr.chatwithchat.data.tool.SendStickerToolProvider
import cn.nabr.chatwithchat.data.tool.SetAlarmToolProvider
import cn.nabr.chatwithchat.data.tool.ToolCall
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.data.tool.ToolEnablementOverrides
import cn.nabr.chatwithchat.data.tool.ToolEnablementResolver
import cn.nabr.chatwithchat.data.tool.ToolExecutionContextFactory
import cn.nabr.chatwithchat.data.tool.ToolExecutor
import cn.nabr.chatwithchat.data.tool.ToolPermissionChecker
import cn.nabr.chatwithchat.data.tool.ToolRegistry
import cn.nabr.chatwithchat.data.tool.ToolSource
import cn.nabr.chatwithchat.data.tool.WebSearchToolProvider
import cn.nabr.chatwithchat.data.websearch.WebSearchBackend
import cn.nabr.chatwithchat.data.websearch.WebSearchMode
import cn.nabr.chatwithchat.data.websearch.WebSearchRepository
import cn.nabr.chatwithchat.data.websearch.WebSearchResult
import java.lang.reflect.Proxy
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudDeviceToolsTest {
    private val requestId = "11111111-1111-1111-1111-111111111111"
    private var secret = "synthetic-backend-secret"
    private val query = JsonObject(mapOf("query" to JsonPrimitive("weather today")))
    private val search = HostedApproval(requestId, "device", "web_search", query, "device")
    private val time = HostedApproval(requestId, "device", "current_datetime", JsonObject(emptyMap()), "device")
    private var mode = ToolCallingMode.Auto
    private var web = WebSearchMode.Auto
    private var configured = true
    private var stickers = true
    private var overrides = ToolEnablementOverrides()
    private var calls = 0
    private var duringSearch: () -> Unit = {}
    private val settings = SettingRepository::class.java.let { type ->
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
            when (method.name) {
                "fetchToolCallingMode" -> mode
                "fetchAutomaticStickerRepliesEnabled" -> stickers
                "fetchWebSearchMode" -> web
                "isWebSearchBackendConfigured" -> configured
                "fetchToolEnablementOverrides" -> overrides
                "fetchWebSearchBackend" -> WebSearchBackend.AnySearch
                "fetchWebSearchAnySearchApiKey" -> secret
                else -> error("Unexpected read: ${method.name}")
            }
        } as SettingRepository
    }
    private val repository = object : WebSearchRepository {
        override suspend fun search(query: String, limit: Int): Result<List<WebSearchResult>> {
            calls++
            assertEquals("weather today", query)
            duringSearch()
            return Result.success(
                listOf(
                    WebSearchResult("Forecast", "https://public.example.com/weather?id=1&utm_test=abc#private", "Sunny", "web"),
                    WebSearchResult("Secret", "https://public.example.com/other", secret, "web"),
                    WebSearchResult("Local", "http://127.0.0.1/status", "Private", "web")
                )
            )
        }
    }
    private val zone = ZoneId.of("Asia/Shanghai")
    private val registry = ToolRegistry(
        listOf(
            WebSearchToolProvider(repository),
            CurrentDateTimeToolProvider(Clock.fixed(Instant.parse("2026-01-01T19:00:00Z"), zone), zone)
        )
    )
    private val tools = CloudDeviceTools(settings, registry, ToolExecutor(registry), ToolEnablementResolver())

    @Test
    fun declarationsRespectSearchSetupAndOverridesWithoutExecuting() = runBlocking {
        assertEquals(listOf("device:current_datetime", "device:web_search"), tools.declarations(overrides))
        configured = false
        assertEquals(listOf("device:current_datetime"), tools.declarations(overrides))
        overrides = overrides.withOverride("current_datetime", false)
        assertTrue(tools.declarations(overrides).isEmpty())
        assertEquals(0, calls)
    }

    @Test
    fun pendingIdentityAndSwitchesAreCheckedAgainOnApproval() = runBlocking {
        assertNull(tools.approvedResult(search) { null })
        assertNull(tools.approvedResult(search) { HostedApproval(requestId, "device", search.name, JsonObject(emptyMap()), "device") })
        assertNull(tools.approvedResult(search) { HostedApproval("other", "device", search.name, query, "device") })
        mode = ToolCallingMode.Off
        assertNull(tools.approvedResult(time) { time })
        assertNull(tools.approvedResult(search) { search })
        mode = ToolCallingMode.Auto
        web = WebSearchMode.Off
        assertNull(tools.approvedResult(search) { search })
        web = WebSearchMode.Auto
        overrides = overrides.withOverride("web_search", false)
        assertNull(tools.approvedResult(search) { search })
        assertEquals(0, calls)
    }

    @Test
    fun malformedAndSpoofedRequestsDoNotExecute() = runBlocking {
        val requests = listOf(
            HostedApproval(requestId, "host.example.com", search.name, query),
            HostedApproval(requestId, "host.example.com", search.name, query, "device"),
            HostedApproval(requestId, "device", time.name, query, "device"),
            HostedApproval(requestId, "device", "device_location", JsonObject(emptyMap()), "device"),
            HostedApproval(requestId, "device", search.name, JsonObject(query + ("extra" to JsonPrimitive(1))), "device")
        ) + listOf(JsonPrimitive(true), JsonPrimitive(" "), JsonPrimitive("abc\u202E"), JsonPrimitive("a".repeat(513))).map {
            HostedApproval(requestId, "device", search.name, JsonObject(mapOf("query" to it)), "device")
        }
        requests.forEach { request -> assertNull(tools.approvedResult(request) { error("invalid request") }) }
        assertEquals(0, calls)
    }

    @Test
    fun deviceClockReturnsLocalTimeAndNoSources() = runBlocking {
        val output = checkNotNull(tools.approvedResult(time) { time })
        assertTrue("2026-01-02" in output.text && "03:00" in output.text && "Asia/Shanghai" in output.text)
        val wire = Json.encodeToString(time.decision(true, output))
        assertFalse("sources" in wire || "arguments" in wire)
    }

    @Test
    fun searchReturnsOnlyBoundedEvidenceAndMatchingPublicCitations() = runBlocking {
        val output = checkNotNull(tools.approvedResult(search) { search })
        assertEquals(1, calls)
        val link = output.sources!!.single()
        assertEquals("https://public.example.com/weather?id=1", link.url)
        assertEquals("Forecast", link.title)
        assertTrue("URL: ${link.url}" in output.text && "Sunny" in output.text)
        val wire = Json.encodeToString(search.decision(true, output))
        assertEquals(setOf("allow", "id", "result", "sources"), Json.parseToJsonElement(wire).jsonObject.keys)
        listOf(secret, "127.0.0.1", "private", "utm_", "weather today").forEach { assertFalse(it in wire) }
    }

    @Test
    fun failedSearchRevocationAndCancellationDoNotUploadAnErrorBody() = runBlocking {
        duringSearch = { web = WebSearchMode.Off }
        assertNull(tools.approvedResult(search) { search })
        web = WebSearchMode.Auto
        duringSearch = { secret = "changed-backend-credential" }
        assertNull(tools.approvedResult(search) { search })
        duringSearch = { error(secret) }
        assertNull(tools.approvedResult(search) { search })
        val failure = runCatching { tools.approvedResult(search) { throw CancellationException() } }.exceptionOrNull()
        assertTrue(failure is CancellationException)
    }

    @Test
    fun onlyPublicLinksSurviveAndPayloadIsBounded() {
        val invalid = listOf(
            "http://localhost/", "https://a.lan/", "https://a.internal/", "https://host.example.com:8080/",
            "https://user:secret@host.example.com/", "https://host.example.com/?signature=secret", "file:///local"
        ).map { ToolSource.PublicUrl("Unsafe", it) }
        assertNull(publicSearchEvidence(invalid, secret, false))
        val valid = List(18) { ToolSource.PublicUrl("字".repeat(255), "https://host.example.com/$it", "文".repeat(512)) }
        val output = checkNotNull(publicSearchEvidence(valid, secret, false))
        assertEquals(10, output.sources!!.size)
        assertTrue(output.text.encodeToByteArray().size <= 32_768)
    }

    @Test
    fun denialAndHostedCallsCannotCarryDeviceData() {
        val output = DeviceToolResult(secret)
        val denied = Json.encodeToString(search.decision(false, output))
        assertEquals("""{"id":"$requestId","allow":false}""", denied)
        val remote = HostedApproval(requestId, "host.example.com", search.name, query)
        assertEquals("""{"id":"$requestId","allow":true}""", Json.encodeToString(remote.decision(true, null)))
        assertTrue(runCatching { remote.decision(true, output) }.isFailure)
        assertTrue(runCatching { search.decision(true, null) }.isFailure)
        assertTrue(runCatching { time.decision(true, DeviceToolResult("字".repeat(12_000))) }.isFailure)
    }

    private fun request(name: String, arguments: String) = HostedApproval(
        requestId, "device", name, Json.parseToJsonElement(arguments).jsonObject, "device", requestId, requestId
    )

    @Test
    fun deviceClaimAndReplyWireFailClosed() {
        val claim = DeviceClaim(requestId, true)
        assertEquals("""{"id":"$requestId","claim":true}""", Json.encodeToString(claim))
        val alarm = request("set_alarm", """{"hour":7,"minute":15}""")
        val output = DeviceToolResult("Alarm set")
        assertTrue(runCatching { alarm.decision(true, output) }.isFailure)
        assertTrue(runCatching { alarm.decision(false, output, requestId, "private detail") }.isFailure)
        assertTrue(runCatching { alarm.decision(true, output, "not-a-claim") }.isFailure)
        val denied = Json.encodeToString(alarm.decision(false, output, requestId, "permission_denied"))
        assertEquals(setOf("id", "allow", "claimId", "error"), Json.parseToJsonElement(denied).jsonObject.keys)
        assertFalse("Alarm set" in denied)
        val reply = Json.encodeToString(alarm.decision(true, output, requestId))
        assertEquals(setOf("id", "allow", "claimId", "result"), Json.parseToJsonElement(reply).jsonObject.keys)
        assertFalse(request("read_device_document", """{"path":"/data/local"}""").validDeviceRequest())
        assertFalse(request("read_device_document", """{"uri":"content://fixture"}""").validDeviceRequest())
        assertFalse(request("fetch_url", """{"url":"http://192.168.1.1/"}""").validDeviceRequest())
        assertFalse(safeDeviceOutput("api_key=private-credential"))
        assertFalse(safeDeviceOutput("a".repeat(32_769)))
        assertFalse(deviceRoomKey("https://server.example.com", "a", requestId) == deviceRoomKey("https://server.example.com", "b", requestId))
    }

    @Test
    fun calendarAndAlarmCheckLocalApprovalPermissionAndWriteOnce() = runBlocking {
        var writes = 0
        val calendar = AddScheduleToolProvider(ScheduleEventLauncher { event ->
            assertEquals("Test", event.title)
            writes++
            Result.success(Unit)
        }, zone)
        val alarm = SetAlarmToolProvider(AlarmLauncher { event ->
            assertEquals(7, event.hour)
            writes++
            Result.success(Unit)
        })
        val registry = ToolRegistry(listOf(calendar, alarm))
        var granted = false
        val checker = ToolPermissionChecker { if (granted) emptyList() else it }
        val tools = CloudDeviceTools(settings, registry, ToolExecutor(registry, permissionChecker = checker), ToolEnablementResolver())
        val state = DeviceRunState()
        val requests = listOf(
            request("set_alarm", """{"hour":7,"minute":15}"""),
            request("add_schedule", """{"title":"Test","start_time":"2027-01-01T08:00:00+08:00"}""")
        )
        for (item in requests) {
            assertFalse(tools.allowedNow(item.name))
            overrides = overrides.withOverride(item.name, true)
            val call = ToolCall(item.id, item.name, item.arguments.toString())
            val context = ToolExecutionContextFactory().create(call).getOrThrow()
            assertTrue(runCatching { tools.execute(item, state, null) }.isFailure)
            granted = false
            val error = runCatching { tools.execute(item, DeviceRunState(), context) }.exceptionOrNull()
            assertEquals("permission_denied", (error as DeviceFailure).code)
            granted = true
            tools.execute(item, state, context)
            assertEquals("duplicate", (runCatching { tools.execute(item, state, context) }.exceptionOrNull() as DeviceFailure).code)
        }
        assertEquals(2, writes)
    }

    @Test
    fun stickerSearchIsRunScopedAndNeverSharesPersonalAssets() = runBlocking {
        val id = "builtin.reactions.qq_penguin_heartbroken"
        val type = StickerRepository::class.java
        val stickersRepo = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            when (method.name) {
                "ensureInitialized" -> Unit
                "searchEnabledStatic" -> listOf(
                    StickerSearchCandidate(id, "Hello", "Wave", listOf("tag")),
                    StickerSearchCandidate("user.my_sticker", "PRIVATE", "Secret", emptyList())
                )
                "resolveEnabledStatic" -> StickerResolution.Success(StickerPresentationArtifact(args[1] as String, id, "local-asset-key", "Hello"))
                else -> error("Unexpected read: ${method.name}")
            }
        } as StickerRepository
        val registry = ToolRegistry(listOf(SearchStickersToolProvider(stickersRepo), SendStickerToolProvider(stickersRepo)))
        val tools = CloudDeviceTools(settings, registry, ToolExecutor(registry), ToolEnablementResolver())
        mode = ToolCallingMode.Off
        assertEquals(listOf("device:search_stickers", "device:send_sticker"), tools.declarations(overrides, true))
        val state = DeviceRunState()
        val search = request("search_stickers", """{"query":"hello"}""")
        val send = request("send_sticker", """{"sticker_id":"$id"}""")
        assertFalse(tools.hasStickerCandidate(send, state))
        val candidates = tools.execute(search, state, null)
        assertTrue(tools.hasStickerCandidate(send, state))
        assertTrue(id in candidates.text && "PRIVATE" !in candidates.text && "user." !in candidates.text)
        assertTrue(runCatching { tools.execute(send, DeviceRunState(), null) }.isFailure)
        val output = tools.execute(send, state, null)
        assertFalse(tools.hasStickerCandidate(send, state))
        val wire = Json.encodeToString(send.decision(true, output, requestId))
        assertTrue(id in wire && "local-asset-key" !in wire)
        assertTrue(runCatching { tools.execute(send, state, null) }.isFailure)
        stickers = false
        assertTrue(tools.declarations(overrides, true).isEmpty())
        assertTrue(runCatching { tools.execute(search, DeviceRunState(), null) }.isFailure)
    }

    @Test
    fun userQuestionRunsThroughLocalBrokerAndCancellationRemovesIt() = runBlocking {
        val broker = AskUserQuestionBroker()
        val registry = ToolRegistry(listOf(AskUserQuestionToolProvider(broker)))
        val tools = CloudDeviceTools(settings, registry, ToolExecutor(registry), ToolEnablementResolver())
        val ask = request("ask_user_question", """{"questions":[{"header":"Size","question":"Which?","options":[{"label":"S","description":"Small"},{"label":"M","description":"Medium"}]}]}""")
        val call = ToolCall(ask.id, ask.name, ask.arguments.toString())
        val ctx = ToolExecutionContextFactory().create(call, chatId = CLOUD_QUESTION_CHAT_ID).getOrThrow()
        val operation = async { runCatching { tools.execute(ask, DeviceRunState(), ctx) } }
        val pending = withTimeout(3000) { broker.queued.first { it.isNotEmpty() }.single() }
        assertEquals(CLOUD_QUESTION_CHAT_ID, pending.chatId)
        assertTrue(broker.cancel(pending.requestId))
        assertEquals("cancelled", (operation.await().exceptionOrNull() as DeviceFailure).code)
        assertTrue(broker.queued.value.isEmpty())
    }

    @Test
    fun cloudModeDeclaresCloudScheduledTaskToolsAndNeverDeviceScheduledTaskTools() = runBlocking {
        val unusedStore = sun.misc.Unsafe::class.java
            .getDeclaredField("theUnsafe")
            .apply { isAccessible = true }
            .get(null)
            .let { unsafe ->
                unsafe.javaClass
                    .getMethod("allocateInstance", Class::class.java)
                    .invoke(unsafe, cn.nabr.chatwithchat.data.schedule.ChatTaskStore::class.java) as cn.nabr.chatwithchat.data.schedule.ChatTaskStore
            }
        val taskProviders = ChatTaskAction.entries.map { ChatTaskToolProvider(it, unusedStore) }
        val taskRegistry = ToolRegistry(
            taskProviders + CurrentDateTimeToolProvider(Clock.fixed(Instant.parse("2026-01-01T19:00:00Z"), zone), zone)
        )
        val cloudTools = CloudDeviceTools(settings, taskRegistry, ToolExecutor(taskRegistry), ToolEnablementResolver())

        val supported = cloudTools.declarations(overrides, extended = true, auto = true, stickers = false, cloudScheduledTasks = true)
        assertTrue("cloud:create_scheduled_task" in supported)
        assertTrue("cloud:list_scheduled_tasks" in supported)
        assertTrue("cloud:update_scheduled_task" in supported)
        assertFalse(supported.any { it.startsWith("device:") && it.endsWith("scheduled_task") || it == "device:list_scheduled_tasks" })

        val unsupportedServer = cloudTools.declarations(overrides, extended = true, auto = true, stickers = false, cloudScheduledTasks = false)
        assertFalse(unsupportedServer.any { it.contains("scheduled_task") })

        overrides = overrides.withOverride("create_scheduled_task", false)
        val partiallyDisabled = cloudTools.declarations(overrides, extended = true, auto = true, stickers = false, cloudScheduledTasks = true)
        assertFalse("cloud:create_scheduled_task" in partiallyDisabled)
        assertTrue("cloud:list_scheduled_tasks" in partiallyDisabled)

        val autoOff = cloudTools.declarations(ToolEnablementOverrides(), extended = true, auto = false, stickers = false, cloudScheduledTasks = true)
        assertFalse(autoOff.any { it.startsWith("cloud:") })

        val withMemory = cloudTools.declarations(
            ToolEnablementOverrides(),
            extended = true,
            auto = true,
            stickers = false,
            cloudScheduledTasks = false,
            cloudMemoryTools = true
        )
        assertTrue("cloud:search_memory" in withMemory)

        val memoryDisabled = cloudTools.declarations(
            ToolEnablementOverrides().withOverride("search_memory", false),
            extended = true,
            auto = true,
            stickers = false,
            cloudScheduledTasks = false,
            cloudMemoryTools = true
        )
        assertFalse("cloud:search_memory" in memoryDisabled)

        val memoryAutoOff = cloudTools.declarations(
            ToolEnablementOverrides(),
            extended = true,
            auto = false,
            stickers = false,
            cloudScheduledTasks = false,
            cloudMemoryTools = true
        )
        assertFalse("cloud:search_memory" in memoryAutoOff)
    }
}
