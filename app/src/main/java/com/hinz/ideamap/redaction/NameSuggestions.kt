package com.hinz.ideamap.redaction

/** Review candidates only. A first name can also be an ordinary word. */
object NameSuggestions {
    fun find(preview: String, mapping: Map<String, String>): List<String> {
        val visible = RedactionRules.token.replace(preview, " ")
        return mapping.filterKeys { it.startsWith("[PERSON_") }.values
            .mapNotNull { full ->
                val parts = full.trim().split(Regex("\\s+"))
                parts.firstOrNull()?.takeIf {
                    parts.size >= 2 && it.length >= 2 && it.any(Char::isLetter) &&
                        it.all { c -> c.isLetter() || c == '\'' || c == '’' || c == '-' }
                }
            }
            .distinctBy { it.lowercase(java.util.Locale.ROOT) }
            .filter { name ->
                Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(name) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
                    .containsMatchIn(visible)
            }
    }
}
