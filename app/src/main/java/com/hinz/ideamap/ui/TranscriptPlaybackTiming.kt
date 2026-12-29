package com.hinz.ideamap.ui

import com.hinz.ideamap.stt.TimedSection
import com.hinz.ideamap.stt.verifiedSentenceSpans

/** Only passages that match the text being read are eligible for playback highlighting. */
internal class TranscriptPlaybackTiming(
    internal val passages: List<Passage>,
    private val rate: Int,
) {
    internal data class Passage(
        val start: Long,
        val end: Long,
        val textRange: IntRange,
        val isSentence: Boolean = false,
    )

    val startTimesMs = passages.associate { it.textRange.first to it.start * 1000 / rate }

    fun passageAt(positionMs: Long): Passage? {
        if (positionMs < 0 || positionMs > Long.MAX_VALUE / rate) return null
        val frame = positionMs * rate / 1000
        val index = passages.binarySearchBy(frame) { it.start }
        return passages.getOrNull(if (index >= 0) index else -index - 2)?.takeIf { frame < it.end }
    }
}

private val transcriptTokens = Regex("""\S+""")

private data class AlignedSection(
    val passage: TranscriptPlaybackTiming.Passage,
    val sentences: List<TranscriptPlaybackTiming.Passage>,
)

private data class MatchedToken(val source: IntRange, val targetStart: Int)

internal fun transcriptPlaybackTiming(
    text: String,
    sections: List<TimedSection>,
    rate: Int,
    fineSections: List<TimedSection> = emptyList(),
): TranscriptPlaybackTiming? {
    if (rate <= 0 || text.isBlank()) return null
    val regular = alignSections(text, sections)
    val fine = if (fineSections.isEmpty()) null else alignSections(text, fineSections)
    val fallback = (fine ?: regular ?: return null).map { it.passage }
    val aligned = regular.orEmpty().filter { it.sentences.isNotEmpty() }
    if (aligned.isEmpty()) return TranscriptPlaybackTiming(fallback, rate)

    val sentenceSections = aligned.map { it.passage }
    val sentences = aligned.flatMap { it.sentences }
    return TranscriptPlaybackTiming((clipFallback(text, fallback, sentenceSections) + sentences).sortedBy { it.start }, rate)
}

/** Remove protected audio and text together, including fine sections that cross a boundary. */
private fun clipFallback(
    text: String,
    fallback: List<TranscriptPlaybackTiming.Passage>,
    sentenceSections: List<TranscriptPlaybackTiming.Passage>,
): List<TranscriptPlaybackTiming.Passage> = buildList {
    var firstPossibleSection = 0
    for (passage in fallback) {
        var audioStart = passage.start
        var textStart = passage.textRange.first
        while (firstPossibleSection < sentenceSections.size) {
            val section = sentenceSections[firstPossibleSection]
            if (section.end > audioStart || section.textRange.last >= textStart) break
            firstPossibleSection++
        }

        fun addUntil(audioEnd: Long, textEnd: Int) {
            if (audioStart >= audioEnd || textStart > textEnd) return
            val first = (textStart..textEnd).firstOrNull { !text[it].isWhitespace() } ?: return
            val last = (textEnd downTo first).first { !text[it].isWhitespace() }
            add(TranscriptPlaybackTiming.Passage(audioStart, audioEnd, first..last))
        }

        for (index in firstPossibleSection until sentenceSections.size) {
            val section = sentenceSections[index]
            if (section.start >= passage.end && section.textRange.first > passage.textRange.last) break
            addUntil(minOf(passage.end, section.start), minOf(passage.textRange.last, section.textRange.first - 1))
            audioStart = maxOf(audioStart, section.end)
            textStart = maxOf(textStart, section.textRange.last + 1)
        }
        addUntil(passage.end, passage.textRange.last)
    }
}

private fun alignSections(text: String, sections: List<TimedSection>): List<AlignedSection>? {
    val passages = mutableListOf<AlignedSection>()
    var previousEnd = 0L
    // Rebuilt audio links can have different line breaks, but every text token must still match.
    val words = transcriptTokens.findAll(text).iterator()
    for (section in sections) {
        if (section.start < previousEnd || section.end <= section.start) return null
        previousEnd = section.end
        val verified = verifiedSentenceSpans(section)
        val tokenOffsets = mutableListOf<MatchedToken>()
        var first = -1
        var last = -1
        for (expected in transcriptTokens.findAll(section.text)) {
            if (!words.hasNext()) return null
            val actual = words.next()
            if (actual.value != expected.value) return null
            if (first < 0) first = actual.range.first
            last = actual.range.last
            if (verified.isNotEmpty()) tokenOffsets += MatchedToken(expected.range, actual.range.first)
        }
        if (first < 0) continue
        val sentences = verified.map { sentence ->
            val start = tokenOffsets.displayOffset(sentence.first)
            val end = tokenOffsets.displayOffset(sentence.endExclusive - 1)
            TranscriptPlaybackTiming.Passage(sentence.start, sentence.end, start..end, isSentence = true)
        }
        passages += AlignedSection(TranscriptPlaybackTiming.Passage(section.start, section.end, first..last), sentences)
    }
    if (words.hasNext()) return null
    return passages
}

private fun List<MatchedToken>.displayOffset(offset: Int): Int {
    val index = binarySearchBy(offset) { it.source.first }
    val token = this[if (index >= 0) index else -index - 2]
    // Sentence endpoints are non-whitespace and all original tokens have the same text.
    return token.targetStart + offset - token.source.first
}
