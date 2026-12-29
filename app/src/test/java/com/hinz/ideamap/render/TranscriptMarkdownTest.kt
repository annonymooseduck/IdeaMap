package com.hinz.ideamap.render

import com.hinz.ideamap.audio.WavFile
import com.hinz.ideamap.cleanup.CleanupResult
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.data.TranscriptionStatus
import com.hinz.ideamap.stt.AudioLinks
import com.hinz.ideamap.stt.SentenceSpan
import com.hinz.ideamap.stt.TimedSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscriptMarkdownTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun requiresTheCurrentSavedSelectionAndCompletedTranscription() {
        val recording = Session("garden", 0, "", 16_000, rawTranscript = "Original text.", transcriptionStatus = TranscriptionStatus.DONE)
        val cleanup = CleanupResult("garden", status = "REVIEW", input = "Original text.", cleanText = "Reviewed text.")
        assertEquals("Reviewed text.", TranscriptMarkdown.selected(recording, cleanup))
        assertEquals("Original text.", TranscriptMarkdown.selected(recording, cleanup.copy(status = "RAW")))
        assertNull(TranscriptMarkdown.selected(recording, null))
        assertNull(TranscriptMarkdown.selected(recording, cleanup.copy(sessionId = "other")))
        assertNull(TranscriptMarkdown.selected(recording, cleanup.copy(input = "Earlier text.")))
        assertNull(TranscriptMarkdown.selected(recording, cleanup.copy(status = "INTERRUPTED")))
        assertNull(TranscriptMarkdown.selected(recording.copy(transcriptionStatus = TranscriptionStatus.FAILED), cleanup))
    }

    @Test fun retainsVerifiedSentenceAndPassageTimesAroundAnEdit() {
        val raw = "The first sentence. Keep the old wording.\n\nThe last sentence."
        val reviewed = "The first sentence. Change the wording.\n\nThe last sentence."
        val sections = listOf(
            TimedSection("The first sentence. Keep the old wording.", 1_000, 6_000, listOf(
                SentenceSpan(2_000, 3_000, 0, 19),
                SentenceSpan(4_000, 5_000, 20, 41),
            )),
            TimedSection("The last sentence.", 8_000, 10_000),
        )
        assertEquals(
            "**00:02** The first sentence. Change the wording.\n\n**00:08** The last sentence.",
            transcriptMarkdownBody(reviewed, raw, sections, 1_000),
        )
    }

    @Test fun keepsRepeatedLinesOnlyWhenTheirWholeSequenceCanBeAligned() {
        val raw = "Ready.\n\nReady.\n\nPlant the seeds."
        val sections = listOf(
            TimedSection("Ready.", 1_000, 2_000),
            TimedSection("Ready.", 3_000, 4_000),
            TimedSection("Plant the seeds.", 5_000, 6_000),
        )
        assertEquals("Ready.\n\n**00:05** Plant the seeds.",
            transcriptMarkdownBody("Ready.\n\nPlant the seeds.", raw, sections, 1_000))
        assertEquals("**00:01** Ready. **00:03** Ready.\n**00:05** Plant the seeds.",
            transcriptMarkdownBody("Ready. Ready.\nPlant the seeds.", raw, sections, 1_000))
    }

    @Test fun leavesMovedPassagesReadableWithoutAmbiguousTiming() {
        val raw = "Open the door.\n\nBring more chairs.\n\nPlant the seeds."
        val reviewed = "Bring more chairs.\n\nOpen the door.\n\nPlant the seeds."
        val sections = listOf(
            TimedSection("Open the door.", 1_000, 2_000),
            TimedSection("Bring more chairs.", 3_000, 4_000),
            TimedSection("Plant the seeds.", 5_000, 6_000),
        )
        assertEquals("Bring more chairs.\n\nOpen the door.\n\n**00:05** Plant the seeds.",
            transcriptMarkdownBody(reviewed, raw, sections, 1_000))
    }

    @Test fun escapesMarkdownWithoutReflowingTheReviewedText() {
        val raw = "1. Bring [[the note]].\n\n  <name> & a *literal* dash -."
        assertEquals(
            "1\\. Bring \\[\\[the note\\]\\].\n\n&#32;&#32;&lt;name&gt; &amp; a \\*literal\\* dash \\-.",
            transcriptMarkdownBody(raw, raw, emptyList(), 16_000),
        )
        assertEquals("\\# Garden \\[plan\\] &amp; notes", transcriptMarkdownLabel("# Garden [plan] & notes"))
    }

    @Test fun usesValidatedAudioSidecarsAndDropsTimesWhenTheFileChanges() {
        val raw = "Bring more chairs."
        val rate = 16_000
        val frames = 2 * rate
        val audio = files.newFile("fictional.wav")
        audio.writeBytes(WavFile.header(rate, frames * 2L) + ByteArray(frames * 2))
        AudioLinks.save(audio, rate, listOf(TimedSection(raw, rate.toLong(), frames.toLong())))
        val recording = Session("garden", 0, audio.path, rate, rawTranscript = raw, transcriptionStatus = TranscriptionStatus.DONE)
        assertEquals("**00:01** Bring more chairs.", transcriptMarkdownBody(recording, raw))
        audio.appendBytes(byteArrayOf(0, 0))
        assertEquals("Bring more chairs.", transcriptMarkdownBody(recording, raw))
    }
}
