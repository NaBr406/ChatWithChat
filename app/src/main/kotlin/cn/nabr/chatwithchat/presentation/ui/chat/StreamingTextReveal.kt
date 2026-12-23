package cn.nabr.chatwithchat.presentation.ui.chat

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.Context
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import java.util.regex.Pattern
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

internal const val STREAMING_REVEAL_DURATION_MILLIS = 210L
internal const val STREAMING_THINKING_REVEAL_DURATION_MILLIS = 160L
private const val REVEAL_BUCKET_QUANTUM_MS = 10L
private const val GRAPHEME_SCAN_LOOKBEHIND = 32
private const val BLUR_FADE_CUTOFF_PROGRESS = 0.85f

internal val STREAMING_REVEAL_EASING = CubicBezierEasing(0.33f, 0f, 0.67f, 1f)

/**
 * Shared wall-clock timeline that serializes per-grapheme birth timestamps across blocks
 * and streaming commits while bounding backlog so high-speed streams compress stagger
 * cleanly instead of accumulating invisible queues or raising initial opacity.
 */
internal class StreamingRevealTimeline(
    private val maxBacklogMs: Long = StreamingRenderDebugConfig.tuning.maxBacklogBudgetMs,
    private val minStaggerMs: Float = StreamingRenderDebugConfig.tuning.minCharStaggerMs
) {
    private var nextBirthMs: Long = 0L

    fun reset(nowMs: Long = 0L) {
        nextBirthMs = nowMs
    }

    /**
     * Schedules [graphemeCount] consecutive graphemes with monotonic birth timestamps.
     * Every grapheme receives its own independent start time; under high throughput, stagger
     * compresses dynamically to fit [maxBacklogMs] down to [minStaggerMs].
     */
    fun schedule(
        graphemeCount: Int,
        baseStaggerMs: Float,
        nowMs: Long
    ): LongArray {
        if (graphemeCount <= 0) return LongArray(0)
        val clampedBudget = maxBacklogMs.coerceAtLeast(16L)
        val idealStep = baseStaggerMs.coerceAtLeast(0f)
        val effectiveMinStep = if (idealStep == 0f) 0f else min(idealStep, minStaggerMs)

        val startAt = max(nextBirthMs, nowMs).coerceAtMost(nowMs + clampedBudget)
        val budgetEnd = nowMs + clampedBudget
        val idealLast = startAt + ((graphemeCount - 1) * idealStep).toLong()

        val step = if (graphemeCount > 1 && idealLast > budgetEnd) {
            if (startAt < budgetEnd) {
                ((budgetEnd - startAt).toFloat() / (graphemeCount - 1)).coerceAtLeast(effectiveMinStep)
            } else {
                effectiveMinStep
            }
        } else {
            idealStep
        }

        val births = LongArray(graphemeCount) { idx ->
            startAt + (idx * step).toLong()
        }
        nextBirthMs = startAt + (graphemeCount * step).toLong()
        return births
    }
}

internal data class StreamingRevealBucket(
    val start: Int,
    val end: Int,
    val birthMs: Long,
    val durationMs: Long
)

private val graphemePattern = Pattern.compile("\\X")

private fun alwaysStartsGraphemeCluster(char: Char): Boolean =
    (char < '\u0080' && char != '\n' && char != '\r') ||
        char in '\u3000'..'\u9FFF' ||
        char in '\uFF00'..'\uFFEF'

private fun isSimpleStandaloneChar(char: Char): Boolean =
    (char in '\u0020'..'\u007E') ||
        char in '\u3000'..'\u9FFF' ||
        char in '\uFF00'..'\uFFEF'

private fun canExtendPreviousCluster(char: Char): Boolean {
    if (isSimpleStandaloneChar(char)) return false
    if (char == '\u200D' || char == '\uFE0F' || char == '\uFE0E' || char == '\n') return true
    if (Character.isLowSurrogate(char)) return true
    val type = Character.getType(char)
    return type == Character.NON_SPACING_MARK.toInt() ||
        type == Character.COMBINING_SPACING_MARK.toInt() ||
        type == Character.ENCLOSING_MARK.toInt() ||
        type == Character.FORMAT.toInt()
}

/**
 * Returns the UTF-16 start offsets of every Unicode extended grapheme cluster in [text],
 * plus a sentinel final entry equal to `text.length` (so array length is `graphemeCount + 1`).
 */
internal fun graphemeClusterBoundaries(text: String): IntArray {
    val len = text.length
    if (len == 0) return intArrayOf(0)

    // Fast path: check if entire string is simple BMP chars with no combining/surrogate/ZWJ/CRLF.
    var allSimple = true
    for (i in 0 until len) {
        val c = text[i]
        if (!isSimpleStandaloneChar(c) && c != '\n' && c != '\t') {
            allSimple = false
            break
        }
    }
    if (allSimple) {
        return IntArray(len + 1) { it }
    }

    val starts = IntArray(len + 1)
    var count = 0
    val matcher = graphemePattern.matcher(text)
    while (matcher.find()) {
        starts[count++] = matcher.start()
    }
    starts[count++] = len
    return if (count == starts.size) starts else starts.copyOf(count)
}

/** Snaps [requestedEnd] forward (never splitting) to a valid Unicode grapheme cluster boundary. */
internal fun snapToGraphemeBoundary(text: String, requestedEnd: Int): Int {
    val len = text.length
    if (requestedEnd <= 0) return 0
    if (requestedEnd >= len) return len

    // Fast path: if both sides are simple standalone BMP chars, boundary is exact.
    if (isSimpleStandaloneChar(text[requestedEnd - 1]) && isSimpleStandaloneChar(text[requestedEnd])) {
        return requestedEnd
    }

    val scanStart = graphemeScanStart(text, requestedEnd)
    val matcher = graphemePattern.matcher(text).region(scanStart, len)
    while (matcher.find()) {
        if (matcher.start() >= requestedEnd) return matcher.start()
        if (matcher.end() >= requestedEnd) return matcher.end()
    }
    return len
}

private fun graphemeMatcherNear(text: String, appendedAt: Int): java.util.regex.Matcher =
    graphemePattern.matcher(text).region(graphemeScanStart(text, appendedAt), text.length)

private fun graphemeScanStart(text: String, appendedAt: Int): Int {
    var index = (appendedAt - GRAPHEME_SCAN_LOOKBEHIND).coerceAtMost(text.length - 1)
    if (index <= 0) return 0
    val limit = (index - GRAPHEME_SCAN_LOOKBEHIND).coerceAtLeast(0)
    while (index > limit) {
        if (alwaysStartsGraphemeCluster(text[index])) return index
        index--
    }
    return 0
}

internal fun streamingRevealStart(text: String, appendedAt: Int): Int {
    if (appendedAt <= 0) return 0
    if (appendedAt >= text.length) return text.length
    val matcher = graphemeMatcherNear(text, appendedAt)
    while (matcher.find()) {
        if (matcher.start() >= appendedAt) return matcher.start()
        if (matcher.end() > appendedAt) return matcher.end()
    }
    return text.length
}

/**
 * Tracks per-grapheme birth timestamps across an entire message (or thinking/answer section),
 * independently of Markdown syntax rewrites and Compose node lifetimes.
 *
 * Uses a single shared wall-clock [timeline] and a single [frameClockMs] state so animation frames
 * never trigger recomposition or spawn per-leaf coroutines.
 */
internal class StreamingRevealSession(
    private val fadeDurationMs: Long = StreamingRenderDebugConfig.tuning.answerFadeDurationMs,
    private val baseStaggerMs: Float = StreamingRenderDebugConfig.tuning.baseCharStaggerMs,
    internal val timeline: StreamingRevealTimeline = StreamingRevealTimeline()
) {
    private class LeafState(
        val text: String,
        val boundaries: IntArray,
        val births: LongArray,
        val sourceStart: Int,
        val sourceEnd: Int
    ) {
        val graphemeCount: Int get() = births.size
    }

    private data class CompletedAppend(val start: Int, val receivedAt: Long)

    private var source: String? = null
    private var initialLength = 0
    private var completedAppend: CompletedAppend? = null
    private val leaves = mutableMapOf<Any, LeafState>()
    private val leavesBySourceStart = mutableMapOf<Int, LeafState>()

    var appendStart: Int = 0
        private set
    var isStreaming: Boolean = false
        private set
    var latestRevealEndMs: Long = 0L
        private set

    internal val frameClockMs = mutableLongStateOf(0L)
    internal val animationRevision = mutableIntStateOf(0)

    fun hasActiveAnimations(nowMs: Long): Boolean = latestRevealEndMs > nowMs

    fun forceSettle(nowMs: Long) {
        latestRevealEndMs = 0L
        timeline.reset(nowMs)
        leaves.replaceAll { _, state ->
            LeafState(
                text = state.text,
                boundaries = state.boundaries,
                births = LongArray(state.births.size) { 0L },
                sourceStart = state.sourceStart,
                sourceEnd = state.sourceEnd
            )
        }
        leavesBySourceStart.clear()
        frameClockMs.longValue = nowMs
        animationRevision.intValue++
    }

    fun updateSource(text: String, streaming: Boolean, now: Long = monotonicMillis()) {
        val previous = source
        if (previous == null || !text.startsWith(previous)) {
            leaves.clear()
            leavesBySourceStart.clear()
            initialLength = text.length
            appendStart = text.length
            completedAppend = null
            latestRevealEndMs = 0L
            timeline.reset(now)
        } else if (text != previous) {
            appendStart = previous.length
            completedAppend = if (isStreaming && !streaming) CompletedAppend(appendStart, now) else null
        }
        if (streaming) completedAppend = null
        source = text
        isStreaming = streaming
    }

    /**
     * Observes a rendered text leaf and returns the currently active (still-fading) grapheme
     * buckets. Completed characters return nothing and incur zero draw overhead.
     */
    fun observe(
        key: Any,
        text: String,
        sourceStart: Int,
        now: Long,
        newLeafBaseline: Int? = null,
        windowPrefixLength: Int = 0
    ): List<StreamingRevealBucket> {
        val previous = leaves[key] ?: leavesBySourceStart[sourceStart]?.takeIf {
            // Handoff when a pending tail block is promoted to a committed block at the same sourceStart
            it.sourceStart == sourceStart
        }
        val finalAppend = completedAppend?.takeIf { now - it.receivedAt < fadeDurationMs + 120L }
        val canReveal = isStreaming || finalAppend != null
        val sourceEnd = sourceStart + text.length - windowPrefixLength

        val nextState = when {
            previous != null && previous.text == text && (windowPrefixLength == 0 || previous.sourceEnd == sourceEnd) -> {
                previous
            }
            previous == null -> {
                buildInitialLeafState(
                    text = text,
                    sourceStart = sourceStart,
                    sourceEnd = sourceEnd,
                    now = now,
                    canReveal = canReveal,
                    newLeafBaseline = newLeafBaseline,
                    finalAppend = finalAppend,
                    windowPrefixLength = windowPrefixLength
                )
            }
            text.startsWith(previous.text) && (windowPrefixLength == 0 || text.length > previous.text.length) -> {
                buildAppendedLeafState(
                    previous = previous,
                    text = text,
                    sourceStart = sourceStart,
                    sourceEnd = sourceEnd,
                    now = now,
                    canReveal = canReveal
                )
            }
            else -> {
                buildRewrittenOrShiftedLeafState(
                    previous = previous,
                    text = text,
                    sourceStart = sourceStart,
                    sourceEnd = sourceEnd,
                    now = now,
                    canReveal = canReveal,
                    windowPrefixLength = windowPrefixLength
                )
            }
        }

        leaves[key] = nextState
        if (sourceStart >= 0) {
            leavesBySourceStart[sourceStart] = nextState
        }

        val buckets = activeBucketsFor(nextState, now)
        if (buckets.isNotEmpty()) {
            val endAt = buckets.maxOf { it.birthMs + it.durationMs }
            if (endAt > latestRevealEndMs) {
                latestRevealEndMs = endAt
                animationRevision.intValue++
            }
        }
        return buckets
    }

    private fun buildInitialLeafState(
        text: String,
        sourceStart: Int,
        sourceEnd: Int,
        now: Long,
        canReveal: Boolean,
        newLeafBaseline: Int?,
        finalAppend: CompletedAppend?,
        windowPrefixLength: Int
    ): LeafState {
        val boundaries = graphemeClusterBoundaries(text)
        val count = boundaries.size - 1
        if (!canReveal || count == 0) {
            return LeafState(text, boundaries, LongArray(count) { 0L }, sourceStart, sourceEnd)
        }

        val baseline = maxOf(newLeafBaseline ?: initialLength, finalAppend?.start ?: 0)
        val raw = source.orEmpty()
        val revealCharStart = when {
            sourceStart >= baseline -> windowPrefixLength
            sourceStart >= 0 && raw.startsWith(text.drop(windowPrefixLength), sourceStart) -> {
                streamingRevealStart(
                    text,
                    (baseline - sourceStart + windowPrefixLength).coerceIn(windowPrefixLength, text.length)
                )
            }
            else -> text.length
        }

        val firstAnimatedGrapheme = firstGraphemeAtOrAfter(boundaries, revealCharStart)
        val births = LongArray(count) { 0L }
        val newCount = count - firstAnimatedGrapheme
        if (newCount > 0) {
            val scheduled = timeline.schedule(newCount, baseStaggerMs, now)
            scheduled.copyInto(births, destinationOffset = firstAnimatedGrapheme)
        }
        return LeafState(text, boundaries, births, sourceStart, sourceEnd)
    }

    private fun buildAppendedLeafState(
        previous: LeafState,
        text: String,
        sourceStart: Int,
        sourceEnd: Int,
        now: Long,
        canReveal: Boolean
    ): LeafState {
        val boundaries = graphemeClusterBoundaries(text)
        val count = boundaries.size - 1
        val births = LongArray(count) { 0L }

        val prevLen = previous.text.length
        val prevCount = previous.graphemeCount
        // Copy births of all untouched previous graphemes. If the very last previous grapheme
        // was extended (e.g., ZWJ emoji or combining mark), keep it settled/clear so it doesn't flash.
        var preserved = 0
        while (preserved < prevCount && preserved < count && boundaries[preserved + 1] <= prevLen) {
            births[preserved] = previous.births[preserved]
            preserved++
        }
        // If an existing grapheme spanned across prevLen (extended cluster), mark it settled (0L).
        var firstNew = preserved
        if (firstNew < count && boundaries[firstNew] < prevLen && boundaries[firstNew + 1] > prevLen) {
            births[firstNew] = 0L
            firstNew++
        }

        val newCount = count - firstNew
        if (canReveal && newCount > 0) {
            val scheduled = timeline.schedule(newCount, baseStaggerMs, now)
            scheduled.copyInto(births, destinationOffset = firstNew)
        }
        return LeafState(text, boundaries, births, sourceStart, sourceEnd)
    }

    private fun buildRewrittenOrShiftedLeafState(
        previous: LeafState,
        text: String,
        sourceStart: Int,
        sourceEnd: Int,
        now: Long,
        canReveal: Boolean,
        windowPrefixLength: Int
    ): LeafState {
        val boundaries = graphemeClusterBoundaries(text)
        val count = boundaries.size - 1
        val births = LongArray(count) { 0L }

        // Sliding thinking preview window (prefix "…\n" shifted forward)
        if (
            canReveal &&
            windowPrefixLength > 0 &&
            source.orEmpty().startsWith(text.drop(windowPrefixLength), sourceStart)
        ) {
            val deltaChars = (sourceEnd - previous.sourceEnd).coerceAtLeast(0)
            val revealCharStart = streamingRevealStart(
                text,
                (text.length - deltaChars).coerceIn(windowPrefixLength, text.length)
            )
            val firstNew = firstGraphemeAtOrAfter(boundaries, revealCharStart)
            // Shift surviving births from the previous window for continuity
            val shift = (previous.sourceEnd - sourceEnd).let { -it }
            if (shift > 0 && previous.graphemeCount > 0) {
                val prevBodyStart = firstGraphemeAtOrAfter(previous.boundaries, windowPrefixLength)
                val currBodyStart = firstGraphemeAtOrAfter(boundaries, windowPrefixLength)
                for (i in currBodyStart until firstNew) {
                    val srcIdx = prevBodyStart + (i - currBodyStart) + (previous.graphemeCount - prevBodyStart - (firstNew - currBodyStart))
                    if (srcIdx in previous.births.indices) {
                        births[i] = previous.births[srcIdx]
                    }
                }
            }
            val newCount = count - firstNew
            if (newCount > 0) {
                val scheduled = timeline.schedule(newCount, baseStaggerMs, now)
                scheduled.copyInto(births, destinationOffset = firstNew)
            }
            return LeafState(text, boundaries, births, sourceStart, sourceEnd)
        }

        // Markdown formatting rewrite (e.g., "**word" -> "word", "[label](url" -> "label", "# title" -> "title").
        // Preserve birth timestamps for every previously visible grapheme so in-flight animations
        // continue smoothly without popping to 100%, and settled characters never replay!
        val matched = alignPreviousBirths(previous, text, boundaries, births)
        if (canReveal && matched < count) {
            val prevHadSyntaxClose = text.length < previous.text.length ||
                (matched > 0 && matched < count)
            if (prevHadSyntaxClose && sourceEnd > previous.sourceEnd) {
                val newCount = count - matched
                val scheduled = timeline.schedule(newCount, baseStaggerMs, now)
                scheduled.copyInto(births, destinationOffset = matched)
            }
        }
        return LeafState(text, boundaries, births, sourceStart, sourceEnd)
    }

    /**
     * Aligns graphemes of [text] against [previous] in order (skipping removed Markdown syntax
     * markers like `*`, `_`, `` ` ``, `#`, `[`, `]`, `(` in [previous]) and copies each matched
     * grapheme's original birth timestamp into [outBirths]. Returns the index of the first
     * unmatched trailing grapheme.
     */
    private fun alignPreviousBirths(
        previous: LeafState,
        text: String,
        boundaries: IntArray,
        outBirths: LongArray
    ): Int {
        val prevText = previous.text
        val prevBounds = previous.boundaries
        val prevCount = previous.graphemeCount
        val currCount = outBirths.size
        var prevIdx = 0
        var currIdx = 0

        while (currIdx < currCount && prevIdx < prevCount) {
            val cStart = boundaries[currIdx]
            val cEnd = boundaries[currIdx + 1]
            val cLen = cEnd - cStart

            // Try direct match first; if not matched, scan a small lookahead window in previous
            // to skip over stripped Markdown syntax markers (e.g. "**", "~~", "[", "](url)").
            var foundPrev = -1
            val searchLimit = min(prevCount, prevIdx + 16)
            for (probe in prevIdx until searchLimit) {
                val pStart = prevBounds[probe]
                val pEnd = prevBounds[probe + 1]
                if (pEnd - pStart == cLen && text.regionMatches(cStart, prevText, pStart, cLen)) {
                    foundPrev = probe
                    break
                }
            }
            if (foundPrev >= 0) {
                outBirths[currIdx] = previous.births[foundPrev]
                prevIdx = foundPrev + 1
                currIdx++
            } else {
                break
            }
        }
        return currIdx
    }

    private fun firstGraphemeAtOrAfter(boundaries: IntArray, charIndex: Int): Int {
        val count = boundaries.size - 1
        var lo = 0
        var hi = count
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (boundaries[mid] < charIndex) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun activeBucketsFor(state: LeafState, now: Long): List<StreamingRevealBucket> {
        val count = state.graphemeCount
        if (count == 0) return emptyList()

        val result = ArrayList<StreamingRevealBucket>(12)
        var bucketStartChar = -1
        var bucketEndChar = -1
        var bucketBirthMs = 0L
        var bucketQuantum = Long.MIN_VALUE

        for (i in 0 until count) {
            val birth = state.births[i]
            if (birth == 0L || now - birth >= fadeDurationMs) {
                // Already settled; flush any open bucket
                if (bucketStartChar >= 0) {
                    result += StreamingRevealBucket(bucketStartChar, bucketEndChar, bucketBirthMs, fadeDurationMs)
                    bucketStartChar = -1
                    bucketQuantum = Long.MIN_VALUE
                }
                continue
            }
            val q = birth / REVEAL_BUCKET_QUANTUM_MS
            val gStart = state.boundaries[i]
            val gEnd = state.boundaries[i + 1]
            if (bucketStartChar >= 0 && q == bucketQuantum && gStart == bucketEndChar) {
                bucketEndChar = gEnd
            } else {
                if (bucketStartChar >= 0) {
                    result += StreamingRevealBucket(bucketStartChar, bucketEndChar, bucketBirthMs, fadeDurationMs)
                }
                bucketStartChar = gStart
                bucketEndChar = gEnd
                bucketBirthMs = birth
                bucketQuantum = q
            }
        }
        if (bucketStartChar >= 0) {
            result += StreamingRevealBucket(bucketStartChar, bucketEndChar, bucketBirthMs, fadeDurationMs)
        }
        return result
    }
}

/**
 * Coordinates a shared [StreamingRevealTimeline] across a single turn's thinking and answer
 * sections so visual continuity is preserved when transitioning from thinking to answer.
 */
internal class StreamingRevealCoordinator {
    val sharedTimeline = StreamingRevealTimeline()
}

internal val LocalStreamingRevealCoordinator = staticCompositionLocalOf<StreamingRevealCoordinator?> { null }
internal val LocalStreamingReveal = staticCompositionLocalOf<StreamingRevealSession?> { null }
internal val LocalStreamingSourceOffset = staticCompositionLocalOf { 0 }
internal val LocalStreamingRevealNewLeafBaseline = staticCompositionLocalOf<Int?> { null }

internal fun monotonicMillis(): Long = SystemClock.uptimeMillis()

@Composable
internal fun StreamingRevealContent(
    content: String,
    identity: Any,
    isStreaming: Boolean,
    style: ChatMarkdownStyle = ChatMarkdownStyle.ANSWER,
    forceSettled: Boolean = false,
    children: @Composable () -> Unit
) {
    val coordinator = LocalStreamingRevealCoordinator.current
    val tuning = StreamingRenderDebugConfig.tuning
    val fadeDuration = if (style == ChatMarkdownStyle.THINKING) {
        tuning.thinkingFadeDurationMs
    } else {
        tuning.answerFadeDurationMs
    }
    val baseStagger = if (style == ChatMarkdownStyle.THINKING) {
        tuning.thinkingCharStaggerMs
    } else {
        tuning.baseCharStaggerMs
    }

    val session = remember(identity, style, coordinator) {
        StreamingRevealSession(
            fadeDurationMs = fadeDuration,
            baseStaggerMs = baseStagger,
            timeline = coordinator?.sharedTimeline ?: StreamingRevealTimeline(
                maxBacklogMs = tuning.maxBacklogBudgetMs,
                minStaggerMs = tuning.minCharStaggerMs
            )
        )
    }
    val now = monotonicMillis()
    session.updateSource(content, isStreaming, now)
    if (forceSettled && session.hasActiveAnimations(now)) {
        session.forceSettle(now)
    }

    val visualLifecycle = LocalChatVisualLifecycle.current
    val lifecycleToken = remember(identity, style) { "reveal:$identity:$style" }

    // ONE frame clock coroutine per StreamingRevealSession. Suspends completely when idle!
    LaunchedEffect(session) {
        while (true) {
            val currentNow = monotonicMillis()
            if (!session.hasActiveAnimations(currentNow)) {
                visualLifecycle?.setRevealAnimating(lifecycleToken, false)
                snapshotFlow { session.animationRevision.intValue }.first {
                    session.hasActiveAnimations(monotonicMillis())
                }
            }
            visualLifecycle?.setRevealAnimating(lifecycleToken, true)
            while (ValueAnimator.areAnimatorsEnabled()) {
                val frameNow = withFrameNanos { monotonicMillis() }
                session.frameClockMs.longValue = frameNow
                if (!session.hasActiveAnimations(frameNow)) {
                    break
                }
            }
            if (!ValueAnimator.areAnimatorsEnabled()) {
                session.frameClockMs.longValue = monotonicMillis()
                visualLifecycle?.setRevealAnimating(lifecycleToken, false)
                snapshotFlow { session.animationRevision.intValue }.first { false }
            }
        }
    }

    DisposableEffect(visualLifecycle, lifecycleToken) {
        onDispose {
            visualLifecycle?.setRevealAnimating(lifecycleToken, false)
        }
    }

    CompositionLocalProvider(LocalStreamingReveal provides session, content = children)
}

/** The clock is read only by draw: animation frames cannot reparse text or change its layout. */
internal class StreamingRevealDrawing(
    val modifier: Modifier,
    val onTextLayout: (TextLayoutResult) -> Unit
)

private class CachedBucketPath(
    val bucket: StreamingRevealBucket,
    val path: Path,
    val bounds: Rect
)

@Composable
internal fun rememberStreamingRevealDrawing(
    text: String,
    key: Any,
    sourceStart: Int,
    layoutText: String = text,
    windowPrefixLength: Int = 0,
    allowBlur: Boolean = true
): StreamingRevealDrawing {
    val session = LocalStreamingReveal.current
    val leafKey = LocalStreamingSourceOffset.current to key
    val buckets = session?.observe(
        key = leafKey,
        text = text,
        sourceStart = sourceStart,
        now = monotonicMillis(),
        newLeafBaseline = LocalStreamingRevealNewLeafBaseline.current,
        windowPrefixLength = windowPrefixLength
    ).orEmpty()

    val layout = remember(session, leafKey) { mutableStateOf<TextLayoutResult?>(null) }
    val context = LocalContext.current
    val deviceSupportsBlur = remember(context) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && deviceSupportsStreamingBlur(context)
    }
    val blurNodeHolder = remember(session, leafKey) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RenderNode("StreamingBlurTail")
        } else {
            null
        }
    }

    val modifier = if (buckets.isEmpty() || session == null) {
        Modifier
    } else {
        Modifier.drawWithCache {
            val result = layout.value
            val cachedBuckets = if (result != null && result.layoutInput.text.text == layoutText) {
                buckets.mapNotNull { bucket ->
                    if (bucket.end > text.length || bucket.start >= bucket.end) return@mapNotNull null
                    val path = result.getPathForRange(bucket.start, bucket.end)
                    val rect = path.getBounds()
                    if (rect.isEmpty) null else CachedBucketPath(bucket, path, rect)
                }
            } else {
                emptyList()
            }

            val revealMode = StreamingRenderDebugConfig.activeRevealMode()
            val blurRadiusPx = StreamingRenderDebugConfig.tuning.blurRadiusDp.dp.toPx()
            val forceBlurForExperiment = StreamingRenderDebugConfig.revealModeOverride == StreamingRevealMode.BLUR_FADE
            val useBlur = allowBlur &&
                revealMode == StreamingRevealMode.BLUR_FADE &&
                (deviceSupportsBlur || forceBlurForExperiment) &&
                blurNodeHolder != null &&
                blurRadiusPx > 0.2f

            val blurPad = if (useBlur) ceil(blurRadiusPx * 2.5f) else 1f
            val activeBounds = cachedBuckets
                .map { it.bounds }
                .reduceOrNull { u, n ->
                    Rect(
                        min(u.left, n.left),
                        min(u.top, n.top),
                        max(u.right, n.right),
                        max(u.bottom, n.bottom)
                    )
                }
                ?.let { union ->
                    Rect(
                        floor(union.left - blurPad).coerceAtLeast(0f),
                        floor(union.top - blurPad).coerceAtLeast(0f),
                        ceil(union.right + blurPad).coerceAtMost(size.width),
                        ceil(union.bottom + blurPad).coerceAtMost(size.height)
                    )
                }
                ?.takeIf { !it.isEmpty }

            val layerPaint = Paint()
            val bucketPaint = Paint()

            onDrawWithContent {
                val now = session.frameClockMs.longValue.takeIf { it > 0L } ?: monotonicMillis()
                var anyActive = false
                var anyBlurred = false
                for (entry in cachedBuckets) {
                    val elapsed = now - entry.bucket.birthMs
                    if (elapsed < entry.bucket.durationMs) {
                        anyActive = true
                        if (useBlur && elapsed.toFloat() / entry.bucket.durationMs < BLUR_FADE_CUTOFF_PROGRESS) {
                            anyBlurred = true
                        }
                    }
                }

                if (activeBounds == null || !anyActive || !ValueAnimator.areAnimatorsEnabled()) {
                    drawContent()
                    return@onDrawWithContent
                }

                val canUseHardwareBlur = useBlur &&
                    anyBlurred &&
                    drawContext.canvas.nativeCanvas.isHardwareAccelerated

                StreamingRenderDebugConfig.metricsObserver?.onRevealDraw(
                    activeGraphemes = cachedBuckets.sumOf { it.bucket.end - it.bucket.start },
                    bucketCount = cachedBuckets.size,
                    usedBlurLayer = canUseHardwareBlur,
                    activeBoundsAreaPx = activeBounds.width * activeBounds.height
                )

                // 1. Draw all settled text outside the small active tail bounds directly (zero offscreen cost).
                clipRect(activeBounds.left, activeBounds.top, activeBounds.right, activeBounds.bottom, ClipOp.Difference) {
                    this@onDrawWithContent.drawContent()
                }

                // 2. Draw crisp pass inside activeBounds with per-bucket eased alpha via DstOut mask.
                drawContext.canvas.save()
                drawContext.canvas.clipRect(activeBounds)
                drawContext.canvas.saveLayer(activeBounds, layerPaint)
                try {
                    drawContent()
                    for (entry in cachedBuckets) {
                        val rawProgress = ((now - entry.bucket.birthMs).toFloat() / entry.bucket.durationMs).coerceIn(0f, 1f)
                        val eased = STREAMING_REVEAL_EASING.transform(rawProgress)
                        val sharpAlpha = if (canUseHardwareBlur) {
                            // Slightly softer crisp ramp while the localized blur pass carries the emerging edge.
                            eased * eased
                        } else {
                            eased
                        }
                        val hiddenAlpha = (1f - sharpAlpha).coerceIn(0f, 1f)
                        if (hiddenAlpha > 0.004f) {
                            drawPath(entry.path, Color.Black, alpha = hiddenAlpha, blendMode = BlendMode.DstOut)
                        }
                    }
                } finally {
                    drawContext.canvas.restore()
                    drawContext.canvas.restore()
                }

                // 3. Candidate B: Localized subtle blur-in pass ONLY over emerging glyphs (tiny RenderNode).
                if (canUseHardwareBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val widthPx = activeBounds.width.roundToInt().coerceAtLeast(1)
                    val heightPx = activeBounds.height.roundToInt().coerceAtLeast(1)
                    val renderNode = blurNodeHolder
                    renderNode.setPosition(0, 0, widthPx, heightPx)
                    renderNode.setRenderEffect(
                        RenderEffect.createBlurEffect(
                            blurRadiusPx,
                            blurRadiusPx,
                            Shader.TileMode.DECAL
                        )
                    )
                    val recordingCanvas = renderNode.beginRecording(widthPx, heightPx)
                    val prevCanvas = drawContext.canvas
                    val composeCanvas = androidx.compose.ui.graphics.Canvas(recordingCanvas)
                    try {
                        drawContext.canvas = composeCanvas
                        composeCanvas.save()
                        composeCanvas.translate(-activeBounds.left, -activeBounds.top)
                        for (entry in cachedBuckets) {
                            val rawP = ((now - entry.bucket.birthMs).toFloat() / entry.bucket.durationMs).coerceIn(0f, 1f)
                            if (rawP > 0f && rawP < BLUR_FADE_CUTOFF_PROGRESS) {
                                val eased = STREAMING_REVEAL_EASING.transform(rawP)
                                val blurWeight = (eased * (1f - eased) * 2.3f).coerceIn(0f, 0.62f)
                                if (blurWeight > 0.01f) {
                                    composeCanvas.save()
                                    composeCanvas.clipPath(entry.path)
                                    bucketPaint.alpha = blurWeight
                                    composeCanvas.saveLayer(entry.bounds, bucketPaint)
                                    try {
                                        drawContent()
                                    } finally {
                                        composeCanvas.restore()
                                        composeCanvas.restore()
                                    }
                                }
                            }
                        }
                        composeCanvas.restore()
                    } finally {
                        drawContext.canvas = prevCanvas
                        renderNode.endRecording()
                    }
                    val nativeCanvas = drawContext.canvas.nativeCanvas
                    nativeCanvas.save()
                    nativeCanvas.translate(activeBounds.left, activeBounds.top)
                    nativeCanvas.drawRenderNode(renderNode)
                    nativeCanvas.restore()
                }
            }
        }
    }
    return StreamingRevealDrawing(modifier) { layout.value = it }
}

private fun deviceSupportsStreamingBlur(context: Context): Boolean {
    val activityManager = context.getSystemService(ActivityManager::class.java)
    val powerManager = context.getSystemService(PowerManager::class.java)
    if (activityManager?.isLowRamDevice == true) return false
    if (powerManager?.isPowerSaveMode == true) return false
    if (activityManager != null) {
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        if (memInfo.totalMem < 3L * 1024L * 1024L * 1024L) return false
    }
    return true
}
