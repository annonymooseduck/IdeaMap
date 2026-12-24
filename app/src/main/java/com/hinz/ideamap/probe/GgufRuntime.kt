package com.hinz.ideamap.probe

import android.os.SystemClock
import androidx.annotation.Keep
import org.json.JSONObject
import java.io.Closeable
import java.util.function.BooleanSupplier

@Keep
internal object GgufRuntime {
    private const val TIMEOUT_MS = 120_000L
    private const val RUNTIME_ERROR =
        "This phone could not load the GGUF runtime. Choose a LiteRT model in Local models."
    private const val LOAD_ERROR =
        "Could not load Qwen3 4B GGUF. Try again when more memory is available or choose a LiteRT model in Local models."
    private const val STOPPED = "Local generation stopped."
    private const val TIMED_OUT = "Local generation timed out."

    private external fun openSession(fd: Int, gpu: Boolean, cancelled: BooleanSupplier): Long
    private external fun generateSection(
        handle: Long, prompt: Array<String>, grammar: Array<String>, cancelled: BooleanSupplier,
    ): String
    private external fun closeSession(handle: Long)

    fun open(fd: Int, preferGpu: Boolean, cancelled: () -> Boolean): Session {
        check(!cancelled()) { STOPPED }
        try {
            loaded
        } catch (_: LinkageError) {
            error(RUNTIME_ERROR)
        }
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS
        val stop = stopSignal(cancelled, deadline)
        if (preferGpu) {
            try {
                val handle = openSession(fd, true, stop)
                return Session(handle, "GPU", null)
            } catch (_: LinkageError) {
                error(RUNTIME_ERROR)
            } catch (_: IllegalStateException) {
                checkRunning(cancelled, deadline)
                // Try CPU on devices that cannot initialize GPU, without retaining the failed model.
            }
        }
        try {
            val handle = openSession(fd, false, stop)
            return Session(handle, "CPU", if (preferGpu) "GGUF GPU initialization failed. CPU fallback used." else null)
        } catch (_: LinkageError) {
            error(RUNTIME_ERROR)
        } catch (_: IllegalStateException) {
            checkRunning(cancelled, deadline)
            error(LOAD_ERROR)
        }
    }

    // Open, generate and close on a single owner thread. Native code holds exclusive access to llama.cpp.
    class Session internal constructor(
        private var handle: Long,
        val backend: String,
        val backendNote: String?,
    ) : Closeable {
        private val owner = Thread.currentThread()

        fun generate(prompt: String, cancelled: () -> Boolean, grammar: String = ""): String {
            check(Thread.currentThread() === owner && handle != 0L)
            check(!cancelled()) { STOPPED }
            val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS
            val response = try {
                generateSection(handle, arrayOf(prompt), arrayOf(grammar), stopSignal(cancelled, deadline))
            } catch (_: IllegalStateException) {
                checkRunning(cancelled, deadline)
                error("Could not finish this section with GGUF. Retry or choose a LiteRT model in Local models.")
            }
            checkRunning(cancelled, deadline)
            return response
        }

        override fun close() {
            check(Thread.currentThread() === owner)
            if (handle == 0L) return
            closeSession(handle)
            handle = 0L
        }
    }

    private fun stopSignal(cancelled: () -> Boolean, deadline: Long) = BooleanSupplier {
        cancelled() || SystemClock.elapsedRealtime() >= deadline
    }

    private fun checkRunning(cancelled: () -> Boolean, deadline: Long) {
        check(!cancelled()) { STOPPED }
        check(SystemClock.elapsedRealtime() < deadline) { TIMED_OUT }
    }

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

}
