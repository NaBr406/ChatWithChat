package cn.nabr.chatwithchat.data.usage

import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

object ModelPricingCatalog {
    const val CATALOG_VERSION = "2026-12-25"
    const val CURRENCY = "USD"

    private val KNOWN_ROUTE_PREFIXES = Regex(
        "^(?:openai|anthropic|google|models|deepseek|qwen|alibaba|z-ai|zai|zhipuai|moonshotai|minimax|meta-llama|x-ai|mistralai|cohere|bytedance-seed|volcengine|stepfun|openrouter)/"
    )
    private val DATE_OR_PREVIEW_SUFFIX = Regex(
        "(?:-\\d{4}-\\d{2}-\\d{2}|-\\d{8}|-latest|-preview(?:-\\d{2}-\\d{2})?)$"
    )
    private val VARIANT_COLON_SUFFIX = Regex(
        ":(?:free|thinking|extended|nitro|floor|online|exacto)$"
    )
    private val CLAUDE_DOT_VERSION = Regex("claude-([a-z0-9-]+)\\.(\\d)")
    private val GLM_DASH_VERSION = Regex("glm-(\\d+)-(\\d+)")
    private val KIMI_DASH_VERSION = Regex("kimi-k(\\d+)-(\\d+)")
    private val DEEPSEEK_DASH_VERSION = Regex("deepseek-v(\\d+)-(\\d+)")
    private val SEED_DASH_VERSION = Regex("seed-(\\d+)-(\\d+)")

    // USD per 1,000,000 tokens (sourced from models.dev / OpenRouter / LiteLLM, 2026-12-25).
    // Mirrors server/model-pricing.ts.
    val BUILTIN_RATES: List<ModelPricingRate> = listOf(
        // OpenAI
        ModelPricingRate("gpt-6.3-astra", "GPT-6.3 Astra", 8.0, 40.0, 0.4, 10.0),
        ModelPricingRate("gpt-6.2-astra", "GPT-6.2 Astra", 8.0, 40.0, 0.4, 10.0),
        ModelPricingRate("gpt-6.2-sol", "GPT-6.2 Sol", 2.0, 10.0, 0.1, 2.5),
        ModelPricingRate("gpt-6.1-sol", "GPT-6.1 Sol", 2.0, 10.0, 0.1, 2.5),
        ModelPricingRate("gpt-6.1-terra", "GPT-6.1 Terra", 1.0, 5.0, 0.05, 1.25),
        ModelPricingRate("gpt-6-astra", "GPT-6 Astra", 10.0, 50.0, 1.0, 12.5),
        ModelPricingRate("gpt-6-sol", "GPT-6 Sol", 2.0, 10.0, 0.2, 2.5),
        ModelPricingRate("gpt-6-luna", "GPT-6 Luna", 0.1, 0.5, 0.01, 0.125),
        ModelPricingRate("gpt-5.6-luna", "GPT-5.6 Luna", 0.2, 1.2, 0.02, 0.25),
        ModelPricingRate("gpt-5.6-terra", "GPT-5.6 Terra", 2.0, 12.0, 0.2, 2.5),
        ModelPricingRate("gpt-5.6", "GPT-5.6", 5.0, 30.0, 0.5, 6.25),
        ModelPricingRate("gpt-5.5-pro", "GPT-5.5 Pro", 30.0, 180.0, null, null),
        ModelPricingRate("gpt-5.5", "GPT-5.5", 5.0, 30.0, 0.5, null),
        ModelPricingRate("gpt-5.4-pro", "GPT-5.4 Pro", 30.0, 180.0, null, null),
        ModelPricingRate("gpt-5.4-mini", "GPT-5.4 mini", 0.75, 4.5, 0.075, null),
        ModelPricingRate("gpt-5.4-nano", "GPT-5.4 nano", 0.2, 1.25, 0.02, null),
        ModelPricingRate("gpt-5.4", "GPT-5.4", 2.5, 15.0, 0.25, null),
        ModelPricingRate("gpt-5.3-codex", "GPT-5.3 Codex", 1.75, 14.0, 0.175, null),
        ModelPricingRate("gpt-5.3", "GPT-5.3", 1.75, 14.0, 0.175, null),
        ModelPricingRate("gpt-5.2-pro", "GPT-5.2 Pro", 21.0, 168.0, null, null),
        ModelPricingRate("gpt-5.2", "GPT-5.2", 1.75, 14.0, 0.175, null),
        ModelPricingRate("gpt-5.1", "GPT-5.1", 1.25, 10.0, 0.125, null),
        ModelPricingRate("gpt-5-pro", "GPT-5 Pro", 15.0, 120.0, null, null),
        ModelPricingRate("gpt-5-nano", "GPT-5 nano", 0.05, 0.4, 0.005, null),
        ModelPricingRate("gpt-5-mini", "GPT-5 mini", 0.25, 2.0, 0.025, null),
        ModelPricingRate("gpt-5", "GPT-5", 1.25, 10.0, 0.125, null),
        ModelPricingRate("gpt-4.1-nano", "GPT-4.1 nano", 0.1, 0.4, 0.025, null),
        ModelPricingRate("gpt-4.1-mini", "GPT-4.1 mini", 0.4, 1.6, 0.1, null),
        ModelPricingRate("gpt-4.1", "GPT-4.1", 2.0, 8.0, 0.5, null),
        ModelPricingRate("gpt-4o-mini", "GPT-4o mini", 0.15, 0.6, 0.075, null),
        ModelPricingRate("gpt-4o", "GPT-4o", 2.5, 10.0, 1.25, null),
        ModelPricingRate("o4-mini", "o4-mini", 1.1, 4.4, 0.275, null),
        ModelPricingRate("o3-mini", "o3-mini", 1.1, 4.4, 0.55, null),
        ModelPricingRate("o3", "o3", 2.0, 8.0, 0.5, null),
        ModelPricingRate("o1", "o1", 15.0, 60.0, 7.5, null),

        // Anthropic
        ModelPricingRate("claude-opus-5-6", "Claude Opus 5.6", 4.0, 20.0, 0.2, 5.0),
        ModelPricingRate("claude-sonnet-5-6", "Claude Sonnet 5.6", 2.0, 10.0, 0.1, 2.5),
        ModelPricingRate("claude-fable-5-2", "Claude Fable 5.2", 8.0, 40.0, 0.2, 10.0),
        ModelPricingRate("claude-mythos-5-2", "Claude Mythos 5.2", 8.0, 40.0, 0.2, 10.0),
        ModelPricingRate("claude-opus-5-5", "Claude Opus 5.5", 4.0, 20.0, 0.2, 5.0),
        ModelPricingRate("claude-sonnet-5-5", "Claude Sonnet 5.5", 2.0, 10.0, 0.1, 2.5),
        ModelPricingRate("claude-haiku-5-5", "Claude Haiku 5.5", 0.1, 0.5, 0.01, 0.125),
        ModelPricingRate("claude-fable-5-1", "Claude Fable 5.1", 10.0, 50.0, 0.25, 12.5),
        ModelPricingRate("claude-opus-5", "Claude Opus 5", 5.0, 25.0, 0.5, 6.25),
        ModelPricingRate("claude-sonnet-5", "Claude Sonnet 5", 2.0, 10.0, 0.2, 2.5),
        ModelPricingRate("claude-fable-5", "Claude Fable 5", 10.0, 50.0, 1.0, 12.5),
        ModelPricingRate("claude-opus-4-8", "Claude Opus 4.8", 5.0, 25.0, 0.5, 6.25),
        ModelPricingRate("claude-opus-4-7", "Claude Opus 4.7", 5.0, 25.0, 0.5, 6.25),
        ModelPricingRate("claude-opus-4-6", "Claude Opus 4.6", 5.0, 25.0, 0.5, 6.25),
        ModelPricingRate("claude-sonnet-4-6", "Claude Sonnet 4.6", 3.0, 15.0, 0.3, 3.75),
        ModelPricingRate("claude-opus-4-5", "Claude Opus 4.5", 5.0, 25.0, 0.5, 6.25),
        ModelPricingRate("claude-sonnet-4-5", "Claude Sonnet 4.5", 3.0, 15.0, 0.3, 3.75),
        ModelPricingRate("claude-haiku-4-5", "Claude Haiku 4.5", 1.0, 5.0, 0.1, 1.25),
        ModelPricingRate("claude-opus-4-1", "Claude Opus 4.1", 15.0, 75.0, 1.5, 18.75),
        ModelPricingRate("claude-opus-4", "Claude Opus 4", 15.0, 75.0, 1.5, 18.75),
        ModelPricingRate("claude-sonnet-4", "Claude Sonnet 4", 3.0, 15.0, 0.3, 3.75),
        ModelPricingRate("claude-3-7-sonnet", "Claude 3.7 Sonnet", 3.0, 15.0, 0.3, 3.75),
        ModelPricingRate("claude-3-5-sonnet", "Claude 3.5 Sonnet", 3.0, 15.0, 0.3, 3.75),
        ModelPricingRate("claude-3-5-haiku", "Claude 3.5 Haiku", 0.8, 4.0, 0.08, 1.0),

        // Google Gemini
        ModelPricingRate("gemini-helium", "Gemini Helium", 1.5, 7.5, 0.075, null),
        ModelPricingRate("gemini-4-carbon", "Gemini 4 Carbon", 4.0, 20.0, 0.2, null),
        ModelPricingRate("gemini-4-argon", "Gemini 4 Argon", 4.0, 20.0, 0.2, null),
        ModelPricingRate("gemini-4-neon", "Gemini 4 Neon", 3.0, 15.0, 0.15, null),
        ModelPricingRate("gemini-4-hydrogen", "Gemini 4 Hydrogen", 1.5, 7.5, 0.075, null),
        ModelPricingRate("gemini-3.8-flash", "Gemini 3.8 Flash", 1.5, 7.5, 0.15, null),
        ModelPricingRate("gemini-3.7-flash", "Gemini 3.7 Flash", 1.5, 7.5, 0.15, null),
        ModelPricingRate("gemini-3.6-flash", "Gemini 3.6 Flash", 1.5, 7.5, 0.15, null),
        ModelPricingRate("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", 0.3, 2.5, 0.03, null),
        ModelPricingRate("gemini-3.5-flash", "Gemini 3.5 Flash", 1.5, 7.5, 0.15, null),
        ModelPricingRate("gemini-3.1-pro", "Gemini 3.1 Pro", 2.0, 12.0, 0.2, null),
        ModelPricingRate("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite", 0.25, 1.5, 0.025, null),
        ModelPricingRate("gemini-3-pro", "Gemini 3 Pro", 2.0, 12.0, 0.2, null),
        ModelPricingRate("gemini-3-flash", "Gemini 3 Flash", 0.5, 3.0, 0.05, null),
        ModelPricingRate("gemini-2.5-pro", "Gemini 2.5 Pro", 1.25, 10.0, 0.125, null),
        ModelPricingRate("gemini-2.5-flash-lite", "Gemini 2.5 Flash-Lite", 0.1, 0.4, 0.01, null),
        ModelPricingRate("gemini-2.5-flash", "Gemini 2.5 Flash", 0.3, 2.5, 0.03, null),
        ModelPricingRate("gemini-2.0-flash", "Gemini 2.0 Flash", 0.1, 0.4, 0.025, null),

        // DeepSeek
        ModelPricingRate("deepseek-v4-pro", "DeepSeek V4 Pro", 0.66, 1.98, 0.022, null),
        ModelPricingRate("deepseek-v4.1-flash", "DeepSeek V4.1 Flash", 0.15, 0.6, 0.003, null),
        ModelPricingRate("deepseek-v4-flash", "DeepSeek V4 Flash", 0.15, 0.6, 0.003, null),
        ModelPricingRate("deepseek-flash", "DeepSeek Flash", 0.15, 0.6, 0.003, null),
        ModelPricingRate("deepseek-v3.2", "DeepSeek V3.2", 0.28, 0.42, 0.028, null),
        ModelPricingRate("deepseek-reasoner", "DeepSeek Reasoner", 0.28, 0.42, 0.028, null),
        ModelPricingRate("deepseek-r1", "DeepSeek R1", 0.55, 2.19, 0.14, null),
        ModelPricingRate("deepseek-chat", "DeepSeek Chat", 0.28, 0.42, 0.028, null),
        ModelPricingRate("deepseek-v3", "DeepSeek V3", 0.27, 1.1, 0.07, null),

        // Qwen (Alibaba)
        ModelPricingRate("qwen4-max", "Qwen4 Max", 1.413, 4.24, 0.071, 1.767),
        ModelPricingRate("qwen4-35b-a3b", "Qwen4 35B-A3B", 0.06, 0.36, 0.003, 0.075),
        ModelPricingRate("qwen3.8-max", "Qwen3.8 Max", 2.0, 6.0, 0.25, 2.5),
        ModelPricingRate("qwen3.8-flash", "Qwen3.8 Flash", 0.113, 0.382, 0.014, 0.177),
        ModelPricingRate("qwen3.7-max", "Qwen3.7 Max", 2.5, 7.5, 0.5, 3.125),
        ModelPricingRate("qwen3.7-plus", "Qwen3.7 Plus", 0.276, 1.101, 0.056, 0.344),
        ModelPricingRate("qwen3.7-flash", "Qwen3.7 Flash", 0.03, 0.13, 0.006, 0.0375),
        ModelPricingRate("qwen3.6-plus", "Qwen3.6 Plus", 0.5, 3.0, 0.05, 0.625),
        ModelPricingRate("qwen3.6-flash", "Qwen3.6 Flash", 0.25, 1.5, 0.025, 0.3125),
        ModelPricingRate("qwen3.5-plus", "Qwen3.5 Plus", 0.4, 2.4, null, 0.5),
        ModelPricingRate("qwen3.5-flash", "Qwen3.5 Flash", 0.1, 0.4, 0.01, 0.125),
        ModelPricingRate("qwen3-coder-flash", "Qwen3 Coder Flash", 0.3, 1.5, 0.06, 0.375),
        ModelPricingRate("qwen-max", "Qwen Max", 1.6, 6.4, 0.32, null),
        ModelPricingRate("qwen-plus", "Qwen Plus", 0.4, 1.2, 0.08, 0.5),
        ModelPricingRate("qwen-flash", "Qwen Flash", 0.05, 0.4, 0.01, 0.0625),
        ModelPricingRate("qwen-turbo", "Qwen Turbo", 0.05, 0.2, null, null),
        ModelPricingRate("qwen3", "Qwen 3", 0.3, 1.2, null, null),

        // GLM (Z.AI / Zhipu)
        ModelPricingRate("glm-5.4", "GLM-5.4", 1.4, 4.4, 0.26, null),
        ModelPricingRate("glm-5.3-flashx", "GLM-5.3-FlashX", 0.37, 1.25, 0.075, null),
        ModelPricingRate("glm-5.3-flash", "GLM-5.3-Flash", 0.15, 0.5, 0.03, null),
        ModelPricingRate("glm-5.3", "GLM-5.3", 1.4, 4.4, 0.26, null),
        ModelPricingRate("glm-5.2", "GLM-5.2", 1.4, 4.4, 0.26, null),
        ModelPricingRate("glm-5.1", "GLM-5.1", 1.4, 4.4, 0.26, null),
        ModelPricingRate("glm-5v-turbo", "GLM-5V-Turbo", 1.2, 4.0, 0.24, null),
        ModelPricingRate("glm-5-turbo", "GLM-5-Turbo", 1.2, 4.0, 0.24, null),
        ModelPricingRate("glm-5", "GLM-5", 1.0, 3.2, 0.2, null),
        ModelPricingRate("glm-4.7-flashx", "GLM-4.7-FlashX", 0.07, 0.4, 0.01, null),
        ModelPricingRate("glm-4.7-flash", "GLM-4.7-Flash", 0.0, 0.0, 0.0, null),
        ModelPricingRate("glm-4.7", "GLM-4.7", 0.6, 2.2, 0.11, null),
        ModelPricingRate("glm-4.6v", "GLM-4.6V", 0.3, 0.9, 0.05, null),
        ModelPricingRate("glm-4.6", "GLM-4.6", 0.6, 2.2, 0.11, null),
        ModelPricingRate("glm-4.5-air", "GLM-4.5-Air", 0.2, 1.1, 0.03, null),
        ModelPricingRate("glm-4.5-flash", "GLM-4.5-Flash", 0.0, 0.0, 0.0, null),
        ModelPricingRate("glm-4.5", "GLM-4.5", 0.6, 2.2, 0.11, null),
        ModelPricingRate("glm-4-plus", "GLM-4 Plus", 0.7, 0.7, null, null),

        // Kimi (Moonshot)
        ModelPricingRate("kimi-k3.2-flash", "Kimi K3.2 Flash", 0.3, 1.2, 0.006, null),
        ModelPricingRate("kimi-k3.1-pro-highspeed", "Kimi K3.1 Pro Highspeed", 4.0, 20.0, 0.2, 4.0),
        ModelPricingRate("kimi-k3.1-pro", "Kimi K3.1 Pro", 2.0, 10.0, 0.2, 2.0),
        ModelPricingRate("kimi-k3", "Kimi K3", 3.0, 15.0, 0.3, 3.0),
        ModelPricingRate("kimi-k2.7-code-highspeed", "Kimi K2.7 Code Highspeed", 1.9, 8.0, 0.38, null),
        ModelPricingRate("kimi-k2.7-code", "Kimi K2.7 Code", 0.95, 4.0, 0.19, null),
        ModelPricingRate("kimi-k2.6", "Kimi K2.6", 0.95, 4.0, 0.16, null),
        ModelPricingRate("kimi-k2.5", "Kimi K2.5", 0.6, 3.0, 0.1, null),
        ModelPricingRate("kimi-k2", "Kimi K2", 0.6, 2.5, 0.15, null),

        // xAI Grok
        ModelPricingRate("grok-4.7", "Grok 4.7", 2.0, 6.0, 0.5, null),
        ModelPricingRate("grok-4.6", "Grok 4.6", 2.0, 6.0, 0.5, null),
        ModelPricingRate("grok-4.5", "Grok 4.5", 2.0, 6.0, 0.3, null),
        ModelPricingRate("grok-4.3", "Grok 4.3", 1.25, 2.5, 0.2, null),
        ModelPricingRate("grok-4.20", "Grok 4.20", 1.25, 2.5, 0.2, null),
        ModelPricingRate("grok-4.1-fast", "Grok 4.1 Fast", 0.2, 0.5, 0.05, null),
        ModelPricingRate("grok-4-fast", "Grok 4 Fast", 0.2, 0.5, 0.05, null),
        ModelPricingRate("grok-4", "Grok 4", 3.0, 15.0, 0.75, null),
        ModelPricingRate("grok-code-fast-1", "Grok Code Fast 1", 0.2, 1.5, 0.02, null),
        ModelPricingRate("grok-3-mini", "Grok 3 Mini", 0.3, 0.5, 0.075, null),
        ModelPricingRate("grok-3", "Grok 3", 3.0, 15.0, 0.75, null),

        // MiniMax
        ModelPricingRate("minimax-m4-highspeed", "MiniMax M4 Highspeed", 1.6, 6.2, 0.1, null),
        ModelPricingRate("minimax-m4", "MiniMax M4", 0.8, 3.1, 0.05, null),
        ModelPricingRate("minimax-m3.1-flash", "MiniMax M3.1 Flash", 0.15, 0.6, 0.015, null),
        ModelPricingRate("minimax-m3", "MiniMax M3", 0.3, 1.2, 0.06, null),
        ModelPricingRate("minimax-m2.7-highspeed", "MiniMax M2.7 Highspeed", 0.6, 2.4, 0.06, 0.375),
        ModelPricingRate("minimax-m2.7", "MiniMax M2.7", 0.3, 1.2, 0.06, 0.375),
        ModelPricingRate("minimax-m2.5-highspeed", "MiniMax M2.5 Highspeed", 0.6, 2.4, 0.03, 0.375),
        ModelPricingRate("minimax-m2.5", "MiniMax M2.5", 0.3, 1.2, 0.03, 0.375),
        ModelPricingRate("minimax-m2.1", "MiniMax M2.1", 0.3, 1.2, 0.03, 0.375),

        // Mistral
        ModelPricingRate("mistral-5-flash", "Mistral 5 Flash", 0.21, 0.6, 0.025, null),
        ModelPricingRate("mistral-5-nano", "Mistral 5 Nano", 0.105, 0.3, 0.0125, null),
        ModelPricingRate("mistral-large-4", "Mistral Large 4", 0.7, 2.1, 0.07, null),
        ModelPricingRate("mistral-large-latest", "Mistral Large", 0.7, 2.1, 0.07, null),
        ModelPricingRate("mistral-medium-latest", "Mistral Medium", 1.5, 7.5, 0.15, null),
        ModelPricingRate("mistral-small-latest", "Mistral Small", 0.15, 0.6, 0.015, null),
        ModelPricingRate("codestral", "Codestral", 0.3, 0.9, 0.03, null),

        // ByteDance Seed / StepFun
        ModelPricingRate("doubao-seed-2.2-turbo", "Doubao Seed 2.2 Turbo", 0.45, 2.24, 0.022, null),
        ModelPricingRate("doubao-seed-2.1-pro", "Doubao Seed 2.1 Pro", 0.89, 4.45, 0.18, null),
        ModelPricingRate("doubao-seed-2.1-turbo", "Doubao Seed 2.1 Turbo", 0.45, 2.23, 0.089, null),
        ModelPricingRate("doubao-seed-2.1-lite", "Doubao Seed 2.1 Lite", 0.12, 0.4, 0.024, null),
        ModelPricingRate("doubao-seed-2.0-pro", "Doubao Seed 2.0 Pro", 0.475, 2.375, 0.095, null),
        ModelPricingRate("doubao-seed-2.0-lite", "Doubao Seed 2.0 Lite", 0.089, 0.534, 0.018, null),
        ModelPricingRate("doubao-seed-2.0-mini", "Doubao Seed 2.0 Mini", 0.03, 0.297, 0.006, null),
        ModelPricingRate("step-5", "Step 5", 1.05, 3.0, 0.105, null),
        ModelPricingRate("step-3.7-flash", "Step 3.7 Flash", 0.2, 1.21, 0.04, null),
        ModelPricingRate("step-3.5-flash", "Step 3.5 Flash", 0.105, 0.314, 0.021, null)
    )

    fun normalizeModelKey(rawModel: String): String {
        val trimmed = rawModel.trim().lowercase()
        if (trimmed.isEmpty()) return ""
        var candidate = trimmed.replace(KNOWN_ROUTE_PREFIXES, "")
        val slash = candidate.lastIndexOf('/')
        if (slash >= 0 && slash < candidate.lastIndex) {
            candidate = candidate.substring(slash + 1)
        }
        return candidate
    }

    private fun candidateKeys(rawModel: String): List<String> {
        val raw = rawModel.trim().lowercase()
        val base = normalizeModelKey(rawModel)
        val result = LinkedHashSet<String>()
        fun add(value: String) {
            val clean = value.trim()
            if (clean.isNotEmpty()) result.add(clean)
        }
        add(raw)
        add(base)
        val withoutColon = base.replace(VARIANT_COLON_SUFFIX, "")
        add(withoutColon)
        val withoutDate = withoutColon.replace(DATE_OR_PREVIEW_SUFFIX, "")
        add(withoutDate)
        add(withoutDate.replace(CLAUDE_DOT_VERSION, "claude-$1-$2"))
        add(
            withoutDate
                .replace(GLM_DASH_VERSION, "glm-$1.$2")
                .replace(KIMI_DASH_VERSION, "kimi-k$1.$2")
                .replace(DEEPSEEK_DASH_VERSION, "deepseek-v$1.$2")
                .replace(SEED_DASH_VERSION, "seed-$1.$2")
        )
        return result.toList()
    }

    private fun matchesPrefixBoundary(candidate: String, key: String): Boolean {
        if (candidate == key) return true
        if (!candidate.startsWith(key)) return false
        val next = candidate[key.length]
        return next == '-' || next == '.' || next == ':' || next == '@'
    }

    fun resolve(
        modelName: String,
        customOverrides: List<ModelPricingOverride> = emptyList(),
        cloudCatalog: List<ModelPricingRate>? = null,
        isLocalFree: Boolean = false
    ): ResolvedModelPricing {
        val keys = candidateKeys(modelName)
        val overrideByKey = customOverrides.associateBy { it.modelKey.trim().lowercase() }

        for (key in keys) {
            val hit = overrideByKey[key]
            if (hit != null) {
                return ResolvedModelPricing(
                    source = PricingSource.CUSTOM,
                    matchedKey = hit.modelKey,
                    inputPer1M = hit.inputPer1M,
                    outputPer1M = hit.outputPer1M,
                    cacheReadPer1M = hit.cacheReadPer1M,
                    cacheWritePer1M = hit.cacheWritePer1M
                )
            }
        }

        if (isLocalFree) {
            return ResolvedModelPricing(
                source = PricingSource.FREE_LOCAL,
                matchedKey = null,
                inputPer1M = 0.0,
                outputPer1M = 0.0,
                cacheReadPer1M = 0.0,
                cacheWritePer1M = 0.0
            )
        }

        val effectiveCatalog = if (!cloudCatalog.isNullOrEmpty()) cloudCatalog else BUILTIN_RATES
        val catalogSource = if (!cloudCatalog.isNullOrEmpty()) {
            PricingSource.CLOUD_CATALOG
        } else {
            PricingSource.BUILTIN_CATALOG
        }
        val catalogByKey = effectiveCatalog.associateBy { it.modelKey.lowercase() }

        for (key in keys) {
            val exact = catalogByKey[key]
            if (exact != null) {
                return ResolvedModelPricing(
                    source = catalogSource,
                    matchedKey = exact.modelKey,
                    inputPer1M = exact.inputPer1M,
                    outputPer1M = exact.outputPer1M,
                    cacheReadPer1M = exact.cacheReadPer1M,
                    cacheWritePer1M = exact.cacheWritePer1M
                )
            }
        }

        var bestPrefix: ModelPricingRate? = null
        for (key in keys) {
            for (item in effectiveCatalog) {
                val itemKey = item.modelKey.lowercase()
                if (matchesPrefixBoundary(key, itemKey)) {
                    if (bestPrefix == null || itemKey.length > bestPrefix.modelKey.length) {
                        bestPrefix = item
                    }
                }
            }
        }
        if (bestPrefix != null) {
            return ResolvedModelPricing(
                source = catalogSource,
                matchedKey = bestPrefix.modelKey,
                inputPer1M = bestPrefix.inputPer1M,
                outputPer1M = bestPrefix.outputPer1M,
                cacheReadPer1M = bestPrefix.cacheReadPer1M,
                cacheWritePer1M = bestPrefix.cacheWritePer1M
            )
        }

        return ResolvedModelPricing(
            source = PricingSource.UNPRICED,
            matchedKey = null,
            inputPer1M = null,
            outputPer1M = null,
            cacheReadPer1M = null,
            cacheWritePer1M = null
        )
    }

    fun computeCostUsd(
        inputTokens: Long,
        outputTokens: Long,
        cacheReadTokens: Long,
        cacheWriteTokens: Long,
        pricing: ResolvedModelPricing
    ): Double? {
        if (pricing.source == PricingSource.UNPRICED || pricing.inputPer1M == null || pricing.outputPer1M == null) {
            return null
        }
        if (pricing.source == PricingSource.FREE_LOCAL) return 0.0
        val safeInput = max(0L, inputTokens)
        val safeOutput = max(0L, outputTokens)
        val safeCacheRead = max(0L, min(safeInput, cacheReadTokens))
        val safeCacheWrite = max(0L, min(safeInput - safeCacheRead, cacheWriteTokens))
        val uncachedInput = max(0L, safeInput - safeCacheRead - safeCacheWrite)

        val effCacheRead = pricing.cacheReadPer1M ?: pricing.inputPer1M
        val effCacheWrite = pricing.cacheWritePer1M ?: pricing.inputPer1M

        val usd = (
            uncachedInput * pricing.inputPer1M +
                safeCacheRead * effCacheRead +
                safeCacheWrite * effCacheWrite +
                safeOutput * pricing.outputPer1M
            ) / 1_000_000.0
        return if (usd.isFinite()) usd else 0.0
    }

    fun roundUsd(value: Double): Double = round(value * 1_000_000.0) / 1_000_000.0
}
