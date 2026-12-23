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
}
