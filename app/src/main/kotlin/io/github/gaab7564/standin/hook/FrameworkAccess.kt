package io.github.gaab7564.standin.hook

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.util.Size
import android.view.Display
import android.view.Surface
import io.github.gaab7564.standin.core.CameraFacts
import java.lang.reflect.Field
import java.nio.Buffer
import java.nio.ByteBuffer
import java.util.Collections
import java.util.WeakHashMap

/** Parts of the framework that are not in the public SDK. */
@SuppressLint("PrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi")
internal object FrameworkAccess {
    private val currentApplication =
        Class.forName("android.app.ActivityThread").getMethod("currentApplication")

    private val surfaceUtils = Class.forName("android.hardware.camera2.utils.SurfaceUtils")
    private val getSurfaceId = surfaceUtils.getMethod("getSurfaceId", Surface::class.java)
    private val getSurfaceUsage = surfaceUtils.getMethod("getSurfaceUsage", Surface::class.java)
    private val getSurfaceFormat = surfaceUtils.getMethod("getSurfaceFormat", Surface::class.java)
    private val getSurfaceSize = surfaceUtils.getMethod("getSurfaceSize", Surface::class.java)
    private val surfaceName = field(Surface::class.java, "mName")

    private val bufferAddress = field(Buffer::class.java, "address")

    private val newPlane =
        Class.forName("android.media.ImageReader\$ImagePlane")
            .getDeclaredConstructor(
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                ByteBuffer::class.java,
            )
            .apply { isAccessible = true }

    val application: Application?
        get() = currentApplication.invoke(null) as Application?

    /** Identifies the queue behind a surface, whatever Java object is used for it. */
    fun surfaceId(surface: Surface) = getSurfaceId.invoke(null, surface) as Long

    fun surfaceUsage(surface: Surface) = getSurfaceUsage.invoke(null, surface) as Long

    fun surfaceFormat(surface: Surface) = getSurfaceFormat.invoke(null, surface) as Int

    fun surfaceSize(surface: Surface) = getSurfaceSize.invoke(null, surface) as Size

    /** Only surfaces made from a SurfaceTexture have a name. */
    fun isTexture(surface: Surface) = surfaceName.get(surface) != null

    fun address(buffer: ByteBuffer) = bufferAddress.getLong(buffer)

    fun newPlane(rowStride: Int, pixelStride: Int, buffer: ByteBuffer) =
        newPlane.newInstance(rowStride, pixelStride, buffer) as Image.Plane

    fun field(type: Class<*>, name: String): Field =
        type.getDeclaredField(name).apply { isAccessible = true }

    private val facts = Collections.synchronizedMap(WeakHashMap<CameraDevice, CameraFacts>())

    fun facts(device: CameraDevice): CameraFacts =
        facts.getOrPut(device) {
            val manager =
                checkNotNull(application) { "no application yet" }
                    .getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val values = manager.getCameraCharacteristics(device.id)
            val array = values.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            val front =
                values.get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_FRONT
            val orientation = values.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            if (array == null || array.isEmpty) CameraFacts(front, orientation)
            else {
                val long = maxOf(array.width(), array.height()).toFloat()
                val short = minOf(array.width(), array.height()).toFloat()
                CameraFacts(front, orientation, long / short)
            }
        }

    /** The surface an image reader fills. It is the same object at every call. */
    fun surfaceOf(reader: ImageReader): Surface? = reader.surface
}

/** Rotation of the main screen in degrees. */
internal fun displayRotation(): Int {
    val manager =
        FrameworkAccess.application?.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager?
    return when (manager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }
}
