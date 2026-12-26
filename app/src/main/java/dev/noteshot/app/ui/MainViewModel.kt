package dev.noteshot.app.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.editor.LayerRenderer
import dev.noteshot.app.export.ExportFormat
import dev.noteshot.app.export.ExportItem
import dev.noteshot.app.export.ExportNaming
import dev.noteshot.app.export.ExportPdf
import dev.noteshot.app.export.ExportZip
import dev.noteshot.app.export.ImageShare
import dev.noteshot.app.export.MarkCrops
import dev.noteshot.app.export.Marks
import dev.noteshot.app.model.CaptureData
import dev.noteshot.app.model.ProjectData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

data class ProjectRow(
    val project: ProjectData,
    val captureCount: Int,
    val lastUpdated: Long,
    val active: Boolean,
    val coverCaptureId: String?,
)

/** State for the projects list and the project (capture grid) screens. */
class MainViewModel(private val app: NoteShotApp) : ViewModel() {
    private val repo get() = app.repo

    var rows by mutableStateOf<List<ProjectRow>>(emptyList()); private set

    /** Project currently open in the capture grid, or null for the projects list. */
    var openId by mutableStateOf<String?>(null); private set
    var openProject by mutableStateOf<ProjectData?>(null); private set
    var captures by mutableStateOf<List<CaptureData>>(emptyList()); private set

    /** Remembered between exports. */
    var deleteAfterExport by mutableStateOf(app.deleteAfterExport); private set

    fun chooseDeleteAfterExport(on: Boolean) {
        deleteAfterExport = on
        app.deleteAfterExport = on
    }

    var exportFormat by mutableStateOf(app.exportFormat); private set

    fun chooseExportFormat(format: ExportFormat) {
        exportFormat = format
        app.exportFormat = format
    }

    fun setCaption(projectId: String, captureId: String, caption: String) =
        io { repo.setCaption(projectId, captureId, caption.trim()) }

    fun moveCapture(projectId: String, captureId: String, delta: Int) =
        io { repo.moveCapture(projectId, captureId, delta) }

    fun open(projectId: String?) {
        openId = projectId
        refresh()
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val activeId = repo.getActiveId()
            val list = repo.listProjects().map { p ->
                val caps = repo.listCaptures(p.id)
                ProjectRow(p, caps.size, repo.lastUpdated(p.id), p.id == activeId, caps.lastOrNull()?.id)
            }.sortedByDescending { it.lastUpdated }
            val id = openId
            val project = id?.let { repo.readProject(it) }
            val caps = if (project != null) repo.listCaptures(project.id) else emptyList()
            withContext(Dispatchers.Main) {
                rows = list
                openProject = project
                captures = caps
                if (id != null && project == null) openId = null // project vanished
            }
        }
    }

    private fun io(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { block() } // e.g. disk full: the list is refreshed with whatever is on disk
            refresh()
        }
    }

    /** A project made by hand is the one its author is about to use, so the next captures go there. */
    fun createProject(name: String) = io { repo.setActive(repo.createProject(name.trim()).id) }

    fun renameProject(id: String, name: String) = io { repo.renameProject(id, name.trim()) }

    fun setActive(id: String) = io { repo.setActive(id) }

    fun deleteProject(id: String) = io {
        val wasActive = repo.getActiveId() == id
        repo.deleteProject(id)
        if (wasActive) {
            repo.listProjects().maxByOrNull { repo.lastUpdated(it.id) }?.let { repo.setActive(it.id) }
        }
    }

    fun deleteCapture(projectId: String, captureId: String) = io { repo.deleteCapture(projectId, captureId) }

    /**
     * Captures written into the last shared export: the only ones the confirmation may delete. One
     * with marks still unsaved in the editor is left out, because the export does not have them.
     */
    var sharedCaptureIds by mutableStateOf<List<String>>(emptyList())
        private set

    /** Deletes what the last shared export contained; captures added since then are kept. */
    fun deleteSharedCaptures(projectId: String) {
        val ids = sharedCaptureIds
        sharedCaptureIds = emptyList()
        io { ids.filterNot { repo.hasDraft(projectId, it) }.forEach { id -> runCatching { repo.deleteCapture(projectId, id) } } }
    }

    fun imageFile(projectId: String, captureId: String): File = repo.imageFile(projectId, captureId)

    fun exportName(project: ProjectData): String =
        ExportNaming.fileName(project.name, System.currentTimeMillis(), exportFormat)

    /** Each capture with its marks as data: the notes of its numbers and where every mark is. */
    private fun items(projectId: String, captures: List<CaptureData>) =
        captures.map {
            val file = repo.imageFile(projectId, it.id)
            ExportItem(
                file,
                it.createdAt,
                it.caption,
                // Only the flattened image has the marks drawn on it; the base would get cuts
                // and positions of marks that are not there, hidden areas included.
                if (file.name.endsWith(".base.png")) null else Marks.of(it.layers, it.width, it.height, LayerRenderer::textBounds),
            )
        }

    private fun write(out: OutputStream, format: ExportFormat, project: ProjectData, captures: List<CaptureData>) {
        when (format) {
            ExportFormat.Zip -> ExportZip.write(out, items(project.id, captures), crops = MarkCrops::pngs)
            ExportFormat.Pdf -> ExportPdf.write(out, project.name, items(project.id, captures))
        }
    }

    /**
     * Copies the captures as 001.png, 002.png… into the export cache, in creation order, and returns
     * them with the text to share (header + one line per capture that has a note, then the notes of
     * its numbers). The enlarged cuts stay in the ZIP: a chat takes few files. Like [buildExport],
     * it sets exportedAt and remembers what was shared, so the delete-after-sharing question still works.
     * Null when there is nothing to share or a copy fails.
     */
    suspend fun buildImageShare(projectId: String, header: (Int) -> String): ImageShare? = withContext(Dispatchers.IO) {
        val dir = File(app.cacheDir, "exports")
        runCatching {
            repo.readProject(projectId) ?: return@runCatching null
            val captures = repo.listCaptures(projectId)
            if (captures.isEmpty()) return@runCatching null
            dir.apply {
                mkdirs()
                listFiles()?.forEach { it.delete() } // keep only the latest export
            }
            val files = captures.mapIndexed { i, capture ->
                File(dir, ExportNaming.imageName(i + 1)).also { repo.imageFile(projectId, capture.id).copyTo(it, overwrite = true) }
            }
            runCatching { repo.markExported(projectId, System.currentTimeMillis()) }
            val complete = captures.map { it.id }.filterNot { repo.hasDraft(projectId, it) }
            withContext(Dispatchers.Main) { sharedCaptureIds = complete }
            val numberNotes = captures.map { Marks.of(it.layers, it.width, it.height).numberNotes }
            ImageShare(files, ExportNaming.shareText(header(captures.size), captures.map { it.caption }, numberNotes))
        }.onFailure { dir.listFiles()?.forEach { it.delete() } } // no partial copies left in the cache
            .getOrNull()
    }

    /** Builds `<project>_<yyyyMMdd-HHmm>.<zip|pdf>` in the cache and sets exportedAt. Null when it cannot be written. */
    suspend fun buildExport(projectId: String): File? = withContext(Dispatchers.IO) {
        runCatching {
            val project = repo.readProject(projectId) ?: return@runCatching null
            val format = exportFormat
            val dir = File(app.cacheDir, "exports").apply {
                mkdirs()
                listFiles()?.forEach { it.delete() } // keep only the latest export
            }
            val now = System.currentTimeMillis()
            val file = File(dir, ExportNaming.fileName(project.name, now, format))
            val captures = repo.listCaptures(projectId)
            runCatching { FileOutputStream(file).use { write(it, format, project, captures) } }
                .onFailure { file.delete() } // no partial file left in the cache
                .getOrThrow()
            runCatching { repo.markExported(projectId, now) }
            val complete = captures.map { it.id }.filterNot { repo.hasDraft(projectId, it) }
            withContext(Dispatchers.Main) { sharedCaptureIds = complete }
            file
        }.getOrNull()
    }

    /**
     * Writes the export to a document chosen by the user. Here the app does know the file was written,
     * so with [deleteAfter] exactly the exported captures are removed without asking again, except
     * those with marks still unsaved in the editor. Returns the number of captures removed, or null
     * on failure (nothing is deleted then).
     */
    suspend fun saveExportTo(projectId: String, uri: Uri, deleteAfter: Boolean): Int? = withContext(Dispatchers.IO) {
        // Phase 1: write. Only a failure here may remove the document (a truncated file must not
        // look like a good export).
        val written = runCatching {
            val project = repo.readProject(projectId) ?: error("no project")
            val captures = repo.listCaptures(projectId)
            val out = app.contentResolver.openOutputStream(uri, "w") ?: error("no output stream")
            out.use { write(it, exportFormat, project, captures) }
            captures
        }.getOrNull()
        if (written == null) {
            runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
            refresh()
            return@withContext null
        }
        // Phase 2: the file is complete and is never touched again, whatever fails from here on.
        runCatching { repo.markExported(projectId, System.currentTimeMillis()) }
        val removable = if (deleteAfter) written.filterNot { repo.hasDraft(projectId, it.id) } else emptyList()
        removable.forEach { runCatching { repo.deleteCapture(projectId, it.id) } }
        refresh()
        removable.size
    }
}
