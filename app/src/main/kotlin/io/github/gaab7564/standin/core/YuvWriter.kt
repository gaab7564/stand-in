package io.github.gaab7564.standin.core

import java.nio.ByteBuffer

/** Destination of one image plane. Rows start at [offset] in [buffer]. */
class PlaneTarget(
    val buffer: ByteBuffer,
    val offset: Int,
    val rowStride: Int,
    val pixelStride: Int,
)

/** Where the two chroma planes are. */
sealed interface ChromaTarget {
    class Separate(val u: PlaneTarget, val v: PlaneTarget) : ChromaTarget

    /** Both planes share one buffer and alternate byte by byte, as in NV12 and NV21. */
    class Interleaved(
        val buffer: ByteBuffer,
        val offset: Int,
        val rowStride: Int,
        val uFirst: Boolean,
    ) : ChromaTarget
}

/** Converts opaque ARGB pixels to 4:2:0 with the full range BT.601 colors used by cameras. */
class YuvWriter(private val width: Int, private val height: Int) {
    private val chromaWidth = (width + 1) / 2
    private val pixels = IntArray(width * 2)
    private val lumaRow = ByteArray(width)
    private val u = ByteArray(chromaWidth)
    private val v = ByteArray(chromaWidth)

    /** [readRows] copies the given number of rows, from the given one, into the array. */
    fun write(
        luma: PlaneTarget,
        chroma: ChromaTarget,
        readRows: (firstRow: Int, rows: Int, into: IntArray) -> Unit,
    ) {
        require(luma.pixelStride == 1) { "unexpected luma layout" }
        var row = 0
        while (row < height) {
            val rows = minOf(2, height - row)
            readRows(row, rows, pixels)
            for (line in 0 until rows) {
                convertLuma(line * width)
                luma.buffer.putRow(luma.offset + (row + line) * luma.rowStride, lumaRow, width)
            }
            convertChroma(if (rows == 2) width else 0)
            writeChroma(chroma, row / 2)
            row += 2
        }
    }

    private fun convertLuma(start: Int) {
        for (x in 0 until width) {
            val color = pixels[start + x]
            val red = color shr 16 and 0xFF
            val green = color shr 8 and 0xFF
            val blue = color and 0xFF
            lumaRow[x] = (77 * red + 150 * green + 29 * blue + 128 shr 8).toByte()
        }
    }

    private fun convertChroma(secondRow: Int) {
        for (x in 0 until chromaWidth) {
            val left = x * 2
            val right = minOf(left + 1, width - 1)
            val a = pixels[left]
            val b = pixels[right]
            val c = pixels[secondRow + left]
            val d = pixels[secondRow + right]
            val red =
                (a shr 16 and 0xFF) +
                    (b shr 16 and 0xFF) +
                    (c shr 16 and 0xFF) +
                    (d shr 16 and 0xFF)
            val green =
                (a shr 8 and 0xFF) + (b shr 8 and 0xFF) + (c shr 8 and 0xFF) + (d shr 8 and 0xFF)
            val blue = (a and 0xFF) + (b and 0xFF) + (c and 0xFF) + (d and 0xFF)
            u[x] =
                (128 + (-43 * red - 85 * green + 128 * blue + 512 shr 10)).coerceIn(0, 255).toByte()
            v[x] =
                (128 + (128 * red - 107 * green - 21 * blue + 512 shr 10)).coerceIn(0, 255).toByte()
        }
    }

    private fun writeChroma(target: ChromaTarget, row: Int) {
        when (target) {
            is ChromaTarget.Separate -> {
                writeSeparate(target.u, row, u)
                writeSeparate(target.v, row, v)
            }
            is ChromaTarget.Interleaved -> {
                val line = scratch(chromaWidth * 2)
                val uShift = if (target.uFirst) 0 else 1
                for (x in 0 until chromaWidth) {
                    line[2 * x + uShift] = u[x]
                    line[2 * x + 1 - uShift] = v[x]
                }
                target.buffer.putRow(target.offset + row * target.rowStride, line, line.size)
            }
        }
    }

    private fun writeSeparate(target: PlaneTarget, row: Int, values: ByteArray) {
        val start = target.offset + row * target.rowStride
        if (target.pixelStride == 1) {
            target.buffer.putRow(start, values, chromaWidth)
        } else {
            val line = scratch((chromaWidth - 1) * target.pixelStride + 1)
            for (x in 0 until chromaWidth) line[x * target.pixelStride] = values[x]
            target.buffer.putRow(start, line, line.size)
        }
    }

    private var scratchRow = ByteArray(0)

    private fun scratch(size: Int): ByteArray {
        if (scratchRow.size != size) scratchRow = ByteArray(size)
        return scratchRow
    }

    /** Writes at an absolute position; the last row of a plane may be shorter than the others. */
    private fun ByteBuffer.putRow(position: Int, row: ByteArray, length: Int) {
        val count = minOf(length, capacity() - position)
        if (count <= 0) return
        clear()
        position(position)
        put(row, 0, count)
        clear()
    }
}
