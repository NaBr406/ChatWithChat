package cn.nabr.chatwithchat.presentation.ui.chat

/**
 * Internal rendering candidate switch for streaming character reveal.
 * Not exposed as a user-facing preference; controlled via internal defaults or debug harness.
 */
internal enum class StreamingRevealMode {
    /** Candidate A: Per-grapheme continuous opacity fade-in. */
    PURE_FADE,

    /** Candidate B: Per-grapheme opacity fade-in combined with subtle localized blur-in. */
    BLUR_FADE
}

internal data class StreamingRevealTuning(
    val answerFadeDurationMs: Long = 210L,
    val thinkingFadeDurationMs: Long = 160L,
    val baseCharStaggerMs: Float = 16f,
    val thinkingCharStaggerMs: Float = 12f,
    val minCharStaggerMs: Float = 2.5f,
    val maxBacklogBudgetMs: Long = 280L,
    val blurRadiusDp: Float = 0.85f,
    val markdownCommitMinIntervalMs: Long = 16L,
    val markdownCommitMaxIntervalMs: Long = 44L,
    val markdownCommitTailScaleChars: Int = 480,
    val defaultMode: StreamingRevealMode = StreamingRevealMode.BLUR_FADE
)

internal interface StreamingRenderMetricsObserver {
    fun onMarkdownParse(durationNanos: Long, blockLength: Int, isPending: Boolean) {}
    fun onCommittedBlockComposed(blockId: Int) {}
    fun onRevealDraw(activeGraphemes: Int, bucketCount: Int, usedBlurLayer: Boolean, activeBoundsAreaPx: Float) {}
    fun onScrollControllerStep(state: String, gapPx: Float, appliedDeltaPx: Float, velocityPxPerMs: Float) {}
}

internal object StreamingRenderDebugConfig {
    @Volatile
    var tuning: StreamingRevealTuning = StreamingRevealTuning()

    @Volatile
    var revealModeOverride: StreamingRevealMode? = null

    @Volatile
    var metricsObserver: StreamingRenderMetricsObserver? = null

    fun activeRevealMode(): StreamingRevealMode = revealModeOverride ?: tuning.defaultMode
}
