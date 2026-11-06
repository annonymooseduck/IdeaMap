package com.hinz.ideamap.redaction

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import com.hinz.ideamap.gemini.validMap

class RedactionRulesTest {
    @Test fun regexFindsContactsPostcodesUrlsAndLongNumbers() {
        val input="Email maya@example.org or call +44 7700 900123. Meet at SW1A 1AA. Visit https://example.org/private. Ref 123456789."
        val result=RedactionRules.redact(input)
        for(value in listOf("maya@example.org","7700","SW1A","https://example","123456789"))assertFalse(result.text.contains(value))
        assertEquals(input,RedactionRules.restore(result.text,result.mapping))
    }
    @Test fun urlContainingEmailIsHiddenAsAWhole() {
        val input="Visit https://maya@example.org/private-account today."
        val result=RedactionRules.redact(input)
        assertEquals("Visit [URL_1] today.",result.text)
        assertEquals(input,RedactionRules.restore(result.text,result.mapping))
    }
    @Test fun repeatedNamesReuseTokenAndDoNotMatchInsideWords() {
        val result=RedactionRules.redact("Ann meets Ann in Annfield.",listOf(EntityMention("Ann","PERSON")))
        assertEquals("[PERSON_1] meets [PERSON_1] in Annfield.",result.text)
        assertEquals(1,result.mapping.size)
    }
    @Test fun inputPlaceholderCollisionIsNotRebound() {
        val result=RedactionRules.redact("[PERSON_1] meets Maya",listOf(EntityMention("Maya","PERSON")))
        assertEquals("[PERSON_1] meets [PERSON_2]",result.text)
        assertEquals("[PERSON_1] meets Maya",RedactionRules.restore(result.text,result.mapping))
    }
    @Test fun manualAdditionPreservesExistingMapping() {
        val first=RedactionRules.redact("maya@example.org works with Rowan")
        val second=RedactionRules.redact(first.text,listOf(EntityMention("Rowan","PRIVATE")),first.mapping)
        assertEquals("maya@example.org works with Rowan",RedactionRules.restore(second.text,second.mapping))
        assertFalse(second.text.contains("Rowan"))
    }
    @Test fun nerRequiresExactEvidenceAndKnownKinds() {
        assertEquals(1,RedactionRules.parseEntities("Maya works here", """[{"text":"Maya","kind":"PERSON"}]""").size)
        for(response in listOf("not json","""[{"text":"Invented","kind":"PERSON"}]""","""[{"text":"Maya","kind":"SECRET"}]""")) {
            try{RedactionRules.parseEntities("Maya works here",response);fail()}catch(_:Exception){}
        }
        assertTrue(RedactionRules.parseEntities("nothing named here","[]").isEmpty())
    }
    @Test fun typedStringNamesAreVerifiedAndRedacted() {
        val input="Mya Finch visits Riverton with Northbridge Club."
        val mentions=RedactionRules.parseEntities(input,
            """["Mya Finch (PERSON)","Riverton (PLACE)",{"text":"Northbridge Club","kind":"ORG"}]""")
        assertEquals("[PERSON_1] visits [PLACE_1] with [ORG_1].",RedactionRules.redact(input,mentions).text)
    }
    @Test fun exactPlainNamesUseGenericPrivateTokens() {
        val input="Mya Finch visits Riverton with Northbridge Club."
        val names=RedactionRules.parseEntities(input,"""["Mya Finch", "PLACE: Riverton", {"text":"Northbridge Club","kind":"ORG"}]""")
        val redacted=RedactionRules.redact(input,names)
        assertEquals("[PRIVATE_1] visits [PLACE_1] with [ORG_1].",redacted.text)
        assertEquals(input,RedactionRules.restore(redacted.text,redacted.mapping))
    }
    @Test fun bareNamesStillRequireExactEvidence() {
        for(response in listOf("""["Maya Finch"]""","""["Mya Finch","Invented"]""")) {
            try{RedactionRules.parseEntities("Mya Finch visits Riverton",response);fail()}catch(_:IllegalArgumentException){}
        }
    }
    @Test fun dashLabelledNamesRetainExactEvidence() {
        for(dash in listOf("-","–","—")) {
            val names=RedactionRules.parseEntities("Mya Finch visits Riverton",org.json.JSONArray().put("Mya Finch $dash PERSON").put("Riverton $dash PLACE").toString())
            assertEquals("[PERSON_1] visits [PLACE_1]",RedactionRules.redact("Mya Finch visits Riverton",names).text)
        }
        for(value in listOf("Maya Finch - PERSON","Mya Finch - SECRET","Mya Finch - PERSON trailing")) {
            try{RedactionRules.parseEntities("Mya Finch visits Riverton",org.json.JSONArray().put(value).toString());fail()}catch(_:IllegalArgumentException){}
        }
    }
    @Test fun malformedStringEntriesFailTheWholeScan() {
        for(bad in listOf("Invented (PERSON)","Invented", "Mya Finch (SECRET)", "Mya Finch (PERSON) trailing", "Maya Finch (PERSON)")) {
            val response=org.json.JSONArray().put("Riverton (PLACE)").put(bad).toString()
            try { RedactionRules.parseEntities("Mya Finch visits Riverton",response);fail(bad) } catch(_:IllegalArgumentException) {}
        }
        for(response in listOf("[42]", "[null]", """[{"text":42,"kind":"PERSON"}]""")) {
            try { RedactionRules.parseEntities("42",response);fail(response) } catch(_:Exception) {}
        }
    }
    @Test fun restorationNeverRecursesOrChangesIds() {
        assertEquals("[PERSON_2]",RedactionRules.restore("[PERSON_1]",mapOf("[PERSON_1]" to "[PERSON_2]","[PERSON_2]" to "Maya")))
        val json=JSONObject(validMap());json.put("title","[PERSON_1]")
        json.getJSONArray("nodes").getJSONObject(0).put("id","[PERSON_1]")
        val restored=JSONObject(RedactionRules.restoreMap(json.toString(),mapOf("[PERSON_1]" to "Maya")))
        assertEquals("Maya",restored.getString("title"))
        assertEquals("[PERSON_1]",restored.getJSONArray("nodes").getJSONObject(0).getString("id"))
    }
}
