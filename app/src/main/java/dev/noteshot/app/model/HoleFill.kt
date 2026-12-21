package dev.noteshot.app.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Even-odd polygon rasterizer (pure Kotlin, testable without Android). */
object PolygonMask {
    /**
     * Returns a mask over the region [left, left+w) x [top, top+h) in image pixels.
     * A pixel is inside when its center lies inside the polygon.
     */
    fun rasterize(poly: List<Pt>, left: Int, top: Int, w: Int, h: Int): BooleanArray {
        val mask = BooleanArray(w * h)
        val n = poly.size
        if (n < 3 || w <= 0 || h <= 0) return mask
        val crossings = ArrayList<Float>()
        for (row in 0 until h) {
            val y = top + row + 0.5f
            crossings.clear()
            for (i in 0 until n) {
                val a = poly[i]
                val b = poly[(i + 1) % n]
                if ((a.y <= y && b.y > y) || (b.y <= y && a.y > y)) {
                    crossings.add(a.x + (y - a.y) / (b.y - a.y) * (b.x - a.x))
                }
            }
            crossings.sort()
            var k = 0
            while (k + 1 < crossings.size) {
                val start = max(ceil(crossings[k] - 0.5f).toInt(), left)
                val end = min(ceil(crossings[k + 1] - 0.5f).toInt() - 1, left + w - 1)
                for (px in start..end) mask[row * w + (px - left)] = true
                k += 2
            }
        }
        return mask
    }
}

/**
 * Pixel algorithms for the selection tool (pure Kotlin).
 * Pixels are ARGB ints; masks are row-major boolean arrays of the same size.
 */
object HoleFill {
    const val RING_WIDTH = 4
    const val TRANSPARENCY_TOLERANCE = 12

    /** Chebyshev dilation of [mask] by [radius] pixels. */
    fun dilate(mask: BooleanArray, w: Int, h: Int, radius: Int): BooleanArray {
        val horizontal = BooleanArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var hit = false
                var xx = max(0, x - radius)
                val last = min(w - 1, x + radius)
                while (xx <= last) {
                    if (mask[row + xx]) { hit = true; break }
                    xx++
                }
                horizontal[row + x] = hit
            }
        }
        val out = BooleanArray(w * h)
        for (x in 0 until w) {
            for (y in 0 until h) {
                var hit = false
                var yy = max(0, y - radius)
                val last = min(h - 1, y + radius)
                while (yy <= last) {
                    if (horizontal[yy * w + x]) { hit = true; break }
                    yy++
                }
                out[y * w + x] = hit
            }
        }
        return out
    }

    /** Pixels of [mask] that touch the outside (4-neighborhood, image edge counts as outside). */
    fun border(mask: BooleanArray, w: Int, h: Int): BooleanArray {
        val out = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (!mask[i]) continue
            out[i] = x == 0 || y == 0 || x == w - 1 || y == h - 1 ||
                !mask[i - 1] || !mask[i + 1] || !mask[i - w] || !mask[i + w]
        }
        return out
    }

    /**
     * Fill color for the hole left by a selection: the most frequent color (grouped in 16 levels
     * per channel, never the average) among the pixels of a [ring]-wide band just OUTSIDE the
     * selection. Inside the winning group the most frequent exact color is returned so the fill
     * does not leave a visible seam. Null when there are no pixels outside the selection.
     */
    fun ringColor(pixels: IntArray, w: Int, h: Int, mask: BooleanArray, ring: Int = RING_WIDTH): Int? {
        val dilated = dilate(mask, w, h, ring)
        val include = BooleanArray(w * h) { dilated[it] && !mask[it] }
        return dominantColor(pixels, include)
    }

    /** Background color sampled along the selection border (inside pixels touching the outside). */
    fun borderBackground(pixels: IntArray, w: Int, h: Int, mask: BooleanArray): Int? =
        dominantColor(pixels, border(mask, w, h))

    /**
     * Piece pixels: outside the mask → transparent. When [background] is given, masked pixels whose
     * channels are all within [tolerance] of it become transparent (they are not moved).
     */
    fun piecePixels(
        pixels: IntArray,
        mask: BooleanArray,
        background: Int? = null,
        tolerance: Int = TRANSPARENCY_TOLERANCE,
    ): IntArray {
        val out = IntArray(pixels.size)
        for (i in pixels.indices) {
            if (!mask[i]) continue
            val p = pixels[i]
            if (background != null && matches(p, background, tolerance)) continue
            out[i] = p or OPAQUE
        }
        return out
    }

    private fun matches(a: Int, b: Int, tol: Int): Boolean =
        abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)) <= tol &&
            abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)) <= tol &&
            abs((a and 0xFF) - (b and 0xFF)) <= tol

    private fun bin(p: Int): Int =
        (((p shr 20) and 0xF) shl 8) or (((p shr 12) and 0xF) shl 4) or ((p shr 4) and 0xF)

    private const val OPAQUE = 0xFF shl 24

    internal fun dominantColor(pixels: IntArray, include: BooleanArray): Int? {
        val counts = IntArray(4096)
        var any = false
        for (i in pixels.indices) if (include[i]) { counts[bin(pixels[i])]++; any = true }
        if (!any) return null
        var best = 0
        for (b in 1 until 4096) if (counts[b] > counts[best]) best = b
        val exact = HashMap<Int, Int>()
        for (i in pixels.indices) if (include[i] && bin(pixels[i]) == best) {
            val rgb = pixels[i] and 0xFFFFFF
            exact[rgb] = (exact[rgb] ?: 0) + 1
        }
        var bestRgb = 0
        var bestCount = -1
        for ((rgb, c) in exact) if (c > bestCount || (c == bestCount && rgb < bestRgb)) { bestRgb = rgb; bestCount = c }
        return bestRgb or OPAQUE
    }
}
