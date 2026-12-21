package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.cloud.CloudActualUsage
import cn.nabr.chatwithchat.data.cloud.CloudChatRun
import cn.nabr.chatwithchat.data.token.TokenCacheStatus
import cn.nabr.chatwithchat.data.token.TokenUsageRecord
import cn.nabr.chatwithchat.data.database.entity.MessageSourceMetadata
import cn.nabr.chatwithchat.data.database.entity.ToolProgressState
import cn.nabr.chatwithchat.data.database.entity.ToolProgressStatus
import cn.nabr.chatwithchat.data.tool.toMessageSourceMetadataOrNull

/** Missing counters are unknown, not zero. Reasoning is a subset of provider output. */
internal fun CloudActualUsage.asTokenRecord(): TokenUsageRecord? {
    val prompt = input ?: return null
    val completion = output ?: return null
    val hits = cached?.takeIf { it in 0..prompt }
    return TokenUsageRecord(
        inputTokens = prompt,
        outputTokens = completion,
        isEstimated = false,
        cacheHitTokens = hits,
        cacheMissTokens = hits?.let { prompt - it },
        cacheStatus = if (hits == null) TokenCacheStatus.UNAVAILABLE else TokenCacheStatus.KNOWN
    )
}

internal val MainCloudState.canActOnCloudTurn: Boolean
    get() = richTurns && !busy && snapshotFresh && !archived && !peerRunActive && !unresolved

/** Only structured, successful tool results can turn answer links into tappable citations. */
internal fun CloudChatRun.cloudSources(): List<MessageSourceMetadata> = toolEvents
    .filter { it.status == "succeeded" && it.name.isNotBlank() }
    .flatMap { event -> event.sources.mapNotNull { it.toMessageSourceMetadataOrNull(event.name) } }

/** One card per call, in first-seen order. Parallel calls can have identical names. */
internal fun CloudChatRun.cloudToolProgress(): List<ToolProgressState> {
    val calls = linkedMapOf<String, ToolProgressState>()
    for (event in toolEvents) {
        if (event.id.isBlank() || event.name.isBlank()) continue
        val progress = when (event.status) {
            "waiting" -> if (isStreaming) ToolProgressStatus.Waiting else ToolProgressStatus.Interrupted
            "running" -> if (isStreaming) ToolProgressStatus.Running else ToolProgressStatus.Interrupted
            "succeeded" -> ToolProgressStatus.Finished
            "failed" -> ToolProgressStatus.Failed
            else -> continue
        }
        // Without offsets, historical calls follow the saved reasoning in first-seen order.
        val offset = calls[event.id]?.thoughtOffset ?: event.thoughtOffset ?: reasoning.length
        val name = event.name.trim().replace('_', ' ').take(80)
        // Only a short plain-text result belongs on the card, never arguments or an exception dump.
        val preview = event.result?.trim()?.take(160)?.trimEnd { it.isHighSurrogate() }?.takeIf {
            (progress == ToolProgressStatus.Finished || progress == ToolProgressStatus.Failed) &&
                it.isNotEmpty() && !it.startsWith('{') && !it.startsWith('[') && !it.contains("\"arguments\"") &&
                !it.contains("Exception") && !it.contains("\n") && !it.contains("\r") && !rawToolError.matches(it)
        }
        calls[event.id] = ToolProgressState(
            toolName = event.name,
            label = if (preview == null) name else "$name · $preview",
            status = progress,
            thoughtOffset = offset.coerceIn(0, reasoning.length)
        )
    }
    return calls.values.toList()
}

private val rawToolError = Regex("[a-zA-Z0-9]+(?:_[a-zA-Z0-9]+)+(?::.*)?")
