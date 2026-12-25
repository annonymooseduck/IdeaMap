package com.hinz.ideamap.probe

import android.app.ActivityManager
import android.os.Debug
import android.os.SystemClock
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.cleanup.CleanupBackend
import com.hinz.ideamap.models.LocalModel
import com.hinz.ideamap.models.ModelCatalog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal const val WORKLOAD_4B_CONTEXT_TOKENS = 2048
internal const val WORKLOAD_SMALL_CONTEXT_TOKENS = 4096

internal fun readProbeContext(input: File, defaultTokens: Int): Int {
    if (!input.isFile) return defaultTokens
    require(input.length() in 1..32) { "benchmark-context.txt must contain 2048 or 4096." }
    val tokens = input.readText().trim().toIntOrNull()
    require(tokens == 2048 || tokens == 4096) { "benchmark-context.txt must contain 2048 or 4096." }
    return checkNotNull(tokens)
}

internal data class ProbeMemory(
    val pssKiB: Int,
    val availableBytes: Long,
    val thresholdBytes: Long,
    val lowMemory: Boolean,
) {
    companion object {
        fun read(manager: ActivityManager): ProbeMemory {
            val system = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
            val app = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
            return ProbeMemory(app.totalPss, system.availMem, system.threshold, system.lowMemory)
        }
    }
}

internal fun probePssByMapping(): JSONObject? {
    // Kernel smaps does not include Android memtrack, so the total need not equal Debug PSS.
    val fields = mapOf("Pss_Anon:" to "anonymousKiB", "Pss_File:" to "fileKiB", "Pss_Shmem:" to "sharedKiB")
    val result = JSONObject()
    try {
        File("/proc/self/smaps_rollup").useLines { lines ->
            lines.forEach { line ->
                fields[line.substringBefore(' ')]?.let { key ->
                    line.substringAfter(' ').trim().substringBefore(' ').toLongOrNull()?.let { result.put(key, it) }
                }
            }
        }
    } catch (_: IOException) {
        return null
    } catch (_: SecurityException) {
        return null
    }
    return result.takeIf { it.length() > 0 }
}
internal const val WORKLOAD_MAX_OUTPUT_TOKENS = 512

internal data class ProbeCase(val id: String, val prompt: String, val system: String?) {
    fun qwenPrompt(): String {
        val transcript = privacyScanTranscript()
        return if (transcript == null) qwenChatPrompt() else ggufPrivacyPrompt(transcript)
    }

    fun qwenGrammar(): String = if (privacyScanTranscript() == null) "" else GGUF_PRIVACY_GRAMMAR

    private fun qwenChatPrompt(): String = buildString {
        if (system != null) append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
        append("<|im_start|>user\n").append(prompt).append("<|im_end|>\n")
        append("<|im_start|>assistant\n<think>\n\n</think>\n\n")
    }
}

internal fun readProbeCases(input: File): List<ProbeCase> {
    require(input.isFile && input.length() in 1..262144) { "Expected private benchmark-input.json (up to 256 KiB)." }
    val entries = JSONArray(input.readText())
    require(entries.length() in 1..24) { "Expected 1 to 24 fictional benchmark cases." }
    val cases = (0 until entries.length()).map { index ->
        val entry = entries.getJSONObject(index)
        val id = entry.getString("id")
        val prompt = entry.getString("prompt")
        val system = entry.optString("system").takeIf { it.isNotBlank() && !entry.isNull("system") }
        require(id.matches(Regex("[A-Za-z0-9_-]{1,64}")) && prompt.isNotBlank()) { "Invalid benchmark case at index $index." }
        require(listOfNotNull(prompt, system).none { "<|im_start|>" in it || "<|im_end|>" in it }) {
            "Benchmark text uses reserved template markers at index $index."
        }
        ProbeCase(id, prompt, system)
    }
    require(cases.map { it.id }.toSet().size == cases.size) { "Benchmark case IDs must be unique." }
    return cases
}

internal fun runLiteRtWorkloads(
    app: IdeaMapApp, cases: List<ProbeCase>, small: Boolean, contextTokens: Int,
): JSONObject {
    val model = if (small) ModelCatalog.small else ModelCatalog.large
    return app.models.withLiteRtModel(model) { cache -> benchmarkLiteRtModel(app, model, cases, contextTokens, cache) }
}

private fun benchmarkLiteRtModel(
    app: IdeaMapApp, model: LocalModel, cases: List<ProbeCase>, contextTokens: Int, cache: File,
): JSONObject {
    check(app.models.ready(model)) { "Download ${model.label} in Local models first." }
    val path = File(app.models.directory(model), "model.litertlm").absolutePath
    val backendOverride = File(app.filesDir, "benchmark-backend.txt")
    val forceCpu = model == ModelCatalog.large && backendOverride.isFile && backendOverride.length() in 1..16 &&
        backendOverride.readText().trim().equals("CPU", ignoreCase = true)
    val loadStart = SystemClock.elapsedRealtime()
    val choice = CleanupBackend.create(preferGpu = !forceCpu) { useGpu ->
        val engine = Engine(EngineConfig(
            modelPath = path,
            backend = if (useGpu) Backend.GPU() else Backend.CPU(threadCount = 4),
            maxNumTokens = contextTokens,
            cacheDir = cache.absolutePath,
        ))
        try {
            engine.initialize()
            engine
        } catch (failure: Throwable) {
            runCatching { engine.close() }
            throw failure
        }
    }
    val loadMs = SystemClock.elapsedRealtime() - loadStart
    val results = JSONArray()
    choice.value.use { engine ->
        for (case in cases) {
            val start = SystemClock.elapsedRealtime()
            val config = ConversationConfig(
                systemInstruction = case.system?.let { Contents.of(it) },
                samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                maxOutputToken = WORKLOAD_MAX_OUTPUT_TOKENS,
                thinkingConfig = ThinkingConfig(enableThinking = false),
                extraContext = mapOf("enable_thinking" to false),
            )
            val output = StringBuilder()
            val done = CompletableFuture<Long>()
            var firstOutputMs: Long? = null
            engine.createConversation(config).use { conversation ->
                conversation.sendMessageAsync(case.prompt, object : MessageCallback {
                    override fun onMessage(message: Message) {
                        val part = message.toString()
                        synchronized(output) {
                            if (firstOutputMs == null && part.isNotEmpty()) {
                                firstOutputMs = SystemClock.elapsedRealtime() - start
                            }
                            output.append(part)
                        }
                    }

                    override fun onDone() {
                        done.complete(SystemClock.elapsedRealtime() - start)
                    }

                    override fun onError(throwable: Throwable) {
                        done.completeExceptionally(throwable)
                    }
                })
                val elapsedMs = try {
                    done.get(150, TimeUnit.SECONDS)
                } catch (_: TimeoutException) {
                    conversation.cancelProcess()
                    error("LiteRT case ${case.id} timed out after 150 seconds.")
                }
                synchronized(output) {
                    val result = JSONObject()
                        .put("id", case.id)
                        .put("output", output.toString())
                        .put("elapsedMs", elapsedMs)
                        .put("firstOutputMs", firstOutputMs ?: JSONObject.NULL)
                    annotatePrivacyScan(case, result)
                    results.put(result)
                }
            }
        }
    }
    return JSONObject()
        .put("model", model.id)
        .put("backend", choice.name)
        .put("requestedBackend", if (forceCpu) "CPU" else "GPU with CPU fallback")
        .put("backendNote", choice.note ?: JSONObject.NULL)
        .put("loadMs", loadMs)
        .put("results", results)
}
