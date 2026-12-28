package com.hinz.ideamap.stt

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AudioChunk(val samples: FloatArray, val startFrame: Long, val endFrame: Long)

/** Reads only IdeaMap's canonical PCM16 mono WAVs; memory is bounded per section. */
class PcmChunkReader(file: File, expectedSampleRate: Int, private val sectionSeconds: Int = 25) : Closeable {
    private val input = RandomAccessFile(file, "r")
    val sampleRate: Int
    val totalFrames: Long
    internal val maximumSectionFrames get() = sampleRate * sectionSeconds.toLong()
    init {
        try {
            require(sectionSeconds in 4..25)
            require(input.length() >= 44) { "The audio file is incomplete." }
            val h = ByteArray(44).also { input.readFully(it) }
            val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
            require(String(h, 0, 4) == "RIFF" && String(h, 8, 4) == "WAVE" &&
                String(h, 12, 4) == "fmt " && String(h, 36, 4) == "data" && b.getInt(16) == 16 &&
                b.getShort(20).toInt() == 1 && b.getShort(22).toInt() == 1 &&
                b.getShort(32).toInt() == 2 && b.getShort(34).toInt() == 16) { "Unsupported audio format. Expected an IdeaMap mono WAV recording." }
            sampleRate = b.getInt(24)
            require(sampleRate in 8000..192000 && sampleRate == expectedSampleRate) { "The audio sample rate does not match the recording." }
            val dataBytes = b.getInt(40).toLong() and 0xffffffffL
            require(dataBytes > 0 && dataBytes % 2 == 0L && dataBytes == input.length() - 44) { "The audio file is empty or its length is inconsistent." }
            totalFrames = dataBytes / 2
        } catch (e: Exception) { input.close(); throw e }
    }
    fun next(startFrame: Long): AudioChunk? {
        require(startFrame in 0..totalFrames) { "Saved transcription progress is outside the audio file." }
        if (startFrame == totalFrames) return null
        val count = minOf(maximumSectionFrames, totalFrames - startFrame).toInt()
        val values = readFrames(startFrame, startFrame + count)
        var boundary = count
        if (count == sampleRate * sectionSeconds && startFrame + count < totalFrames) {
            // Prefer a quiet 200 ms boundary in the last five seconds, never dropping samples.
            val width = sampleRate / 5
            val step = sampleRate / 10
            var bestEnergy = 0.01 * 0.01
            for (begin in sampleRate * (if (sectionSeconds == 25) 20 else sectionSeconds - 2)..count - width step step) {
                var energy = 0.0
                for (i in begin until begin + width) energy += values[i] * values[i]
                energy /= width
                if (energy <= bestEnergy) { bestEnergy = energy; boundary = begin + width / 2 }
            }
        }
        return AudioChunk(if (boundary == count) values else values.copyOf(boundary), startFrame, startFrame + boundary)
    }
    /** Read the exact saved section instead of searching again for a quiet boundary. */
    internal fun readFrames(startFrame: Long, endFrame: Long): FloatArray {
        require(startFrame >= 0 && endFrame > startFrame && endFrame <= totalFrames) {
            "Saved section is outside the audio file."
        }
        require(endFrame - startFrame <= maximumSectionFrames) {
            "Saved section is longer than the bounded playback index window."
        }
        val count = (endFrame - startFrame).toInt()
        input.seek(44 + startFrame * 2)
        val bytes = ByteArray(count * 2).also { input.readFully(it) }
        return FloatArray(count) { i ->
            val low = bytes[i * 2].toInt() and 255
            val high = bytes[i * 2 + 1].toInt()
            ((high shl 8) or low) / 32768f
        }
    }

    override fun close() = input.close()
}
