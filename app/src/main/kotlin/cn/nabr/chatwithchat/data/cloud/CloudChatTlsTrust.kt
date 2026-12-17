package cn.nabr.chatwithchat.data.cloud

import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Locale
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal class CloudChatTlsException : IOException("Cloud chat TLS certificate verification failed")

/** The certificate and trust manager live only for this explicitly configured client. */
internal class CloudChatTlsTrust private constructor(private val leaf: X509Certificate) {
    private val digest = sha256(leaf.encoded)
    internal val isLegacyLoopbackLeaf: Boolean = leaf.subjectAlternativeNames?.singleOrNull()?.let {
        it.getOrNull(0) == 7 && it.getOrNull(1) == "127.0.0.1"
    } == true
    val fingerprint: String = digest.joinToString(":") { "%02X".format(Locale.ROOT, it.toInt() and 0xff) }

    fun matchesFingerprint(text: String): Boolean {
        if (text.length > 160) return false
        val value = text.trim().replaceFirst(fingerprintPrefix,"")
        if (!hexFingerprint.matches(value) && !colonFingerprint.matches(value)) return false
        return value.replace(":","").equals(fingerprint.replace(":",""),ignoreCase = true)
    }

    internal fun socketTrust(): Pair<SSLSocketFactory,X509TrustManager> {
        try {
            leaf.checkValidity()
            val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null,null)
                setCertificateEntry("cwc-private-preview",leaf)
            }
            val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
            val delegate = factory.trustManagers.filterIsInstance<X509TrustManager>().single()
            val manager = object : X509TrustManager {
                override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                    throw CertificateException("Cloud chat does not authenticate client certificates")
                }
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                    if (chain.size != 1 || !MessageDigest.isEqual(digest,sha256(chain[0].encoded))) {
                        throw CertificateException("Unexpected cloud preview certificate")
                    }
                    chain[0].checkValidity()
                    delegate.checkServerTrusted(chain,authType)
                }
            }
            val ssl = SSLContext.getInstance("TLS").apply { init(null,arrayOf(manager),null) }
            return ssl.socketFactory to manager
        } catch (_: Exception) {
            throw CloudChatTlsException()
        }
    }

    companion object {
        private val pemRegex = Regex("-----BEGIN CERTIFICATE-----\\r?\\n([A-Za-z0-9+/=\\r\\n]+)\\r?\\n-----END CERTIFICATE-----")
        private val hexFingerprint = Regex("[A-Fa-f0-9]{64}")
        private val colonFingerprint = Regex("[A-Fa-f0-9]{2}(?::[A-Fa-f0-9]{2}){31}")
        private val fingerprintPrefix = Regex("^sha256 Fingerprint=[ \\t]*",RegexOption.IGNORE_CASE)
        private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

        fun parse(pem: ByteArray): CloudChatTlsTrust {
            try {
                require(pem.size in 1..8192 && pem.all { it.toInt() in 1..127 })
                val encoded = pemRegex.matchEntire(pem.toString(Charsets.US_ASCII).trim())!!.groupValues[1]
                    .replace("\r","").replace("\n","")
                val der = Base64.getDecoder().decode(encoded)
                require(Base64.getEncoder().encodeToString(der) == encoded)
                val leaf = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
                require(leaf.encoded.contentEquals(der))
                leaf.checkValidity()
                require(leaf.subjectX500Principal == leaf.issuerX500Principal && leaf.basicConstraints == -1)
                leaf.verify(leaf.publicKey)
                require(leaf.extendedKeyUsage?.contains("1.3.6.1.5.5.7.3.1") == true)
                // OkHttp still checks the selected server's hostname/IP against the SAN.
                require(leaf.subjectAlternativeNames?.any {
                    it.getOrNull(0) in setOf(2, 7) && !(it.getOrNull(1) as? String).isNullOrBlank()
                } == true)
                return CloudChatTlsTrust(leaf)
            } catch (_: Exception) {
                throw CloudChatTlsException()
            }
        }
    }
}
