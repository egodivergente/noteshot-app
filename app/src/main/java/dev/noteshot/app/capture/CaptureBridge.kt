package dev.noteshot.app.capture

import android.graphics.Bitmap
import dev.noteshot.app.model.CaptureData
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * In-process hand-off between [CaptureService] / [ImportShareActivity] and the UI. The captured
 * bitmap travels in memory so the editor can open without waiting for PNG encoding; the base PNG
 * is written in the background ([writeJobs]).
 */
object CaptureBridge {
    sealed interface Result {
        data class Done(val projectId: String, val captureId: String) : Result

        /** A quick capture is on disk. With [askNote] the note box takes the place of the toast. */
        data class SilentSaved(
            val projectName: String,
            val projectId: String,
            val captureId: String,
            val askNote: Boolean,
        ) : Result
        data object SessionReady : Result
        data object Failed : Result
    }

    class Pending(val bitmap: Bitmap, val data: CaptureData)

    private val _results = MutableStateFlow<Result?>(null)
    val results: StateFlow<Result?> = _results

    private val _overlayResults = MutableSharedFlow<Result>(extraBufferCapacity = 4)
    val overlayResults: SharedFlow<Result> = _overlayResults

    private val pending = ConcurrentHashMap<String, Pending>()
    val writeJobs = ConcurrentHashMap<String, Job>()

    fun reset() {
        _results.value = null
    }

    fun publish(result: Result) {
        _results.value = result
    }

    fun publishOverlay(result: Result) {
        _overlayResults.tryEmit(result)
    }

    fun put(id: String, value: Pending) {
        pending[id] = value
    }

    fun takePending(id: String): Pending? = pending.remove(id)
}
