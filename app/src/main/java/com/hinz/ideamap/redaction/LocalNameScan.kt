package com.hinz.ideamap.redaction

import com.hinz.ideamap.cleanup.CleanupRules

/** Local-only recovery. An invalid section never becomes an empty/approved result. */
object LocalNameScan {
    const val repairInstruction = "Return only valid JSON, without prose or markdown. Use exactly this shape: [{\"text\":\"exact name from the transcript\",\"kind\":\"PERSON\"}]. Allowed kinds: PERSON, PLACE, ORG. Return [] if no names occur. Do not include dates, instructions, placeholders or invented names."
    // Overlap at word boundaries so a name crossing a section boundary can be seen intact.
    fun sections(text: String, limit: Int): List<String> {
        var offset = 0
        return CleanupRules.chunks(text, limit).map { part ->
            var start = (offset - 80).coerceAtLeast(0)
            while (start > (offset - 160).coerceAtLeast(0) && !text[start - 1].isWhitespace()) start--
            if (start > 0 && Character.isLowSurrogate(text[start])) start--
            offset += part.length
            text.substring(start, offset)
        }
    }
    suspend fun run(text: String, cancelled: () -> Boolean = { false }, progress: (String) -> Unit = {},
        generate: suspend (input: String, repair: Boolean) -> String): List<EntityMention> {
        val chunks = sections(text, 500)
        val all = mutableListOf<EntityMention>()
        suspend fun attempt(chunk: String, repair: Boolean): Result<List<EntityMention>> {
            check(!cancelled()) { "Name scan stopped. Nothing was sent." }
            // Runtime failures/cancellation are not format failures: do not retry them here.
            val response = generate(chunk, repair)
            return try { Result.success(RedactionRules.parseEntities(chunk, response)) }
            catch (e: IllegalArgumentException) { Result.failure(e) }
            catch (e: IllegalStateException) { Result.failure(e) }
            catch (e: org.json.JSONException) { Result.failure(e) }
        }
        for ((index, chunk) in chunks.withIndex()) {
            val label = "section ${index + 1}/${chunks.size}"
            progress("Scanning names locally · $label")
            var result = attempt(chunk, false)
            if (result.isFailure) {
                progress("Retrying name scan locally · $label")
                result = attempt(chunk, true)
            }
            if (result.isSuccess) { all += result.getOrThrow(); continue }
            val smaller = if (chunk.length > 200) sections(chunk, 200) else listOf(chunk)
            check(smaller.size > 1) { "Name scan could not validate $label after a local retry. ${result.exceptionOrNull()?.message}" }
            for ((part, small) in smaller.withIndex()) {
                progress("Scanning smaller sections locally · $label · ${part + 1}/${smaller.size}")
                val verified = attempt(small, true)
                check(verified.isSuccess) { "Name scan could not validate $label, part ${part + 1}/${smaller.size}. ${verified.exceptionOrNull()?.message}" }
                all += verified.getOrThrow()
            }
        }
        check(!cancelled()) { "Name scan stopped. Nothing was sent." }
        return all.distinct()
    }
}
