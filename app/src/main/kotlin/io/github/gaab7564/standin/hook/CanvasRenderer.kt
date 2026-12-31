package io.github.gaab7564.standin.hook

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import io.github.gaab7564.standin.core.Affine
import io.github.gaab7564.standin.core.CameraFacts
import io.github.gaab7564.standin.core.Orientation
import io.github.gaab7564.standin.core.StreamKind
import io.github.gaab7564.standin.core.orientation
import io.github.gaab7564.standin.core.photoToStream
import io.github.gaab7564.standin.core.visibleExtent
import io.github.gaab7564.standin.core.withExifRotation
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

/** Where the photo goes in a stream, or null without a photo. */
internal fun Scene.place(
    camera: CameraFacts,
    width: Int,
    height: Int,
    orientation: Orientation,
    displayRotation: Int,
): Affine? {
    val photo = photo ?: return null
    val visible = camera.visibleExtent(width, height, displayRotation)
    return photoToStream(state.pose, photo.width, photo.height, visible, orientation)
}

/** Draws the scene as the sensor would see it. */
internal fun Scene.drawSensorImage(target: Bitmap, camera: CameraFacts) {
    val canvas = Canvas(target)
    canvas.drawColor(state.background)
    val photo = photo ?: return
    val rotation = displayRotation()
    val orientation = camera.orientation(StreamKind.SENSOR, rotation)
    val map = place(camera, target.width, target.height, orientation, rotation) ?: return
    canvas.drawBitmap(photo, map.toPixels(photo, target.width, target.height), paint)
}

private fun Affine.toPixels(photo: Bitmap, width: Int, height: Int): Matrix {
    val pixels =
        Affine.scale(1f / photo.width, 1f / photo.height)
            .then(this)
            .then(Affine.scale(width.toFloat(), height.toFloat()))
    return Matrix().apply {
        setValues(
            floatArrayOf(pixels.a, pixels.b, pixels.c, pixels.d, pixels.e, pixels.f, 0f, 0f, 1f)
        )
    }
}

// Enough for any use of a still photo, and it keeps the memory of the other app free.
private const val MAX_PICTURE_SIDE = 4608

/** Encodes a picture that viewers rotate clockwise by [exifRotation]. */
internal fun Scene.encodePicture(
    width: Int,
    height: Int,
    camera: CameraFacts,
    exifRotation: Int,
): ByteArray {
    val shrink = (MAX_PICTURE_SIDE.toFloat() / max(width, height)).coerceAtMost(1f)
    val picture =
        createBitmap(
            (width * shrink).roundToInt().coerceAtLeast(1),
            (height * shrink).roundToInt().coerceAtLeast(1),
        )
    try {
        drawSensorImage(picture, camera)
        val output = ByteArrayOutputStream()
        picture.compress(Bitmap.CompressFormat.JPEG, 95, output)
        return withExifRotation(output.toByteArray(), exifRotation)
    } finally {
        picture.recycle()
    }
}
