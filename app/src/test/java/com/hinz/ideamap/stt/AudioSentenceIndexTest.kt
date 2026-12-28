package com.hinz.ideamap.stt

import com.hinz.ideamap.audio.WavFile
import java.io.File
import kotlin.io.path.createTempDirectory
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AudioSentenceIndexTest {
    private val rate = 16_000
    private val sentencePair = TimedSection(
        text = "First.  Second.",
        start = 0,
        end = 10_000,
        sentences = listOf(SentenceSpan(100, 900, 0, 6), SentenceSpan(2_000, 9_000, 8, 15)),
    )

    @Test fun legacyRowsResumeAndAnAttemptedFallbackIsKept() = withAudio(20_000) { audio ->
        val legacy = listOf(sentencePair.copy(sentences = null), TimedSection("One passage.", 10_000, 20_000))
        AudioLinks.save(audio, rate, legacy)
        assertEquals(legacy, AudioLinks.read(audio, rate))
        assertFalse(AudioLinks.sentenceScanComplete(audio, legacy))

        val checkpoint = listOf(sentencePair, legacy.last())
        AudioLinks.save(audio, rate, checkpoint)
        val resumed = AudioLinks.read(audio, rate)
        assertEquals(checkpoint, resumed)
        assertFalse(AudioLinks.sentenceScanComplete(audio, resumed))

        val finished = listOf(resumed.first(), resumed.last().copy(sentences = emptyList()))
        AudioLinks.save(audio, rate, finished)
        val reloaded = AudioLinks.read(audio, rate)
        assertEquals(finished, reloaded)
        assertTrue(AudioLinks.sentenceScanComplete(audio, reloaded))
        assertEquals(AudioRange(0, 625), AudioLinks.match("Second", reloaded, rate))
    }

    @Test fun fineIndexKeepsOnlyTheParentTiming() = withAudio(10_000) { audio ->
        AudioLinks.save(audio, rate, listOf(sentencePair), fine = true)
        assertEquals(listOf(sentencePair.copy(sentences = null)), AudioLinks.read(audio, rate, fine = true))
        assertFalse(JSONObject(AudioLinks.file(audio, fine = true).readText())
            .getJSONArray("sections").getJSONObject(0).has("sentences"))
    }

    @Test fun malformedChildrenKeepTheLegacyParentAndAllowRetry() = withAudio(10_000) { audio ->
        val cases = listOf(
            """[{"start":100,"end":900,"first":0,"endExclusive":6},{"start":800,"end":9000,"first":8,"endExclusive":15}]""",
            """[{"start":100,"end":900,"first":0,"endExclusive":6},{"start":2000,"end":9000,"first":9,"endExclusive":15}]""",
            """[{"start":100,"end":900,"first":0,"endExclusive":6},{"start":2000,"end":11000,"first":8,"endExclusive":15}]""",
            """[{"start":100.5,"end":900,"first":0,"endExclusive":6},{"start":2000,"end":9000,"first":8,"endExclusive":15}]""",
            """[{"start":100,"end":900,"first":0,"endExclusive":4294967302},{"start":2000,"end":9000,"first":8,"endExclusive":15}]""",
        )
        AudioLinks.save(audio, rate, listOf(sentencePair))
        val index = AudioLinks.file(audio)
        val json = JSONObject(index.readText())
        val parent = json.getJSONArray("sections").getJSONObject(0)
        for (children in cases) {
            parent.put("sentences", JSONArray(children))
            index.writeText(json.toString())
            val reloaded = AudioLinks.read(audio, rate)
            assertEquals(children, listOf(sentencePair.copy(sentences = null)), reloaded)
            assertFalse(AudioLinks.sentenceScanComplete(audio, reloaded))
        }
    }

    @Test fun whitespaceAndOverlappingOffsetsCannotBeHighlighted() {
        val spans = checkNotNull(sentencePair.sentences)
        val first = spans.first()
        val second = spans.last()
        assertTrue(verifiedSentenceSpans(sentencePair.copy(sentences = listOf(first, second.copy(first = 7)))).isEmpty())
        assertTrue(verifiedSentenceSpans(sentencePair.copy(sentences = listOf(first, second.copy(first = 5)))).isEmpty())
        assertTrue(verifiedSentenceSpans(sentencePair.copy(sentences = listOf(first))).isEmpty())
        assertEquals(sentencePair.sentences, verifiedSentenceSpans(sentencePair))
    }

    @Test fun exactPcmWindowsReadOnlyTheRequestedFrames() {
        val audio = File.createTempFile("ideamap-exact-window", ".wav")
        try {
            WavFile.create(audio, rate)
            audio.appendBytes(byteArrayOf(0, 0, 0, 16, 0, 32, 0, -16))
            WavFile.repair(audio, rate)
            PcmChunkReader(audio, rate).use { reader ->
                assertArrayEquals(floatArrayOf(0.125f, 0.25f), reader.readFrames(1, 3), 0f)
                assertArrayEquals(floatArrayOf(-0.125f), reader.readFrames(3, 4), 0f)
                assertThrows(IllegalArgumentException::class.java) { reader.readFrames(2, 5) }
            }
        } finally {
            audio.delete()
        }
    }

    private inline fun withAudio(frames: Int, block: (File) -> Unit) {
        val directory = createTempDirectory("ideamap-sentence-index").toFile()
        try {
            val audio = File(directory, "fictional.wav").apply { writeBytes(ByteArray(44 + 2 * frames)) }
            block(audio)
        } finally {
            directory.deleteRecursively()
        }
    }
}
