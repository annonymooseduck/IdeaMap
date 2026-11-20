package com.hinz.ideamap.gemini

import java.util.Locale

/** Formatting tolerance preserves every word, number and negation in order. */
object SourceQuote {
    private val word = Regex("[\\p{L}\\p{N}]+(?:['’][\\p{L}\\p{N}]+)*")
    fun words(text: String): List<String> = word.findAll(text)
        .map { it.value.lowercase(Locale.ROOT).replace('’', '\'') }.toList()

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
