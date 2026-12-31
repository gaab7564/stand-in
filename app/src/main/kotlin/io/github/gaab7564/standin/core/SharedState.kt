package io.github.gaab7564.standin.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * Everything a hooked app needs to know, apart from the pixels of the photo.
 *
 * It is stored in one small file of the Xposed framework. The app overwrites it in place and the
 * hooked apps read it again for every frame, so a change is visible in the next one.
 */
data class SharedState(
    val enabled: Boolean = false,
    /** Name of the photo file, or 0 without a photo. */
    val photoId: Long = 0,
    val pose: Pose = Pose(),
    /** Opaque ARGB color around the photo. */
    val background: Int = BLACK,
) {
    fun encode(): ByteArray {
        val bytes = ByteArray(SIZE)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer
            .putInt(MAGIC)
            .putInt(if (enabled) 1 else 0)
            .putLong(photoId)
            .putFloat(pose.centerX)
            .putFloat(pose.centerY)
            .putFloat(pose.scale)
            .putFloat(pose.rotation)
            .putInt(if (pose.mirrored) 1 else 0)
            .putInt(background)
            .putInt(checksum(bytes))
        return bytes
    }

    companion object {
        const val FILE_NAME = "state"
        const val SIZE = 48
        const val BLACK = 0xFF000000.toInt()
        private const val CHECKED_SIZE = SIZE - 8
        // Changes whenever the layout does.
        private const val MAGIC = 0x31495453

        fun photoFileName(id: Long) = "photo-$id"

        /** Returns null when the bytes are incomplete or were being overwritten. */
        fun decode(bytes: ByteArray): SharedState? {
            if (bytes.size < SIZE) return null
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (buffer.getInt() != MAGIC) return null
            val state =
                SharedState(
                    enabled = buffer.getInt() != 0,
                    photoId = buffer.getLong(),
                    pose =
                        Pose(
                            centerX = buffer.getFloat(),
                            centerY = buffer.getFloat(),
                            scale = buffer.getFloat(),
                            rotation = buffer.getFloat(),
                            mirrored = buffer.getInt() != 0,
                        ),
                    background = buffer.getInt(),
                )
            return state.takeIf { buffer.getInt() == checksum(bytes) }
        }

        private fun checksum(bytes: ByteArray) =
            CRC32().apply { update(bytes, 0, CHECKED_SIZE) }.value.toInt()
    }
}
