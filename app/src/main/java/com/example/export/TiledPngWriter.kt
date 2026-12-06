package com.example.export

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Streaming RFC-2083 Lossless RGBA8888 PNG Encoder.
 *
 * Writes PNG scanlines incrementally band-by-band directly to [outputStream],
 * enabling arbitrarily high-resolution tiled exports (e.g., 5K / 8K) without
 * allocating the entire full-resolution bitmap in heap memory.
 *
 * Uses PNG Filter Type 1 (Sub) per scanline + zlib DEFLATE (lossless).
 */
class TiledPngWriter(
    private val outputStream: OutputStream,
    val width: Int,
    val height: Int,
    compressionLevel: Int = 6
) : AutoCloseable {

    private val bufferedOut = BufferedOutputStream(outputStream, 64 * 1024)
    private val deflater = Deflater(compressionLevel)
    private val rawRow = ByteArray(1 + width * 4)
    private val deflateOutBuf = ByteArray(64 * 1024)
    private val idatChunkBuffer = ByteArrayOutputStream(64 * 1024)
    private var headerWritten = false
    private var finished = false
    private var rowsWritten = 0

    init {
        require(width > 0 && height > 0) { "PNG dimensions must be positive: ${width}x${height}" }
    }

    fun writeHeader() {
        if (headerWritten) return
        headerWritten = true

        // 8-byte PNG signature
        bufferedOut.write(PNG_SIGNATURE)

        // IHDR: 13 bytes -> width(4), height(4), bitDepth(1)=8, colorType(1)=6 (RGBA),
        // compression(1)=0, filter(1)=0, interlace(1)=0
        val ihdr = ByteArray(13)
        writeIntBE(ihdr, 0, width)
        writeIntBE(ihdr, 4, height)
        ihdr[8] = 8.toByte()
        ihdr[9] = 6.toByte()
        ihdr[10] = 0.toByte()
        ihdr[11] = 0.toByte()
        ihdr[12] = 0.toByte()
        writeChunk(CHUNK_IHDR, ihdr, 0, ihdr.size)

        // sRGB chunk: rendering intent 0 (Perceptual)
        writeChunk(CHUNK_SRGB, byteArrayOf(0), 0, 1)
    }

    /**
     * Writes [rowCount] horizontal scanlines from [argbPixels] (non-premultiplied 0xAARRGGBB ints,
     * row stride = [width]).
     */
    fun writeArgbBand(argbPixels: IntArray, rowCount: Int) {
        check(!finished) { "PNG stream already finished" }
        if (!headerWritten) writeHeader()
        val rowsToWrite = rowCount.coerceAtMost(height - rowsWritten)
        if (rowsToWrite <= 0) return

        val rowBytes = width * 4
        for (row in 0 until rowsToWrite) {
            val baseIdx = row * width
            rawRow[0] = FILTER_SUB
            var prevR = 0
            var prevG = 0
            var prevB = 0
            var prevA = 0
            var outIdx = 1
            for (x in 0 until width) {
                val px = argbPixels[baseIdx + x]
                val a = (px ushr 24) and 0xFF
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF

                rawRow[outIdx++] = ((r - prevR) and 0xFF).toByte()
                rawRow[outIdx++] = ((g - prevG) and 0xFF).toByte()
                rawRow[outIdx++] = ((b - prevB) and 0xFF).toByte()
                rawRow[outIdx++] = ((a - prevA) and 0xFF).toByte()

                prevR = r
                prevG = g
                prevB = b
                prevA = a
            }

            deflater.setInput(rawRow, 0, 1 + rowBytes)
            drainDeflater(finish = false)
            rowsWritten++
        }
    }

    fun finish() {
        if (finished) return
        finished = true
        if (!headerWritten) writeHeader()

        deflater.finish()
        drainDeflater(finish = true)
        flushIdatChunk()
        writeChunk(CHUNK_IEND, EMPTY_BYTES, 0, 0)
        bufferedOut.flush()
        deflater.end()
    }

    override fun close() {
        runCatching { finish() }
        bufferedOut.close()
    }

    private fun drainDeflater(finish: Boolean) {
        while (!deflater.needsInput()) {
            val produced = deflater.deflate(deflateOutBuf, 0, deflateOutBuf.size)
            if (produced > 0) {
                idatChunkBuffer.write(deflateOutBuf, 0, produced)
                if (idatChunkBuffer.size() >= IDAT_CHUNK_TARGET_SIZE) {
                    flushIdatChunk()
                }
            } else {
                break
            }
        }
        if (finish) {
            var zeroRounds = 0
            while (!deflater.finished()) {
                val produced = deflater.deflate(deflateOutBuf, 0, deflateOutBuf.size)
                if (produced > 0) {
                    zeroRounds = 0
                    idatChunkBuffer.write(deflateOutBuf, 0, produced)
                    if (idatChunkBuffer.size() >= IDAT_CHUNK_TARGET_SIZE) {
                        flushIdatChunk()
                    }
                } else {
                    zeroRounds++
                    if (zeroRounds > 64) break
                }
            }
        }
    }

    private fun flushIdatChunk() {
        if (idatChunkBuffer.size() == 0) return
        val bytes = idatChunkBuffer.toByteArray()
        idatChunkBuffer.reset()
        writeChunk(CHUNK_IDAT, bytes, 0, bytes.size)
    }

    private fun writeChunk(type: ByteArray, data: ByteArray, offset: Int, length: Int) {
        val lenBuf = ByteArray(4)
        writeIntBE(lenBuf, 0, length)
        bufferedOut.write(lenBuf)
        bufferedOut.write(type)
        if (length > 0) {
            bufferedOut.write(data, offset, length)
        }
        val crc = CRC32()
        crc.update(type)
        if (length > 0) {
            crc.update(data, offset, length)
        }
        val crcBuf = ByteArray(4)
        writeIntBE(crcBuf, 0, crc.value.toInt())
        bufferedOut.write(crcBuf)
    }

    companion object {
        private val PNG_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47,
            0x0D, 0x0A, 0x1A, 0x0A
        )
        private val CHUNK_IHDR = byteArrayOf('I'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte())
        private val CHUNK_SRGB = byteArrayOf('s'.code.toByte(), 'R'.code.toByte(), 'G'.code.toByte(), 'B'.code.toByte())
        private val CHUNK_IDAT = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), 'A'.code.toByte(), 'T'.code.toByte())
        private val CHUNK_IEND = byteArrayOf('I'.code.toByte(), 'E'.code.toByte(), 'N'.code.toByte(), 'D'.code.toByte())
        private val EMPTY_BYTES = ByteArray(0)
        private const val FILTER_SUB: Byte = 1
        private const val IDAT_CHUNK_TARGET_SIZE = 64 * 1024

        private fun writeIntBE(buf: ByteArray, offset: Int, value: Int) {
            buf[offset] = ((value ushr 24) and 0xFF).toByte()
            buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
            buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
            buf[offset + 3] = (value and 0xFF).toByte()
        }
    }
}
