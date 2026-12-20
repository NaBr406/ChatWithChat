package cn.nabr.chatwithchat.data.cloud

import android.content.Context
import cn.nabr.chatwithchat.data.mcp.McpConnectionManager
import cn.nabr.chatwithchat.data.mcp.McpSchemaTranslation
import cn.nabr.chatwithchat.data.mcp.McpSchemaTranslator
import cn.nabr.chatwithchat.data.mcp.McpServerCatalogEntry
import cn.nabr.chatwithchat.data.mcp.McpServerConfig
import cn.nabr.chatwithchat.data.mcp.McpServerRepository
import cn.nabr.chatwithchat.data.mcp.McpToolDescriptor
import cn.nabr.chatwithchat.data.mcp.McpToolNamespace
import cn.nabr.chatwithchat.data.mcp.McpToolProvider
import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.tool.ToolRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    private val registry: ToolRegistry
) {
    private val preferences = context.getSharedPreferences("connection-import-v1", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val data = MutableStateFlow(ConnectionState())
    val state = data.asStateFlow()
    @Volatile private var client: CloudChatClient? = null
    private var work: Job? = null
    private var hosted = emptyMap<String, HostedServer>()
    private var owner = ""
    private var origin = ""
    private var generation = 0L

    fun clear() {
        client = null
        work?.cancel()
        work = null
        hosted = emptyMap()
        generation++
        data.value = ConnectionState()
        registry.installHostedProviders(emptyList())
    }

    fun attach(api: CloudChatClient, address: String, accountOwner: String, migration: AutomaticLegacyMigration) {
        clear()
        client = api
        origin = address
        owner = accountOwner
        data.value = ConnectionState(available = api.supportsHostedMcp, generation = generation)
        operate(api) {
            load(api)
            val mayImport = withContext(Dispatchers.IO) { migration.claim(accountOwner) }
            if (client !== api) return@operate
            data.update { it.copy(mayImport = mayImport) }
            if (mayImport && !preferences.contains(owner)) offer(api)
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
            api.byokProtocols, known) else emptyList()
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
            val allowed = modelImportPlans(platforms, settings.fetchPlatformModels(), api.byokProtocols, known)
            val preferred = settings.resolveDefaultChatModel()
            var default: CloudModelRef? = null
            for (plan in offer.models) {
                if (client !== api) return@operate
                val old = known.firstOrNull { it.matches(plan) }
                val selected = if (old != null) old else {
                    if (plan !in allowed) { failed = true; continue }
                    val platform = platforms.single { it.uid == plan.platformUid }
                    try {
                        api.addModel(plan, checkNotNull(platform.token), importId(owner, "model", plan.platformUid,
                            plan.baseUrl, plan.protocol, plan.upstreamModel)).also(known::add)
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

    fun discover() {
        val api = client ?: return
        operate(api) {
            load(api)
            if (data.value.mayImport) offer(api)
        }
    }

    fun update(id: String, action: String) {
        val api = client ?: return
        val server = hosted[id] ?: return
        operate(api) {
            api.updateHosted(server, action)
            if (client !== api) return@operate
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

    suspend fun selectedTools(api: CloudChatClient): List<String>? {
        if (client !== api || hosted.isEmpty()) return null
        val overrides = try {
            settings.fetchToolEnablementOverrides()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            return null
        }
        if (client !== api) return null
        return data.value.catalog.flatMap { entry ->
            val server = hosted[entry.server.serverId] ?: return@flatMap emptyList()
            entry.tools.mapIndexedNotNull { index, tool ->
                if (server.enabled && tool.isUsable && tool.namespacedName in overrides.enabledToolNames &&
                    tool.namespacedName !in overrides.disabledToolNames) "${server.id}:${server.revision}:$index" else null
            }
        }.take(128).ifEmpty { null }
    }

    fun event(api: CloudChatClient, event: CloudChatEvent) {
        val raw = event.payload["approval"] ?: return
        val approval = Json.decodeFromString<HostedApproval>(raw.toString())
        data.update { if (client === api) it.copy(prompt = ApprovalPrompt(event.runId, approval)) else it }
    }

    suspend fun resumeApproval(api: CloudChatClient, run: String) {
        if (client !== api || !api.supportsHostedMcp) return
        val approval = api.pendingApproval(run) ?: return
        if (client === api) data.update { it.copy(prompt = ApprovalPrompt(run, approval)) }
    }

    fun endApproval(api: CloudChatClient, run: String) {
        data.update { if (client === api && it.prompt?.run == run) it.copy(prompt = null) else it }
    }

    fun decide(prompt: ApprovalPrompt, allow: Boolean) {
        val api = client ?: return
        if (data.value.prompt !== prompt) return
        endApproval(api, prompt.run)
        scope.launch {
            try {
                api.decide(prompt, allow)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (client === api) data.update { it.copy(failed = true) }
            }
        }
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
                val descriptor = McpToolDescriptor(server.id, tool.name, name, McpSchemaTranslator.boundedDescription(tool.description),
                    schema.toString(), rejectionCode = if (rejected) "unsupported_schema" else null)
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
