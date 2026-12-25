package com.hinz.ideamap.redaction

import org.junit.Assert.*
import org.junit.Test

class LocalNameScanTest {
    @Test fun longUnbrokenTextCannotGrowTheOverlapWithoutBound() {
        val chunks = LocalNameScan.sections("x".repeat(4000),500)
        assertTrue(chunks.all { it.length <= 660 })
    }
    @Test fun sectionsKeepNamesAcrossBoundaries() {
        val text = "Plans ".repeat(82) + "Mya Finch will bring chairs."
        assertTrue(LocalNameScan.sections(text,500).any { it.contains("Mya Finch") })
    }
}
