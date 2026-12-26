package dev.noteshot.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextFitTest {
    private val image = Box(0f, 0f, 1440f, 3120f)
    private val margin = 24f

    @Test
    fun boxNearTheLeftEdgeUsesTheWidthUpToTheRightMargin() {
        assertEquals(1440f - 24f - 100f, TextFit.wrapWidth(100f, image, margin), 0.01f)
    }

    @Test
    fun boxNearTheRightEdgeStillGetsRoomToWrite() {
        assertEquals(835f, TextFit.wrapWidth(1300f, image, margin), 0.01f)
    }

    @Test
    fun boxNeverGetsNarrowerNorWiderThanTheImage() {
        assertEquals(1000f, TextFit.wrapWidth(900f, image, margin, current = 1000f), 0.01f)
        assertEquals(1392f, TextFit.wrapWidth(-300f, image, margin, current = 5000f), 0.01f)
    }

    @Test
    fun longTextIsMovedBackInsideTheImage() {
        // The reported case: a sentence wider than the space left was cut on export.
        val p = TextFit.place(900f, 3100f, 1392f, 200f, image, margin)
        assertEquals(Pt(24f, 3120f - 24f - 200f), p)
    }

    @Test
    fun textThatFitsStaysWhereItWasPut() {
        assertEquals(Pt(300f, 500f), TextFit.place(300f, 500f, 400f, 100f, image, margin))
    }

    @Test
    fun cropInForceIsTheLimit() {
        val crop = Box(200f, 1000f, 1200f, 2000f)
        val w = TextFit.wrapWidth(210f, crop, margin)
        val p = TextFit.place(210f, 990f, w, 100f, crop, margin)
        assertTrue(p.x >= crop.left && p.x + w <= crop.right)
        assertEquals(1024f, p.y, 0.01f)
    }

    @Test
    fun textTallerThanTheImageStartsAtTheTop() {
        assertEquals(24f, TextFit.place(50f, 400f, 100f, 9000f, image, margin).y, 0.01f)
    }
}
