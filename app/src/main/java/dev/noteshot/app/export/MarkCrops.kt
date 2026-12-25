package dev.noteshot.app.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File

/** Cuts the enlarged views of the marks out of an exported image, pixel for pixel. */
object MarkCrops {

    /**
     * One PNG per box, in the same order; null for a box that falls outside [file]. The cuts come
     * from the saved image, so hidden areas stay hidden in them. An unreadable image gives no cuts.
     */
    fun pngs(file: File, boxes: List<PxBox>): List<ByteArray?> {
        val image = BitmapFactory.decodeFile(file.path) ?: return emptyList()
        try {
            return boxes.map { box ->
                val left = box.left.coerceIn(0, image.width)
                val top = box.top.coerceIn(0, image.height)
                val right = box.right.coerceIn(0, image.width)
                val bottom = box.bottom.coerceIn(0, image.height)
                if (right - left < 1 || bottom - top < 1) return@map null
                runCatching {
                    val cut = Bitmap.createBitmap(image, left, top, right - left, bottom - top)
                    try {
                        ByteArrayOutputStream().also { cut.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                    } finally {
                        if (cut !== image) cut.recycle()
                    }
                }.getOrNull()
            }
        } finally {
            image.recycle()
        }
    }
}
