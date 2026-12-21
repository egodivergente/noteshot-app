package dev.noteshot.app

import android.app.Application
import dev.noteshot.app.capture.CapturePreferences
import dev.noteshot.app.data.ProjectRepository
import dev.noteshot.app.export.ExportCache
import dev.noteshot.app.export.ExportFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class NoteShotApp : Application() {
    lateinit var repo: ProjectRepository
        private set
    lateinit var prefs: CapturePreferences
        private set

    /** Scope for work that must outlive a single screen (e.g. writing the base PNG). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        repo = ProjectRepository(File(filesDir, "projects"))
        prefs = CapturePreferences(this)
        // A shared ZIP must outlive the share sheet (the receiver reads it later), so it is
        // removed here, on a later start, instead of right after sharing.
        appScope.launch {
            runCatching { ExportCache.deleteStale(File(cacheDir, "exports"), System.currentTimeMillis()) }
        }
    }

    private val appPrefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    /** Last choice of "delete captures after exporting". On by default: exporting empties the project. */
    var deleteAfterExport: Boolean
        get() = appPrefs.getBoolean(KEY_DELETE_AFTER, true)
        set(value) = appPrefs.edit().putBoolean(KEY_DELETE_AFTER, value).apply()

    /** Last export format chosen (ZIP of images or PDF guide). */
    var exportFormat: ExportFormat
        get() = ExportFormat.of(appPrefs.getString(KEY_EXPORT_FORMAT, null))
        set(value) = appPrefs.edit().putString(KEY_EXPORT_FORMAT, value.extension).apply()

    private companion object {
        const val KEY_DELETE_AFTER = "delete_after_export"
        const val KEY_EXPORT_FORMAT = "export_format"
    }
}
