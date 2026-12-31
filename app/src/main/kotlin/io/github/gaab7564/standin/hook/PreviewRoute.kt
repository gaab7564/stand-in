package io.github.gaab7564.standin.hook

import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import io.github.gaab7564.standin.core.Affine
import io.github.gaab7564.standin.core.CameraFacts
import io.github.gaab7564.standin.core.Orientation
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** What a stream needs to know to be drawn. It is asked again for every frame. */
internal class PreviewLayout(
    val orientation: Orientation,
    val displayRotation: Int,
    /** Maps the stream to the camera image, or null to copy the sensor image as it is. */
    val cameraTurn: Affine?,
)

internal enum class FrameClock {
    /** Frames are shown as soon as possible. */
    NONE,

    /** The app compares the time with that of the capture results. */
    CAMERA,

    /** The time has to match that of the recorded sound. */
    MONOTONIC,
}

/**
 * Stands between the camera and one surface of the app. The camera fills [input]; every time it
 * does, a frame with the photo, or a copy of the camera image, goes to the surface of the app.
 */
internal class PreviewRoute(
    private val target: Surface,
    private val camera: CameraFacts,
    @Volatile private var width: Int,
    @Volatile private var height: Int,
    private val clock: FrameClock,
    private val currentLayout: () -> PreviewLayout,
) {
    private val thread = HandlerThread("StandIn-preview").apply { start() }
    private val handler = Handler(thread.looper)

    private lateinit var output: EglOutput
    private lateinit var renderer: PreviewRenderer
    lateinit var texture: SurfaceTexture
        private set

    lateinit var input: Surface
        private set

    private val matrix = FloatArray(16)
    private var failures = 0

    init {
        var problem: Throwable? = null
        runAndWait {
            try {
                output = EglOutput(target)
                renderer = PreviewRenderer()
                texture = SurfaceTexture(renderer.cameraTexture)
                texture.setDefaultBufferSize(width, height)
                texture.setOnFrameAvailableListener({ drawFrame() }, handler)
                input = Surface(texture)
            } catch (e: Throwable) {
                problem = e
            }
        }
        problem?.let {
            thread.quitSafely()
            throw IllegalStateException("cannot prepare a preview", it)
        }
        check(this::input.isInitialized) { "the preview was not ready in time" }
    }

    fun resize(width: Int, height: Int) {
        this.width = width
        this.height = height
        texture.setDefaultBufferSize(width, height)
    }

    /** Returns only when the surface of the app is free again. */
    fun release() {
        runAndWait {
            texture.setOnFrameAvailableListener(null)
            output.disconnect()
            input.release()
            texture.release()
            output.release()
        }
        thread.quitSafely()
    }

    private fun drawFrame() {
        try {
            texture.updateTexImage()
            if (!output.begin(waitForReceiver = clock == FrameClock.MONOTONIC)) {
                report("the surface of the app is not available")
                return
            }
            val scene = SceneSource.current()
            val layout = currentLayout()
            if (scene.enabled) {
                val placement =
                    scene.place(camera, width, height, layout.orientation, layout.displayRotation)
                renderer.drawPhoto(scene.photo, placement, scene.state.background)
            } else {
                drawCameraImage(layout)
            }
            if (output.end(timestamp())) failures = 0 else report("a frame was refused")
        } catch (e: Exception) {
            report("cannot draw a frame", e)
        }
    }

    private fun drawCameraImage(layout: PreviewLayout) {
        if (layout.cameraTurn == null) {
            renderer.drawCamera(SENSOR_MATRIX, Affine.IDENTITY)
        } else {
            texture.getTransformMatrix(matrix)
            renderer.drawCamera(matrix, layout.cameraTurn)
        }
    }

    private fun timestamp(): Long? =
        when (clock) {
            FrameClock.NONE -> null
            FrameClock.CAMERA -> texture.timestamp
            FrameClock.MONOTONIC -> {
                // Many cameras use a clock that also runs while the phone sleeps.
                val time = texture.timestamp
                val awake = System.nanoTime()
                val total = SystemClock.elapsedRealtimeNanos()
                if (abs(time - total) < abs(time - awake)) time - (total - awake) else time
            }
        }

    private fun report(message: String, error: Throwable? = null) {
        // A surface that is going away fails for every frame: one message is enough.
        if (failures++ == 0) Log.w(TAG, message, error)
    }

    private fun runAndWait(action: () -> Unit) {
        val done = CountDownLatch(1)
        handler.post {
            try {
                action()
            } catch (e: Exception) {
                Log.w(TAG, "preview thread", e)
            } finally {
                done.countDown()
            }
        }
        if (!done.await(2, TimeUnit.SECONDS)) Log.w(TAG, "the preview thread is stuck")
    }

    private companion object {
        /** Undoes the vertical flip, because the first row in memory is the top one. */
        val SENSOR_MATRIX =
            floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
    }
}
