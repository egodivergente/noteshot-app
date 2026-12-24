package dev.noteshot.app.model

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Finds the annotation under a finger, topmost first (pure Kotlin). */
object HitTest {

    /** Text, strokes, arrows, frames and numbers. They answer to a tap and to a finger passing over them. */
    fun mark(layers: List<Layer>, p: Pt, slop: Float, textBounds: (TextLayer) -> Box): Layer? =
        layers.lastOrNull { layer ->
            when (layer) {
                is StrokeLayer -> onStroke(layer, p, slop)
                is TextLayer -> inside(textBounds(layer), p, slop)
                is MarkerLayer -> hypot(p.x - layer.x, p.y - layer.y) <= layer.radius + slop
                is ArrowLayer ->
                    segmentDistance(p, Pt(layer.x1, layer.y1), Pt(layer.x2, layer.y2)) <= layer.width / 2f + slop
                is RectLayer -> onFrame(layer, p, layer.width / 2f + slop)
                is BlurLayer, is PieceLayer, is HoleLayer, is CropLayer -> false
            }
        }

    /** Hidden areas and moved pieces. They fill a region, so only a tap inside picks them. */
    fun region(layers: List<Layer>, p: Pt): Layer? =
        layers.lastOrNull { layer ->
            when (layer) {
                is BlurLayer -> inside(Box(layer.left, layer.top, layer.right, layer.bottom), p, 0f)
                is PieceLayer ->
                    inside(Box(layer.x, layer.y, layer.x + layer.w * layer.scale, layer.y + layer.h * layer.scale), p, 0f)
                is HoleLayer -> insidePolygon(layer.polygon, p)
                else -> false
            }
        }

    fun segmentDistance(p: Pt, a: Pt, b: Pt): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val length2 = dx * dx + dy * dy
        val t = if (length2 == 0f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / length2).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    private fun onStroke(stroke: StrokeLayer, p: Pt, slop: Float): Boolean {
        val reach = stroke.width / 2f + slop
        val points = stroke.points
        if (points.size == 1) return hypot(p.x - points[0].x, p.y - points[0].y) <= reach
        for (i in 1 until points.size) if (segmentDistance(p, points[i - 1], points[i]) <= reach) return true
        return false
    }

    private fun onFrame(rect: RectLayer, p: Pt, reach: Float): Boolean {
        if (!inside(Box(rect.left, rect.top, rect.right, rect.bottom), p, reach)) return false
        val toSide = min(p.x - rect.left, rect.right - p.x)
        val toEdge = min(p.y - rect.top, rect.bottom - p.y)
        return min(toSide, toEdge) <= reach
    }

    private fun inside(box: Box, p: Pt, slop: Float): Boolean =
        p.x >= box.left - slop && p.x <= box.right + slop && p.y >= box.top - slop && p.y <= box.bottom + slop

    private fun insidePolygon(polygon: List<Pt>, p: Pt): Boolean {
        var inside = false
        var j = polygon.size - 1
        for (i in polygon.indices) {
            val a = polygon[i]
            val b = polygon[j]
            if (p.y >= min(a.y, b.y) && p.y < max(a.y, b.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) {
                inside = !inside
            }
            j = i
        }
        return inside
    }
}
