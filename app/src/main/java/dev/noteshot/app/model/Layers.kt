package dev.noteshot.app.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A point in image space (native capture pixels). */
@Serializable
data class Pt(val x: Float, val y: Float)

/** An annotation layer drawn above the base image. All coordinates are in image pixels. */
@Serializable
sealed interface Layer {
    val id: Long
}

@Serializable
@SerialName("stroke")
data class StrokeLayer(
    override val id: Long,
    val points: List<Pt>,
    val color: Int,
    val width: Float,
) : Layer

/**
 * Text box; (x, y) is the top-left corner. [size] is the font size in image pixels and [wrap] the
 * width at which lines break (0 in texts written before 1.1.3, which only break at line feeds).
 */
@Serializable
@SerialName("text")
data class TextLayer(
    override val id: Long,
    val text: String,
    val x: Float,
    val y: Float,
    val color: Int,
    val size: Float,
    val wrap: Float = 0f,
) : Layer

/**
 * Red numbered marker. The number is not stored: it is derived from the layer order. [note] is what
 * the person wrote about that number; it is never drawn on the image, it travels with the export.
 */
@Serializable
@SerialName("marker")
data class MarkerLayer(
    override val id: Long,
    val x: Float,
    val y: Float,
    val radius: Float,
    val note: String = "",
) : Layer

/** Solid-color polygon that covers the hole left by a moved or cut selection. */
@Serializable
@SerialName("hole")
data class HoleLayer(
    override val id: Long,
    val polygon: List<Pt>,
    val color: Int,
) : Layer

/** Bitmap piece (stored as its own PNG, referenced by [key]); (x, y) is the top-left corner. */
@Serializable
@SerialName("piece")
data class PieceLayer(
    override val id: Long,
    val key: String,
    val x: Float,
    val y: Float,
    val scale: Float,
    val w: Int,
    val h: Int,
) : Layer

/** Straight arrow from (x1, y1) to its tip at (x2, y2). */
@Serializable
@SerialName("arrow")
data class ArrowLayer(
    override val id: Long,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val color: Int,
    val width: Float,
) : Layer

/** Outlined rectangle. */
@Serializable
@SerialName("rect")
data class RectLayer(
    override val id: Long,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val color: Int,
    val width: Float,
) : Layer

/** Pixelates the base image inside the rectangle; [block] is the mosaic cell size in image pixels. */
@Serializable
@SerialName("blur")
data class BlurLayer(
    override val id: Long,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val block: Float,
) : Layer

/**
 * Crop of the saved image. It draws nothing; the last one in the list is the one in force,
 * so cropping takes part in undo/redo like any other layer.
 */
@Serializable
@SerialName("crop")
data class CropLayer(
    override val id: Long,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) : Layer

@Serializable
data class CaptureData(
    val id: String,
    val projectId: String,
    val createdAt: Long,
    val width: Int,
    val height: Int,
    val layers: List<Layer> = emptyList(),
    /** Step text shown under the thumbnail and written to the exported guide. */
    val caption: String = "",
    /** Manual position in the project; null until the user reorders (then creation time decides). */
    val order: Long? = null,
)

@Serializable
data class ProjectData(
    val id: String,
    val name: String,
    val createdAt: Long,
    val exportedAt: Long? = null,
)
