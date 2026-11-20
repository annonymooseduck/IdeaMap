package com.hinz.ideamap.render

import com.hinz.ideamap.stt.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AudioExcerptTest {
    private val quote = "we should build better maps and replay short audio quotes from the original recording"
    private val coarse = listOf(TimedSection(quote, 0, 640000))
    @Test fun longSupportedQuoteCanReplayAShortVerifiedExcerpt() {
        val fine = listOf(TimedSection("we should build better maps and replay short audio", 0, 128000),
            TimedSection("quotes from the original recording", 128000, 256000))
        assertEquals(AudioRange(0, 16000), AudioLinks.excerpt(quote, coarse, fine, 16000))
        val changedWindow = listOf(TimedSection("we should build better maps and replay", 128000, 256000))
        assertEquals(AudioRange(8000, 16000), AudioLinks.excerpt(quote, coarse, changedWindow, 16000))
    }
    @Test fun rewrittenAndRepeatedEvidenceDoesNotGainAPreciseLink() {
        val fine = listOf(TimedSection(quote, 0, 128000))
        assertNull(AudioLinks.excerpt("we should not build better maps", coarse, fine, 16000))
        assertNull(AudioLinks.excerpt(quote, coarse + TimedSection(quote, 640000, 1280000), fine, 16000))
        assertNull(AudioLinks.excerpt(quote, coarse, listOf(TimedSection("unrelated words", 0, 128000)), 16000))
    }
    @Test fun shortIndexesAreValidatedSeparatelyFromLegacyIndexes() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val audio = File(dir, "test.wav").apply { writeBytes(ByteArray(44 + 16000 * 16)) }
            AudioLinks.save(audio, 16000, listOf(TimedSection(quote, 0, 128000)), fine = true)
            assertTrue(AudioLinks.complete(audio, AudioLinks.read(audio, 16000, fine = true)))
            assertTrue(AudioLinks.read(audio, 16000).isEmpty())
            AudioLinks.save(audio, 16000, listOf(TimedSection(quote, 0, 160000)), fine = true)
            assertTrue(AudioLinks.read(audio, 16000, fine = true).isEmpty())
        } finally { dir.deleteRecursively() }
    }
}
