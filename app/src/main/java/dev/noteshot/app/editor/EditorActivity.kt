package dev.noteshot.app.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.capture.CaptureSessionState
import dev.noteshot.app.ui.NoteShotTheme

class EditorActivity : ComponentActivity() {

    private val viewModel: EditorViewModel by viewModels {
        viewModelFactory {
            initializer {
                EditorViewModel(
                    app = application as NoteShotApp,
                    projectId = intent.getStringExtra(EXTRA_PROJECT_ID).orEmpty(),
                    captureId = intent.getStringExtra(EXTRA_CAPTURE_ID).orEmpty(),
                    isNew = intent.getBooleanExtra(EXTRA_IS_NEW, false),
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NoteShotTheme {
                EditorScreen(viewModel, onExit = ::close, onSaved = ::afterSave)
            }
        }
    }

    /**
     * After Guardar: copy the flattened PNG to the system clipboard and close. A new capture lives
     * in its own task, so closing reveals the app or screen the user was on. A re-edit started
     * from the project grid returns to the grid.
     */
    private fun afterSave() {
        val app = application as NoteShotApp
        runCatching {
            val file = app.repo.imageFile(viewModel.projectId, viewModel.captureId)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newUri(contentResolver, "NoteShot", uri))
            Toast.makeText(this, R.string.editor_saved_copied, Toast.LENGTH_SHORT).show()
        }
        close()
    }

    /** A new capture also leaves Recents: from there it would open again as if it had just been taken. */
    private fun close() = if (isTaskRoot) finishAndRemoveTask() else finish()

    override fun onStart() {
        super.onStart()
        CaptureSessionState.setEditorInForeground(true)
    }

    override fun onStop() {
        CaptureSessionState.setEditorInForeground(false)
        viewModel.persistDraft()
        super.onStop()
    }

    companion object {
        private const val EXTRA_PROJECT_ID = "project_id"
        private const val EXTRA_CAPTURE_ID = "capture_id"
        private const val EXTRA_IS_NEW = "is_new"

        fun intent(context: Context, projectId: String, captureId: String, isNew: Boolean): Intent =
            Intent(context, EditorActivity::class.java)
                .putExtra(EXTRA_PROJECT_ID, projectId)
                .putExtra(EXTRA_CAPTURE_ID, captureId)
                .putExtra(EXTRA_IS_NEW, isNew)
                .apply {
                    // New captures get their own task so closing returns to the previous app. One each:
                    // otherwise an editor left open would come to the front instead of this capture.
                    if (isNew) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                }
    }
}
