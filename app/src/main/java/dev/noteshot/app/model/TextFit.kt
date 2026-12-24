package dev.noteshot.app.model

/** Keeps text boxes inside the saved image, so no line is cut when it is saved or exported (pure Kotlin). */
object TextFit {
    /** A text box can always use at least this share of the image width before it breaks lines. */
    private const val MIN_SHARE = 0.6f

    /**
     * Width at which a box starting at [x] breaks lines: up to the right edge of [area], and never
     * narrower than [MIN_SHARE] of it or than the width the box already had ([current]). Whole pixels,
     * so the inline editor and the saved image use the same width.
     */
    fun wrapWidth(x: Float, area: Box, margin: Float, current: Float = 0f): Float {
        val full = (area.width - 2 * margin).coerceAtLeast(1f)
        return maxOf(area.right - margin - x, full * MIN_SHARE, current).coerceAtMost(full).toInt().toFloat()
    }

    /** Top-left corner closest to ([x], [y]) that leaves a [w] x [h] box whole inside [area]. */
    fun place(x: Float, y: Float, w: Float, h: Float, area: Box, margin: Float): Pt =
        Pt(clamp(x, w, area.left, area.right, margin), clamp(y, h, area.top, area.bottom, margin))

    private fun clamp(v: Float, length: Float, start: Float, end: Float, margin: Float): Float {
        val low = start + margin
        val high = end - margin - length
        return if (high <= low) low else v.coerceIn(low, high)
    }
}
