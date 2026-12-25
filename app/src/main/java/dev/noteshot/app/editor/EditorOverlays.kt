package dev.noteshot.app.editor

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import dev.noteshot.app.model.Layer
import dev.noteshot.app.model.MarkerLayer
import dev.noteshot.app.model.TextLayer
import kotlin.math.max
import kotlin.math.min

/** Shape being dragged: arrows and rectangles as they will look, blur and crop as a dashed frame. [u] = image px per dp. */
internal fun drawDragPreview(nc: Canvas, vm: EditorViewModel, u: Float) {
    val a = vm.dragA ?: return
    val b = vm.dragB ?: return
    val left = min(a.x, b.x)
    val top = min(a.y, b.y)
    val right = max(a.x, b.x)
    val bottom = max(a.y, b.y)
    when (vm.tool) {
        Tool.Arrow -> LayerRenderer.drawArrow(nc, a.x, a.y, b.x, b.y, vm.color, vm.strokeWidthPx)
        Tool.Rect -> LayerRenderer.drawRect(nc, left, top, right, bottom, vm.color, vm.strokeWidthPx)
        Tool.Blur, Tool.Crop -> drawDashedFrame(nc, left, top, right, bottom, u)
        else -> Unit
    }
}

/** Dashed frame around the text that the text controls act on. */
internal fun drawTextFrame(nc: Canvas, text: TextLayer, u: Float) {
    val b = LayerRenderer.textBounds(text)
    val gap = 4f * u
    drawDashedFrame(nc, b.left - gap, b.top - gap, b.right + gap, b.bottom + gap, u)
}

/**
 * Dot on the numbers that carry a note. Only the number tool shows it: the saved image keeps
 * just the number, and the note travels with the export.
 */
internal fun drawMarkerNoteDots(nc: Canvas, layers: List<Layer>) {
    for (layer in layers) {
        if (layer !is MarkerLayer || layer.note.isBlank()) continue
        val r = layer.radius
        val cx = layer.x + r * 0.74f
        val cy = layer.y - r * 0.74f
        nc.drawCircle(cx, cy, r * 0.36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NOTE_DOT })
        nc.drawCircle(cx, cy, r * 0.36f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = NOTE_DOT_EDGE; strokeWidth = r * 0.1f
        })
    }
}

/** Dashed ring around the number whose note is shown, like the frame of the selected text. */
internal fun drawMarkerRing(nc: Canvas, marker: MarkerLayer, u: Float) {
    val radius = marker.radius + 5f * u
    nc.drawCircle(marker.x, marker.y, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt(); strokeWidth = 3f * u
    })
    nc.drawCircle(marker.x, marker.y, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xFF000000.toInt(); strokeWidth = 1.5f * u
        pathEffect = DashPathEffect(floatArrayOf(6f * u, 6f * u), 0f)
    })
}

// The gold and navy of the app, so the dot reads as part of NoteShot and not of the capture.
private const val NOTE_DOT = 0xFFE2B85C.toInt()
private const val NOTE_DOT_EDGE = 0xFF12161F.toInt()

private fun drawDashedFrame(nc: Canvas, left: Float, top: Float, right: Float, bottom: Float, u: Float) {
    nc.drawRect(left, top, right, bottom, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt(); strokeWidth = 3f * u
    })
    nc.drawRect(left, top, right, bottom, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xFF000000.toInt(); strokeWidth = 1.5f * u
        pathEffect = DashPathEffect(floatArrayOf(6f * u, 6f * u), 0f)
    })
}

/** Darkens what the crop in force leaves out of the saved image. */
internal fun drawCropShade(nc: Canvas, crop: IntArray, imageW: Int, imageH: Int, u: Float) {
    val l = crop[0].toFloat()
    val t = crop[1].toFloat()
    val r = crop[2].toFloat()
    val b = crop[3].toFloat()
    val shade = Paint().apply { color = 0xB3000000.toInt() }
    nc.drawRect(0f, 0f, imageW.toFloat(), t, shade)
    nc.drawRect(0f, b, imageW.toFloat(), imageH.toFloat(), shade)
    nc.drawRect(0f, t, l, b, shade)
    nc.drawRect(r, t, imageW.toFloat(), b, shade)
    nc.drawRect(l, t, r, b, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt(); strokeWidth = 1.5f * u
    })
}
