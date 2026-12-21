package dev.noteshot.app.capture

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class StrokePoint(val x: Float, val y: Float)

enum class RecognizedGesture { Circle, Cross, Unknown }

/** Pure-Kotlin recognizer for single-stroke circles (○) and two-stroke crosses (✕). */
object GestureRecognizer {

    fun recognizeSingleStroke(points: List<StrokePoint>, minSizePx: Float): RecognizedGesture {
        if (points.size < 8) return RecognizedGesture.Unknown
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (p in points) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val w = maxX - minX
        val h = maxY - minY
        val maxDim = max(w, h)
        if (w < minSizePx || h < minSizePx) return RecognizedGesture.Unknown
        if (min(w, h) / maxDim < 0.42f) return RecognizedGesture.Unknown

        val len = pathLength(points)
        if (len < 2.2f * maxDim) return RecognizedGesture.Unknown

        val endGap = hypot(points.last().x - points.first().x, points.last().y - points.first().y)
        if (endGap > 0.55f * maxDim) return RecognizedGesture.Unknown

        val cx = (minX + maxX) / 2f
        val cy = (minY + maxY) / 2f

        var totalAngle = 0f
        var sumAbsAngle = 0f
        for (i in 0 until points.size - 1) {
            val ax = points[i].x - cx
            val ay = points[i].y - cy
            val bx = points[i + 1].x - cx
            val by = points[i + 1].y - cy
            if ((ax == 0f && ay == 0f) || (bx == 0f && by == 0f)) continue
            val dot = ax * bx + ay * by
            val cross = ax * by - ay * bx
            val step = atan2(cross.toDouble(), dot.toDouble()).toFloat()
            totalAngle += step
            sumAbsAngle += abs(step)
        }
        if (sumAbsAngle <= 0f || abs(totalAngle) / sumAbsAngle < 0.72f) return RecognizedGesture.Unknown
        if (abs(totalAngle) !in 4.2f..9.8f) return RecognizedGesture.Unknown

        val radii = FloatArray(points.size) { i -> hypot(points[i].x - cx, points[i].y - cy) }
        val meanR = radii.average().toFloat()
        if (meanR <= 0f) return RecognizedGesture.Unknown
        var variance = 0.0
        for (r in radii) {
            val d = r - meanR
            variance += d * d
        }
        val stdR = sqrt(variance / radii.size).toFloat()
        if (stdR / meanR > 0.45f) return RecognizedGesture.Unknown

        return RecognizedGesture.Circle
    }

    fun isPotentialCrossFirstStroke(points: List<StrokePoint>, minSizePx: Float): Boolean {
        if (points.size < 2) return false
        val first = points.first()
        val last = points.last()
        val dx = last.x - first.x
        val dy = last.y - first.y
        val span = hypot(dx, dy)
        if (span < minSizePx * 0.7f) return false

        val len = pathLength(points)
        if (len <= 0f || span / len < 0.75f) return false

        val deg = Math.toDegrees(atan2(abs(dy).toDouble(), abs(dx).toDouble()))
        return deg in 15.0..75.0
    }

    fun recognizeTwoStrokes(
        first: List<StrokePoint>,
        second: List<StrokePoint>,
        minSizePx: Float,
    ): RecognizedGesture {
        if (!isPotentialCrossFirstStroke(first, minSizePx)) return RecognizedGesture.Unknown
        if (!isPotentialCrossFirstStroke(second, minSizePx)) return RecognizedGesture.Unknown

        val p1 = first.first()
        val q1 = first.last()
        val p2 = second.first()
        val q2 = second.last()

        val dx1 = q1.x - p1.x
        val dy1 = q1.y - p1.y
        val dx2 = q2.x - p2.x
        val dy2 = q2.y - p2.y

        // Must be opposite diagonals (\ and /).
        if ((dx1 * dy1) * (dx2 * dy2) >= 0f) return RecognizedGesture.Unknown

        val det = dy1 * dx2 - dx1 * dy2
        if (abs(det) < 1e-3f) return RecognizedGesture.Unknown

        val ex = p2.x - p1.x
        val ey = p2.y - p1.y
        val t = (-ex * dy2 + dx2 * ey) / det
        val u = (dx1 * ey - ex * dy1) / det

        return if (t in 0.15f..0.85f && u in 0.15f..0.85f) {
            RecognizedGesture.Cross
        } else {
            RecognizedGesture.Unknown
        }
    }

    private fun pathLength(points: List<StrokePoint>): Float {
        var len = 0f
        for (i in 1 until points.size) {
            len += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
        }
        return len
    }
}
