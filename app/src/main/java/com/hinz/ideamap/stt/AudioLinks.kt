package com.hinz.ideamap.stt

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

data class TimedSection(val text: String, val start: Long, val end: Long)
data class AudioRange(val startMs: Long, val endMs: Long)

/** Section boundaries, not word timestamps. Ambiguous quotes deliberately have no link. */
object AudioLinks {
    private val word = Regex("[\\p{L}\\p{N}]+(?:['’][\\p{L}\\p{N}]+)*")
    private fun words(text: String) = word.findAll(text).map { it.value.lowercase(Locale.ROOT).replace('’', '\'') }.toList()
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
    fun file(audio: File) = File(audio.parentFile, audio.name + ".links.json")
    fun read(audio: File, rate: Int): List<TimedSection> = runCatching {
        val file = file(audio)
        require(file.length() <= 16 * 1024 * 1024)
        val obj = JSONObject(file.readText())
        require(obj.getInt("version") == 1 && obj.getInt("rate") == rate)
        require(obj.getLong("bytes") == audio.length() && obj.getLong("modified") == audio.lastModified())
        val rows = obj.getJSONArray("sections")
        var previous = 0L
        List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            TimedSection(row.getString("text"), row.getLong("start"), row.getLong("end")).also {
                require(it.start >= previous && it.end > it.start && it.end <= (audio.length() - 44) / 2)
                previous = it.end
            }
        }
    }.getOrDefault(emptyList())
    fun save(audio: File, rate: Int, sections: List<TimedSection>) {
        val rows = JSONArray()
        sections.forEach { rows.put(JSONObject().put("text", it.text).put("start", it.start).put("end", it.end)) }
        val value = JSONObject().put("version", 1).put("rate", rate).put("bytes", audio.length())
            .put("modified", audio.lastModified()).put("sections", rows).toString()
        val target = file(audio); val temp = File(target.path + ".tmp")
        try {
            temp.outputStream().use { it.write(value.toByteArray(Charsets.UTF_8)); it.fd.sync() }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }
}
