package com.hinz.ideamap.cleanup
import org.junit.Test
import org.junit.Assert.*
class CleanupDiagnosticTest {
    @Test fun echoIsReportedAsUnchangedWithoutMarker(){val text="Call Maya.";val report=CleanupDiagnostic.evaluate(text,text);assertTrue(report.contains("marker: false"));assertTrue(report.contains("UNCHANGED"))}
    @Test fun acceptedEditIsDistinguished(){val report=CleanupDiagnostic.evaluate("Um call Maya.","Call Maya.<END_CLEAN>");assertTrue(report.contains("marker: true"));assertTrue(report.contains("EDIT ACCEPTED"))}
    @Test fun rejectedChangeIsReported(){assertTrue(CleanupDiagnostic.evaluate("Call Maya tomorrow.","Call Maya.").contains("REJECTED"))}
    @Test fun quotedMarkerIsRecognized(){assertTrue(CleanupDiagnostic.evaluate("Call Maya.","\"Call Maya.<END_CLEAN>\"").contains("marker: true"))}
    @Test fun suiteIncludesEditAndPreservationControls(){assertEquals(4,CleanupDiagnostic.fixtures.size);assertTrue(CleanupDiagnostic.fixtures.any{it.second.contains("not 20")});assertTrue(CleanupDiagnostic.fixtures.any{it.second.contains("had had")})}
}
