package com.stash.app.data

import kotlin.math.ceil
import kotlin.math.floor

/** Selection in the upright image shown to the user, independent of display size. */
data class OcrRegion(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f)
        require(left < right && top < bottom)
    }

    data class Pixels(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /** Undo EXIF orientation before requesting a rectangle from the raw image decoder. */
    fun rawPixels(width: Int, height: Int, orientation: Int): Pixels {
        require(width > 0 && height > 0)
        fun raw(x: Float, y: Float) = when (orientation) {
            2 -> 1f - x to y
            3 -> 1f - x to 1f - y
            4 -> x to 1f - y
            5 -> y to x
            6 -> y to 1f - x
            7 -> 1f - y to 1f - x
            8 -> 1f - y to x
            else -> x to y
        }
        val (x0, y0) = raw(left, top)
        val (x1, y1) = raw(right, bottom)
        fun start(a: Float, b: Float, size: Int) = floor(minOf(a, b) * size).toInt().coerceIn(0, size - 1)
        fun end(a: Float, b: Float, size: Int, start: Int) =
            ceil(maxOf(a, b) * size).toInt().coerceIn(start + 1, size)
        val x = start(x0, x1, width)
        val y = start(y0, y1, height)
        return Pixels(x, y, end(x0, x1, width, x), end(y0, y1, height, y))
    }
}
