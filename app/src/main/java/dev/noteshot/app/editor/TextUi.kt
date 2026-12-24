package dev.noteshot.app.editor

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.noteshot.app.R
import dev.noteshot.app.ui.Haptics
import kotlin.math.roundToInt

const val TEXT_FIELD_TAG = "editor_text_field"

/**
 * Tap empty space: new text box, or just confirm the one being written. Tap a text box: edit it.
 * Drag a text box: move it. Both leave it selected for the controls of [TextBar].
 */
internal suspend fun PointerInputScope.textGestures(vm: EditorViewModel, fit: Fit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val start = fit.toImage(down.position)
        val written = vm.textEdit
        // A tap just outside the box being written confirms it, also over the place it had before.
        val hit = vm.hitTestText(start)?.takeIf { it.id != written?.id }
        var moved = false
        var cancelled = false
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) {
                cancelled = true
                break
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                change.consume()
                break
            }
            if (!moved && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                moved = true
                if (hit != null) {
                    vm.commitText()
                    vm.selectText(hit)
                }
            }
            if (moved && hit != null) {
                val d = change.position - down.position
                vm.moveText(hit.id, hit.x + d.x / fit.s, hit.y + d.y / fit.s)
                change.consume()
            }
        }
        when {
            hit != null && moved -> vm.endMove()
            cancelled || moved -> Unit
            hit != null -> vm.beginTextEdit(hit.id)
            written != null -> vm.commitText()
            else -> vm.beginTextNew(start)
        }
    }
}

/**
 * Inline text field, laid out in image pixels and scaled like the canvas: lines break exactly where
 * [LayerRenderer] will break them in the saved image, whatever the zoom.
 */
@Composable
internal fun TextOverlay(vm: EditorViewModel, edit: TextEdit, fit: Fit) {
    val focus = remember { FocusRequester() }
    var value by remember(vm.textSession) { mutableStateOf(TextFieldValue(edit.text, TextRange(edit.text.length))) }
    val place = vm.placed(edit)
    val scale = fit.s
    val density = LocalDensity.current.density / scale // layout pixels are image pixels
    // The system typeface as is: the default family would apply the "bold text" setting only here.
    val family = remember { FontFamily(Typeface.DEFAULT) }
    LaunchedEffect(vm.textSession) { focus.requestFocus() }
    CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1f)) {
        BasicTextField(
            value = value,
            onValueChange = {
                value = it
                vm.updateText(it.text)
            },
            textStyle = TextStyle(color = Color(edit.color), fontSize = (edit.size / density).sp, fontFamily = family),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Default,
            ),
            cursorBrush = SolidColor(Color(edit.color)),
            modifier = Modifier
                .offset { IntOffset((fit.ox + place.x * scale).roundToInt(), (fit.oy + place.y * scale).roundToInt()) }
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
                .testTag(TEXT_FIELD_TAG)
                .focusRequester(focus)
                .background(Color.Black.copy(alpha = 0.15f))
                .border(1.dp, Color.White.copy(alpha = 0.7f))
                .widthIn(min = 48.dp.coerceAtMost((place.wrap / density).dp), max = (place.wrap / density).dp),
        )
    }
}

/** Controls of the text tool: size on top; color, delete and confirm below. */
@Composable
internal fun TextBar(vm: EditorViewModel, haptics: Boolean) {
    val view = LocalView.current
    val sizeLabel = stringResource(R.string.text_size)
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("A", fontSize = 14.sp)
            Slider(
                value = vm.textSize,
                onValueChange = vm::changeTextSize,
                onValueChangeFinished = {
                    Haptics.tick(view, haptics)
                    vm.endTextSize()
                },
                valueRange = EditorViewModel.MIN_TEXT_SIZE..EditorViewModel.MAX_TEXT_SIZE,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp).semantics { contentDescription = sizeLabel },
            )
            Text("A", fontSize = 26.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColorDots(vm, haptics)
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = {
                    Haptics.reject(view, haptics)
                    vm.deleteText()
                },
                enabled = vm.textEdit != null || vm.selectedText != null,
            ) {
                Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.text_delete))
            }
            IconButton(
                onClick = {
                    Haptics.confirm(view, haptics)
                    vm.commitText()
                },
                enabled = vm.textEdit != null,
            ) {
                Icon(painterResource(R.drawable.ic_check), stringResource(R.string.text_done))
            }
        }
    }
}
