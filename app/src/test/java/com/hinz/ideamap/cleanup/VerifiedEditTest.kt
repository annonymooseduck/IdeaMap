package com.hinz.ideamap.cleanup
import org.junit.Test
import org.junit.Assert.*
class VerifiedEditTest {
    @Test fun actualSyntheticWordEditAccepted(){assertEquals("We need chairs for the room.",CleanupRules.validate("Um we need need chairs, chairs, chairs for the room.","We need chairs for the room."))}
    @Test fun actualSyntheticPhraseEditAccepted(){assertEquals("The next step is to call Maya.",CleanupRules.validate("The next step the next step the next step is to call Maya.","The next step is to call Maya."))}
    @Test fun repetitionCannotHideLostTail(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("Call Maya call Maya. But I am", "Call Maya.")}}
    @Test fun repetitionCannotHideLostMiddle(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("Call Maya call Maya about chairs tomorrow", "Call Maya tomorrow")}}
    @Test fun meaningfulRepetitionCannotBeRemovedWithoutMarker(){for(s in listOf("very","had","that"))assertThrows(CleanupRejected::class.java){CleanupRules.validate("$s $s enough", "$s enough")}}
    @Test fun repeatedProtectedPhraseCannotBeRemoved(){assertThrows(CleanupRejected::class.java){CleanupRules.validate("Not 12 not 12 chairs", "Not 12 chairs")}}
    @Test fun manyPhraseCopiesCanShrink(){assertEquals("Call Maya tomorrow",CleanupRules.validate("Call Maya ".repeat(8)+"tomorrow","Call Maya tomorrow"))}
    @Test fun noGpuAttemptWhenDisabled(){val calls=mutableListOf<Boolean>();val result=CleanupBackend.create(false){calls+=it;"engine"};assertEquals(listOf(false),calls);assertEquals("CPU",result.name)}
    @Test fun gpuSuccessDoesNotLoadCpu(){val calls=mutableListOf<Boolean>();val result=CleanupBackend.create(true){calls+=it;"engine"};assertEquals(listOf(true),calls);assertEquals("GPU",result.name)}
    @Test fun failedGpuFallsBackAndReports(){val calls=mutableListOf<Boolean>();val result=CleanupBackend.create(true){calls+=it;if(it)error("Unavailable") else "cpu"};assertEquals(listOf(true,false),calls);assertEquals("CPU",result.name);assertNotNull(result.note)}
    @Test fun failedCpuIsNotHidden(){assertThrows(IllegalStateException::class.java){CleanupBackend.create(true){error("Unavailable")}}}
}
