package dev.noteshot.app.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.capture.CaptureBridge
import dev.noteshot.app.model.ArrowLayer
import dev.noteshot.app.model.BlurLayer
import dev.noteshot.app.model.Box
import dev.noteshot.app.model.CaptureData
import dev.noteshot.app.model.CropLayer
import dev.noteshot.app.model.RectLayer
import dev.noteshot.app.model.Shapes
import dev.noteshot.app.model.EditorModel
import dev.noteshot.app.model.HitTest
import dev.noteshot.app.model.Layer
import dev.noteshot.app.model.MarkerLayer
import dev.noteshot.app.model.Pt
import dev.noteshot.app.model.StrokeLayer
import dev.noteshot.app.model.TextFit
import dev.noteshot.app.model.TextLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.noteshot.app.model.HoleFill
import dev.noteshot.app.model.HoleLayer
import dev.noteshot.app.model.PieceLayer
import dev.noteshot.app.model.PolygonMask
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class Tool { Pen, Arrow, Rect, Text, Number, Blur, Crop, Select, Erase }

/**
 * Text box being edited inline. [id] is null while it is a brand-new box. (x, y) is where the user
 * put it; [EditorViewModel.placed] gives where it is drawn so that it stays whole inside the image.
 */
data class TextEdit(
    val id: Long?,
    val x: Float,
    val y: Float,
    val text: String,
    val color: Int,
    val size: Float,
    val wrap: Float,
)

/**
 * Holds all editor state so it survives rotation. Unsaved layers are also written to a draft
 * file in [persistDraft] (called from onStop) so an open capture survives process death.
 * Never logs image data or text.
 */
class EditorViewModel(
    private val app: NoteShotApp,
    val projectId: String,
    val captureId: String,
    private val isNew: Boolean,
) : ViewModel() {

    private val repo get() = app.repo
    private var model = EditorModel()
    private var captureData: CaptureData? = null

    /** Image pixels per "dp-equivalent" (image width / 360). Widths and sizes scale with it. */
    private var unit = 1f

    var base by mutableStateOf<Bitmap?>(null); private set
    var loadFailed by mutableStateOf(false); private set
    var layers by mutableStateOf<List<Layer>>(emptyList()); private set
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    var dirty by mutableStateOf(false); private set
    var saving by mutableStateOf(false); private set

    /** Incremented each time a save fails (e.g. disk full), so the screen can tell the user. */
    var saveFailed by mutableIntStateOf(0); private set

    var tool by mutableStateOf(Tool.Pen); private set
    var color by mutableIntStateOf(DEFAULT_COLOR); private set
    var widthDp by mutableFloatStateOf(4f); private set

    /** Stroke width of new shapes in image pixels. */
    val strokeWidthPx: Float get() = widthDp * unit

    /** Crop in force as `[left, top, right, bottom]` image pixels, or null. */
    var crop by mutableStateOf<IntArray?>(null); private set

    // Drag in progress for the arrow, rectangle, blur and crop tools.
    var dragA: Pt? = null; private set
    var dragB: Pt? = null; private set
    var dragVersion by mutableIntStateOf(0); private set

    var textEdit by mutableStateOf<TextEdit?>(null); private set
    var textSession by mutableIntStateOf(0); private set

    /** Text that the size, color and delete controls act on when none is being written. */
    var selectedText by mutableStateOf<Long?>(null); private set

    /** Number whose note the number tool shows: the last one placed or tapped. */
    var selectedMarker by mutableStateOf<Long?>(null); private set

    /** Set when a number is tapped, so the screen moves the keyboard focus to its note once. */
    var markerNoteFocus by mutableStateOf(false); private set

    /** Step text of the capture as it reads in the editor; stored with the layers on save. */
    var caption by mutableStateOf(""); private set
    private var savedCaption = ""

    /** Size for new texts, or that of the text being edited or selected, in "dp-equivalents". */
    var textSize by mutableFloatStateOf(DEFAULT_TEXT_SIZE); private set

    /** Text as it was when the size control was grabbed. */
    private var resizeFrom: TextLayer? = null

    /** Tool to go back to when the eraser is switched off. */
    private var toolBeforeErase = Tool.Pen

    // Stroke being drawn (kept outside Compose state for speed; liveVersion triggers redraws).
    val livePoints = ArrayList<Pt>()
    var liveColor = color; private set
    var liveWidth = 0f; private set
    var liveVersion by mutableIntStateOf(0); private set
    private var strokeActive = false

    // Selection tool state.
    val pieceCache = ConcurrentHashMap<String, Bitmap>()
    private val writtenPieceKeys = ConcurrentHashMap.newKeySet<String>()

    /** Last write or removal of the draft; saving and leaving wait for it so it cannot come back. */
    private var draftJob: Job? = null
    private var draftOnDisk = false
    private var discarded = false
    var selMode by mutableStateOf(SelMode.Lasso); private set
    var selTransparent by mutableStateOf(false); private set
    var sel by mutableStateOf<Sel?>(null); private set
    val selLive = ArrayList<Pt>()
    var selLiveVersion by mutableIntStateOf(0); private set
    var clipboardHasContent by mutableStateOf(ProjectClipboard.get(projectId) != null); private set

    init {
        viewModelScope.launch(Dispatchers.IO) { load() }
    }

    private suspend fun load() {
        val pending = CaptureBridge.takePending(captureId)
        var data = pending?.data
        var bitmap = pending?.bitmap
        if (bitmap == null) {
            CaptureBridge.writeJobs[captureId]?.join()
            bitmap = repo.loadBase(projectId, captureId)
            data = repo.loadCapture(projectId, captureId)
        }
        if (bitmap == null || data == null) {
            withContext(Dispatchers.Main) { loadFailed = true }
            return
        }
        val draft = repo.readDraft(projectId, captureId)
        for (layer in (draft?.layers ?: data.layers)) {
            if (layer is PieceLayer) repo.loadPiece(projectId, captureId, layer.key)?.let {
                pieceCache[layer.key] = it
                writtenPieceKeys.add(layer.key)
            }
        }
        withContext(Dispatchers.Main) {
            captureData = data
            unit = data.width / 360f
            model = EditorModel(initial = draft?.layers ?: data.layers, saved = data.layers)
            savedCaption = data.caption
            caption = draft?.caption ?: data.caption
            draftOnDisk = draft != null
            base = bitmap
            sync()
        }
    }

    private fun sync() {
        layers = model.layers
        canUndo = model.canUndo
        canRedo = model.canRedo
        dirty = model.isDirty || captionChanged
        crop = base?.let { Shapes.crop(model.layers, it.width, it.height) }
        if (layers.none { it is TextLayer && it.id == selectedText }) selectedText = null
        if (layers.none { it is MarkerLayer && it.id == selectedMarker }) selectedMarker = null
    }

    // ---- tool / style ----

    fun selectTool(newTool: Tool) {
        commitText()
        endMarkerNote()
        if (newTool != Tool.Select) commitFloating()
        dragCancel()
        selectedText = null
        selectedMarker = null
        markerNoteFocus = false
        tool = newTool
    }

    fun toggleErase() {
        if (tool == Tool.Erase) {
            selectTool(toolBeforeErase)
        } else {
            toolBeforeErase = tool
            selectTool(Tool.Erase)
        }
    }

    fun selectColor(newColor: Int) {
        color = newColor
        if (tool != Tool.Text) return
        if (textEdit != null) {
            textEdit = textEdit?.copy(color = newColor)
        } else {
            selectedLayer()?.let { model.replace(it.copy(color = newColor)) }
            sync()
        }
    }

    fun setWidth(newWidthDp: Float) {
        widthDp = newWidthDp
    }

    // ---- pen ----

    fun strokeStart(p: Pt) {
        commitText()
        livePoints.clear()
        livePoints.add(p)
        liveColor = color
        liveWidth = widthDp * unit
        strokeActive = true
        liveVersion++
    }

    fun strokeMove(p: Pt) {
        if (!strokeActive) return
        val last = livePoints.last()
        if (hypot(p.x - last.x, p.y - last.y) < unit * 0.5f) return
        livePoints.add(p)
        liveVersion++
    }

    fun strokeEnd() {
        if (!strokeActive) return
        strokeActive = false
        if (livePoints.isNotEmpty()) {
            model.add(StrokeLayer(model.nextId(), livePoints.toList(), liveColor, liveWidth))
        }
        livePoints.clear()
        liveVersion++
        sync()
    }

    fun strokeCancel() {
        strokeActive = false
        livePoints.clear()
        liveVersion++
    }

    // ---- arrow / rectangle / blur / crop ----

    fun dragStart(p: Pt) {
        commitText()
        dragA = p
        dragB = p
        dragVersion++
    }

    fun dragMove(p: Pt) {
        if (dragA == null) return
        dragB = p
        dragVersion++
    }

    fun dragCancel() {
        if (dragA == null) return
        dragA = null
        dragB = null
        dragVersion++
    }

    fun dragEnd() {
        val a = dragA
        val b = dragB
        dragA = null
        dragB = null
        dragVersion++
        val image = base
        if (a == null || b == null || image == null) return
        val id = model.nextId()
        when (tool) {
            Tool.Arrow ->
                if (hypot(b.x - a.x, b.y - a.y) >= 8f * unit) {
                    model.add(ArrowLayer(id, a.x, a.y, b.x, b.y, color, strokeWidthPx))
                }
            Tool.Rect -> Shapes.box(a, b, image.width, image.height, 6f * unit)?.let {
                model.add(RectLayer(id, it.left, it.top, it.right, it.bottom, color, strokeWidthPx))
            }
            Tool.Blur -> Shapes.box(a, b, image.width, image.height, 6f * unit)?.let {
                model.add(BlurLayer(id, it.left, it.top, it.right, it.bottom, BLUR_BLOCK_DP * unit))
            }
            Tool.Crop -> Shapes.box(a, b, image.width, image.height, 24f * unit)?.let {
                model.add(CropLayer(id, it.left, it.top, it.right, it.bottom))
            }
            else -> Unit
        }
        sync()
    }

    fun clearCrop() {
        model.removeIf { it is CropLayer }
        sync()
    }

    // ---- number ----

    /** A new number. It is left selected, so its note can be written right away, but nothing asks for it. */
    fun placeMarker(p: Pt) {
        commitText()
        val id = model.nextId()
        model.add(MarkerLayer(id, p.x, p.y, MARKER_RADIUS_DP * unit))
        selectedMarker = id
        sync()
    }

    fun hitTestMarker(p: Pt): MarkerLayer? =
        HitTest.mark(layers.filterIsInstance<MarkerLayer>(), p, 6f * unit, LayerRenderer::textBounds) as? MarkerLayer

    /** The number whose note is shown, or null. */
    val selectedMarkerLayer: MarkerLayer? get() = layers.firstOrNull { it.id == selectedMarker } as? MarkerLayer

    fun markerNumber(id: Long): Int = model.markerNumber(id) ?: 0

    /** Tapping a number: its note is shown and takes the keyboard. */
    fun selectMarker(id: Long) {
        commitText()
        endMarkerNote()
        selectedMarker = id
        markerNoteFocus = true
    }

    fun markerNoteFocusTaken() {
        markerNoteFocus = false
    }

    /** Writes the note of the selected number as it is typed; [endMarkerNote] makes it one action. */
    fun updateMarkerNote(text: String) {
        val marker = model.layers.firstOrNull { it.id == selectedMarker } as? MarkerLayer ?: return
        model.previewReplace(marker.copy(note = text.take(NOTE_MAX)))
        sync()
    }

    fun endMarkerNote() {
        model.commitPreview()
        sync()
    }

    /** Removes the selected number (and its note); the ones after it are renumbered. */
    fun deleteMarker() {
        val id = selectedMarker ?: return
        selectedMarker = null
        model.remove(id)
        sync()
    }

    // ---- caption ----

    private val captionChanged: Boolean get() = caption.trim() != savedCaption

    fun updateCaption(text: String) {
        caption = text.take(NOTE_MAX)
        dirty = model.isDirty || captionChanged
    }

    // ---- text ----

    private val textMargin: Float get() = 6f * unit

    /** Part of the image that is saved: the crop in force or all of it. */
    private fun savedArea(): Box {
        val c = crop
        val image = base
        return when {
            c != null -> Box(c[0].toFloat(), c[1].toFloat(), c[2].toFloat(), c[3].toFloat())
            image != null -> Box(0f, 0f, image.width.toFloat(), image.height.toFloat())
            else -> Box(0f, 0f, 1f, 1f)
        }
    }

    /** [layer] moved the least needed to be whole inside the saved image. */
    private fun fitted(layer: TextLayer): TextLayer {
        val b = LayerRenderer.textBounds(layer)
        val p = TextFit.place(layer.x, layer.y, b.width, b.height, savedArea(), textMargin)
        return layer.copy(x = p.x, y = p.y)
    }

    /** The box being edited as it will be saved. */
    fun placed(edit: TextEdit): TextLayer =
        fitted(TextLayer(edit.id ?: 0L, edit.text, edit.x, edit.y, edit.color, edit.size, edit.wrap))

    private fun selectedLayer(): TextLayer? = model.layers.firstOrNull { it.id == selectedText } as? TextLayer

    fun hitTestText(p: Pt): TextLayer? =
        HitTest.mark(layers.filterIsInstance<TextLayer>(), p, 8f * unit, LayerRenderer::textBounds) as? TextLayer

    fun beginTextNew(p: Pt) {
        commitText()
        selectedText = null
        val wrap = TextFit.wrapWidth(p.x, savedArea(), textMargin)
        textEdit = TextEdit(null, p.x, p.y, "", color, textSize * unit, wrap)
        textSession++
    }

    fun beginTextEdit(id: Long) {
        commitText()
        val layer = model.layers.firstOrNull { it.id == id } as? TextLayer ?: return
        selectText(layer)
        val wrap = TextFit.wrapWidth(layer.x, savedArea(), textMargin, layer.wrap)
        textEdit = TextEdit(layer.id, layer.x, layer.y, layer.text, layer.color, layer.size, wrap)
        textSession++
        sync()
    }

    fun selectText(layer: TextLayer) {
        selectedText = layer.id
        textSize = (layer.size / unit).coerceIn(MIN_TEXT_SIZE, MAX_TEXT_SIZE)
        color = layer.color
    }

    /**
     * Resizes the text being edited or selected as the control moves; [endTextSize] makes it one
     * action. The box grows with the letters, so lines keep their breaks while they fit the image.
     */
    fun changeTextSize(newSize: Float) {
        textSize = newSize
        val size = newSize * unit
        val edit = textEdit
        val layer = edit?.let(::placed) ?: selectedLayer() ?: return
        val from = resizeFrom ?: layer.also { resizeFrom = it }
        val wrap = TextFit.wrapWidth(from.x, savedArea(), textMargin, from.wrap * size / from.size)
        if (edit != null) {
            textEdit = edit.copy(size = size, wrap = wrap)
        } else {
            model.previewReplace(fitted(from.copy(size = size, wrap = wrap)))
            sync()
        }
    }

    fun endTextSize() {
        resizeFrom = null
        model.commitPreview()
        sync()
    }

    /** Deletes the text being edited or selected. */
    fun deleteText() {
        val id = textEdit?.id ?: selectedText
        textEdit = null
        selectedText = null
        if (id != null) model.remove(id)
        sync()
    }

    fun updateText(text: String) {
        textEdit = textEdit?.copy(text = text)
    }

    fun commitText() {
        val edit = textEdit ?: return
        textEdit = null
        val layer = placed(edit.copy(text = edit.text.trimEnd()))
        when {
            layer.text.isBlank() -> edit.id?.let(model::remove)
            edit.id == null -> {
                val id = model.nextId()
                model.add(layer.copy(id = id))
                selectedText = id
            }
            else -> model.replace(layer)
        }
        sync()
    }

    /** Moves a text box towards (x, y); it stops at the edges of the saved image. */
    fun moveText(id: Long, x: Float, y: Float) {
        val layer = model.layers.firstOrNull { it.id == id } as? TextLayer ?: return
        model.previewReplace(fitted(layer.copy(x = x, y = y)))
        sync()
    }

    fun endMove() {
        model.commitPreview()
        sync()
    }

    // ---- eraser ----

    val canErase: Boolean get() = layers.any { it !is CropLayer }

    /** Removes the text, stroke, arrow, frame or number under the finger. [eraseEnd] makes the pass one action. */
    fun eraseAt(p: Pt, slop: Float): Boolean = erase(HitTest.mark(model.layers, p, slop, LayerRenderer::textBounds))

    /** Removes the hidden area or moved piece under a tap. */
    fun eraseRegionAt(p: Pt): Boolean = erase(HitTest.region(model.layers, p))

    private fun erase(layer: Layer?): Boolean {
        if (layer == null) return false
        model.previewRemove(layer.id)
        sync()
        return true
    }

    fun eraseEnd() {
        model.commitPreview()
        sync()
    }

    fun eraseCancel() {
        model.cancelPreview()
        sync()
    }

    // ---- history ----

    fun undo() {
        commitText()
        sel = null // a floating piece that was not confirmed is simply dropped
        model.undo()
        sync()
    }

    fun redo() {
        commitText()
        sel = null
        model.redo()
        sync()
    }

    // ---- selection ----

    fun chooseSelMode(mode: SelMode) {
        selMode = mode
    }

    fun selStart(p: Pt) {
        sel = null
        selLive.clear()
        selLive.add(p)
        selLiveVersion++
    }

    fun selMove(p: Pt) {
        if (selLive.isEmpty()) return
        if (selMode == SelMode.Rect) {
            if (selLive.size > 1) selLive[1] = p else selLive.add(p)
        } else {
            val last = selLive.last()
            if (hypot(p.x - last.x, p.y - last.y) < unit * 0.5f) return
            selLive.add(p)
        }
        selLiveVersion++
    }

    fun selCancel() {
        selLive.clear()
        selLiveVersion++
    }

    fun selEnd() {
        val pts = selLive.toList()
        selLive.clear()
        selLiveVersion++
        val polygon = if (selMode == SelMode.Rect) {
            if (pts.size < 2) return
            val a = pts.first(); val b = pts.last()
            listOf(Pt(a.x, a.y), Pt(b.x, a.y), Pt(b.x, b.y), Pt(a.x, b.y))
        } else pts
        if (polygon.size >= 3) makeSelection(polygon)
    }

    /** Lifts the pixels under [polygon] (from base + current layers) into a selection. */
    private fun makeSelection(polygon: List<Pt>) {
        val b = base ?: return
        val snapshot = model.layers
        val transparent = selTransparent
        viewModelScope.launch(Dispatchers.Default) {
            val minX = floor(polygon.minOf { it.x }).toInt().coerceIn(0, b.width)
            val maxX = ceil(polygon.maxOf { it.x }).toInt().coerceIn(0, b.width)
            val minY = floor(polygon.minOf { it.y }).toInt().coerceIn(0, b.height)
            val maxY = ceil(polygon.maxOf { it.y }).toInt().coerceIn(0, b.height)
            val bw = maxX - minX
            val bh = maxY - minY
            if (bw < 4 || bh < 4) return@launch

            // Region = bounding box plus the 4 px ring, composited from base + layers.
            val r = HoleFill.RING_WIDTH
            val rl = max(0, minX - r); val rt = max(0, minY - r)
            val rr = min(b.width, maxX + r); val rb = min(b.height, maxY + r)
            val rw = rr - rl; val rh = rb - rt
            val region = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(region)
            canvas.translate(-rl.toFloat(), -rt.toFloat())
            canvas.drawBitmap(b, 0f, 0f, null)
            LayerRenderer.draw(canvas, snapshot, null, pieceCache, b)
            val pixels = IntArray(rw * rh)
            region.getPixels(pixels, 0, rw, 0, 0, rw, rh)
            region.recycle()

            val fullMask = PolygonMask.rasterize(polygon, rl, rt, rw, rh)
            val holeColor = HoleFill.ringColor(pixels, rw, rh, fullMask) ?: 0xFF000000.toInt()
            val raw = IntArray(bw * bh)
            val mask = BooleanArray(bw * bh)
            for (y in 0 until bh) for (x in 0 until bw) {
                val si = (minY - rt + y) * rw + (minX - rl + x)
                raw[y * bw + x] = pixels[si]
                mask[y * bw + x] = fullMask[si]
            }
            if (mask.none { it }) return@launch
            val selection = Sel(
                polygon, minX, minY, bw, bh, raw, mask, holeColor, transparent,
                buildPiece(raw, mask, bw, bh, transparent),
                minX.toFloat(), minY.toFloat(), 1f, floating = false, pendingHole = false,
            )
            withContext(Dispatchers.Main) { sel = selection }
        }
    }

    fun selLift() {
        val s = sel ?: return
        if (!s.floating) sel = s.copy(floating = true, pendingHole = true)
    }

    fun selDuplicate() {
        val s = sel ?: return
        if (s.floating) commitFloating()
        val offset = 16f * unit
        sel = s.copy(floating = true, pendingHole = false, x = s.x + offset, y = s.y + offset)
    }

    fun selCut() {
        val s = sel ?: return
        ProjectClipboard.set(projectId, s.bitmap)
        clipboardHasContent = true
        removeSelection(s)
    }

    fun selDelete() {
        removeSelection(sel ?: return)
    }

    private fun removeSelection(s: Sel) {
        sel = null
        if (!s.floating || s.pendingHole) {
            model.add(HoleLayer(model.nextId(), s.polygon, s.holeColor))
            sync()
        }
    }

    fun selPaste() {
        val bitmap = ProjectClipboard.get(projectId) ?: return
        val target = base ?: return
        commitFloating()
        val w = bitmap.width
        val h = bitmap.height
        val raw = IntArray(w * h)
        bitmap.getPixels(raw, 0, w, 0, 0, w, h)
        val mask = BooleanArray(w * h) { (raw[it] ushr 24) != 0 }
        val x = max(0f, (target.width - w) / 2f)
        val y = max(0f, (target.height - h) / 2f)
        sel = Sel(
            listOf(Pt(x, y), Pt(x + w, y), Pt(x + w, y + h), Pt(x, y + h)),
            x.toInt(), y.toInt(), w, h, raw, mask, 0, false, bitmap, x, y, 1f,
            floating = true, pendingHole = false,
        )
    }

    fun chooseTransparent(on: Boolean) {
        selTransparent = on
        val s = sel ?: return
        sel = s.copy(transparent = on, bitmap = buildPiece(s.rawPixels, s.mask, s.w, s.h, on))
    }

    fun selMoveBy(dx: Float, dy: Float) {
        val s = sel ?: return
        sel = s.copy(x = s.x + dx, y = s.y + dy)
    }

    /** Index of the corner handle near [p] (0 TL, 1 TR, 2 BL, 3 BR) or -1. */
    fun hitHandle(p: Pt, radius: Float): Int {
        val s = sel ?: return -1
        val x1 = s.x + s.w * s.scale
        val y1 = s.y + s.h * s.scale
        val corners = listOf(Pt(s.x, s.y), Pt(x1, s.y), Pt(s.x, y1), Pt(x1, y1))
        return corners.indexOfFirst { hypot(it.x - p.x, it.y - p.y) <= radius }
    }

    fun hitPiece(p: Pt): Boolean {
        val s = sel ?: return false
        return p.x >= s.x && p.x <= s.x + s.w * s.scale && p.y >= s.y && p.y <= s.y + s.h * s.scale
    }

    /** Uniform scale driven by dragging a corner; the opposite corner stays fixed. */
    fun selScaleCorner(corner: Int, p: Pt) {
        val s = sel ?: return
        val pw = s.w * s.scale
        val ph = s.h * s.scale
        val left = corner == 0 || corner == 2
        val top = corner == 0 || corner == 1
        val ox = if (left) s.x + pw else s.x
        val oy = if (top) s.y + ph else s.y
        val dx = if (left) -1f else 1f
        val dy = if (top) -1f else 1f
        val ns = (((p.x - ox) * dx * s.w + (p.y - oy) * dy * s.h) / (s.w * s.w + s.h * s.h.toFloat()))
            .coerceIn(0.1f, 10f)
        sel = s.copy(
            x = if (left) ox - s.w * ns else ox,
            y = if (top) oy - s.h * ns else oy,
            scale = ns,
        )
    }

    /** Confirmar: a floating piece becomes a layer (plus hole when moved); a plain selection just ends. */
    fun commitFloating() {
        val s = sel ?: return
        sel = null
        if (!s.floating) return
        val key = UUID.randomUUID().toString()
        pieceCache[key] = s.bitmap
        var id = model.nextId()
        val added = ArrayList<dev.noteshot.app.model.Layer>()
        if (s.pendingHole) added.add(HoleLayer(id++, s.polygon, s.holeColor))
        added.add(PieceLayer(id, key, s.x, s.y, s.scale, s.w, s.h))
        model.addAll(added)
        sync()
    }

    private fun writePieces(layersSnapshot: List<dev.noteshot.app.model.Layer>) {
        for (layer in layersSnapshot) {
            if (layer is PieceLayer && writtenPieceKeys.add(layer.key)) {
                val bmp = pieceCache[layer.key] ?: continue
                repo.writePiece(projectId, captureId, layer.key, bmp)
            }
        }
    }

    // ---- save / discard ----

    /** Flattens base + layers into one PNG at native resolution, stores it, then calls [onDone]. */
    fun save(onDone: () -> Unit) {
        if (saving) return
        commitText()
        commitFloating()
        val source = base ?: return
        val data = captureData ?: return
        val snapshot = model.layers
        val newCaption = caption.trim().takeIf { captionChanged }
        saving = true
        val pendingDraft = draftJob
        viewModelScope.launch(Dispatchers.IO) {
            pendingDraft?.join()
            CaptureBridge.writeJobs[captureId]?.join()
            val updated = runCatching {
                // The background write of a new capture may have failed; the base must exist to re-edit.
                if (!repo.hasBase(projectId, captureId)) repo.writeBase(projectId, captureId, source)
                val flat = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(flat)
                canvas.drawBitmap(source, 0f, 0f, null)
                LayerRenderer.draw(canvas, snapshot, null, pieceCache, source)
                val c = Shapes.crop(snapshot, source.width, source.height)
                val out = if (c == null) flat else Bitmap.createBitmap(flat, c[0], c[1], c[2] - c[0], c[3] - c[1])
                repo.saveFlattened(projectId, captureId, out)
                if (out !== flat) out.recycle()
                flat.recycle()
                writePieces(snapshot)
                repo.prunePieces(projectId, captureId, snapshot.filterIsInstance<PieceLayer>().map { it.key }.toSet())
                repo.saveLayers(projectId, captureId, data, snapshot, newCaption)
            }.getOrNull()
            if (updated != null) runCatching { repo.clearDraft(projectId, captureId) }
            withContext(Dispatchers.Main) {
                saving = false
                if (updated == null) {
                    saveFailed++
                } else {
                    captureData = updated
                    savedCaption = updated.caption
                    // Unless it was edited again while saving, the field now reads what is stored.
                    if (newCaption == null || caption.trim() == newCaption) caption = updated.caption
                    draftOnDisk = false
                    model.markSaved(snapshot)
                    sync()
                    onDone()
                }
            }
        }
    }

    /**
     * Leaves without saving. A new capture nobody worked on is removed from the project; one that
     * was saved meanwhile (from the project grid, or before Android brought this editor back) stays.
     */
    fun discard(onDone: () -> Unit) {
        if (saving || discarded) return
        discarded = true
        val pendingDraft = draftJob
        viewModelScope.launch(Dispatchers.IO) {
            pendingDraft?.join()
            CaptureBridge.writeJobs[captureId]?.join()
            repo.clearDraft(projectId, captureId)
            if (isNew && repo.isUntouched(projectId, captureId)) repo.deleteCapture(projectId, captureId)
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    /** Writes unsaved layers and the caption so they survive process death. Called from onStop. */
    fun persistDraft() {
        if (base == null || saving || discarded) return
        commitText()
        commitFloating()
        val previous = draftJob
        if (!model.isDirty && !captionChanged) {
            // Everything was undone: the draft written before would bring it back.
            if (draftOnDisk) {
                draftOnDisk = false
                draftJob = app.appScope.launch {
                    previous?.join()
                    repo.clearDraft(projectId, captureId)
                }
            }
            return
        }
        draftOnDisk = true
        val snapshot = model.layers
        val draftCaption = caption.takeIf { captionChanged }
        draftJob = app.appScope.launch {
            previous?.join()
            runCatching {
                writePieces(snapshot)
                repo.writeDraft(projectId, captureId, snapshot, draftCaption)
            }
        }
    }

    companion object {
        const val DEFAULT_COLOR = 0xFFE53935.toInt()
        const val MIN_TEXT_SIZE = 10f

        /** Longest caption or note of a number, as in the caption dialog of the project. */
        const val NOTE_MAX = 300
        const val MAX_TEXT_SIZE = 64f
        private const val DEFAULT_TEXT_SIZE = 22f
        private const val MARKER_RADIUS_DP = 11f
        private const val BLUR_BLOCK_DP = 10f
    }
}
