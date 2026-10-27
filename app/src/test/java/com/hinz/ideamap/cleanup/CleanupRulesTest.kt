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
}
