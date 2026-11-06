package com.hinz.ideamap.queue
import org.junit.Assert.*
import org.junit.Test
class QueuePolicyTest {
    @Test fun onlyExplicitTemporaryHttpFailuresRetry() {
        for(code in listOf(429,500,502,503,504))assertTrue(QueuePolicy.retryable("Failed at request: HTTP $code (UNAVAILABLE): error"))
        for(error in listOf("Network timeout", "HTTP 400: bad input", "HTTP 403: denied", "Failed at map validation"))assertFalse(QueuePolicy.retryable(error))
    }
    @Test fun dnsFailureRetriesButUncertainDeliveryDoesNot() {
        assertTrue(QueuePolicy.retryable("Failed at request: DNS_LOOKUP_FAILED: Could not resolve Google."))
        assertFalse(QueuePolicy.retryable("Failed at map validation: DNS_LOOKUP_FAILED:"))
        assertFalse(QueuePolicy.retryable("Failed at request: Network timeout; delivery is uncertain."))
    }
    @Test fun retryDelayHonoursServerAndGrows() {
        assertEquals(60000L,QueuePolicy.delayMs(1,null));assertEquals(120000L,QueuePolicy.delayMs(2,null))
        assertEquals(3600000L,QueuePolicy.delayMs(1,"Retry-After: 3600 seconds."))
    }
}
