package cn.nabr.chatwithchat.debug.cloud

import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource

internal enum class CloudLabTarget(internal val hostName: String) {
    AdbReverse("127.0.0.1"),
    Emulator("10.0.2.2")
}

@Serializable
internal data class CloudLabThread(
    val id: String,
    val title: String,
    val revision: Int,
    val archived: Boolean = false,
    val memoryEnabled: Boolean? = null
)

@Serializable
internal data class CloudLabRun(
    val id: String,
    val clientTurnId: String,
    val status: String,
    val input: String,
    val text: String,
    val lastSeq: Int,
    val memoryState: String? = null
)

@Serializable
internal data class CloudLabDraft(val clientTurnId: String, val expectedRevision: Int, val input: String)

@Serializable
internal data class CloudLabSnapshot(val thread: CloudLabThread, val runs: List<CloudLabRun>)

@Serializable
internal data class CloudLabStart(val run: CloudLabRun, val revision: Int)

@Serializable
internal data class CloudLabEvent(val runId: String, val seq: Int, val type: String, val payload: JsonObject)

// The decision is an optional status field. Later deltas, terminal status
// and a cancel reply may omit it; they do not undo the earlier decision.
internal fun CloudLabRun.applyEvent(event: CloudLabEvent): CloudLabRun {
    check(id == event.runId && event.seq == lastSeq + 1)
    return when (event.type) {
        "delta" -> copy(
            text = text + (event.payload["text"] as JsonPrimitive).content,
            lastSeq = event.seq
        )
        "status" -> copy(
            status = (event.payload["status"] as JsonPrimitive).content,
            lastSeq = event.seq,
            memoryState = (event.payload["memoryState"] as? JsonPrimitive)
                ?.takeIf { it.isString }?.content ?: memoryState
        )
        else -> throw IOException("Invalid cloud stream event")
    }
}

internal fun CloudLabRun.applyCancellation(reply: CloudLabRun): CloudLabRun =
    if (id == reply.id && reply.lastSeq >= lastSeq) reply.copy(memoryState = reply.memoryState ?: memoryState)
    else this

internal class CloudLabHttpException(val status: Int) : IOException("Cloud lab HTTP " + status)

@Serializable
private data class ThreadList(val threads: List<CloudLabThread>, val accountScope: String? = null)

@Serializable
private data class AuthMode(val mode: String)

@Serializable
private class AccountLogin(val email: String, val password: String)

@Serializable
private data class AuthReply(val ok: Boolean)

private const val PRIVATE_ACCOUNT_ORIGIN = "https://127.0.0.1:8787"
private val fixtureEmail = Regex("[a-z0-9][a-z0-9._-]{0,62}@example\\.invalid")
private val accountScopeFormat = Regex("account:[A-Za-z0-9_-]{1,128}")

@Serializable
private data class ThreadReply(val thread: CloudLabThread)

@Serializable
private data class RunReply(val run: CloudLabRun)

@Serializable
private data class NewThread(val title: String)

private val cloudJson = Json { ignoreUnknownKeys = true }
private val tokenFormat = Regex("[A-Za-z0-9_-]{32,128}")
private val idFormat = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
private const val FRAME_LIMIT = 256 * 1024L
private const val SNAPSHOT_LIMIT = 2 * 1024 * 1024L

private fun pathId(id: String): String {
    require(id.matches(idFormat)) { "Invalid cloud ID" }
    return id
}

private class SessionJar(private val tls: Boolean = false) : CookieJar {
    private var session: Cookie? = null
    private var closed = false

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (closed || !isAccountOrigin(url)) return
        if (url.encodedPath != "/api/auth/sign-in/email" && url.encodedPath != "/api/auth/sign-out") return
        val current = cookies.firstOrNull {
            it.name == (if (tls) "__Secure-" else "") + "cwc_auth_lab.session_token" &&
                it.hostOnly &&
                it.domain == "127.0.0.1" &&
                it.path == "/" &&
                it.httpOnly &&
                it.secure == tls
        }
        if (current != null) session = current.takeIf { it.expiresAt > System.currentTimeMillis() }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (closed || !isAccountOrigin(url)) return emptyList()
        val current = session ?: return emptyList()
        if (current.expiresAt <= System.currentTimeMillis()) {
            session = null
            return emptyList()
        }
        return listOf(current)
    }

    @Synchronized
    fun clear() {
        closed = true
        session = null
    }

    private fun isAccountOrigin(url: HttpUrl): Boolean =
        url.scheme == (if (tls) "https" else "http") && url.host == "127.0.0.1" && url.port == 8787
}

internal class CloudLabClient private constructor(
    private val target: CloudLabTarget,
    private val token: String?,
    private val session: SessionJar?,
    trust: CloudLabTlsTrust? = null
) {
    constructor(target: CloudLabTarget, token: String) : this(target, token, null) {
        require(token.matches(tokenFormat)) { "Invalid lab token format" }
    }

    val isAccount: Boolean get() = session != null
    private val tls = trust != null
    private val origin = if (tls) PRIVATE_ACCOUNT_ORIGIN else "http://" + target.hostName + ":8787"
    private val network = session?.let {
        baseNetwork.newBuilder().cookieJar(it).apply {
            trust?.socketTrust()?.let { (sockets,manager) ->
                sslSocketFactory(sockets,manager)
                // The private preview closes idle HTTP/1.1 sockets quickly. Do
                // not reuse stale idle sockets or enable implicit request replay.
                connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            }
        }.build()
    } ?: baseNetwork
    private var accountScope: String? = null

    fun clearSession() {
        session?.clear()
        if (tls) {
            accountScope = null
            network.connectionPool.evictAll()
        }
    }

    suspend fun signOut() {
        if (!isAccount) return
        try {
            if (!json<AuthReply>("/api/auth/sign-out", "{}").ok) throw IOException("Cloud sign-out failed")
        } finally {
            clearSession()
        }
    }

    suspend fun listThreads(): List<CloudLabThread> = json<ThreadList>("/v1/threads").threads

    suspend fun createThread(title: String): CloudLabThread =
        json<ThreadReply>("/v1/threads", cloudJson.encodeToString(NewThread(title))).thread

    suspend fun getThread(id: String): CloudLabSnapshot = json("/v1/threads/" + pathId(id))

    suspend fun createRun(threadId: String, draft: CloudLabDraft): CloudLabStart =
        json("/v1/threads/" + pathId(threadId) + "/runs", cloudJson.encodeToString(draft))

    suspend fun cancelRun(id: String): CloudLabRun =
        json<RunReply>("/v1/runs/" + pathId(id) + "/cancel", "").run

    suspend fun followRun(id: String, after: Int, onEvent: (CloudLabEvent) -> Unit) {
        require(after >= 0) { "Invalid cloud cursor" }
        val request = request("/v1/runs/" + pathId(id) + "/events")
            .header("Accept", "text/event-stream")
            .header("Last-Event-ID", after.toString())
            .build()
        execute(request) { response, active ->
            if (response.body.contentType()?.let { it.type == "text" && it.subtype == "event-stream" } != true) {
                throw IOException("Invalid cloud stream")
            }
            readCloudLabEvents(response.body.source(), id, after) { event ->
                if (active()) onEvent(event)
            }
        }
    }

    private fun request(path: String): Request.Builder =
        Request.Builder().url(origin + path)
            .apply {
                if (token != null) header("Authorization", "Bearer " + token)
                if (isAccount) {
                    accountScope?.let { header("X-CWC-Account-Scope", it) }
                }
            }

    private suspend inline fun <reified T> json(path: String, payload: String? = null): T {
        val builder = request(path).header("Accept", "application/json")
        if (payload != null) {
            if (isAccount) builder.header("Origin", origin)
            builder.post(payload.toRequestBody("application/json".toMediaType()))
        }
        return execute(builder.build()) { response, _ ->
            val source = response.body.source()
            if (source.request(SNAPSHOT_LIMIT + 1)) throw IOException("Cloud response too large")
            cloudJson.decodeFromString<T>(source.readUtf8())
        }
    }

    private suspend fun <T> execute(request: Request, read: (Response, () -> Boolean) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = network.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            if (tls && (e is SSLHandshakeException || e is SSLPeerUnverifiedException)) CloudLabTlsException()
                            else IOException("Cloud connection failed")
                        )
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use {
                            if (!it.isSuccessful) throw CloudLabHttpException(it.code)
                            read(it) { continuation.isActive }
                        }
                        if (continuation.isActive) continuation.resume(result)
                    } catch (error: Exception) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                if (error is CloudLabHttpException) error else IOException("Cloud response interrupted")
                            )
                        }
                    }
                }
            })
        }

    companion object {
        suspend fun signInAccount(email: String, password: String): CloudLabClient =
            connectAccount(email,password,null)

        suspend fun signInPrivateAccount(
            email: String, password: String, trust: CloudLabTlsTrust, expectedFingerprint: String
        ): CloudLabClient {
            if (!trust.matchesFingerprint(expectedFingerprint)) throw CloudLabTlsException()
            return connectAccount(email,password,trust)
        }

        private suspend fun connectAccount(email: String, password: String, trust: CloudLabTlsTrust?): CloudLabClient {
            require(email.matches(fixtureEmail) && password.length in 16..100) {
                "Invalid synthetic account credentials"
            }
            val client = CloudLabClient(CloudLabTarget.AdbReverse, null, SessionJar(trust != null), trust)
            var connected = false
            try {
                if (client.json<AuthMode>("/auth-mode").mode != "account") {
                    throw IOException("Cloud lab account mode is unavailable")
                }
                val login = cloudJson.encodeToString(AccountLogin(email, password))
                if (!client.json<AuthReply>("/api/auth/sign-in/email", login).ok) {
                    throw IOException("Cloud sign-in failed")
                }
                val scope = client.json<ThreadList>("/v1/threads").accountScope
                if (scope == null || !scope.matches(accountScopeFormat)) {
                    throw IOException("Invalid cloud account scope")
                }
                client.accountScope = scope
                connected = true
                return client
            } finally {
                if (!connected) client.clearSession()
            }
        }

        private val baseNetwork = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }
}

internal fun readCloudLabEvents(
    source: BufferedSource,
    runId: String,
    after: Int,
    emit: (CloudLabEvent) -> Unit
) {
    var cursor = after
    var frameSize = 0L
    var wireId: Int? = null
    val data = ArrayList<String>()
    while (!source.exhausted()) {
        val line = source.readUtf8LineStrict(FRAME_LIMIT)
        if (line.isEmpty()) {
            if (data.isNotEmpty()) {
                val msg = cloudJson.decodeFromString<CloudLabEvent>(data.joinToString("\n"))
                if (wireId != msg.seq ||
                    msg.runId != runId ||
                    msg.seq != cursor + 1 ||
                    msg.type !in setOf("delta", "status")
                ) {
                    throw IOException("Invalid cloud stream event")
                }
                cursor = msg.seq
                emit(msg)
            }
            data.clear()
            wireId = null
            frameSize = 0
        } else {
            frameSize += line.length + 1L
            if (frameSize > FRAME_LIMIT) throw IOException("Cloud stream event too large")
            if (line.startsWith("data:")) data.add(line.substring(5).removePrefix(" "))
            if (line.startsWith("id:")) wireId = line.substring(3).trim().toIntOrNull()
        }
    }
    if (data.isNotEmpty()) throw IOException("Incomplete cloud stream event")
}
