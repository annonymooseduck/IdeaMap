package com.hinz.ideamap.cleanup
import org.junit.Test
import org.junit.Assert.*
class CleanupDiagnosticTest {
    @Test fun echoIsReportedAsUnchangedWithoutMarker(){val text="Call Maya.";val report=CleanupDiagnostic.evaluate(text,text);assertTrue(report.contains("marker: false"));assertTrue(report.contains("UNCHANGED"))}
    @Test fun acceptedEditIsDistinguished(){val report=CleanupDiagnostic.evaluate("Um call Maya.","Call Maya.<END_CLEAN>");assertTrue(report.contains("marker: true"));assertTrue(report.contains("EDIT ACCEPTED"))}
    @Test fun rejectedChangeIsReported(){assertTrue(CleanupDiagnostic.evaluate("Call Maya tomorrow.","Call Maya.").contains("REJECTED"))}
    @Test fun quotedMarkerIsRecognized(){assertTrue(CleanupDiagnostic.evaluate("Call Maya.","\"Call Maya.<END_CLEAN>\"").contains("marker: true"))}
    @Test fun suiteIncludesEditAndPreservationControls(){assertEquals(12,CleanupDiagnostic.fixtures.size);assertTrue(CleanupDiagnostic.fixtures.any{it.second.contains("not 20")});assertTrue(CleanupDiagnostic.fixtures.any{it.second.contains("had had")})}
    @Test fun pairedCasesUseIdenticalTargetAndContext(){
        for(offset in listOf(0,3)){
            val short=CleanupDiagnostic.fixtures[offset].second
            val beginning=CleanupDiagnostic.fixtures[offset+1].second
            val end=CleanupDiagnostic.fixtures[offset+2].second
            assertTrue(beginning.startsWith(short+" "));assertTrue(end.endsWith(" "+short))
            assertEquals(beginning.removePrefix(short+" "),end.removeSuffix(" "+short))
            assertTrue(beginning.length in 350..500);assertEquals(beginning.length,end.length)
        }
    }
    @Test fun referencesAreAcceptedWithoutMarker(){
        for(i in CleanupDiagnostic.fixtures.indices){
            val input=CleanupDiagnostic.fixtures[i].second;val expected=CleanupDiagnostic.references[i]
            assertEquals(expected,CleanupRules.validate(input,expected))
        }
    }
    @Test fun comparisonDistinguishesEchoFromExpectedEdit(){
        assertTrue(CleanupDiagnostic.comparison(0,CleanupDiagnostic.fixtures[0].second).contains("case): false"))
        assertTrue(CleanupDiagnostic.comparison(0,CleanupDiagnostic.references[0]+CleanupRules.END).contains("case): true"))
    }
    @Test fun referencesRetainAllSurroundingText(){
        for(offset in listOf(0,3)){
            val context=CleanupDiagnostic.fixtures[offset+1].second.removePrefix(CleanupDiagnostic.fixtures[offset].second+" ")
            assertTrue(CleanupDiagnostic.references[offset+1].endsWith(context))
            assertTrue(CleanupDiagnostic.references[offset+2].startsWith(context))
        }
    }
}
