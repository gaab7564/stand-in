package io.github.gaab7564.standin.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {
    private val turns = listOf(0, 90, 180, 270)
    private val cameras = turns.flatMap { listOf(CameraFacts(false, it), CameraFacts(true, it)) }

    private fun assertSame(expected: Affine, actual: Affine, hint: String = "") {
        for ((x, y) in listOf(0f to 0f, 1f to 0f, 0f to 1f)) {
            assertEquals(hint, expected.mapX(x, y), actual.mapX(x, y), 1e-4f)
            assertEquals(hint, expected.mapY(x, y), actual.mapY(x, y), 1e-4f)
        }
    }

    @Test
    fun quarterTurnMovesTheTopLeftCornerToTheTopRight() {
        val turn = Affine.quarterTurns(90)
        assertEquals(1f, turn.mapX(0f, 0f), 0f)
        assertEquals(0f, turn.mapY(0f, 0f), 0f)
        assertSame(Affine.IDENTITY, turn.then(Affine.quarterTurns(-90)))
        assertSame(Affine.quarterTurns(180), turn.then(turn))
    }

    @Test
    fun sensorImageIsUprightAfterTheRotationThatAppsApply() {
        for (camera in cameras) for (display in turns) {
            val sensor = camera.orientation(StreamKind.SENSOR, display).map
            val shown = sensor.then(Affine.quarterTurns(camera.uprightRotation(display)))
            assertSame(Affine.IDENTITY, shown, "$camera $display")
        }
    }

    @Test
    fun textureIsTheSensorImageTurnedByTheCameraService() {
        for (camera in cameras) for (display in turns) for (mirrored in listOf(false, true)) {
            val service =
                camera
                    .orientation(StreamKind.SENSOR, display)
                    .map
                    .then(Affine.quarterTurns(camera.sensorOrientation))
                    .then(if (mirrored) Affine.FLIP else Affine.IDENTITY)
            val texture = camera.orientation(StreamKind.TEXTURE, display, mirrored).map
            assertSame(service, texture, "$camera $display $mirrored")
        }
    }

    @Test
    fun oldPreviewIsUprightWithTheRotationFromTheDocumentation() {
        for (camera in cameras) for (display in turns) {
            val upright = camera.uprightRotation(display)
            val chosen = if (camera.front) (360 - upright) % 360 else upright
            val preview = camera.legacyPreviewOrientation(chosen, display).map
            assertSame(if (camera.front) Affine.FLIP else Affine.IDENTITY, preview)
        }
    }

    @Test
    fun wideStreamIsACentredCropOfTheSensor() {
        val camera = CameraFacts(false, 90)
        val full = camera.visibleExtent(640, 480, 0)
        assertEquals(1f, full.width, 1e-4f)
        assertEquals(4f / 3f, full.height, 1e-4f)
        val wide = camera.visibleExtent(1920, 1080, 0)
        assertEquals(0.75f, wide.width, 1e-4f)
        assertEquals(4f / 3f, wide.height, 1e-4f)
        assertEquals(wide, camera.visibleExtent(1080, 1920, 0))
        assertEquals(Extent(wide.height, wide.width), camera.visibleExtent(1920, 1080, 90))
        assertEquals(Extent(1f, 1f), camera.visibleExtent(500, 500, 0))
    }

    @Test
    fun photoAtScaleOneTouchesThePortraitFrame() {
        val frame = Extent(1f, 4f / 3f)
        assertSame(Affine.IDENTITY, photoToFrame(Pose(), 300, 400, frame))
        val wide = photoToFrame(Pose(), 400, 100, frame)
        assertEquals(0f, wide.mapX(0f, 0f), 1e-4f)
        assertTrue(wide.mapY(0f, 0f) > 0.3f)
    }

    @Test
    fun fillCoversAndFitContains() {
        val frame = Extent(1f, 4f / 3f)
        val fill = photoToFrame(Pose(scale = fillScale(400, 100, frame)), 400, 100, frame)
        assertEquals(0f, fill.mapY(0f, 0f), 1e-4f)
        assertTrue(fill.mapX(0f, 0f) < 0f)
        assertEquals(1f, fitScale(400, 100, frame), 1e-4f)
    }

    @Test
    fun zoomKeepsThePointUnderTheFingers() {
        val pose = Pose(0.2f, -0.1f, 0.8f)
        val zoomed = pose.transformed(0f, 0f, 1.5f, 0.3f, 0.4f)
        assertEquals(
            (0.3f - pose.centerX) / pose.scale,
            (0.3f - zoomed.centerX) / zoomed.scale,
            1e-4f,
        )
        assertEquals(
            (0.4f - pose.centerY) / pose.scale,
            (0.4f - zoomed.centerY) / zoomed.scale,
            1e-4f,
        )
    }

    @Test
    fun poseCannotLeaveTheReachableRange() {
        val pose = Pose(Float.NaN, 100f, 0f, 900f).coerced()
        assertEquals(Pose(0f, Pose.MAX_OFFSET, Pose.MIN_SCALE, 180f), pose)
    }

    @Test
    fun `a pose between two others starts and ends exactly there`() {
        val from = Pose(centerX = 1f, scale = 0.5f, rotation = 90f)
        val to = Pose(centerY = -1f, scale = 2f, rotation = -90f, mirrored = true)
        assertEquals(from.copy(mirrored = true), between(from, to, 0f))
        assertEquals(to, between(from, to, 1f))
        val middle = between(from, to, 0.5f)
        assertEquals(0.5f, middle.centerX, 1e-4f)
        assertEquals(-0.5f, middle.centerY, 1e-4f)
        assertEquals(1f, middle.scale, 1e-4f)
        assertEquals(0f, middle.rotation, 1e-4f)
    }
}
