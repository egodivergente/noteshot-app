package dev.noteshot.app.capture

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.editor.EditorViewModel
import dev.noteshot.app.editor.NoteField
import dev.noteshot.app.ui.Haptics
import dev.noteshot.app.ui.NoteShotTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

const val QUICK_NOTE_FIELD_TAG = "quick_note_field"

/**
 * Box shown over the screen that was just captured, right after a quick capture, to write what
 * needs doing in it. The capture is already saved and copied when this opens, so leaving the box
 * in any way keeps the capture: with the note when one was written, without it otherwise.
 */
class QuickNoteActivity : ComponentActivity() {

    private var note by mutableStateOf("")
    private var settled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The screen behind stays visible under a dark veil, so the bar icons are always light.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        if (intent.getStringExtra(EXTRA_PROJECT_ID).isNullOrEmpty() || intent.getStringExtra(EXTRA_CAPTURE_ID).isNullOrEmpty()) {
            finish()
            return
        }
        opened = intent.getStringExtra(EXTRA_CAPTURE_ID)
        note = savedInstanceState?.getString(STATE_NOTE).orEmpty()
        val app = application as NoteShotApp
        setContent {
            NoteShotTheme {
                QuickNotePanel(
                    projectName = intent.getStringExtra(EXTRA_PROJECT_NAME).orEmpty(),
                    note = note,
                    onNoteChange = { note = it.take(EditorViewModel.NOTE_MAX) },
                    haptics = app.prefs.current.hapticsEnabled,
                    onSkip = { close(keepNote = false) },
                    onSave = { close(keepNote = true) },
                )
            }
        }
    }

    /** Closes the box once; with [keepNote] what was written becomes the caption of the capture. */
    private fun close(keepNote: Boolean) {
        if (settled) return
        settled = true
        val text = note.trim()
        if (keepNote && text.isNotEmpty()) {
            val app = application as NoteShotApp
            val projectId = intent.getStringExtra(EXTRA_PROJECT_ID).orEmpty()
            val captureId = intent.getStringExtra(EXTRA_CAPTURE_ID).orEmpty()
            app.appScope.launch { runCatching { app.repo.setCaption(projectId, captureId, text) } }
        }
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_NOTE, note)
    }

    override fun onStop() {
        super.onStop()
        // Left for another app or the screen went off: what was written is kept, and the box
        // does not wait in the background to show up later over something else.
        if (!isChangingConfigurations) close(keepNote = true)
    }

    companion object {
        private const val EXTRA_PROJECT_ID = "project_id"
        private const val EXTRA_CAPTURE_ID = "capture_id"
        private const val EXTRA_PROJECT_NAME = "project_name"
        private const val STATE_NOTE = "note"
        private const val OPEN_WAIT_MS = 1500L

        /** Capture whose box did open last; tells a start the system dropped from one that worked. */
        @Volatile
        private var opened: String? = null

        /** The box in its own task, so closing it returns to the screen that was captured. */
        fun intent(context: Context, projectId: String, captureId: String, projectName: String): Intent =
            Intent(context, QuickNoteActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_PROJECT_ID, projectId)
                .putExtra(EXTRA_CAPTURE_ID, captureId)
                .putExtra(EXTRA_PROJECT_NAME, projectName)

        /**
         * Opens the box for a capture that was just saved. If the system does not let it open, the
         * usual toast tells that the capture was saved, so the person is never left without an answer.
         * A start from the background can be dropped without any error, so the box is also checked
         * a moment later.
         */
        fun start(context: Context, saved: CaptureBridge.Result.SilentSaved) {
            val app = context.applicationContext
            val toast = {
                Toast.makeText(app, app.getString(R.string.capture_quick_saved, saved.projectName), Toast.LENGTH_SHORT).show()
            }
            val intent = intent(context, saved.projectId, saved.captureId, saved.projectName)
            if (runCatching { context.startActivity(intent) }.isFailure) {
                toast()
                return
            }
            Handler(Looper.getMainLooper()).postDelayed({ if (opened != saved.captureId) toast() }, OPEN_WAIT_MS)
        }
    }
}

@Composable
private fun QuickNotePanel(
    projectName: String,
    note: String,
    onNoteChange: (String) -> Unit,
    haptics: Boolean,
    onSkip: () -> Unit,
    onSave: () -> Unit,
) {
    val view = LocalView.current
    val windowInfo = LocalWindowInfo.current
    val focus = remember { FocusRequester() }
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    var veiled by remember { mutableStateOf(false) }
    val veil by animateFloatAsState(if (veiled) 0.4f else 0f, label = "veil")
    val save = {
        if (note.isBlank()) {
            onSkip()
        } else {
            Haptics.confirm(view, haptics)
            onSave()
        }
    }
    // The keyboard only opens for a window that already has the focus.
    LaunchedEffect(Unit) {
        veiled = true
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        runCatching { focus.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = veil))
            .pointerInput(Unit) { detectTapGestures { onSkip() } },
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visibleState = shown,
            enter = slideInVertically { it / 3 } + fadeIn(),
            modifier = Modifier.safeDrawingPadding().padding(12.dp),
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    // A tap on the box itself is not a tap outside.
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 8.dp,
            ) {
                Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.quick_note_saved, projectName),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    NoteField(
                        value = note,
                        onValueChange = onNoteChange,
                        placeholder = stringResource(R.string.capture_caption_label),
                        description = stringResource(R.string.capture_caption),
                        maxLines = 4,
                        style = MaterialTheme.typography.bodyLarge,
                        onDone = save,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 28.dp)
                            .padding(end = 8.dp)
                            .testTag(QUICK_NOTE_FIELD_TAG)
                            .focusRequester(focus),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onSkip) { Text(stringResource(R.string.quick_note_skip)) }
                        Spacer(Modifier.width(4.dp))
                        Button(onClick = save, enabled = note.isNotBlank()) { Text(stringResource(R.string.quick_note_save)) }
                    }
                }
            }
        }
    }
}
