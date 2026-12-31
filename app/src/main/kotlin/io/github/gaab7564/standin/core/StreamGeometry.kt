package io.github.gaab7564.standin.core

/** What is known about a camera. */
data class CameraFacts(
    val front: Boolean,
    /** Clockwise rotation that makes the sensor image upright on a phone held normally. */
    val sensorOrientation: Int,
    val sensorAspect: Float = DEFAULT_SENSOR_ASPECT,
)

/** How the receiver of a camera stream expects the image. */
enum class StreamKind {
    /** Pixels in the orientation of the sensor: encoders, image readers and picture files. */
    SENSOR,

    /** Preview in a texture: the camera service turns it upright for the normal orientation. */
    TEXTURE,

    /** Preview in a SurfaceView: the camera service also compensates the rotation of the screen. */
    VIEW,
}

/**
 * The camera image is described as an upright scene that is first mirrored, if [mirrored], and then
 * rotated clockwise by [rotation] degrees.
 */
data class Orientation(val rotation: Int, val mirrored: Boolean) {
    val map: Affine
        get() = (if (mirrored) Affine.FLIP else Affine.IDENTITY).then(Affine.quarterTurns(rotation))
}

/** Clockwise rotation that makes the sensor image upright on the screen, without mirroring. */
fun CameraFacts.uprightRotation(displayRotation: Int): Int =
    Math.floorMod(
        if (front) sensorOrientation + displayRotation else sensorOrientation - displayRotation,
        360,
    )

/** Orientation of a stream of the camera2 API. [mirrored] only concerns previews. */
fun CameraFacts.orientation(
    kind: StreamKind,
    displayRotation: Int,
    mirrored: Boolean = front,
): Orientation =
    when (kind) {
        StreamKind.SENSOR -> Orientation(-uprightRotation(displayRotation), false)
        StreamKind.TEXTURE -> {
            val turn = if (front) -displayRotation else displayRotation
            Orientation(if (mirrored) -turn else turn, mirrored)
        }
        StreamKind.VIEW -> Orientation(0, mirrored)
    }

/** Orientation of a preview of the old camera API, rotated by the app with [displayOrientation]. */
fun CameraFacts.legacyPreviewOrientation(
    displayOrientation: Int,
    displayRotation: Int,
): Orientation {
    val upright = uprightRotation(displayRotation)
    return Orientation(
        if (front) displayOrientation + upright else displayOrientation - upright,
        front,
    )
}

/**
 * The part of the scene that a stream shows, upright. Like a real camera, streams with different
 * proportions are centred crops of the same sensor frame.
 */
fun CameraFacts.visibleExtent(width: Int, height: Int, displayRotation: Int): Extent {
    val long = maxOf(width, height, 1).toFloat()
    val short = minOf(width, height).coerceAtLeast(1).toFloat()
    val aspect = long / short
    val onSensor =
        if (aspect >= sensorAspect) Extent(sensorAspect, sensorAspect / aspect)
        else Extent(aspect, 1f)
    return onSensor.rotated(uprightRotation(displayRotation))
}

/** Maps the unit square of the photo to the unit square of a stream. */
fun photoToStream(
    pose: Pose,
    photoWidth: Int,
    photoHeight: Int,
    visible: Extent,
    orientation: Orientation,
): Affine = photoToFrame(pose, photoWidth, photoHeight, visible).then(orientation.map)
