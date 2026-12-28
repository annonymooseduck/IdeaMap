package com.hinz.ideamap.ui

import com.hinz.ideamap.stt.SentenceSpan
import com.hinz.ideamap.stt.TimedSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranscriptPlaybackTimingTest {
    @Test fun silenceAndSectionBoundariesFollowThePlaybackPosition() {
        val text = "Alpha\nline\n\nBeta\n\nGamma"
        val sections = listOf(
            TimedSection("Alpha\nline", 16_000, 32_000),
            TimedSection("  ", 32_000, 48_000),
            TimedSection("Beta", 64_000, 80_000),
            TimedSection("Gamma", 80_000, 96_000),
        )
        val timing = checkNotNull(transcriptPlaybackTiming(text, sections, 16_000))
        assertNull(timing.passageAt(-1)?.textRange)
        assertNull(timing.passageAt(999)?.textRange)
        assertEquals("Alpha\nline", text.substring(timing.passageAt(1000)?.textRange!!))
        assertEquals("Alpha\nline", text.substring(timing.passageAt(1999)?.textRange!!))
        assertNull(timing.passageAt(2000)?.textRange)
        assertNull(timing.passageAt(3999)?.textRange)
        assertEquals("Beta", text.substring(timing.passageAt(4000)?.textRange!!))
        assertEquals("Gamma", text.substring(timing.passageAt(5000)?.textRange!!))
        assertEquals("Alpha\nline", text.substring(timing.passageAt(1200)?.textRange!!))
        assertNull(timing.passageAt(6000)?.textRange)
    }

    @Test fun subMillisecondFrameStartsDoNotHighlightBeforeThePassage() {
        val timing = checkNotNull(transcriptPlaybackTiming("Alpha", listOf(TimedSection("Alpha", 17, 40)), 16_000))
        assertNull(timing.passageAt(1)?.textRange)
        assertEquals(0..4, timing.passageAt(2)?.textRange)
        assertNull(timing.passageAt(3)?.textRange)
    }

    @Test fun shorterSectionsCanAlignAcrossExistingParagraphBreaks() {
        val text = "Alpha beta\n\nGamma delta"
        val sections = listOf(
            TimedSection("Alpha", 0, 1000),
            TimedSection("beta Gamma", 1000, 2000),
            TimedSection("delta", 2000, 3000),
        )
        val timing = checkNotNull(transcriptPlaybackTiming(text, sections, 1000))
        assertEquals("beta\n\nGamma", text.substring(timing.passageAt(1000)?.textRange!!))
        assertEquals("delta", text.substring(timing.passageAt(2000)?.textRange!!))
    }

    @Test fun unverifiedTextAndOverlappingSectionsHaveNoTiming() {
        val sections = listOf(TimedSection("Alpha", 0, 1000), TimedSection("Bravo", 1000, 2000))
        assertNull(transcriptPlaybackTiming("Alpha\n\nEdited", sections, 1000))
        assertNull(transcriptPlaybackTiming("Alpha\n\nBravo\n\nExtra", sections, 1000))
        assertNull(transcriptPlaybackTiming("Alpha", sections, 1000))
        assertNull(transcriptPlaybackTiming("Alpha\n\nBravo", sections, 0))
        assertNull(transcriptPlaybackTiming("Alpha\n\nBravo", sections.map { it.copy(start = 0) }, 1000))
    }

    @Test fun sentenceTimingWinsOnlyWithinVerifiedSectionsAndPreservesTheirSilence() {
        val text = "Short.\n\nA much longer line.\n\nMore text here."
        val section = "Short. A much longer line."
        val regular = listOf(
            TimedSection(section, 0, 3_500, listOf(
                SentenceSpan(150, 400, 0, 6),
                SentenceSpan(1_200, 3_000, 7, section.length),
            )),
            TimedSection("More text here.", 3_500, 6_000),
        )
        val fine = listOf(
            TimedSection("Short.", 0, 1_000),
            TimedSection("A much longer line.", 1_000, 3_300),
            TimedSection("More text", 3_800, 4_300),
            TimedSection("here.", 5_200, 5_700),
        )
        val timing = checkNotNull(transcriptPlaybackTiming(text, regular, 1_000, fine))
        assertNull(timing.passageAt(149))
        assertEquals("Short.", text.substring(timing.passageAt(150)!!.textRange))
        assertEquals(true, timing.passageAt(399)!!.isSentence)
        assertNull(timing.passageAt(400))
        assertEquals("A much longer line.", text.substring(timing.passageAt(1_200)!!.textRange))
        assertNull(timing.passageAt(3_000))
        assertEquals(false, timing.passageAt(4_000)!!.isSentence)
        assertEquals("More text", text.substring(timing.passageAt(4_000)!!.textRange))
        assertNull(timing.passageAt(4_300))
        assertEquals("here.", text.substring(timing.passageAt(5_200)!!.textRange))
        assertEquals(150L, timing.startTimesMs[0])
        assertEquals(1_200L, timing.startTimesMs[8])
        assertEquals("Short.", text.substring(timing.passageAt(200)!!.textRange))
    }

    @Test fun malformedSentenceOffsetsAndEditedTextDoNotCreateHighlights() {
        val regular = listOf(TimedSection("First. Last.", 0, 3_000, listOf(
            SentenceSpan(0, 800, 0, 5),
            SentenceSpan(1_100, 3_000, 7, 12),
        )))
        val timing = checkNotNull(transcriptPlaybackTiming("First. Last.", regular, 1_000))
        assertEquals(false, timing.passageAt(500)!!.isSentence)
        assertEquals(0..11, timing.passageAt(500)!!.textRange)
        assertNull(transcriptPlaybackTiming("First. Edited.", regular, 1_000))
    }

    @Test fun sentenceBoundariesCanFallWithinTheSameWhitespaceToken() {
        val regular = listOf(TimedSection("一。二。", 0, 3_000, listOf(
            SentenceSpan(0, 800, 0, 2),
            SentenceSpan(1_000, 2_500, 2, 4),
        )))
        val timing = checkNotNull(transcriptPlaybackTiming("一。二。", regular, 1_000))
        assertEquals(0..1, timing.passageAt(500)!!.textRange)
        assertEquals(2..3, timing.passageAt(2_000)!!.textRange)
    }

    @Test fun crossingFinePassageOnlyHighlightsTheUnrefinedTextAfterASentenceSection() {
        val text = "First. Second.\n\nThird."
        val regular = listOf(
            TimedSection("First. Second.", 0, 20_000, listOf(
                SentenceSpan(100, 8_000, 0, 6),
                SentenceSpan(12_000, 18_000, 7, 14),
            )),
            TimedSection("Third.", 20_000, 30_000),
        )
        val fine = listOf(
            TimedSection("First.", 0, 8_000),
            TimedSection("Second. Third.", 16_000, 24_000),
        )
        val timing = checkNotNull(transcriptPlaybackTiming(text, regular, 1_000, fine))
        assertNull(timing.passageAt(19_000))
        assertEquals("Third.", text.substring(timing.passageAt(21_000)!!.textRange))
        assertEquals(20_000L, timing.startTimesMs[16])
        assertNull(timing.passageAt(24_000))
    }
}
