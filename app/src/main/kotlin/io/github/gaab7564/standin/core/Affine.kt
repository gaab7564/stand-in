package io.github.gaab7564.standin.core

import kotlin.math.cos
import kotlin.math.sin

/**
 * A 2D affine map: `x' = a*x + b*y + c`, `y' = d*x + e*y + f`.
 *
 * All images use a unit square with the origin in the top left corner and y pointing down.
 */
data class Affine(
    val a: Float,
    val b: Float,
    val c: Float,
    val d: Float,
    val e: Float,
    val f: Float,
) {
    fun mapX(x: Float, y: Float) = a * x + b * y + c

    fun mapY(x: Float, y: Float) = d * x + e * y + f

    /** Returns the map that applies this one first and [next] afterwards. */
    fun then(next: Affine) =
        Affine(
            next.a * a + next.b * d,
            next.a * b + next.b * e,
            next.a * c + next.b * f + next.c,
            next.d * a + next.e * d,
            next.d * b + next.e * e,
            next.d * c + next.e * f + next.f,
        )

    companion object {
        val IDENTITY = Affine(1f, 0f, 0f, 0f, 1f, 0f)

        /** Flips the unit square horizontally. */
        val FLIP = Affine(-1f, 0f, 1f, 0f, 1f, 0f)

        fun translate(x: Float, y: Float) = Affine(1f, 0f, x, 0f, 1f, y)

        fun scale(x: Float, y: Float) = Affine(x, 0f, 0f, 0f, y, 0f)

        /** Rotates clockwise around the origin. */
        fun rotate(degrees: Float): Affine {
            val radians = Math.toRadians(degrees.toDouble())
            val cos = cos(radians).toFloat()
            val sin = sin(radians).toFloat()
            return Affine(cos, -sin, 0f, sin, cos, 0f)
        }

        /** Rotates the unit square clockwise onto itself, by a multiple of 90 degrees. */
        fun quarterTurns(degrees: Int): Affine =
            when (Math.floorMod(degrees, 360)) {
                90 -> Affine(0f, -1f, 1f, 1f, 0f, 0f)
                180 -> Affine(-1f, 0f, 1f, 0f, -1f, 1f)
                270 -> Affine(0f, 1f, 0f, -1f, 0f, 1f)
                else -> IDENTITY
            }
    }
}
