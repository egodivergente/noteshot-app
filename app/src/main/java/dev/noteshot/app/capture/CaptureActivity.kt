package dev.noteshot.app.capture

import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.editor.EditorActivity
import dev.noteshot.app.ui.NoteShotTheme
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * Transparent activity: either reuses an active [CaptureService] projection session directly or
 * requests MediaProjection consent from the system, then opens the editor once the frame arrives.
 * The first time, it tells what NoteShot will see and where it is kept before the system asks.
 */
class CaptureActivity : ComponentActivity() {

    private var keepSession = false
    private var captureImmediately = true
    private var silentSave = false
    private var delayMs = 300L
    private var onTop: (() -> Unit)? = null
    private var noticeShown by mutableStateOf(false)

    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            val intent = Intent(this, CaptureService::class.java)
                .setAction(CaptureService.ACTION_START_PROJECTION)
                .putExtra(CaptureService.EXTRA_RESULT_CODE, result.resultCode)
                .putExtra(CaptureService.EXTRA_DATA, data)
                .putExtra(CaptureService.EXTRA_KEEP_SESSION, keepSession)
                .putExtra(CaptureService.EXTRA_CAPTURE_IMMEDIATELY, captureImmediately)
                .putExtra(CaptureService.EXTRA_SILENT_SAVE, silentSave)
                .putExtra(CaptureService.EXTRA_DELAY_MS, delayMs)
                .putExtra(CaptureService.EXTRA_FOR_OVERLAY, false)
            whenOnTop { ContextCompat.startForegroundService(this, intent) }
        } else {
            Toast.makeText(this, R.string.capture_denied, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as NoteShotApp
        keepSession = intent.getBooleanExtra(EXTRA_KEEP_SESSION, app.prefs.current.keepSession)
        captureImmediately = intent.getBooleanExtra(EXTRA_CAPTURE_IMMEDIATELY, true)
        silentSave = intent.getBooleanExtra(EXTRA_SILENT_SAVE, false)
        delayMs = intent.getLongExtra(EXTRA_DELAY_MS, 300L)
        val useSession = intent.getBooleanExtra(EXTRA_USE_SESSION, false)

        lifecycleScope.launch {
            CaptureBridge.results.filterNotNull().collect { result ->
                when (result) {
                    is CaptureBridge.Result.Done -> {
                        startActivity(
                            EditorActivity.intent(this@CaptureActivity, result.projectId, result.captureId, isNew = true),
                        )
                    }
                    CaptureBridge.Result.SessionReady ->
                        Toast.makeText(this@CaptureActivity, R.string.session_started_toast, Toast.LENGTH_SHORT).show()
                    is CaptureBridge.Result.SilentSaved ->
                        // CaptureService has toasted it, unless the note box is the one to say so.
                        if (result.askNote) QuickNoteActivity.start(this@CaptureActivity, result)
                    CaptureBridge.Result.Failed ->
                        Toast.makeText(this@CaptureActivity, R.string.capture_failed, Toast.LENGTH_SHORT).show()
                }
                CaptureBridge.reset()
                finish()
            }
        }

        if (savedInstanceState == null) {
            CaptureBridge.reset()
            if (useSession && CaptureSessionState.sessionActive.value) {
                val serviceIntent = Intent(this, CaptureService::class.java)
                    .setAction(CaptureService.ACTION_CAPTURE_NOW)
                    .putExtra(CaptureService.EXTRA_SILENT_SAVE, silentSave)
                    .putExtra(CaptureService.EXTRA_DELAY_MS, delayMs)
                    .putExtra(CaptureService.EXTRA_FOR_OVERLAY, false)
                whenOnTop { startService(serviceIntent) }
            } else {
                if (app.prefs.screenNoticeSeen(keepSession)) askConsent() else showNotice()
            }
        } else if (savedInstanceState.getBoolean(STATE_NOTICE)) {
            showNotice()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_NOTICE, noticeShown)
    }

    private fun askConsent() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        consent.launch(
            if (Build.VERSION.SDK_INT >= 34) {
                // Ask for the full screen, not a single app window.
                manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else {
                manager.createScreenCaptureIntent()
            },
        )
    }

    private fun showNotice() {
        noticeShown = true
        setContent {
            NoteShotTheme {
                if (noticeShown) {
                    AlertDialog(
                        onDismissRequest = ::finish,
                        title = { Text(stringResource(R.string.screen_notice_title)) },
                        text = {
                            Text(stringResource(if (keepSession) R.string.screen_notice_session else R.string.screen_notice_once))
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                noticeShown = false
                                (application as NoteShotApp).prefs.markScreenNoticeSeen(keepSession)
                                askConsent()
                            }) { Text(stringResource(R.string.screen_notice_continue)) }
                        },
                        dismissButton = { TextButton(onClick = ::finish) { Text(stringResource(R.string.cancel)) } },
                    )
                }
            }
        }
    }

    /**
     * Runs [action] once this window has the focus. The notification shade keeps it until it is
     * closed, and so does the consent dialog, so nothing of them is left over the app to capture.
     */
    private fun whenOnTop(action: () -> Unit) {
        if (hasWindowFocus()) {
            action()
            return
        }
        onTop = action
        window.decorView.postDelayed(::runOnTop, FOCUS_TIMEOUT_MS)
    }

    private fun runOnTop() {
        val action = onTop ?: return
        onTop = null
        action()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) runOnTop()
    }

    companion object {
        private const val FOCUS_TIMEOUT_MS = 1500L
        private const val STATE_NOTICE = "screen_notice"

        const val EXTRA_USE_SESSION = "use_session"
        const val EXTRA_KEEP_SESSION = "keep_session"
        const val EXTRA_CAPTURE_IMMEDIATELY = "capture_immediately"
        const val EXTRA_SILENT_SAVE = "silent_save"
        const val EXTRA_DELAY_MS = "delay_ms"
    }
}
