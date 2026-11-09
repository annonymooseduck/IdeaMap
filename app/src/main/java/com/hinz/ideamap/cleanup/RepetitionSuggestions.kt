package com.hinz.ideamap.cleanup

/** A proposed deletion, never an automatic correction. Offsets refer to the unchanged input. */
data class RepetitionSuggestion(val start: Int, val removeStart: Int, val end: Int)

object RepetitionSuggestions {
    private val word = Regex("[\\p{L}\\p{N}]+(?:['’][\\p{L}]+)?")
    private val gap = Regex("[ \\t,]+")
    private val protected = setOf("no", "not", "never", "without", "cannot", "can't", "don't", "won't",
        "isn't", "wasn't", "didn't", "shouldn't", "wouldn't", "couldn't", "had", "that", "very",
        "really", "so", "too", "more", "much")

    fun find(input: String): List<RepetitionSuggestion> {
        val words = word.findAll(input).toList()
        val tokens = words.map { it.value.lowercase(java.util.Locale.ROOT).replace('’', '\'') }
        val result = mutableListOf<RepetitionSuggestion>()
        var i = 0
        while (i < words.size) {
            var found = false
            for (size in 1..6) {
                if (i + size * 2 > words.size) break
                val phrase = tokens.subList(i, i + size)
                if (phrase.any { it in protected || it.endsWith("n't") || it.any(Char::isDigit) }) continue
                fun follows(at: Int): Boolean = at + size <= words.size &&
                    tokens.subList(at, at + size) == phrase &&
                    ((if (at == i + size) i else at - 1) until at + size - 1).all { n ->
                        gap.matches(input.substring(words[n].range.last + 1, words[n + 1].range.first))
                    }
                if (!follows(i + size)) continue
                var end = i + size * 2
                while (follows(end)) end += size
                result += RepetitionSuggestion(words[i].range.first, words[i + size - 1].range.last + 1,
                    words[end - 1].range.last + 1)
                i = end
                found = true
                break
            }
            if (!found) i++
        }
        return result.filter { s -> !Regex("\\[[^\\]\\r\\n]+]").findAll(input).any { it.range.first < s.end && it.range.last >= s.start } }
    }

    fun apply(input: String, suggestions: List<RepetitionSuggestion>, remove: Set<Int>): String = buildString {
        var cursor = 0
        suggestions.forEachIndexed { index, s ->
            require(s.start >= cursor && s.removeStart > s.start && s.end > s.removeStart && s.end <= input.length)
            append(input, cursor, if (index in remove) s.removeStart else s.end)
            cursor = s.end
        }
        append(input, cursor, input.length)
    }
}
