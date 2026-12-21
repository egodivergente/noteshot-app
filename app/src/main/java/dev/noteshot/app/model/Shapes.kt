package dev.noteshot.app.model

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Axis-aligned rectangle in image pixels. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** Geometry shared by the rectangle, blur and crop tools (pure Kotlin). */
object Shapes {

    /** Rectangle spanned by two drag points, clamped to the image; null when a side is under [minSide]. */
    fun box(a: Pt, b: Pt, imageW: Int, imageH: Int, minSide: Float): Box? {
        val left = min(a.x, b.x).coerceIn(0f, imageW.toFloat())
        val right = max(a.x, b.x).coerceIn(0f, imageW.toFloat())
        val top = min(a.y, b.y).coerceIn(0f, imageH.toFloat())
        val bottom = max(a.y, b.y).coerceIn(0f, imageH.toFloat())
        if (right - left < minSide || bottom - top < minSide) return null
        return Box(left, top, right, bottom)
    }

    /**
     * Crop in force as whole pixels `[left, top, right, bottom]`: the last [CropLayer] wins.
     * Null when there is none, it is empty, or it covers the whole image.
     */
    fun crop(layers: List<Layer>, imageW: Int, imageH: Int): IntArray? {
        val c = layers.lastOrNull { it is CropLayer } as? CropLayer ?: return null
        val left = c.left.roundToInt().coerceIn(0, imageW)
        val top = c.top.roundToInt().coerceIn(0, imageH)
        val right = c.right.roundToInt().coerceIn(0, imageW)
        val bottom = c.bottom.roundToInt().coerceIn(0, imageH)
        if (right - left < 1 || bottom - top < 1) return null
        if (left == 0 && top == 0 && right == imageW && bottom == imageH) return null
        return intArrayOf(left, top, right, bottom)
    }
}
