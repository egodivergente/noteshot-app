package dev.noteshot.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import dev.noteshot.app.model.CaptureData
import dev.noteshot.app.model.CaptureOrder
import dev.noteshot.app.model.Layer
import dev.noteshot.app.model.ProjectData
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/**
 * What the editor had not saved yet: its layers and, when it was changed there, the caption
 * ([caption] is null when the editor left it as it was).
 */
@Serializable
data class EditorDraft(val layers: List<Layer>, val caption: String? = null)

/**
 * App-private storage. Layout:
 * ```
 * projects/<projectId>/project.json
 * projects/<projectId>/<captureId>.json        capture metadata + layers
 * projects/<projectId>/<captureId>.base.png    untouched capture
 * projects/<projectId>/<captureId>.png         flattened result written on save
 * projects/<projectId>/<captureId>.draft.json  unsaved layers and caption (process-death recovery)
 * ```
 * All methods do blocking file IO; call them off the main thread when possible.
 * Nothing here logs image data or text.
 */
class ProjectRepository(private val root: File) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private val layersSerializer = ListSerializer(Layer.serializer())

    init {
        root.mkdirs()
    }

    // ---- projects ----

    fun getOrCreateActiveProject(): ProjectData {
        synchronized(lock) {
            val activeId = File(root, ACTIVE_FILE).takeIf { it.exists() }?.readText()?.trim()
            val active = if (activeId.isNullOrEmpty()) null else readProject(activeId)
            if (active != null) return active
            val project = listProjects().firstOrNull { it.name == DEFAULT_PROJECT_NAME }
                ?: createProject(DEFAULT_PROJECT_NAME)
            setActive(project.id)
            return project
        }
    }

    fun listProjects(): List<ProjectData> =
        (root.listFiles { f -> f.isDirectory } ?: emptyArray())
            .mapNotNull { readProject(it.name) }
            .sortedBy { it.createdAt }

    fun createProject(name: String): ProjectData = synchronized(lock) {
        val project = ProjectData(UUID.randomUUID().toString(), name, System.currentTimeMillis())
        writeProject(project)
        project
    }

    fun setActive(projectId: String) = synchronized(lock) {
        writeAtomic(File(root, ACTIVE_FILE), projectId.toByteArray())
    }

    fun readProject(projectId: String): ProjectData? = runCatching {
        json.decodeFromString<ProjectData>(File(root, "$projectId/$PROJECT_FILE").readText())
    }.getOrNull()

    fun writeProject(project: ProjectData) = synchronized(lock) {
        writeAtomic(File(projectDir(project.id), PROJECT_FILE), json.encodeToString(project).toByteArray())
    }

    // ---- project management ----

    fun getActiveId(): String? =
        File(root, ACTIVE_FILE).takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }

    fun renameProject(projectId: String, name: String) {
        synchronized(lock) {
            val project = readProject(projectId) ?: return
            writeProject(project.copy(name = name))
        }
    }

    fun markExported(projectId: String, timeMillis: Long) {
        synchronized(lock) {
            val project = readProject(projectId) ?: return
            writeProject(project.copy(exportedAt = timeMillis))
        }
    }

    fun deleteProject(projectId: String) {
        synchronized(lock) {
            File(root, projectId).deleteRecursively()
            if (getActiveId() == projectId) File(root, ACTIVE_FILE).delete()
        }
    }

    /** Most recent modification of the project's metadata or captures. */
    fun lastUpdated(projectId: String): Long =
        (File(root, projectId).listFiles() ?: emptyArray())
            .filter { it.name.endsWith(".json") && !it.name.endsWith(".draft.json") }
            .maxOfOrNull { it.lastModified() } ?: 0L

    /** Image to show or export for a capture: the flattened PNG, or the base if never saved. */
    fun imageFile(projectId: String, captureId: String): File {
        val dir = projectDir(projectId)
        return File(dir, "$captureId.png").takeIf { it.exists() } ?: File(dir, "$captureId.base.png")
    }

    /**
     * The centre of the capture at exactly [width] × [height] pixels. Decoding stops one power of two
     * above that size and the rest is a filtered scale, so small text stays legible in the grid.
     */
    fun loadThumbnail(projectId: String, captureId: String, width: Int, height: Int): Bitmap? {
        val file = imageFile(projectId, captureId)
        if (width <= 0 || height <= 0 || !file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) sample *= 2
        val source = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = maxOf(width / source.width.toFloat(), height / source.height.toFloat())
        val matrix = Matrix().apply {
            setScale(scale, scale)
            // Near the top, just past the status bar: that is where a screen says what it is.
            postTranslate((width - source.width * scale) / 2f, (height - source.height * scale) * 0.08f)
        }
        val thumbnail = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(thumbnail).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        source.recycle()
        return thumbnail
    }

    // ---- captures ----

    fun writeBase(projectId: String, captureId: String, bitmap: Bitmap) =
        writePng(File(projectDir(projectId), "$captureId.base.png"), bitmap)

    fun hasBase(projectId: String, captureId: String): Boolean =
        File(projectDir(projectId), "$captureId.base.png").exists()

    fun saveFlattened(projectId: String, captureId: String, bitmap: Bitmap) =
        writePng(File(projectDir(projectId), "$captureId.png"), bitmap)

    fun saveCapture(data: CaptureData) = synchronized(lock) {
        writeAtomic(File(projectDir(data.projectId), "${data.id}.json"), json.encodeToString(data).toByteArray())
    }

    /**
     * Stores the editor's layers on top of whatever is on disk now, in one step, so a caption or an
     * order changed while the editor was open is not overwritten. [caption] replaces the one on
     * disk only when the editor changed it (null leaves it alone). [fallback] is used for a capture
     * that has no metadata yet.
     */
    fun saveLayers(
        projectId: String,
        captureId: String,
        fallback: CaptureData,
        layers: List<Layer>,
        caption: String? = null,
    ): CaptureData = synchronized(lock) {
        val current = loadCapture(projectId, captureId) ?: fallback
        current.copy(layers = layers, caption = caption ?: current.caption).also { saveCapture(it) }
    }

    fun loadCapture(projectId: String, captureId: String): CaptureData? = runCatching {
        json.decodeFromString<CaptureData>(File(projectDir(projectId), "$captureId.json").readText())
    }.getOrNull()

    fun loadBase(projectId: String, captureId: String): Bitmap? =
        BitmapFactory.decodeFile(File(projectDir(projectId), "$captureId.base.png").path)

    fun listCaptures(projectId: String): List<CaptureData> =
        (projectDir(projectId).listFiles() ?: emptyArray())
            .filter { it.name.endsWith(".json") && it.name != PROJECT_FILE && !it.name.endsWith(".draft.json") }
            .mapNotNull { f -> runCatching { json.decodeFromString<CaptureData>(f.readText()) }.getOrNull() }
            .let { CaptureOrder.sorted(it) }

    fun setCaption(projectId: String, captureId: String, caption: String) = synchronized(lock) {
        val data = loadCapture(projectId, captureId) ?: return@synchronized
        saveCapture(data.copy(caption = caption))
    }

    /** Moves a capture one place earlier ([delta] = -1) or later (+1) in its project. */
    fun moveCapture(projectId: String, captureId: String, delta: Int) = synchronized(lock) {
        CaptureOrder.move(listCaptures(projectId), captureId, delta).forEach { saveCapture(it) }
    }

    fun deleteCapture(projectId: String, captureId: String) {
        val dir = projectDir(projectId)
        listOf("$captureId.json", "$captureId.base.png", "$captureId.png", "$captureId.draft.json")
            .forEach { File(dir, it).delete() }
        prunePieces(projectId, captureId, emptySet())
    }

    /**
     * Whether the capture holds nothing but the screen as it was taken: never saved from the editor
     * and without a caption. Only then may leaving its first editor take it away.
     */
    fun isUntouched(projectId: String, captureId: String): Boolean {
        if (File(projectDir(projectId), "$captureId.png").exists()) return false
        val data = loadCapture(projectId, captureId) ?: return true
        return data.layers.isEmpty() && data.caption.isEmpty()
    }

    // ---- selection pieces ----

    fun writePiece(projectId: String, captureId: String, key: String, bitmap: Bitmap) =
        writePng(File(projectDir(projectId), "$captureId.piece-$key.png"), bitmap)

    fun loadPiece(projectId: String, captureId: String, key: String): Bitmap? =
        BitmapFactory.decodeFile(File(projectDir(projectId), "$captureId.piece-$key.png").path)

    /** Deletes piece PNGs of this capture whose key is not in [keep]. */
    fun prunePieces(projectId: String, captureId: String, keep: Set<String>) {
        val prefix = "$captureId.piece-"
        (projectDir(projectId).listFiles() ?: emptyArray())
            .filter { it.name.startsWith(prefix) && it.name.endsWith(".png") }
            .filter { it.name.removePrefix(prefix).removeSuffix(".png") !in keep }
            .forEach { it.delete() }
    }

    // ---- drafts ----

    fun writeDraft(projectId: String, captureId: String, layers: List<Layer>, caption: String? = null) =
        writeAtomic(
            File(projectDir(projectId), "$captureId.draft.json"),
            json.encodeToString(EditorDraft(layers, caption)).toByteArray(),
        )

    /** Reads a draft. Up to 1.1.3 a draft was just the list of layers; those are still understood. */
    fun readDraft(projectId: String, captureId: String): EditorDraft? = runCatching {
        val element = json.parseToJsonElement(File(projectDir(projectId), "$captureId.draft.json").readText())
        if (element is JsonArray) {
            EditorDraft(json.decodeFromJsonElement(layersSerializer, element))
        } else {
            json.decodeFromJsonElement(EditorDraft.serializer(), element)
        }
    }.getOrNull()

    /** Whether an editor left marks or a caption that are not saved, and so not in an export either. */
    fun hasDraft(projectId: String, captureId: String): Boolean =
        File(projectDir(projectId), "$captureId.draft.json").exists()

    fun clearDraft(projectId: String, captureId: String) {
        File(projectDir(projectId), "$captureId.draft.json").delete()
    }

    // ---- helpers ----

    private fun projectDir(projectId: String): File = File(root, projectId).also { it.mkdirs() }

    private fun writePng(target: File, bitmap: Bitmap) = replace(target) { out ->
        // compress() answers false instead of throwing when it runs out of space.
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) throw IOException("PNG not written")
    }

    private fun writeAtomic(target: File, bytes: ByteArray) = replace(target) { it.write(bytes) }

    /** Writes next to [target] and takes its place only once complete, so a failure leaves the old file. */
    internal fun replace(target: File, write: (FileOutputStream) -> Unit) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        try {
            FileOutputStream(tmp).use(write)
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        const val DEFAULT_PROJECT_NAME = "General"
        private const val PROJECT_FILE = "project.json"
        private const val ACTIVE_FILE = "active.txt"
    }
}
