@file:Suppress("DEPRECATION")

package io.github.gaab7564.standin.hook

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.util.Log
import android.view.Surface
import androidx.core.graphics.createBitmap
import io.github.gaab7564.standin.core.Affine
import io.github.gaab7564.standin.core.CameraFacts
import io.github.gaab7564.standin.core.ChromaTarget
import io.github.gaab7564.standin.core.PlaneTarget
import io.github.gaab7564.standin.core.YuvWriter
import io.github.gaab7564.standin.core.legacyPreviewOrientation
import io.github.libxposed.api.XposedInterface
import java.nio.ByteBuffer
import java.util.Collections
import java.util.WeakHashMap

/** The API that Android replaced with camera2. Some apps still use it. */
internal object LegacyCameraHooks {
    private class Device(val facts: CameraFacts) {
        @Volatile var displayOrientation = 0
        var route: PreviewRoute? = null
        /** The texture of the app, which needs to be told the size of the frames. */
        var appTexture: SurfaceTexture? = null
        private var bitmap: Bitmap? = null

        fun canvasFor(width: Int, height: Int): Bitmap =
            bitmap?.takeIf { it.width == width && it.height == height }
                ?: createBitmap(width, height).also { bitmap = it }
    }

    private val devices = Collections.synchronizedMap(WeakHashMap<Camera, Device>())

    fun install(framework: XposedInterface) {
        val type = Camera::class.java
        for (constructor in type.declaredConstructors) {
            if (constructor.parameterTypes.firstOrNull() != Int::class.javaPrimitiveType) continue
            framework.hook(constructor).intercept { chain ->
                val result = chain.proceed()
                val info = Camera.CameraInfo()
                Camera.getCameraInfo(chain.getArg(0) as Int, info)
                val front = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                devices[chain.thisObject as Camera] = Device(CameraFacts(front, info.orientation))
                result
            }
        }

        framework.hookMethods(type, "setPreviewTexture") { chain ->
            val texture = chain.getArg(0) as SurfaceTexture?
            val route = connect(chain, texture?.let(::Surface), texture)
            if (route == null) chain.proceed() else chain.proceed(arrayOf<Any?>(route.texture))
        }
        // setPreviewDisplay ends here too.
        framework.hookMethods(type, "setPreviewSurface") { chain ->
            val route = connect(chain, chain.getArg(0) as Surface?, null)
            if (route == null) chain.proceed() else chain.proceed(arrayOf<Any?>(route.input))
        }
        framework.hookMethods(type, "startPreview") { chain ->
            val camera = chain.thisObject as Camera
            devices[camera]?.let { device ->
                val size = camera.parameters.previewSize
                device.route?.resize(size.width, size.height)
                device.appTexture?.setDefaultBufferSize(size.width, size.height)
            }
            chain.proceed()
        }
        framework.hookMethods(type, "setDisplayOrientation") { chain ->
            val result = chain.proceed()
            devices[chain.thisObject]?.displayOrientation = chain.getArg(0) as Int
            result
        }
        framework.hookMethods(type, "release") { chain ->
            try {
                chain.proceed()
            } finally {
                devices[chain.thisObject]?.disconnect()
            }
        }

        for (name in
            listOf(
                "setPreviewCallback",
                "setPreviewCallbackWithBuffer",
                "setOneShotPreviewCallback",
            )) {
            framework.hookMethods(type, name) { chain ->
                val callback = chain.getArg(0) as Camera.PreviewCallback?
                chain.proceed(arrayOf<Any?>(callback?.let(::replacePreview)))
            }
        }
        // The version with fewer arguments calls the other one.
        val takePicture =
            type.getDeclaredMethod(
                "takePicture",
                Camera.ShutterCallback::class.java,
                Camera.PictureCallback::class.java,
                Camera.PictureCallback::class.java,
                Camera.PictureCallback::class.java,
            )
        framework.hook(takePicture).intercept { chain ->
            val args = chain.args.toTypedArray()
            args[1] = (args[1] as Camera.PictureCallback?)?.let(::hidePicture)
            args[2] = (args[2] as Camera.PictureCallback?)?.let(::hidePicture)
            args[3] = (args[3] as Camera.PictureCallback?)?.let(::replacePicture)
            chain.proceed(args)
        }
    }

    private fun Device.disconnect() {
        route?.release()
        route = null
        appTexture = null
    }

    private fun connect(
        chain: XposedInterface.Chain,
        target: Surface?,
        texture: SurfaceTexture?,
    ): PreviewRoute? {
        val camera = chain.thisObject as Camera
        val device = devices[camera] ?: return null
        device.disconnect()
        if (target == null) return null
        val size = camera.parameters.previewSize
        texture?.setDefaultBufferSize(size.width, size.height)
        val clock = if (texture == null) FrameClock.NONE else FrameClock.CAMERA
        val route =
            PreviewRoute(target, device.facts, size.width, size.height, clock) {
                val display = displayRotation()
                PreviewLayout(
                    device.facts.legacyPreviewOrientation(device.displayOrientation, display),
                    display,
                    Affine.IDENTITY,
                )
            }
        device.route = route
        device.appTexture = texture
        Log.i(TAG, "old camera API: ${size.width}x${size.height}")
        return route
    }

    private fun replacePreview(callback: Camera.PreviewCallback) =
        Camera.PreviewCallback { data, camera ->
            val scene = SceneSource.current()
            val device = devices[camera]
            if (data != null && device != null && scene.enabled) {
                try {
                    drawPreview(scene, device, data, camera)
                } catch (e: Exception) {
                    Log.w(TAG, "cannot draw a preview frame", e)
                    data.fill(0)
                }
            }
            callback.onPreviewFrame(data, camera)
        }

    private fun drawPreview(scene: Scene, device: Device, data: ByteArray, camera: Camera) {
        val parameters = camera.parameters
        val width = parameters.previewSize.width
        val height = parameters.previewSize.height
        val bitmap = device.canvasFor(width, height)
        scene.drawSensorImage(bitmap, device.facts)
        val buffer = ByteBuffer.wrap(data)
        val luma: PlaneTarget
        val chroma: ChromaTarget
        if (parameters.previewFormat == ImageFormat.YV12) {
            val stride = (width + 15) / 16 * 16
            val chromaStride = (stride / 2 + 15) / 16 * 16
            val v = stride * height
            val u = v + chromaStride * (height / 2)
            luma = PlaneTarget(buffer, 0, stride, 1)
            chroma =
                ChromaTarget.Separate(
                    PlaneTarget(buffer, u, chromaStride, 1),
                    PlaneTarget(buffer, v, chromaStride, 1),
                )
        } else {
            luma = PlaneTarget(buffer, 0, width, 1)
            chroma = ChromaTarget.Interleaved(buffer, width * height, width, uFirst = false)
        }
        YuvWriter(width, height).write(luma, chroma) { row, rows, into ->
            bitmap.getPixels(into, 0, width, 0, row, width, rows)
        }
    }

    private fun replacePicture(callback: Camera.PictureCallback) =
        Camera.PictureCallback { data, camera ->
            val scene = SceneSource.current()
            val device = devices[camera]
            val picture =
                if (data != null && device != null && scene.enabled) {
                    val parameters = camera.parameters
                    val size = parameters.pictureSize
                    val rotation = parameters.get("rotation")?.toIntOrNull() ?: 0
                    scene.encodePicture(size.width, size.height, device.facts, rotation)
                } else data
            callback.onPictureTaken(picture, camera)
        }

    private fun hidePicture(callback: Camera.PictureCallback) =
        Camera.PictureCallback { data, camera ->
            callback.onPictureTaken(data.takeUnless { SceneSource.current().enabled }, camera)
        }
}
