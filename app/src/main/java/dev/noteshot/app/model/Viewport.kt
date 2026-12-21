package dev.noteshot.app.model

/** Zoom and pan arithmetic for the editor canvas, one axis at a time. */
object Viewport {
    const val MAX_ZOOM = 8f

    /** Content smaller than the view is centered; larger content may not leave a gap at either edge. */
    fun clampOffset(offset: Float, view: Float, content: Float): Float =
        if (content <= view) (view - content) / 2f else offset.coerceIn(view - content, 0f)

    /** Offset that keeps the content point under [focus] in place when the scale is multiplied by [k]. */
    fun zoomAbout(offset: Float, focus: Float, k: Float): Float = focus - (focus - offset) * k
}
