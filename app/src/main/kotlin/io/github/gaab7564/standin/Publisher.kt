package io.github.gaab7564.standin

import android.os.ParcelFileDescriptor
import android.system.Os
import io.github.gaab7564.standin.core.SharedState
import io.github.libxposed.service.XposedService
import java.io.FileOutputStream

/** Hands the state and the selected photo to the framework, where the hooked apps read them. */
class Publisher(val service: XposedService, private val library: PhotoLibrary) {
    private val stateFile: ParcelFileDescriptor = service.openRemoteFile(SharedState.FILE_NAME)
    private var publishedPhoto = -1L

    fun publish(state: SharedState) {
        if (state.photoId != publishedPhoto && state.photoId != 0L) copyPhoto(state.photoId)
        val bytes = state.encode()
        Os.pwrite(stateFile.fileDescriptor, bytes, 0, bytes.size, 0)
        if (state.photoId != publishedPhoto) {
            // Only now nobody looks for the photo used before.
            val current = SharedState.photoFileName(state.photoId)
            service
                .listRemoteFiles()
                .filter { it != current && it != SharedState.FILE_NAME }
                .forEach(service::deleteRemoteFile)
            publishedPhoto = state.photoId
        }
    }

    private fun copyPhoto(id: Long) {
        service.openRemoteFile(SharedState.photoFileName(id)).use { target ->
            Os.ftruncate(target.fileDescriptor, 0)
            FileOutputStream(target.fileDescriptor).use { output ->
                library.file(id).inputStream().use { it.copyTo(output) }
            }
        }
    }
}
