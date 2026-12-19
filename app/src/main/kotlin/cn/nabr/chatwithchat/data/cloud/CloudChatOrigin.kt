package cn.nabr.chatwithchat.data.cloud

import java.net.URI
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Immutable origin, never a server-supplied request destination. */
internal class CloudChatOrigin private constructor(private val url: HttpUrl) {
    val canonical: String = url.toString().removeSuffix("/")
    val authority: String = canonical.removePrefix("https://")
    val host: String = url.host
    internal val cookieUrl: HttpUrl get() = url

    internal fun matches(candidate: HttpUrl): Boolean =
        candidate.scheme == "https" && candidate.host == host && candidate.port == url.port &&
            candidate.username.isEmpty() && candidate.password.isEmpty()

    override fun equals(other: Any?): Boolean = other is CloudChatOrigin && canonical == other.canonical
    override fun hashCode(): Int = canonical.hashCode()
    override fun toString(): String = canonical

    companion object {
        fun parse(input: String): CloudChatOrigin {
            val value = input.trim()
            require(value.length in 9..512 && value.all { it in '!'..'~' } &&
                value.none { it == '\\' || it == '%' }) { "Enter an HTTPS server origin" }
            val parsed = try { URI(value).parseServerAuthority() } catch (_: Exception) {
                throw IllegalArgumentException("Enter an HTTPS server origin")
            }
            require(parsed.scheme.equals("https", ignoreCase = true) && parsed.host != null &&
                !parsed.host.endsWith('.') && parsed.rawUserInfo == null &&
                parsed.rawPath.isEmpty() && parsed.rawQuery == null && parsed.rawFragment == null &&
                !parsed.rawAuthority.endsWith(':') && (parsed.port == -1 || parsed.port in 1..65535)) {
                "Enter an HTTPS server origin without a path, query or credentials"
            }
            val url = value.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid HTTPS server origin")
            require(url.port == if (parsed.port == -1) 443 else parsed.port) { "Invalid HTTPS port" }
            return CloudChatOrigin(url)
        }
    }
}
