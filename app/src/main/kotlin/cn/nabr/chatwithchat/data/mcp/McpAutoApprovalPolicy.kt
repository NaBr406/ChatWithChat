package cn.nabr.chatwithchat.data.mcp

import cn.nabr.chatwithchat.data.repository.SettingRepository
import cn.nabr.chatwithchat.data.tool.ToolAutoApprovalPolicy
import cn.nabr.chatwithchat.data.tool.ToolCall
import cn.nabr.chatwithchat.data.tool.ToolRegistry
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

class McpAutoApprovalPolicy @Inject constructor(
    private val registry: ToolRegistry,
    private val settings: SettingRepository
) : ToolAutoApprovalPolicy {
    override suspend fun allows(call: ToolCall): Boolean {
        val provider = registry.providerFor(call.name) as? McpToolProvider ?: return false
        if (!provider.isLowRiskOperation) return false
        return try {
            settings.fetchMcpAllowLowRiskOperations()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            false
        }
    }
}
