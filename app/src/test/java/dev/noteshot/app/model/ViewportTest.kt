package dev.noteshot.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportTest {
    @Test
    fun smallContentIsCentered() {
        assertEquals(100f, Viewport.clampOffset(-500f, 1000f, 800f), 0.001f)
    }

    @Test
    fun largeContentCannotLeaveGaps() {
        assertEquals(0f, Viewport.clampOffset(50f, 1000f, 3000f), 0.001f)
        assertEquals(-2000f, Viewport.clampOffset(-2500f, 1000f, 3000f), 0.001f)
        assertEquals(-700f, Viewport.clampOffset(-700f, 1000f, 3000f), 0.001f)
    }

    @Test
    fun zoomKeepsThePointUnderTheFingers() {
        // Content point 150 sits under view x = 400 at scale 2 with offset 100.
        val offset = Viewport.zoomAbout(100f, 400f, 1.5f)
        assertEquals(400f, offset + 150f * 2f * 1.5f, 0.001f)
    }
}
