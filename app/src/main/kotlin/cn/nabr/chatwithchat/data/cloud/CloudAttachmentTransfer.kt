package cn.nabr.chatwithchat.data.cloud

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class CloudAttachmentLimits(
    val maxFiles: Int,
    val maxBytes: Int,
    val turnBytes: Int,
    val textBytes: Int,
    val chunkBytes: Int
)

internal fun parseCloudAttachmentLimits(value: JsonObject): CloudAttachmentLimits {
    fun limit(name: String, ceiling: Int): Int = (value[name] as? JsonPrimitive)?.takeUnless { it.isString }
        ?.content?.toIntOrNull()?.takeIf { it in 1..ceiling } ?: throw IOException("Invalid attachment limits")
    return CloudAttachmentLimits(
        limit("maxFiles", 512), limit("maxBytes", 256 shl 20), limit("turnBytes", 512 shl 20),
        limit("textBytes", 32 shl 20), limit("chunkBytes", 1 shl 20)
    )
}

internal data class CloudAttachmentProgress(val index: Int, val count: Int, val percent: Int, val failed: Boolean = false)

/** One active batch per authenticated client. Never retry a run submission or create a new upload on chunk retry. */
internal class CloudAttachmentTransfer {
    private val current = MutableStateFlow<CloudAttachmentProgress?>(null)
    val progress = current.asStateFlow()
    @Volatile private var active: Job? = null
    @Volatile private var retrySignal: CompletableDeferred<Unit>? = null

    fun cancel() = active?.cancel()
    fun retry() = retrySignal?.complete(Unit)

    suspend fun <T : Any> run(count: Int, transfer: suspend () -> T): T? = supervisorScope {
        check(current.compareAndSet(null, CloudAttachmentProgress(1, count, 0)))
        try {
            val work = async(start = CoroutineStart.LAZY) { transfer() }
            active = work
            try {
                work.await()
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                null
            }
        } finally {
            active = null
            retrySignal = null
            current.value = null
        }
    }

    fun update(index: Int, count: Int, received: Int, total: Int) {
        current.value = CloudAttachmentProgress(index, count, (received * 100L / total).toInt())
    }

    suspend fun chunk(send: suspend () -> Unit) {
        var attempts = 0
        while (true) {
            try {
                return send()
            } catch (error: IOException) {
                currentCoroutineContext().ensureActive()
                if (error is CloudChatHttpException && error.status !in listOf(408, 429, 500, 502, 503, 504)) throw error
                if (attempts++ == 0) {
                    delay(400)
                    continue
                }
                val before = current.value ?: throw error
                val signal = CompletableDeferred<Unit>()
                retrySignal = signal
                current.value = before.copy(failed = true)
                if (withTimeoutOrNull(120_000) { signal.await() } == null) throw error
                current.value = before
                retrySignal = null
                attempts = 0
            }
        }
    }
}
