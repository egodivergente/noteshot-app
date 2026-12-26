package dev.noteshot.app.capture

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class EdgeSide { Left, Right }

enum class EdgeTriggerMode { Swipe, GesturePad }

enum class CrossGestureAction { QuickSave, OpenEditor, Cancel }

data class CaptureSettings(
    val edgeEnabled: Boolean = false,
    val edgeSide: EdgeSide = EdgeSide.Right,
    val edgeTriggerMode: EdgeTriggerMode = EdgeTriggerMode.Swipe,
    val edgePositionFraction: Float = 0.34f,
    val edgeHeightDp: Float = 84f,
    val edgeOpacity: Float = 0.38f,
    val keepSession: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val crossAction: CrossGestureAction = CrossGestureAction.QuickSave,
    /** After a quick capture, offer a box to write its note. Off unless the person asks for it. */
    val quickNote: Boolean = false,
)

class CapturePreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<CaptureSettings> = _settings

    val current: CaptureSettings get() = _settings.value

    fun update(transform: (CaptureSettings) -> CaptureSettings) {
        val next = synchronized(lock) {
            val updated = clamp(transform(_settings.value))
            write(updated)
            updated
        }
        _settings.value = next
    }

    /** Whether the person already accepted what NoteShot can see, for one capture or for a session. */
    fun screenNoticeSeen(session: Boolean): Boolean =
        prefs.getBoolean(if (session) KEY_NOTICE_SESSION else KEY_NOTICE_ONCE, false)

    /** The session notice says everything the single one does, so it covers both. */
    fun markScreenNoticeSeen(session: Boolean) {
        val editor = prefs.edit().putBoolean(KEY_NOTICE_ONCE, true)
        if (session) editor.putBoolean(KEY_NOTICE_SESSION, true)
        editor.apply()
    }

    private fun read(): CaptureSettings = clamp(
        CaptureSettings(
            edgeEnabled = prefs.getBoolean(KEY_EDGE_ENABLED, false),
            edgeSide = decodeSide(prefs.getString(KEY_EDGE_SIDE, null)),
            edgeTriggerMode = decodeMode(prefs.getString(KEY_EDGE_MODE, null)),
            edgePositionFraction = prefs.getFloat(KEY_EDGE_POS, 0.34f),
            edgeHeightDp = prefs.getFloat(KEY_EDGE_HEIGHT, 84f),
            edgeOpacity = prefs.getFloat(KEY_EDGE_OPACITY, 0.38f),
            keepSession = prefs.getBoolean(KEY_KEEP_SESSION, true),
            hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true),
            crossAction = decodeCrossAction(prefs.getString(KEY_CROSS_ACTION, null)),
            quickNote = prefs.getBoolean(KEY_QUICK_NOTE, false),
        ),
    )

    private fun write(s: CaptureSettings) {
        prefs.edit()
            .putBoolean(KEY_EDGE_ENABLED, s.edgeEnabled)
            .putString(KEY_EDGE_SIDE, encodeSide(s.edgeSide))
            .putString(KEY_EDGE_MODE, encodeMode(s.edgeTriggerMode))
            .putFloat(KEY_EDGE_POS, s.edgePositionFraction)
            .putFloat(KEY_EDGE_HEIGHT, s.edgeHeightDp)
            .putFloat(KEY_EDGE_OPACITY, s.edgeOpacity)
            .putBoolean(KEY_KEEP_SESSION, s.keepSession)
            .putBoolean(KEY_HAPTICS, s.hapticsEnabled)
            .putString(KEY_CROSS_ACTION, encodeCrossAction(s.crossAction))
            .putBoolean(KEY_QUICK_NOTE, s.quickNote)
            .apply()
    }

    private fun encodeSide(side: EdgeSide): String = when (side) {
        EdgeSide.Left -> "left"
        EdgeSide.Right -> "right"
    }

    private fun decodeSide(raw: String?): EdgeSide = when (raw) {
        "left", "Left" -> EdgeSide.Left
        else -> EdgeSide.Right
    }

    private fun encodeMode(mode: EdgeTriggerMode): String = when (mode) {
        EdgeTriggerMode.Swipe -> "swipe"
        EdgeTriggerMode.GesturePad -> "gesture_pad"
    }

    private fun decodeMode(raw: String?): EdgeTriggerMode = when (raw) {
        "gesture_pad", "GesturePad" -> EdgeTriggerMode.GesturePad
        else -> EdgeTriggerMode.Swipe
    }

    private fun encodeCrossAction(action: CrossGestureAction): String = when (action) {
        CrossGestureAction.QuickSave -> "quick_save"
        CrossGestureAction.OpenEditor -> "open_editor"
        CrossGestureAction.Cancel -> "cancel"
    }

    private fun decodeCrossAction(raw: String?): CrossGestureAction = when (raw) {
        "open_editor", "OpenEditor" -> CrossGestureAction.OpenEditor
        "cancel", "Cancel" -> CrossGestureAction.Cancel
        else -> CrossGestureAction.QuickSave
    }

    private fun clamp(s: CaptureSettings) = s.copy(
        edgePositionFraction = s.edgePositionFraction.coerceIn(0.15f, 0.85f),
        edgeHeightDp = s.edgeHeightDp.coerceIn(48f, 120f),
        edgeOpacity = s.edgeOpacity.coerceIn(0f, 0.85f),
    )

    private companion object {
        const val PREFS_NAME = "noteshot_capture_prefs"
        const val KEY_EDGE_ENABLED = "edge_enabled"
        const val KEY_EDGE_SIDE = "edge_side"
        const val KEY_EDGE_MODE = "edge_mode"
        const val KEY_EDGE_POS = "edge_pos"
        const val KEY_EDGE_HEIGHT = "edge_height"
        const val KEY_EDGE_OPACITY = "edge_opacity"
        const val KEY_KEEP_SESSION = "keep_session"
        const val KEY_HAPTICS = "haptics"
        const val KEY_CROSS_ACTION = "cross_action"
        const val KEY_QUICK_NOTE = "quick_note"
        const val KEY_NOTICE_ONCE = "screen_notice_once"
        const val KEY_NOTICE_SESSION = "screen_notice_session"
    }
}
