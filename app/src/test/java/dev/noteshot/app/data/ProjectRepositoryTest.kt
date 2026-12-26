package dev.noteshot.app.data

import dev.noteshot.app.model.CaptureData
import dev.noteshot.app.model.Layer
import dev.noteshot.app.model.MarkerLayer
import dev.noteshot.app.model.Pt
import dev.noteshot.app.model.StrokeLayer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

/** What the editor leaves on disk: the draft of unsaved work and the caption of the capture. */
class ProjectRepositoryTest {

    private val root = kotlin.io.path.createTempDirectory("noteshot-repo").toFile()
    private val repo = ProjectRepository(root)
    private val layers: List<Layer> = listOf(
        StrokeLayer(1, listOf(Pt(0f, 0f), Pt(5f, 5f)), 0xFF000000.toInt(), 4f),
        MarkerLayer(2, 10f, 20f, 30f, "más grande"),
    )

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun draftKeepsTheLayersTheNotesAndTheCaption() {
        repo.writeDraft("p", "c", layers, "Abre Ajustes")
        assertEquals(EditorDraft(layers, "Abre Ajustes"), repo.readDraft("p", "c"))
    }

    @Test
    fun draftSaysWhenTheCaptionWasNotTouched() {
        repo.writeDraft("p", "c", layers)
        assertEquals(EditorDraft(layers, null), repo.readDraft("p", "c"))
        // An emptied caption is a change too, and it is not confused with "not touched".
        repo.writeDraft("p", "c", layers, "")
        assertEquals("", repo.readDraft("p", "c")?.caption)
    }

    @Test
    fun draftWrittenBefore120IsStillRead() {
        File(root, "p").mkdirs()
        File(root, "p/c.draft.json").writeText(
            """[{"type":"stroke","id":1,"points":[{"x":0.0,"y":0.0},{"x":5.0,"y":5.0}],"color":-16777216,"width":4.0},""" +
                """{"type":"marker","id":2,"x":10.0,"y":20.0,"radius":30.0}]""",
        )
        val draft = repo.readDraft("p", "c")
        assertEquals(listOf(layers[0], MarkerLayer(2, 10f, 20f, 30f)), draft?.layers)
        assertNull(draft?.caption)
    }

    @Test
    fun missingOrBrokenDraftIsNoDraft() {
        assertNull(repo.readDraft("p", "c"))
        File(root, "p/c.draft.json").writeText("{not json")
        assertNull(repo.readDraft("p", "c"))
    }

    @Test
    fun savingKeepsTheCaptionOnDiskUnlessTheEditorChangedIt() {
        val data = CaptureData("c", "p", 1L, 100, 200, caption = "desde el proyecto")
        repo.saveCapture(data)
        assertEquals("desde el proyecto", repo.saveLayers("p", "c", data, layers).caption)
        assertEquals("desde el editor", repo.saveLayers("p", "c", data, layers, "desde el editor").caption)
        assertEquals("", repo.saveLayers("p", "c", data, layers, "").caption)
        assertEquals(layers, repo.loadCapture("p", "c")?.layers)
    }

    @Test
    fun onlyACaptureNobodyWorkedOnIsUntouched() {
        val data = CaptureData("c", "p", 1L, 100, 200)
        assertTrue(repo.isUntouched("p", "c")) // its background write failed
        repo.saveCapture(data)
        assertTrue(repo.isUntouched("p", "c"))
        repo.setCaption("p", "c", "falta el icono")
        assertFalse(repo.isUntouched("p", "c"))
        repo.saveCapture(data.copy(layers = layers))
        assertFalse(repo.isUntouched("p", "c"))
        repo.saveCapture(data)
        File(root, "p/c.png").writeText("saved without marks")
        assertFalse(repo.isUntouched("p", "c"))
    }

    @Test
    fun aDraftIsKnownUntilItIsCleared() {
        assertFalse(repo.hasDraft("p", "c"))
        repo.writeDraft("p", "c", layers)
        assertTrue(repo.hasDraft("p", "c"))
        repo.clearDraft("p", "c")
        assertFalse(repo.hasDraft("p", "c"))
    }

    @Test
    fun aWriteThatFailsKeepsTheFileThatWasThere() {
        val file = File(root, "c.png").apply { writeText("good") }
        val failed = runCatching {
            repo.replace(file) { out ->
                out.write("half".toByteArray())
                throw IOException("disk full")
            }
        }
        assertTrue(failed.isFailure)
        assertEquals("good", file.readText())
        assertEquals(listOf("c.png"), root.list()?.toList())
        repo.replace(file) { it.write("new".toByteArray()) }
        assertEquals("new", file.readText())
    }

    @Test
    fun captionForACaptureThatIsGoneWritesNothing() {
        // The note box of a quick capture can outlive the capture it was opened for.
        repo.setCaption("p", "gone", "una nota")
        assertNull(repo.loadCapture("p", "gone"))
        assertEquals(emptyList<CaptureData>(), repo.listCaptures("p"))
    }

    @Test
    fun captionOfAQuickCaptureIsStored() {
        repo.saveCapture(CaptureData("c", "p", 1L, 100, 200))
        repo.setCaption("p", "c", "falta el icono")
        assertEquals("falta el icono", repo.loadCapture("p", "c")?.caption)
    }
}
