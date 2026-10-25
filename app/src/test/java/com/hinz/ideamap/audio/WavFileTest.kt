package com.hinz.ideamap.audio

import com.hinz.ideamap.data.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavFileTest {
    @Test fun finalizesFiveMinutesAndPreservesSamples() {
        val file = File.createTempFile("ideamap", ".wav")
        try {
            WavFile.create(file, 16000)
            val samples = ByteArray(16000 * 2 * 300) { (it % 127).toByte() }
            file.appendBytes(samples)
            val bytes = WavFile.repair(file, 16000)
            val result = file.readBytes()
            assertEquals(300000L, WavFile.durationMs(bytes, 16000))
            assertEquals("RIFF", String(result, 0, 4)); assertEquals("WAVE", String(result, 8, 4))
            val header = ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(samples.size, header.getInt(40)); assertEquals(samples.size + 36, header.getInt(4))
            assertArrayEquals(samples, result.copyOfRange(44, result.size))
        } finally { file.delete() }
    }
    @Test fun recoversStaleHeaderAndDiscardsOnlyPartialSample() {
        val file = File.createTempFile("ideamap", ".wav")
        try {
            WavFile.create(file, 48000); file.appendBytes(byteArrayOf(1,2,3,4,5))
            assertEquals(4L, WavFile.repair(file, 48000))
            assertEquals(48L, file.length())
            assertArrayEquals(byteArrayOf(1,2,3,4), file.readBytes().copyOfRange(44,48))
            assertEquals(4L, WavFile.repair(file, 48000)) // repeated recovery is safe
        } finally { file.delete() }
    }
    @Test fun missingOrTruncatedFileIsNotInvented() {
        val file = File.createTempFile("ideamap", ".wav")
        file.writeBytes(byteArrayOf(1,2))
        try { WavFile.repair(file, 16000); fail("Expected failure") }
        catch (_: IllegalArgumentException) { assertEquals(2L, file.length()) }
        finally { file.delete() }
    }
    @Test fun onlySuccessfulNonemptyCaptureIsRecorded() {
        assertEquals(RecordingStatus.RECORDED, RecordingRules.completed(32000, null))
        assertEquals(RecordingStatus.INTERRUPTED, RecordingRules.completed(32000, "storage full"))
        assertEquals(RecordingStatus.INTERRUPTED, RecordingRules.completed(0, null))
        assertEquals(RecordingStatus.INTERRUPTED, RecordingRules.completed(0, "microphone unavailable"))
    }
}
