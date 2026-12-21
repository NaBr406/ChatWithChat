package cn.nabr.chatwithchat.data.database.entity

import kotlinx.serialization.Serializable

@Serializable
enum class ToolProgressStatus {
    Running,
    Finished,
    Failed,
    Interrupted,
    Waiting
}

/** Display metadata for a tool call, anchored in the saved reasoning text. */
@Serializable
data class ToolProgressState(
    val toolName: String,
    val label: String,
    val status: ToolProgressStatus,
    val thoughtOffset: Int,
    val message: String? = null,
    val errorCode: String? = null
)
