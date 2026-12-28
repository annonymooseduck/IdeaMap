package com.hinz.ideamap.ui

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
        assertNull(timing.rangeAt(-1))
        assertNull(timing.rangeAt(999))
        assertEquals("Alpha\nline", text.substring(timing.rangeAt(1000)!!))
        assertEquals("Alpha\nline", text.substring(timing.rangeAt(1999)!!))
        assertNull(timing.rangeAt(2000))
        assertNull(timing.rangeAt(3999))
        assertEquals("Beta", text.substring(timing.rangeAt(4000)!!))
        assertEquals("Gamma", text.substring(timing.rangeAt(5000)!!))
        assertEquals("Alpha\nline", text.substring(timing.rangeAt(1200)!!))
        assertNull(timing.rangeAt(6000))
    }

    @Test fun subMillisecondFrameStartsDoNotHighlightBeforeThePassage() {
        val timing = checkNotNull(transcriptPlaybackTiming("Alpha", listOf(TimedSection("Alpha", 17, 40)), 16_000))
        assertNull(timing.rangeAt(1))
        assertEquals(0..4, timing.rangeAt(2))
        assertNull(timing.rangeAt(3))
    }

    @Test fun shorterSectionsCanAlignAcrossExistingParagraphBreaks() {
        val text = "Alpha beta\n\nGamma delta"
        val sections = listOf(
            TimedSection("Alpha", 0, 1000),
            TimedSection("beta Gamma", 1000, 2000),
            TimedSection("delta", 2000, 3000),
        )
        val timing = checkNotNull(transcriptPlaybackTiming(text, sections, 1000))
        assertEquals("beta\n\nGamma", text.substring(timing.rangeAt(1000)!!))
        assertEquals("delta", text.substring(timing.rangeAt(2000)!!))
    }

    @Test fun unverifiedTextAndOverlappingSectionsHaveNoTiming() {
        val sections = listOf(TimedSection("Alpha", 0, 1000), TimedSection("Bravo", 1000, 2000))
        assertNull(transcriptPlaybackTiming("Alpha\n\nEdited", sections, 1000))
        assertNull(transcriptPlaybackTiming("Alpha\n\nBravo\n\nExtra", sections, 1000))
        assertNull(transcriptPlaybackTiming("Alpha", sections, 1000))
        assertNull(transcriptPlaybackTiming("Alpha\n\nBravo", sections, 0))
        assertNull(transcriptPlaybackTiming("Alpha\n\nBravo", sections.map { it.copy(start = 0) }, 1000))
    }
}
