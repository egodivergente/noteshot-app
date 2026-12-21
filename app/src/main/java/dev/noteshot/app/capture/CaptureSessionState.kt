package dev.noteshot.app.capture

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Live process-wide state of the reusable capture session, edge overlay, and editor focus. */
object CaptureSessionState {
    private val _sessionActive = MutableStateFlow(false)
    val sessionActive: StateFlow<Boolean> = _sessionActive

    private val _sessionCaptureCount = MutableStateFlow(0)
    val sessionCaptureCount: StateFlow<Int> = _sessionCaptureCount

    private val _sessionProjectName = MutableStateFlow("")
    val sessionProjectName: StateFlow<String> = _sessionProjectName

    private val _edgeRunning = MutableStateFlow(false)
    val edgeRunning: StateFlow<Boolean> = _edgeRunning

    private val _editorInForeground = MutableStateFlow(false)
    val editorInForeground: StateFlow<Boolean> = _editorInForeground

    fun onSessionStarted(projectName: String) {
        _sessionActive.value = true
        _sessionCaptureCount.value = 0
        _sessionProjectName.value = projectName
    }

    fun onSessionCapture(projectName: String) {
        if (_sessionActive.value) {
            _sessionCaptureCount.value += 1
            _sessionProjectName.value = projectName
        }
    }

    fun onSessionStopped() {
        _sessionActive.value = false
        _sessionCaptureCount.value = 0
        _sessionProjectName.value = ""
    }

    fun setEdgeRunning(running: Boolean) {
        _edgeRunning.value = running
    }

    fun setEditorInForeground(visible: Boolean) {
        _editorInForeground.value = visible
    }
}
