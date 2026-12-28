package com.hinz.ideamap.stt

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class SentenceSpan(val start: Long, val end: Long, val first: Int, val endExclusive: Int)

data class TimedSection(
    val text: String,
    val start: Long,
    val end: Long,
    val sentences: List<SentenceSpan>? = null,
)

/** Child spans must cover the section text in order and stay inside its audio. */
internal fun verifiedSentenceSpans(section: TimedSection): List<SentenceSpan> {
    val spans = section.sentences.orEmpty()
    if (section.start < 0 || section.end <= section.start || spans.isEmpty()) return emptyList()
    val text = section.text
    var previousFrame = section.start
    var previousOffset = 0
    fun splitsSurrogatePair(offset: Int) =
        offset in 1 until text.length && text[offset - 1].isHighSurrogate() && text[offset].isLowSurrogate()
    for (span in spans) {
        if (span.start < previousFrame || span.end <= span.start || span.end > section.end ||
            span.first < previousOffset || span.endExclusive <= span.first || span.endExclusive > text.length ||
            splitsSurrogatePair(span.first) || splitsSurrogatePair(span.endExclusive) ||
            text[span.first].isWhitespace() || text[span.endExclusive - 1].isWhitespace() ||
            (previousOffset until span.first).any { !text[it].isWhitespace() }
        ) return emptyList()
        previousFrame = span.end
        previousOffset = span.endExclusive
    }
    return if ((previousOffset until text.length).all { text[it].isWhitespace() }) spans else emptyList()
}
data class AudioRange(val startMs: Long, val endMs: Long)

/** Map links use section boundaries. Ambiguous quotes deliberately have no link. */
object AudioLinks {
    private const val MAX_INDEX_BYTES = 16 * 1024 * 1024

    private fun words(text: String) = com.hinz.ideamap.gemini.SourceQuote.words(text)
    fun match(quote: String, sections: List<TimedSection>, rate: Int): AudioRange? {
        if (rate <= 0) return null
        val query = words(quote)
        if (query.isEmpty() || query.size > 2000) return null
        val tokens = sections.flatMapIndexed { index, section -> words(section.text).map { it to index } }
        var found: Int? = null
        for (i in 0..tokens.size - query.size) {
            if (query.indices.all { tokens[i + it].first == query[it] }) {
                if (found != null) return null
                found = i
            }
        }
        val start = found ?: return null
        val first = tokens[start].second; val last = tokens[start + query.lastIndex].second
        if ((first until last).any { sections[it].end != sections[it + 1].start }) return null
        return AudioRange(sections[first].start * 1000 / rate,
            sections[tokens[start + query.lastIndex].second].end * 1000 / rate)
    }
    fun complete(audio: File, sections: List<TimedSection>): Boolean =
        sections.firstOrNull()?.start == 0L && sections.lastOrNull()?.end == (audio.length() - 44) / 2 &&
            sections.zipWithNext().all { (a, b) -> a.end == b.start }

    fun sentenceScanComplete(audio: File, sections: List<TimedSection>): Boolean =
        complete(audio, sections) && sections.all { section ->
            section.text.isBlank() || section.sentences?.isEmpty() == true ||
                verifiedSentenceSpans(section).isNotEmpty()
        }

    /** A short, actually decoded excerpt, supported by a unique phrase in the coarse transcript. */
    fun excerpt(quote: String, sections: List<TimedSection>, fine: List<TimedSection>, rate: Int): AudioRange? {
        val supported = match(quote, sections, rate) ?: return null
        val full = match(quote, fine, rate)
        if (full != null && full.endMs - full.startMs <= 16_000) return full
        val query = words(quote)
        var best: AudioRange? = null
        var bestWords = 0
        for (section in fine) {
            val startMs = section.start * 1000 / rate
            val endMs = section.end * 1000 / rate
            if (endMs <= supported.startMs || startMs >= supported.endMs) continue
            val input = words(section.text)
            for (i in query.indices) for (j in input.indices) {
                var count = 0
                while (i + count < query.size && j + count < input.size && query[i + count] == input[j + count]) count++
                if (count < 6 || count <= bestWords) continue
                val anchor = query.subList(i, i + count).joinToString(" ")
                if (match(anchor, sections, rate) == null) continue
                bestWords = count
                best = AudioRange(startMs, endMs)
            }
        }
        return best ?: supported.takeIf { it.endMs - it.startMs <= 8_000 }
    }

    fun file(audio: File, fine: Boolean = false) = File(audio.parentFile, audio.name + if (fine) ".links.fine.json" else ".links.json")
    fun read(audio: File, rate: Int, fine: Boolean = false): List<TimedSection> = runCatching {
        val file = file(audio, fine)
        require(file.length() <= MAX_INDEX_BYTES)
        val obj = JSONObject(file.readText())
        require(obj.getInt("version") == 1 && obj.getInt("rate") == rate)
        require(obj.getLong("bytes") == audio.length() && obj.getLong("modified") == audio.lastModified())
        val rows = obj.getJSONArray("sections")
        var previous = 0L
        List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            val section = TimedSection(row.getString("text"), row.getLong("start"), row.getLong("end"))
            require(section.start >= previous && section.end > section.start && section.end <= (audio.length() - 44) / 2)
            if (fine) require(section.end - section.start <= rate * 8L)
            previous = section.end
            if (fine) section else section.copy(sentences = readSentenceSpans(row, section))
        }
    }.getOrDefault(emptyList())
    private fun readSentenceSpans(row: JSONObject, section: TimedSection): List<SentenceSpan>? = runCatching {
        val children = row.optJSONArray("sentences") ?: return null
        require(children.length() <= section.text.length)
        val spans = List(children.length()) { index ->
            val span = children.getJSONObject(index)
            SentenceSpan(
                span.integer("start"),
                span.integer("end"),
                Math.toIntExact(span.integer("first")),
                Math.toIntExact(span.integer("endExclusive")),
            )
        }
        if (spans.isEmpty()) spans
        else verifiedSentenceSpans(section.copy(sentences = spans)).takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun JSONObject.integer(key: String): Long = when (val value = get(key)) {
        is Int -> value.toLong()
        is Long -> value
        else -> error("Expected an integer in sentence timing.")
    }

    fun save(audio: File, rate: Int, sections: List<TimedSection>, fine: Boolean = false) {
        val rows = JSONArray()
        sections.forEach { section ->
            val row = JSONObject().put("text", section.text).put("start", section.start).put("end", section.end)
            if (!fine && section.sentences != null) {
                val children = JSONArray()
                verifiedSentenceSpans(section).forEach { span ->
                    children.put(JSONObject().put("start", span.start).put("end", span.end)
                        .put("first", span.first).put("endExclusive", span.endExclusive))
                }
                if (children.length() > 0 || section.sentences.isEmpty()) row.put("sentences", children)
            }
            rows.put(row)
        }
        val value = JSONObject().put("version", 1).put("rate", rate).put("bytes", audio.length())
            .put("modified", audio.lastModified()).put("sections", rows).toString().toByteArray(Charsets.UTF_8)
        require(value.size <= MAX_INDEX_BYTES) { "The audio index is too large." }
        val target = file(audio, fine); val temp = File(target.path + ".tmp")
        try {
            temp.outputStream().use { it.write(value); it.fd.sync() }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }
}
