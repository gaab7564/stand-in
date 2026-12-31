package io.github.gaab7564.standin.hook

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.view.Surface

/** One OpenGL context that draws into the surface of an app. Belongs to one thread. */
internal class EglOutput(private val target: Surface) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: android.opengl.EGLContext
    private val placeholder: EGLSurface
    private var window: EGLSurface? = null

    init {
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { failure("initialize") }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val wanted =
            intArrayOf(
                EGL14.EGL_RED_SIZE,
                8,
                EGL14.EGL_GREEN_SIZE,
                8,
                EGL14.EGL_BLUE_SIZE,
                8,
                EGL14.EGL_ALPHA_SIZE,
                8,
                EGL14.EGL_RENDERABLE_TYPE,
                EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_SURFACE_TYPE,
                EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGLExt.EGL_RECORDABLE_ANDROID,
                1,
                EGL14.EGL_NONE,
            )
        EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0)
        config = checkNotNull(configs[0]) { failure("choose config") }
        val attributes = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, attributes, 0)
        check(context != EGL14.EGL_NO_CONTEXT) { failure("create context") }
        val size = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
        placeholder = EGL14.eglCreatePbufferSurface(display, config, size, 0)
        activate(placeholder)
    }

    /**
     * Connects to the surface of the app, if that has not happened yet, and prepares it for
     * drawing. It fails while something else is still drawing there.
     */
    fun begin(waitForReceiver: Boolean): Boolean {
        val current =
            window
                ?: EGL14.eglCreateWindowSurface(
                        display,
                        config,
                        target,
                        intArrayOf(EGL14.EGL_NONE),
                        0,
                    )
                    ?.takeIf { it != EGL14.EGL_NO_SURFACE }
                    ?.also {
                        window = it
                        activate(it)
                        EGL14.eglSwapInterval(display, if (waitForReceiver) 1 else 0)
                    }
                ?: return false
        val width = IntArray(1)
        val height = IntArray(1)
        EGL14.eglQuerySurface(display, current, EGL14.EGL_WIDTH, width, 0)
        EGL14.eglQuerySurface(display, current, EGL14.EGL_HEIGHT, height, 0)
        GLES30.glViewport(0, 0, width[0], height[0])
        return true
    }

    /** Shows the frame. A [timestamp] of null lets the system choose the present time. */
    fun end(timestamp: Long?): Boolean {
        val current = window ?: return false
        if (timestamp != null) {
            EGLExt.eglPresentationTimeANDROID(display, current, timestamp)
        }
        if (EGL14.eglSwapBuffers(display, current)) return true
        disconnect()
        return false
    }

    /** Lets other producers use the surface again. */
    fun disconnect() {
        val current = window ?: return
        window = null
        activate(placeholder)
        EGL14.eglDestroySurface(display, current)
    }

    fun release() {
        disconnect()
        EGL14.eglMakeCurrent(
            display,
            EGL14.EGL_NO_SURFACE,
            EGL14.EGL_NO_SURFACE,
            EGL14.EGL_NO_CONTEXT,
        )
        EGL14.eglDestroySurface(display, placeholder)
        // The display is shared with the rest of the app and must not be terminated.
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
    }

    private fun activate(surface: EGLSurface) {
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { failure("make current") }
    }

    private fun failure(action: String) =
        "cannot $action: 0x${Integer.toHexString(EGL14.eglGetError())}"
}
