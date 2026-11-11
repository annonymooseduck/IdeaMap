package com.hinz.ideamap.redaction

import org.junit.Assert.*
import org.junit.Test

class NameSuggestionsTest {
    @Test fun suggestsVisibleFirstNameFromDetectedPerson() {
        assertEquals(listOf("Nora"), NameSuggestions.find("[PERSON_1] arrives. Nora brings tools.", mapOf("[PERSON_1]" to "Nora Bell")))
    }
    @Test fun ignoresHiddenNamesSubstringsAndOtherEntityTypes() {
        assertTrue(NameSuggestions.find("[PERSON_1] meets Norah.", mapOf("[PERSON_1]" to "Nora Bell", "[ORG_1]" to "Lantern Tools")).isEmpty())
    }
    @Test fun supportsUnicodeAndPossessivesAndDeduplicates() {
        assertEquals(listOf("Éva"), NameSuggestions.find("éva’s tools", mapOf("[PERSON_1]" to "Éva Bell", "[PERSON_2]" to "Éva Reed")))
    }
    @Test fun ignoresSingleNamesAndTitlesWithPunctuation() {
        assertTrue(NameSuggestions.find("Dr. and Nora arrive", mapOf("[PERSON_1]" to "Dr. Bell", "[PERSON_2]" to "Nora")).isEmpty())
    }
}
