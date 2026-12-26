package dev.noteshot.app.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorModelTest {

    private fun marker(id: Long) = MarkerLayer(id, 10f * id, 20f, 30f)
    private fun stroke(id: Long) = StrokeLayer(id, listOf(Pt(0f, 0f), Pt(5f, 5f)), 0xFF000000.toInt(), 4f)
    private fun text(id: Long) = TextLayer(id, "hola", 1f, 2f, 0xFFFFFFFF.toInt(), 20f)

    @Test
    fun startsEmptyAndClean() {
        val m = EditorModel()
        assertTrue(m.layers.isEmpty())
        assertFalse(m.canUndo)
        assertFalse(m.canRedo)
        assertFalse(m.isDirty)
    }

    @Test
    fun addMakesDirtyAndUndoable() {
        val m = EditorModel()
        m.add(stroke(1))
        assertEquals(1, m.layers.size)
        assertTrue(m.isDirty)
        assertTrue(m.canUndo)
    }

    @Test
    fun undoRedoRoundTrip() {
        val m = EditorModel()
        m.add(stroke(1))
        m.add(text(2))
        assertTrue(m.undo())
        assertEquals(listOf<Layer>(stroke(1)), m.layers)
        assertTrue(m.canRedo)
        assertTrue(m.redo())
        assertEquals(listOf(stroke(1), text(2)), m.layers)
        assertFalse(m.canRedo)
    }

    @Test
    fun newActionClearsRedo() {
        val m = EditorModel()
        m.add(stroke(1))
        m.undo()
        m.add(text(1))
        assertFalse(m.canRedo)
        assertFalse(m.redo())
    }

    @Test
    fun undoOnEmptyHistoryReturnsFalse() {
        val m = EditorModel()
        assertFalse(m.undo())
        assertFalse(m.redo())
    }

    @Test
    fun undoBackToSavedStateIsClean() {
        val m = EditorModel()
        m.add(stroke(1))
        m.markSaved()
        assertFalse(m.isDirty)
        m.add(text(2))
        assertTrue(m.isDirty)
        m.undo()
        assertFalse(m.isDirty)
    }

    @Test
    fun draftRestoredAsDirtyAgainstSaved() {
        val m = EditorModel(initial = listOf(stroke(1)), saved = emptyList())
        assertTrue(m.isDirty)
        assertFalse(m.canUndo)
    }

    @Test
    fun nextIdIsUnique() {
        val m = EditorModel()
        assertEquals(1L, m.nextId())
        m.add(stroke(m.nextId()))
        m.add(stroke(m.nextId()))
        assertEquals(listOf(1L, 2L), m.layers.map { it.id })
        assertEquals(3L, m.nextId())
    }

    @Test
    fun markersAreNumberedInOrder() {
        val m = EditorModel()
        assertEquals(1, m.nextMarkerNumber())
        m.add(marker(1))
        m.add(stroke(2))
        m.add(marker(3))
        assertEquals(1, m.markerNumber(1))
        assertEquals(2, m.markerNumber(3))
        assertNull(m.markerNumber(2))
        assertEquals(3, m.nextMarkerNumber())
    }

    @Test
    fun deletingMarkerRenumbersTheRest() {
        val m = EditorModel()
        m.add(marker(1))
        m.add(marker(2))
        m.add(marker(3))
        m.remove(2)
        assertEquals(1, m.markerNumber(1))
        assertEquals(2, m.markerNumber(3))
        assertEquals(3, m.nextMarkerNumber())
        m.undo()
        assertEquals(3, m.markerNumber(3))
    }

    @Test
    fun previewDragIsASingleUndoStep() {
        val m = EditorModel()
        m.add(text(1))
        for (i in 1..10) m.previewReplace(text(1).copy(x = i.toFloat()))
        m.commitPreview()
        assertEquals(10f, (m.layers[0] as TextLayer).x)
        m.undo()
        assertEquals(1f, (m.layers[0] as TextLayer).x)
        m.undo()
        assertTrue(m.layers.isEmpty())
    }

    @Test
    fun cancelPreviewRestoresLayers() {
        val m = EditorModel()
        m.add(text(1))
        m.previewReplace(text(1).copy(x = 99f))
        m.cancelPreview()
        assertEquals(1f, (m.layers[0] as TextLayer).x)
        assertFalse(m.canRedo)
    }

    @Test
    fun replaceIsUndoable() {
        val m = EditorModel()
        m.add(text(1))
        m.replace(text(1).copy(text = "adiós"))
        assertEquals("adiós", (m.layers[0] as TextLayer).text)
        m.undo()
        assertEquals("hola", (m.layers[0] as TextLayer).text)
    }

    @Test
    fun identicalChangeDoesNotCreateHistory() {
        val m = EditorModel()
        m.add(text(1))
        m.undo()
        m.redo()
        m.replace(text(1))
        m.undo()
        assertTrue(m.layers.isEmpty())
    }

    @Test
    fun addAllIsOneUndoStep() {
        val m = EditorModel()
        m.addAll(listOf(HoleLayer(1, listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f)), 0), PieceLayer(2, "k", 0f, 0f, 1f, 2, 2)))
        assertEquals(2, m.layers.size)
        m.undo()
        assertTrue(m.layers.isEmpty())
        m.redo()
        assertEquals(2, m.layers.size)
    }

    @Test
    fun holeAndPieceSurviveJsonRoundTrip() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val data = CaptureData(
            "c", "p", 1L, 10, 10,
            listOf(HoleLayer(1, listOf(Pt(0f, 0f), Pt(5f, 0f), Pt(5f, 5f)), 0xFF112233.toInt()), PieceLayer(2, "abc", 1f, 2f, 1.5f, 4, 4)),
        )
        assertEquals(data, json.decodeFromString<CaptureData>(json.encodeToString(data)))
    }

    @Test
    fun layersSurviveJsonRoundTrip() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val data = CaptureData(
            id = "c1", projectId = "p1", createdAt = 123L, width = 1440, height = 3120,
            layers = listOf(stroke(1), text(2), marker(3)),
        )
        val decoded = json.decodeFromString<CaptureData>(json.encodeToString(data))
        assertEquals(data, decoded)
    }

    @Test
    fun eraserPassIsOneAction() {
        val m = EditorModel()
        m.add(stroke(1))
        m.add(text(2))
        m.add(marker(3))
        m.previewRemove(1)
        m.previewRemove(2)
        m.commitPreview()
        assertEquals(listOf<Layer>(marker(3)), m.layers)
        assertTrue(m.undo())
        assertEquals(listOf(stroke(1), text(2), marker(3)), m.layers)
    }

    @Test
    fun cancelledEraserPassRestoresEverything() {
        val m = EditorModel(listOf(stroke(1), text(2)))
        m.previewRemove(1)
        m.cancelPreview()
        assertEquals(listOf(stroke(1), text(2)), m.layers)
        assertFalse(m.canUndo)
    }

    @Test
    fun markerSavedBefore120StillLoadsWithoutANote() {
        val old = """{"id":3,"x":30.0,"y":20.0,"radius":30.0}"""
        assertEquals(marker(3), Json.decodeFromString(MarkerLayer.serializer(), old))
        assertEquals("", marker(3).note)
    }

    @Test
    fun markerNoteSurvivesJsonRoundTrip() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val data = CaptureData("c", "p", 1L, 10, 10, listOf(marker(1).copy(note = "más grande\ny \"centrado\"")), caption = "paso 1")
        assertEquals(data, json.decodeFromString<CaptureData>(json.encodeToString(data)))
    }

    @Test
    fun writingTheNoteOfANumberIsOneAction() {
        val m = EditorModel()
        m.add(marker(1))
        m.add(marker(2))
        m.markSaved()
        "más".indices.forEach { m.previewReplace(marker(2).copy(note = "más".substring(0, it + 1))) }
        m.commitPreview()
        assertEquals("más", (m.layers[1] as MarkerLayer).note)
        assertTrue(m.isDirty) // a note alone is a change worth saving
        assertEquals(2, m.markerNumber(2)) // and it does not renumber anything
        assertTrue(m.undo())
        assertEquals(listOf<Layer>(marker(1), marker(2)), m.layers)
        assertFalse(m.isDirty)
    }

    @Test
    fun aNoteLeftAsItWasIsNotAnAction() {
        val m = EditorModel()
        m.add(marker(1))
        m.previewReplace(marker(1).copy(note = "x"))
        m.previewReplace(marker(1))
        m.commitPreview()
        assertTrue(m.undo())
        assertTrue(m.layers.isEmpty())
    }

    @Test
    fun textSavedBefore113StillLoads() {
        val old = """{"id":2,"text":"hola","x":1.0,"y":2.0,"color":-1,"size":20.0}"""
        assertEquals(0f, Json.decodeFromString(TextLayer.serializer(), old).wrap, 0f)
    }

    @Test
    fun whatChangesWhileSavingIsStillUnsaved() {
        val m = EditorModel()
        m.add(MarkerLayer(1, 10f, 10f, 5f))
        val written = m.layers
        m.add(MarkerLayer(2, 20f, 20f, 5f))
        m.markSaved(written)
        assertTrue(m.isDirty)
        m.undo()
        assertFalse(m.isDirty)
    }
}
