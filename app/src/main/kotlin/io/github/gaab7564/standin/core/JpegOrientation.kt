package io.github.gaab7564.standin.core

/** Adds a minimal Exif block with the clockwise [rotation] that viewers have to apply. */
fun withExifRotation(jpeg: ByteArray, rotation: Int): ByteArray {
    val orientation =
        when (Math.floorMod(rotation, 360)) {
            90 -> 6
            180 -> 3
            270 -> 8
            else -> 1
        }
    require(jpeg.size > 2 && jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte()) { "not a JPEG" }
    val block =
        byteArrayOf(
            0xFF.toByte(),
            0xE1.toByte(),
            0,
            34, // APP1 and its length
            'E'.code.toByte(),
            'x'.code.toByte(),
            'i'.code.toByte(),
            'f'.code.toByte(),
            0,
            0,
            'M'.code.toByte(),
            'M'.code.toByte(),
            0,
            42,
            0,
            0,
            0,
            8, // big-endian TIFF header
            0,
            1, // one entry
            0x01,
            0x12,
            0,
            3,
            0,
            0,
            0,
            1,
            0,
            orientation.toByte(),
            0,
            0, // orientation
            0,
            0,
            0,
            0, // no other directory
        )
    return jpeg.copyOfRange(0, 2) + block + jpeg.copyOfRange(2, jpeg.size)
}
