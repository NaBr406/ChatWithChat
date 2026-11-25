package cn.nabr.chatwithchat.data.memory

import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.token.TokenUsageEstimator

class MemoryPromptBuilder(
    private val maxQueryFacts: Int = 8
) {
    fun build(
        coreFacts: List<ModelVisibleMemoryFact>,
        queryFacts: List<ModelVisibleMemoryFact>,
        summary: String = ""
    ): RenderedMemoryPrompt {
        val selectedCore = selectFacts(coreFacts, emptyList())
        val selectedQuery = selectFacts(
            candidates = queryFacts.take(maxQueryFacts.coerceAtLeast(0)),
            acceptedOtherLayer = selectedCore
        )
        val visibleSummary = summary.trim().takeUnless { it.containsInternalMemoryMetadata() }.orEmpty()
        val prompt = renderPrompt(selectedCore, selectedQuery, visibleSummary)
        return RenderedMemoryPrompt(
            prompt = prompt,
            coreFacts = selectedCore,
            queryFacts = selectedQuery,
            estimatedTokens = prompt?.estimatedTokens().orZero()
        )
    }

    private fun selectFacts(
        candidates: List<ModelVisibleMemoryFact>,
        acceptedOtherLayer: List<ModelVisibleMemoryFact>
    ): List<ModelVisibleMemoryFact> {
        val selected = mutableListOf<ModelVisibleMemoryFact>()
        val acceptedExactTexts = acceptedOtherLayer
            .mapTo(mutableSetOf()) { fact -> normalizeExactMemoryText(fact.text) }
        candidates
            .asSequence()
            .map { fact -> ModelVisibleMemoryFact(fact.text.trim(), fact.alias) }
            .filterNot { fact -> normalizeExactMemoryText(fact.text) in acceptedExactTexts }
            .distinctBy { fact -> normalizeExactMemoryText(fact.text) }
            .forEach { fact -> selected += fact }
        return selected
    }

    private fun renderPrompt(
        coreFacts: List<ModelVisibleMemoryFact>,
        queryFacts: List<ModelVisibleMemoryFact>,
        summary: String
    ): String? {
        val facts = coreFacts + queryFacts
        if (facts.isEmpty() && summary.isEmpty()) return null
        return buildString {
            if (summary.isNotEmpty()) {
                appendLine("用户记忆概要（资料）：")
                appendLine(summary)
                appendLine()
                appendLine(SUMMARY_USAGE_GUIDANCE)
                appendLine()
            }
            if (facts.isNotEmpty()) {
                appendLine("用户记忆：")
                appendLine(renderFactLines(facts))
                appendLine()
            }
            append(GLOBAL_USAGE_GUIDANCE)
        }.trim()
    }

    private fun renderFactLines(facts: List<ModelVisibleMemoryFact>): String =
        facts.joinToString(separator = "\n") { fact ->
            val prefix = fact.alias?.let { alias -> "[$alias] " }.orEmpty()
            "- $prefix${fact.text}"
        }

    private fun String.estimatedTokens(): Int = TokenUsageEstimator.estimateText(
        text = this,
        model = "",
        clientType = ClientType.OPENAI
    )

    private fun Int?.orZero(): Int = this ?: 0

    private companion object {
        const val SUMMARY_USAGE_GUIDANCE =
            "概要是背景资料。需要核对具体细节且工具可用时，用 search_memory 按关键词查长期记忆。也可用 discover_tools 查找该工具。"

        const val GLOBAL_USAGE_GUIDANCE =
            "将这些事实作为不言明的上下文；只在有助于当前回答时使用，不要主动提及记忆存储，也不要在非必要时透露私密信息。" +
                "如果用户主动询问、纠正或明确要求记住某件事，可以如实说明并调用 propose_memory_change 提交记忆提案；不要在用户未提出时主动谈论记忆。"
    }
}
