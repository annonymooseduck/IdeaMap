package com.hinz.ideamap.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SentenceAlignmentTest {
    private val rate = 8_000

    @Test fun alignsUnevenSentencesAndLeavesMeasuredPausesUnhighlighted() {
        val text = "First sentence.  The second sentence takes longer."
        val engine = FakeEngine("first sentence", "The second sentence takes longer!")
        val samples = silence(200) + speech(1000) + silence(400) + speech(1800) + silence(200)

        val spans = alignChunkSentences(samples, rate, text, 30_000, engine) { false }

        assertEquals(listOf(
            SentenceSpan(31_600, 39_600, 0, 15),
            SentenceSpan(42_800, 57_200, 17, text.length),
        ), spans)
        assertEquals(listOf(frames(1080), frames(1880)), engine.windows)
    }

    @Test fun repeatedSentencesWithATitleUseDistinctOrderedWindows() {
        val text = "Dr. Mei spoke. Dr. Mei spoke."
        val engine = FakeEngine("Dr. Mei spoke.", "Dr. Mei spoke.")
        val spans = checkNotNull(alignChunkSentences(
            speech(600) + silence(300) + speech(1000), rate, text, 0, engine,
        ) { false })

        assertEquals(listOf(0, 15), spans.map { it.first })
        assertEquals(listOf("Dr. Mei spoke.", "Dr. Mei spoke."), spans.map { text.substring(it.first, it.endExclusive) })
        assertEquals(listOf(frames(600).toLong(), frames(1900).toLong()), spans.map { it.end })
    }

    @Test fun triesOneAlternativeWhenAWithinSentenceHesitationIsLonger() {
        val text = "One long sentence. Two words."
        val engine = FakeEngine("One long", "One long sentence.", "Two words.")
        val samples = speech(500) + silence(500) + speech(700) + silence(250) + speech(850)

        val spans = checkNotNull(alignChunkSentences(samples, rate, text, 0, engine) { false })

        assertEquals(listOf(frames(1700).toLong(), frames(2800).toLong()), spans.map { it.end })
        assertEquals(listOf("One long sentence.", "Two words."), spans.map { text.substring(it.first, it.endExclusive) })
        assertEquals(3, engine.windows.size)
    }

    @Test fun doesNotGuessABoundaryWhenSpeechIsContinuousOrAudioIsSilent() {
        val engine = FakeEngine()
        val text = "One sentence. Other sentence."
        assertEquals(emptyList<SentenceSpan>(), alignChunkSentences(speech(2000), rate, text, 0, engine) { false })
        assertEquals(emptyList<SentenceSpan>(), alignChunkSentences(silence(2000), rate, text, 0, engine) { false })
        assertEquals(emptyList<Int>(), engine.windows)
    }

    @Test fun aMismatchedLocalDecodeRejectsTheWholeSubdivision() {
        val engine = FakeEngine("One sentence.", "Different sentence.")
        val spans = alignChunkSentences(
            speech(800) + silence(200) + speech(1200), rate, "One sentence. Other sentence.", 0, engine,
        ) { false }

        assertEquals(emptyList<SentenceSpan>(), spans)
        assertEquals(2, engine.windows.size)
    }

    @Test fun cancellationStopsBeforeAnotherDecodeAndReturnsNoCheckpoint() {
        val engine = FakeEngine("One sentence.")
        val spans = alignChunkSentences(
            speech(800) + silence(200) + speech(1200), rate, "One sentence. Other sentence.", 0, engine,
        ) { engine.windows.isNotEmpty() }

        assertNull(spans)
        assertEquals(1, engine.windows.size)
    }

    @Test fun rejectsInvalidAudioLengthsAndFrameOffsets() {
        val engine = FakeEngine()
        val text = "One sentence. Other sentence."
        assertEquals(emptyList<SentenceSpan>(), alignChunkSentences(speech(26_000), rate, text, 0, engine) { false })
        assertEquals(emptyList<SentenceSpan>(), alignChunkSentences(speech(1000), rate, text, Long.MAX_VALUE, engine) { false })
        assertEquals(emptyList<SentenceSpan>(), alignChunkSentences(speech(1000), 0, text, 0, engine) { false })
        assertEquals(emptyList<Int>(), engine.windows)
    }

    private fun frames(ms: Int) = rate * ms / 1000
    private fun silence(ms: Int) = FloatArray(frames(ms))
    private fun speech(ms: Int) = FloatArray(frames(ms)) { if (it % 2 == 0) 0.2f else -0.2f }

    private class FakeEngine(vararg answers: String) : SpeechEngine {
        private val result = answers.iterator()
        val windows = mutableListOf<Int>()

        override fun transcribe(samples: FloatArray, sampleRate: Int): String {
            windows += samples.size
            return result.next()
        }

        override fun close() = Unit
    }
}
