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

/** Step-by-step guide: one A4 page per capture with its number, caption, the notes of its numbers and the image. */
object ExportPdf {
    private const val MAX_IMAGE_SIDE = 2000
    private const val MAX_CAPTION_LINES = 8
    private const val MAX_NOTE_LINES = 3

    /** Notes stop here so that the image always keeps more than half of the page. */
    private const val NOTES_LIMIT = PdfLayout.PAGE_H * 0.42f
    private const val BADGE_RADIUS = 6.5f
    private const val NOTE_INDENT = 2 * BADGE_RADIUS + 6f
    private const val MARKER_RED = 0xFFE53935.toInt()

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
            val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.DKGRAY
                textSize = 10.5f
            }
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = MARKER_RED }
            val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textAlign = Paint.Align.CENTER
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

                // The note of each number, next to a badge like the one drawn on the image.
                val notes = item.marks?.numberNotes.orEmpty()
                if (notes.isNotEmpty()) {
                    y -= PdfLayout.GAP / 2f
                    var drawn = 0
                    for ((number, note) in notes) {
                        val layout = StaticLayout.Builder
                            .obtain(note, 0, note.length, notePaint, (contentW - NOTE_INDENT).toInt())
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                            .setMaxLines(MAX_NOTE_LINES)
                            .setEllipsize(android.text.TextUtils.TruncateAt.END)
                            .build()
                        val rowH = maxOf(layout.height.toFloat(), 2 * BADGE_RADIUS)
                        if (y + rowH > NOTES_LIMIT) {
                            // No room for the rest: say how many are missing instead of dropping them in silence.
                            canvas.drawText("+${notes.size - drawn}", PdfLayout.MARGIN, y + 9f, notePaint)
                            y += 13f
                            break
                        }
                        val cx = PdfLayout.MARGIN + BADGE_RADIUS
                        val cy = y + BADGE_RADIUS
                        canvas.drawCircle(cx, cy, BADGE_RADIUS, badgePaint)
                        badgeTextPaint.textSize = if (number > 9) 7f else 8.5f
                        val fm = badgeTextPaint.fontMetrics
                        canvas.drawText(number.toString(), cx, cy - (fm.ascent + fm.descent) / 2f, badgeTextPaint)
                        canvas.save()
                        canvas.translate(PdfLayout.MARGIN + NOTE_INDENT, y + (rowH - layout.height) / 2f)
                        layout.draw(canvas)
                        canvas.restore()
                        y += rowH + 4f
                        drawn++
                    }
                    y += PdfLayout.GAP - 4f
                }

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
