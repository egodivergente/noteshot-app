package dev.noteshot.app.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.noteshot.app.R
import dev.noteshot.app.ui.Haptics

const val CAPTION_FIELD_TAG = "editor_caption_field"
const val MARKER_NOTE_TAG = "editor_marker_note"

/**
 * Step text of the capture, always at hand above the image: tap it and write. It is the same
 * caption the project shows under the thumbnail, and it is stored when the capture is saved.
 */
@Composable
internal fun CaptionStrip(vm: EditorViewModel, onFocusChange: (Boolean) -> Unit) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                focus.requestFocus()
            }
            .heightIn(min = 40.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_notes),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        NoteField(
            value = vm.caption,
            onValueChange = vm::updateCaption,
            placeholder = stringResource(R.string.capture_caption_label),
            description = stringResource(R.string.capture_caption),
            maxLines = if (focused) 3 else 1,
            modifier = Modifier
                .weight(1f)
                .testTag(CAPTION_FIELD_TAG)
                .focusRequester(focus)
                .onFocusChanged {
                    focused = it.isFocused
                    onFocusChange(it.isFocused)
                    if (it.isFocused) vm.commitText()
                },
        )
    }
}

/**
 * Options of the number tool. With a number selected (the last one placed or tapped) it shows its
 * note; the note travels with the export and is never drawn on the image.
 */
@Composable
internal fun NumberBar(vm: EditorViewModel, haptics: Boolean) {
    val view = LocalView.current
    val marker = vm.selectedMarkerLayer
    if (marker == null) {
        Text(
            stringResource(R.string.number_hint),
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        return
    }
    val number = vm.markerNumber(marker.id)
    val focus = remember { FocusRequester() }
    LaunchedEffect(vm.markerNoteFocus) {
        if (vm.markerNoteFocus) {
            focus.requestFocus()
            vm.markerNoteFocusTaken()
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .background(Color(LayerRenderer.MARKER_COLOR), CircleShape)
                .border(1.5.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$number",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(12.dp))
        NoteField(
            value = marker.note,
            onValueChange = vm::updateMarkerNote,
            placeholder = stringResource(R.string.number_note_hint, number),
            description = stringResource(R.string.number_note, number),
            maxLines = 3,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp)
                .testTag(MARKER_NOTE_TAG)
                .focusRequester(focus)
                .onFocusChanged { if (!it.isFocused) vm.endMarkerNote() },
        )
        IconButton(onClick = {
            Haptics.reject(view, haptics)
            vm.deleteMarker()
        }) {
            Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.number_delete))
        }
    }
}

/**
 * Plain text field for a note: one paragraph and a hint while it is empty. Done closes the
 * keyboard, or runs [onDone] when the note is the only thing on screen.
 */
@Composable
internal fun NoteField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    description: String,
    maxLines: Int,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    onDone: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.semantics { contentDescription = description },
        textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { if (onDone != null) onDone() else focusManager.clearFocus() }),
        maxLines = maxLines,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        style = style,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                inner()
            }
        },
    )
}
