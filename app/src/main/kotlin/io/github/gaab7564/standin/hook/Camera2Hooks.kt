package io.github.gaab7564.standin.hook

import android.annotation.SuppressLint
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.util.ArraySet
import android.util.Log
import android.view.Surface
import io.github.gaab7564.standin.core.Affine
import io.github.gaab7564.standin.core.CameraFacts
import io.github.gaab7564.standin.core.StreamKind
import io.github.gaab7564.standin.core.orientation
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference

/**
 * Gives the camera other surfaces than those of the app, for everything that is not read as an
 * image. Session, requests and results stay those of the real camera.
 */
@SuppressLint("PrivateApi")
internal object Camera2Hooks {
    private class Entry(val owner: WeakReference<Any>, val route: PreviewRoute)

    /** Routes by the id of the surface of the app. */
    private val routes = HashMap<Long, Entry>()

    private val deviceType = Class.forName("android.hardware.camera2.impl.CameraDeviceImpl")
    private val surfacesOfConfiguration =
        FrameworkAccess.field(OutputConfiguration::class.java, "mSurfaces")
    private val copyConfiguration =
        OutputConfiguration::class.java.getConstructor(OutputConfiguration::class.java)
    private val surfacesOfRequest = FrameworkAccess.field(CaptureRequest::class.java, "mSurfaceSet")

    fun install(framework: XposedInterface) {
        framework.hookMethods(deviceType, "configureStreamsChecked") { chain ->
            val device = chain.thisObject as CameraDevice
            val args = chain.args.toTypedArray()
            val index = args.indexOfFirst { it is List<*> }
            val used = HashSet<Long>()
            if (index >= 0) args[index] = replaceAll(device, args[index] as List<*>, used)
            try {
                chain.proceed(args)
            } finally {
                release { id, owner -> owner === device && id !in used }
            }
        }
        // Surfaces that are added to a running session.
        framework.hookMethods(deviceType, "finalizeOutputConfigs") { chain ->
            val device = chain.thisObject as CameraDevice
            chain.proceed(arrayOf<Any?>(replaceAll(device, chain.getArg(0) as List<*>, HashSet())))
        }
        framework.hookMethods(deviceType, "updateOutputConfiguration") { chain ->
            val device = chain.thisObject as CameraDevice
            val configuration = chain.getArg(0) as OutputConfiguration
            chain.proceed(arrayOf<Any?>(replace(device, configuration, HashSet())))
        }
        for (name in listOf("prepare", "tearDown")) {
            framework.hookMethods(deviceType, name) { chain ->
                val args = chain.args.map { if (it is Surface) inputFor(it) else it }
                chain.proceed(args.toTypedArray())
            }
        }
        framework.hookMethods(deviceType, "close") { chain ->
            try {
                chain.proceed()
            } finally {
                release { _, owner -> owner == null || owner === chain.thisObject }
            }
        }
        // Here a request turns its surfaces into numbers of configured streams.
        framework.hookMethods(CaptureRequest::class.java, "convertSurfaceToStreamId") { chain ->
            convertRequest(chain)
        }
    }

    private fun convertRequest(chain: XposedInterface.Chain): Any? {
        val request = chain.thisObject as CaptureRequest
        @Suppress("UNCHECKED_CAST")
        val surfaces = surfacesOfRequest.get(request) as ArraySet<Surface>
        val original = surfaces.toList()
        val rotation = request.get(CaptureRequest.JPEG_ORIENTATION) ?: 0
        original.forEach { ImageHooks.setPictureRotation(it, rotation) }
        val replaced = original.map(::inputFor)
        if (replaced == original) return chain.proceed()
        surfaces.clear()
        surfaces.addAll(replaced)
        try {
            return chain.proceed()
        } finally {
            surfaces.clear()
            surfaces.addAll(original)
        }
    }

    private fun replaceAll(
        device: CameraDevice,
        configurations: List<*>,
        used: MutableSet<Long>,
    ): List<OutputConfiguration> = configurations.map {
        replace(device, it as OutputConfiguration, used)
    }

    /** Returns [original] itself when the camera can use its surfaces directly. */
    private fun replace(
        device: CameraDevice,
        original: OutputConfiguration,
        used: MutableSet<Long>,
    ): OutputConfiguration {
        val camera = FrameworkAccess.facts(device)
        val replaced =
            original.surfaces.map { surface ->
                if (isPreview(surface)) route(device, camera, original, surface, used).input
                else surface.also { ImageHooks.register(it, camera) }
            }
        if (replaced == original.surfaces) return original
        return copyConfiguration.newInstance(original).also {
            surfacesOfConfiguration.set(it, ArrayList(replaced))
        }
    }

    /** Everything else is delivered as an image, and [ImageHooks] takes care of it. */
    private fun isPreview(surface: Surface) =
        when (FrameworkAccess.surfaceFormat(surface)) {
            ImageFormat.PRIVATE,
            PixelFormat.RGBA_8888,
            PixelFormat.RGBX_8888,
            PixelFormat.RGB_888,
            PixelFormat.RGB_565,
            BGRA_8888,
            PixelFormat.RGBA_1010102 -> true
            else -> false
        }

    private fun route(
        device: CameraDevice,
        camera: CameraFacts,
        configuration: OutputConfiguration,
        surface: Surface,
        used: MutableSet<Long>,
    ): PreviewRoute {
        val id = FrameworkAccess.surfaceId(surface)
        used += id
        synchronized(routes) {
            routes[id]?.let { known ->
                if (known.owner.get() === device) return known.route
                // Another camera used this surface before, usually the one on the other side.
                routes.remove(id)
                known.route.release()
            }
            val size = FrameworkAccess.surfaceSize(surface)
            val usage = FrameworkAccess.surfaceUsage(surface)
            val encoder = usage and HardwareBuffer.USAGE_VIDEO_ENCODE != 0L
            val kind =
                when {
                    encoder -> StreamKind.SENSOR
                    usage and HardwareBuffer.USAGE_COMPOSER_OVERLAY != 0L -> StreamKind.VIEW
                    FrameworkAccess.isTexture(surface) -> StreamKind.TEXTURE
                    else -> StreamKind.SENSOR
                }
            val mirrored =
                when (configuration.mirrorMode) {
                    OutputConfiguration.MIRROR_MODE_AUTO -> camera.front
                    OutputConfiguration.MIRROR_MODE_H -> true
                    else -> false
                }
            val clock =
                when {
                    encoder -> FrameClock.MONOTONIC
                    kind == StreamKind.VIEW -> FrameClock.NONE
                    else -> FrameClock.CAMERA
                }
            val route =
                PreviewRoute(surface, camera, size.width, size.height, clock) {
                    layoutOf(camera, kind, mirrored)
                }
            routes[id] = Entry(WeakReference(device), route)
            Log.i(TAG, "camera ${device.id}: $size as $kind")
            return route
        }
    }

    private fun layoutOf(camera: CameraFacts, kind: StreamKind, mirrored: Boolean): PreviewLayout {
        val display = displayRotation()
        val turn =
            when (kind) {
                StreamKind.SENSOR -> null
                StreamKind.TEXTURE -> Affine.IDENTITY
                // The camera image arrives upright for the normal orientation of the phone only.
                StreamKind.VIEW ->
                    Affine.quarterTurns(
                        camera.orientation(StreamKind.TEXTURE, display, mirrored).rotation
                    )
            }
        return PreviewLayout(camera.orientation(kind, display, mirrored), display, turn)
    }

    private fun inputFor(surface: Surface): Surface {
        if (!surface.isValid) return surface
        val id = FrameworkAccess.surfaceId(surface)
        return synchronized(routes) { routes[id]?.route?.input } ?: surface
    }

    private fun release(condition: (id: Long, owner: Any?) -> Boolean) {
        val ended =
            synchronized(routes) {
                val matching = routes.filter { (id, entry) -> condition(id, entry.owner.get()) }
                routes.keys.removeAll(matching.keys)
                matching.values.toList()
            }
        ended.forEach { it.route.release() }
    }

    private const val BGRA_8888 = 5
}
