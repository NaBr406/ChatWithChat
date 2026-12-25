package cn.nabr.chatwithchat.presentation.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingTextRevealTest {
    @Test
    fun batchAppend_assignsIndependentStaggeredBirthsPerGrapheme() {
        val timeline = StreamingRevealTimeline(maxBacklogMs = 290L, minStaggerMs = 2.5f)
        val births = timeline.schedule(graphemeCount = 6, baseStaggerMs = 16f, nowMs = 100L)

        assertEquals(6, births.size)
        assertEquals(100L, births[0])
        for (i in 1 until births.size) {
            assertTrue("expected strictly increasing birth at $i", births[i] > births[i - 1])
            assertEquals(16L, births[i] - births[i - 1])
        }
    }

    @Test
    fun highSpeedStream_compressesStaggerWithinBacklogBudgetInsteadOfRaisingInitialOpacity() {
        val timeline = StreamingRevealTimeline(maxBacklogMs = 280L, minStaggerMs = 2.5f)
        // Burst of 80 graphemes at once (e.g., 500+ cps model)
        val births = timeline.schedule(graphemeCount = 80, baseStaggerMs = 16f, nowMs = 1_000L)

        assertEquals(80, births.size)
        assertEquals(1_000L, births.first())
        // Compressed step should stay near 280 / 79 ~= 3.54ms (above minStaggerMs = 2.5ms)
        assertTrue("expected backlog bounded near 280ms, got ${births.last() - 1_000L}", births.last() - 1_000L <= 290L)
        assertTrue("expected cascading order preserved", births.last() > births.first())
        // At birth time, every grapheme starts at 0% opacity (eased progress == 0f)
        assertEquals(0f, STREAMING_REVEAL_EASING.transform(0f), 0.0001f)
        assertEquals(1f, STREAMING_REVEAL_EASING.transform(1f), 0.0001f)
    }

    @Test
    fun append_keepsOldCharactersOnTheirOriginalClockAndNeverReplaysSettledOnes() {
        val session = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
        session.updateSource("old", true, now = 0L)
        assertTrue(session.observe("p", "old", 0, 0L).isEmpty())

        session.updateSource("old first", true, now = 10L)
        val firstBuckets = session.observe("p", "old first", 0, 10L)
        assertTrue("expected multiple staggered buckets for 6 new chars", firstBuckets.size > 1)
        assertEquals(3, firstBuckets.first().start)
        assertEquals(9, firstBuckets.last().end)
        val firstBirth = firstBuckets.first().birthMs

        // Appending more characters keeps existing characters on their original birth timestamp
        session.updateSource("old first next", true, now = 60L)
        val secondBuckets = session.observe("p", "old first next", 0, 60L)
        assertEquals(firstBirth, secondBuckets.first().birthMs)
        assertEquals(14, secondBuckets.last().end)

        // After all fade windows expire, zero active buckets remain
        assertTrue(session.observe("p", "old first next", 0, 600L).isEmpty())
    }

    @Test
    fun newNode_animatesWhileHistoricalFirstMountDoesNot() {
        val session = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
        session.updateSource("first", true, now = 0L)
        session.observe("p", "first", 0, 0L)
        session.updateSource("first\n\nsecond", true, now = 10L)
        val buckets = session.observe("second", "second", 7, 10L)
        assertTrue(buckets.isNotEmpty())
        assertEquals(0, buckets.first().start)
        assertEquals(6, buckets.last().end)

        val history = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
        history.updateSource("first\n\nsecond", false, now = 0L)
        assertTrue(history.observe("second", "second", 7, 10L).isEmpty())
    }

    @Test
    fun markdownFormattingClose_preservesInFlightBirthsAndNeverReplaysSettledChars() {
        val session = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
        session.updateSource("old ", true, now = 0L)
        session.observe("p", "old ", 0, 0L)

        // Stream opening bold syntax "**word"
        session.updateSource("old **word", true, now = 50L)
        val whileOpen = session.observe("p", "old **word", 0, 50L)
        assertTrue(whileOpen.isNotEmpty())
        val wordStartBirth = whileOpen.first { it.start <= 6 && it.end > 6 }.birthMs

        // Closing "**" turns raw "old **word**" into displayed "old word"
        session.updateSource("old **word**", true, now = 80L)
        val afterClose = session.observe("p", "old word", 0, 80L)
        assertTrue("in-flight 'word' should keep animating smoothly instead of popping to 100%", afterClose.isNotEmpty())
        assertEquals(4, afterClose.first().start)
        assertEquals(wordStartBirth, afterClose.first().birthMs)

        // Once settled, formatting rewrite must NEVER replay old text
        session.updateSource("old **word**!", true, now = 400L)
        val afterSettled = session.observe("p", "old word!", 0, 400L)
        assertEquals(1, afterSettled.size)
        assertEquals(8, afterSettled.single().start)
        assertEquals(9, afterSettled.single().end)
    }

    @Test
    fun pendingBlockPromotion_preservesBirthTimelineAcrossKeyChange() {
        val session = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
        session.updateSource("intro", true, now = 0L)
        session.observe("pending:0", "intro", 0, 0L)
        session.updateSource("intro hello", true, now = 50L)
        val pendingBuckets = session.observe("pending:0", "intro hello", 0, 50L)
        assertTrue(pendingBuckets.isNotEmpty())

        // Promote pending leaf at sourceStart=0 to committed block key "block:0"
        session.updateSource("intro hello\n\nnext", true, now = 80L)
        val promotedBuckets = session.observe("block:0", "intro hello", 0, 80L)
        assertEquals(pendingBuckets.first().birthMs, promotedBuckets.first().birthMs)
        assertEquals(pendingBuckets.first().start, promotedBuckets.first().start)
    }

    @Test
    fun unicodeGraphemeClusters_neverSplitEmojiZwjFlagsOrCombiningMarks() {
        val sample = "中文👨‍👩‍👧‍👦🇨🇳e\u0301\u0302 مرحبا!"
        val boundaries = graphemeClusterBoundaries(sample)
        // Verify every boundary pair reconstructs the exact original string and keeps clusters intact
        val clusters = (0 until boundaries.size - 1).map { i ->
            sample.substring(boundaries[i], boundaries[i + 1])
        }
        assertEquals(sample, clusters.joinToString(""))
        assertTrue("ZWJ family emoji must be single cluster", "👨‍👩‍👧‍👦" in clusters)
        assertTrue("Flag emoji must be single cluster", "🇨🇳" in clusters)
        assertTrue("Combining marks must stay attached to base letter", "e\u0301\u0302" in clusters)

        // Snapping from inside any complex cluster must never split it
        val familyStart = sample.indexOf("👨‍👩‍👧‍👦")
        val familyEnd = familyStart + "👨‍👩‍👧‍👦".length
        for (mid in (familyStart + 1) until familyEnd) {
            assertEquals(familyEnd, snapToGraphemeBoundary(sample, mid))
        }
    }

    @Test
    fun extendingAnimatedGrapheme_keepsExtendedClusterClear() {
        listOf("👩" to "👩‍💻", "e" to "e\u0301", "\uD83D" to "😀").forEach { (initial, extended) ->
            val session = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
            session.updateSource("a", true, now = 0L)
            session.observe("p", "a", 0, 0L)
            session.updateSource("a$initial", true, now = 10L)
            session.observe("p", "a$initial", 0, 10L)
            session.updateSource("a${extended}b", true, now = 20L)
            val buckets = session.observe("p", "a${extended}b", 0, 20L)
            assertEquals(1, buckets.size)
            assertEquals(1 + extended.length, buckets.single().start)
            assertEquals(2 + extended.length, buckets.single().end)
        }
    }

    @Test
    fun forceSettle_immediatelyClearsActiveAnimationsOnUserStop() {
        val session = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
        session.updateSource("a", true, now = 0L)
        session.observe("p", "a", 0, 0L)
        session.updateSource("a long streaming suffix", true, now = 10L)
        assertTrue(session.observe("p", "a long streaming suffix", 0, 10L).isNotEmpty())
        assertTrue(session.hasActiveAnimations(10L))

        session.forceSettle(20L)
        assertFalse(session.hasActiveAnimations(20L))
        assertTrue(session.observe("p", "a long streaming suffix", 0, 20L).isEmpty())
    }

    @Test
    fun thinkingPreviewWindowShift_onlyNewSuffixFades() {
        val session = StreamingRevealSession(fadeDurationMs = 160L, baseStaggerMs = 12f)
        val original = "a".repeat(4_100)
        session.updateSource(original, true, 0L)
        val before = pendingThinkingPreview(original)
        assertTrue(session.observe("pending", before, 100, 0L, windowPrefixLength = 2).isEmpty())

        session.updateSource(original + "new", true, 50L)
        val after = pendingThinkingPreview(original + "new")
        val buckets = session.observe("pending", after, 103, 50L, windowPrefixLength = 2)
        assertTrue(buckets.isNotEmpty())
        assertEquals(after.length - 3, buckets.first().start)
        assertEquals(after.length, buckets.last().end)
    }

    @Test
    fun revealStart_nearScanMatchesFullScanAcrossClusters() {
        val family = "👨‍👩‍👧‍👦"
        val flag = "🇨🇳"
        val accented = "e\u0301\u0302"
        val unit = "推理 text $family$flag$accented 한국어 ✔️\r\n"
        val text = unit.repeat(40)
        val graphemes = java.util.regex.Pattern.compile("\\X")
        fun fullScan(appendedAt: Int): Int {
            val matcher = graphemes.matcher(text)
            while (matcher.find()) {
                if (matcher.start() >= appendedAt) return matcher.start()
                if (matcher.end() > appendedAt) return matcher.end()
            }
            return text.length
        }

        for (appendedAt in 0..text.length) {
            assertEquals("appendedAt=$appendedAt", fullScan(appendedAt), streamingRevealStart(text, appendedAt))
        }
    }

    @Test
    fun highSpeedAppend_preservesDistinctPerGraphemeBirthsWithout10msClumping() {
        val session = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
        session.updateSource("前置", true, now = 0L)
        session.observe("p", "前置", 0, 0L)

        // Burst of 24 characters forces timeline compression (~4-10ms per char)
        val suffix = "连续流式晕染出字测试不应该被十毫秒分桶焊成块状"
        session.updateSource("前置$suffix", true, now = 20L)
        val buckets = session.observe("p", "前置$suffix", 0, 20L)

        // Every grapheme must retain its own distinct birth timestamp (no 2-4 char quantum clumping)
        assertEquals(suffix.length, buckets.size)
        for (i in 1 until buckets.size) {
            assertTrue("expected strictly increasing birth at $i", buckets[i].birthMs > buckets[i - 1].birthMs)
        }
    }

    @Test
    fun markdownSyntaxCloseWithNewTrailingChars_animatesNewCharsEvenWhenRenderedTextShrinks() {
        val session = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
        session.updateSource("前文 ", true, now = 0L)
        session.observe("p", "前文 ", 0, 0L)

        // Opening bold "**重" arrives
        session.updateSource("前文 **重", true, now = 40L)
        val openBuckets = session.observe("p", "前文 **重", 0, 40L)
        val zhongBirth = openBuckets.first { it.start == 5 }.birthMs

        // Closing "**" and new char "点" arrive in the same commit:
        // rendered text shrinks from "前文 **重" (len 6) to "前文 重点" (len 5),
        // yet "点" is brand new and MUST animate instead of popping in at 100%.
        session.updateSource("前文 **重点**", true, now = 70L)
        val closeBuckets = session.observe("p", "前文 重点", 0, 70L)
        val zhongAfter = closeBuckets.firstOrNull { it.start == 3 && it.end == 4 }
        val dianAfter = closeBuckets.firstOrNull { it.start == 4 && it.end == 5 }
        assertTrue("in-flight '重' must preserve its birth", zhongAfter != null && zhongAfter.birthMs == zhongBirth)
        assertTrue("newly arrived '点' must animate instead of popping in", dianAfter != null && dianAfter.birthMs >= 70L)
    }

    @Test
    fun markdownHeadingAndListPrefixRewrite_animatesNewlyArrivedText() {
        val session = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
        session.updateSource("", true, now = 0L)

        // First commit only has heading marker "#"
        session.updateSource("#", true, now = 20L)
        session.observe("h", "#", 0, 20L)

        // Next commit parses "# 标题" into rendered text "标题" (matched == 0 against "#")
        session.updateSource("# 标题", true, now = 50L)
        val buckets = session.observe("h", "标题", 0, 50L)
        assertEquals(2, buckets.size)
        assertEquals(0, buckets.first().start)
        assertEquals(2, buckets.last().end)
    }

    @Test
    fun newLeafWithMarkdownPrefixStraddlingBaseline_onlyAnimatesNewSuffix() {
        val session = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
        session.updateSource("前段\n\n## 标题", true, now = 0L)
        session.observe("prev", "前段", 0, 0L)

        // New chars appended to a heading block that mounts for the first time with baseline inside "## 标题"
        session.updateSource("前段\n\n## 标题新字", true, now = 50L)
        val buckets = session.observe("h", "标题新字", sourceStart = 4, now = 50L, newLeafBaseline = 9)
        assertEquals(2, buckets.size)
        assertEquals(2, buckets.first().start)
        assertEquals(4, buckets.last().end)
    }

    @Test
    fun blurAndSharpCurves_areContinuousMonotonicWithNoHardCutoffCliff() {
        var prevThinPerceived = -1f
        var prevDensePerceived = -1f
        for (step in 0..100) {
            val e = step / 100f
            val sharp = streamingRevealSharpAlpha(e, useBlur = true)
            val blur = streamingRevealBlurWeight(e)
            assertTrue("sharp must stay in [0,1]", sharp in 0f..1f)
            assertTrue("blur must stay in [0,0.40]", blur in 0f..0.40f)
            val thinPerceived = 1f - (1f - sharp) * (1f - 0.55f * blur)
            val densePerceived = 1f - (1f - sharp) * (1f - 0.85f * blur)
            assertTrue("thin perceived opacity must be monotonic at step $step", thinPerceived >= prevThinPerceived - 1e-5f)
            assertTrue("dense perceived opacity must be monotonic at step $step", densePerceived >= prevDensePerceived - 1e-5f)
            prevThinPerceived = thinPerceived
            prevDensePerceived = densePerceived
        }
        assertEquals(0f, streamingRevealBlurWeight(0f), 1e-5f)
        assertEquals(0f, streamingRevealBlurWeight(1f), 1e-5f)
        assertEquals(1f, streamingRevealSharpAlpha(1f, useBlur = true), 1e-5f)
    }

    @Test
    fun buildLineMaskStops_preservesSettledTextAndSealsUnbornTrailingChars() {
        val spans = listOf(
            RevealGraphemeSpan(left = 80f, right = 120f, alpha = 0.8f),
            RevealGraphemeSpan(left = 120f, right = 160f, alpha = 0.4f),
            RevealGraphemeSpan(left = 160f, right = 200f, alpha = 0f)
        )
        val stops = buildLineMaskStops(
            maskLeft = 0f,
            maskRight = 400f,
            spans = spans,
            hasSettledLeft = true,
            hasSettledRight = false,
            settledLeftAlpha = 1f,
            settledRightAlpha = 1f
        )!!

        // Positions must be monotonic in [0, 1]
        for (i in 1 until stops.positions.size) {
            assertTrue(stops.positions[i] >= stops.positions[i - 1])
        }
        assertEquals(0f, stops.positions.first(), 1e-5f)
        assertEquals(1f, stops.positions.last(), 1e-5f)
        // Left settled region starts at full alpha (255)
        assertEquals(255, stops.colors.first() ushr 24)
        // Trailing unborn region ends at exact 0 alpha
        assertEquals(0, stops.colors.last() ushr 24)
    }

    @Test
    fun highSpeedModel_above400Cps_remainsStrictlyMonotonicWithoutOutOfOrderGaps() {
        val timeline = StreamingRevealTimeline(maxBacklogMs = 280L)
        var prevLastBirthUs = Long.MIN_VALUE
        var nowMs = 1_000L

        // Simulate 1000 cps commits (40 chars every 40ms) plus a sudden 300-char burst followed by a new paragraph.
        val batches = List(25) { 40 } + listOf(300, 60, 40, 40)
        for (count in batches) {
            val birthsUs = timeline.scheduleMicros(graphemeCount = count, baseStaggerMs = 12f, nowMs = nowMs)
            assertEquals(count, birthsUs.size)
            assertTrue(
                "batch at $nowMs must never rewind before previous batch tail ($prevLastBirthUs vs ${birthsUs.first()})",
                birthsUs.first() > prevLastBirthUs
            )
            for (i in 1 until birthsUs.size) {
                assertTrue("strictly increasing birthUs at $i", birthsUs[i] > birthsUs[i - 1])
            }
            val leadMs = (birthsUs.last() / 1_000L) - nowMs
            assertTrue("backlog must stay bounded (got ${leadMs}ms at $nowMs)", leadMs <= 300L)
            prevLastBirthUs = birthsUs.last()
            nowMs += 40L
        }
    }

    @Test
    fun highSpeedModel_steadyStream_maintainsUniformPaceWithoutSawtoothSpeedJumps() {
        val timeline = StreamingRevealTimeline(maxBacklogMs = 280L)
        val batchStepsUs = mutableListOf<Double>()
        var nowMs = 0L

        // 800 cps delivered in 40ms commits (32 chars each -> ideal step = 1250us/char)
        repeat(40) {
            val birthsUs = timeline.scheduleMicros(graphemeCount = 32, baseStaggerMs = 16f, nowMs = nowMs)
            val avgStepUs = (birthsUs.last() - birthsUs.first()).toDouble() / (birthsUs.size - 1)
            batchStepsUs += avgStepUs
            nowMs += 40L
        }

        // After warm-up (~15 commits), steady-state step should track ~1250us/char smoothly with tight variance.
        val steady = batchStepsUs.drop(15)
        val minStep = steady.min()
        val maxStep = steady.max()
        assertTrue("expected steady step near 1250us, got $minStep..$maxStep", minStep in 900.0..1500.0)
        assertTrue("expected no sawtooth jumps (ratio=${maxStep / minStep})", maxStep / minStep < 1.35)
    }

    @Test
    fun sharedTimeline_newSessionAttach_doesNotRewindEarlierInFlightBirths() {
        val shared = StreamingRevealTimeline(maxBacklogMs = 280L)
        val thinking = StreamingRevealSession(fadeDurationMs = 160L, baseStaggerMs = 12f, timeline = shared, ownsTimeline = false)
        val answer = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f, timeline = shared, ownsTimeline = false)

        thinking.updateSource("", true, now = 0L)
        thinking.updateSource("thinking step one", true, now = 20L)
        val thinkingBuckets = thinking.observe("t", "thinking step one", 0, 20L)
        val thinkingTailUs = thinkingBuckets.last().birthUs

        // Answer mounts while thinking tail is still queued in the future; shared timeline must not rewind.
        answer.updateSource("", true, now = 40L)
        answer.updateSource("answer start", true, now = 40L)
        val answerBuckets = answer.observe("a", "answer start", 0, 40L)
        assertTrue(
            "answer birthUs (${answerBuckets.first().birthUs}) must follow thinking tail ($thinkingTailUs)",
            answerBuckets.first().birthUs > thinkingTailUs
        )
    }

    @Test
    fun pendingMultiNodePromotion_inheritsInFlightBirthsForSubsequentNodes() {
        val session = StreamingRevealSession(fadeDurationMs = 160L, baseStaggerMs = 12f)
        session.updateSource("", true, now = 0L)
        val rawBlock = "first paragraph\n\nsecond paragraph"
        session.updateSource(rawBlock, true, now = 20L)
        val pendingBuckets = session.observe(0 to "pending:0", rawBlock, sourceStart = 0, now = 20L)
        val secondStartOffset = rawBlock.indexOf("second")
        val secondBirthInPending = pendingBuckets.first { it.start <= secondStartOffset && it.end > secondStartOffset }.birthUs

        // Promote pending raw text into two separate Markdown paragraph nodes at sourceStart=0 and sourceStart=17.
        val node0 = session.observe(0 to 0, "first paragraph", sourceStart = 0, now = 50L, newLeafBaseline = rawBlock.length)
        val node1 = session.observe(0 to secondStartOffset, "second paragraph", sourceStart = secondStartOffset, now = 50L, newLeafBaseline = rawBlock.length)

        assertTrue(node0.isNotEmpty())
        assertTrue("second promoted node must preserve in-flight animation instead of popping to 100%", node1.isNotEmpty())
        assertEquals(secondBirthInPending, node1.first().birthUs)
    }

    @Test
    fun streamEndFlush_withoutTextChangeOnTerminalFrame_stillAnimatesPendingLeaf() {
        val session = StreamingRevealSession(fadeDurationMs = 210L, baseStaggerMs = 16f)
        session.updateSource("", true, now = 0L)
        session.updateSource("first\n\nfinal tail", true, now = 20L)
        session.observe("first", "first", sourceStart = 0, now = 20L)

        // Stream completes without changing text on the terminal frame, and IncrementalChatMarkdown flushes the tail.
        session.updateSource("first\n\nfinal tail", false, now = 35L)
        val tailBuckets = session.observe("tail", "final tail", sourceStart = 7, now = 35L, newLeafBaseline = 5)
        assertTrue("final flushed tail should animate smoothly instead of popping in", tailBuckets.isNotEmpty())
        assertEquals(0, tailBuckets.first().start)
        assertEquals("final tail".length, tailBuckets.last().end)
    }
}
