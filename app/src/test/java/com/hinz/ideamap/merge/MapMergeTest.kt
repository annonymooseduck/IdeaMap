package com.hinz.ideamap.merge

import com.hinz.ideamap.gemini.GeminiClient
import com.hinz.ideamap.gemini.MapContract
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MapMergeTest {
    private val question = "We still need to decide who will water the garden."
    private val original = "Nora Bell will bring chairs. " + question
    private val raw = "Nora Bell will bring chairs again. Jules will water the garden. Put a tool rack by the door."
    private val note = "[PERSON_1] will bring chairs again. [PERSON_2] will water the garden. Put a tool rack by the door."
    private val map = MergeMap(
        """{"title":"Garden","summary":"Plan","suggested_layout":"mind_map","cross_links":[],
          "nodes":[{"id":"garden","label":"Garden","tier":0,"parent_id":null,"tags":[],"source_quote":"Nora Bell will bring chairs"},
          {"id":"chairs","label":"Chairs for Nora Bell","detail":"Two chairs","tier":1,"parent_id":"garden","tags":[],"source_quote":"Nora Bell will bring chairs"}],
          "gaps":[{"about_node":"garden","question":"$question"}]}""",
        privatePhrases = setOf("Nora Bell"),
    )
    private val payload = MapMerge.payload(map, note, mapOf("[PERSON_1]" to "Nora Bell", "[PERSON_2]" to "Jules"))
    private fun change(kind: String, target: String, quote: String, label: String = "", detail: String = "") =
        JSONObject().put("kind", kind).put("target", target).put("label", label).put("detail", detail).put("quote", quote)
    private fun result(vararg change: JSONObject) = JSONObject().put("changes", JSONArray(change.toList())).toString()

    @Test fun sendsExactReviewedSectionsWithoutLocalMapQuotesOrPrivateKeys() {
        val hidden = payload.hide("tool rack")
        val request = GeminiClient.mergeRequest(hidden)
        val serialized = request.toString()
        assertFalse(serialized.contains("Nora Bell"))
        assertFalse(serialized.contains("Jules"))
        assertFalse(serialized.contains("tool rack"))
        assertFalse(serialized.contains("source_quote"))
        val parts = request.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
        assertEquals("EXISTING MAP CONTEXT\n" + hidden.context, parts.getJSONObject(1).getString("text"))
        assertEquals("NEW RECORDING\n" + hidden.note, parts.getJSONObject(2).getString("text"))
        assertTrue(hidden.mapping.values.contains("tool rack"))
        assertFalse(payload.note.contains("[PRIVATE_1]"))
    }

    @Test fun addsEvidenceAndResolvesQuestionWhileKeepingOriginalBranchAndQuote() {
        val parsed = MapMerge.parse(result(
            change("support", "N2", "[PERSON_1] will bring chairs again"),
            change("resolve", "Q1", "[PERSON_2] will water the garden"),
            change("add", "N1", "Put a tool rack by the door", "Tool rack", "By the door"),
        ), payload, map, raw)
        val applied = MapMerge.apply(map, "note2", parsed, payload.mapping.values.toSet())
        val root = JSONObject(applied.json)
        val nodes = root.getJSONArray("nodes")
        assertEquals(3, nodes.length())
        assertEquals("Nora Bell will bring chairs", nodes.getJSONObject(1).getString("source_quote"))
        assertEquals(listOf(MergeEvidence("note2", "Nora Bell will bring chairs again")), applied.evidence["chairs"])
        assertEquals("Jules will water the garden", applied.resolutions[0]?.quote)
        assertEquals(question, root.getJSONArray("gaps").getJSONObject(0).getString("question"))
        assertFalse(MapMerge.context(applied).contains(question))
        assertEquals(2, JSONObject(map.json).getJSONArray("nodes").length())
        MapContract.validate(applied.json, original + "\n" + raw)
    }

    @Test fun rejectsOldQuotesUnknownReferencesAndMadeUpPlaceholders() {
        assertThrows(IllegalArgumentException::class.java) {
            MapMerge.parse(result(change("support", "N2", question)), payload, map, raw)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MapMerge.parse(result(change("support", "N999", "Put a tool rack by the door")), payload, map, raw)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MapMerge.parse(result(change("add", "N1", "Put a tool rack by the door", "[PERSON_99]")), payload, map, raw)
        }
    }

    @Test fun conflictAddsAFlagAndKeepsTheExistingDetail() {
        val conflicting = "We should bring stools instead of chairs."
        val preview = MapMerge.payload(map, conflicting, emptyMap())
        val changes = MapMerge.parse(result(change("conflict", "N2", conflicting, detail = "Possible replacement with stools.")), preview, map, conflicting)
        val updated = JSONObject(MapMerge.apply(map, "note2", changes, emptySet()).json).getJSONArray("nodes")
        assertEquals("Two chairs", updated.getJSONObject(1).getString("detail"))
        assertEquals("Possible conflict", updated.getJSONObject(2).getString("label"))
        assertEquals("chairs", updated.getJSONObject(2).getString("parent_id"))
    }
}
