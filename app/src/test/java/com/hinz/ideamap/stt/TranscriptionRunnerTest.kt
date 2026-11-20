package com.hinz.ideamap.stt

import com.hinz.ideamap.audio.WavFile
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TranscriptionRunnerTest {
    private fun audio(rate: Int, seconds: Int): File {
        val file = File.createTempFile("ideamap-stt", ".wav")
        WavFile.create(file, rate)
        // Constant non-silent signal ensures deterministic 25-second boundaries.
        file.appendBytes(ByteArray(rate * seconds * 2) { if (it % 2 == 0) 0 else 16 })
        WavFile.repair(file, rate)
        return file
    }
    private class Engine : SpeechEngine {
        var calls = 0
        var failAt: Int? = null
        override fun transcribe(samples: FloatArray, sampleRate: Int): String {
            calls++
            if (calls == failAt) error("Simulated decode failure")
            return "section $calls"
        }
        override fun close() { }
    }
    @Test fun fiveMinuteAudioIsReadInBoundedContiguousSections() {
        val file = audio(16000, 300)
        try { PcmChunkReader(file, 16000).use { reader ->
            var offset = 0L; var count = 0
            while (true) {
                val chunk = reader.next(offset) ?: break
                assertEquals(offset, chunk.startFrame)
                assertTrue(chunk.samples.size <= 25 * 16000)
                assertEquals(0.125f, chunk.samples.first(), 0.00001f)
                assertEquals(0.125f, chunk.samples.last(), 0.00001f)
                offset = chunk.endFrame; count++
            }
            assertEquals(4800000L, offset); assertEquals(12, count)
        } } finally { file.delete() }
    }
    @Test fun shortIndexWindowsCoverEveryFrameAndResumeAtTheirBoundary() {
        val file = audio(16000, 19)
        try { PcmChunkReader(file, 16000, sectionSeconds = 8).use { reader ->
            val first = reader.next(0)!!
            assertEquals(128000L, first.endFrame)
            var frame = first.endFrame
            while (frame < reader.totalFrames) {
                val next = reader.next(frame)!!
                assertEquals(frame, next.startFrame)
                assertTrue(next.samples.size <= 128000)
                assertEquals(next.samples.size.toLong(), next.endFrame - next.startFrame)
                frame = next.endFrame
            }
            assertEquals(304000L, frame)
            assertNull(reader.next(frame))
        } } finally { file.delete() }
    }
    @Test fun fallbackSampleRateIsPreservedForEngineResampling() {
        val file = audio(48000, 31)
        try { PcmChunkReader(file, 48000).use { reader ->
            assertEquals(48000, reader.sampleRate)
            val first = reader.next(0)!!
            val second = reader.next(first.endFrame)!!
            assertEquals(48000L * 31, second.endFrame)
            assertEquals(first.endFrame, second.startFrame)
            assertNull(reader.next(second.endFrame))
        } } finally { file.delete() }
    }
    @Test fun cancelAndResumeDoNotRepeatSavedWords() = runBlocking {
        val file = audio(16000, 60)
        try { PcmChunkReader(file, 16000).use { reader ->
            val engine = Engine(); var stop = false; var saved = ""; var frame = 0L
            val first = TranscriptionRunner().run(reader, engine, "", 0, { stop }) { text, frames -> saved = text; frame = frames; stop = true }
            assertTrue(first.cancelled); assertEquals(400000L, frame)
            stop = false
            val result = TranscriptionRunner().run(reader, engine, saved, frame, { stop }) { text, frames -> saved = text; frame = frames }
            assertFalse(result.cancelled)
            assertEquals("section 1\n\nsection 2\n\nsection 3", saved)
            assertEquals(960000L, frame); assertEquals(3, engine.calls)
        } } finally { file.delete() }
    }
    @Test fun decodeFailureKeepsOnlyLastSuccessfulCheckpoint() = runBlocking {
        val file = audio(16000, 60)
        try { PcmChunkReader(file, 16000).use { reader ->
            val engine = Engine().apply { failAt = 2 }
            var saved = ""; var frame = 0L
            try {
                TranscriptionRunner().run(reader, engine, "", 0, { false }) { text, frames -> saved = text; frame = frames }
                fail("Expected decode error")
            } catch (_: IllegalStateException) { }
            assertEquals("section 1", saved); assertEquals(400000L, frame)
            assertEquals(1920044L, file.length())
        } } finally { file.delete() }
    }
    @Test fun failedCheckpointDoesNotAdvanceSavedCursor() = runBlocking {
        val file = audio(16000, 30)
        try { PcmChunkReader(file, 16000).use { reader ->
            var savedFrames = 0L
            try {
                TranscriptionRunner().run(reader, Engine(), "", 0, { false }) { _, frames ->
                    if (frames > 0) error("Disk write failed")
                    savedFrames = frames
                }
                fail("Expected persistence error")
            } catch (_: IllegalStateException) { }
            assertEquals(0L, savedFrames)
        } } finally { file.delete() }
    }
    @Test fun invalidAndTruncatedWavsAreRejectedWithoutRewritingAudio() {
        val file = audio(16000, 1)
        try {
            RandomAccessFile(file, "rw").use { it.setLength(100) }
            try { PcmChunkReader(file, 16000).close(); fail("Expected truncated audio rejection") }
            catch (_: IllegalArgumentException) { }
            assertEquals(100L, file.length())
        } finally { file.delete() }
    }
    @Test fun digitalSilenceProducesNoInventedText() = runBlocking {
        val file = File.createTempFile("ideamap-silence", ".wav")
        try {
            WavFile.create(file, 16000); file.appendBytes(ByteArray(32000)); WavFile.repair(file, 16000)
            PcmChunkReader(file, 16000).use { reader ->
                val engine = Engine()
                val result = TranscriptionRunner().run(reader, engine, "", 0, { false }) { _, _ -> }
                assertEquals("", result.text); assertEquals(0, engine.calls); assertEquals(16000L, result.frames)
            }
        } finally { file.delete() }
    }
}
