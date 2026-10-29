package com.hinz.ideamap.cleanup
import com.hinz.ideamap.data.Session
import org.junit.Test
import org.junit.Assert.*

class DebugReportTest {
    @Test fun reportContainsFullSavedTextAndDiagnosticsButNotPrivatePath(){
        val session=Session("id",1,"/private/audio.wav",16000,rawTranscript="Raw\nsecond line")
        val result=CleanupResult("id",status="REVIEW",model="test-model",input="Input",cleanText="Result",reviewNotes="Warning",rejectedPreview="Rejected",elapsedMs=22000,memoryKb=2408448)
        val report=DebugReport.build(session,result,"test-version","test-device")
        listOf("Raw\nsecond line","Input","Result","Warning","Rejected","22000","2352","test-model","test-version").forEach{assertTrue(report.contains(it))}
        assertFalse(report.contains(session.audioPath))
    }
    @Test fun missingCleanupAndTranscriptStillProduceReport(){assertTrue(DebugReport.build(Session("id",1,"local",16000),null,"v","d").contains("Cleanup: not run"))}
    @Test fun longReportsSplitWithoutLossOrBrokenSurrogates(){val text="abc🌱".repeat(20);val parts=DebugReport.parts(text,4);assertEquals(text,parts.joinToString(""));assertTrue(parts.all{it.length<=4 && !Character.isHighSurrogate(it.last())})}
    @Test fun jsonQuotedEscapesDoNotInventWords(){val raw="Call Maya.\n\nBring chairs.";assertEquals(raw,CleanupRules.validate(raw,"\"Call Maya.\\n\\nBring chairs.\""))}
    @Test fun quotedChangedTextStillNeedsMarker(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("Please call Maya.","\"Call Maya.\"")}}
    @Test fun quotedTextWithMarkerOutsideCanClean(){assertEquals("Call Maya.",CleanupRules.validate("Um call Maya.","\"Call Maya.\"<END_CLEAN>"))}
    @Test fun malformedJsonIsNotPartiallyDecoded(){listOf("\"Call\\q Maya.\"", "\"\\u+041\"").forEach{assertEquals(it,CleanupResponseFormat.normalize(it))}}
    @Test fun plainLiteralBackslashesAreUntouched(){val value="Use \\new\\notes";assertEquals(value,CleanupResponseFormat.normalize(value))}
    @Test fun quotedUnicodeAndMarkerInsideAreDecoded(){assertEquals("Call Maya.<END_CLEAN>",CleanupResponseFormat.normalize("\"Call \\u004daya.<END_CLEAN>\""))}
}
