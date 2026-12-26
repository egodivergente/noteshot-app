package dev.noteshot.app.capture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow
import kotlin.math.roundToInt

class ScreenSettleTest {
    private val size = ScreenSettle.COLUMNS * ScreenSettle.ROWS

    /** App pixel [app] seen through a light panel of opacity [alpha]. */
    private fun mixed(alpha: Float, app: Int = 20): IntArray {
        val v = (app + (150 - app) * alpha).roundToInt()
        return IntArray(size) { v shl 16 or (v shl 8) or v }
    }

    @Test
    fun stillScreenNeedsTwoLooks() {
        val settle = ScreenSettle(1200)
        assertFalse(settle.accepts(1000, mixed(0f)))
        assertTrue(settle.accepts(1120, mixed(0f)))
    }

    @Test
    fun waitsForThePanelToFadeOut() {
        // Fades of several lengths that start at any moment, looked at every 120 ms.
        for (length in 150..600 step 50) for (offset in 0..100 step 20) {
            val settle = ScreenSettle(1200)
            fun alpha(t: Long) = (1f - (t + offset) / length.toFloat()).coerceAtLeast(0f).pow(2)
            var t = 0L
            while (!settle.accepts(t, mixed(alpha(t)))) t += 120
            assertTrue("fade of $length ms from $offset: taken at $t with ${alpha(t)}", alpha(t) < 0.03f)
            assertTrue("fade of $length ms from $offset: taken at $t", t <= length + 240)
        }
    }

    @Test
    fun smallChangesDoNotDelayTheCapture() {
        // Scrolling text in the status bar: the first two rows change from one look to the next.
        val settle = ScreenSettle(1200)
        fun frame(t: Int) = mixed(0f).also { for (i in 0 until ScreenSettle.COLUMNS * 2) it[i] = t * 7919 }
        assertFalse(settle.accepts(0, frame(0)))
        assertTrue(settle.accepts(120, frame(15)))
    }

    @Test
    fun screenThatNeverRestsIsTakenAtTheLimit() {
        val settle = ScreenSettle(1200)
        var t = 0L
        var dark = false
        while (!settle.accepts(t, mixed(if (dark) 0f else 1f))) { t += 120; dark = !dark }
        assertTrue("taken at $t ms", t == 1200L)
    }
}
