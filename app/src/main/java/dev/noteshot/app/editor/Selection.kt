package dev.noteshot.app.editor

import android.graphics.Bitmap
import dev.noteshot.app.model.HoleFill
import dev.noteshot.app.model.Pt
import java.util.concurrent.ConcurrentHashMap

enum class SelMode { Lasso, Rect }

/**
 * Current selection. While [floating] is false it only marks a region. After Mover/Duplicar/Pegar
 * it becomes a floating piece ([bitmap] at [x], [y], [scale]). [pendingHole] means the source
 * region must be covered with [holeColor] when the piece is confirmed (Mover only).
 */
data class Sel(
    val polygon: List<Pt>,
    val left: Int,
    val top: Int,
    val w: Int,
    val h: Int,
    val rawPixels: IntArray,
    val mask: BooleanArray,
    val holeColor: Int,
    val transparent: Boolean,
    val bitmap: Bitmap,
    val x: Float,
    val y: Float,
    val scale: Float,
    val floating: Boolean,
    val pendingHole: Boolean,
)

/** In-memory clipboard shared by all captures of the same project. Never persisted. */
object ProjectClipboard {
    private val map = ConcurrentHashMap<String, Bitmap>()
    fun get(projectId: String): Bitmap? = map[projectId]
    fun set(projectId: String, bitmap: Bitmap) {
        map[projectId] = bitmap
    }
}

fun buildPiece(raw: IntArray, mask: BooleanArray, w: Int, h: Int, transparent: Boolean): Bitmap {
    val background = if (transparent) HoleFill.borderBackground(raw, w, h, mask) else null
    return Bitmap.createBitmap(HoleFill.piecePixels(raw, mask, background), w, h, Bitmap.Config.ARGB_8888)
}
