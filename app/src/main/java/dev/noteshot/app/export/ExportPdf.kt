package dev.noteshot.app.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.IOException
import java.io.OutputStream

/** Step-by-step guide: one A4 page per capture with its number, caption and image. */
object ExportPdf {
    private const val MAX_IMAGE_SIDE = 2000
    private const val MAX_CAPTION_LINES = 8

    fun write(out: OutputStream, title: String, items: List<ExportItem>) {
        val doc = PdfDocument()
        try {
            val contentW = PdfLayout.PAGE_W - 2 * PdfLayout.MARGIN
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.GRAY
                textSize = 9f
            }
            val stepPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
            }
            val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
            val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = Color.LTGRAY
                strokeWidth = 0.5f
            }
            items.forEachIndexed { i, item ->
                // Decoded before the page is opened: a page without its image would look like a
                // good export (and the captures could then be deleted), so an unreadable image
                // fails here, while the document can still be closed cleanly.
                val bitmap = decode(item)
                val page = doc.startPage(PdfDocument.PageInfo.Builder(PdfLayout.PAGE_W, PdfLayout.PAGE_H, i + 1).create())
                val canvas = page.canvas
                var y = PdfLayout.MARGIN
                canvas.drawText("$title  ·  ${i + 1}/${items.size}", PdfLayout.MARGIN, y + 7f, titlePaint)
                y += 9f + PdfLayout.GAP

                val caption = item.caption.trim()
                val heading = if (caption.isEmpty()) "${i + 1}" else "${i + 1}. $caption"
                val text = StaticLayout.Builder.obtain(heading, 0, heading.length, stepPaint, contentW.toInt())
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setMaxLines(MAX_CAPTION_LINES)
                    .setEllipsize(android.text.TextUtils.TruncateAt.END)
                    .build()
                canvas.save()
                canvas.translate(PdfLayout.MARGIN, y)
                text.draw(canvas)
                canvas.restore()
                y += text.height + PdfLayout.GAP

                run {
                    val boxH = PdfLayout.PAGE_H - PdfLayout.MARGIN - y
                    val s = PdfLayout.fitScale(bitmap.width, bitmap.height, contentW, boxH)
                    val w = bitmap.width * s
                    val h = bitmap.height * s
                    val left = PdfLayout.MARGIN + (contentW - w) / 2f
                    val dst = RectF(left, y, left + w, y + h)
                    canvas.drawBitmap(bitmap, null, dst, bitmapPaint)
                    canvas.drawRect(dst, framePaint)
                    bitmap.recycle()
                }
                doc.finishPage(page)
            }
            doc.writeTo(out)
            out.flush()
        } finally {
            doc.close()
        }
    }

    private fun decode(item: ExportItem): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(item.file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("unreadable image: ${item.file.name}")
        val options = BitmapFactory.Options().apply {
            inSampleSize = PdfLayout.sampleSize(bounds.outWidth, bounds.outHeight, MAX_IMAGE_SIDE)
        }
        return BitmapFactory.decodeFile(item.file.path, options)
            ?: throw IOException("unreadable image: ${item.file.name}")
    }
}
