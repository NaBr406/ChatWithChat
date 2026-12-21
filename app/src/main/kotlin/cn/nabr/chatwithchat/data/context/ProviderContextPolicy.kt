package cn.nabr.chatwithchat.data.context

import cn.nabr.chatwithchat.data.model.ClientType

data class ProviderContextPolicy(
    val recentTurnWindow: Int,
    val historicalImageTurnWindow: Int,
    val maxInlineAttachmentBytes: Long? = null,
    val preferProviderFileRefs: Boolean = false,
    // Local construction budget for the legacy extractive path. This is NOT the model's context
    // window and must never be fed into the Task 1 budget formula -- doing so would make
    // RAW_PREFERRED compact immediately. Use fallbackModelContextWindow / ContextWindowResolver.
    val maxContextTokens: Int,
    val summaryTokenBudget: Int,
    val maxSummaryTurns: Int = 8,
    // Product default only. A discovered window or a user-selected fallback can be smaller.
    val fallbackModelContextWindow: Int = DEFAULT_CONTEXT_WINDOW
) {
    companion object {
        const val DEFAULT_CONTEXT_WINDOW = 128_000
        private const val INLINE_ATTACHMENT_LIMIT_BYTES = 12L * 1024 * 1024

        fun forClientType(clientType: ClientType): ProviderContextPolicy = when (clientType) {
            ClientType.OPENAI -> {
                ProviderContextPolicy(
                    recentTurnWindow = 10,
                    historicalImageTurnWindow = 10,
                    preferProviderFileRefs = true,
                    maxContextTokens = 24_000,
                    summaryTokenBudget = 1_200
                )
            }

            ClientType.GLM -> {
                ProviderContextPolicy(
                    recentTurnWindow = 8,
                    historicalImageTurnWindow = 0,
                    maxInlineAttachmentBytes = INLINE_ATTACHMENT_LIMIT_BYTES,
                    maxContextTokens = 16_000,
                    summaryTokenBudget = 1_000
                )
            }

            ClientType.ANTHROPIC -> {
                ProviderContextPolicy(
                    recentTurnWindow = 10,
                    historicalImageTurnWindow = 10,
                    preferProviderFileRefs = true,
                    maxContextTokens = 24_000,
                    summaryTokenBudget = 1_200,
                    fallbackModelContextWindow = 200_000
                )
            }

            ClientType.GOOGLE -> {
                ProviderContextPolicy(
                    recentTurnWindow = 10,
                    historicalImageTurnWindow = 10,
                    preferProviderFileRefs = true,
                    maxContextTokens = 24_000,
                    summaryTokenBudget = 1_200
                )
            }

            ClientType.GROQ -> {
                ProviderContextPolicy(
                    recentTurnWindow = 8,
                    historicalImageTurnWindow = 0,
                    maxInlineAttachmentBytes = INLINE_ATTACHMENT_LIMIT_BYTES,
                    maxContextTokens = 8_000,
                    summaryTokenBudget = 800
                )
            }

            // Ollama's compatibility endpoint does not expose num_ctx. The user's fallback
            // remains available for devices configured with a smaller local context.
            ClientType.OLLAMA, ClientType.OPENROUTER, ClientType.CUSTOM -> {
                ProviderContextPolicy(
                    recentTurnWindow = 6,
                    historicalImageTurnWindow = 0,
                    maxInlineAttachmentBytes = INLINE_ATTACHMENT_LIMIT_BYTES,
                    maxContextTokens = 6_000,
                    summaryTokenBudget = 700
                )
            }
        }
    }
}
