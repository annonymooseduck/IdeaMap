package com.hinz.ideamap.probe

import com.hinz.ideamap.redaction.RedactionRules
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class GgufPrivacyNormalizationTest {
    private fun normalize(source: String, response: String): JSONArray =
        JSONArray(normalizeGgufPrivacyOutput(source, response))

    private fun entity(text: String, kind: String) =
        """{"text":"$text","kind":"$kind"}"""

    private fun pairs(array: JSONArray): List<Pair<String, String>> =
        (0 until array.length()).map {
            val obj = array.getJSONObject(it)
            obj.getString("text") to obj.getString("kind")
        }

    @Test fun keepsUnicodeNamesAndDistinctNamesInOrder() {
        val source = "Élodie Varga met 李明 at São Bento Hall. Élodie Varga left."
        val output = "[${entity("Élodie Varga", "PERSON")},${entity("李明", "PERSON")}," +
            "${entity("São Bento Hall", "PLACE")},${entity("Élodie Varga", "PERSON")}]"
        assertEquals(
            listOf("Élodie Varga" to "PERSON", "李明" to "PERSON", "São Bento Hall" to "PLACE"),
            pairs(normalize(source, output)),
        )
    }

    @Test fun removesGenericRolesAndPlaceholderFragments() {
        val source = "The support desk reviewed the request. Ivo Vale called [PHONE_1] on May 18."
        val output = "[${entity("support desk", "ORG")},${entity("PHONE", "PERSON")}," +
            "${entity("May", "PLACE")},${entity("Ivo Vale", "PERSON")}]"
        assertEquals(listOf("Ivo Vale" to "PERSON"), pairs(normalize(source, output)))
    }

    @Test fun retainsRealNamesThatAreAlsoMonths() {
        val source = "May Chen asked June to meet at North Hall on July 18."
        val output = "[${entity("May Chen", "PERSON")},${entity("June", "PERSON")}," +
            "${entity("North Hall", "PLACE")},${entity("July", "PLACE")}]"
        assertEquals(
            listOf("May Chen" to "PERSON", "June" to "PERSON", "North Hall" to "PLACE"),
            pairs(normalize(source, output)),
        )
    }

    @Test fun rejectsFabricatedNamesAndMalformedPayloads() {
        val source = "Nora Vale called [EMAIL_1]."
        val invalid = listOf(
            """[{"text":"Xyzzor Plim","kind":"PERSON"}]""",
            """[{"text":"Nora Vale","kind":"UNKNOWN"}]""",
            """[{"text":"Nora Vale"}]""",
            """{"text":"Nora Vale","kind":"PERSON"}""",
            """[{"text":"Nora Vale","kind":"PERSON"}] trailing""",
            """["Nora Vale"]""",
        )
        for (payload in invalid) {
            assertTrue("Expected rejection for $payload",
                runCatching { normalize(source, payload) }.isFailure)
        }
    }

    @Test fun emptyScanAndRepeatedEntitiesDoNotAlterContactsOrNumbers() {
        val source = "On May 18, Nora Vale called [PHONE_1]. Nora Vale paid 32 dollars."
        val output = "[${entity("Nora Vale", "PERSON")},${entity("Nora Vale", "PERSON")}]"
        val normalized = normalizeGgufPrivacyOutput(source, output)
        val entities = RedactionRules.parseEntities(source, normalized)
        val preview = RedactionRules.redact(source, entities).text
        assertFalse(preview.contains("Nora Vale"))
        assertTrue(preview.contains("[PHONE_1]"))
        assertTrue(preview.contains("May 18"))
        assertTrue(preview.contains("32 dollars"))
        val emptySource = "On May 18 we kept 32 seats. Contact [EMAIL_1] if needed."
        val empty = normalizeGgufPrivacyOutput(emptySource, "[]")
        assertTrue(RedactionRules.parseEntities(emptySource, empty).isEmpty())
        assertEquals(emptySource, RedactionRules.redact(emptySource).text)
    }
}
