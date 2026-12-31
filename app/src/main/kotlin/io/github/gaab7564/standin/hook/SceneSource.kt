package io.github.gaab7564.standin.hook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.util.Log
import io.github.gaab7564.standin.core.SharedState
import io.github.libxposed.api.XposedInterface
import java.io.FileNotFoundException
import java.util.concurrent.Executors

/** What the virtual camera sees at one moment. [photo] is null until it has been decoded. */
class Scene(val state: SharedState, val photo: Bitmap?) {
    val enabled
        get() = state.enabled
}

/** Reads the state and the photo that the app shares through the Xposed framework. */
object SceneSource {
    private const val RETRY_MILLIS = 500L

    private lateinit var framework: XposedInterface
    private val loader = Executors.newSingleThreadExecutor { Thread(it, "StandIn-photo") }

    private val bytes = ByteArray(SharedState.SIZE)
    private var lastBytes = ByteArray(0)
    private var file: ParcelFileDescriptor? = null
    private var nextAttempt = 0L

    private var loadingId = 0L
    private var nextPhotoAttempt = 0L

    @Volatile private var scene = Scene(SharedState(), null)
    private var photoId = 0L

    fun attach(framework: XposedInterface) {
        this.framework = framework
    }

    /** Returns the newest scene. It costs one small read, so it can be called for every frame. */
    @Synchronized
    fun current(): Scene {
        val state = readState() ?: scene.state
        if (state != scene.state) scene = Scene(state, scene.photo)
        if (state.enabled && state.photoId != photoId) requestPhoto(state.photoId)
        return scene
    }

    private fun readState(): SharedState? {
        val source = file ?: open() ?: return null
        try {
            if (Os.pread(source.fileDescriptor, bytes, 0, bytes.size, 0) < bytes.size) return null
        } catch (e: Exception) {
            Log.w(TAG, "cannot read the state", e)
            source.close()
            file = null
            return null
        }
        if (bytes.contentEquals(lastBytes)) return null
        val state = SharedState.decode(bytes) ?: return null
        lastBytes = bytes.copyOf()
        return state
    }

    private fun open(): ParcelFileDescriptor? {
        val now = SystemClock.uptimeMillis()
        if (now < nextAttempt) return null
        nextAttempt = now + RETRY_MILLIS
        try {
            file = framework.openRemoteFile(SharedState.FILE_NAME)
        } catch (_: FileNotFoundException) {
            // The app has never been opened.
        } catch (e: Exception) {
            Log.w(TAG, "cannot open the state", e)
        }
        return file
    }

    private fun requestPhoto(id: Long) {
        if (id == 0L) {
            photoId = 0
            scene = Scene(scene.state, null)
            return
        }
        val now = SystemClock.uptimeMillis()
        if (id == loadingId || now < nextPhotoAttempt) return
        loadingId = id
        loader.execute {
            val bitmap = decode(id)
            synchronized(this) {
                loadingId = 0
                if (bitmap == null) {
                    nextPhotoAttempt = SystemClock.uptimeMillis() + RETRY_MILLIS
                } else {
                    photoId = id
                    scene = Scene(scene.state, bitmap)
                }
            }
        }
    }

    private fun decode(id: Long): Bitmap? =
        try {
            framework.openRemoteFile(SharedState.photoFileName(id)).use { photo ->
                BitmapFactory.decodeFileDescriptor(photo.fileDescriptor)?.apply {
                    // Avoids jagged edges when the photo is drawn much smaller than it is.
                    setHasMipMap(true)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "cannot load photo $id", e)
            null
        }
}
