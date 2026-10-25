package com.hinz.ideamap.stt

import java.io.Closeable

interface SpeechEngine : Closeable {
    fun transcribe(samples: FloatArray, sampleRate: Int): String
}
data class TranscriptionResult(val text: String, val frames: Long, val cancelled: Boolean)

/** Persist each complete section before advancing; retry resumes exactly at that frame. */
class TranscriptionRunner {
    suspend fun run(
        reader: PcmChunkReader,
        engine: SpeechEngine,
        initialText: String,
        initialFrames: Long,
        cancelled: () -> Boolean,
        checkpoint: suspend (text: String, frames: Long) -> Unit,
    ): TranscriptionResult {
        require(initialFrames in 0..reader.totalFrames)
        var text = initialText
        var frames = initialFrames
        while (frames < reader.totalFrames && !cancelled()) {
            val chunk = checkNotNull(reader.next(frames))
            // Exactly digital silence has no speech; no heuristic suppresses quiet speech.
            val nextText = if (chunk.samples.all { it == 0f }) "" else engine.transcribe(chunk.samples, reader.sampleRate).trim()
            val updated = listOf(text, nextText).filter { it.isNotBlank() }.joinToString("\n\n")
            checkpoint(updated, chunk.endFrame)
            text = updated
            frames = chunk.endFrame
        }
        return TranscriptionResult(text, frames, cancelled() && frames < reader.totalFrames)
    }
}
