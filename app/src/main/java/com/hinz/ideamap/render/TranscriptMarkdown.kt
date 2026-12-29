package com.hinz.ideamap.render

import com.hinz.ideamap.cleanup.CleanupResult
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.data.TranscriptionStatus
import com.hinz.ideamap.redaction.SelectedTranscript
import com.hinz.ideamap.stt.AudioLinks
import com.hinz.ideamap.stt.TimedSection
import com.hinz.ideamap.ui.transcriptPlaybackTiming
import java.io.File
import java.util.Locale

internal object TranscriptMarkdown {
    fun selected(recording: Session, cleanup: CleanupResult?): String? {
        if (recording.transcriptionStatus != TranscriptionStatus.DONE || cleanup?.sessionId != recording.id) {
            return null
        }
        return runCatching { SelectedTranscript.text(recording.rawTranscript, cleanup) }.getOrNull()
    }
}

internal fun transcriptMarkdownBody(recording: Session, reviewed: String): String {
    val raw = recording.rawTranscript.orEmpty()
    val audio = File(recording.audioPath)
    val rate = recording.sampleRate
    if (!audio.isFile || rate <= 0) return transcriptMarkdownBody(reviewed, raw, emptyList(), rate)
    val sections = AudioLinks.read(audio, rate)
    val fine = AudioLinks.read(audio, rate, fine = true).takeIf { AudioLinks.complete(audio, it) }.orEmpty()
    return transcriptMarkdownBody(reviewed, raw, sections, rate, fine)
}

internal fun transcriptMarkdownBody(
    reviewed: String,
    raw: String,
    sections: List<TimedSection>,
    sampleRate: Int,
    fineSections: List<TimedSection> = emptyList(),
): String {
    val text = reviewed.replace("\r\n", "\n").replace('\r', '\n')
    val timestamps = verifiedTranscriptTimestamps(raw, text, sections, sampleRate, fineSections)
    return buildString {
        var lineStart = 0
        for (line in text.splitToSequence('\n')) {
            if (lineStart > 0) append('\n')
            appendLiteralLine(line) { index ->
                timestamps[lineStart + index]?.let { milliseconds ->
                    if (index > 0 && !line[index - 1].isWhitespace()) append(' ')
                    append("**").append(transcriptTimestamp(milliseconds)).append("** ")
                }
            }
            lineStart += line.length + 1
        }
    }
}

internal fun transcriptMarkdownLabel(text: String): String = buildString {
    appendLiteralLine(text.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' '))
}

private val numberedList = Regex("""^[ \t]*[0-9]{1,9}\.(?=[ \t]|$)""")
private const val markdownSyntax = "\\`*_{}[]()#+!|~-=%^$"

private inline fun StringBuilder.appendLiteralLine(line: String, prefix: (Int) -> Unit = {}) {
    val leadingWhitespace = line.indexOfFirst { it != ' ' && it != '\t' }.let { if (it < 0) line.length else it }
    val numberedListDot = numberedList.find(line)?.range?.last
    line.forEachIndexed { index, char ->
        prefix(index)
        when {
            index < leadingWhitespace && char == ' ' -> append("&#32;")
            index < leadingWhitespace && char == '\t' -> append("&#9;")
            char == '&' -> append("&amp;")
            char == '<' -> append("&lt;")
            char == '>' -> append("&gt;")
            char in markdownSyntax || index == numberedListDot -> append('\\').append(char)
            else -> append(char)
        }
    }
}

private fun transcriptTimestamp(milliseconds: Long): String {
    val seconds = milliseconds / 1000
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    return if (hours > 0) String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds % 60)
    else String.format(Locale.ROOT, "%02d:%02d", minutes, seconds % 60)
}

private data class TranscriptAnchor(val range: IntRange, val startMs: Long)

private fun verifiedTranscriptTimestamps(
    raw: String,
    reviewed: String,
    sections: List<TimedSection>,
    sampleRate: Int,
    fineSections: List<TimedSection>,
): Map<Int, Long> {
    val timing = transcriptPlaybackTiming(raw, sections, sampleRate, fineSections) ?: return emptyMap()
    if (reviewed == raw) return timing.startTimesMs

    val source = TranscriptTokenIndex(raw)
    val target = TranscriptTokenIndex(reviewed)
    val sameTokens = source.hasSameTokens(target)
    val anchors = timing.passages.mapNotNull { passage ->
        val first = source.tokenIndexAt(passage.textRange.first)
        val last = source.tokenIndexAt(passage.textRange.last)
        if (first == null || last == null) return@mapNotNull null
        val phrase = source.tokens.subList(first, last + 1)
        // Full sequential alignment can identify repeats. After edits, require uniqueness in both versions.
        val match = if (sameTokens) first else {
            if (source.uniqueStart(phrase) != first) return@mapNotNull null
            target.uniqueStart(phrase) ?: return@mapNotNull null
        }
        val start = target.tokens[match].range.first + passage.textRange.first - phrase.first().range.first
        val end = target.tokens[match + phrase.lastIndex].range.first + passage.textRange.last - phrase.last().range.first
        TranscriptAnchor(start..end, passage.start * 1000 / sampleRate)
    }
    // Reject both sides of any overlap or order conflict instead of placing times on moved text.
    val nextStarts = IntArray(anchors.size)
    var nextStart = reviewed.length
    for (index in anchors.indices.reversed()) {
        nextStarts[index] = nextStart
        nextStart = minOf(nextStart, anchors[index].range.first)
    }
    var previousEnd = -1
    return buildMap {
        anchors.forEachIndexed { index, anchor ->
            if (anchor.range.first > previousEnd && anchor.range.last < nextStarts[index]) {
                put(anchor.range.first, anchor.startMs)
            }
            previousEnd = maxOf(previousEnd, anchor.range.last)
        }
    }
}

private val transcriptWords = Regex("""\S+""")

private class TranscriptTokenIndex(text: String) {
    val tokens = transcriptWords.findAll(text).toList()
    private val positions by lazy { tokens.indices.groupBy { tokens[it].value } }

    fun hasSameTokens(other: TranscriptTokenIndex): Boolean =
        tokens.size == other.tokens.size && tokens.indices.all { tokens[it].value == other.tokens[it].value }

    fun tokenIndexAt(offset: Int): Int? {
        val index = tokens.binarySearchBy(offset) { it.range.first }
        val containing = if (index >= 0) index else -index - 2
        return containing.takeIf { tokens.getOrNull(it)?.range?.contains(offset) == true }
    }

    fun uniqueStart(phrase: List<MatchResult>): Int? {
        val anchor = phrase.indices.minBy { positions[phrase[it].value]?.size ?: 0 }
        var found: Int? = null
        for (hit in positions[phrase[anchor].value].orEmpty()) {
            val start = hit - anchor
            if (start in 0..tokens.size - phrase.size && phrase.indices.all { tokens[start + it].value == phrase[it].value }) {
                if (found != null) return null
                found = start
            }
        }
        return found
    }
}
