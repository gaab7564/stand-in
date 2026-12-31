package io.github.gaab7564.standin.hook

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.ImageReader
import android.view.Surface
import androidx.core.graphics.createBitmap
import io.github.gaab7564.standin.core.CameraFacts
import io.github.gaab7564.standin.core.ChromaTarget
import io.github.gaab7564.standin.core.PlaneTarget
import io.github.gaab7564.standin.core.YuvWriter
import io.github.libxposed.api.XposedInterface
import java.nio.ByteBuffer
import java.util.Collections
import java.util.WeakHashMap

/**
 * Replaces the pixels of images that an app reads directly: pictures and frames for analysis.
 *
 * The camera keeps writing them, so number, time and metadata of the images stay right. Only the
 * memory returned by [Image.getPlanes] is another one.
 */
@SuppressLint("PrivateApi", "SoonBlockedPrivateApi")
internal object ImageHooks {
    private val streams = Collections.synchronizedMap(WeakHashMap<Surface, ImageStream>())
    private val replacements = Collections.synchronizedMap(WeakHashMap<Image, Array<Image.Plane>>())

    fun install(framework: XposedInterface) {
        val type = Class.forName("android.media.ImageReader\$SurfaceImage")
        val getReader = type.getDeclaredMethod("getReader").apply { isAccessible = true }

        fun streamOf(image: Any?) = streams[(getReader.invoke(image) as ImageReader).surface]

        framework.hookMethods(type, "getPlanes") { chain ->
            val original = chain.proceed()
            val image = chain.thisObject as Image
            val stream = streamOf(image)
            if (stream == null) original
            else {
                val known = replacements[image]
                val scene = if (known == null) SceneSource.current() else null
                when {
                    known != null -> known.clone()
                    scene == null || !scene.enabled -> original
                    else -> {
                        val reader = getReader.invoke(image) as ImageReader
                        @Suppress("UNCHECKED_CAST")
                        val planes =
                            stream.replace(scene, reader, image, original as Array<out Image.Plane>)
                        replacements[image] = planes
                        planes.clone()
                    }
                }
            }
        }
        // The buffer itself still holds what the real camera saw.
        framework.hookMethods(type, "getHardwareBuffer") { chain ->
            if (streamOf(chain.thisObject) != null && SceneSource.current().enabled) null
            else chain.proceed()
        }
    }

    /** Remembers that the camera writes to [surface], which belongs to an image reader. */
    fun register(surface: Surface, camera: CameraFacts) {
        val known = streams[surface]
        if (known == null || known.camera != camera) streams[surface] = ImageStream(camera)
    }

    fun setPictureRotation(surface: Surface, rotation: Int) {
        streams[surface]?.pictureRotation = rotation
    }
}

/** Everything that decides how a frame looks, to avoid drawing the same frame twice. */
private data class FrameKey(
    val scene: Any,
    val displayRotation: Int,
    val width: Int,
    val height: Int,
)

/** The images of one image reader. */
internal class ImageStream(val camera: CameraFacts) {
    @Volatile var pictureRotation = 0

    private var lastKey: FrameKey? = null
    private var lastPlanes: List<ByteBuffer> = emptyList()
    private val ring = ArrayDeque<YuvMemory>()
    private var bitmap: Bitmap? = null

    @Synchronized
    fun replace(
        scene: Scene,
        reader: ImageReader,
        image: Image,
        original: Array<out Image.Plane>,
    ): Array<Image.Plane> =
        when (image.format) {
            ImageFormat.YUV_420_888 -> yuv(scene, reader.maxImages, image, original)
            ImageFormat.JPEG,
            ImageFormat.JPEG_R,
            ImageFormat.HEIC -> {
                val file = scene.encodePicture(image.width, image.height, camera, pictureRotation)
                val buffer = ByteBuffer.allocateDirect(file.size).put(file)
                buffer.rewind()
                arrayOf(FrameworkAccess.newPlane(0, 0, buffer))
            }
            // Raw data and the like cannot be made from a photo: the app gets an empty image.
            else ->
                Array(original.size) {
                    val plane = original[it]
                    val empty = ByteBuffer.allocateDirect(plane.buffer.capacity())
                    FrameworkAccess.newPlane(plane.rowStride, plane.pixelStride, empty)
                }
        }

    private fun yuv(
        scene: Scene,
        maxImages: Int,
        image: Image,
        original: Array<out Image.Plane>,
    ): Array<Image.Plane> {
        val key = FrameKey(scene, displayRotation(), image.width, image.height)
        if (key != lastKey) {
            // The app may still be reading the frames it has not closed yet.
            while (ring.size > maxImages) ring.removeFirst()
            val memory =
                ring.firstOrNull()?.takeIf { ring.size == maxImages && it.fits(original) }
                    ?: YuvMemory(original)
            ring.remove(memory)
            ring.addLast(memory)

            val target = canvasFor(image.width, image.height)
            scene.drawSensorImage(target, camera)
            YuvWriter(image.width, image.height).write(memory.luma, memory.chroma) { row, rows, into
                ->
                target.getPixels(into, 0, image.width, 0, row, image.width, rows)
            }
            lastPlanes = memory.planes
            lastKey = key
        }
        return Array(original.size) {
            FrameworkAccess.newPlane(
                original[it].rowStride,
                original[it].pixelStride,
                lastPlanes[it].duplicate(),
            )
        }
    }

    private fun canvasFor(width: Int, height: Int): Bitmap =
        bitmap?.takeIf { it.width == width && it.height == height }
            ?: createBitmap(width, height).also { bitmap = it }
}

/** Memory with the same layout as the planes of a camera image. */
private class YuvMemory(original: Array<out Image.Plane>) {
    private val layout = layoutOf(original)
    val planes: List<ByteBuffer>
    val luma: PlaneTarget
    val chroma: ChromaTarget

    init {
        val (y, u, v) = original.map { it.buffer.capacity() }
        val lumaBuffer = ByteBuffer.allocateDirect(y)
        luma = PlaneTarget(lumaBuffer, 0, original[0].rowStride, original[0].pixelStride)
        val distance =
            FrameworkAccess.address(original[2].buffer) -
                FrameworkAccess.address(original[1].buffer)
        if (original[1].pixelStride == 2 && (distance == 1L || distance == -1L)) {
            // Many apps rely on the two planes being views of the same NV12 or NV21 data.
            val shared = ByteBuffer.allocateDirect(maxOf(u, v) + 1)
            val uStart = if (distance == 1L) 0 else 1
            chroma = ChromaTarget.Interleaved(shared, 0, original[1].rowStride, uStart == 0)
            planes = listOf(lumaBuffer, shared.view(uStart, u), shared.view(1 - uStart, v))
        } else {
            val uBuffer = ByteBuffer.allocateDirect(u)
            val vBuffer = ByteBuffer.allocateDirect(v)
            chroma =
                ChromaTarget.Separate(
                    PlaneTarget(uBuffer, 0, original[1].rowStride, original[1].pixelStride),
                    PlaneTarget(vBuffer, 0, original[2].rowStride, original[2].pixelStride),
                )
            planes = listOf(lumaBuffer, uBuffer, vBuffer)
        }
    }

    fun fits(original: Array<out Image.Plane>) = layoutOf(original) == layout

    private fun layoutOf(planes: Array<out Image.Plane>) = planes.map {
        Triple(it.rowStride, it.pixelStride, it.buffer.capacity())
    }

    private fun ByteBuffer.view(start: Int, length: Int): ByteBuffer {
        val copy = duplicate()
        copy.position(start)
        copy.limit(start + length)
        return copy.slice()
    }
}
