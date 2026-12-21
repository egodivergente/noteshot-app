package dev.noteshot.app.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HoleFillTest {

    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    private fun rectMask(w: Int, h: Int, x0: Int, y0: Int, x1: Int, y1: Int) =
        BooleanArray(w * h) { val x = it % w; val y = it / w; x in x0 until x1 && y in y0 until y1 }

    @Test
    fun rasterizeRectangleCoversExactPixels() {
        val poly = listOf(Pt(2f, 1f), Pt(6f, 1f), Pt(6f, 4f), Pt(2f, 4f))
        val mask = PolygonMask.rasterize(poly, 0, 0, 10, 10)
        assertEquals(4 * 3, mask.count { it })
        assertTrue(mask[1 * 10 + 2])
        assertTrue(mask[3 * 10 + 5])
        assertFalse(mask[0 * 10 + 2])
        assertFalse(mask[1 * 10 + 6])
    }

    @Test
    fun rasterizeTriangleIsRoughlyHalfTheBox() {
        val poly = listOf(Pt(0f, 0f), Pt(20f, 0f), Pt(0f, 20f))
        val n = PolygonMask.rasterize(poly, 0, 0, 20, 20).count { it }
        assertTrue(n in 180..220)
    }

    @Test
    fun rasterizeDegeneratePolygonIsEmpty() {
        assertEquals(0, PolygonMask.rasterize(listOf(Pt(1f, 1f), Pt(5f, 5f)), 0, 0, 8, 8).count { it })
    }

    @Test
    fun ringColorOfUniformBackground() {
        val w = 20; val h = 20
        val pixels = IntArray(w * h) { white }
        val mask = rectMask(w, h, 8, 8, 12, 12)
        for (i in pixels.indices) if (mask[i]) pixels[i] = black
        assertEquals(white, HoleFill.ringColor(pixels, w, h, mask))
    }

    @Test
    fun ringColorIsModeNotAverage() {
        val w = 30; val h = 30
        val mask = rectMask(w, h, 10, 10, 20, 20)
        val blue = 0xFF0000FF.toInt()
        val red = 0xFFFF0000.toInt()
        val pixels = IntArray(w * h) { blue }
        // Left half of the image red: ring is ~50/50, make blue the clear majority instead.
        for (i in pixels.indices) if (i % w < 4) pixels[i] = red
        val result = HoleFill.ringColor(pixels, w, h, mask)
        assertEquals(blue, result)
        assertNotEquals(0xFF80007F.toInt(), result)
    }

    @Test
    fun ringColorGroupsSimilarShadesButReturnsExactMode() {
        val w = 40; val h = 10
        val mask = rectMask(w, h, 18, 3, 22, 7)
        val pixels = IntArray(w * h)
        // Ring columns are x in 14..17 and 22..25. Fill background with red,
        // then two near-white shades (same 16-level group) that together beat red.
        for (i in pixels.indices) pixels[i] = 0xFFC80000.toInt()
        val a = 0xFFFFFFFF.toInt()
        val b = 0xFFFAFAFA.toInt()
        for (y in 0 until h) {
            for (x in 14..17) pixels[y * w + x] = if (y % 3 == 0) b else a
            pixels[y * w + 22] = a
            pixels[y * w + 23] = a
        }
        val result = HoleFill.ringColor(pixels, w, h, mask)
        assertEquals(a, result)
    }

    @Test
    fun ringIgnoresPixelsFartherThanFour() {
        val w = 30; val h = 30
        val mask = rectMask(w, h, 12, 12, 18, 18)
        val pixels = IntArray(w * h) { 0xFF00FF00.toInt() } // green far away
        // Ring (distance 1..4) is white; distance 5 and beyond stays green.
        for (y in 0 until h) for (x in 0 until w) {
            val dx = maxOf(12 - x, x - 17, 0)
            val dy = maxOf(12 - y, y - 17, 0)
            if (maxOf(dx, dy) in 1..4) pixels[y * w + x] = white
        }
        for (i in pixels.indices) if (mask[i]) pixels[i] = black
        assertEquals(white, HoleFill.ringColor(pixels, w, h, mask))
    }

    @Test
    fun ringColorIsNullWhenSelectionCoversEverything() {
        val w = 6; val h = 6
        val pixels = IntArray(w * h) { white }
        assertNull(HoleFill.ringColor(pixels, w, h, BooleanArray(w * h) { true }))
    }

    @Test
    fun transparencyDropsBackgroundWithinTolerance() {
        val w = 4; val h = 1
        val mask = BooleanArray(4) { true }
        val pixels = intArrayOf(
            0xFFFFFFFF.toInt(),          // equals background
            0xFFF3F3F3.toInt(),          // diff 12 → still background
            0xFFF2F2F2.toInt(),          // diff 13 → kept
            0xFF000000.toInt(),          // kept
        )
        val out = HoleFill.piecePixels(pixels, mask, background = white, tolerance = 12)
        assertEquals(0, out[0])
        assertEquals(0, out[1])
        assertEquals(0xFFF2F2F2.toInt(), out[2])
        assertEquals(0xFF000000.toInt(), out[3])
    }

    @Test
    fun piecePixelsOutsideMaskAreTransparent() {
        val pixels = intArrayOf(white, white, white)
        val out = HoleFill.piecePixels(pixels, booleanArrayOf(true, false, true))
        assertArrayEquals(intArrayOf(white, 0, white), out)
    }

    @Test
    fun borderBackgroundSamplesTheEdgeOfTheSelection() {
        val w = 8; val h = 8
        val mask = BooleanArray(w * h) { true }
        val pixels = IntArray(w * h) { black }
        for (y in 0 until h) for (x in 0 until w) if (x == 0 || y == 0 || x == 7 || y == 7) pixels[y * w + x] = white
        assertEquals(white, HoleFill.borderBackground(pixels, w, h, mask))
    }
}
