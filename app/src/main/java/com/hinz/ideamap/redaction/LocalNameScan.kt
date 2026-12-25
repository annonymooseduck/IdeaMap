package com.hinz.ideamap.redaction

import com.hinz.ideamap.cleanup.CleanupRules

object LocalNameScan {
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
}
