package dev.noteshot.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.noteshot.app.capture.CaptureActivity
import dev.noteshot.app.capture.CaptureService
import dev.noteshot.app.capture.CaptureSessionState
import dev.noteshot.app.capture.EdgeTriggerService
import dev.noteshot.app.editor.EditorActivity
import dev.noteshot.app.ui.CaptureSettingsSheet
import dev.noteshot.app.ui.MainViewModel
import dev.noteshot.app.ui.NoteShotTheme
import dev.noteshot.app.ui.ProjectScreen
import dev.noteshot.app.ui.ProjectsScreen

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        viewModelFactory { initializer { MainViewModel(application as NoteShotApp) } }
    }

    private var pendingEnableEdge = false
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            var showCaptureSettings by rememberSaveable { mutableStateOf(false) }

            NoteShotTheme {
                BackHandler(enabled = viewModel.openId != null) { viewModel.open(null) }
                if (viewModel.openId == null) {
                    ProjectsScreen(
                        vm = viewModel,
                        onOpenCaptureSettings = { showCaptureSettings = true },
                        onStopSession = ::stopSession,
                    )
                } else {
                    ProjectScreen(
                        vm = viewModel,
                        onBack = { viewModel.open(null) },
                        onCapture = ::startCaptureFromApp,
                        onEdit = { projectId, captureId ->
                            startActivity(EditorActivity.intent(this, projectId, captureId, isNew = false))
                        },
                        onStopSession = ::stopSession,
                    )
                }

                if (showCaptureSettings) {
                    CaptureSettingsSheet(
                        onDismiss = { showCaptureSettings = false },
                        onStartSession = ::startSessionOnly,
                        onStopSession = ::stopSession,
                        onToggleEdge = ::setEdgeEnabled,
                        onRequestOverlayPermission = ::requestOverlayPermission,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val app = application as NoteShotApp
        if (pendingEnableEdge) {
            pendingEnableEdge = false
            if (Settings.canDrawOverlays(this)) setEdgeEnabled(true)
        } else if (app.prefs.current.edgeEnabled) {
            if (Settings.canDrawOverlays(this)) {
                if (!CaptureSessionState.edgeRunning.value) {
                    runCatching { EdgeTriggerService.start(this) }
                }
            } else {
                app.prefs.update { it.copy(edgeEnabled = false) }
            }
        }
        viewModel.refresh()
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_OPEN_PROJECT)?.let { viewModel.open(it) }
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestOverlayPermission() {
        pendingEnableEdge = true
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        runCatching { startActivity(intent) }
    }

    private fun setEdgeEnabled(enabled: Boolean) {
        val app = application as NoteShotApp
        if (enabled) {
            if (!Settings.canDrawOverlays(this)) {
                requestOverlayPermission()
                return
            }
            requestNotificationsIfNeeded()
            app.prefs.update { it.copy(edgeEnabled = true) }
            runCatching { EdgeTriggerService.start(this) }
        } else {
            app.prefs.update { it.copy(edgeEnabled = false) }
            if (CaptureSessionState.edgeRunning.value) {
                runCatching { EdgeTriggerService.stop(this) }
            }
        }
    }

    private fun startSessionOnly() {
        requestNotificationsIfNeeded()
        val intent = Intent(this, CaptureActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(CaptureActivity.EXTRA_KEEP_SESSION, true)
            .putExtra(CaptureActivity.EXTRA_CAPTURE_IMMEDIATELY, false)
        startActivity(intent)
    }

    private fun stopSession() {
        runCatching {
            startService(Intent(this, CaptureService::class.java).setAction(CaptureService.ACTION_STOP_SESSION))
        }
    }

    /**
     * Ensures the viewed project is marked active before capturing, then moves NoteShot to the
     * background so its own windows are not part of the screenshot.
     */
    private fun startCaptureFromApp(projectId: String?) {
        val app = application as NoteShotApp
        if (projectId != null) app.repo.setActive(projectId)
        val intent = Intent(this, CaptureActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(CaptureActivity.EXTRA_USE_SESSION, CaptureSessionState.sessionActive.value)
            .putExtra(CaptureActivity.EXTRA_KEEP_SESSION, app.prefs.current.keepSession)
        startActivity(intent)
        moveTaskToBack(true)
    }

    companion object {
        const val EXTRA_OPEN_PROJECT = "open_project"
    }
}
