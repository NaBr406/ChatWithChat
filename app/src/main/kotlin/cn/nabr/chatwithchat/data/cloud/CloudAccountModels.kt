package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ApiProtocol
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.network.apiPath
import cn.nabr.chatwithchat.data.network.chatUrl
import cn.nabr.chatwithchat.data.network.providerEndpoint
import java.net.URI
import java.time.Instant
import java.util.Locale
import kotlinx.serialization.Serializable

private val modelConfigIdFormat = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
private val deviceIdFormat = Regex("[A-Za-z0-9_-]{16,128}")
private val dnsName = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+")
private val dnsTld = Regex("[a-z]{2,24}")
private val absoluteApiPath = Regex("(?:/[a-zA-Z0-9_-]+)*")

internal fun canonicalCloudModelBase(value: String): String? {
    if (value.length !in 10..512 || value.any { it !in '!'..'~' || it == '%' || it == '\\' }) return null
    val u = runCatching { URI(value).parseServerAuthority() }.getOrNull() ?: return null
    val host = u.host?.lowercase(Locale.ROOT) ?: return null
    if (u.scheme != "https" || !host.matches(dnsName) || !host.substringAfterLast('.').matches(dnsTld) ||
        host.substringAfterLast('.') in setOf("local", "localhost", "internal", "invalid", "test", "example", "onion") ||
        u.port !in setOf(-1, 443) || u.rawUserInfo != null || u.rawQuery != null || u.rawFragment != null
    ) return null
    val path = u.rawPath.trimEnd('/')
    if (!path.matches(absoluteApiPath) || path.endsWith("/chat/completions")) return null
    return "https://" + host + path
}

private fun String.validLabel(max: Int) =
    length in 1..max && isNotBlank() && none(Char::isISOControl) && Charsets.UTF_8.newEncoder().canEncode(this)

internal fun validCloudProviderKey(key: String): Boolean = key.length in 8..4096 && key.all { it in '!'..'~' }

@Serializable
internal data class CloudDeviceInfo(val id: String, val current: Boolean, val createdAt: String, val expiresAt: String) {
    fun valid(): Boolean = id.matches(deviceIdFormat) && runCatching {
        createdAt.length <= 32 && expiresAt.length <= 32 && createdAt.endsWith('Z') && expiresAt.endsWith('Z') &&
            Instant.parse(expiresAt).isAfter(Instant.parse(createdAt))
    }.getOrDefault(false)
}

@Serializable internal data class CloudDevices(val devices: List<CloudDeviceInfo>)
@Serializable internal data class CloudDeviceRevoked(val revoked: Boolean)

@Serializable
internal data class CloudModelRef(val id: String, val label: String, val upstreamModel: String,
    val revision: Int, val baseUrl: String) {
    fun valid(): Boolean = id.matches(modelConfigIdFormat) && revision >= 1 &&
        label.validLabel(120) && upstreamModel.validLabel(160) && canonicalCloudModelBase(baseUrl) == baseUrl
}

@Serializable internal data class CloudModels(val models: List<CloudModelRef>)
@Serializable internal data class CloudModelReply(val model: CloudModelRef)
@Serializable internal class CloudModelUpload(val label: String, val baseUrl: String,
    val upstreamModel: String, val key: String)
@Serializable internal class CloudModelRotate(val expectedRevision: Int, val key: String)
@Serializable internal data class CloudModelDelete(val expectedRevision: Int)
@Serializable internal data class CloudModelDeleted(val deleted: Boolean)

internal data class CloudModelUploadPlan(
    val platformUid: String,
    val label: String,
    val baseUrl: String,
    val upstreamModel: String
) {
    fun valid(): Boolean = platformUid.isNotBlank() && label.validLabel(120) &&
        upstreamModel.validLabel(160) && canonicalCloudModelBase(baseUrl) == baseUrl
}

/**
 * Only expose settings the server can reproduce. Derive the cloud base from
 * the actual Android OpenAI-compatible request URL; don't invent a path.
 * Vendor-specialized/native adapters and custom headers stay on-device.
 */
internal fun prepareCloudModel(platform: PlatformV2, model: String): CloudModelUploadPlan? {
    if (platform.resolvedApiProtocol != ApiProtocol.OPENAI_CHAT_COMPLETIONS ||
        platform.requestClientType !in setOf(ClientType.CUSTOM, ClientType.OPENROUTER) ||
        platform.customHeaders.isNotBlank() || platform.isFullApiUrl ||
        platform.token?.let(::validCloudProviderKey) != true) return null
    val configured = canonicalCloudModelBase(platform.apiUrl.trim()) ?: return null
    val route = platform.providerEndpoint().let { it.chatUrl(it.apiPath("chat/completions")) }
    val directBase = canonicalCloudModelBase(route.removeSuffix("/chat/completions"))
    if (directBase == null || route == directBase || URI(configured).host != URI(directBase).host) return null
    return CloudModelUploadPlan(platform.uid, platform.name.trim(), directBase, model.trim()).takeIf { it.valid() }
}
