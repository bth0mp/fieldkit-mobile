package com.bth0mp.fieldkit.mobile

import androidx.compose.ui.text.font.FontStyle
import org.junit.Assert.*
import org.junit.Test

class ReadingTest {
    @Test fun growthIsNotScrollingAndOnlyReturningToEndReattaches() {
        val end = ReadingPosition(2, 850)
        val earlier = ReadingPosition(2, 840)
        assertTrue(end.follow(true, end, atEnd = false))
        assertFalse(earlier.follow(true, end, atEnd = false))
        assertFalse(earlier.follow(false, earlier, atEnd = false))
        assertFalse(end.follow(false, earlier, atEnd = false))
        assertTrue(end.follow(false, earlier, atEnd = true))
        assertFalse(ReadingPosition(1, 999).follow(true, end, atEnd = false))
    }

    @Test fun onlyTheStartOfASendReturnsToTheEnd() {
        assertTrue(resumesFollowing(wasSending = false, sending = true))
        assertFalse(resumesFollowing(wasSending = true, sending = true))
        assertFalse(resumesFollowing(wasSending = true, sending = false))
        assertFalse(resumesFollowing(wasSending = false, sending = false))
    }

    @Test fun stopFreezesFirstSnapshotAndPreservesEvidence() {
        val stop = PartialReplyChoice("  ask ", "local", Passage("Guide", "body"))
        assertTrue(stop.request("half"))
        assertFalse(stop.request("later"))
        val partial = requireNotNull(stop.partial)
        assertEquals("half", partial.answer)
        assertEquals("ask", partial.question)
        assertEquals("body", partial.excerpt)
        assertTrue(partial.partial)
        assertEquals("  ask ", stop.draft)
        assertTrue(ThreadLog(turns = listOf(partial)).transcript().decodeToString().contains("Partial answer"))
        val empty = PartialReplyChoice("ask", "local", null)
        assertTrue(empty.request("  "))
        assertNull(empty.partial)
        assertFalse(empty.request("late"))
    }

    @Test fun keepIsSingleUseAndSaveFailureCanRetryWithoutAppendingTwice() {
        val stop = PartialReplyChoice("ask", "model", null)
        val original = ThreadLog(turns = listOf(Turn("one", "two", "model")))
        assertNull(stop.beginKeep(original))
        stop.request("incomplete")
        val first = requireNotNull(stop.beginKeep(original))
        assertNull(stop.beginKeep(first))
        assertFalse(stop.discard())
        stop.saveFailed()
        assertEquals(first, stop.beginKeep(original))
        assertEquals(2, first.turns.size)
        assertNull(stop.beginKeep(first))
        val discard = PartialReplyChoice("ask", "model", null)
        discard.request("incomplete")
        assertTrue(discard.discard())
        assertFalse(discard.discard())
        assertNull(discard.beginKeep(original))
    }

    @Test fun malformedFencesNeverSwallowLinesAndLargeRepliesStayLiteral() {
        val malformed = "before\n```do not hide me\ntext\n```or me"
        assertEquals(malformed, responseText(malformed).text)
        val large = "**word**".repeat(5000)
        assertEquals(large, responseText(large).text)
    }

    @Test fun partialIsNeverRecalledOrUsedToReachFurtherBack() {
        val old = Turn("old", "old", "m")
        val partial = Turn("ask", "incomplete", "m", partial = true)
        val latest = Turn("next", "ok", "m")
        for (mode in Recall.entries) {
            val options = ReplyOptions(memory = mode)
            assertTrue(options.history(listOf(old, partial), "more").isEmpty())
            assertEquals(listOfNotNull(latest.takeUnless { mode == Recall.Off }),
                options.history(listOf(old, partial, latest), "more"))
        }
    }

    @Test fun partialLabelsSurviveSearchShareAndExport() {
        val turn = Turn("ask", "unfinished", "local", partial = true)
        val thread = ThreadLog(turns = listOf(turn), project = "example")
        assertEquals("Partial answer", searchTurns(listOf(thread), "unfinished").single().field)
        assertEquals("Partial answer\nunfinished", TextShare.answer(thread.id, 0, turn)?.text)
        assertTrue(projectExport("example", listOf(thread)).bytes.decodeToString().contains("Partial answer\n  unfinished"))
        assertEquals("unfinished", turn.copy(partial = false).labeledAnswer)
    }

    @Test fun fireRequiresAllVisibilityAndPowerConditions() {
        assertTrue(runFire(true, true, false, false, 1f))
        assertFalse(runFire(false, true, false, false, 1f))
        assertFalse(runFire(true, false, false, false, 1f))
        assertFalse(runFire(true, true, true, false, 1f))
        assertFalse(runFire(true, true, false, BatteryMode.Auto.active(true), 1f))
        assertFalse(runFire(true, true, false, false, 0f))
    }

    @Test fun clockTargetsRegularDeadlinesAndSkipsMissedSlots() {
        // Synthetic vsync times, not measured frames. Wake a little before the next slot.
        assertEquals(28L, fireDelayMillis(0L))
        assertEquals(28L, fireDelayMillis(33_333_333L))
        assertEquals(28L, fireDelayMillis(66_666_666L))
        assertEquals(28L, fireDelayMillis(4_000_000_000L))
        assertEquals(18L, fireDelayMillis(510_000_000L))
        for (time in 0L..4_000_000_000L step 1_000_000L) assertTrue(fireDelayMillis(time) in 1L..33L)
    }

    @Test fun returningToTheBannerDoesNotRenewTheIdleBudget() {
        var now = 90_000_000_000L
        val fire = FireAttention { now }
        assertFalse(fire.rested())
        now += FIRE_REST_NANOS - 1
        assertFalse(fire.rested())
        // Focus leaves and returns. Neither is a user interaction in this window.
        now += 1
        assertTrue(fire.rested())
        now += FIRE_REST_NANOS
        assertTrue(fire.rested())
        fire.touched()
        assertFalse(fire.rested())
        now += FIRE_REST_NANOS
        assertTrue(fire.rested())
    }

    @Test fun onlyAnInteractionInThisWindowMovesTheDeadline() {
        var now = 0L
        val first = FireAttention { now }
        val second = FireAttention { now }
        now += FIRE_REST_NANOS / 2
        second.touched()
        now += FIRE_REST_NANOS / 2
        assertTrue(first.rested())
        assertFalse(second.rested())
        now += FIRE_REST_NANOS / 2
        assertTrue(second.rested())
    }

    @Test fun theFireRestsAfterTwentySecondsWithoutATouch() {
        assertFalse(fireResting(0L))
        assertFalse(fireResting(19_999_999_999L))
        assertTrue(fireResting(20_000_000_000L))
        assertTrue(fireResting(Long.MAX_VALUE))
    }

    @Test fun appearanceDefaultsAndRestoredPreferences() {
        assertEquals(Appearance(false, false, true), Appearance.load(emptyMap<String, Any>()))
        assertEquals(Appearance(true, true, false), Appearance.load(mapOf(
            "reduceFire" to true, "largeChat" to true, "formatChat" to false)))
    }

    @Test fun nestedBulletsNumberedItemsAndItalicsFormatAndUnbalancedMarkersStayAsTyped() {
        assertEquals("  • sub item", responseText("  - sub item").text)
        assertEquals("    • deeper", responseText("    * deeper").text)
        assertEquals("1. first\n2) second", responseText("1. first\n2) second").text)
        assertEquals("  3. nested", responseText("  3. nested").text)
        assertEquals("1. Step one", responseText("1. **Step** one").text)
        assertEquals("2024. was a year", responseText("2024. was a year").text)
        val styled = responseText("Use *this* word")
        assertEquals("Use this word", styled.text)
        assertTrue(styled.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
        assertEquals("*open only", responseText("*open only").text)
        assertEquals("**bold open", responseText("**bold open").text)
        assertEquals("`code open", responseText("`code open").text)
        assertEquals("price 2 * 3 * 4", responseText("price 2 * 3 * 4").text)
        assertEquals("a * b *", responseText("a * b *").text)
        assertEquals("• bold and soft", responseText("- **bold** and *soft*").text)
    }

    @Test fun aStarInsideACodeSpanDoesNotCloseAnItalicSpan() {
        val styled = responseText("*x `a*b` y*")
        assertEquals("x `a*b` y", styled.text)
        assertTrue(styled.spanStyles.any { it.item.fontStyle == FontStyle.Italic && it.start == 0 && it.end == 9 })
    }

    // A backtick inside a bold span is shown as bold text. It opens no code span, so it must not hide the
    // star that closes a later italic span on the same line.
    @Test fun aBacktickInsideBoldDoesNotHideALaterItalicCloser() {
        val styled = responseText("**a `b** *c* d`")
        assertEquals("a `b c d`", styled.text)
        assertTrue(styled.spanStyles.any { it.item.fontStyle == FontStyle.Italic && it.start == 5 && it.end == 6 })
    }

    // After such a bold span, a real code span inside the italic text still keeps its star.
    @Test fun codeSpansArePairedFromTheItalicOpenerOnwards() {
        val styled = responseText("**a `b** *x `p*q` y*")
        assertEquals("a `b x `p*q` y", styled.text)
        assertTrue(styled.spanStyles.any { it.item.fontStyle == FontStyle.Italic && it.start == 5 && it.end == 14 })
    }

    // The search keeps two lists and reads a line once. This compares it with the plain rule it stands for:
    // pair the backticks from the opener onwards and take the first star outside every pair.
    @Test fun theItalicCloserSearchMatchesPairingBackticksFromTheOpener() {
        fun plain(line: String, start: Int): Int {
            var inCode = false
            for (j in start until line.length) {
                if (line[j] == '`') inCode = if (inCode) false else line.indexOf('`', j + 1) >= 0
                else if (!inCode && line[j] == '*' && line[j - 1] != ' ' && line[j - 1] != '*' &&
                    line.getOrNull(j + 1) != '*') return j
            }
            return -1
        }
        val random = java.util.Random(7)
        var checked = 0
        repeat(3_000) {
            val line = String(CharArray(1 + random.nextInt(24)) { "*`a "[random.nextInt(4)] })
            val closers = ItalicClosers(line, FormatSteps())
            for (start in 1 until line.length) if (random.nextBoolean()) {
                assertEquals("\"$line\" from $start", plain(line, start), closers.from(start))
                checked++
            }
        }
        assertTrue("searches checked: $checked", checked > 10_000)
    }

    // Two long lines in which no italic span can be closed. In the first, no star can close one at all. In the
    // second, 5,461 stars that could close a span stand before 5,461 stars that open one. The search has to
    // pass them: once in all while its pointers only move forward, once for every opener if they start over.
    private val starLines = listOf("*a ".repeat(10_923).take(32_768), "a* ".repeat(5_461) + "*a ".repeat(5_461))

    // The search reports its own steps. At least one per character must arrive: a count of zero means the
    // italic search no longer reports its work, and the upper bound would then prove nothing.
    @Test fun aLongLineOfUnmatchedStarsIsFormattedInLinearWork() {
        for (raw in starLines) {
            val steps = FormatSteps()
            assertEquals(raw, responseText(raw, steps).text)
            assertTrue("steps ${steps.count} for \"${raw.take(6)}…\"", steps.count in raw.length..100_000)
        }
    }

    // The clock as well, because the step count comes from the search itself. A line of unmatched stars must
    // not take much longer than plain text of the same length. The earlier search read every later star again
    // for each star: about 60 million steps for the first line.
    @Test fun aLongLineOfUnmatchedStarsTakesAboutAsLongAsPlainText() {
        val plain = "ba ".repeat(10_923).take(32_768)
        for (stars in starLines) {
            repeat(20) { responseText(stars); responseText(plain) }
            var starTime = Long.MAX_VALUE
            var plainTime = Long.MAX_VALUE
            repeat(25) {
                var began = System.nanoTime()
                responseText(plain)
                plainTime = minOf(plainTime, System.nanoTime() - began)
                began = System.nanoTime()
                responseText(stars)
                starTime = minOf(starTime, System.nanoTime() - began)
            }
            val measured = "line of unmatched stars \"${stars.take(6)}…\" ${starTime / 1000} µs, plain text ${plainTime / 1000} µs"
            println("ReadingTest: $measured")
            assertTrue(measured, starTime < plainTime * 10 + 5_000_000)
        }
    }

    @Test fun formattingIsLocalLiteralAndLeavesCodeAlone() {
        val raw = "# Read\n- **bold**\n```\n# code\n```\n![x](https://invalid.example) <img>"
        val styled = responseText(raw)
        assertEquals("Read\n• bold\n# code\n![x](https://invalid.example) <img>", styled.text)
        assertTrue(styled.spanStyles.size >= 3)
        assertTrue(styled.getLinkAnnotations(0, styled.length).isEmpty())
        assertEquals("```\nunfinished", responseText("```\nunfinished").text)
    }
}
