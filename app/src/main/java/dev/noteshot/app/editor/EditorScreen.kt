package dev.noteshot.app.editor

import android.graphics.Paint
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.model.Pt
import dev.noteshot.app.model.TextLayer
import dev.noteshot.app.model.Viewport
import dev.noteshot.app.ui.Haptics
import kotlin.math.min

/**
 * Maps between view coordinates and image pixels. Starts fitted to the view; pinch changes [zoom]
 * and the offsets. Values are observable state, so drawing and gestures always read the current ones.
 */
@Stable
internal class Fit(private val viewW: Int, private val viewH: Int, private val imgW: Int, private val imgH: Int) {
    private val fitScale = min(viewW / imgW.toFloat(), viewH / imgH.toFloat())
    var zoom by mutableFloatStateOf(1f); private set
    var ox by mutableFloatStateOf((viewW - imgW * fitScale) / 2f); private set
    private var baseOy by mutableFloatStateOf((viewH - imgH * fitScale) / 2f)

    /** View pixels the image is raised so that the text being written stays above the keyboard. */
    var lift by mutableFloatStateOf(0f); private set
    val oy: Float get() = baseOy - lift
    val s: Float get() = fitScale * zoom

    fun toImage(p: Offset) = Pt((p.x - ox) / s, (p.y - oy) / s)

    fun transform(centroid: Offset, pan: Offset, factor: Float) {
        val z = (zoom * factor).coerceIn(1f, Viewport.MAX_ZOOM)
        val k = z / zoom
        val nx = Viewport.zoomAbout(ox, centroid.x, k) + pan.x
        val ny = Viewport.zoomAbout(baseOy, centroid.y + lift, k) + pan.y
        zoom = z
        ox = Viewport.clampOffset(nx, viewW.toFloat(), imgW * fitScale * z)
        baseOy = Viewport.clampOffset(ny, viewH.toFloat(), imgH * fitScale * z)
    }

    /** Raises the image just enough for [bottom] (image pixels) to fit in [visibleH]; null lowers it again. */
    fun reveal(bottom: Float?, visibleH: Int, gap: Float) {
        lift = if (bottom == null) 0f else (baseOy + bottom * s + gap - visibleH).coerceAtLeast(0f)
    }

    fun reset() = transform(Offset.Zero, Offset.Zero, 1f / zoom)
}

const val CANVAS_TAG = "editor_canvas"

private val PALETTE = listOf(
    0xFFE53935.toInt() to R.string.color_red,
    0xFFFDD835.toInt() to R.string.color_yellow,
    0xFF43A047.toInt() to R.string.color_green,
    0xFF1E88E5.toInt() to R.string.color_blue,
    0xFF212121.toInt() to R.string.color_black,
    0xFFFFFFFF.toInt() to R.string.color_white,
)

private val PEN_WIDTHS = listOf(
    2f to R.string.width_thin,
    4f to R.string.width_medium,
    8f to R.string.width_thick,
)

@Composable
fun EditorScreen(vm: EditorViewModel, onExit: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = (context.applicationContext as NoteShotApp).prefs.settings.collectAsState().value.hapticsEnabled
    var confirmDiscard by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    var captionFocused by remember { mutableStateOf(false) }

    val requestClose: () -> Unit = {
        if (!vm.saving) {
            vm.commitText()
            if (vm.dirty) confirmDiscard = true else vm.discard(onExit)
        }
    }
    BackHandler { requestClose() }

    LaunchedEffect(vm.loadFailed) {
        if (vm.loadFailed) {
            Toast.makeText(context, R.string.editor_load_failed, Toast.LENGTH_SHORT).show()
            onExit()
        }
    }

    LaunchedEffect(vm.saveFailed) {
        if (vm.saveFailed > 0) Toast.makeText(context, R.string.editor_save_failed, Toast.LENGTH_LONG).show()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        val writing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        Column(Modifier.fillMaxSize().imePadding()) {
            TopBar(
                vm = vm,
                haptics = haptics,
                onClose = requestClose,
                onSave = {
                    Haptics.confirm(view, haptics)
                    vm.save(onSaved)
                },
            )
            CaptionStrip(vm) { captionFocused = it }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // Touching the image ends the writing of the caption, whatever the tool does next.
                CanvasArea(vm, haptics, writing) { if (captionFocused) focusManager.clearFocus() }
            }
            ToolOptions(vm, haptics)
            if (!writing) ToolBar(vm, haptics)
        }
        // Whatever were drawn while the image is being written would be left out of it.
        if (vm.saving) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.editor_discard_title)) },
            text = { Text(stringResource(R.string.editor_discard_message)) },
            confirmButton = {
                TextButton(onClick = {
                    Haptics.reject(view, haptics)
                    confirmDiscard = false
                    vm.discard(onExit)
                }) {
                    Text(stringResource(R.string.editor_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) {
                    Text(stringResource(R.string.editor_keep_editing))
                }
            },
        )
    }
}

@Composable
private fun TopBar(vm: EditorViewModel, haptics: Boolean, onClose: () -> Unit, onSave: () -> Unit) {
    val view = LocalView.current
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.editor_close))
        }
        IconButton(onClick = { Haptics.tick(view, haptics); vm.undo() }, enabled = vm.canUndo) {
            Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.editor_undo))
        }
        IconButton(onClick = { Haptics.tick(view, haptics); vm.redo() }, enabled = vm.canRedo) {
            Icon(painterResource(R.drawable.ic_redo), stringResource(R.string.editor_redo))
        }
        FilterChip(
            selected = vm.tool == Tool.Erase,
            onClick = {
                Haptics.tick(view, haptics)
                vm.toggleErase()
            },
            enabled = vm.canErase || vm.tool == Tool.Erase,
            label = { Text(stringResource(R.string.tool_erase)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_ink_eraser), null, Modifier.size(18.dp)) },
        )
        Spacer(Modifier.weight(1f))
        Button(onClick = onSave, enabled = vm.base != null && !vm.saving, modifier = Modifier.padding(end = 8.dp)) {
            Text(stringResource(if (vm.saving) R.string.editor_saving else R.string.editor_save))
        }
    }
}

@Composable
private fun CanvasArea(vm: EditorViewModel, haptics: Boolean, writing: Boolean, onTouch: () -> Unit) {
    val view = LocalView.current
    val touched by rememberUpdatedState(onTouch)
    // With the keyboard open the area shrinks, but the image keeps the scale it had without it.
    var visible by remember { mutableStateOf(IntSize.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    if (visible.width != size.width || !writing) size = visible
    val bitmapPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val density = LocalDensity.current.density
    Box(Modifier.fillMaxSize().onSizeChanged { visible = it }) {
        val base = vm.base
        if (base == null || size == IntSize.Zero) return@Box
        val fit = remember(size, base.width, base.height) { Fit(size.width, size.height, base.width, base.height) }

        Canvas(
            Modifier.fillMaxSize().testTag(CANVAS_TAG).clipToBounds().pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touched()
                }
            }.pointerInput(fit) { zoomGestures(fit) }.pointerInput(vm.tool, fit, haptics) {
                when (vm.tool) {
                    Tool.Pen -> penGestures(vm, fit)
                    // Tap a number: its note. Tap anywhere else: a new number.
                    Tool.Number -> detectTapGestures {
                        val p = fit.toImage(it)
                        val hit = vm.hitTestMarker(p)
                        if (hit != null) {
                            Haptics.tick(view, haptics)
                            vm.selectMarker(hit.id)
                        } else {
                            Haptics.contextClick(view, haptics)
                            vm.placeMarker(p)
                        }
                    }
                    Tool.Text -> textGestures(vm, fit)
                    Tool.Select -> selectGestures(vm, fit)
                    Tool.Arrow, Tool.Rect, Tool.Blur, Tool.Crop -> dragGestures(vm, fit)
                    Tool.Erase -> eraseGestures(vm, fit) { Haptics.tick(view, haptics) }
                }
            },
        ) {
            vm.liveVersion // subscribe to live stroke updates
            vm.selLiveVersion
            vm.dragVersion
            drawIntoCanvas { c ->
                val nc = c.nativeCanvas
                nc.save()
                nc.translate(fit.ox, fit.oy)
                nc.scale(fit.s, fit.s)
                nc.drawBitmap(base, 0f, 0f, bitmapPaint)
                LayerRenderer.draw(nc, vm.layers, hiddenId = vm.textEdit?.id, pieces = vm.pieceCache, base = base)
                if (vm.livePoints.isNotEmpty()) {
                    LayerRenderer.drawStroke(nc, vm.livePoints.toList(), vm.liveColor, vm.liveWidth)
                }
                vm.crop?.let { drawCropShade(nc, it, base.width, base.height, density / fit.s) }
                drawDragPreview(nc, vm, density / fit.s)
                drawSelectionOverlay(nc, vm, fit, density)
                if (vm.textEdit == null) {
                    val selected = vm.layers.firstOrNull { it.id == vm.selectedText } as? TextLayer
                    if (selected != null) drawTextFrame(nc, selected, density / fit.s)
                }
                if (vm.tool == Tool.Number) {
                    drawMarkerNoteDots(nc, vm.layers)
                    vm.selectedMarkerLayer?.let { drawMarkerRing(nc, it, density / fit.s) }
                }
                nc.restore()
            }
        }
        val edit = vm.textEdit
        val textBottom = edit?.let { LayerRenderer.textBounds(vm.placed(it)).bottom }
        // With the keyboard open for the note of a number, that number stays in view as well.
        val markerBottom = vm.selectedMarkerLayer?.takeIf { writing && vm.tool == Tool.Number }?.let { it.y + it.radius * 1.6f }
        SideEffect { fit.reveal(textBottom ?: markerBottom, visible.height, 12f * density) }
        if (edit != null) TextOverlay(vm, edit, fit)
        if (fit.zoom > 1.01f) {
            FilledTonalButton(
                onClick = {
                    Haptics.tick(view, haptics)
                    fit.reset()
                },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            ) {
                Text(stringResource(R.string.zoom_reset))
            }
        }
    }
}

/**
 * Two fingers zoom and pan the canvas with any tool. It watches the initial pass, so once a second
 * finger lands every change is consumed and the tool below drops whatever it was drawing. A stylus
 * on screen never starts a zoom (the other contact is the palm).
 */
private suspend fun PointerInputScope.zoomGestures(fit: Fit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var zooming = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            val fingers = pressed.count { it.type == PointerType.Touch }
            if (!zooming && fingers >= 2 && pressed.none { it.type == PointerType.Stylus }) zooming = true
            if (zooming) {
                if (fingers >= 2) fit.transform(event.calculateCentroid(), event.calculatePan(), event.calculateZoom())
                event.changes.forEach { it.consume() }
            }
        }
    }
}

/**
 * Freehand stroke. Accepts stylus and finger. Once a stylus touches the screen the gesture follows
 * only the stylus pointer, so palm contact is ignored; a touch stroke already in progress is
 * discarded when the stylus lands (palm resting first, pen arriving second).
 */
private suspend fun PointerInputScope.penGestures(vm: EditorViewModel, fit: Fit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var activeId = down.id
        var activeType = down.type
        vm.strokeStart(fit.toImage(down.position))
        down.consume()
        var cancelled = false
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) {
                cancelled = true
                break
            }
            if (activeType != PointerType.Stylus) {
                val stylus = event.changes.firstOrNull { it.type == PointerType.Stylus && it.pressed }
                if (stylus != null) {
                    vm.strokeCancel()
                    activeId = stylus.id
                    activeType = PointerType.Stylus
                    vm.strokeStart(fit.toImage(stylus.position))
                    stylus.consume()
                    continue
                }
            }
            val change = event.changes.firstOrNull { it.id == activeId } ?: break
            if (!change.pressed) break
            for (h in change.historical) vm.strokeMove(fit.toImage(h.position))
            vm.strokeMove(fit.toImage(change.position))
            change.consume()
        }
        if (cancelled) vm.strokeCancel() else vm.strokeEnd()
    }
}

/** One-finger drag from corner to corner (arrow, rectangle, blur, crop). */
private suspend fun PointerInputScope.dragGestures(vm: EditorViewModel, fit: Fit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        vm.dragStart(fit.toImage(down.position))
        down.consume()
        var cancelled = false
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) {
                cancelled = true
                break
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            vm.dragMove(fit.toImage(change.position))
            change.consume()
        }
        if (cancelled) vm.dragCancel() else vm.dragEnd()
    }
}

/**
 * Eraser: removes whole annotations under the finger, by tapping or passing over them. Hidden areas
 * and moved pieces need a tap of their own, so a pass aimed at a stroke cannot take them away.
 */
private suspend fun PointerInputScope.eraseGestures(vm: EditorViewModel, fit: Fit, onErased: () -> Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slop = 14.dp.toPx() / fit.s
        var erased = false
        fun eraseAt(position: Offset) {
            if (vm.eraseAt(fit.toImage(position), slop)) {
                erased = true
                onErased()
            }
        }
        eraseAt(down.position)
        down.consume()
        var moved = false
        var cancelled = false
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) {
                cancelled = true
                break
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            if (!moved && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
            if (moved) {
                for (h in change.historical) eraseAt(h.position)
                eraseAt(change.position)
            }
            change.consume()
        }
        if (cancelled) {
            vm.eraseCancel()
        } else {
            if (!erased && !moved && vm.eraseRegionAt(fit.toImage(down.position))) onErased()
            vm.eraseEnd()
        }
    }
}

@Composable
private fun ToolOptions(vm: EditorViewModel, haptics: Boolean) {
    val view = LocalView.current
    when (vm.tool) {
        Tool.Pen, Tool.Arrow, Tool.Rect -> StyleRow(vm, haptics)
        Tool.Text -> TextBar(vm, haptics)
        Tool.Select -> SelectionBar(vm, haptics)
        Tool.Crop -> Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.Center) {
            TextButton(
                onClick = {
                    Haptics.tick(view, haptics)
                    vm.clearCrop()
                },
                enabled = vm.crop != null,
            ) {
                Text(stringResource(R.string.crop_clear))
            }
        }
        Tool.Erase -> Text(
            stringResource(R.string.erase_hint),
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Tool.Number -> NumberBar(vm, haptics)
        Tool.Blur -> Unit
    }
}

/** Color and stroke width, always at hand for the tools that use them. */
@Composable
private fun StyleRow(vm: EditorViewModel, haptics: Boolean) {
    val view = LocalView.current
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ColorDots(vm, haptics)
        Spacer(Modifier.size(8.dp))
        for ((w, label) in PEN_WIDTHS) {
            val selected = vm.widthDp == w
            val name = stringResource(label)
            Box(
                Modifier
                    .size(32.dp)
                    .border(
                        if (selected) 3.dp else 1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        CircleShape,
                    )
                    .clip(CircleShape)
                    .clickable {
                        Haptics.tick(view, haptics)
                        vm.setWidth(w)
                    }
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size((w * 2.5f).dp).background(Color(vm.color), CircleShape))
            }
        }
    }
}

@Composable
internal fun ColorDots(vm: EditorViewModel, haptics: Boolean) {
    val view = LocalView.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((c, label) in PALETTE) {
            val selected = vm.color == c
            val name = stringResource(label)
            Box(
                Modifier
                    .size(32.dp)
                    .background(Color(c), CircleShape)
                    .border(
                        if (selected) 3.dp else 1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        CircleShape,
                    )
                    .clip(CircleShape)
                    .clickable {
                        Haptics.tick(view, haptics)
                        vm.selectColor(c)
                    }
                    .semantics { contentDescription = name },
            )
        }
    }
}

@Composable
private fun ToolBar(vm: EditorViewModel, haptics: Boolean) {
    val view = LocalView.current
    val items = listOf(
        Triple(Tool.Pen, R.drawable.ic_edit, R.string.tool_pen),
        Triple(Tool.Arrow, R.drawable.ic_arrow, R.string.tool_arrow),
        Triple(Tool.Rect, R.drawable.ic_rectangle, R.string.tool_rect),
        Triple(Tool.Text, R.drawable.ic_text_fields, R.string.tool_text),
        Triple(Tool.Number, R.drawable.ic_counter_1, R.string.tool_number),
        Triple(Tool.Blur, R.drawable.ic_blur, R.string.tool_blur),
        Triple(Tool.Crop, R.drawable.ic_crop, R.string.tool_crop),
        Triple(Tool.Select, R.drawable.ic_lasso_select, R.string.tool_select),
    )
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 2.dp, vertical = 6.dp),
        ) {
            for ((tool, icon, label) in items) {
                val selected = vm.tool == tool
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .selectable(selected = selected, role = Role.Tab) {
                            Haptics.tick(view, haptics)
                            vm.selectTool(tool)
                        }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(painterResource(icon), contentDescription = null)
                    Text(
                        stringResource(label),
                        // Tight enough for eight labels in one row with the system's bold text on.
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.sp),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        }
    }
}
