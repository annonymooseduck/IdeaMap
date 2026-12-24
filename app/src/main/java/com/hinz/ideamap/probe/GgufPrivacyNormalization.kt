package com.hinz.ideamap.probe

import com.hinz.ideamap.redaction.RedactionRules
import org.json.JSONArray
import java.util.Locale

private const val JSON_SPACE = """[ \t\r\n]*"""
private const val JSON_STRING = """"(?:[^"\\\x00-\x1f]++|\\(?:["\\/bfnrt]|u[0-9a-fA-F]{4}))*+""""
private const val JSON_TEXT = """"text"$JSON_SPACE:$JSON_SPACE$JSON_STRING"""
private const val JSON_KIND = """"kind"$JSON_SPACE:$JSON_SPACE"(?:PERSON|PLACE|ORG)""""
private const val JSON_PAIR =
    """\{$JSON_SPACE(?:$JSON_TEXT$JSON_SPACE,$JSON_SPACE$JSON_KIND|$JSON_KIND$JSON_SPACE,$JSON_SPACE$JSON_TEXT)$JSON_SPACE\}"""
private val privacyJson = Regex("""$JSON_SPACE\[$JSON_SPACE(?:$JSON_PAIR(?:$JSON_SPACE,$JSON_SPACE$JSON_PAIR){0,99})?$JSON_SPACE\]$JSON_SPACE""")

private const val WORD_CHAR = """[\p{L}\p{M}\p{N}_]"""
private const val WEEKDAY = "Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday"
private const val MONTH = "January|February|March|April|May|June|July|August|September|October|November|December"
private const val DAY_NUMBER = """(?:0?[1-9]|[12][0-9]|3[01])(?:st|nd|rd|th)?"""
private val calendarWord = Regex("(?:$WEEKDAY|$MONTH)", RegexOption.IGNORE_CASE)
private val writtenDate = Regex(
    """(?:(?:$WEEKDAY),?\s+)?(?:$MONTH)\s+$DAY_NUMBER(?:,?\s+[0-9]{4})?|$DAY_NUMBER\s+(?:of\s+)?(?:$MONTH)(?:\s+[0-9]{4})?""",
    RegexOption.IGNORE_CASE,
)
private val calendarUse = Regex(
    """(?<!$WORD_CHAR)(?:(?:on|by|until|from|before|after|next|last|this)\s+(?:$WEEKDAY|$MONTH)|$writtenDate)(?!$WORD_CHAR)""",
    RegexOption.IGNORE_CASE,
)
private val hesitation = setOf("um", "uh", "erm", "umm", "uhh", "ermm", "hmm")
private val genericRoles = setOf(
    "manager", "stage manager", "project manager", "team lead", "coordinator",
    "organizer", "facilitator", "supervisor", "staff", "support team",
    "support desk", "help desk", "service desk", "front desk", "reception desk",
)
private val privacyExampleMentions = setOf("Dara Okafor", "Copperleaf Clinic", "Tideglass Cooperative")

/** Keep only exact source mentions, and reject unexpected inventions or malformed results. */
internal fun normalizeGgufPrivacyOutput(transcript: String, output: String): String {
    require(output.length <= 20_000 && privacyJson.matches(output)) { "Invalid GGUF name scan format." }
    val candidates = JSONArray(output)
    val placeholders = RedactionRules.token.findAll(transcript).toList()
    val placeholderFragments = placeholders.flatMap { match ->
        val token = match.value
        val inner = token.removeSurrounding("[", "]")
        listOf(token, inner, inner.substringBefore('_'))
    }.toSet()
    val calendarRanges = calendarUse.findAll(transcript).map { it.range }.toList()
    val entities = JSONArray()
    val seen = mutableSetOf<String>()
    var removedExample = false

    for (index in 0 until candidates.length()) {
        val candidate = candidates.getJSONObject(index)
        val name = candidate.getString("text")
        val kind = candidate.getString("kind")
        require(name.isNotBlank() && name == name.trim() && name.length <= 500) {
            "Invalid GGUF name scan span."
        }
        val matches = Regex("(?<!$WORD_CHAR)" + Regex.escape(name) + "(?!$WORD_CHAR)")
            .findAll(transcript)
            .filter { match ->
                placeholders.none { placeholder ->
                    match.range.first <= placeholder.range.last && match.range.last >= placeholder.range.first
                }
            }.toList()
        if (matches.isEmpty()) {
            if (name in placeholderFragments) continue
            if (name in privacyExampleMentions) {
                removedExample = true
                continue
            }
            error("GGUF returned a name without an exact source span.")
        }

        val lower = name.lowercase(Locale.ROOT)
        if (lower in hesitation) continue
        if (name == lower && name.removePrefix("the ") in genericRoles) continue
        if (writtenDate.matches(name)) continue
        if (calendarWord.matches(name) &&
            (kind != "PERSON" || matches.all { match ->
                calendarRanges.any { range -> match.range.first >= range.first && match.range.last <= range.last }
            })
        ) continue
        if (seen.add(lower)) entities.put(candidate)
    }
    check(!removedExample || entities.length() != 0) { "GGUF name scan only echoed an example." }
    return entities.toString()
}
