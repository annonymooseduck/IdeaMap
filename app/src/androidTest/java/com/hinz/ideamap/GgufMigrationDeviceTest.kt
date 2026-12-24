package com.hinz.ideamap

import android.app.ActivityManager
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.cleanup.CleanupRules
import com.hinz.ideamap.cleanup.CleanupMemoryPolicy
import com.hinz.ideamap.models.ModelCatalog
import com.hinz.ideamap.cleanup.GgufCleanupEngine
import com.hinz.ideamap.probe.GgufRuntime
import com.hinz.ideamap.redaction.GgufPrivacy
import com.hinz.ideamap.redaction.LocalNameScan
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.runBlocking

/**
 * Exercises the selected, checksum-verified on-device GGUF with fictional text only.
 * This test reads existing model selection but never changes preferences or app data.
 * It deliberately applies no artificial memory pressure.
 */
@RunWith(AndroidJUnit4::class)
class GgufMigrationDeviceTest {
    @Test
    fun selectedModelRunsMultiSectionPrivacyAndCleanupWithMeasuredMemory() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue("Run with -e ggufMigration true after selecting the Qwen3 GGUF.",
            InstrumentationRegistry.getArguments().getString("ggufMigration") == "true")
        assertTrue("Select and verify the Qwen3 GGUF in Local models first.", (context.applicationContext as IdeaMapApp).models.ready(ModelCatalog.gguf))

        val manager = context.getSystemService(ActivityManager::class.java)
        fun memoryInfo() = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val before = memoryInfo()
        val gate = CleanupMemoryPolicy.requiredBytes(ModelCatalog.gguf.minimumRam, false,
            android.os.Build.MODEL, before.totalMem, isGguf = true)
        fun checkStart(info: ActivityManager.MemoryInfo) {
            CleanupMemoryPolicy.failure(info.lowMemory, info.availMem, gate)?.let { error(it) }
        }
        checkStart(before)
        assertFalse("Android already reports low memory before the test.", before.lowMemory)
        val minAvailable = AtomicLong(before.availMem)
        val peakPss = AtomicLong(Debug.getPss().toLong())
        val sawLowMemory = AtomicBoolean(false)
        val sampling = AtomicBoolean(true)
        val sampler = Thread({
            while (sampling.get()) {
                val info = memoryInfo()
                minAvailable.accumulateAndGet(info.availMem) { current, sample -> minOf(current, sample) }
                if (info.lowMemory) sawLowMemory.set(true)
                peakPss.accumulateAndGet(Debug.getPss().toLong()) { current, sample -> maxOf(current, sample) }
                try {
                    Thread.sleep(SAMPLE_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "ideamap-gguf-migration-memory").apply { isDaemon = true }

        val cancelled = { false }
        val privacyText = (1..7).joinToString("\n\n") { index ->
            "Fictional project $index: Amina Rios and Jonas Bell met at Cedar Annex for agenda item $index. " +
                "They will review 11 chairs, keep 4, and call the venue again next Tuesday. " +
                "The notes describe the project timeline, room setup, and volunteer assignments in ordinary detail."
        }
        val cleanupText = (1..7).joinToString(" ") { index ->
            "Um the fictional team met at Cedar Annex on Tuesday. They need 11 chairs, not 14. " +
                "Amina Rios said to keep 4 chairs by the north wall. Uh the agenda item $index is ready for review."
        }

        var verifyMs = 0L
        var loadMs = 0L
        var privacyMs = 0L
        var cleanupMs = 0L
        val privacySections = LocalNameScan.sections(privacyText, 500)
        val cleanupChunks = CleanupRules.chunks(cleanupText, 200)
        val cleanupBefore: ActivityManager.MemoryInfo
        var backend = ""
        try {
            sampler.start()
            assertTrue("Privacy fixture must use multiple production-sized sections.", privacySections.size > 1)
            val privacyStarted = SystemClock.elapsedRealtime()
            val entities = GgufPrivacy.scan(context, privacyText, cancelled) { }
            privacyMs = SystemClock.elapsedRealtime() - privacyStarted
            val found = entities.map { it.text }.toSet()
            assertTrue("Multi-section scan missed Amina Rios. Found $found", "Amina Rios" in found)
            assertTrue("Multi-section scan missed Jonas Bell. Found $found", "Jonas Bell" in found)
            assertTrue("Multi-section scan missed Cedar Annex. Found $found", "Cedar Annex" in found)

            cleanupBefore = memoryInfo()
            checkStart(cleanupBefore)
            assertTrue("Cleanup fixture must use multiple production-sized sections.", cleanupChunks.size > 1)
            val cleanupVerificationStarted = SystemClock.elapsedRealtime()
            GgufPrivacy.openVerified(context, cancelled).use { descriptor ->
                verifyMs += SystemClock.elapsedRealtime() - cleanupVerificationStarted
                val loadStarted = SystemClock.elapsedRealtime()
                GgufRuntime.open(descriptor.fd, preferGpu = true, cancelled = cancelled).use { session ->
                    backend = session.backend
                    loadMs = SystemClock.elapsedRealtime() - loadStarted
                    val cleanupStarted = SystemClock.elapsedRealtime()
                    val engine = GgufCleanupEngine(session)
                    val cleanedSections = cleanupChunks.map { chunk ->
                        engine.clean(chunk, cancelled)
                    }
                    val validated = cleanedSections.zip(cleanupChunks).joinToString("") { (cleaned, original) ->
                        com.hinz.ideamap.cleanup.CleanupAssembly.section(original, cleaned)
                    }
                    cleanupMs = SystemClock.elapsedRealtime() - cleanupStarted
                    assertTrue("Validated cleanup lost the expected count.", "11" in validated)
                    assertTrue("Validated cleanup changed the negated count.", "not 14" in validated.lowercase())
                    assertTrue("Validated cleanup lost the place.", "Cedar Annex" in validated)
                    assertTrue("Validated cleanup lost the person.", "Amina Rios" in validated)
                }
            }
        } finally {
            sampling.set(false)
            sampler.interrupt()
            sampler.join(2_000)
        }

        val lowMemory = sawLowMemory.get() || memoryInfo().lowMemory
        val report = Bundle().apply {
            putString("id", "gguf_migration_device_measurements")
            putLong("startup_available_ram_mib", before.availMem / MIB)
            putLong("cleanup_available_ram_mib", cleanupBefore.availMem / MIB)
            putLong("startup_gate_mib", gate / MIB)
            putString("cleanup_backend", backend)
            putLong("minimum_available_ram_mib", minAvailable.get() / MIB)
            putLong("sampled_peak_app_pss_mib", peakPss.get() * 1024 / MIB)
            putBoolean("android_low_memory_observed", lowMemory)
            putLong("verified_model_ms", verifyMs)
            putLong("runtime_load_ms", loadMs)
            putLong("multisection_privacy_ms", privacyMs)
            putLong("multisection_cleanup_ms", cleanupMs)
            putInt("privacy_sections", privacySections.size)
            putInt("cleanup_sections", cleanupChunks.size)
            putString("data_scope", "synthetic text only; no database writes; no preference writes; no memory pressure")
        }
        Log.i(TAG, report.toString())
        instrumentation.sendStatus(2, report)
        assertFalse("Android reported low memory during inference.", lowMemory)
    }

    private companion object {
        const val TAG = "GgufMigrationDeviceTest"
        const val SAMPLE_INTERVAL_MS = 200L
        const val MIB = 1024L * 1024
    }
}
