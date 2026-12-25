package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.safeHttpUrlOrNull
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.sticker.STICKER_PACK_ID_BUILTIN_REACTIONS
import cn.nabr.chatwithchat.data.sticker.StickerPresentationArtifact
import cn.nabr.chatwithchat.data.tool.AddScheduleToolProvider
import cn.nabr.chatwithchat.data.tool.AlwaysGrantedToolPermissionChecker
import cn.nabr.chatwithchat.data.tool.AskUserQuestionToolProvider
import cn.nabr.chatwithchat.data.tool.ChatTaskToolProvider
import cn.nabr.chatwithchat.data.tool.CurrentDateTimeToolProvider
import cn.nabr.chatwithchat.data.tool.DeviceLocationToolProvider
import cn.nabr.chatwithchat.data.tool.FetchUrlToolProvider
import cn.nabr.chatwithchat.data.tool.MAX_STICKER_SEARCH_CALLS_PER_REQUEST
import cn.nabr.chatwithchat.data.tool.STICKER_CANDIDATE_IDS_SESSION_KEY
import cn.nabr.chatwithchat.data.tool.SearchStickersToolProvider
import cn.nabr.chatwithchat.data.tool.SendStickerToolProvider
import cn.nabr.chatwithchat.data.tool.SetAlarmToolProvider
import cn.nabr.chatwithchat.data.tool.ToolArgumentsValidator
import cn.nabr.chatwithchat.data.tool.ToolCall
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.data.tool.ToolDefinition
import cn.nabr.chatwithchat.data.tool.ToolEnablementOverrides
import cn.nabr.chatwithchat.data.tool.ToolEnablementResolver
import cn.nabr.chatwithchat.data.tool.ToolExecutionContext
import cn.nabr.chatwithchat.data.tool.ToolExecutionSessionState
import cn.nabr.chatwithchat.data.tool.ToolExecutor
import cn.nabr.chatwithchat.data.tool.ToolPermissionChecker
import cn.nabr.chatwithchat.data.tool.ToolRegistry
import cn.nabr.chatwithchat.data.tool.ToolResult
import cn.nabr.chatwithchat.data.tool.ToolSource
import cn.nabr.chatwithchat.data.tool.WebSearchToolProvider
import cn.nabr.chatwithchat.data.websearch.WebSearchBackend
import cn.nabr.chatwithchat.data.websearch.WebSearchMode
import java.net.URI
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Serializable
internal class DeviceSearchSource(val title: String, val url: String)

internal class DeviceToolResult(
    val text: String,
    val sources: List<DeviceSearchSource>? = null,
    val sticker: DeviceSticker? = null
)

internal val legacyDeviceNames = setOf("current_datetime", "web_search")
internal val stickerNames = setOf("search_stickers", "send_sticker")
internal val permissionDeviceNames = setOf("device_location", "add_schedule", "set_alarm")
internal val taskNames = setOf("create_scheduled_task", "update_scheduled_task", "list_scheduled_tasks")
internal val deviceFailures = setOf("permission_denied", "unavailable", "timeout", "duplicate", "cancelled")
internal val deviceIdPattern = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
private val builtinStickerId = Regex("builtin[.]reactions[.][a-zA-Z0-9_-]{1,142}")
private val providerNames = legacyDeviceNames + stickerNames + taskNames +
    setOf("device_location", "add_schedule", "set_alarm", "ask_user_question", "fetch_url")
private val deviceDeclaredNames = providerNames - taskNames

internal fun DeviceSticker.isBuiltin() = packId == STICKER_PACK_ID_BUILTIN_REACTIONS && stickerId.matches(builtinStickerId)

internal class DeviceFailure(val code: String) : Exception() {
    init { require(code in deviceFailures) }
}

/** Never shared between runs. Search results grant no access to a URI outside this set. */
internal class DeviceRunState {
    val session = ToolExecutionSessionState(supportsVisualInput = false, supportsUserInteraction = true)
    val publicUrls = mutableSetOf<String>()
    val writes = mutableSetOf<String>()
    val candidates = mutableSetOf<String>()
    var stickerSearches = 0
    var stickerSent = false
}

private val clockName = ToolDefinition.CurrentDateTime.name
private val searchName = ToolDefinition.WebSearch.name
private val unsafeText = Regex("""[\x00-\x1f\x7f\u202a-\u202e\u2066-\u2069]""")
private val credentialText = Regex("""(?i)\bbearer\s+|(?:api[_-]?key|token|password|secret)\s*[:=]|\bsk-[\w-]{16,}""")
private val publicParameter = Regex("""(id|v|p|page|article|lang)=[-.\w]{1,32}""")

internal fun HostedApproval.searchQuery(): String? {
    if (name != searchName || arguments.keys != setOf("query")) return null
    val query = (arguments["query"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    return query.takeIf {
        it.isNotBlank() && it.length <= 512 && !unsafeText.containsMatchIn(it) &&
            !credentialText.containsMatchIn(it) && Charsets.UTF_8.newEncoder().canEncode(it)
    }
}

internal fun HostedApproval.validDeviceRequest(): Boolean {
    if (kind != "device" || host != "device" || !id.matches(deviceIdPattern) ||
        threadId?.matches(deviceIdPattern) == false || callId?.matches(deviceIdPattern) == false ||
        (threadId == null && name !in legacyDeviceNames)
    ) return false
    val encoded = arguments.toString()
    if (encoded.length > 16_000 || credentialText.containsMatchIn(encoded) || unsafeText.containsMatchIn(encoded)) return false
    return when (name) {
        clockName, "device_location", "read_device_document" -> arguments.isEmpty()
        searchName -> searchQuery() != null
        "send_sticker" -> arguments.keys == setOf("sticker_id") &&
            (arguments["sticker_id"] as? JsonPrimitive)?.content?.matches(builtinStickerId) == true
        "fetch_url" -> (arguments["url"] as? JsonPrimitive)?.content?.let { it == publicCitation(it) } == true
        else -> name in providerNames
    }
}

internal fun HostedApproval.sameRequest(other: HostedApproval?): Boolean = other != null && id == other.id &&
    host == other.host && name == other.name && kind == other.kind && threadId == other.threadId && callId == other.callId && arguments == other.arguments

internal class CloudDeviceTools @Inject constructor(
    private val settings: SettingRepository,
    private val registry: ToolRegistry,
    private val executor: ToolExecutor,
    private val resolver: ToolEnablementResolver,
    private val permissionChecker: ToolPermissionChecker
) {
    constructor(
        settings: SettingRepository,
        registry: ToolRegistry,
        executor: ToolExecutor,
        resolver: ToolEnablementResolver
    ) : this(settings, registry, executor, resolver, AlwaysGrantedToolPermissionChecker)

    fun hasPermissions(name: String): Boolean =
        permissionChecker.missingRequirements(registry.permissionRequirementsFor(name)).isEmpty()

    fun hasFetchedUrlCandidate(request: HostedApproval, state: DeviceRunState): Boolean {
        if (request.name != "fetch_url") return true
        val url = (request.arguments["url"] as? JsonPrimitive)?.content ?: return false
        return url in state.publicUrls
    }
    suspend fun declarations(
        overrides: ToolEnablementOverrides,
        extended: Boolean = false,
        cloudScheduledTasks: Boolean = false,
        cloudMemoryTools: Boolean = false
    ): List<String> {
        return declarations(
            overrides,
            extended,
            settings.fetchToolCallingMode() == ToolCallingMode.Auto,
            extended && settings.fetchAutomaticStickerRepliesEnabled(),
            cloudScheduledTasks,
            cloudMemoryTools
        )
    }

    suspend fun declarations(
        overrides: ToolEnablementOverrides,
        extended: Boolean,
        auto: Boolean,
        stickers: Boolean,
        cloudScheduledTasks: Boolean = false,
        cloudMemoryTools: Boolean = false
    ): List<String> {
        val names = if (extended) deviceDeclaredNames else legacyDeviceNames
        val selected = names.filter { (if (it in stickerNames) stickers else auto) && enabled(it, overrides) }.toMutableList()
        if (!selected.containsAll(stickerNames)) selected.removeAll(stickerNames)
        if (searchName !in selected) selected.remove("fetch_url")
        if (extended && auto && "read_device_document" !in overrides.disabledToolNames) selected.add("read_device_document")
        val cloudTasks = if (cloudScheduledTasks && auto) {
            taskNames.filter { enabled(it, overrides) }.map { "cloud:$it" }
        } else {
            emptyList()
        }
        val cloudMemory = if (cloudMemoryTools && auto && "search_memory" !in overrides.disabledToolNames) {
            listOf("cloud:search_memory")
        } else {
            emptyList()
        }
        return selected.map { "device:$it" } + cloudTasks + cloudMemory
    }

    private suspend fun enabled(name: String, overrides: ToolEnablementOverrides): Boolean {
        if (name in overrides.disabledToolNames) return false
        if (name == "read_device_document") return true
        val entry = registry.catalogEntryFor(name) ?: return false
        if (!resolver.isEnabled(entry, overrides)) return false
        val provider = registry.providerFor(name)
        return when (name) {
            clockName -> provider is CurrentDateTimeToolProvider
            searchName, "fetch_url" -> (if (name == searchName) provider is WebSearchToolProvider else provider is FetchUrlToolProvider) &&
                settings.fetchWebSearchMode() == WebSearchMode.Auto && settings.isWebSearchBackendConfigured()
            "device_location" -> provider is DeviceLocationToolProvider
            "add_schedule" -> provider is AddScheduleToolProvider
            "set_alarm" -> provider is SetAlarmToolProvider
            "ask_user_question" -> provider is AskUserQuestionToolProvider
            "search_stickers" -> provider is SearchStickersToolProvider
            "send_sticker" -> provider is SendStickerToolProvider
            in taskNames -> provider is ChatTaskToolProvider
            else -> false
        }
    }

    suspend fun allowedNow(name: String): Boolean {
        val overrides = settings.fetchToolEnablementOverrides()
        return if (name in stickerNames) {
            settings.fetchAutomaticStickerRepliesEnabled() && stickerNames.all { enabled(it, overrides) }
        } else {
            settings.fetchToolCallingMode() == ToolCallingMode.Auto && enabled(name, overrides)
        }
    }

    fun validArguments(request: HostedApproval): Boolean {
        if (!request.validDeviceRequest()) return false
        if (request.name !in providerNames) return true
        val definition = registry.definitionFor(request.name) ?: return false
        return ToolArgumentsValidator().validate(definition, request.arguments.toString()).isValid
    }

    // Do not race a second device for a sticker it found. The executor validates the same
    // candidate again after the claim. Only a local search in this run can populate the session.
    fun hasStickerCandidate(request: HostedApproval, state: DeviceRunState): Boolean {
        val call = ToolCall(request.id, request.name, request.arguments.toString())
        return request.name == "send_sticker" && !state.stickerSent &&
            registry.providerFor(call.name) is SendStickerToolProvider && registry.validateSessionCall(call, state.session) == null
    }

    // Legacy servers have only two read-only device capabilities and no exclusive claim protocol.
    suspend fun approvedResult(request: HostedApproval, pending: suspend () -> HostedApproval?): DeviceToolResult? {
        if (request.name !in legacyDeviceNames || !validArguments(request)) return null
        return try {
            if (!request.sameRequest(pending())) return null
            execute(request, DeviceRunState(), null)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }

    suspend fun execute(request: HostedApproval, state: DeviceRunState, context: ToolExecutionContext?): DeviceToolResult {
        if (!validArguments(request) || !allowedNow(request.name)) throw DeviceFailure("unavailable")
        val call = ToolCall(request.id, request.name, request.arguments.toString())
        val beforeSearch = if (request.name == searchName) searchScope() else null
        when (request.name) {
            "fetch_url" -> if (request.arguments.getValue("url").jsonPrimitive.content !in state.publicUrls) throw DeviceFailure("unavailable")
            "search_stickers" -> if (state.stickerSent || state.stickerSearches++ >= MAX_STICKER_SEARCH_CALLS_PER_REQUEST) throw DeviceFailure("duplicate")
            "send_sticker" -> if (state.stickerSent) throw DeviceFailure("duplicate")
        }
        if (registry.securityPolicyFor(call.name).effect.isWriteCapable) {
            if (context == null || !context.matchesOperation(call)) throw DeviceFailure("unavailable")
            if (!state.writes.add(context.operationHash)) throw DeviceFailure("duplicate")
        }
        currentCoroutineContext().ensureActive()
        val result = executor.execute(call, setOf(request.name), executionContext = context, sessionState = state.session)
        if (result.isError || result.name != request.name || result.callId != request.id) {
            throw DeviceFailure(when (result.metadata["error_code"]) {
                "tool_permission_denied" -> "permission_denied"
                "tool_timeout" -> "timeout"
                else -> "unavailable"
            })
        }
        val output = when (request.name) {
            searchName -> {
                if (beforeSearch == null || beforeSearch != searchScope()) throw DeviceFailure("unavailable")
                publicSearchEvidence(result.sources, beforeSearch.second, result.metadata["result_count"] == "0")
                    ?.also { value -> value.sources.orEmpty().forEach { state.publicUrls.add(it.url) } }
            }
            "search_stickers" -> stickerCandidates(result, state)
            "send_sticker" -> {
                val asset = executor.presentationArtifacts(result).filterIsInstance<StickerPresentationArtifact>().singleOrNull()
                    ?: throw DeviceFailure("unavailable")
                if (asset.stickerId != request.arguments.getValue("sticker_id").jsonPrimitive.content) throw DeviceFailure("unavailable")
                state.stickerSent = true
                DeviceToolResult(result.content, sticker = DeviceSticker(STICKER_PACK_ID_BUILTIN_REACTIONS, asset.stickerId))
            }
            "ask_user_question" -> if (result.metadata["status"] == "answered") DeviceToolResult(result.content) else throw DeviceFailure("cancelled")
            "device_location" -> DeviceToolResult(buildJsonObject {
                for (field in listOf("latitude", "longitude", "accuracy_meters")) result.metadata[field]?.let { put(field, it) }
            }.toString())
            "create_scheduled_task", "update_scheduled_task" -> {
                // An update must not disclose a local prompt or title the user did not approve sharing.
                val receipt = Json.parseToJsonElement(result.content) as JsonObject
                DeviceToolResult(JsonObject(receipt.filterKeys { it in setOf("taskId", "enabled", "nextRunAt", "timeZone") }).toString())
            }
            "add_schedule" -> DeviceToolResult("Calendar event added on the device.")
            "set_alarm" -> DeviceToolResult("Alarm request accepted by the device clock app.")
            else -> DeviceToolResult(result.content)
        } ?: throw DeviceFailure("unavailable")
        if (!allowedNow(request.name)) throw DeviceFailure("unavailable")
        return output
    }

    private fun stickerCandidates(result: ToolResult, state: DeviceRunState): DeviceToolResult {
        // Only bundled catalog data is eligible for automatic sharing. Never return user imports,
        // asset paths, checksums, image bytes or the provider's raw fallback text.
        val candidates = (result.structuredContent as? JsonObject)?.get("candidates") as? JsonArray
        val safe = candidates.orEmpty().filterIsInstance<JsonObject>().mapNotNull { item ->
            val id = item["sticker_id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            if (!id.matches(builtinStickerId)) return@mapNotNull null
            JsonObject(item.filterKeys { it in setOf("sticker_id", "title", "alt_text") })
        }
        val payload = buildJsonObject { put("candidates", JsonArray(safe)) }
        state.candidates.addAll(safe.map { it.getValue("sticker_id").jsonPrimitive.content })
        // The account loop can choose a candidate from either approved search in this run.
        state.session.replaceValues(STICKER_CANDIDATE_IDS_SESSION_KEY, state.candidates)
        return DeviceToolResult(payload.toString())
    }

    private suspend fun searchScope(): Pair<WebSearchBackend, String> {
        val backend = settings.fetchWebSearchBackend()
        val secret = when (backend) {
            WebSearchBackend.AnySearch -> settings.fetchWebSearchAnySearchApiKey().trim()
            WebSearchBackend.Searxng -> settings.fetchWebSearchSearxngBaseUrl().trim().trimEnd('/')
        }
        return backend to secret
    }
}

internal fun publicSearchEvidence(sources: List<ToolSource>, secret: String, empty: Boolean): DeviceToolResult? {
    if (empty && sources.isEmpty()) return DeviceToolResult("No web search results.", emptyList())
    val citations = mutableListOf<DeviceSearchSource>()
    val evidence = StringBuilder()
    var remaining = 32_768
    for (source in sources.filterIsInstance<ToolSource.PublicUrl>()) {
        val url = publicCitation(source.url) ?: continue
        if (citations.any { it.url == url }) continue
        val title = source.title.safeExcerpt(256).ifBlank { URI(url).host }
        val snippet = source.snippet.safeExcerpt(512)
        val item = buildString {
            appendLine("${citations.size + 1}. $title")
            appendLine("URL: $url")
            if (snippet.isNotEmpty()) appendLine("Snippet: $snippet")
        }
        if (secret.isNotBlank() && secret in item) continue
        val size = item.encodeToByteArray().size
        if (size > remaining) break
        evidence.append(item)
        remaining -= size
        citations.add(DeviceSearchSource(title, url))
        if (citations.size == 10) break
    }
    if (citations.isEmpty()) return null
    return DeviceToolResult(evidence.toString().trimEnd(), citations)
}

private fun String.safeExcerpt(limit: Int): String = trim().takeIf {
    it.length <= limit && !unsafeText.containsMatchIn(it) && !it.contains("://") &&
        !credentialText.containsMatchIn(it) && Charsets.UTF_8.newEncoder().canEncode(it)
}.orEmpty()

private fun publicCitation(raw: String): String? {
    val uri = URI(raw.safeHttpUrlOrNull() ?: return null)
    val host = uri.host.lowercase()
    if (canonicalCloudModelBase("https://$host") == null || host.substringAfterLast('.') in setOf("lan", "home", "arpa")) return null
    val scheme = uri.scheme.lowercase()
    if (uri.port != -1 && uri.port != (if (scheme == "https") 443 else 80)) return null
    val query = uri.rawQuery.orEmpty().split('&').filterNot { it.isEmpty() || it.startsWith("utm_", ignoreCase = true) }
    if (query.any { !publicParameter.matches(it) }) return null
    val url = "$scheme://$host${uri.rawPath.ifEmpty { "/" }}" + if (query.isEmpty()) "" else "?${query.joinToString("&")}"
    return url.takeIf { it.length <= 2048 && !unsafeText.containsMatchIn(it) && !credentialText.containsMatchIn(it) }
}
