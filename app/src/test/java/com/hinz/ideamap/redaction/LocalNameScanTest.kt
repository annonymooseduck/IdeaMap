package com.hinz.ideamap.redaction

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LocalNameScanTest {
    @Test fun malformedReplyGetsOneChangedPromptRetry() = runBlocking {
        val calls = mutableListOf<Boolean>()
        val result = LocalNameScan.run("Mya Finch brings chairs.") { _, repair ->
            calls += repair
            if (!repair) "The name is Mya Finch." else """[{"text":"Mya Finch","kind":"PERSON"}]"""
        }
        assertEquals(listOf(false,true), calls)
        assertEquals(listOf(EntityMention("Mya Finch","PERSON")),result)
    }
    @Test fun failedLargeSectionIsRetriedInSmallerOverlappingSections() = runBlocking {
        val text = "Mya Finch brings chairs. " + "We will water the garden. ".repeat(18)
        var split = false
        val result = LocalNameScan.run(text) { chunk, repair ->
            if (chunk.length > 300) "invalid output"
            else { split = split || repair
                if (chunk.contains("Mya Finch")) """[{"text":"Mya Finch","kind":"PERSON"}]""" else "[]"
            }
        }
        assertTrue(split); assertEquals(listOf(EntityMention("Mya Finch","PERSON")),result)
    }
    @Test fun invalidSubsectionBlocksEverything() = runBlocking {
        var calls = 0
        try { LocalNameScan.run("Garden plans. ".repeat(50)) { _, _ -> calls++; "not JSON" }; fail("Invalid scan must block preview") }
        catch (e: IllegalStateException) { assertTrue(e.message!!.contains("section 1/")) }
        assertEquals(3,calls) // Original, format retry, first smaller section. No unbounded loop.
    }
    @Test fun inventedNameStillRejectedAfterRetry() = runBlocking {
        try { LocalNameScan.run("Garden plans") { _, _ -> """[{"text":"Invented Person","kind":"PERSON"}]""" }; fail("Must verify literal name") }
        catch (_: IllegalStateException) {}
    }
    @Test fun stopAndRuntimeFailureDoNotTriggerFormatRetry() = runBlocking {
        var calls = 0
        try { LocalNameScan.run("Garden",cancelled={true}) { _, _ -> calls++; "[]" }; fail("Must stop") } catch (_: IllegalStateException) {}
        assertEquals(0,calls)
        try { LocalNameScan.run("Garden") { _, _ -> calls++; error("Engine unavailable") }; fail("Must stop") } catch (_: IllegalStateException) {}
        assertEquals(1,calls)
    }
    @Test fun longUnbrokenTextCannotGrowTheOverlapWithoutBound() {
        val chunks = LocalNameScan.sections("x".repeat(4000),500)
        assertTrue(chunks.all { it.length <= 660 })
    }
    @Test fun sectionsKeepNamesAcrossBoundaries() {
        val text = "Plans ".repeat(82) + "Mya Finch will bring chairs."
        assertTrue(LocalNameScan.sections(text,500).any { it.contains("Mya Finch") })
    }
}
