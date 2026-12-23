package cn.nabr.chatwithchat.debug

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.foundation.lazy.LazyListState
import cn.nabr.chatwithchat.presentation.ui.chat.StreamingRenderDebugConfig
import cn.nabr.chatwithchat.presentation.ui.chat.StreamingRenderMetricsObserver
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val BenchJson = Json { prettyPrint = true }

@Serializable
internal data class StreamingBenchReport(
    val tag: String,
    val scenarioId: String,
    val revealMode: String,
    val darkTheme: Boolean,
    val refreshRateHz: Float,
    val frameBudgetMs: Float,
    val totalFrames: Int,
    val jankFrames: Int,
    val jankPercent: Float,
    val frameP50Ms: Float,
    val frameP90Ms: Float,
    val frameP95Ms: Float,
    val frameP99Ms: Float,
    val uiDurationP95Ms: Float,
    val drawDurationP95Ms: Float,
    val layoutMeasureP95Ms: Float,
    val scrollSampleFrames: Int,
    val maxSingleFrameScrollPx: Float,
    val velocityJumpCount: Int,
    val reverseScrollCount: Int,
    val maxRemainingBottomGapPx: Float,
    val composerPaddingChanges: Int,
    val postCompletionExtraScrolls: Int,
    val postCompletionMaxJumpPx: Float,
    val maxReadingAnchorDriftPx: Float,
    val markdownParseCount: Int,
    val markdownParseTotalMs: Float,
    val committedBlockRecomposeCount: Int,
    val blurDrawFrames: Int,
    val pureFadeDrawFrames: Int,
    val streamDurationMs: Long,
    val settleDurationMs: Long
)

internal class StreamingReplayTelemetry(
    private val tag: String,
    private val scenarioId: String,
    private val revealMode: String,
    private val darkTheme: Boolean,
    private val refreshRateHz: Float
) {
    private val frameBudgetMs = 1_000f / refreshRateHz.coerceAtLeast(30f)
    private val totalDurationsMs = mutableListOf<Float>()
    private val uiDurationsMs = mutableListOf<Float>()
    private val drawDurationsMs = mutableListOf<Float>()
    private val layoutMeasureDurationsMs = mutableListOf<Float>()
    private var jankCount = 0

    private val lock = Any()
    private var handlerThread: HandlerThread? = null
    private var listener: Window.OnFrameMetricsAvailableListener? = null
    private var attachedWindow: Window? = null

    private var scrollSampleFrames = 0
    private var prevBottomEdge: Float? = null
    private var prevScrollDeltaPx = 0f
    private var maxSingleFrameScrollPx = 0f
    private var velocityJumpCount = 0
    private var reverseScrollCount = 0
    private var maxRemainingBottomGapPx = 0f
    private var lastComposerPaddingPx = -1
    private var composerPaddingChanges = 0

    private var streamStartedAtMs = 0L
    private var streamCompletedAtMs = 0L
    private var postCompletionExtraScrolls = 0
    private var postCompletionMaxJumpPx = 0f

    private var readingAnchorKey: Any? = null
    private var readingAnchorInitialOffset: Int? = null
    private var maxReadingAnchorDriftPx = 0f

    private var markdownParseCount = 0
    private var markdownParseTotalNanos = 0L
    private val seenCommittedBlocks = mutableSetOf<Int>()
    private var committedBlockRecomposeCount = 0
    private var blurDrawFrames = 0
    private var pureFadeDrawFrames = 0

    private val metricsObserver = object : StreamingRenderMetricsObserver {
        override fun onMarkdownParse(durationNanos: Long, blockLength: Int, isPending: Boolean) {
            synchronized(lock) {
                markdownParseCount++
                markdownParseTotalNanos += durationNanos
            }
        }

        override fun onCommittedBlockComposed(blockId: Int) {
            synchronized(lock) {
                if (!seenCommittedBlocks.add(blockId)) {
                    committedBlockRecomposeCount++
                }
            }
        }

        override fun onRevealDraw(activeGraphemes: Int, bucketCount: Int, usedBlurLayer: Boolean, activeBoundsAreaPx: Float) {
            synchronized(lock) {
                if (usedBlurLayer) blurDrawFrames++ else pureFadeDrawFrames++
            }
        }
    }

    fun start(window: Window) {
        streamStartedAtMs = System.currentTimeMillis()
        StreamingRenderDebugConfig.metricsObserver = metricsObserver
        val thread = HandlerThread("StreamingBenchFrameMetrics").apply { start() }
        handlerThread = thread
        val frameListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val totalMs = metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000f
            if (totalMs <= 0f || totalMs > 5_000f) return@OnFrameMetricsAvailableListener
            val layoutMs = metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) / 1_000_000f
            val drawMs = metrics.getMetric(FrameMetrics.DRAW_DURATION) / 1_000_000f
            val uiMs = (
                metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) +
                    metrics.getMetric(FrameMetrics.ANIMATION_DURATION) +
                    metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) +
                    metrics.getMetric(FrameMetrics.DRAW_DURATION)
                ) / 1_000_000f
            synchronized(lock) {
                totalDurationsMs += totalMs
                uiDurationsMs += uiMs
                drawDurationsMs += drawMs
                layoutMeasureDurationsMs += layoutMs
                if (totalMs > frameBudgetMs) jankCount++
            }
        }
        listener = frameListener
        attachedWindow = window
        window.addOnFrameMetricsAvailableListener(frameListener, Handler(thread.looper))
    }

    fun markStreamCompleted() {
        if (streamCompletedAtMs == 0L) {
            streamCompletedAtMs = System.currentTimeMillis()
        }
    }

    fun startReadingAnchorTracking(listState: LazyListState) {
        val first = listState.layoutInfo.visibleItemsInfo.firstOrNull() ?: return
        readingAnchorKey = first.key
        readingAnchorInitialOffset = first.offset
    }

    fun recordFrame(listState: LazyListState, isStreaming: Boolean, isUserReadingHistory: Boolean) {
        val layoutInfo = listState.layoutInfo
        val visible = layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return
        scrollSampleFrames++

        val afterPadding = layoutInfo.afterContentPadding
        if (lastComposerPaddingPx >= 0 && afterPadding != lastComposerPaddingPx) {
            composerPaddingChanges++
        }
        lastComposerPaddingPx = afterPadding

        if (isUserReadingHistory) {
            val anchorKey = readingAnchorKey
            val initialOffset = readingAnchorInitialOffset
            if (anchorKey != null && initialOffset != null) {
                val current = visible.firstOrNull { it.key == anchorKey }
                if (current != null) {
                    val drift = abs(current.offset - initialOffset).toFloat()
                    if (drift > maxReadingAnchorDriftPx) maxReadingAnchorDriftPx = drift
                } else {
                    maxReadingAnchorDriftPx = maxOf(maxReadingAnchorDriftPx, 999f)
                }
            }
            return
        }

        val contentEnd = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
        val lastIndex = layoutInfo.totalItemsCount - 1
        val lastVisible = visible.last()
        val gap = if (lastVisible.index == lastIndex) {
            (lastVisible.offset + lastVisible.size - contentEnd).coerceAtLeast(0).toFloat()
        } else if (lastVisible.index == lastIndex - 1) {
            (lastVisible.offset + lastVisible.size - contentEnd).coerceAtLeast(0).toFloat()
        } else {
            (lastVisible.offset + lastVisible.size - contentEnd).coerceAtLeast(0).toFloat() +
                (lastIndex - 1 - lastVisible.index) * 400f
        }
        if (gap > maxRemainingBottomGapPx) maxRemainingBottomGapPx = gap

        // Measure actual viewport scroll displacement using the first visible item's offset
        // relative to its previous offset (when same item key stays visible)
        val firstVisible = visible.first()
        val bottomEdge = firstVisible.offset.toFloat() - firstVisible.index * 10_000f
        val prev = prevBottomEdge
        prevBottomEdge = bottomEdge
        if (prev != null) {
            // Positive delta means content moved UP (scrolling forward toward bottom)
            val delta = prev - bottomEdge
            if (abs(delta) < 5_000f) { // ignore index wrap
                val absDelta = abs(delta)
                if (absDelta > maxSingleFrameScrollPx) maxSingleFrameScrollPx = absDelta
                if (delta < -1.5f) {
                    reverseScrollCount++
                }
                if (abs(delta - prevScrollDeltaPx) > 48f && absDelta > 48f) {
                    velocityJumpCount++
                }
                if (!isStreaming && streamCompletedAtMs > 0L && System.currentTimeMillis() - streamCompletedAtMs > 350L && absDelta > 4f) {
                    postCompletionExtraScrolls++
                    if (absDelta > postCompletionMaxJumpPx) postCompletionMaxJumpPx = absDelta
                }
                prevScrollDeltaPx = delta
            }
        }
    }

    fun finishAndSave(context: Context): StreamingBenchReport {
        if (StreamingRenderDebugConfig.metricsObserver === metricsObserver) {
            StreamingRenderDebugConfig.metricsObserver = null
        }
        attachedWindow?.let { window ->
            listener?.let { runCatching { window.removeOnFrameMetricsAvailableListener(it) } }
        }
        handlerThread?.quitSafely()
        handlerThread = null

        val now = System.currentTimeMillis()
        val report = synchronized(lock) {
            val total = totalDurationsMs.size
            StreamingBenchReport(
                tag = tag,
                scenarioId = scenarioId,
                revealMode = revealMode,
                darkTheme = darkTheme,
                refreshRateHz = refreshRateHz,
                frameBudgetMs = frameBudgetMs,
                totalFrames = total,
                jankFrames = jankCount,
                jankPercent = if (total > 0) ((jankCount * 10000f / total).roundToInt() / 100f) else 0f,
                frameP50Ms = percentile(totalDurationsMs, 50),
                frameP90Ms = percentile(totalDurationsMs, 90),
                frameP95Ms = percentile(totalDurationsMs, 95),
                frameP99Ms = percentile(totalDurationsMs, 99),
                uiDurationP95Ms = percentile(uiDurationsMs, 95),
                drawDurationP95Ms = percentile(drawDurationsMs, 95),
                layoutMeasureP95Ms = percentile(layoutMeasureDurationsMs, 95),
                scrollSampleFrames = scrollSampleFrames,
                maxSingleFrameScrollPx = (maxSingleFrameScrollPx * 10f).roundToInt() / 10f,
                velocityJumpCount = velocityJumpCount,
                reverseScrollCount = reverseScrollCount,
                maxRemainingBottomGapPx = (maxRemainingBottomGapPx * 10f).roundToInt() / 10f,
                composerPaddingChanges = composerPaddingChanges,
                postCompletionExtraScrolls = postCompletionExtraScrolls,
                postCompletionMaxJumpPx = (postCompletionMaxJumpPx * 10f).roundToInt() / 10f,
                maxReadingAnchorDriftPx = (maxReadingAnchorDriftPx * 10f).roundToInt() / 10f,
                markdownParseCount = markdownParseCount,
                markdownParseTotalMs = ((markdownParseTotalNanos / 10_000L).toFloat() / 100f),
                committedBlockRecomposeCount = committedBlockRecomposeCount,
                blurDrawFrames = blurDrawFrames,
                pureFadeDrawFrames = pureFadeDrawFrames,
                streamDurationMs = if (streamCompletedAtMs > 0L) streamCompletedAtMs - streamStartedAtMs else now - streamStartedAtMs,
                settleDurationMs = if (streamCompletedAtMs > 0L) now - streamCompletedAtMs else 0L
            )
        }

        val json = BenchJson.encodeToString(report)
        val dir = File(context.getExternalFilesDir(null), "streaming_bench").apply { mkdirs() }
        val file = File(dir, "${tag}_${scenarioId}.json")
        file.writeText(json)
        Log.i(
            "StreamingBench",
            "STREAMING_BENCH_DONE tag=$tag scenario=$scenarioId mode=$revealMode frames=${report.totalFrames} " +
                "jank=${report.jankPercent}% p50=${report.frameP50Ms}ms p95=${report.frameP95Ms}ms p99=${report.frameP99Ms}ms " +
                "maxJumpPx=${report.maxSingleFrameScrollPx} velJumps=${report.velocityJumpCount} revScroll=${report.reverseScrollCount} " +
                "postScrolls=${report.postCompletionExtraScrolls} padChanges=${report.composerPaddingChanges} " +
                "anchorDrift=${report.maxReadingAnchorDriftPx} mdParses=${report.markdownParseCount} " +
                "histRecompose=${report.committedBlockRecomposeCount} blurDraws=${report.blurDrawFrames} file=${file.absolutePath}"
        )
        return report
    }

    private fun percentile(values: List<Float>, p: Int): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val index = ((p / 100.0) * (sorted.size - 1)).roundToInt().coerceIn(0, sorted.lastIndex)
        return (sorted[index] * 100f).roundToInt() / 100f
    }
}
