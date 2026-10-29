package com.hinz.ideamap.cleanup

import org.junit.Test
import org.junit.Assert.*

class CleanupQualityTest {
    @Test fun changedSectionsKeepOriginalParagraphSeparator(){
        assertEquals("Call Maya.\n\nBring chairs.",CleanupAssembly.section("Um call Maya.\n\n","Call Maya.")+CleanupAssembly.section("Bring chairs.","Bring chairs."))
    }
    @Test fun splitSentenceKeepsSpaceInsteadOfInventingParagraph(){
        assertEquals("Bring chairs and tables.",CleanupAssembly.section("Um bring chairs ","Bring chairs")+"and tables.")
    }
    @Test fun changedSectionDoesNotDuplicateWhitespace(){
        assertEquals("  Bring chairs.\r\n",CleanupAssembly.section("  Um bring chairs.\r\n","\nBring chairs.\n\n"))
    }
    @Test fun unchangedSectionsRoundTripExactly(){
        val raw="  Bring chairs.\n\nCall Maya tomorrow. ";val chunks=CleanupRules.chunks(raw,18)
        assertEquals(raw,chunks.joinToString(""){CleanupAssembly.section(it,it)})
    }
    @Test fun syntheticPhraseRepetitionCanPassExistingValidator(){
        assertEquals("The next step is to call Maya.",CleanupRules.validate("The next step the next step the next step is to call Maya.","The next step is to call Maya.<END_CLEAN>"))
    }
    @Test fun syntheticWordRepetitionCanPassExistingValidator(){
        assertEquals("We need chairs for the room.",CleanupRules.validate("Um we need need chairs, chairs, chairs for the room.","We need chairs for the room.<END_CLEAN>"))
    }
    @Test fun missingTailStillRejected(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("Bring chairs. But I am","Bring chairs.")}}
}
