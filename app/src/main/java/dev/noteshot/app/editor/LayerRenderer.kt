package dev.noteshot.app.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import dev.noteshot.app.model.ArrowLayer
import dev.noteshot.app.model.BlurLayer
import dev.noteshot.app.model.Box
import dev.noteshot.app.model.CropLayer
import dev.noteshot.app.model.EditorModel
import dev.noteshot.app.model.RectLayer
import dev.noteshot.app.model.HoleLayer
import dev.noteshot.app.model.Layer
import dev.noteshot.app.model.PieceLayer
import dev.noteshot.app.model.MarkerLayer
import dev.noteshot.app.model.Pt
import dev.noteshot.app.model.StrokeLayer
import dev.noteshot.app.model.TextLayer
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws layers in image space. The same code renders the editor canvas and the flattened PNG,
 * so what the user sees is what gets saved.
 */
object LayerRenderer {

    const val MARKER_COLOR: Int = 0xFFE53935.toInt()
    private const val HEAD_SPREAD = 0.45f

    fun draw(
        canvas: Canvas,
        layers: List<Layer>,
        hiddenId: Long? = null,
        pieces: Map<String, Bitmap> = emptyMap(),
        base: Bitmap? = null,
    ) {
        val numbers = EditorModel.markerNumbers(layers)
        for (layer in layers) {
            if (layer.id == hiddenId) continue
            when (layer) {
                is StrokeLayer -> drawStroke(canvas, layer.points, layer.color, layer.width)
                is TextLayer -> drawText(canvas, layer)
                is MarkerLayer -> drawMarker(canvas, layer, numbers[layer.id] ?: 0)
                is HoleLayer -> drawHole(canvas, layer.polygon, layer.color)
                is PieceLayer -> pieces[layer.key]?.let { drawPiece(canvas, it, layer.x, layer.y, layer.scale) }
                is ArrowLayer -> drawArrow(canvas, layer.x1, layer.y1, layer.x2, layer.y2, layer.color, layer.width)
                is RectLayer -> drawRect(canvas, layer.left, layer.top, layer.right, layer.bottom, layer.color, layer.width)
                is BlurLayer -> if (base != null) drawBlur(canvas, base, layer)
                is CropLayer -> Unit // applied when the image is flattened
            }
        }
    }

    fun drawHole(canvas: Canvas, polygon: List<Pt>, color: Int) {
        if (polygon.size < 3) return
        val path = Path()
        path.moveTo(polygon[0].x, polygon[0].y)
        for (i in 1 until polygon.size) path.lineTo(polygon[i].x, polygon[i].y)
        path.close()
        // No anti-aliasing: the hole must cover the exact pixel mask that was lifted.
        canvas.drawPath(path, Paint().apply { this.color = color; style = Paint.Style.FILL })
    }

    fun drawArrow(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        val length = hypot(x2 - x1, y2 - y1)
        if (length <= 0f) return
        val angle = atan2(y2 - y1, x2 - x1)
        val head = min(width * 4.5f, length * 0.6f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        // The shaft stops inside the head so its round cap does not blunt the tip.
        canvas.drawLine(x1, y1, x2 - cos(angle) * head * 0.8f, y2 - sin(angle) * head * 0.8f, paint)
        val path = Path()
        path.moveTo(x2, y2)
        path.lineTo(x2 - head * cos(angle - HEAD_SPREAD), y2 - head * sin(angle - HEAD_SPREAD))
        path.lineTo(x2 - head * cos(angle + HEAD_SPREAD), y2 - head * sin(angle + HEAD_SPREAD))
        path.close()
        paint.style = Paint.Style.FILL
        canvas.drawPath(path, paint)
    }

    fun drawRect(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, color: Int, width: Float) {
        canvas.drawRect(left, top, right, bottom, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = width
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        })
    }

    // Mosaics are cached: the editor redraws on every frame and a hardware canvas must not be
    // handed a bitmap that is recycled right after the call.
    private val blurCache = LruCache<String, Bitmap>(16)

    /** Pixelates [base] inside the layer's rectangle (annotations drawn earlier are covered too). */
    fun drawBlur(canvas: Canvas, base: Bitmap, layer: BlurLayer) {
        val src = Rect(
            layer.left.roundToInt().coerceIn(0, base.width),
            layer.top.roundToInt().coerceIn(0, base.height),
            layer.right.roundToInt().coerceIn(0, base.width),
            layer.bottom.roundToInt().coerceIn(0, base.height),
        )
        if (src.width() < 1 || src.height() < 1) return
        val block = max(2f, layer.block)
        val cols = max(1, (src.width() / block).roundToInt())
        val rows = max(1, (src.height() / block).roundToInt())
        val key = "${System.identityHashCode(base)}:${src.flattenToString()}:$cols:$rows"
        val mosaic = blurCache.get(key) ?: averaged(base, src, cols, rows).also { blurCache.put(key, it) }
        canvas.drawBitmap(mosaic, null, src, Paint().apply { isFilterBitmap = false }) // hard-edged cells
    }

    /**
     * Shrinks [src] to [cols] x [rows] by halving, so every cell is close to the true average of
     * the pixels it covers. A single bilinear downscale would sample only four pixels per cell and
     * leave text partly legible.
     */
    private fun averaged(base: Bitmap, src: Rect, cols: Int, rows: Int): Bitmap {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        var w = src.width()
        var h = src.height()
        var current = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(current).drawBitmap(base, src, Rect(0, 0, w, h), null)
        while (w > cols || h > rows) {
            val nw = max(cols, (w + 1) / 2)
            val nh = max(rows, (h + 1) / 2)
            val next = Bitmap.createBitmap(nw, nh, Bitmap.Config.ARGB_8888)
            Canvas(next).drawBitmap(current, Rect(0, 0, w, h), Rect(0, 0, nw, nh), paint)
            current.recycle()
            current = next
            w = nw
            h = nh
        }
        return current
    }

    fun drawPiece(canvas: Canvas, bitmap: Bitmap, x: Float, y: Float, scale: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(scale, scale)
        canvas.drawBitmap(bitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
    }

    fun drawStroke(canvas: Canvas, points: List<Pt>, color: Int, width: Float) {
        if (points.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (points.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(points[0].x, points[0].y, width / 2f, paint)
            return
        }
        paint.style = Paint.Style.STROKE
        val path = Path()
        path.moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
            val prev = points[i - 1]
            val cur = points[i]
            path.quadTo(prev.x, prev.y, (prev.x + cur.x) / 2f, (prev.y + cur.y) / 2f)
        }
        path.lineTo(points.last().x, points.last().y)
        canvas.drawPath(path, paint)
    }

    /** Same line breaking as the inline editor (see TextOverlay), so the text does not move when it is confirmed. */
    private fun textLayout(layer: TextLayer): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = layer.color
            textSize = layer.size
            typeface = Typeface.DEFAULT
        }
        val width = if (layer.wrap > 0f) layer.wrap else StaticLayout.getDesiredWidth(layer.text, paint) + 1f
        return StaticLayout.Builder.obtain(layer.text, 0, layer.text.length, paint, ceil(width).toInt().coerceAtLeast(1))
            .setIncludePad(false)
            .setUseLineSpacingFromFallbacks(true)
            .build()
    }

    fun drawText(canvas: Canvas, layer: TextLayer) {
        canvas.save()
        canvas.translate(layer.x, layer.y)
        textLayout(layer).draw(canvas)
        canvas.restore()
    }

    /** Bounding box of a text layer in image space. */
    fun textBounds(layer: TextLayer): Box {
        val layout = textLayout(layer)
        val width = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) }
        return Box(layer.x, layer.y, layer.x + max(width, layer.size), layer.y + layout.height)
    }

    private fun drawMarker(canvas: Canvas, marker: MarkerLayer, number: Int) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = MARKER_COLOR }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = marker.radius * 0.14f
        }
        canvas.drawCircle(marker.x, marker.y, marker.radius, fill)
        canvas.drawCircle(marker.x, marker.y, marker.radius, ring)
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
            textSize = marker.radius * if (number > 9) 0.95f else 1.2f
        }
        val fm = label.fontMetrics
        canvas.drawText(number.toString(), marker.x, marker.y - (fm.ascent + fm.descent) / 2f, label)
    }
}
