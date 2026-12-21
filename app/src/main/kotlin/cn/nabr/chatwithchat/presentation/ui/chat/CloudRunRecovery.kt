package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudChatEvent
import cn.nabr.chatwithchat.data.cloud.CloudChatHttpException
import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import cn.nabr.chatwithchat.data.cloud.CloudChatSnapshot
import cn.nabr.chatwithchat.data.cloud.CloudChatThread
import cn.nabr.chatwithchat.data.cloud.CloudChatTlsException
import cn.nabr.chatwithchat.data.cloud.CloudSessionRejected
import cn.nabr.chatwithchat.data.cloud.applyEvent
import java.io.IOException
import kotlinx.coroutines.delay

internal val CloudChatRun.isStreaming: Boolean
    get() = status == "queued" || status == "running"

internal data class PeerRunTarget(val accountEpoch: Long, val threadId: String, val runId: String)

internal val MainCloudState.peerStopTarget: PeerRunTarget?
    get() {
        val threadId = conversationId ?: return null
        if (!connected || !selected || !conversation || !peerRunActive || !snapshotFresh ||
            busy || unresolved || archived || deleteUnconfirmed
        ) return null
        val run = runs.singleOrNull { it.isStreaming } ?: return null
        return PeerRunTarget(accountEpoch, threadId, run.id)
    }

private fun IOException.canResumeStream(): Boolean = when (this) {
    is CloudSessionRejected, is CloudChatTlsException -> false
    is CloudChatHttpException -> status in 500..599 && code != "account_changed"
    else -> true
}

/** Keep live-only display hints only for events that also exist in the authoritative snapshot. */
internal fun CloudChatRun.withLiveDetails(live: CloudChatRun): CloudChatRun {
    if (id != live.id || clientTurnId != live.clientTurnId || input != live.input ||
        modelConfigId != live.modelConfigId || lastSeq < live.lastSeq || !live.isStreaming && status != live.status
    ) throw IOException("Cloud turn not confirmed")
    val events = if (reasoning.startsWith(live.reasoning)) {
        toolEvents.mapIndexed { index, saved ->
            val seen = live.toolEvents.getOrNull(index)
            if (saved.thoughtOffset == null && seen != null && seen.copy(thoughtOffset = null) == saved) seen else saved
        }
    } else toolEvents
    return copy(toolEvents = events, accountMemoryUsed = live.accountMemoryUsed)
}

/** Reconnect to an existing run only. No draft, submission or implicit approval is available here. */
internal suspend fun recoverCloudPeerRun(
    thread: CloudChatThread,
    base: CloudChatRun,
    follow: suspend (String, Int, (CloudChatEvent) -> Unit) -> Unit,
    snapshot: suspend (String) -> CloudChatSnapshot,
    resumeApproval: suspend (String) -> Unit = {},
    onEvent: (CloudChatEvent) -> Unit = {},
    endApproval: (String) -> Unit = {},
    publish: (CloudChatRun) -> Unit
): CloudChatSnapshot {
    var cursor = base
    var opened = thread
    repeat(3) { attempt ->
        if (attempt > 0) delay(500L * attempt)
        if (cursor.isStreaming) {
            try {
                // Last-Event-ID skips the status frame that may have carried a pending approval.
                if (cursor.status == "running") resumeApproval(cursor.id)
                follow(cursor.id, cursor.lastSeq) { event ->
                    cursor = cursor.applyEvent(event)
                    onEvent(event)
                    publish(cursor)
                }
            } catch (error: IOException) {
                if (!error.canResumeStream()) throw error
                // The stream can close after any complete event. Reconcile before resubscribing.
            } finally {
                endApproval(cursor.id)
            }
        }
        val response = try {
            snapshot(opened.id)
        } catch (error: IOException) {
            if (!error.canResumeStream()) throw error
            return@repeat
        }
        val latest = checkedMainCloudSnapshot(opened.id, opened, response)
        opened = latest.thread
        val confirmed = latest.runs.singleOrNull { it.id == cursor.id }?.withLiveDetails(cursor)
            ?: throw IOException("Missing cloud turn")
        if (!confirmed.isStreaming) {
            return latest.copy(runs = latest.runs.map { if (it.id == confirmed.id) confirmed else it })
        }
        cursor = confirmed
        publish(cursor)
    }
    throw IOException("Cloud stream interrupted")
}
