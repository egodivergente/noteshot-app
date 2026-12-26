package dev.noteshot.app.export

import dev.noteshot.app.model.ArrowLayer
import dev.noteshot.app.model.BlurLayer
import dev.noteshot.app.model.Box
import dev.noteshot.app.model.CropLayer
import dev.noteshot.app.model.HoleLayer
import dev.noteshot.app.model.MarkerLayer
import dev.noteshot.app.model.PieceLayer
import dev.noteshot.app.model.Pt
import dev.noteshot.app.model.RectLayer
import dev.noteshot.app.model.StrokeLayer
import dev.noteshot.app.model.TextLayer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A 1080 x 2400 capture: 3 px per "dp", so a cut around a point is 600 px and the margin of a frame 48 px. */
class MarksTest {

    private val w = 1080
    private val h = 2400
    private val red = 0xFFE53935.toInt()

    private fun marker(id: Long, x: Float, y: Float, note: String = "") = MarkerLayer(id, x, y, 42f, note)

    @Test
    fun numbersKeepTheirNumberAndTheRestFollowInOrder() {
        val marks = Marks.of(
            listOf(
                ArrowLayer(1, 100f, 200f, 500f, 900f, red, 12f),
                marker(2, 300f, 400f, "  cambia el color  "),
                RectLayer(3, 600f, 1000f, 900f, 1300f, red, 9f),
                marker(4, 800f, 2000f),
            ),
            w, h,
        )
        assertEquals(w, marks.width)
        assertEquals(h, marks.height)
        assertEquals(
            listOf(
                Mark(1, MarkKind.Number, 300, 400, PxBox(258, 358, 342, 442), note = "cambia el color", crop = PxBox(0, 100, 600, 700)),
                // The cut is moved to stay whole inside the image.
                Mark(2, MarkKind.Number, 800, 2000, PxBox(758, 1958, 842, 2042), crop = PxBox(480, 1700, 1080, 2300)),
                // An arrow refers to its tip, and says where it comes from.
                Mark(3, MarkKind.Arrow, 500, 900, PxBox(94, 194, 506, 906), from = 100 to 200, crop = PxBox(200, 600, 800, 1200)),
                // A frame is enlarged whole, with a margin.
                Mark(4, MarkKind.Frame, 750, 1150, PxBox(600, 1000, 900, 1300), crop = PxBox(552, 952, 948, 1348)),
            ),
            marks.marks,
        )
    }

    @Test
    fun aCropMovesTheMarksAndDropsTheOnesLeftOutside() {
        val marks = Marks.of(
            listOf(
                marker(1, 300f, 400f),
                marker(2, 900f, 2000f), // outside the crop: it is not on the exported image
                RectLayer(3, 700f, 1400f, 1000f, 1700f, red, 9f), // half inside
                CropLayer(4, 200f, 300f, 800f, 1500f),
            ),
            w, h,
        )
        assertEquals(600, marks.width)
        assertEquals(1200, marks.height)
        assertEquals(
            listOf(
                Mark(1, MarkKind.Number, 100, 100, PxBox(58, 58, 142, 142), crop = PxBox(0, 0, 600, 600)),
                // Number 2 is still taken, so what follows does not reuse it.
                Mark(3, MarkKind.Frame, 550, 1150, PxBox(500, 1100, 600, 1200), crop = PxBox(240, 840, 600, 1200)),
            ),
            marks.marks,
        )
    }

    @Test
    fun penStrokesCloseTogetherAreOneDrawing() {
        val marks = Marks.of(
            listOf(
                StrokeLayer(1, listOf(Pt(100f, 100f), Pt(200f, 150f)), red, 10f),
                StrokeLayer(2, listOf(Pt(220f, 140f), Pt(300f, 200f)), red, 10f),
                StrokeLayer(3, emptyList(), red, 10f),
                StrokeLayer(4, listOf(Pt(700f, 1500f), Pt(800f, 1600f)), red, 10f),
            ),
            w, h,
        ).marks
        assertEquals(listOf(MarkKind.Pen, MarkKind.Pen), marks.map { it.kind })
        assertEquals(listOf(1, 2), marks.map { it.id })
        assertEquals(PxBox(95, 95, 305, 205), marks[0].box)
        assertEquals(PxBox(695, 1495, 805, 1605), marks[1].box)
        assertEquals(200 to 150, marks[0].x to marks[0].y)
    }

    @Test
    fun textAndHiddenAreasAreListedWithoutACut() {
        val layers = listOf(
            TextLayer(1, "Falta el título", 100f, 200f, red, 48f),
            BlurLayer(2, 300f, 600f, 700f, 800f, 24f),
        )
        val marks = Marks.of(layers, w, h) { Box(it.x, it.y, it.x + 400f, it.y + 60f) }.marks
        assertEquals(
            listOf(
                Mark(1, MarkKind.Text, 300, 230, PxBox(100, 200, 500, 260), note = "Falta el título"),
                Mark(2, MarkKind.Hidden, 500, 700, PxBox(300, 600, 700, 800)),
            ),
            marks,
        )
        // Without a way to measure it, a text still has a place.
        assertEquals(PxBox(100, 200, 148, 248), Marks.of(layers, w, h).marks[0].box)
    }

    @Test
    fun aCutThatWouldBeMostOfTheImageIsLeftOut() {
        // A frame around almost everything.
        assertNull(Marks.of(listOf(RectLayer(1, 10f, 10f, 390f, 390f, red, 4f)), 400, 400).marks.single().crop)
        // A number on an image cropped down to less than the cut itself.
        val small = Marks.of(listOf(marker(1, 100f, 100f), CropLayer(2, 0f, 0f, 300f, 300f)), w, h)
        assertEquals(300, small.width)
        assertNull(small.marks.single().crop)
    }

    @Test
    fun holesPiecesAndTheCropAreNotMarks() {
        val marks = Marks.of(
            listOf(
                HoleLayer(1, listOf(Pt(0f, 0f), Pt(50f, 0f), Pt(50f, 50f)), red),
                PieceLayer(2, "abc", 10f, 20f, 1f, 40, 40),
                CropLayer(3, 100f, 100f, 900f, 2000f),
            ),
            w, h,
        )
        assertTrue(marks.marks.isEmpty())
        assertTrue(marks.numberNotes.isEmpty())
    }

    @Test
    fun numberNotesAreOnlyTheWrittenOnesOnOneLine() {
        val marks = Marks.of(
            listOf(
                marker(1, 300f, 400f, "más grande\n  y centrado"),
                marker(2, 500f, 400f),
                marker(3, 700f, 400f, "   "),
                TextLayer(4, "esto es un texto", 100f, 900f, red, 48f),
                marker(5, 300f, 1400f, "sobra"),
            ),
            w, h,
        )
        assertEquals(listOf(1 to "más grande y centrado", 4 to "sobra"), marks.numberNotes)
    }

    @Test
    fun marksJsonListsEveryMarkAsData() {
        val marks = Marks.of(
            listOf(
                marker(1, 300f, 400f, "dice \"hola\"\ny sigue"),
                ArrowLayer(2, 100f, 200f, 500f, 900f, red, 12f),
            ),
            w, h,
        )
        val file = File("unused")
        val text = MarksJson.text(listOf(ExportItem(file, 0L, " Pantalla de inicio ", marks), ExportItem(file, 0L))) { capture, mark ->
            if (mark.kind == MarkKind.Number) ExportNaming.markCropName(capture, mark.id) else null
        }
        val root = Json.parseToJsonElement(text).jsonObject
        assertEquals("NoteShot", root.getValue("app").jsonPrimitive.content)
        assertEquals(1, root.getValue("format").jsonPrimitive.int)
        val captures = root.getValue("captures").jsonArray
        assertEquals(2, captures.size)

        val first = captures[0].jsonObject
        assertEquals(1, first.getValue("number").jsonPrimitive.int)
        assertEquals("001.png", first.getValue("file").jsonPrimitive.content)
        assertEquals(w, first.getValue("width").jsonPrimitive.int)
        assertEquals(h, first.getValue("height").jsonPrimitive.int)
        assertEquals("Pantalla de inicio", first.getValue("note").jsonPrimitive.content)

        val number = first.getValue("marks").jsonArray[0].jsonObject
        assertEquals("number", number.getValue("type").jsonPrimitive.content)
        assertEquals(1, number.getValue("id").jsonPrimitive.int)
        assertEquals(1, number.getValue("number").jsonPrimitive.int)
        assertEquals(300, number.getValue("x").jsonPrimitive.int)
        assertEquals(400, number.getValue("y").jsonPrimitive.int)
        assertEquals(listOf(258, 358, 342, 442), number.getValue("box").jsonArray.map { it.jsonPrimitive.int })
        assertEquals("dice \"hola\"\ny sigue", number.getValue("note").jsonPrimitive.content)
        val cut = number.getValue("crop").jsonObject
        assertEquals("001-marca1.png", cut.getValue("file").jsonPrimitive.content)
        assertEquals(listOf(0, 100, 600, 700), cut.getValue("box").jsonArray.map { it.jsonPrimitive.int })

        val arrow = first.getValue("marks").jsonArray[1].jsonObject
        assertEquals("arrow", arrow.getValue("type").jsonPrimitive.content)
        assertEquals(2, arrow.getValue("id").jsonPrimitive.int)
        assertEquals(listOf(100, 200), arrow.getValue("from").jsonArray.map { it.jsonPrimitive.int })
        assertEquals(500, arrow.getValue("x").jsonPrimitive.int)
        // No file was written for its cut, no number and no note: none of them is announced.
        assertFalse(arrow.containsKey("crop"))
        assertFalse(arrow.containsKey("number"))
        assertFalse(arrow.containsKey("note"))

        // A capture exported without its marks is still listed, with nothing in it.
        val second = captures[1].jsonObject
        assertEquals("002.png", second.getValue("file").jsonPrimitive.content)
        assertTrue(second.getValue("marks").jsonArray.isEmpty())
        assertFalse(second.containsKey("width"))
        assertFalse(second.containsKey("note"))

        // One mark per line, so the file can also be read by eye.
        assertEquals(2, text.lines().count { it.trimStart().startsWith("{\"id\"") })
    }

    @Test
    fun marksJsonOfATextSaysWhatItReads() {
        val marks = Marks.of(listOf(TextLayer(1, "Falta el título", 100f, 200f, red, 48f)), w, h)
        val mark = Json.parseToJsonElement(MarksJson.text(listOf(ExportItem(File("unused"), 0L, "", marks))))
            .jsonObject.getValue("captures").jsonArray[0].jsonObject.getValue("marks").jsonArray[0].jsonObject
        assertEquals("text", mark.getValue("type").jsonPrimitive.content)
        assertEquals("Falta el título", mark.getValue("text").jsonPrimitive.content)
        assertFalse(mark.containsKey("note"))
    }

    @Test
    fun marksJsonWithoutCapturesIsStillValid() {
        val root = Json.parseToJsonElement(MarksJson.text(emptyList())).jsonObject
        assertTrue(root.getValue("captures").jsonArray.isEmpty())
    }
}
