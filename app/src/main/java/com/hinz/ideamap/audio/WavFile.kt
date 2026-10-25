package com.hinz.ideamap.audio

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** PCM16 mono, canonical 44-byte WAV. Recovery derives length from actual disk bytes. */
object WavFile {
    const val HEADER_BYTES = 44L
    const val MAX_DATA_BYTES = 0xfffffff0L - HEADER_BYTES
    fun header(sampleRate: Int, dataBytes: Long): ByteArray {
        require(sampleRate in 8000..192000)
        require(dataBytes in 0..MAX_DATA_BYTES && dataBytes % 2 == 0L)
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt((36 + dataBytes).toInt())
            put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(sampleRate); putInt(sampleRate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(dataBytes.toInt())
        }.array()
    }
    fun create(file: File, sampleRate: Int) {
        RandomAccessFile(file, "rw").use { it.setLength(0); it.write(header(sampleRate, 0)); it.fd.sync() }
    }
    fun repair(file: File, sampleRate: Int): Long {
        require(file.isFile && file.length() >= HEADER_BYTES) { "Audio file is missing or incomplete." }
        RandomAccessFile(file, "rw").use {
            val bytes = ((it.length() - HEADER_BYTES).coerceAtMost(MAX_DATA_BYTES) / 2) * 2
            it.setLength(HEADER_BYTES + bytes)
            it.seek(0); it.write(header(sampleRate, bytes)); it.fd.sync()
            return bytes
        }
    }
    fun durationMs(bytes: Long, sampleRate: Int): Long = bytes * 1000 / (sampleRate * 2L)
}
