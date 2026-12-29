package com.hinz.ideamap.render

import com.hinz.ideamap.merge.MergeEvidence
import com.hinz.ideamap.merge.MergeMap
import com.hinz.ideamap.merge.MergeTarget
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingExportDataTest {
    @Test fun bothIncludesTheReviewedTranscriptAndSavedQuestionStateInOneNote() {
        val base = mapJson(listOf("Which plants need water?"))
        val merged = mapJson(listOf("Which plants need water?", "When is the next meeting?"))
        val target = MergeTarget(
            "garden", "original", 1L, listOf("follow-up"), base, "Which plants need water?",
            MergeMap(merged, resolutions = mapOf(1 to MergeEvidence("follow-up", "The next meeting is tomorrow."))),
        )
        val key = "session:garden:${mapFingerprint(base)}"
        val prefs = mapOf("$key:answer:0" to "Water the potted herbs.", "$key:resolved:0" to true)
        val transcript = "**00:02**\n\nBring in the potted herbs.\n"

        val note = combinedRecordingMarkdown("Garden workshop", target, prefs, transcript)
        assertTrue(note.startsWith("# Garden workshop\n\n## Map\n\n### Garden layout\n"))
        assertTrue(note.contains("#### Open questions\n\n- [x] Which plants need water?"))
        assertTrue(note.contains("Local answer: Water the potted herbs\\."))
        assertTrue(note.contains("- [x] When is the next meeting?"))
        assertTrue(note.contains("Local answer: The next meeting is tomorrow\\."))
        assertFalse(note.contains("AI suggestion"))
        assertTrue(note.endsWith("## Reviewed transcript\n\n$transcript"))
    }

    @Test fun standaloneMapKeepsItsExistingHeadingLevels() {
        val map = MapExports.markdown(mapJson(listOf("Which plants need water?")))
        assertTrue(map.startsWith("# Garden layout\n"))
        assertTrue(map.contains("\n## Open questions\n"))
    }

    private fun mapJson(questions: List<String>): String = JSONObject()
        .put("title", "Garden layout")
        .put("summary", "Fictional workshop notes")
        .put("nodes", JSONArray().put(JSONObject()
            .put("id", "garden")
            .put("parent_id", JSONObject.NULL)
            .put("label", "Water the herbs")
            .put("detail", "Check soil moisture")
            .put("source_quote", "Bring in the potted herbs.")))
        .put("cross_links", JSONArray())
        .put("gaps", JSONArray(questions.map { JSONObject().put("about_node", "garden").put("question", it) }))
        .toString()
}
