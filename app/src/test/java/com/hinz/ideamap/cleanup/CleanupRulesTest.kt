package com.hinz.ideamap.cleanup
import org.junit.Test
import org.junit.Assert.*
class CleanupRulesTest {
    @Test fun chunksPreserveEveryCharacterAndUnicode(){
        val raw=("A thought 🌳 with another thought. ".repeat(100))+"𝄞"
        assertEquals(raw,CleanupRules.chunks(raw).joinToString(""))
        assertTrue(CleanupRules.chunks(raw).all{it.length<=501})
    }
    @Test fun removesFillersWithoutChangingFacts(){assertEquals("We need 12 chairs, not 20.",CleanupRules.validate("Um we need 12 chairs uh not 20.","We need 12 chairs, not 20.<END_CLEAN>"))}
    @Test fun rejectsChangedNumbers(){assertThrows(IllegalArgumentException::class.java){CleanupRules.validate("We need 12 chairs.","We need 20 chairs.<END_CLEAN>")}}
    @Test fun rejectsRemovedNegation(){assertThrows(IllegalArgumentException::class.java){CleanupRules.validate("We do not need chairs.","We do need chairs.<END_CLEAN>")}}
    @Test fun rejectsInventedWords(){assertThrows(IllegalArgumentException::class.java){CleanupRules.validate("We need chairs.","We need lovely chairs.<END_CLEAN>")}}
    @Test fun rejectsTruncation(){assertThrows(IllegalArgumentException::class.java){CleanupRules.validate("We need chairs and tables.","We need chairs.")}}
    @Test fun rejectsSummary(){assertThrows(IllegalArgumentException::class.java){CleanupRules.validate("We need chairs and tables for the garden party.","We need chairs.<END_CLEAN>")}}

    @Test fun fillerHeavyShortNoteCanShrinkMoreThanHalf(){assertEquals("Call Sam.",CleanupRules.validate("Um uh call call call um Sam.","Call Sam.<END_CLEAN>"))}
    @Test fun repetitionDoesNotPermitDroppingRealContent(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("Um uh call Sam about the garden tables tomorrow.","Call Sam.<END_CLEAN>")}}
    @Test fun diagnosticsDistinguishExtraText(){val e=assertThrows(CleanupRejected::class.java){CleanupRules.validate("Call Sam.","Here is the cleaned transcript: Call Sam.<END_CLEAN>")};assertTrue(e.message!!.contains("added text"));assertTrue(e.message!!.contains("Input: 2 words"));assertTrue(e.candidate.contains("Here is"))}
    @Test fun rejectedSectionRetainsExactOriginal()=kotlinx.coroutines.runBlocking {
        val raw="Um call Sam. "
        val engine=object:CleanupEngine{override suspend fun clean(text:String,cancelled:()->Boolean):String=throw CleanupRejected("Wrong response","Changed content");override fun close(){}}
        val section=cleanSection(engine,raw){false}
        assertEquals(raw,section.text);assertEquals("Wrong response",section.rejected);assertNotNull(section.warning)
    }
    @Test fun runtimeErrorsAreNotHiddenBySectionFallback()=kotlinx.coroutines.runBlocking {
        val engine=object:CleanupEngine{override suspend fun clean(text:String,cancelled:()->Boolean):String=error("Engine failed");override fun close(){}}
        try{cleanSection(engine,"Original"){false};fail("Must stop") }catch(e:IllegalStateException){assertEquals("Engine failed",e.message)}
    }

    @Test fun quotedEchoWithoutMarkerKeepsExactOriginal(){val raw="Call Maya.\n\nBring 12 chairs, not 20. ";assertEquals(raw,CleanupRules.validate(raw,"\"Call Maya. Bring 12 chairs, not 20.\""))}
    @Test fun equalWordCountsDoNotAcceptSubstitution(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("Call Maya at noon.","Call Noah at noon.")}}
    @Test fun unchangedEchoCannotChangePunctuationMeaning(){val raw="Let's eat, Maya!";assertEquals(raw,CleanupRules.validate(raw,"Let's eat Maya."))}
    @Test fun echoWithMarkerAlsoKeepsOriginalFormatting(){val raw="Call Maya.\n\nBring chairs.";assertEquals(raw,CleanupRules.validate(raw,"Call Maya. Bring chairs.<END_CLEAN>"))}
    @Test fun changedTextWithoutMarkerStillFallsBack()=kotlinx.coroutines.runBlocking {
        val raw="Um call Maya tomorrow."
        val engine=object:CleanupEngine{override suspend fun clean(text:String,cancelled:()->Boolean)=CleanupRules.validate(text,"Call Maya tomorrow.");override fun close(){}}
        val result=cleanSection(engine,raw){false};assertEquals(raw,result.text);assertNotNull(result.warning)
    }
    @Test fun punctuationOnlyOutputCannotBypassMarker(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("...","!")}}
    @Test fun prefersSentenceBoundaryBeforeIncompleteNextSentence(){
        val raw="Bring chairs. But I am bringing tables tomorrow."
        val chunks=CleanupRules.chunks(raw,22)
        assertEquals("Bring chairs. ",chunks.first());assertEquals(raw,chunks.joinToString(""))
        assertTrue(chunks.all{it.length<=22})
    }
    @Test fun fallsBackForLongUnpunctuatedSpeech(){
        val raw="bring chairs and tables and flowers tomorrow";val chunks=CleanupRules.chunks(raw,12)
        assertEquals(raw,chunks.joinToString(""));assertTrue(chunks.all{it.length<=12})
    }
    @Test fun repeatedFillerMayShrinkWithoutMarker(){assertEquals("Bring chairs. Yeah.",CleanupRules.validate("Bring chairs. Yeah. Yeah. Yeah.","Bring chairs. Yeah."))}
    @Test fun repeatedFillerCannotDisappear(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("Bring chairs. Yeah. Yeah.","Bring chairs.")}}
    @Test fun repeatedFillerCannotHideMissingSentenceTail(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("Yeah yeah bring chairs. But I am", "Yeah bring chairs.")}}
    @Test fun repeatedNumbersAndNegationsStillRequireMarker(){
        for(word in listOf("12","no","not","never","chairs")) assertThrows(CleanupRejected::class.java){CleanupRules.validate("$word $word tomorrow", "$word tomorrow")}
    }
    @Test fun fillerRemovalCannotReorderRuns(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("Yeah yeah bring chairs tomorrow", "Yeah tomorrow bring chairs")}}
    @Test fun isolatedFillersStillRequireMarker(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("Um bring chairs", "Bring chairs")}}
}
