package com.hinz.ideamap.cleanup

/** A device-specific preflight estimate. Android's low-memory signal always takes precedence. */
internal object CleanupMemoryPolicy {
    private const val MIB = 1024L * 1024
    fun requiredBytes(defaultBytes: Long, isLargeModel: Boolean, deviceModel: String, totalBytes: Long,
                      isGguf: Boolean = false): Long {
        if (deviceModel != "SM-S948B" || totalBytes < 10 * 1024 * MIB) return defaultBytes
        // Admission estimates, not peak PSS. Android can reclaim file-backed pages during load.
        return when {
            isGguf -> 3072 * MIB
            isLargeModel -> 3584 * MIB
            else -> defaultBytes
        }
    }

    fun failure(lowMemory: Boolean, availableBytes: Long, requiredBytes: Long): String? = when {
        lowMemory -> "Android reports low memory."
        availableBytes < requiredBytes -> "Available RAM is ${availableBytes / MIB} MiB. This model requires at least ${requiredBytes / MIB} MiB for preflight."
        else -> null
    }
}
