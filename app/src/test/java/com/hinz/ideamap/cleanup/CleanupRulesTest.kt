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
    @Test fun rejectsTruncation(){assertThrows(IllegalArgumentException::class.java){CleanupRules.validate("We need chairs.","We need chairs.")}}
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
}
