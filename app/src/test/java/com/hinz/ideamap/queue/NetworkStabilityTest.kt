package com.hinz.ideamap.queue
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Test
class NetworkStabilityTest {
    @Test fun noValidatedNetworkNeverPasses()=runBlocking {
        assertFalse(awaitStableNetwork(flow {emit(null)},1,100))
    }
    @Test fun waitsForValidationAndRestartsAfterLoss()=runBlocking {
        val allow=CompletableDeferred<Unit>();var finished=false
        val task=async {
            awaitStableNetwork(flow {emit("wifi");emit(null);allow.await();emit("mobile")},5,1000).also{finished=true}
        }
        delay(20);assertFalse(finished);allow.complete(Unit)
        assertTrue(task.await())
    }
}
