package com.hinz.ideamap.gemini

import java.util.Locale

/** Formatting tolerance preserves every word, number and negation in order. */
object SourceQuote {
    private val word = Regex("[\\p{L}\\p{N}]+(?:['’][\\p{L}\\p{N}]+)*")
    private fun normalize(value: String) = value.lowercase(Locale.ROOT).replace('’', '\'')

    fun words(text: String): List<String> = word.findAll(text).map { normalize(it.value) }.toList()

    /** The character span for a unique word-for-word source, allowing punctuation and case differences. */
    internal fun uniqueRange(source: String, quote: String): IntRange? {
        val query = words(quote)
        if (query.isEmpty()) return null
        val tokens = word.findAll(source).toList()
        val input = tokens.map { normalize(it.value) }
        var match: IntRange? = null
        for (start in 0..input.size - query.size) {
            if (query.indices.all { input[start + it] == query[it] }) {
                if (match != null) return null
                match = tokens[start].range.first..tokens[start + query.lastIndex].range.last
            }
        }
        return match
    }

    fun matches(source: String, quote: String): Boolean {
        if (quote.isBlank()) return false
        if (source.contains(quote)) return true
        val query = words(quote)
        val input = words(source)
        return query.isNotEmpty() && (0..input.size - query.size).any { start ->
            query.indices.all { input[start + it] == query[it] }
        }
    }
}
