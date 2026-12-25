package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.mcp.McpServerConfig
import cn.nabr.chatwithchat.data.mcp.McpToolAnnotations
import cn.nabr.chatwithchat.data.mcp.McpTransport
import java.net.URI
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
internal data class HostedServer(val id: String, val label: String, val host: String, val enabled: Boolean, val revision: Int, val source: String? = null)

@Serializable internal data class HostedServers(val servers: List<HostedServer>)
@Serializable internal data class HostedReceipt(val server: HostedServer)
@Serializable
internal data class HostedToolAnnotations(
    val title: String? = null,
    val readOnlyHint: Boolean? = null,
    val destructiveHint: Boolean? = null,
    val idempotentHint: Boolean? = null,
    val openWorldHint: Boolean? = null
) {
    fun toMcpAnnotations(): McpToolAnnotations = McpToolAnnotations(
        title = title,
        readOnlyHint = readOnlyHint,
        destructiveHint = destructiveHint,
        idempotentHint = idempotentHint,
        openWorldHint = openWorldHint
    )
}

@Serializable internal data class HostedTool(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val annotations: HostedToolAnnotations? = null
)
@Serializable internal data class HostedTools(val tools: List<HostedTool>)
@Serializable internal data class HostedAction(val revision: Int, val name: String? = null, val arguments: JsonObject? = null)
@Serializable internal data class HostedSuccess(val ok: Boolean)
@Serializable internal data class HostedResult(val text: String, val isError: Boolean, val structuredContent: JsonObject? = null)
@Serializable internal class HostedUpload(val source: String, val label: String, val url: String, val token: String? = null)

@Serializable
internal class HostedApproval(
    val id: String,
    val host: String,
    val name: String,
    val arguments: JsonObject,
    val kind: String? = null,
    val threadId: String? = null,
    val callId: String? = null,
    val annotations: HostedToolAnnotations? = null,
    val highRisk: Boolean? = null
)

private val highRiskMcpTokens = setOf(
    "delete", "remove", "destroy", "drop", "purge", "wipe", "erase", "truncate", "reset",
    "kill", "terminate", "revoke", "exec", "execute", "shell", "bash", "cmd", "command",
    "pay", "payment", "charge", "transfer", "refund"
)

private val camelBoundaryPattern = Regex("([a-z0-9])([A-Z])")
private val nonAlphanumericPattern = Regex("[^a-z0-9]+")

internal fun isHighRiskMcpTool(name: String, annotations: McpToolAnnotations?): Boolean {
    if (annotations?.destructiveHint == true) return true
    if (annotations?.readOnlyHint == true || annotations?.destructiveHint == false) return false
    val tokens = name
        .replace(camelBoundaryPattern, "$1_$2")
        .lowercase()
        .split(nonAlphanumericPattern)
        .filter { it.isNotEmpty() }
    return tokens.any { it in highRiskMcpTokens }
}

internal fun HostedApproval.requiresManualApproval(catalogAnnotations: McpToolAnnotations? = null): Boolean {
    if (kind == "device" || host == "device") return false
    highRisk?.let { return it }
    return isHighRiskMcpTool(name, annotations?.toMcpAnnotations() ?: catalogAnnotations)
}

@Serializable internal class PendingApproval(val approval: HostedApproval?)
@Serializable internal class DeviceClaim(val id: String, val claim: Boolean, val parallel: Boolean? = null)
@Serializable internal class DeviceClaimReply(val ok: Boolean, val claimId: String)
@Serializable internal data class DeviceSticker(val packId: String, val stickerId: String)

@Serializable
internal class HostedDecision(
    val id: String,
    val allow: Boolean,
    val result: String? = null,
    val sources: List<DeviceSearchSource>? = null,
    val claimId: String? = null,
    val error: String? = null,
    val sticker: DeviceSticker? = null
)

internal class ApprovalPrompt(val run: String, val approval: HostedApproval)

internal fun HostedApproval.decision(
    allow: Boolean,
    output: DeviceToolResult?,
    claimId: String? = null,
    error: String? = null
): HostedDecision {
    if (claimId != null) require(kind == "device" && claimId.matches(deviceIdPattern))
    if (error != null) require(!allow && claimId != null && error in deviceFailures)
    if (!allow) return HostedDecision(id, false, claimId = claimId, error = error)
    if (kind == null && host != "device") {
        require(output == null)
        return HostedDecision(id, true)
    }
    require(validDeviceRequest() && output != null)
    require(claimId != null || (threadId == null && name in legacyDeviceNames))
    require(output.text.isNotBlank() && '\u0000' !in output.text && output.text.encodeToByteArray().size <= 32_768)
    require((searchQuery() != null) == (output.sources != null) && output.sources.orEmpty().size <= 10)
    require((name == "send_sticker") == (output.sticker != null))
    output.sticker?.let { require(it.isBuiltin() && arguments["sticker_id"] == JsonPrimitive(it.stickerId)) }
    return HostedDecision(id, true, output.text, output.sources, claimId, sticker = output.sticker)
}

internal fun McpServerConfig.hostable(): Boolean {
    if (allowPrivateNetwork || transport != McpTransport.STREAMABLE_HTTP || extraHeaders.isNotEmpty()) return false
    if (!url.matches(Regex("https://(?:[a-z0-9-]+\\.)+[a-z]{2,63}(?:/[A-Za-z0-9._~/-]*)?")) || url.length > 2048) return false
    val host = runCatching { URI(url).host }.getOrNull() ?: return false
    if (URI(url).normalize().toString() != url) return false
    if (canonicalCloudModelBase("https://$host") == null || displayName.any(Char::isISOControl) || displayName.isBlank() || displayName.length > 80) return false
    return authToken == null || (authToken.length in 1..1024 && authToken.all { it in '!'..'~' } &&
        !url.contains(authToken) && !displayName.contains(authToken))
}

internal fun modelImportPlans(
    platforms: List<PlatformV2>,
    models: List<PlatformModelV2>,
    protocols: Set<String>,
    existing: List<CloudModelRef>,
    supportsHeaders: Boolean = false,
    supportsFullOpenAiUrl: Boolean = false
): List<CloudModelUploadPlan> = platforms.filter { it.enabled }.flatMap { platform ->
    val configured = models.filter { it.platformUid == platform.uid }
    val ids = if (configured.isEmpty()) listOf(platform.model) else
        configured.filter { it.enabled }.sortedByDescending { it.isDefault }.map { it.modelId }
    ids.distinct().mapNotNull { id ->
        val plan = prepareCloudModel(platform, id, protocols, supportsHeaders, supportsFullOpenAiUrl) ?: return@mapNotNull null
        val key = platform.token ?: return@mapNotNull null
        if (plan.label.contains(key) || plan.baseUrl.contains(key) || plan.upstreamModel.contains(key) ||
            !plan.upstreamModel.matches(Regex("[A-Za-z0-9_:.\\/-]{1,128}"))) return@mapNotNull null
        plan.takeUnless { existing.any { model -> model.matches(plan) } }
    }
}.distinctBy { listOf(it.baseUrl, it.upstreamModel, it.protocol, it.label, it.isFullApiUrl.toString()) }
    .take((64 - existing.size).coerceAtLeast(0))

internal fun CloudModelRef.matches(plan: CloudModelUploadPlan): Boolean =
    label == plan.label && protocol == plan.protocol && isFullApiUrl == plan.isFullApiUrl && baseUrl == plan.baseUrl && upstreamModel == plan.upstreamModel

internal fun filterAutoSyncPlatforms(
    platforms: List<PlatformV2>,
    optedOutPlatformUids: Set<String>,
    targetPlatformUids: Set<String>? = null
): List<PlatformV2> = platforms.filter { platform ->
    platform.enabled &&
        platform.uid !in optedOutPlatformUids &&
        (targetPlatformUids == null || platform.uid in targetPlatformUids)
}

internal fun pendingMcpSyncServers(
    localServers: List<McpServerConfig>,
    hostedServers: Collection<HostedServer>,
    suppressedSources: Set<String>,
    owner: String
): List<Pair<String, McpServerConfig>> {
    val existingSources = hostedServers.mapNotNull { it.source }.toSet()
    return localServers.filter { it.hostable() }.mapNotNull { server ->
        val source = importId(owner, "mcp", server.serverId)
        if (source in existingSources || source in suppressedSources) null else source to server
    }
}

internal fun matchingCloudModelsForPlatform(
    platform: PlatformV2,
    cloudModels: List<CloudModelRef>,
    protocols: Set<String>,
    supportsHeaders: Boolean = false,
    supportsFullOpenAiUrl: Boolean = false
): List<CloudModelRef> = cloudModels.filter { ref ->
    val plan = prepareCloudModel(
        platform = platform,
        model = ref.upstreamModel,
        advertised = protocols,
        supportsHeaders = supportsHeaders,
        supportsFullOpenAiUrl = supportsFullOpenAiUrl
    ) ?: return@filter false
    ref.matches(plan)
}

// The ID depends on the stable source and destination, never on the secret or its digest.
internal fun importId(owner: String, vararg fields: String): String =
    UUID.nameUUIDFromBytes((listOf("cwc-import-v1", owner) + fields).joinToString("\u0000").encodeToByteArray()).toString()
