package com.hinz.ideamap.cleanup

import org.junit.Assert.*
import org.junit.Test

class CleanupMemoryPolicyTest {
    private val mib = 1024L * 1024
    @Test fun testedPhoneUsesScopedThreshold() {
        assertEquals(3584 * mib, CleanupMemoryPolicy.requiredBytes(5500 * mib, true, "SM-S948B", 10 * 1024 * mib))
        assertEquals(5500 * mib, CleanupMemoryPolicy.requiredBytes(5500 * mib, true, "SM-S948B", 10 * 1024 * mib - 1))
        assertEquals(5500 * mib, CleanupMemoryPolicy.requiredBytes(5500 * mib, true, "other", 12 * 1024 * mib))
        assertEquals(2500 * mib, CleanupMemoryPolicy.requiredBytes(2500 * mib, false, "SM-S948B", 12 * 1024 * mib))
    }
    @Test fun ggufThresholdIsDeviceSpecificAndStillHonorsAndroid() {
        fun gate(device: String, total: Long) =
            CleanupMemoryPolicy.requiredBytes(3584 * mib, false, device, total, isGguf = true)
        val threshold = gate("SM-S948B", 10 * 1024 * mib)
        assertEquals(3072 * mib, threshold)
        assertEquals(3584 * mib, gate("other", 12 * 1024 * mib))
        assertEquals(3584 * mib, gate("SM-S948B", 10 * 1024 * mib - 1))
        assertNotNull(CleanupMemoryPolicy.failure(false, threshold - 1, threshold))
        assertNull(CleanupMemoryPolicy.failure(false, threshold, threshold))
        assertNotNull(CleanupMemoryPolicy.failure(true, threshold, threshold))
    }
    @Test fun lowMemoryAlwaysBlocks() {
        assertNotNull(CleanupMemoryPolicy.failure(true, 6000 * mib, 3584 * mib))
        assertNotNull(CleanupMemoryPolicy.failure(false, 3584 * mib - 1, 3584 * mib))
        assertNull(CleanupMemoryPolicy.failure(false, 3584 * mib, 3584 * mib))
    }
}
