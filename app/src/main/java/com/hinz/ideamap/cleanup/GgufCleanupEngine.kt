package com.hinz.ideamap.cleanup

import com.hinz.ideamap.probe.GgufRuntime

internal class GgufCleanupEngine(private val session: GgufRuntime.Session) : CleanupEngine {
    val backend get() = "GGUF ${session.backend}"
    val backendNote get() = session.backendNote

    override suspend fun clean(text: String, cancelled: () -> Boolean): String {
        // Copy sections with template delimiters unchanged rather than passing them as model controls.
        if ("<|" in text || "<think>" in text || "</think>" in text) return text
        val output = session.generate(prompt(CleanupPrompt.system, CleanupPrompt.user(text)), cancelled)
        return CleanupRules.validate(text, output)
    }

    fun generateSynthetic(system: String?, user: String, cancelled: () -> Boolean): String =
        session.generate(prompt(system, user), cancelled)

    override fun close() = session.close()

    companion object {
        fun prompt(system: String?, user: String): String = buildString {
            if (system != null) append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
            append("<|im_start|>user\n").append(user).append("<|im_end|>\n")
            append("<|im_start|>assistant\n<think>\n\n</think>\n\n")
        }
    }
}
