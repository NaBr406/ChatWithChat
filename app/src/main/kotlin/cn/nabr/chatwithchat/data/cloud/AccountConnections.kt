package cn.nabr.chatwithchat.data.cloud

import android.content.Context
import cn.nabr.chatwithchat.data.mcp.McpConnectionManager
import cn.nabr.chatwithchat.data.mcp.McpSchemaTranslation
import cn.nabr.chatwithchat.data.mcp.McpSchemaTranslator
import cn.nabr.chatwithchat.data.mcp.McpServerCatalogEntry
import cn.nabr.chatwithchat.data.mcp.McpServerConfig
import cn.nabr.chatwithchat.data.mcp.McpServerRepository
import cn.nabr.chatwithchat.data.mcp.McpToolAnnotations
import cn.nabr.chatwithchat.data.mcp.McpToolDescriptor
import cn.nabr.chatwithchat.data.mcp.McpToolNamespace
import cn.nabr.chatwithchat.data.mcp.McpToolProvider
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.tool.AskUserQuestionBroker
import cn.nabr.chatwithchat.data.tool.ToolCallingMode
import cn.nabr.chatwithchat.data.tool.ToolRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class ServerPlan(val id: String, val label: String, val host: String, val updated: Long)
internal class ConnectionOffer(
    val origin: String,
    val account: String,
    val models: List<CloudModelUploadPlan>,
    val servers: List<ServerPlan>
)
internal data class ConnectionState(
    val available: Boolean = false,
    val deviceToolsUnavailable: Boolean = false,
    val generation: Long = 0,
    val mayImport: Boolean = false,
    val prompt: ApprovalPrompt? = null,
    val offer: ConnectionOffer? = null,
    val busy: Boolean = false,
    val failed: Boolean = false,
    val catalog: List<McpServerCatalogEntry> = emptyList()
)

@Singleton
internal class AccountConnections @Inject constructor(
    @ApplicationContext context: Context,
    private val settings: SettingRepository,
    private val repository: McpServerRepository,
    private val manager: McpConnectionManager,
    private val registry: ToolRegistry,
    private val deviceTools: CloudDeviceTools,
    private val actions: CloudDeviceActions,
    val questions: AskUserQuestionBroker
) {
    private val preferences = context.getSharedPreferences("connection-import-v1", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val syncLock = Mutex()
    private val data = MutableStateFlow(ConnectionState())
    val state = data.asStateFlow()
    @Volatile private var client: CloudChatClient? = null
    private var work: Job? = null
    private var hosted = emptyMap<String, HostedServer>()
    private var owner = ""
    private var origin = ""
    private var generation = 0L
    private var notifiedGeneration: Long? = null
    private var onModelsSynced: () -> Unit = {}

    fun optedOutPlatformUids(): Set<String> {
        val currentOwner = owner.ifBlank { return emptySet() }
        return preferences.getStringSet(optOutPlatformsKey(currentOwner), null)?.toSet().orEmpty()
    }

    fun isPlatformAutoSyncDisabled(platformUid: String): Boolean =
        platformUid in optedOutPlatformUids()

    fun setPlatformAutoSyncDisabled(platformUid: String, disabled: Boolean) {
        val currentOwner = owner.ifBlank { return }
        val updated = optedOutPlatformUids().toMutableSet()
        if (disabled) updated.add(platformUid) else updated.remove(platformUid)
        preferences.edit().putStringSet(optOutPlatformsKey(currentOwner), updated).apply()
    }

    private fun deletedMcpSources(): Set<String> {
        val currentOwner = owner.ifBlank { return emptySet() }
        return preferences.getStringSet(deletedMcpKey(currentOwner), null)?.toSet().orEmpty()
    }

    private fun recordDeletedMcpSource(source: String) {
        val currentOwner = owner.ifBlank { return }
        val updated = deletedMcpSources().toMutableSet()
        if (updated.add(source)) {
            preferences.edit().putStringSet(deletedMcpKey(currentOwner), updated).apply()
        }
    }

    private fun optOutPlatformsKey(accountOwner: String) = "opt_out_platform:$accountOwner"
    private fun deletedMcpKey(accountOwner: String) = "deleted_mcp:$accountOwner"

    fun consumeDeviceToolsNotice(epoch: Long): Boolean {
        if (generation != epoch || notifiedGeneration == epoch) return false
        notifiedGeneration = epoch
        return true
    }

    private val decisions = mutableMapOf<Pair<String, String>, Job>()
    private val runs = mutableMapOf<String, DeviceRunState>()

    @Synchronized
    fun clear() {
        client = null
        val stale = decisions.values.toList()
        decisions.clear()
        runs.clear()
        stale.forEach { it.cancel() }
        work?.cancel()
        work = null
        hosted = emptyMap()
        owner = ""
        origin = ""
        onModelsSynced = {}
        generation++
        data.value = ConnectionState()
        registry.installHostedProviders(emptyList())
    }

    fun attach(
        api: CloudChatClient,
        address: String,
        accountOwner: String,
        migration: AutomaticLegacyMigration?,
        onModelsSynced: () -> Unit = {}
    ) {
        clear()
        client = api
        origin = address
        owner = accountOwner
        this.onModelsSynced = onModelsSynced
        data.value = ConnectionState(available = api.supportsHostedMcp, generation = generation)
        operate(api) {
            load(api)
            if (migration == null) return@operate
            val mayImport = withContext(Dispatchers.IO) { migration.claim(accountOwner) }
            if (client !== api) return@operate
            data.update { it.copy(mayImport = mayImport) }
            if (mayImport) syncLocalConnections(api, includeMcp = true)
        }
    }

    private fun operate(api: CloudChatClient, block: suspend () -> Unit) {
        if (client !== api || data.value.busy) return
        data.update { it.copy(busy = true, failed = false) }
        work = scope.launch {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (client === api) data.update { it.copy(failed = true) }
            } finally {
                if (client === api) data.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun offer(api: CloudChatClient) {
        val account = api.connectionScope() ?: return
        val known = if (api.supportsModelImport) api.listModels() else emptyList()
        val plans = if (api.supportsModelImport) modelImportPlans(settings.fetchPlatformV2s(), settings.fetchPlatformModels(),
            api.byokProtocols, known, api.supportsByokHeaders, api.supportsFullOpenAiUrl) else emptyList()
        val servers = if (api.supportsHostedMcp) repository.loadServers().filter { it.hostable() }.map { it.plan() }
            .filterNot { plan -> hosted.values.any { it.source == importId(owner, "mcp", plan.id) } } else emptyList()
        if (client !== api) return
        if (plans.isEmpty() && servers.isEmpty()) {
            preferences.edit().putBoolean(owner, true).apply()
            return
        }
        data.update { it.copy(offer = ConnectionOffer(origin, account.takeLast(8), plans, servers)) }
    }

    private fun McpServerConfig.plan() = ServerPlan(serverId, displayName, URI(url).host, updatedAt)

    fun dismiss(offer: ConnectionOffer) {
        if (data.value.offer !== offer || data.value.busy) return
        preferences.edit().putBoolean(owner, true).apply()
        data.update { it.copy(offer = null) }
    }

    fun approve(offer: ConnectionOffer, refresh: () -> Unit) {
        val api = client ?: return
        if (data.value.offer !== offer || !data.value.mayImport || origin != offer.origin) return
        operate(api) {
            var failed = false
            val known = if (offer.models.isEmpty()) mutableListOf() else api.listModels().toMutableList()
            val platforms = settings.fetchPlatformV2s()
            val allowed = modelImportPlans(platforms, settings.fetchPlatformModels(), api.byokProtocols, known, api.supportsByokHeaders, api.supportsFullOpenAiUrl)
            val preferred = settings.resolveDefaultChatModel()
            var default: CloudModelRef? = null
            for (plan in offer.models) {
                if (client !== api) return@operate
                val old = known.firstOrNull { it.matches(plan) }
                val selected = if (old != null) old else {
                    if (plan !in allowed) { failed = true; continue }
                    val platform = platforms.single { it.uid == plan.platformUid }
                    try {
                        api.addModel(plan, checkNotNull(platform.token), importId(owner, if (plan.isFullApiUrl) "full-model" else "model", plan.platformUid,
                            plan.baseUrl, plan.protocol, plan.upstreamModel), platform.customHeaders).also(known::add)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        failed = true
                        continue
                    }
                }
                if (preferred?.platformUid == plan.platformUid && preferred.modelId == plan.upstreamModel) default = selected
            }
            for (plan in offer.servers) {
                if (client !== api) return@operate
                try {
                    val server = checkNotNull(repository.loadServer(plan.id))
                    check(server.hostable() && server.plan() == plan)
                    api.hostServer(HostedUpload(importId(owner, "mcp", server.serverId), server.displayName, server.url, server.authToken))
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    failed = true
                }
            }
            if (client !== api) return@operate
            if (default != null && api.answerRoleAvailable) {
                val prior = api.getAnswerRole()
                if (prior.modelConfigId == null && prior.revision == 0) api.changeAnswerRole(prior, default.id)
            }
            load(api)
            if (client !== api) return@operate
            if (!failed) preferences.edit().putBoolean(owner, true).apply()
            data.update { it.copy(offer = if (failed) offer else null, failed = failed) }
            refresh()
        }
    }

    private suspend fun syncLocalConnections(
        api: CloudChatClient,
        targetPlatformUids: Set<String>? = null,
        includeMcp: Boolean = true
    ) = syncLock.withLock {
        if (client !== api) return@withLock
        var failed = false
        var modelsChanged = false
        var mcpChanged = false
        if (api.supportsByok) {
            val known = api.listModels().toMutableList()
            if (client !== api) return@withLock
            val platforms = filterAutoSyncPlatforms(
                platforms = settings.fetchPlatformV2s(),
                optedOutPlatformUids = optedOutPlatformUids(),
                targetPlatformUids = targetPlatformUids
            )
            val plans = modelImportPlans(
                platforms = platforms,
                models = settings.fetchPlatformModels(),
                protocols = api.byokProtocols,
                existing = known,
                supportsHeaders = api.supportsByokHeaders,
                supportsFullOpenAiUrl = api.supportsFullOpenAiUrl
            )
            val preferred = settings.resolveDefaultChatModel()
            var default: CloudModelRef? = null
            for (plan in plans) {
                if (client !== api) return@withLock
                val old = known.firstOrNull { it.matches(plan) }
                val selected = if (old != null) old else {
                    val platform = platforms.singleOrNull { it.uid == plan.platformUid } ?: continue
                    val key = platform.token ?: continue
                    val clientImportId = if (api.supportsModelImport) {
                        importId(
                            owner,
                            if (plan.isFullApiUrl) "full-model" else "model",
                            plan.platformUid,
                            plan.baseUrl,
                            plan.protocol,
                            plan.upstreamModel
                        )
                    } else {
                        null
                    }
                    try {
                        api.addModel(plan, key, clientImportId, platform.customHeaders).also {
                            known.add(it)
                            modelsChanged = true
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: CloudChatHttpException) {
                        if (error.status != 409) failed = true
                        continue
                    } catch (_: Exception) {
                        failed = true
                        continue
                    }
                }
                if (preferred?.platformUid == plan.platformUid && preferred.modelId == plan.upstreamModel) default = selected
            }
            if (client !== api) return@withLock
            if (default != null && api.answerRoleAvailable) {
                runCatching {
                    val prior = api.getAnswerRole()
                    if (prior.modelConfigId == null && prior.revision == 0) {
                        api.changeAnswerRole(prior, default.id)
                        modelsChanged = true
                    }
                }
            }
        }
        if (includeMcp && api.supportsHostedMcp) {
            val pending = pendingMcpSyncServers(
                localServers = repository.loadServers(),
                hostedServers = hosted.values,
                suppressedSources = deletedMcpSources(),
                owner = owner
            )
            for ((source, server) in pending) {
                if (client !== api) return@withLock
                try {
                    api.hostServer(HostedUpload(source, server.displayName, server.url, server.authToken))
                    mcpChanged = true
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: CloudChatHttpException) {
                    if (error.status == 409) {
                        recordDeletedMcpSource(source)
                    } else {
                        failed = true
                    }
                } catch (_: Exception) {
                    failed = true
                }
            }
            if (mcpChanged && client === api) load(api)
        }
        if (client !== api) return@withLock
        if (modelsChanged) onModelsSynced()
        if (targetPlatformUids == null) {
            data.update { it.copy(offer = null, failed = failed) }
        }
    }

    fun syncPlatform(platformUid: String) {
        val api = client?.takeIf { it.supportsByok } ?: return
        if (isPlatformAutoSyncDisabled(platformUid)) return
        scope.launch {
            runCatching {
                syncLocalConnections(api, targetPlatformUids = setOf(platformUid), includeMcp = false)
            }
        }
    }

    fun discover() {
        val api = client ?: return
        operate(api) {
            load(api)
            if (data.value.mayImport) syncLocalConnections(api, includeMcp = true)
        }
    }

    fun update(id: String, action: String) {
        val api = client ?: return
        val server = hosted[id] ?: return
        operate(api) {
            api.updateHosted(server, action)
            if (client !== api) return@operate
            if (action == "delete") {
                server.source?.let(::recordDeletedMcpSource)
            }
            hosted = emptyMap()
            registry.installHostedProviders(emptyList())
            data.update { it.copy(catalog = emptyList()) }
            load(api)
        }
    }

    fun addHosted(epoch: Long, source: String, label: String, url: String, token: String, saved: () -> Unit) {
        val api = client ?: return
        if (generation != epoch) return
        operate(api) {
            val config = McpServerConfig(source, "", label.trim(), url.trim(), authToken = token.trim().ifBlank { null })
            check(config.hostable())
            api.hostServer(HostedUpload(source, config.displayName, config.url, config.authToken))
            if (client !== api) return@operate
            saved()
            load(api)
        }
    }

    suspend fun selectedTools(api: CloudChatClient): List<String> {
        check(client === api && api.supportsHostedMcp)
        val overrides = settings.fetchToolEnablementOverrides()
        val auto = settings.fetchToolCallingMode() == ToolCallingMode.Auto
        val stickers = settings.fetchAutomaticStickerRepliesEnabled()
        val device = if (api.richTurns) {
            deviceTools.declarations(
                overrides,
                api.supportsDeviceClaims,
                auto,
                stickers,
                api.supportsCloudScheduledTaskTools,
                api.supportsCloudMemoryTools
            )
        } else emptyList()
        check(client === api)
        if (!api.supportsDeviceClaims && (auto || stickers)) {
            data.update { it.copy(deviceToolsUnavailable = true) }
        }
        if (!auto) return device
        val remote = data.value.catalog.flatMap { entry ->
            val server = hosted[entry.server.serverId] ?: return@flatMap emptyList()
            entry.tools.mapIndexedNotNull { index, tool ->
                if (server.enabled && tool.isUsable && tool.namespacedName in overrides.enabledToolNames &&
                    tool.namespacedName !in overrides.disabledToolNames
                ) "${server.id}:${server.revision}:$index" else null
            }
        }
        return (device + remote).take(128)
    }

    fun event(api: CloudChatClient, event: CloudChatEvent) {
        if (client !== api || !api.supportsHostedMcp) return
        // A peer may have claimed this question. Do not cancel other already-claimed searches.
        if (event.type == "tool" && (event.payload["status"] as? JsonPrimitive)?.content in setOf("running", "failed")) {
            data.update { state ->
                val visible = state.prompt
                if (client === api && visible?.run == event.runId && event.payload["name"] == JsonPrimitive(visible.approval.name) &&
                    (visible.approval.callId == null || event.payload["id"] == JsonPrimitive(visible.approval.callId))
                ) {
                    state.copy(prompt = null)
                } else state
            }
        }
        val raw = event.payload["approval"] ?: return
        if (event.type != "status" || event.payload["status"] != JsonPrimitive("running")) return
        showApproval(api, event.runId, Json.decodeFromString<HostedApproval>(raw.toString()))
    }

    suspend fun resumeApproval(api: CloudChatClient, run: String) {
        if (client !== api || !api.supportsHostedMcp) return
        showApproval(api, run, api.pendingApproval(run) ?: return)
    }

    @Synchronized
    private fun showApproval(api: CloudChatClient, run: String, approval: HostedApproval) {
        if (client !== api || (run to approval.id) in decisions) return
        val active = data.value.prompt
        if (active?.run == run && active.approval.id == approval.id) return
        val prompt = ApprovalPrompt(run, approval)
        if (approval.kind != null || approval.host == "device") {
            val valid = api.richTurns && deviceTools.validArguments(approval) &&
                (if (api.supportsDeviceClaims) approval.threadId != null else approval.name in legacyDeviceNames)
            if (!valid) {
                submitDecision(api, prompt, false, DeviceConsent())
                return
            }
            val needsSystemUi = approval.name == "read_device_document" ||
                (approval.name in permissionDeviceNames && !deviceTools.hasPermissions(approval.name))
            if (!needsSystemUi) {
                submitDecision(api, prompt, true, DeviceConsent())
                return
            }
            data.update { it.copy(prompt = prompt) }
            return
        }
        val catalogAnnotations = catalogAnnotationsFor(approval)
        if (!approval.requiresManualApproval(catalogAnnotations)) {
            submitDecision(api, prompt, true, DeviceConsent())
            return
        }
        data.update { it.copy(prompt = prompt) }
    }

    private fun catalogAnnotationsFor(approval: HostedApproval): McpToolAnnotations? {
        val matchingDescriptors = data.value.catalog.flatMap { entry ->
            val host = hosted[entry.server.serverId]?.host ?: runCatching { URI(entry.server.url).host }.getOrNull()
            if (host != approval.host) emptyList() else entry.tools.filter { it.toolName == approval.name }
        }
        return matchingDescriptors.firstOrNull { it.annotations.destructiveHint == true }?.annotations
            ?: matchingDescriptors.firstOrNull()?.annotations
    }

    @Synchronized
    fun endApproval(api: CloudChatClient, run: String) {
        if (client !== api) return
        val stale = decisions.filterKeys { it.first == run }
        decisions.keys.removeAll(stale.keys)
        runs.remove(run)
        stale.values.forEach { it.cancel() }
        data.update { if (it.prompt?.run == run) it.copy(prompt = null) else it }
    }

    suspend fun modelChoices(prompt: ApprovalPrompt): List<DeviceModelChoice> {
        if (data.value.prompt !== prompt) return emptyList()
        val thread = prompt.approval.threadId ?: return emptyList()
        return actions.choices(prompt, deviceRoomKey(origin, owner, thread)).takeIf { data.value.prompt === prompt }.orEmpty()
    }

    @Synchronized
    fun decide(prompt: ApprovalPrompt, allow: Boolean, consent: DeviceConsent = DeviceConsent()) {
        val api = client ?: return
        if (data.value.prompt !== prompt) return
        data.update { it.copy(prompt = null) }
        submitDecision(api, prompt, allow, consent)
    }

    private fun submitDecision(api: CloudChatClient, prompt: ApprovalPrompt, allow: Boolean, consent: DeviceConsent) {
        val request = prompt.approval
        val key = prompt.run to request.id
        if (key in decisions) return
        val state = runs.getOrPut(prompt.run) { DeviceRunState() }
        val taskScope = if (request.kind == "device" && request.threadId?.matches(deviceIdPattern) == true) {
            deviceRoomKey(origin, owner, request.threadId)
        } else null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (client !== api) return@launch
                if (!allow || request.kind != "device") {
                    api.decide(prompt, allow)
                    return@launch
                }
                if (!api.supportsDeviceClaims) {
                    val output = deviceTools.approvedResult(request) { api.pendingApproval(prompt.run) }
                    if (client === api) api.decide(prompt, output != null, output)
                    return@launch
                }
                if (request.name == "send_sticker" && !deviceTools.hasStickerCandidate(request, state)) return@launch
                if (request.name == "fetch_url" && !deviceTools.hasFetchedUrlCandidate(request, state)) return@launch
                if (taskScope == null || !request.sameRequest(api.pendingApproval(prompt.run))) return@launch
                if (!deviceTools.allowedNow(request.name)) {
                    if (client === api && request.name !in stickerNames) api.decide(prompt, false)
                    return@launch
                }
                currentCoroutineContext().ensureActive()
                if (client !== api) return@launch
                val claimId = api.claimDevice(prompt)
                currentCoroutineContext().ensureActive()
                if (client !== api) return@launch
                var failure: String? = null
                val output = try {
                    withTimeout(75_000) { actions.perform(prompt, taskScope, state, consent) }
                } catch (_: TimeoutCancellationException) {
                    failure = "timeout"
                    null
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    failure = (error as? DeviceFailure)?.code ?: "unavailable"
                    null
                }
                currentCoroutineContext().ensureActive()
                if (client === api) api.decide(prompt, output != null, output, claimId, failure)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                val obsolete = error is CloudChatHttpException && error.status in setOf(404, 409)
                if (!obsolete && client === api) data.update { it.copy(failed = true) }
            }
        }
        decisions[key] = job
        job.invokeOnCompletion { synchronized(this) { decisions.remove(key, job) } }
        job.start()
    }

    private suspend fun load(api: CloudChatClient) {
        if (!api.supportsHostedMcp) return
        val servers = api.hostedServers()
        val providers = mutableListOf<McpToolProvider>()
        val entries = servers.map { server ->
            val alias = "c" + legacyDigest("$owner:${server.id}").take(15)
            val config = McpServerConfig(server.id, alias, server.label, "https://${server.host}", enabled = server.enabled)
            val tools = if (server.enabled) api.hostedTools(server) else emptyList()
            val names = mutableSetOf<String>()
            val descriptors = tools.map { tool ->
                val name = McpToolNamespace.namespacedName(alias, server.id, tool.name)
                val schema = tool.inputSchema
                val translation = McpSchemaTranslator.translate(schema["properties"] as? JsonObject,
                    (schema["required"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty(), schema)
                val rejected = !names.add(name) || translation !is McpSchemaTranslation.Accepted
                val descriptor = McpToolDescriptor(
                    server.id,
                    tool.name,
                    name,
                    McpSchemaTranslator.boundedDescription(tool.description),
                    schema.toString(),
                    annotations = tool.annotations?.toMcpAnnotations() ?: McpToolAnnotations(),
                    rejectionCode = if (rejected) "unsupported_schema" else null
                )
                if (!rejected) {
                    providers.add(McpToolProvider(config, descriptor, translation.parameters, manager) { args ->
                        check(client === api)
                        val result = api.invokeHosted(server, tool.name, args)
                        check(client === api)
                        CallToolResult(listOf(TextContent(result.text)), result.isError, structuredContent = result.structuredContent)
                    })
                }
                descriptor
            }
            McpServerCatalogEntry(config, descriptors)
        }
        if (client !== api) return
        registry.installHostedProviders(providers).getOrThrow()
        hosted = servers.associateBy { it.id }
        data.update { it.copy(catalog = entries) }
    }
}
