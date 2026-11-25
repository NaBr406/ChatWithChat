package cn.nabr.chatwithchat.data.tool

import cn.nabr.chatwithchat.data.memory.MarkdownLexicalRetriever
import cn.nabr.chatwithchat.data.memory.MemoryCorpus
import cn.nabr.chatwithchat.data.memory.MemoryCorpusSnapshotter
import cn.nabr.chatwithchat.data.memory.MemoryRetrievalRequest
import cn.nabr.chatwithchat.data.memory.packFor
import cn.nabr.chatwithchat.data.memory.toModelVisibleMemoryFactOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

class SearchMemoryToolProvider(
    private val snapshotter: MemoryCorpusSnapshotter,
    private val lexicalRetriever: MarkdownLexicalRetriever,
    private val isMemoryEnabled: suspend () -> Boolean
) : ToolProvider {
    override val definition = ToolDefinition.SearchMemory
    override val securityPolicy = ToolSecurityPolicy.ReadOnlyPrivate
    override val settingsMetadata = ToolSettingsMetadata(
        userVisible = false,
        userOverrideAllowed = false,
        category = ToolCategory.Utility,
        enablementGroup = ToolEnablementGroup.Memory
    )
    override val discoveryMetadata = ToolDiscoveryMetadata(
        intentTags = setOf("记忆", "之前记住", "还记得", "memory", "remember"),
        priority = 80,
        supersedesWebSearch = true
    )

    override fun progressLabel(call: ToolCall) = "正在搜索长期记忆"

    override suspend fun execute(call: ToolCall, config: ToolLoopConfig): ToolResult = withContext(Dispatchers.IO) {
        if (!isMemoryEnabled()) {
            return@withContext call.errorResult("记忆已关闭", "tool_unavailable")
        }
        val args = call.argumentsObject().getOrElse {
            return@withContext call.errorResult("参数无效", "tool_arguments_invalid")
        }
        val query = (args["query"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        val rawLimit = args["limit"]
        val limit = if (rawLimit == null) {
            DEFAULT_RESULTS
        } else {
            (rawLimit as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        }
        if (query.length !in 1..MAX_QUERY_CHARS || limit == null || limit !in 1..MAX_RESULTS) {
            return@withContext call.errorResult("参数超出范围", "tool_arguments_invalid")
        }

        val snapshots = snapshotter.existingLongTermSnapshots().getOrElse {
            return@withContext call.errorResult("无法读取长期记忆", "memory_search_failed")
        }
        if (snapshots.any { it.diagnostics.isNotEmpty() }) {
            return@withContext call.errorResult("长期记忆格式无效", "memory_search_failed")
        }

        val request = MemoryRetrievalRequest(
            corpus = MemoryCorpus.CHAT_RECALL_LONG_TERM,
            query = query,
            limit = limit,
            tokenBudget = RESULT_TOKEN_BUDGET,
            includePrivate = true
        )
        val matches = lexicalRetriever.rankCandidates(request, query, snapshots)
            .filter { it.text.toModelVisibleMemoryFactOrNull() != null }
            .packFor(request)
        val result = buildJsonObject {
            put("query", query)
            put(
                "results",
                JsonArray(
                    matches.map { match ->
                        buildJsonObject {
                            put("text", match.text)
                            put("source_path", match.sourcePath)
                            match.section?.let { put("section", it) }
                            match.type?.let { put("type", it) }
                            match.scope?.let { put("scope", it) }
                            put("updated_at", match.updatedAt)
                            match.entryId?.let { put("entry_id", it) }
                            put("chunk_id", match.chunkId)
                            match.lexicalScore?.let { put("score", it) }
                        }
                    }
                )
            )
        }
        ToolResult(call.id, call.name, result.toString(), structuredContent = result)
    }

    internal companion object {
        const val MAX_QUERY_CHARS = 160
        const val MAX_RESULTS = 20
        private const val DEFAULT_RESULTS = 8
        private const val RESULT_TOKEN_BUDGET = 2_000
    }
}
