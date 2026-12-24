package com.hinz.ideamap.probe

import android.app.Activity
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Optional local benchmark. It never reads a recording or sends a prompt. */
class GgufProbeActivity : Activity() {
    private var model: Uri? = null
    private lateinit var status: TextView
    private lateinit var run: Button
    private lateinit var pick: Button
    private lateinit var gpu: CheckBox
    private var report = ""
    private val workloadButtons = mutableMapOf<WorkloadRun, Button>()
    private external fun runProbe(fd: Int, gpu: Boolean): String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 40, 32, 40)
        }
        fun label(text: String) = TextView(this).apply { this.text = text; textSize = 16f; column.addView(this) }
        fun button(text: String, action: () -> Unit) = Button(this).apply {
            this.text = text
            setOnClickListener { action() }
            column.addView(this)
        }
        label("Experimental GGUF benchmark")
        label("Choose a local GGUF file. The benchmark uses a fixed fictional prompt and reports memory and timing.")
        pick = button("Choose GGUF file") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }, 10)
        }
        gpu = CheckBox(this).apply { text = "Use GPU through OpenCL"; isChecked = true; column.addView(this) }
        run = button("Run synthetic benchmark") { startBenchmark() }.apply { isEnabled = false }
        button("Copy report") {
            if (report.isNotEmpty()) {
                val clipboard = requireNotNull(getSystemService(ClipboardManager::class.java))
                clipboard.setPrimaryClip(ClipData.newPlainText("GGUF benchmark", report))
            }
        }
        WorkloadRun.entries.forEach { kind ->
            workloadButtons[kind] = button(kind.button) { startWorkloads(kind) }
        }
        status = label("No file selected.")
        updateControls()
        setContentView(ScrollView(this).apply { addView(column) })
    }

    @Deprecated("Used for the local document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 10 || resultCode != RESULT_OK) return
        model = data?.data
        val name = model?.let { uri ->
            runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull()
        } ?: "Selected file"
        status.text = name
        updateControls()
    }

    private fun startBenchmark() {
        val uri = model ?: return
        if (!running.compareAndSet(false, true)) return
        val useGpu = gpu.isChecked
        updateControls()
        status.text = "Running. Keep IdeaMap open."
        val manager = requireNotNull(getSystemService(ActivityManager::class.java))
        val available = { ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }.availMem }
        val before = available()
        val minAvailable = AtomicLong(before)
        val peakPss = AtomicInteger(0)
        val sampling = AtomicBoolean(true)
        Thread {
            val sampler = Thread {
                while (sampling.get()) {
                    val info = Debug.MemoryInfo()
                    Debug.getMemoryInfo(info)
                    peakPss.updateAndGet { maxOf(it, info.totalPss) }
                    minAvailable.updateAndGet { minOf(it, available()) }
                    SystemClock.sleep(500)
                }
            }.apply { start() }
            val result = try {
                contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                    System.loadLibrary("ideamap_gguf")
                    runProbe(descriptor.fd, useGpu)
                } ?: "ERROR: Could not open the selected file."
            } catch (e: Throwable) {
                "ERROR: " + e.javaClass.simpleName + ": " + e.message.orEmpty()
            } finally {
                sampling.set(false)
                sampler.join()
                running.set(false)
            }
            val text = "IdeaMap GGUF benchmark\n$result\n" +
                "Sampled peak app PSS: " + peakPss.get() + " KiB\n" +
                "Available RAM before: " + before / 1024 / 1024 + " MiB\n" +
                "Minimum available RAM: " + minAvailable.get() / 1024 / 1024 + " MiB\n" +
                "GPU allocations may not all appear in PSS."
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    report = text
                    status.text = text
                    updateControls()
                }
            }
        }.start()
    }

    private enum class WorkloadRun(val button: String, val fileName: String) {
        GGUF("Test GGUF tasks", "gguf-results.json"),
        LITERT("Test LiteRT tasks", "litert-results.json"),
        LITERT_SMALL("Test LiteRT small", "litert-small-results.json"),
    }

    private fun updateControls() {
        val idle = !running.get()
        run.isEnabled = idle && model != null
        pick.isEnabled = idle
        gpu.isEnabled = idle
        workloadButtons.forEach { (kind, button) ->
            button.isEnabled = idle && (kind != WorkloadRun.GGUF || model != null)
        }
    }

    private fun startWorkloads(kind: WorkloadRun) {
        val uri = model
        if (kind == WorkloadRun.GGUF && uri == null) return
        if (com.hinz.ideamap.cleanup.CleanupBus.state.value.busy ||
            com.hinz.ideamap.stt.TranscriptionBus.state.value.busy) {
            status.text = "Wait for the active local model task to finish."
            return
        }
        if (!running.compareAndSet(false, true)) return
        updateControls()
        status.text = "Running ${kind.button}. Keep IdeaMap open."
        Thread {
            val resultFile = android.util.AtomicFile(java.io.File(filesDir, kind.fileName))
            val manager = requireNotNull(getSystemService(ActivityManager::class.java))
            val baseline = ProbeMemory.read(manager)
            var peak = baseline
            var peakMappings = probePssByMapping()
            var minAvailable = baseline.availableBytes
            var minHeadroom = baseline.availableBytes - baseline.thresholdBytes
            var lowMemoryObserved = baseline.lowMemory
            val sampler = Thread {
                while (!Thread.currentThread().isInterrupted) {
                    val sample = ProbeMemory.read(manager)
                    if (sample.pssKiB > peak.pssKiB) {
                        peak = sample
                        peakMappings = probePssByMapping()
                    }
                    minAvailable = minOf(minAvailable, sample.availableBytes)
                    minHeadroom = minOf(minHeadroom, sample.availableBytes - sample.thresholdBytes)
                    lowMemoryObserved = lowMemoryObserved || sample.lowMemory
                    try {
                        Thread.sleep(200)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }.apply { start() }
            var contextTokens = if (kind == WorkloadRun.LITERT_SMALL) {
                WORKLOAD_SMALL_CONTEXT_TOKENS
            } else {
                WORKLOAD_4B_CONTEXT_TOKENS
            }
            val startedAt = System.currentTimeMillis()
            val wallStart = SystemClock.elapsedRealtime()
            val payload = try {
                contextTokens = readProbeContext(java.io.File(filesDir, "benchmark-context.txt"), contextTokens)
                val cases = readProbeCases(java.io.File(filesDir, "benchmark-input.json"))
                if (kind == WorkloadRun.GGUF) {
                    val report = requireNotNull(contentResolver.openFileDescriptor(requireNotNull(uri), "r")).use {
                        GgufRuntime.workloads(it.fd, cases, contextTokens)
                    }
                    if (!report.has("error")) {
                        val results = report.getJSONArray("results")
                        check(results.length() == cases.size) { "GGUF returned an unexpected number of cases." }
                        cases.forEachIndexed { index, case ->
                            val result = results.getJSONObject(index)
                            result.put("id", case.id)
                            annotatePrivacyScan(case, result, normalizeGguf = true)
                        }
                    }
                    report.put("backend", "GPU")
                } else {
                    runLiteRtWorkloads(
                        application as com.hinz.ideamap.IdeaMapApp, cases, kind == WorkloadRun.LITERT_SMALL, contextTokens,
                    )
                }
            } catch (failure: Exception) {
                org.json.JSONObject().put("error", "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}")
            } catch (failure: LinkageError) {
                org.json.JSONObject().put("error", "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}")
            } finally {
                sampler.interrupt()
                sampler.join()
            }
            payload.put("runStartedEpochMs", startedAt)
                .put("runElapsedMs", SystemClock.elapsedRealtime() - wallStart)
                .put("contextTokens", contextTokens)
                .put("maxOutputTokens", WORKLOAD_MAX_OUTPUT_TOKENS)
                .put("memorySampleIntervalMs", 200)
                .put("baselinePssKiB", baseline.pssKiB)
                .put("sampledPeakPssKiB", peak.pssKiB)
                .put("additionalPeakPssKiB", peak.pssKiB - baseline.pssKiB)
                .put("kernelPssAtPeak", peakMappings ?: org.json.JSONObject.NULL)
                .put("availableRamBeforeMiB", baseline.availableBytes / 1024 / 1024)
                .put("minimumAvailableRamMiB", minAvailable / 1024 / 1024)
                .put("lowMemoryBefore", baseline.lowMemory)
                .put("lowMemoryObserved", lowMemoryObserved)
                .put("lowMemoryThresholdMiB", baseline.thresholdBytes / 1024 / 1024)
                .put("minimumLowMemoryHeadroomMiB", minHeadroom / 1024 / 1024)
            val text = try {
                val stream = resultFile.startWrite()
                try {
                    stream.write(payload.toString(2).toByteArray(Charsets.UTF_8))
                    resultFile.finishWrite(stream)
                } catch (failure: Exception) {
                    resultFile.failWrite(stream)
                    throw failure
                }
                if (payload.has("error")) "Benchmark failed. See ${kind.fileName}."
                else "Benchmark complete. Saved ${kind.fileName}."
            } catch (failure: Exception) {
                "Could not save ${kind.fileName}: ${failure.javaClass.simpleName}"
            }
            running.set(false)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    status.text = text
                    updateControls()
                }
            }
        }.start()
    }

    companion object {
        private val running = AtomicBoolean(false)
    }
}
