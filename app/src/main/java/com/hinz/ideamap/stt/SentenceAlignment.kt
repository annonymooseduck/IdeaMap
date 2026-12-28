package com.hinz.ideamap.stt

import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale
import kotlin.math.sqrt

private const val FRAME_MS = 10
private const val MIN_PAUSE_MS = 160
private const val DECODE_CONTEXT_MS = 40
private const val MAX_SENTENCES = 5
private const val MAX_PAUSE_RMS = 0.012
private const val QUIET_TO_PEAK_RMS = 0.10

private data class ChunkWindow(val start: Int, val end: Int) {
    val length get() = end - start
}

private val lexicalToken = Regex("""[\p{L}\p{M}\p{N}]+(?:'[\p{L}\p{M}\p{N}]+)*""")
private val possibleAbbreviation = Regex("""(?i)\b(?:(?:mr|mrs|ms|dr|prof|sr|jr|st|vs)|\p{L})\.$""")

/**
 * Subdivide a timed chunk only when shorter, independently decoded audio windows match every
 * original sentence in order. Measured pauses separate the windows and keep silence unhighlighted.
 * Null means cancellation; an empty result leaves the original passage timing available.
 */
internal fun alignChunkSentences(
    samples: FloatArray,
    sampleRate: Int,
    text: String,
    startFrame: Long,
    engine: SpeechEngine,
    cancelled: () -> Boolean,
): List<SentenceSpan>? {
    if (cancelled()) return null
    if (sampleRate !in 8_000..192_000 || samples.isEmpty() ||
        samples.size > sampleRate * 25 || startFrame !in 0..Long.MAX_VALUE - samples.size
    ) return emptyList()
    val sentences = sentenceWindows(text)
    if (sentences.size !in 2..MAX_SENTENCES) return emptyList()
    val expected = sentences.map { lexicalTokens(text.substring(it.start, it.end)) }
    if (expected.any { it.isEmpty() }) return emptyList()

    val minPauseFrames = sampleRate * MIN_PAUSE_MS / 1000
    val quiet = quietWindows(samples, sampleRate, minPauseFrames)
    val spokenStart = quiet.firstOrNull()?.takeIf { it.start == 0 }?.end ?: 0
    val spokenEnd = quiet.lastOrNull()?.takeIf { it.end == samples.size }?.start ?: samples.size
    val gaps = quiet.filter { it.start > 0 && it.end < samples.size }.sortedByDescending { it.length }
    val requiredGaps = sentences.size - 1
    if (gaps.size < requiredGaps) return emptyList()

    val candidates = buildList {
        add(gaps.take(requiredGaps))
        // Try one alternative if an internal hesitation was longer than a sentence break.
        if (gaps.size > requiredGaps) add(gaps.take(requiredGaps - 1) + gaps[requiredGaps])
    }
    val decodeCache = mutableMapOf<ChunkWindow, List<String>>()
    val context = sampleRate * DECODE_CONTEXT_MS / 1000
    for (candidate in candidates) {
        val boundaries = candidate.sortedBy { it.start }
        val starts = listOf(spokenStart) + boundaries.map { it.end }
        val ends = boundaries.map { it.start } + spokenEnd
        val windows = starts.zip(ends, ::ChunkWindow)
        val matches = windows.indices.all { i ->
            if (cancelled()) return null
            val window = windows[i]
            if (window.length <= 0) return@all false
            val tokens = decodeCache.getOrPut(window) {
                val from = (window.start - context).coerceAtLeast(0)
                val until = (window.end + context).coerceAtMost(samples.size)
                lexicalTokens(engine.transcribe(samples.copyOfRange(from, until), sampleRate))
            }
            tokens == expected[i]
        }
        if (cancelled()) return null
        if (matches) return windows.zip(sentences) { audio, sentence ->
            SentenceSpan(startFrame + audio.start, startFrame + audio.end, sentence.start, sentence.end)
        }
    }
    return emptyList()
}

private fun lexicalTokens(text: String): List<String> {
    val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
        .replace('’', '\'')
        .lowercase(Locale.ROOT)
    return lexicalToken.findAll(normalized).map { it.value }.toList()
}

private fun sentenceWindows(text: String): List<ChunkWindow> = buildList {
    val iterator = BreakIterator.getSentenceInstance(Locale.ROOT)
    iterator.setText(text)
    var start = iterator.first()
    var end = iterator.next()
    while (end != BreakIterator.DONE && size <= MAX_SENTENCES) {
        val fragment = text.substring(start, end)
        val content = fragment.trim()
        if (end == text.length || !possibleAbbreviation.containsMatchIn(content)) {
            if (content.isNotEmpty()) {
                val first = start + fragment.indexOfFirst { !it.isWhitespace() }
                add(ChunkWindow(first, first + content.length))
            }
            start = end
        }
        end = iterator.next()
    }
}

private fun quietWindows(samples: FloatArray, sampleRate: Int, minFrames: Int): List<ChunkWindow> {
    val width = sampleRate * FRAME_MS / 1000
    val rms = DoubleArray((samples.size + width - 1) / width) { block ->
        val start = block * width
        val end = minOf(start + width, samples.size)
        var power = 0.0
        for (i in start until end) power += samples[i].toDouble() * samples[i]
        sqrt(power / (end - start))
    }
    val peak = rms.maxOrNull() ?: return emptyList()
    if (!peak.isFinite() || peak <= 0) return emptyList()
    val threshold = minOf(MAX_PAUSE_RMS, peak * QUIET_TO_PEAK_RMS)
    return buildList {
        var start = -1
        for (block in rms.indices) {
            if (rms[block] <= threshold) {
                if (start < 0) start = block * width
            } else if (start >= 0) {
                val end = block * width
                if (end - start >= minFrames) add(ChunkWindow(start, end))
                start = -1
            }
        }
        if (start >= 0 && samples.size - start >= minFrames) add(ChunkWindow(start, samples.size))
    }
}
