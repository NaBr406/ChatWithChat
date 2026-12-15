package cn.nabr.chatwithchat.util

import cn.nabr.chatwithchat.data.database.entity.ToolProgressState
import cn.nabr.chatwithchat.data.database.entity.ToolProgressStatus
import cn.nabr.chatwithchat.data.dto.ApiState
import cn.nabr.chatwithchat.data.tool.TOOL_ARGUMENTS_TOO_LARGE
import cn.nabr.chatwithchat.data.tool.TOOL_BUDGET_EXCEEDED_PREFIX
import cn.nabr.chatwithchat.data.tool.ToolDefinition
import java.net.URI

internal fun List<ToolProgressState>.appendToolProgress(progress: ApiState, thoughtOffset: Int): List<ToolProgressState> {
    val toolName = when (progress) {
        is ApiState.ToolStarted -> progress.toolName
        is ApiState.ToolFinished -> progress.toolName
        is ApiState.ToolFailed -> progress.toolName
        else -> return this
    }
    if (toolName == ToolDefinition.SearchStickers.name || toolName == ToolDefinition.SendSticker.name) return this

    // ToolLoopOrchestrator executes calls serially for each assistant slot.
    val next = when (progress) {
        is ApiState.ToolStarted -> return this + ToolProgressState(
            toolName = toolName,
            label = progress.label.toToolDisplayDetail(toolName).orEmpty(),
            status = ToolProgressStatus.Running,
            thoughtOffset = thoughtOffset
        )
        is ApiState.ToolFinished -> ToolProgressState(
            toolName = toolName,
            label = progress.label.toToolDisplayDetail(toolName).orEmpty(),
            status = ToolProgressStatus.Finished,
            thoughtOffset = thoughtOffset
        )
        is ApiState.ToolFailed -> ToolProgressState(
            toolName = toolName,
            label = "",
            status = ToolProgressStatus.Failed,
            thoughtOffset = thoughtOffset,
            message = when {
                TOOL_BUDGET_EXCEEDED_PREFIX in progress.message -> TOOL_BUDGET_EXCEEDED_PREFIX
                TOOL_ARGUMENTS_TOO_LARGE in progress.message -> TOOL_ARGUMENTS_TOO_LARGE
                else -> progress.message
                    .trim()
                    .removePrefix("web_search_failed:")
                    .removePrefix("fetch_url_failed:")
                    .toToolDisplayDetail(toolName = "")
            },
            errorCode = progress.errorCode
        )
    }
    val runningIndex = indexOfLast { state ->
        state.status == ToolProgressStatus.Running && state.toolName == toolName
    }
    if (runningIndex < 0) return this + next

    val running = this[runningIndex]
    return toMutableList().apply {
        this[runningIndex] = next.copy(label = running.label, thoughtOffset = running.thoughtOffset)
    }
}

private fun String.toToolDisplayDetail(toolName: String): String? {
    val detail = trim().replace('\r', ' ').replace('\n', ' ')
    if (detail.isBlank() || detail == toolName) return null
    if (detail.startsWith('{') || detail.startsWith('[') || detail.contains("\"arguments\"")) return null
    if (toolName == ToolDefinition.FetchUrl.name) {
        return runCatching { URI(detail).host?.removePrefix("www.") }.getOrNull()?.take(MAX_TOOL_DETAIL_LENGTH)
    }
    return detail.take(MAX_TOOL_DETAIL_LENGTH)
}

private const val MAX_TOOL_DETAIL_LENGTH = 120
