package dev.noteshot.app.editor

import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.noteshot.app.R
import dev.noteshot.app.model.Pt
import dev.noteshot.app.ui.Haptics

/** Dashed outline, live lasso/rectangle, floating piece and corner handles, drawn in image space. */
internal fun drawSelectionOverlay(nc: android.graphics.Canvas, vm: EditorViewModel, fit: Fit, density: Float) {
    val u = density / fit.s // image pixels per dp
    val s = vm.sel
    if (s != null && s.floating) {
        if (s.pendingHole) LayerRenderer.drawHole(nc, s.polygon, s.holeColor)
        LayerRenderer.drawPiece(nc, s.bitmap, s.x, s.y, s.scale)
    }
    val live = vm.selLive.toList()
    val outline: Path? = when {
        s != null && !s.floating -> polygonPath(s.polygon)
        s != null -> Path().apply { addRect(s.x, s.y, s.x + s.w * s.scale, s.y + s.h * s.scale, Path.Direction.CW) }
        live.size >= 2 && vm.selMode == SelMode.Rect -> polygonPath(
            listOf(live.first(), Pt(live.last().x, live.first().y), live.last(), Pt(live.first().x, live.last().y)),
        )
        live.size >= 2 -> polygonPath(live, close = false)
        else -> null
    }
    if (outline != null) {
        nc.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt(); strokeWidth = 3f * u
        })
        nc.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = 0xFF000000.toInt(); strokeWidth = 1.5f * u
            pathEffect = DashPathEffect(floatArrayOf(6f * u, 6f * u), 0f)
        })
    }
    if (s != null && s.floating) {
        val x1 = s.x + s.w * s.scale
        val y1 = s.y + s.h * s.scale
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = 0xFF1E88E5.toInt(); strokeWidth = 2f * u
        }
        for ((cx, cy) in listOf(s.x to s.y, x1 to s.y, s.x to y1, x1 to y1)) {
            nc.drawCircle(cx, cy, 8f * u, fill)
            nc.drawCircle(cx, cy, 8f * u, ring)
        }
    }
}

private fun polygonPath(points: List<Pt>, close: Boolean = true): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) path.lineTo(points[i].x, points[i].y)
    if (close) path.close()
    return path
}

/**
 * Select tool gestures. Without a floating piece a drag draws a new selection (lasso or rectangle).
 * With a floating piece: drag a corner handle to scale, drag inside to move; drags elsewhere are ignored.
 */
internal suspend fun PointerInputScope.selectGestures(vm: EditorViewModel, fit: Fit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val handleRadius = 28.dp.toPx() / fit.s
        val start = fit.toImage(down.position)
        val current = vm.sel
        var mode = 1 // 1 new selection, 2 move, 3 scale, 0 ignore
        var corner = -1
        if (current != null && current.floating) {
            corner = vm.hitHandle(start, handleRadius)
            mode = when {
                corner >= 0 -> 3
                vm.hitPiece(start) -> 2
                else -> 0
            }
        } else {
            vm.selStart(start)
        }
        if (mode == 0) return@awaitEachGesture
        var last = start
        var cancelled = false
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) {
                cancelled = true
                break
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            val p = fit.toImage(change.position)
            when (mode) {
                1 -> vm.selMove(p)
                2 -> vm.selMoveBy(p.x - last.x, p.y - last.y)
                3 -> vm.selScaleCorner(corner, p)
            }
            last = p
            change.consume()
        }
        if (mode == 1) { if (cancelled) vm.selCancel() else vm.selEnd() }
    }
}

/** Mode switch (top of the tool) plus the contextual bar shown above the bottom bar. */
@Composable
internal fun SelectionBar(vm: EditorViewModel, haptics: Boolean) {
    val view = LocalView.current
    val s = vm.sel
    val hasSel = s != null
    val floating = s?.floating == true
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = vm.selMode == SelMode.Lasso,
                onClick = {
                    Haptics.tick(view, haptics)
                    vm.chooseSelMode(SelMode.Lasso)
                },
                label = { Text(stringResource(R.string.select_lasso)) },
            )
            FilterChip(
                selected = vm.selMode == SelMode.Rect,
                onClick = {
                    Haptics.tick(view, haptics)
                    vm.chooseSelMode(SelMode.Rect)
                },
                label = { Text(stringResource(R.string.select_rect)) },
            )
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.sel_transparent), style = MaterialTheme.typography.labelLarge)
                Switch(
                    checked = vm.selTransparent,
                    onCheckedChange = {
                        Haptics.tick(view, haptics)
                        vm.chooseTransparent(it)
                    },
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            ActionButton(R.drawable.ic_open_with, R.string.sel_move, hasSel && !floating, Modifier.weight(1f)) {
                Haptics.confirm(view, haptics)
                vm.selLift()
            }
            ActionButton(R.drawable.ic_content_copy, R.string.sel_duplicate, hasSel, Modifier.weight(1f)) {
                Haptics.confirm(view, haptics)
                vm.selDuplicate()
            }
            ActionButton(R.drawable.ic_content_cut, R.string.sel_cut, hasSel, Modifier.weight(1f)) {
                Haptics.confirm(view, haptics)
                vm.selCut()
            }
            ActionButton(R.drawable.ic_content_paste, R.string.sel_paste, vm.clipboardHasContent, Modifier.weight(1f)) {
                Haptics.confirm(view, haptics)
                vm.selPaste()
            }
            ActionButton(R.drawable.ic_delete, R.string.sel_delete, hasSel, Modifier.weight(1f)) {
                Haptics.reject(view, haptics)
                vm.selDelete()
            }
            ActionButton(R.drawable.ic_check, R.string.sel_confirm, hasSel, Modifier.weight(1f)) {
                Haptics.confirm(view, haptics)
                vm.commitFloating()
            }
        }
    }
}

@Composable
private fun ActionButton(icon: Int, label: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.alpha(if (enabled) 1f else 0.38f).clickable(enabled = enabled, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), contentDescription = null)
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall)
    }
}
