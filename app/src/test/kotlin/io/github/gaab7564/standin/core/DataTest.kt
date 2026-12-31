package io.github.gaab7564.standin.core

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DataTest {
    private val state =
        SharedState(true, 1_234_567_890_123, Pose(0.5f, -0.25f, 2f, 45f, true), 0xFF808080.toInt())

    @Test
    fun stateSurvivesTheFile() {
        val bytes = state.encode()
        assertEquals(SharedState.SIZE, bytes.size)
        assertEquals(state, SharedState.decode(bytes))
    }

    @Test
    fun damagedStateIsIgnored() {
        assertNull(SharedState.decode(ByteArray(SharedState.SIZE)))
        assertNull(SharedState.decode(ByteArray(3)))
        for (index in 0 until 44) {
            val bytes = state.encode()
            bytes[index] = (bytes[index] + 1).toByte()
            assertNull("byte $index", SharedState.decode(bytes))
        }
    }

    private fun solid(color: Int) = { _: Int, rows: Int, into: IntArray ->
        into.fill(color, 0, rows * 4)
    }

    private fun nv21(color: Int): ByteArray {
        val data = ByteArray(4 * 4 * 3 / 2)
        val buffer = ByteBuffer.wrap(data)
        YuvWriter(4, 4)
            .write(
                PlaneTarget(buffer, 0, 4, 1),
                ChromaTarget.Interleaved(buffer, 16, 4, uFirst = false),
                solid(color),
            )
        return data
    }

    @Test
    fun colorsUseTheFullRange() {
        assertEquals(255, nv21(0xFFFFFFFF.toInt())[0].toInt() and 0xFF)
        assertEquals(128, nv21(0xFFFFFFFF.toInt())[16].toInt() and 0xFF)
        assertEquals(0, nv21(0xFF000000.toInt())[0].toInt())
        val red = nv21(0xFFFF0000.toInt())
        assertEquals(77, red[0].toInt())
        assertEquals("V comes first", 255, red[16].toInt() and 0xFF)
        assertEquals(85, red[17].toInt())
    }

    @Test
    fun allLayoutsHoldTheSameValues() {
        val expected = nv21(0xFF2060C0.toInt())
        val luma = ByteBuffer.allocate(6 * 3 + 4)
        // The last row of a real plane ends with its last pixel.
        val u = ByteBuffer.allocate(6 + 3)
        val v = ByteBuffer.allocate(6 + 3)
        YuvWriter(4, 4)
            .write(
                PlaneTarget(luma, 0, 6, 1),
                ChromaTarget.Separate(PlaneTarget(u, 0, 6, 2), PlaneTarget(v, 0, 6, 2)),
                solid(0xFF2060C0.toInt()),
            )
        assertEquals(expected[15], luma[21])
        assertEquals(expected[16], v[8])
        assertEquals(expected[17], u[8])
    }

    @Test
    fun oddSizesAreAccepted() {
        val data = ByteBuffer.allocate(5 * 5 + 3 * 3 * 2)
        YuvWriter(5, 5).write(
            PlaneTarget(data, 0, 5, 1),
            ChromaTarget.Separate(PlaneTarget(data, 25, 3, 1), PlaneTarget(data, 34, 3, 1)),
        ) { _, rows, into ->
            into.fill(-1, 0, rows * 5)
        }
        assertArrayEquals(ByteArray(25) { -1 }, data.array().copyOf(25))
        assertTrue(data.array().drop(25).all { it == 128.toByte() })
    }

    @Test
    fun exifBlockFollowsTheStartOfThePicture() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)
        val result = withExifRotation(jpeg, 90)
        assertEquals(jpeg.size + 36, result.size)
        assertEquals(6, result[2 + 2 + 2 + 6 + 8 + 2 + 9].toInt())
        assertArrayEquals(byteArrayOf(1, 2, 3), result.copyOfRange(38, 41))
    }
}
