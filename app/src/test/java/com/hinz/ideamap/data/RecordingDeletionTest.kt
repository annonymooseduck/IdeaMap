package com.hinz.ideamap.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingDeletionTest {
    @Test fun failureDoesNotStopTheConfirmedBatchAndCanBeRetried() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val attempted = mutableListOf<String>()
        var middleBusy = true
        val deletion = RecordingDeletion(this) { id ->
            release.await()
            attempted.add(id)
            check(id != "middle" || !middleBusy) { "Recording is in use." }
        }

        assertTrue(deletion.start(listOf("first", "middle", "first", "last")))
        assertFalse(deletion.start(listOf("unconfirmed")))
        release.complete(Unit)
        val result = deletion.state.first { it.result != null }.result!!
        assertEquals(listOf("first", "middle", "last"), attempted)
        assertEquals(setOf("first", "last"), result.removed)
        assertEquals(mapOf("middle" to "Recording is in use."), result.failures)
        deletion.acknowledge(result)
        assertNull(deletion.state.value.result)

        middleBusy = false
        assertTrue(deletion.start(result.failures.keys.toList()))
        assertEquals(setOf("middle"), deletion.state.first { it.result != null }.result!!.removed)
    }
}
