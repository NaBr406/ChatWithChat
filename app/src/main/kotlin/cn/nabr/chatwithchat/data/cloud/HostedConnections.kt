package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.PlatformModelV2
import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.mcp.McpServerConfig
import cn.nabr.chatwithchat.data.mcp.McpTransport
import java.net.URI
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
internal data class HostedServer(val id: String, val label: String, val host: String, val enabled: Boolean, val revision: Int, val source: String? = null)

@Serializable internal data class HostedServers(val servers: List<HostedServer>)
@Serializable internal data class HostedReceipt(val server: HostedServer)
@Serializable internal data class HostedTool(val name: String, val description: String, val inputSchema: JsonObject)
@Serializable internal data class HostedTools(val tools: List<HostedTool>)
@Serializable internal data class HostedAction(val revision: Int, val name: String? = null, val arguments: JsonObject? = null)
@Serializable internal data class HostedSuccess(val ok: Boolean)
@Serializable internal data class HostedResult(val text: String, val isError: Boolean, val structuredContent: JsonObject? = null)
@Serializable internal class HostedUpload(val source: String, val label: String, val url: String, val token: String? = null)

@Serializable internal class HostedApproval(val id: String, val host: String, val name: String, val arguments: JsonObject)
@Serializable internal class PendingApproval(val approval: HostedApproval?)
@Serializable internal class HostedDecision(val id: String, val allow: Boolean)
internal class ApprovalPrompt(val run: String, val approval: HostedApproval)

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
    existing: List<CloudModelRef>
): List<CloudModelUploadPlan> = platforms.filter { it.enabled }.flatMap { platform ->
    val configured = models.filter { it.platformUid == platform.uid }
    val ids = if (configured.isEmpty()) listOf(platform.model) else
        configured.filter { it.enabled }.sortedByDescending { it.isDefault }.map { it.modelId }
    ids.distinct().mapNotNull { id ->
        val plan = prepareCloudModel(platform, id, protocols) ?: return@mapNotNull null
        val key = platform.token ?: return@mapNotNull null
        if (plan.label.contains(key) || plan.baseUrl.contains(key) || plan.upstreamModel.contains(key) ||
            !plan.upstreamModel.matches(Regex("[A-Za-z0-9_:.\\/-]{1,128}"))) return@mapNotNull null
        plan.takeUnless { existing.any { model -> model.matches(plan) } }
    }
}.distinctBy { listOf(it.baseUrl, it.upstreamModel, it.protocol, it.label) }
    .take((64 - existing.size).coerceAtLeast(0))

internal fun CloudModelRef.matches(plan: CloudModelUploadPlan): Boolean =
    label == plan.label && protocol == plan.protocol && baseUrl == plan.baseUrl && upstreamModel == plan.upstreamModel

// The ID depends on the stable source and destination, never on the secret or its digest.
internal fun importId(owner: String, vararg fields: String): String =
    UUID.nameUUIDFromBytes((listOf("cwc-import-v1", owner) + fields).joinToString("\u0000").encodeToByteArray()).toString()
