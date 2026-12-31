package io.github.gaab7564.standin

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import kotlin.math.max

/** Copies of the photos chosen by the user, small enough to be loaded quickly by other apps. */
class PhotoLibrary(private val folder: File, private val resolver: ContentResolver) {
    fun list(): List<Long> =
        folder.list().orEmpty().mapNotNull(String::toLongOrNull).sortedDescending()

    fun file(id: Long) = folder.resolve(id.toString())

    fun add(uri: Uri): Long {
        val bitmap = decode(ImageDecoder.createSource(resolver, uri), MAX_SIDE)
        val id = System.currentTimeMillis()
        folder.mkdirs()
        val temporary = folder.resolve("$id.tmp")
        try {
            temporary.outputStream().use {
                if (bitmap.hasAlpha()) bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                else bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)
            }
            check(temporary.renameTo(file(id))) { "cannot store the photo" }
        } finally {
            temporary.delete()
            bitmap.recycle()
        }
        return id
    }

    fun delete(id: Long) {
        file(id).delete()
    }

    /** Returns null if the photo has just been deleted. */
    fun load(id: Long, maxSide: Int): Bitmap? =
        try {
            decode(ImageDecoder.createSource(file(id)), maxSide)
        } catch (_: java.io.IOException) {
            null
        }

    private fun decode(source: ImageDecoder.Source, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > maxSide) {
                decoder.setTargetSize(
                    (info.size.width * maxSide / longest).coerceAtLeast(1),
                    (info.size.height * maxSide / longest).coerceAtLeast(1),
                )
            }
        }

    private companion object {
        const val MAX_SIDE = 2560
    }
}
