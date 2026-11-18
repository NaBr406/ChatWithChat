package cn.nabr.chatwithchat.data.tool

/** A persisted user preference can grant a call without changing the provider's security policy. */
fun interface ToolAutoApprovalPolicy {
    suspend fun allows(call: ToolCall): Boolean

    companion object {
        val Never = ToolAutoApprovalPolicy { false }
    }
}
