package com.hinz.ideamap.redaction

import com.hinz.ideamap.probe.ggufPrivacyPrompt
import com.hinz.ideamap.probe.ggufPrivacyRetryPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.concurrent.CancellationException

class GgufPrivacySectionTest {
    private val section = "On Tuesday, Nia visited Juniper Hall with the manager."
    private val person = EntityMention("Nia", "PERSON")
    private val place = EntityMention("Juniper Hall", "PLACE")
    private val personJson = """{"text":"Nia","kind":"PERSON"}"""
    private val placeJson = """{"text":"Juniper Hall","kind":"PLACE"}"""

    @Test fun validEmptyArrayRetriesOnceAndKeepsOnlyValidatedPeople() {
        val prompts = mutableListOf<String>()
        var retries = 0
        val outputs = listOf(" [ \n\t ] \r\n", "[$personJson,$placeJson]").iterator()
        val result = scanGgufPrivacySection(section, 1, { retries++ }) { prompt ->
            prompts += prompt
            outputs.next()
        }
        assertEquals(listOf(person), result)
        assertEquals(listOf(ggufPrivacyPrompt(section), ggufPrivacyRetryPrompt(section)), prompts)
        assertEquals(1, retries)
    }

    @Test fun nonemptyFirstPassKeepsPlacesAndDoesNotRetry() {
        val result = scanGgufPrivacySection(section, 1, { error("Unexpected retry") }) {
            "[$personJson,$placeJson]"
        }
        assertEquals(listOf(person, place), result)
    }

    @Test fun nonemptyOutputFilteredByValidationDoesNotRetry() {
        val result = scanGgufPrivacySection(section, 1, { error("Unexpected retry") }) {
            """[{"text":"manager","kind":"ORG"}]"""
        }
        assertEquals(emptyList<EntityMention>(), result)
    }

    @Test fun secondEmptyArrayEndsTheScanForThatSection() {
        var generations = 0
        val result = scanGgufPrivacySection(section, 1, {}) {
            generations++
            check(generations <= 2)
            "[]"
        }
        assertEquals(emptyList<EntityMention>(), result)
        assertEquals(2, generations)
    }

    @Test fun invalidFirstPassFailsWithoutRetry() {
        val failure = assertThrows(IllegalStateException::class.java) {
            scanGgufPrivacySection(section, 2, { error("Unexpected retry") }) { "[] trailing" }
        }
        assertEquals("GGUF returned an invalid name scan for section 2.", failure.message)
    }

    @Test fun invalidNonPersonRetryEntryFailsTheEntireSection() {
        val outputs = listOf("[]", """[$personJson,{"text":"Invented Hall","kind":"PLACE"}]""").iterator()
        val failure = assertThrows(IllegalStateException::class.java) {
            scanGgufPrivacySection(section, 3, {}) { outputs.next() }
        }
        assertEquals("GGUF returned an invalid name scan for section 3.", failure.message)
    }

    @Test fun retryCancellationReachesTheCaller() {
        val cancelled = CancellationException("Cancelled")
        val failure = assertThrows(CancellationException::class.java) {
            scanGgufPrivacySection(section, 1, {}) { prompt ->
                if (prompt == ggufPrivacyPrompt(section)) "[]" else throw cancelled
            }
        }
        assertSame(cancelled, failure)
    }
}
