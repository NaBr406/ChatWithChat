package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ApiProtocol
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.network.apiPath
import cn.nabr.chatwithchat.data.network.chatUrl
import cn.nabr.chatwithchat.data.network.providerEndpoint
import java.net.URI
import java.security.MessageDigest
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

private val fullPath = Regex("/[A-Za-z0-9_-][A-Za-z0-9._~-]*(?:/[A-Za-z0-9_-][A-Za-z0-9._~-]*)*")

private fun validModelAddress(value: String, protocol: String, full: Boolean): Boolean {
    if (!full) return canonicalCloudModelBase(value) == value
    if (protocol != "openai" || value.length > 2000) return false
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    val origin = canonicalCloudModelBase("https://${uri.host}") ?: return false
    val path = uri.rawPath ?: return false
    return value == origin + path && fullPath.matches(path) &&
        !path.endsWith("/responses") && !path.endsWith("/messages") && !path.endsWith("/chat/completions")
}

private fun String.validLabel(max: Int) =
    length in 1..max && isNotBlank() && none(Char::isISOControl) && Charsets.UTF_8.newEncoder().canEncode(this)

internal val cloudByokProtocols = setOf("openai", "anthropic", "gemini", "responses")

internal fun validCloudProviderKey(key: String): Boolean = key.length in 16..512 && key.all { it in '!'..'~' }

@Serializable
internal data class CloudDeviceInfo(val id: String, val current: Boolean, val createdAt: String, val expiresAt: String, val name: String? = null) {
    fun valid(): Boolean = id.matches(deviceIdFormat) && (name == null || name.validLabel(60)) && runCatching {
        createdAt.length <= 32 && expiresAt.length <= 32 && createdAt.endsWith('Z') && expiresAt.endsWith('Z') &&
            Instant.parse(expiresAt).isAfter(Instant.parse(createdAt))
    }.getOrDefault(false)
}

@Serializable internal data class CloudDevices(val devices: List<CloudDeviceInfo>)
@Serializable internal data class CloudDeviceRevoked(val revoked: Boolean)

@Serializable
internal data class CloudModelRef(val id: String, val label: String, val upstreamModel: String,
    val revision: Int, val baseUrl: String, val protocol: String = "openai", val isFullApiUrl: Boolean = false) {
    fun valid(): Boolean = id.matches(modelConfigIdFormat) && revision >= 1 && protocol in cloudByokProtocols &&
        label.validLabel(80) && upstreamModel.validLabel(128) && (onDevice || validModelAddress(baseUrl, protocol, isFullApiUrl))
}

@Serializable internal data class CloudModels(val models: List<CloudModelRef>, val customHeadersSupported: Boolean = false,
    val fullOpenAiUrlSupported: Boolean = false)
@Serializable internal data class CloudModelReply(val model: CloudModelRef)
@Serializable internal class CloudModelUpload(val label: String, val baseUrl: String,
    val upstreamModel: String, val key: String, val protocol: String = "openai", val clientImportId: String? = null,
    val customHeaders: Map<String, String>? = null, val isFullApiUrl: Boolean = false)
@Serializable internal class CloudModelRotate(val expectedRevision: Int, val key: String)
@Serializable internal data class CloudModelDelete(val expectedRevision: Int)
@Serializable internal data class CloudModelDeleted(val deleted: Boolean)

internal data class CloudModelUploadPlan(
    val platformUid: String,
    val label: String,
    val baseUrl: String,
    val upstreamModel: String,
    val protocol: String = "openai",
    val headerConsent: CloudHeaderConsent? = null,
    val isFullApiUrl: Boolean = false
) {
    fun valid(): Boolean = platformUid.isNotBlank() && label.validLabel(80) &&
        upstreamModel.validLabel(128) && protocol in cloudByokProtocols && validModelAddress(baseUrl, protocol, isFullApiUrl)
}

// This comparison is local to the confirmation flow. Neither the values nor a digest go into
// model links, import IDs, saved state or the consent UI.
internal class CloudHeaderConsent(headers: Map<String, String>) {
    private val digest = MessageDigest.getInstance("SHA-256").digest(
        headers.toSortedMap().entries.joinToString("\n") { (name, value) -> "$name:$value" }.encodeToByteArray()
    )

    override fun equals(other: Any?) = other is CloudHeaderConsent && MessageDigest.isEqual(digest, other.digest)
    override fun hashCode() = digest.contentHashCode()
    override fun toString() = "CloudHeaderConsent(redacted)"
}

private val headerName = Regex("[A-Za-z][A-Za-z0-9-]{0,62}")
private val sensitiveHeader = Regex("(?:^|-)(?:auth(?:orization)?|api-?key|key|token|secret|cookie|password|credential|signature|session-token|bearer)(?:-|$)")
private val reservedHeader = Regex("^x-(?:api-key$|goog-|forwarded|real-ip|client-ip|original-|rewrite-|http-|method-|proxy-|host|auth|cwc-|amz-|envoy-|accel-|remote-|cluster-|scheme|url|target-|destination-)")
private val extraHeaders = setOf("http-referer", "user-agent", "openai-organization", "openai-project", "openai-beta", "anthropic-beta")

internal fun cloudModelHeaders(raw: String, key: String): Map<String, String>? {
    val headers = mutableMapOf<String, String>()
    if (raw.length > 4096) return null
    for (line in raw.lineSequence()) {
        if (line.isBlank()) continue
        val separator = line.indexOf(':')
        if (separator <= 0) return null
        val name = line.substring(0, separator).trim().lowercase(Locale.ROOT)
        val value = line.substring(separator + 1).trim()
        if (!headerName.matches(name) || name in headers || headers.size >= 12 || line.contains(key) ||
            (name !in extraHeaders && (!name.startsWith("x-") || reservedHeader.containsMatchIn(name) || sensitiveHeader.containsMatchIn(name))) ||
            value.length !in 1..1024 || value.any { it !in ' '..'~' }
        ) return null
        headers[name] = value
    }
    val size = headers.entries.sumOf { (name, value) -> name.length + value.length + value.count { it == '"' || it == '\\' } + 6 }
    return headers.takeIf { size + 1 <= 2800 }
}

// Normalize standard suffixes. Custom OpenAI routes require explicit server support.
internal fun prepareCloudModel(
    platform: PlatformV2, model: String, advertised: Set<String> = setOf("openai"),
    supportsHeaders: Boolean = false,
    supportsFullOpenAiUrl: Boolean = false
): CloudModelUploadPlan? {
    val key = platform.token?.takeIf(::validCloudProviderKey) ?: return null
    val headers = cloudModelHeaders(platform.customHeaders, key) ?: return null
    if (headers.isNotEmpty() && !supportsHeaders) return null
    val id = model.trim()
    val endpoint = platform.providerEndpoint()
    val protocol: String
    val suffix: String
    val route: String
    when (platform.resolvedApiProtocol) {
        ApiProtocol.OPENAI_CHAT_COMPLETIONS -> {
            if (platform.requestClientType == ClientType.OLLAMA) return null
            protocol = "openai"
            suffix = "/chat/completions"
            route = endpoint.chatUrl(endpoint.apiPath("chat/completions"))
        }
        ApiProtocol.ANTHROPIC_MESSAGES -> {
            protocol = "anthropic"
            suffix = "/messages"
            route = endpoint.chatUrl("v1/messages")
        }
        ApiProtocol.GOOGLE_GENERATIVE_AI -> {
            if (!id.matches(Regex("[a-zA-Z0-9_-]{1,128}"))) return null
            protocol = "gemini"
            suffix = "/models/" + id + ":streamGenerateContent"
            route = endpoint.chatUrl("v1beta" + suffix)
        }
        ApiProtocol.OPENAI_RESPONSES -> {
            protocol = "responses"
            suffix = "/responses"
            route = endpoint.chatUrl("v1/responses")
        }
    }
    if (protocol !in advertised) return null
    val full = !route.endsWith(suffix)
    val base = if (full) route else canonicalCloudModelBase(route.removeSuffix(suffix)) ?: return null
    if (full) {
        if (!platform.isFullApiUrl || !supportsFullOpenAiUrl || !validModelAddress(route, protocol, true)) return null
    } else if (platform.isFullApiUrl) {
        if (route != base + suffix) return null
    } else {
        val configured = canonicalCloudModelBase(platform.apiUrl.trim()) ?: return null
        if (URI(configured).host != URI(base).host) return null
    }
    val visible = listOf(platform.name, route, id)
    if (visible.any { it.contains(key) } || headers.values.any { v -> v.length >= 8 && visible.any { v in it } }) return null
    val consent = headers.takeIf { it.isNotEmpty() }?.let(::CloudHeaderConsent)
    return CloudModelUploadPlan(platform.uid, platform.name.trim(), base, id, protocol, consent, full).takeIf { it.valid() }
}
