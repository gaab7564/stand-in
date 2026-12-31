package io.github.gaab7564.standin.hook

import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLUtils
import io.github.gaab7564.standin.core.Affine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Draws either the photo or the real camera image. Belongs to the thread of one OpenGL context. */
internal class PreviewRenderer {
    val cameraTexture: Int = newTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)

    private val photoTexture = newTexture(GLES30.GL_TEXTURE_2D)
    private val photoProgram = newProgram(PHOTO_FRAGMENT_SHADER)
    private val cameraProgram = newProgram(CAMERA_FRAGMENT_SHADER)
    private val corners = floatBuffer(8)
    private val cameraMatrix = FloatArray(16)
    private var uploaded: Bitmap? = null

    init {
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_MIN_FILTER,
            GLES30.GL_LINEAR_MIPMAP_LINEAR,
        )
    }

    /** [placement] maps the unit square of the photo to the unit square of the stream. */
    fun drawPhoto(photo: Bitmap?, placement: Affine?, background: Int) {
        GLES30.glClearColor(
            Color.red(background) / 255f,
            Color.green(background) / 255f,
            Color.blue(background) / 255f,
            1f,
        )
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (photo == null || placement == null) return
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, photoTexture)
        if (uploaded !== photo) {
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, photo, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            uploaded = photo
        }
        // Android bitmaps have premultiplied alpha.
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        drawQuad(photoProgram, placement, IDENTITY_MATRIX)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    /**
     * Copies the camera image. [turn] maps the unit square of the stream to that of the image after
     * [textureMatrix] has been applied to it.
     */
    fun drawCamera(textureMatrix: FloatArray, turn: Affine) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture)
        // Texture matrices expect the origin in the bottom left corner.
        val lookup = turn.then(UPSIDE_DOWN)
        val m = textureMatrix
        cameraMatrix.fill(0f)
        cameraMatrix[0] = m[0] * lookup.a + m[4] * lookup.d
        cameraMatrix[1] = m[1] * lookup.a + m[5] * lookup.d
        cameraMatrix[4] = m[0] * lookup.b + m[4] * lookup.e
        cameraMatrix[5] = m[1] * lookup.b + m[5] * lookup.e
        cameraMatrix[12] = m[0] * lookup.c + m[4] * lookup.f + m[12]
        cameraMatrix[13] = m[1] * lookup.c + m[5] * lookup.f + m[13]
        cameraMatrix[15] = 1f
        drawQuad(cameraProgram, Affine.IDENTITY, cameraMatrix)
    }

    private fun drawQuad(program: Int, placement: Affine, textureMatrix: FloatArray) {
        corners.clear()
        for ((x, y) in CORNERS) {
            corners.put(placement.mapX(x, y) * 2f - 1f)
            corners.put(1f - placement.mapY(x, y) * 2f)
        }
        corners.flip()
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(
            GLES30.glGetUniformLocation(program, "lookup"),
            1,
            false,
            textureMatrix,
            0,
        )
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, corners)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 0, UNIT_CORNERS)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, CORNERS.size)
    }

    private companion object {
        val CORNERS = listOf(0f to 0f, 0f to 1f, 1f to 0f, 1f to 1f)
        val UNIT_CORNERS: FloatBuffer =
            floatBuffer(8).apply {
                CORNERS.forEach { (x, y) -> put(x).put(y) }
                flip()
            }
        val UPSIDE_DOWN = Affine(1f, 0f, 0f, 0f, -1f, 1f)
        val IDENTITY_MATRIX = FloatArray(16) { if (it % 5 == 0) 1f else 0f }

        const val VERTEX_SHADER =
            """#version 300 es
            layout(location = 0) in vec2 position;
            layout(location = 1) in vec2 corner;
            uniform mat4 lookup;
            out vec2 coordinate;
            void main() {
                gl_Position = vec4(position, 0.0, 1.0);
                coordinate = (lookup * vec4(corner, 0.0, 1.0)).xy;
            }"""

        const val PHOTO_FRAGMENT_SHADER =
            """#version 300 es
            precision mediump float;
            uniform sampler2D image;
            in highp vec2 coordinate;
            out vec4 color;
            void main() { color = texture(image, coordinate); }"""

        const val CAMERA_FRAGMENT_SHADER =
            """#version 300 es
            #extension GL_OES_EGL_image_external_essl3 : require
            precision mediump float;
            uniform samplerExternalOES image;
            in highp vec2 coordinate;
            out vec4 color;
            void main() { color = vec4(texture(image, coordinate).rgb, 1.0); }"""

        fun floatBuffer(size: Int): FloatBuffer =
            ByteBuffer.allocateDirect(size * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()

        fun newTexture(target: Int): Int {
            val id = IntArray(1)
            GLES30.glGenTextures(1, id, 0)
            GLES30.glBindTexture(target, id[0])
            GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            return id[0]
        }

        fun newProgram(fragmentShader: String): Int {
            val program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, compile(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER))
            GLES30.glAttachShader(program, compile(GLES30.GL_FRAGMENT_SHADER, fragmentShader))
            GLES30.glLinkProgram(program)
            val status = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
            check(status[0] != 0) { "link: ${GLES30.glGetProgramInfoLog(program)}" }
            return program
        }

        fun compile(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val status = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
            check(status[0] != 0) { "shader: ${GLES30.glGetShaderInfoLog(shader)}" }
            return shader
        }
    }
}
