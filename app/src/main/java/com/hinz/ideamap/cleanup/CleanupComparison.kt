package com.hinz.ideamap.cleanup

object CleanupComparison {
    private val marker = Regex("\\[[^\\]\\r\\n]+]")
    fun markers(text: String) = marker.findAll(text).map { it.value }.toList()
    fun preservesMarkers(before: String, after: String) = markers(before) == markers(after)
    // Complete literal comparison: nothing is hidden by word normalization or truncation.
    fun report(before: String, after: String): String = if (before == after) "No changes to the original transcript."
        else "ORIGINAL TRANSCRIPT\n$before\n\nSAVED DRAFT\n$after"
}
