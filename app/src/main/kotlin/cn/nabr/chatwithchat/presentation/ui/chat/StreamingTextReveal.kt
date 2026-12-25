package cn.nabr.chatwithchat.presentation.ui.chat

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Paint as AndroidPaint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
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
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Paint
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
private const val GRAPHEME_SCAN_LOOKBEHIND = 32
private const val ALIGN_SYNTAX_LOOKAHEAD = 64
private const val REFERENCE_LINE_HEIGHT_DP = 25f
private const val ALPHA_VISIBLE_THRESHOLD = 0.996f
private const val ALPHA_INVISIBLE_THRESHOLD = 0.004f

internal val STREAMING_REVEAL_EASING = CubicBezierEasing(0.33f, 0f, 0.67f, 1f)

internal fun streamingRevealSharpAlpha(eased: Float, useBlur: Boolean): Float {
    val e = eased.coerceIn(0f, 1f)
    return if (useBlur) {
        // Keep crisp stroke core present early so thin and dense glyphs emerge at uniform weight.
        e * (0.35f + 0.65f * e)
    } else {
        e
    }
}

internal fun streamingRevealBlurWeight(eased: Float): Float {
    val e = eased.coerceIn(0f, 1f)
    // Continuous bell curve reaching exact 0f at both 0 and 1 (no hard cutoff pop).
    return (e * (1f - e) * 1.55f).coerceIn(0f, 0.40f)
}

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
        val sourceEnd: Int,
        val observedSourceLength: Int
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
                sourceEnd = state.sourceEnd,
                observedSourceLength = state.observedSourceLength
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
        val observedLen = source?.length ?: sourceEnd
        if (!canReveal || count == 0) {
            return LeafState(text, boundaries, LongArray(count) { 0L }, sourceStart, sourceEnd, observedLen)
        }

        val baseline = maxOf(newLeafBaseline ?: initialLength, initialLength, finalAppend?.start ?: 0)
        val raw = source.orEmpty()
        val revealCharStart = when {
            sourceStart >= baseline -> windowPrefixLength
            sourceStart >= 0 && raw.startsWith(text.drop(windowPrefixLength), sourceStart) -> {
                streamingRevealStart(
                    text,
                    (baseline - sourceStart + windowPrefixLength).coerceIn(windowPrefixLength, text.length)
                )
            }
            sourceStart >= 0 && sourceStart < raw.length -> {
                val settledRawEnd = baseline.coerceIn(sourceStart, raw.length)
                val visibleBody = text.drop(windowPrefixLength)
                val settledVisibleLen = alignedSettledPrefixLength(
                    rawSlice = raw.substring(sourceStart, settledRawEnd),
                    renderedText = visibleBody
                )
                (windowPrefixLength + settledVisibleLen).coerceIn(windowPrefixLength, text.length)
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
        return LeafState(text, boundaries, births, sourceStart, sourceEnd, observedLen)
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
        val observedLen = source?.length ?: sourceEnd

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
        return LeafState(text, boundaries, births, sourceStart, sourceEnd, observedLen)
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
        val observedLen = source?.length ?: sourceEnd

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
            return LeafState(text, boundaries, births, sourceStart, sourceEnd, observedLen)
        }

        // Markdown formatting rewrite (e.g., "**word" -> "word", "[label](url" -> "label", "# title" -> "title").
        // Preserve birth timestamps for every previously visible grapheme so in-flight animations
        // continue smoothly without popping to 100%, and schedule any newly appended trailing graphemes
        // even when stripped Markdown markers make rendered `text.length <= previous.text.length`.
        val matched = alignPreviousBirths(previous, text, boundaries, births)
        val rawGrew = observedLen > previous.observedSourceLength
        if (canReveal && matched < count && (rawGrew || sourceEnd > previous.sourceEnd)) {
            val newCount = count - matched
            val scheduled = timeline.schedule(newCount, baseStaggerMs, now)
            scheduled.copyInto(births, destinationOffset = matched)
        }
        return LeafState(text, boundaries, births, sourceStart, sourceEnd, observedLen)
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

            // Try direct match first; if not matched, scan a lookahead window in previous
            // to skip over stripped Markdown syntax markers (e.g. "**", "~~", "[", "](url)").
            var foundPrev = -1
            val searchLimit = min(prevCount, prevIdx + ALIGN_SYNTAX_LOOKAHEAD)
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

    /**
     * Estimates how many leading UTF-16 chars of [renderedText] were already present inside
     * [rawSlice] when Markdown syntax markers (e.g. `## `, `**`, `- `, `> `) prevent a direct
     * prefix match against raw source.
     */
    private fun alignedSettledPrefixLength(rawSlice: String, renderedText: String): Int {
        if (rawSlice.isEmpty() || renderedText.isEmpty()) return 0
        var rawIdx = 0
        var renderIdx = 0
        var matchedAny = false
        while (renderIdx < renderedText.length && rawIdx < rawSlice.length) {
            val ch = renderedText[renderIdx]
            val found = rawSlice.indexOf(ch, rawIdx)
            if (found >= 0 && found - rawIdx < ALIGN_SYNTAX_LOOKAHEAD) {
                matchedAny = true
                rawIdx = found + 1
                renderIdx++
            } else {
                break
            }
        }
        if (matchedAny) return snapToGraphemeBoundary(renderedText, renderIdx)
        val rawHasNonSyntaxContent = rawSlice.any { ch ->
            !ch.isWhitespace() && ch !in "#*_~`>-+[]()!.|" && !ch.isDigit()
        }
        return if (rawHasNonSyntaxContent) renderedText.length else 0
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

        val result = ArrayList<StreamingRevealBucket>(16)
        var bucketStartChar = -1
        var bucketEndChar = -1
        var bucketBirthMs = Long.MIN_VALUE

        for (i in 0 until count) {
            val birth = state.births[i]
            if (birth == 0L || now - birth >= fadeDurationMs) {
                if (bucketStartChar >= 0) {
                    result += StreamingRevealBucket(bucketStartChar, bucketEndChar, bucketBirthMs, fadeDurationMs)
                    bucketStartChar = -1
                    bucketBirthMs = Long.MIN_VALUE
                }
                continue
            }
            val gStart = state.boundaries[i]
            val gEnd = state.boundaries[i + 1]
            // Preserve every distinct grapheme birth timestamp; only merge contiguous chars that
            // share the exact same birthMs (e.g. when stagger is 0).
            if (bucketStartChar >= 0 && birth == bucketBirthMs && gStart == bucketEndChar) {
                bucketEndChar = gEnd
            } else {
                if (bucketStartChar >= 0) {
                    result += StreamingRevealBucket(bucketStartChar, bucketEndChar, bucketBirthMs, fadeDurationMs)
                }
                bucketStartChar = gStart
                bucketEndChar = gEnd
                bucketBirthMs = birth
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

internal data class RevealGraphemeSpan(
    val left: Float,
    val right: Float,
    val alpha: Float
)

internal class RevealMaskStops(
    val positions: FloatArray,
    val colors: IntArray
)

/**
 * Builds continuous horizontal `LinearGradient` stops across `[maskLeft, maskRight]` from
 * left-to-right ordered [spans]. Settled text outside the active range is anchored cleanly at
 * [settledLeftAlpha] / [settledRightAlpha] without dimming settled neighbors, and unborn spans
 * (`alpha <= 0`) stay strictly transparent across their full width with zero AA seam bleed.
 */
internal fun buildLineMaskStops(
    maskLeft: Float,
    maskRight: Float,
    spans: List<RevealGraphemeSpan>,
    hasSettledLeft: Boolean,
    hasSettledRight: Boolean,
    settledLeftAlpha: Float,
    settledRightAlpha: Float
): RevealMaskStops? {
    val width = maskRight - maskLeft
    if (width <= 0.5f || spans.isEmpty()) return null

    val maxStops = spans.size * 3 + 8
    val positions = FloatArray(maxStops)
    val colors = IntArray(maxStops)
    var count = 0
    var lastPos = 0f

    fun addStop(x: Float, alpha: Float) {
        val rawPos = ((x - maskLeft) / width).coerceIn(0f, 1f)
        val pos = if (count == 0) rawPos else max(rawPos, lastPos)
        val color = ((alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)) shl 24
        if (count >= 2 && pos == positions[count - 1] && pos == positions[count - 2]) {
            colors[count - 1] = color
            return
        }
        if (count > 0 && pos == positions[count - 1] && color == colors[count - 1]) {
            return
        }
        if (count < maxStops) {
            positions[count] = pos
            colors[count] = color
            lastPos = pos
            count++
        }
    }

    val first = spans.first()
    if (hasSettledLeft) {
        addStop(maskLeft, settledLeftAlpha)
        if (settledLeftAlpha <= ALPHA_INVISIBLE_THRESHOLD) {
            addStop(first.left, 0f)
        } else {
            addStop(first.left - 0.5f, settledLeftAlpha)
            addStop(first.left + 0.5f, first.alpha)
        }
    } else {
        addStop(maskLeft, first.alpha)
    }

    var prevAlpha = if (hasSettledLeft) settledLeftAlpha else first.alpha
    for (i in spans.indices) {
        val span = spans[i]
        val center = (span.left + span.right) * 0.5f
        if (i > 0) {
            val mid = (prevAlpha + span.alpha) * 0.5f
            if (span.alpha < prevAlpha && span.alpha < 0.15f) {
                // Smoothly keep unborn/just-born characters from leaking on their left edge after a pause,
                // while blending continuously into the pure linear gradient once alpha >= 0.15.
                val blend = (span.alpha / 0.15f).coerceIn(0f, 1f)
                val edgeAlpha = span.alpha + (mid - span.alpha) * blend
                addStop(span.left, edgeAlpha)
            } else if (prevAlpha < span.alpha && prevAlpha < 0.15f) {
                val blend = (prevAlpha / 0.15f).coerceIn(0f, 1f)
                val edgeAlpha = prevAlpha + (mid - prevAlpha) * blend
                addStop(span.left, edgeAlpha)
            }
        }
        if (span.alpha <= ALPHA_INVISIBLE_THRESHOLD) {
            addStop(span.left, 0f)
            addStop(span.right, 0f)
            prevAlpha = 0f
        } else {
            addStop(center, span.alpha)
            prevAlpha = span.alpha
        }
    }

    val last = spans.last()
    if (hasSettledRight) {
        if (settledRightAlpha <= ALPHA_INVISIBLE_THRESHOLD) {
            addStop(last.right, 0f)
            addStop(maskRight, 0f)
        } else {
            addStop(last.right - 0.5f, last.alpha)
            addStop(last.right + 0.5f, settledRightAlpha)
            addStop(maskRight, settledRightAlpha)
        }
    } else {
        addStop(maskRight, last.alpha)
    }

    if (count < 2) return null
    return RevealMaskStops(
        positions = positions.copyOf(count),
        colors = colors.copyOf(count)
    )
}

private class CachedLineGrapheme(
    val left: Float,
    val right: Float,
    val start: Int,
    val end: Int,
    val birthMs: Long,
    val durationMs: Long
)

private class CachedRevealLine(
    val lineIndex: Int,
    val bandTop: Float,
    val bandBottom: Float,
    val hasSettledLeft: Boolean,
    val hasSettledRight: Boolean,
    val isMixedBidi: Boolean,
    val orderedGraphemes: List<CachedLineGrapheme>
)

private fun buildCachedRevealLines(
    result: TextLayoutResult,
    buckets: List<StreamingRevealBucket>,
    textLength: Int,
    composableHeight: Float
): List<CachedRevealLine> {
    if (buckets.isEmpty() || result.lineCount <= 0) return emptyList()

    val byLine = HashMap<Int, MutableList<CachedLineGrapheme>>(4)
    var minLine = Int.MAX_VALUE
    var maxLine = Int.MIN_VALUE

    for (bucket in buckets) {
        if (bucket.end > textLength || bucket.start >= bucket.end) continue
        val startLine = result.getLineForOffset(bucket.start).coerceIn(0, result.lineCount - 1)
        val endLine = result.getLineForOffset((bucket.end - 1).coerceAtLeast(bucket.start))
            .coerceIn(0, result.lineCount - 1)
        for (lineIndex in startLine..endLine) {
            val lineStart = result.getLineStart(lineIndex)
            val lineVisEnd = result.getLineEnd(lineIndex, visibleEnd = true)
            val segStart = max(bucket.start, lineStart)
            val segEnd = min(bucket.end, lineVisEnd)
            if (segStart >= segEnd) continue
            val rect = result.getPathForRange(segStart, segEnd).getBounds()
            if (rect.width <= 0.01f || rect.height <= 0.01f) continue
            val list = byLine.getOrPut(lineIndex) { ArrayList(12) }
            list += CachedLineGrapheme(
                left = rect.left,
                right = rect.right,
                start = segStart,
                end = segEnd,
                birthMs = bucket.birthMs,
                durationMs = bucket.durationMs
            )
            if (lineIndex < minLine) minLine = lineIndex
            if (lineIndex > maxLine) maxLine = lineIndex
        }
    }

    if (minLine > maxLine) return emptyList()

    val lines = ArrayList<CachedRevealLine>(maxLine - minLine + 1)
    for (lineIndex in minLine..maxLine) {
        val rawList = byLine[lineIndex].orEmpty()
        val bandTop = if (lineIndex == 0) {
            min(result.getLineTop(0), 0f)
        } else {
            result.getLineTop(lineIndex)
        }
        val bandBottom = if (lineIndex == result.lineCount - 1) {
            max(result.getLineBottom(lineIndex), composableHeight)
        } else {
            result.getLineBottom(lineIndex)
        }
        if (rawList.isEmpty()) {
            lines += CachedRevealLine(
                lineIndex = lineIndex,
                bandTop = bandTop,
                bandBottom = bandBottom,
                hasSettledLeft = true,
                hasSettledRight = true,
                isMixedBidi = false,
                orderedGraphemes = emptyList()
            )
            continue
        }

        val lineVisStart = result.getLineStart(lineIndex)
        val lineVisEnd = result.getLineEnd(lineIndex, visibleEnd = true)
        val minOffset = rawList.minOf { it.start }
        val maxOffset = rawList.maxOf { it.end }

        var isLtr = true
        var isRtl = true
        for (i in 1 until rawList.size) {
            val prevMid = (rawList[i - 1].left + rawList[i - 1].right) * 0.5f
            val currMid = (rawList[i].left + rawList[i].right) * 0.5f
            if (currMid < prevMid - 0.5f) isLtr = false
            if (currMid > prevMid + 0.5f) isRtl = false
        }

        val isMixedBidi = !isLtr && !isRtl
        val ordered = when {
            isLtr -> rawList
            isRtl -> rawList.asReversed()
            else -> rawList
        }
        val hasSettledBefore = minOffset > lineVisStart
        val hasSettledAfter = maxOffset < lineVisEnd
        val hasSettledLeft = if (isRtl && !isLtr) hasSettledAfter else hasSettledBefore
        val hasSettledRight = if (isRtl && !isLtr) hasSettledBefore else hasSettledAfter

        lines += CachedRevealLine(
            lineIndex = lineIndex,
            bandTop = bandTop,
            bandBottom = bandBottom,
            hasSettledLeft = hasSettledLeft,
            hasSettledRight = hasSettledRight,
            isMixedBidi = isMixedBidi,
            orderedGraphemes = ordered
        )
    }
    return lines
}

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
            val cachedLines = if (result != null && result.layoutInput.text.text == layoutText) {
                buildCachedRevealLines(
                    result = result,
                    buckets = buckets,
                    textLength = text.length,
                    composableHeight = size.height
                )
            } else {
                emptyList()
            }

            val revealMode = StreamingRenderDebugConfig.activeRevealMode()
            val baseBlurRadiusPx = StreamingRenderDebugConfig.tuning.blurRadiusDp.dp.toPx()
            val referenceLineHeightPx = REFERENCE_LINE_HEIGHT_DP.dp.toPx().coerceAtLeast(1f)
            val sampleLineHeight = cachedLines.lastOrNull()?.let { it.bandBottom - it.bandTop } ?: referenceLineHeightPx
            val lineHeightScale = (sampleLineHeight / referenceLineHeightPx).coerceIn(0.75f, 1.35f)
            val effectiveBlurRadiusPx = baseBlurRadiusPx * lineHeightScale

            val forceBlurForExperiment = StreamingRenderDebugConfig.revealModeOverride == StreamingRevealMode.BLUR_FADE
            val useBlur = allowBlur &&
                revealMode == StreamingRevealMode.BLUR_FADE &&
                (deviceSupportsBlur || forceBlurForExperiment) &&
                blurNodeHolder != null &&
                effectiveBlurRadiusPx > 0.2f

            val activeBounds = cachedLines
                .takeIf { it.isNotEmpty() }
                ?.let { lines ->
                    Rect(
                        left = 0f,
                        top = floor(lines.first().bandTop).coerceAtLeast(0f),
                        right = ceil(size.width),
                        bottom = ceil(lines.last().bandBottom).coerceAtMost(ceil(size.height))
                    )
                }
                ?.takeIf { !it.isEmpty }

            val blurPad = if (useBlur) ceil(effectiveBlurRadiusPx * 3f) else 0f
            val blurBounds = activeBounds?.let { bounds ->
                Rect(
                    left = bounds.left - blurPad,
                    top = bounds.top - blurPad,
                    right = bounds.right + blurPad,
                    bottom = bounds.bottom + blurPad
                )
            }

            val layerPaint = Paint()
            val dstInPaint = AndroidPaint().apply {
                isAntiAlias = false
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }
            val clearPaint = AndroidPaint().apply {
                isAntiAlias = false
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            }
            val activeGraphemeCount = buckets.sumOf { it.end - it.start }

            onDrawWithContent {
                val now = session.frameClockMs.longValue.takeIf { it > 0L } ?: monotonicMillis()
                if (activeBounds == null || !ValueAnimator.areAnimatorsEnabled()) {
                    // Guard against a 1-frame full-opacity pop if draw runs before TextLayoutResult updates
                    // on a brand-new fully-unborn leaf.
                    val hidePendingMount = activeBounds == null &&
                        ValueAnimator.areAnimatorsEnabled() &&
                        buckets.firstOrNull()?.let { it.start == 0 && now <= it.birthMs } == true
                    if (!hidePendingMount) {
                        drawContent()
                    }
                    return@onDrawWithContent
                }

                var anyActive = false
                var anyBlurred = false
                for (line in cachedLines) {
                    for (g in line.orderedGraphemes) {
                        val elapsed = now - g.birthMs
                        if (elapsed < g.durationMs) {
                            anyActive = true
                            if (useBlur && elapsed > 0L) {
                                anyBlurred = true
                            }
                        }
                    }
                }

                if (!anyActive) {
                    drawContent()
                    return@onDrawWithContent
                }

                val canUseHardwareBlur = useBlur &&
                    anyBlurred &&
                    blurBounds != null &&
                    drawContext.canvas.nativeCanvas.isHardwareAccelerated

                StreamingRenderDebugConfig.metricsObserver?.onRevealDraw(
                    activeGraphemes = activeGraphemeCount,
                    bucketCount = cachedLines.size,
                    usedBlurLayer = canUseHardwareBlur,
                    activeBoundsAreaPx = activeBounds.width * activeBounds.height
                )

                // 1. Draw all settled lines outside activeBounds directly (zero offscreen cost).
                clipRect(activeBounds.left, activeBounds.top, activeBounds.right, activeBounds.bottom, ClipOp.Difference) {
                    this@onDrawWithContent.drawContent()
                }

                // 2. Draw crisp pass inside activeBounds using ONE continuous per-line horizontal
                //    DstIn gradient per active line (zero bucket AA seams, zero glyph slicing).
                drawContext.canvas.save()
                drawContext.canvas.clipRect(activeBounds)
                drawContext.canvas.saveLayer(activeBounds, layerPaint)
                try {
                    drawContent()
                    val nativeCanvas = drawContext.canvas.nativeCanvas
                    for (line in cachedLines) {
                        if (line.orderedGraphemes.isEmpty()) continue
                        val top = max(line.bandTop, activeBounds.top)
                        val bottom = min(line.bandBottom, activeBounds.bottom)
                        if (bottom <= top) continue

                        if (line.isMixedBidi) {
                            for (g in line.orderedGraphemes) {
                                val rawP = ((now - g.birthMs).toFloat() / g.durationMs).coerceIn(0f, 1f)
                                val sharpAlpha = streamingRevealSharpAlpha(
                                    STREAMING_REVEAL_EASING.transform(rawP),
                                    canUseHardwareBlur
                                )
                                if (sharpAlpha < ALPHA_VISIBLE_THRESHOLD) {
                                    dstInPaint.shader = null
                                    dstInPaint.color = ((sharpAlpha * 255f).roundToInt().coerceIn(0, 255)) shl 24
                                    nativeCanvas.drawRect(floor(g.left), top, ceil(g.right), bottom, dstInPaint)
                                }
                            }
                            continue
                        }

                        var minAlpha = 1f
                        var maxAlpha = 0f
                        val spans = ArrayList<RevealGraphemeSpan>(line.orderedGraphemes.size)
                        for (g in line.orderedGraphemes) {
                            val rawP = ((now - g.birthMs).toFloat() / g.durationMs).coerceIn(0f, 1f)
                            val alpha = streamingRevealSharpAlpha(
                                STREAMING_REVEAL_EASING.transform(rawP),
                                canUseHardwareBlur
                            )
                            if (alpha < minAlpha) minAlpha = alpha
                            if (alpha > maxAlpha) maxAlpha = alpha
                            spans += RevealGraphemeSpan(g.left, g.right, alpha)
                        }
                        if (minAlpha >= ALPHA_VISIBLE_THRESHOLD) continue

                        if (!line.hasSettledLeft && !line.hasSettledRight && maxAlpha <= ALPHA_INVISIBLE_THRESHOLD) {
                            nativeCanvas.drawRect(activeBounds.left, top, activeBounds.right, bottom, clearPaint)
                            continue
                        }

                        val stops = buildLineMaskStops(
                            maskLeft = activeBounds.left,
                            maskRight = activeBounds.right,
                            spans = spans,
                            hasSettledLeft = line.hasSettledLeft,
                            hasSettledRight = line.hasSettledRight,
                            settledLeftAlpha = 1f,
                            settledRightAlpha = 1f
                        )
                        if (stops != null) {
                            dstInPaint.shader = LinearGradient(
                                activeBounds.left,
                                0f,
                                activeBounds.right,
                                0f,
                                stops.colors,
                                stops.positions,
                                Shader.TileMode.CLAMP
                            )
                            nativeCanvas.drawRect(activeBounds.left, top, activeBounds.right, bottom, dstInPaint)
                            dstInPaint.shader = null
                        }
                    }
                } finally {
                    drawContext.canvas.restore()
                    drawContext.canvas.restore()
                }

                // 3. Candidate B: Single-pass localized soft blur-in over emerging glyphs using a
                //    continuous per-line blur-weight gradient inside an unclipped padded RenderNode.
                if (canUseHardwareBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val widthPx = blurBounds.width.roundToInt().coerceAtLeast(1)
                    val heightPx = blurBounds.height.roundToInt().coerceAtLeast(1)
                    val renderNode = blurNodeHolder
                    renderNode.setPosition(0, 0, widthPx, heightPx)
                    renderNode.setRenderEffect(
                        RenderEffect.createBlurEffect(
                            effectiveBlurRadiusPx,
                            effectiveBlurRadiusPx,
                            Shader.TileMode.DECAL
                        )
                    )
                    val recordingCanvas = renderNode.beginRecording(widthPx, heightPx)
                    val prevCanvas = drawContext.canvas
                    val composeCanvas = androidx.compose.ui.graphics.Canvas(recordingCanvas)
                    try {
                        drawContext.canvas = composeCanvas
                        composeCanvas.save()
                        composeCanvas.translate(-blurBounds.left, -blurBounds.top)
                        composeCanvas.clipRect(activeBounds)
                        composeCanvas.saveLayer(activeBounds, layerPaint)
                        try {
                            drawContent()
                            for (line in cachedLines) {
                                val top = max(line.bandTop, activeBounds.top)
                                val bottom = min(line.bandBottom, activeBounds.bottom)
                                if (bottom <= top) continue

                                if (line.orderedGraphemes.isEmpty()) {
                                    recordingCanvas.drawRect(activeBounds.left, top, activeBounds.right, bottom, clearPaint)
                                    continue
                                }

                                if (line.isMixedBidi) {
                                    // Keep only active emerging spans in mixed-BiDi fallback.
                                    var prevX = activeBounds.left
                                    val sortedByX = line.orderedGraphemes.sortedBy { it.left }
                                    for (g in sortedByX) {
                                        if (g.left > prevX) {
                                            recordingCanvas.drawRect(prevX, top, g.left, bottom, clearPaint)
                                        }
                                        val rawP = ((now - g.birthMs).toFloat() / g.durationMs).coerceIn(0f, 1f)
                                        val w = streamingRevealBlurWeight(STREAMING_REVEAL_EASING.transform(rawP))
                                        dstInPaint.shader = null
                                        dstInPaint.color = ((w * 255f).roundToInt().coerceIn(0, 255)) shl 24
                                        recordingCanvas.drawRect(g.left, top, g.right, bottom, dstInPaint)
                                        prevX = max(prevX, g.right)
                                    }
                                    if (prevX < activeBounds.right) {
                                        recordingCanvas.drawRect(prevX, top, activeBounds.right, bottom, clearPaint)
                                    }
                                    continue
                                }

                                var maxBlur = 0f
                                val blurSpans = ArrayList<RevealGraphemeSpan>(line.orderedGraphemes.size)
                                for (g in line.orderedGraphemes) {
                                    val rawP = ((now - g.birthMs).toFloat() / g.durationMs).coerceIn(0f, 1f)
                                    val w = streamingRevealBlurWeight(STREAMING_REVEAL_EASING.transform(rawP))
                                    if (w > maxBlur) maxBlur = w
                                    blurSpans += RevealGraphemeSpan(g.left, g.right, w)
                                }
                                if (maxBlur <= ALPHA_INVISIBLE_THRESHOLD) {
                                    recordingCanvas.drawRect(activeBounds.left, top, activeBounds.right, bottom, clearPaint)
                                    continue
                                }

                                val blurStops = buildLineMaskStops(
                                    maskLeft = activeBounds.left,
                                    maskRight = activeBounds.right,
                                    spans = blurSpans,
                                    hasSettledLeft = line.hasSettledLeft,
                                    hasSettledRight = line.hasSettledRight,
                                    settledLeftAlpha = 0f,
                                    settledRightAlpha = 0f
                                )
                                if (blurStops != null) {
                                    dstInPaint.shader = LinearGradient(
                                        activeBounds.left,
                                        0f,
                                        activeBounds.right,
                                        0f,
                                        blurStops.colors,
                                        blurStops.positions,
                                        Shader.TileMode.CLAMP
                                    )
                                    recordingCanvas.drawRect(activeBounds.left, top, activeBounds.right, bottom, dstInPaint)
                                    dstInPaint.shader = null
                                } else {
                                    recordingCanvas.drawRect(activeBounds.left, top, activeBounds.right, bottom, clearPaint)
                                }
                            }
                        } finally {
                            composeCanvas.restore()
                        }
                        composeCanvas.restore()
                    } finally {
                        drawContext.canvas = prevCanvas
                        renderNode.endRecording()
                    }
                    val nativeCanvas = drawContext.canvas.nativeCanvas
                    nativeCanvas.save()
                    nativeCanvas.translate(blurBounds.left, blurBounds.top)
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
