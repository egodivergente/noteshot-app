package dev.noteshot.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HitTestTest {
    private val red = 0xFFE53935.toInt()
    private val stroke = StrokeLayer(1, listOf(Pt(0f, 0f), Pt(100f, 0f), Pt(100f, 100f)), red, 8f)
    private val text = TextLayer(2, "hola", 200f, 200f, red, 40f)
    private val frame = RectLayer(3, 300f, 300f, 500f, 500f, red, 8f)
    private val arrow = ArrowLayer(4, 0f, 600f, 200f, 600f, red, 8f)
    private val number = MarkerLayer(5, 700f, 700f, 30f)
    private val hidden = BlurLayer(6, 0f, 800f, 200f, 900f, 10f)
    private val hole = HoleLayer(7, listOf(Pt(400f, 800f), Pt(500f, 800f), Pt(400f, 900f)), red)
    private val piece = PieceLayer(8, "k", 600f, 800f, 2f, 50, 20)
    private val crop = CropLayer(9, 0f, 0f, 1000f, 1000f)
    private val all = listOf(stroke, text, frame, arrow, number, hidden, hole, piece, crop)

    private fun mark(x: Float, y: Float, layers: List<Layer> = all) =
        HitTest.mark(layers, Pt(x, y), 10f) { Box(it.x, it.y, it.x + 100f, it.y + 40f) }

    @Test
    fun findsEachKindOfMark() {
        assertEquals(stroke, mark(50f, 12f))
        assertEquals(stroke, mark(110f, 60f))
        assertEquals(text, mark(250f, 220f))
        assertEquals(frame, mark(305f, 400f))
        assertEquals(arrow, mark(100f, 590f))
        assertEquals(number, mark(735f, 700f))
    }

    @Test
    fun missesWhatIsNotUnderTheFinger() {
        assertNull(mark(50f, 50f)) // inside the bend of the stroke, not on it
        assertNull(mark(400f, 400f)) // inside the frame, not on its line
        assertNull(mark(100f, 850f)) // hidden areas are not marks
    }

    @Test
    fun singleDotCanBeHit() {
        val dot = StrokeLayer(1, listOf(Pt(10f, 10f)), red, 8f)
        assertEquals(dot, mark(20f, 10f, listOf(dot)))
    }

    @Test
    fun topmostWins() {
        val over = text.copy(id = 10)
        assertEquals(over, mark(250f, 220f, all + over))
    }

    @Test
    fun regionsNeedAPointInside() {
        assertEquals(hidden, HitTest.region(all, Pt(100f, 850f)))
        assertEquals(hole, HitTest.region(all, Pt(420f, 820f)))
        assertNull(HitTest.region(all, Pt(490f, 890f))) // outside the triangle
        assertEquals(piece, HitTest.region(all, Pt(690f, 835f))) // scaled x2
        assertNull(HitTest.region(all, Pt(50f, 5f)))
    }
}
