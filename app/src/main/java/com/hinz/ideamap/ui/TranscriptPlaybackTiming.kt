package com.hinz.ideamap.ui

import com.hinz.ideamap.stt.TimedSection

/** Only passages that match the text being read are eligible for playback highlighting. */
internal class TranscriptPlaybackTiming(
    private val passages: List<Passage>,
    private val rate: Int,
) {
    internal data class Passage(val start: Long, val end: Long, val textRange: IntRange)

    val startTimesMs = passages.associate { it.textRange.first to it.start * 1000 / rate }

    fun rangeAt(positionMs: Long): IntRange? {
        if (positionMs < 0 || positionMs > Long.MAX_VALUE / rate) return null
        val frame = positionMs * rate / 1000
        val index = passages.binarySearchBy(frame) { it.start }
        val passage = passages.getOrNull(if (index >= 0) index else -index - 2)
        return passage?.takeIf { frame < it.end }?.textRange
    }
}

private val transcriptTokens = Regex("""\S+""")

internal fun transcriptPlaybackTiming(
    text: String,
    sections: List<TimedSection>,
    rate: Int,
): TranscriptPlaybackTiming? {
    if (rate <= 0 || text.isBlank()) return null
    val passages = mutableListOf<TranscriptPlaybackTiming.Passage>()
    var previousEnd = 0L
    // Rebuilt audio links can have different line breaks, but every text token must still match.
    val words = transcriptTokens.findAll(text).iterator()
    for (section in sections) {
        if (section.start < previousEnd || section.end <= section.start) return null
        previousEnd = section.end
        var first = -1
        var last = -1
        for (expected in transcriptTokens.findAll(section.text)) {
            if (!words.hasNext()) return null
            val actual = words.next()
            if (actual.value != expected.value) return null
            if (first < 0) first = actual.range.first
            last = actual.range.last
        }
        if (first >= 0) passages += TranscriptPlaybackTiming.Passage(section.start, section.end, first..last)
    }
    if (words.hasNext()) return null
    return TranscriptPlaybackTiming(passages, rate)
}
