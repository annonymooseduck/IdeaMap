package com.hinz.ideamap.probe

import android.app.ActivityManager
import android.os.Debug
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

internal const val WORKLOAD_4B_CONTEXT_TOKENS = 2048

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
