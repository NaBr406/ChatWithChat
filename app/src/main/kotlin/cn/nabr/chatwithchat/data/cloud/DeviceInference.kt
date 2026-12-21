package cn.nabr.chatwithchat.data.cloud

import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ClientType
import java.io.IOException
import java.net.Proxy
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal const val DEVICE_BASE = "https://ollama.device.invalid/v1"
internal val CloudModelRef.onDevice get() = baseUrl == DEVICE_BASE && protocol == "openai" && !isFullApiUrl

/** No DNS, redirection, proxy, cookies, headers or URLs supplied by a peer. */
internal fun ollamaEndpoint(url: String): String? {
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
    val host = if (uri.host == "localhost") "127.0.0.1" else uri.host ?: return null
    val ip = host.split('.').map { it.toIntOrNull()?.takeIf { byte -> byte in 0..255 } ?: return null }
    if (ip.size != 4 || ip.joinToString(".") != host || uri.scheme !in setOf("http", "https") ||
        uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null || uri.port !in 1024..65535 ||
        uri.rawPath.trimEnd('/') !in setOf("", "/v1", "/v1/chat/completions") ||
        !(host == "127.0.0.1" || ip[0] == 10 || ip[0] == 172 && ip[1] in 16..31 || ip[0] == 192 && ip[1] == 168)
    ) return null
    return "${uri.scheme}://$host:${uri.port}/v1/chat/completions"
}

internal fun PlatformV2.deviceEndpoint(): String? = if (requestClientType == ClientType.OLLAMA &&
    token.isNullOrBlank() && customHeaders.isBlank()) ollamaEndpoint(apiUrl) else null

// A platform edit must not transfer permission to a different LAN destination.
internal fun PlatformV2.deviceBinding(): String? = deviceEndpoint()?.let { address ->
    "device_" + MessageDigest.getInstance("SHA-256").digest("$uid:$address".encodeToByteArray()).joinToString("") { "%02x".format(it) }
}

internal data class AuthorizedOllama(val model: CloudModelRef, val endpoint: String)

internal fun deviceRequest(body: JsonObject, model: String): String {
    require(body["model"] == JsonPrimitive(model) && body["stream"] == JsonPrimitive(true))
    // Never pass through provider-specific escape hatches, arbitrary URLs or external image locations.
    val allowed = setOf("model", "messages", "stream", "stream_options", "temperature", "top_p", "tools", "tool_choice",
        "parallel_tool_calls", "reasoning_effort", "max_tokens", "max_completion_tokens")
    val messages = body["messages"] as JsonArray
    for (item in messages) {
        val message = item.jsonObject
        require(message.keys.all { it in setOf("role", "content", "name", "tool_call_id", "tool_calls", "reasoning_content") })
        val parts = message["content"] as? JsonArray ?: continue
        for (part in parts) {
            val p = part.jsonObject
            when (p["type"]?.jsonPrimitive?.content) {
                "text" -> require(p.keys == setOf("type", "text"))
                "image_url" -> {
                    val url = p.getValue("image_url").jsonObject.getValue("url").jsonPrimitive.content
                    require(Regex("^data:image/(png|jpeg|webp|gif);base64,").containsMatchIn(url))
                }
                else -> throw IOException("Unsupported model content")
            }
        }
    }
    // Use the same typed content array that ChatRepositoryImpl sends to Ollama.
    val typed = JsonArray(messages.map { item ->
        val message = item.jsonObject
        val content = message["content"] as? JsonPrimitive
        if (content?.isString == true && message.keys == setOf("role", "content")) {
            val text = buildJsonObject { put("type", "text"); put("text", content.content) }
            JsonObject(message + ("content" to JsonArray(listOf(text))))
        } else item
    })
    return JsonObject(body.filterKeys { it in allowed } + ("messages" to typed)).toString()
}

private val deviceHttp by lazy {
    OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(6, TimeUnit.SECONDS).readTimeout(170, TimeUnit.SECONDS).build()
}

private fun streamOllama(endpoint: String, request: String) = callbackFlow<String> {
    val call = deviceHttp.newCall(Request.Builder().url(endpoint).post(request.toRequestBody("application/json".toMediaType())).build())
    val producer = launch {
        try {
            call.execute().use { reply ->
                if (!reply.isSuccessful || reply.body.contentType()?.subtype != "event-stream") throw IOException("Model unavailable")
                val source = reply.body.source()
                var bytes = 0L
                while (!source.exhausted()) {
                    val line = source.readUtf8LineStrict(200_000L)
                    bytes += line.encodeToByteArray().size + 1
                    if (bytes > 16L * 1024 * 1024) throw IOException("Model response too large")
                    if (line.startsWith("data:")) {
                        send("$line\n\n")
                        if (line.removePrefix("data:").trim() == "[DONE]") break
                    }
                }
            }
            close()
        } catch (failure: Exception) {
            close(failure)
        }
    }
    awaitClose { call.cancel(); producer.cancel() }
}.flowOn(Dispatchers.IO)

/** Only the submitting operation starts this relay. A peer or SSE reconnect cannot launch another inference. */
internal suspend fun AuthorizedOllama.serve(exchange: suspend (JsonObject) -> JsonObject) {
    require(model.onDevice && ollamaEndpoint(endpoint) == endpoint)
    while (true) {
        currentCoroutineContext().ensureActive()
        val work = exchange(JsonObject(emptyMap()))
        val id = work["id"]?.jsonPrimitive?.content
        if (id == null) {
            delay(350)
            continue
        }
        var seq = 0
        suspend fun submit(data: String, failed: Boolean = false) {
            val result = exchange(buildJsonObject {
                put("id", id)
                put("seq", seq)
                put("data", data)
                put("done", failed || data.removePrefix("data:").trim() == "[DONE]")
                put("failed", failed)
            })
            if (result["seq"] != JsonPrimitive(++seq)) throw IOException("Unconfirmed device frame")
        }
        try {
            val request = deviceRequest(work.getValue("body").jsonObject, model.upstreamModel)
            var complete = false
            streamOllama(endpoint, request).collect { frame ->
                submit(frame)
                complete = frame.removePrefix("data:").trim() == "[DONE]"
            }
            if (!complete) throw IOException("Incomplete model response")
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            runCatching { submit("", failed = true) }
            throw failure
        }
    }
}
