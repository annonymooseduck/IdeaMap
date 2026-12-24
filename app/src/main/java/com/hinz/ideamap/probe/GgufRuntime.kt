package com.hinz.ideamap.probe

import org.json.JSONObject

internal object GgufRuntime {
    private val loaded by lazy { System.loadLibrary("ideamap_gguf") }

    private external fun runWorkloads(
        fd: Int, prompts: Array<String>, maxTokens: Int, contextTokens: Int, grammars: Array<String>,
    ): String

    private fun generate(
        fd: Int, prompts: Array<String>, contextTokens: Int, grammars: Array<String>,
    ): JSONObject {
        loaded
        return JSONObject(runWorkloads(fd, prompts, WORKLOAD_MAX_OUTPUT_TOKENS, contextTokens, grammars))
    }

    fun workloads(fd: Int, cases: List<ProbeCase>, contextTokens: Int): JSONObject =
        generate(
            fd,
            cases.map(ProbeCase::qwenPrompt).toTypedArray(),
            contextTokens,
            cases.map(ProbeCase::qwenGrammar).toTypedArray(),
        )

    fun privacyBatch(fd: Int, chunks: List<String>): List<String> {
        require(chunks.size in 1..24)
        val response = generate(
            fd,
            chunks.map(::ggufPrivacyPrompt).toTypedArray(),
            WORKLOAD_4B_CONTEXT_TOKENS,
            Array(chunks.size) { GGUF_PRIVACY_GRAMMAR },
        )
        check(!response.has("error")) { "GGUF could not complete the local name scan." }
        val results = response.getJSONArray("results")
        check(results.length() == chunks.size) { "GGUF returned an incomplete name scan." }
        return List(chunks.size) { index ->
            val result = results.getJSONObject(index)
            check(!result.has("error") && result.optString("endReason") == "eog") {
                "GGUF did not complete a name scan section."
            }
            normalizeGgufPrivacyOutput(chunks[index], result.getString("output"))
        }
    }
}
