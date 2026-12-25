package dev.noteshot.app.export

import dev.noteshot.app.model.ArrowLayer
import dev.noteshot.app.model.BlurLayer
import dev.noteshot.app.model.Box
import dev.noteshot.app.model.EditorModel
import dev.noteshot.app.model.Layer
import dev.noteshot.app.model.MarkerLayer
import dev.noteshot.app.model.Pt
import dev.noteshot.app.model.RectLayer
import dev.noteshot.app.model.Shapes
import dev.noteshot.app.model.StrokeLayer
import dev.noteshot.app.model.TextLayer
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Whole-pixel rectangle of the exported image. */
data class PxBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
}

enum class MarkKind(val key: String) {
    Number("number"),
    Arrow("arrow"),
    Frame("frame"),
    Text("text"),
    Pen("pen"),
    Hidden("hidden"),
}

/**
 * One annotation of a capture as data, in pixels of the exported image (so after its crop).
 *
 * ([x], [y]) is the point it refers to: the centre of a number, frame, hidden area, drawing or
 * text, and the tip of an arrow. For numbers [id] is the number drawn on the image; the other
 * marks are numbered after the last number, in the order they were made. [crop] is the part of
 * the image worth enlarging for this mark, or null when there is none.
 */
data class Mark(
    val id: Int,
    val kind: MarkKind,
    val x: Int,
    val y: Int,
    val box: PxBox,
    val from: Pair<Int, Int>? = null,
    val note: String = "",
    val crop: PxBox? = null,
)

/** The marks of one capture and the size of its exported image. */
class CaptureMarks(val width: Int, val height: Int, val marks: List<Mark>) {

    /** Numbers that carry a note, as (number, note on one line). */
    val numberNotes: List<Pair<Int, String>>
        get() = marks.mapNotNull { mark ->
            val note = mark.note.replace(Regex("\\s+"), " ").trim()
            if (mark.kind == MarkKind.Number && note.isNotEmpty()) mark.id to note else null
        }
}

/** Turns the layers of a capture into [Mark]s (pure JVM, unit-tested). */
object Marks {
    /** Side of the square enlarged around a number or the tip of an arrow, in "dp-equivalents". */
    const val CROP_WINDOW_DP = 200f

    /** Margin left around a frame or a drawing when it is enlarged. */
    const val CROP_PAD_DP = 16f

    /** A frame or drawing smaller than this is enlarged together with what surrounds it. */
    const val CROP_MIN_DP = 120f

    /** A cut that takes this share of the image or more is not an enlargement, so it is left out. */
    const val CROP_MAX_SHARE = 0.6f

    /** Pen strokes closer than this are one drawing (a word, a circle made in two strokes). */
    private const val PEN_JOIN_DP = 12f

    private class Draft(
        val kind: MarkKind,
        var area: Box,
        val note: String = "",
        val tip: Pt? = null,
        val tail: Pt? = null,
        val number: Int = 0,
    )

    /**
     * Marks of a capture whose untouched image measures [imageW] x [imageH]. Marks left wholly
     * outside the crop in force are not listed: they are not on the exported image either.
     * [textBounds] measures a text box; without it a text is given the size of one letter.
     */
    fun of(
        layers: List<Layer>,
        imageW: Int,
        imageH: Int,
        textBounds: (TextLayer) -> Box? = { null },
    ): CaptureMarks {
        val saved = Shapes.crop(layers, imageW, imageH) ?: intArrayOf(0, 0, imageW, imageH)
        val frame = Frame(saved[0], saved[1], saved[2] - saved[0], saved[3] - saved[1], imageW / 360f)
        val numbers = EditorModel.markerNumbers(layers)
        val numbered = ArrayList<Draft>()
        val rest = ArrayList<Draft>()
        var pen: Draft? = null
        for (layer in layers) {
            when (layer) {
                is MarkerLayer -> numbered.add(
                    Draft(
                        MarkKind.Number,
                        Box(layer.x - layer.radius, layer.y - layer.radius, layer.x + layer.radius, layer.y + layer.radius),
                        note = layer.note,
                        tip = Pt(layer.x, layer.y),
                        number = numbers[layer.id] ?: 0,
                    ),
                )
                is ArrowLayer -> {
                    val half = layer.width / 2f
                    rest.add(
                        Draft(
                            MarkKind.Arrow,
                            Box(
                                min(layer.x1, layer.x2) - half,
                                min(layer.y1, layer.y2) - half,
                                max(layer.x1, layer.x2) + half,
                                max(layer.y1, layer.y2) + half,
                            ),
                            tip = Pt(layer.x2, layer.y2),
                            tail = Pt(layer.x1, layer.y1),
                        ),
                    )
                }
                is RectLayer -> rest.add(Draft(MarkKind.Frame, Box(layer.left, layer.top, layer.right, layer.bottom)))
                is BlurLayer -> rest.add(Draft(MarkKind.Hidden, Box(layer.left, layer.top, layer.right, layer.bottom)))
                is TextLayer -> rest.add(
                    Draft(
                        MarkKind.Text,
                        textBounds(layer) ?: Box(layer.x, layer.y, layer.x + layer.size, layer.y + layer.size),
                        note = layer.text,
                    ),
                )
                is StrokeLayer -> {
                    if (layer.points.isEmpty()) continue
                    val half = layer.width / 2f
                    val area = Box(
                        layer.points.minOf { it.x } - half,
                        layer.points.minOf { it.y } - half,
                        layer.points.maxOf { it.x } + half,
                        layer.points.maxOf { it.y } + half,
                    )
                    val last = pen
                    if (last != null && near(last.area, area, PEN_JOIN_DP * frame.unit)) {
                        last.area = union(last.area, area)
                    } else {
                        pen = Draft(MarkKind.Pen, area).also { rest.add(it) }
                    }
                }
                else -> Unit // holes, moved pieces and the crop change the image; they are not marks
            }
        }

        val marks = ArrayList<Mark>()
        var nextId = numbers.size
        for (draft in numbered + rest) {
            val box = frame.box(draft.area) ?: continue
            val id = if (draft.kind == MarkKind.Number) draft.number else ++nextId
            val anchor = draft.tip?.let(frame::point) ?: (box.centerX to box.centerY)
            marks.add(
                Mark(
                    id = id,
                    kind = draft.kind,
                    x = anchor.first,
                    y = anchor.second,
                    box = box,
                    from = draft.tail?.let(frame::point),
                    note = draft.note.trim(),
                    crop = when (draft.kind) {
                        MarkKind.Number, MarkKind.Arrow -> frame.window(anchor.first, anchor.second)
                        MarkKind.Frame, MarkKind.Pen -> frame.region(box)
                        MarkKind.Text, MarkKind.Hidden -> null
                    },
                ),
            )
        }
        return CaptureMarks(frame.w, frame.h, marks)
    }

    private fun near(a: Box, b: Box, gap: Float): Boolean =
        a.left - gap <= b.right && b.left <= a.right + gap && a.top - gap <= b.bottom && b.top <= a.bottom + gap

    private fun union(a: Box, b: Box) =
        Box(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))

    /** The exported image inside the untouched one: its origin, its size and the pixels per "dp-equivalent". */
    private class Frame(val ox: Int, val oy: Int, val w: Int, val h: Int, val unit: Float) {

        /** [area] in pixels of the exported image, cut to it; null when nothing of it is inside. */
        fun box(area: Box): PxBox? {
            val left = floor(area.left - ox).toInt().coerceIn(0, w)
            val top = floor(area.top - oy).toInt().coerceIn(0, h)
            val right = ceil(area.right - ox).toInt().coerceIn(0, w)
            val bottom = ceil(area.bottom - oy).toInt().coerceIn(0, h)
            return if (right - left < 1 || bottom - top < 1) null else PxBox(left, top, right, bottom)
        }

        /** [p] in pixels of the exported image, brought to its nearest pixel when it falls outside. */
        fun point(p: Pt): Pair<Int, Int> =
            (p.x - ox).roundToInt().coerceIn(0, max(0, w - 1)) to (p.y - oy).roundToInt().coerceIn(0, max(0, h - 1))

        /** Square of [CROP_WINDOW_DP] around a point, moved as needed to stay whole inside the image. */
        fun window(cx: Int, cy: Int): PxBox? {
            val side = (CROP_WINDOW_DP * unit).roundToInt().coerceAtLeast(1)
            return placed(cx, cy, side, side)
        }

        /** [box] with a margin around it, grown to [CROP_MIN_DP] when it is smaller. */
        fun region(box: PxBox): PxBox? {
            val pad = (CROP_PAD_DP * unit).roundToInt()
            val least = (CROP_MIN_DP * unit).roundToInt()
            return placed(box.centerX, box.centerY, max(box.width + 2 * pad, least), max(box.height + 2 * pad, least))
        }

        private fun placed(cx: Int, cy: Int, wantW: Int, wantH: Int): PxBox? {
            val cw = min(wantW, w)
            val ch = min(wantH, h)
            if (cw.toLong() * ch >= CROP_MAX_SHARE * w.toLong() * h) return null
            val left = (cx - cw / 2).coerceIn(0, w - cw)
            val top = (cy - ch / 2).coerceIn(0, h - ch)
            return PxBox(left, top, left + cw, top + ch)
        }
    }
}

/** `marcas.json`: every mark of every capture, for whoever reads the export as data (pure JVM, unit-tested). */
object MarksJson {
    const val NAME = "marcas.json"
    private const val FORMAT = 1

    /**
     * One capture per block and one mark per line. [cropName] gives the file of the enlarged cut of
     * a mark (capture number, mark), or null when the export carries none for it.
     */
    fun text(items: List<ExportItem>, cropName: (Int, Mark) -> String? = { _, _ -> null }): String {
        val out = StringBuilder()
        out.append("{\n  \"app\": \"NoteShot\",\n  \"format\": ").append(FORMAT).append(",\n  \"captures\": [")
        items.forEachIndexed { i, item ->
            val number = i + 1
            val marks = item.marks
            out.append(if (i == 0) "\n" else ",\n")
            out.append("    {\n")
            out.append("      \"number\": ").append(number).append(",\n")
            out.append("      \"file\": ").append(quoted(ExportNaming.imageName(number))).append(",\n")
            if (marks != null) {
                out.append("      \"width\": ").append(marks.width).append(",\n")
                out.append("      \"height\": ").append(marks.height).append(",\n")
            }
            if (item.caption.isNotBlank()) out.append("      \"note\": ").append(quoted(item.caption.trim())).append(",\n")
            out.append("      \"marks\": [")
            marks?.marks.orEmpty().forEachIndexed { m, mark ->
                out.append(if (m == 0) "\n        " else ",\n        ").append(line(mark, cropName(number, mark)))
            }
            out.append(if (marks?.marks.isNullOrEmpty()) "]\n" else "\n      ]\n")
            out.append("    }")
        }
        out.append(if (items.isEmpty()) "]\n}\n" else "\n  ]\n}\n")
        return out.toString()
    }

    private fun line(mark: Mark, cropFile: String?): String {
        val fields = ArrayList<String>()
        fields.add("\"id\": ${mark.id}")
        fields.add("\"type\": ${quoted(mark.kind.key)}")
        if (mark.kind == MarkKind.Number) fields.add("\"number\": ${mark.id}")
        fields.add("\"x\": ${mark.x}")
        fields.add("\"y\": ${mark.y}")
        mark.from?.let { fields.add("\"from\": [${it.first}, ${it.second}]") }
        fields.add("\"box\": ${array(mark.box)}")
        if (mark.note.isNotEmpty()) {
            fields.add("\"${if (mark.kind == MarkKind.Text) "text" else "note"}\": ${quoted(mark.note)}")
        }
        val crop = mark.crop
        if (cropFile != null && crop != null) fields.add("\"crop\": {\"file\": ${quoted(cropFile)}, \"box\": ${array(crop)}}")
        return fields.joinToString(", ", "{", "}")
    }

    private fun array(box: PxBox) = "[${box.left}, ${box.top}, ${box.right}, ${box.bottom}]"

    private fun quoted(text: String): String = JsonPrimitive(text).toString()
}
