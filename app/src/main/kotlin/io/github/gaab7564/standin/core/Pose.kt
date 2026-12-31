package io.github.gaab7564.standin.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Width divided by height of the frame of a camera sensor, when the camera does not tell. */
const val DEFAULT_SENSOR_ASPECT = 4f / 3f

/**
 * Where the photo is in front of the camera, as seen by somebody who holds the phone upright.
 *
 * Lengths are measured in short sides of the camera frame. The centre is relative to the middle of
 * the frame. At scale 1 the whole photo just fits a phone held in portrait.
 */
data class Pose(
    val centerX: Float = 0f,
    val centerY: Float = 0f,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val mirrored: Boolean = false,
) {
    /** Keeps the photo within reach, so that it can always be dragged back. */
    fun coerced() =
        copy(
            centerX = centerX.finiteOr(0f).coerceIn(-MAX_OFFSET, MAX_OFFSET),
            centerY = centerY.finiteOr(0f).coerceIn(-MAX_OFFSET, MAX_OFFSET),
            scale = scale.finiteOr(1f).coerceIn(MIN_SCALE, MAX_SCALE),
            rotation = rotation.finiteOr(0f).coerceIn(-180f, 180f),
        )

    /** Moves by [panX], [panY] and scales by [zoom] around the point [focusX], [focusY]. */
    fun transformed(panX: Float, panY: Float, zoom: Float, focusX: Float, focusY: Float): Pose {
        val newScale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
        val ratio = newScale / scale
        return copy(
                centerX = focusX + (centerX - focusX) * ratio + panX,
                centerY = focusY + (centerY - focusY) * ratio + panY,
                scale = newScale,
            )
            .coerced()
    }

    companion object {
        const val MIN_SCALE = 0.05f
        const val MAX_SCALE = 10f
        const val MAX_OFFSET = 4f

        private fun Float.finiteOr(fallback: Float) = if (isFinite()) this else fallback
    }
}

/** A pose on the way between two others. The size changes at a steady pace for the eye. */
fun between(from: Pose, to: Pose, fraction: Float): Pose {
    if (fraction >= 1f) return to
    fun mix(start: Float, end: Float) = start + (end - start) * fraction
    return Pose(
            centerX = mix(from.centerX, to.centerX),
            centerY = mix(from.centerY, to.centerY),
            scale = from.scale * (to.scale / from.scale).pow(fraction),
            rotation = mix(from.rotation, to.rotation),
            mirrored = to.mirrored,
        )
        .coerced()
}

/** A size in short sides of the camera frame. */
data class Extent(val width: Float, val height: Float) {
    fun rotated(degrees: Int) =
        if (Math.floorMod(degrees, 180) == 0) this else Extent(height, width)
}

/** The size of the photo at scale 1. */
fun baseExtent(photoWidth: Int, photoHeight: Int): Extent {
    if (photoWidth <= 0 || photoHeight <= 0) return Extent(1f, 1f)
    val unit = min(1f / photoWidth, DEFAULT_SENSOR_ASPECT / photoHeight)
    return Extent(photoWidth * unit, photoHeight * unit)
}

/** The scale at which the photo, not rotated, is entirely inside [frame]. */
fun fitScale(photoWidth: Int, photoHeight: Int, frame: Extent): Float {
    val base = baseExtent(photoWidth, photoHeight)
    return min(frame.width / base.width, frame.height / base.height)
}

/** The scale at which the photo, not rotated, leaves no part of [frame] uncovered. */
fun fillScale(photoWidth: Int, photoHeight: Int, frame: Extent): Float {
    val base = baseExtent(photoWidth, photoHeight)
    return max(frame.width / base.width, frame.height / base.height)
}

/** Maps the unit square of the photo to the unit square of an upright [frame]. */
fun photoToFrame(pose: Pose, photoWidth: Int, photoHeight: Int, frame: Extent): Affine {
    val base = baseExtent(photoWidth, photoHeight)
    val width = base.width * pose.scale * if (pose.mirrored) -1f else 1f
    return Affine.translate(-0.5f, -0.5f)
        .then(Affine.scale(width, base.height * pose.scale))
        .then(Affine.rotate(pose.rotation))
        .then(Affine.translate(pose.centerX, pose.centerY))
        .then(Affine.scale(1f / frame.width, 1f / frame.height))
        .then(Affine.translate(0.5f, 0.5f))
}
