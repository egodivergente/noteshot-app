package dev.noteshot.app.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.model.CaptureData
import dev.noteshot.app.model.MarkerLayer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** The note of each number and the caption written inside the editor. Runs on a device. */
@RunWith(AndroidJUnit4::class)
class EditorNotesTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoteShotApp
    private lateinit var projectId: String
    private lateinit var captureId: String
    private lateinit var scenario: ActivityScenario<EditorActivity>

    @Before
    fun createCapture() {
        projectId = app.repo.createProject("notes-test").id
        captureId = UUID.randomUUID().toString()
        val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
        app.repo.writeBase(projectId, captureId, bitmap)
        app.repo.saveCapture(CaptureData(captureId, projectId, System.currentTimeMillis(), W, H))
        openEditor()
    }

    private fun openEditor() {
        scenario = ActivityScenario.launch(EditorActivity.intent(app, projectId, captureId, isNew = false))
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(CANVAS_TAG).fetchSemanticsNodes().isNotEmpty() }
    }

    @After
    fun cleanUp() {
        scenario.close()
        app.repo.deleteProject(projectId)
    }

    private fun label(id: Int) = app.getString(id)
    private fun canvas() = rule.onNodeWithTag(CANVAS_TAG)
    private fun note() = rule.onNodeWithTag(MARKER_NOTE_TAG)
    private fun written(tag: String) =
        rule.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    /** Hides the keyboard and waits for the tools to come back, so the image is where it was. */
    private fun closeKeyboard() {
        Espresso.closeSoftKeyboard()
        rule.waitUntil(10_000) { rule.onAllNodesWithText(label(R.string.tool_number)).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun numberAt(offset: Offset, text: String) {
        canvas().performTouchInput { click(center + offset) }
        note().performTextInput(text)
        closeKeyboard()
    }

    private fun saved(done: (CaptureData) -> Boolean): CaptureData {
        closeKeyboard()
        rule.onNodeWithText(label(R.string.editor_save)).performClick()
        rule.waitUntil(10_000) { app.repo.loadCapture(projectId, captureId)?.let(done) == true }
        return app.repo.loadCapture(projectId, captureId)!!
    }

    @Test
    fun noteOfANumberIsSavedAndIsNotDrawnOnTheImage() {
        rule.onNodeWithText(label(R.string.tool_number)).performClick()
        // Nothing to write on until there is a number.
        rule.onAllNodesWithTag(MARKER_NOTE_TAG).assertCountEquals(0)
        numberAt(Offset.Zero, "más grande")
        val marker = saved { it.layers.isNotEmpty() }.layers.single() as MarkerLayer
        assertEquals("más grande", marker.note)
        // Where the editor showed the dot of "has a note", the saved image keeps the capture.
        val flat = BitmapFactory.decodeFile(app.repo.imageFile(projectId, captureId).path)
        val x = (marker.x + marker.radius * 0.95f).toInt()
        val y = (marker.y - marker.radius * 0.95f).toInt()
        assertEquals(Color.DKGRAY, flat.getPixel(x, y))
        assertEquals(LayerRenderer.MARKER_COLOR, flat.getPixel((marker.x - marker.radius * 0.75f).toInt(), marker.y.toInt()))
    }

    @Test
    fun tappingANumberBringsBackItsNote() {
        rule.onNodeWithText(label(R.string.tool_number)).performClick()
        numberAt(Offset(0f, -300f), "uno")
        numberAt(Offset(0f, 300f), "dos")
        assertEquals("dos", written(MARKER_NOTE_TAG))
        canvas().performTouchInput { click(center + Offset(0f, -300f)) }
        rule.waitForIdle()
        assertEquals("uno", written(MARKER_NOTE_TAG))
        // Tapping a number selects it: it does not put a third one on top.
        val notes = saved { it.layers.size >= 2 }.layers.map { (it as MarkerLayer).note }
        assertEquals(listOf("uno", "dos"), notes)
    }

    @Test
    fun deletingANumberTakesItsNoteAndUndoBringsBothBack() {
        rule.onNodeWithText(label(R.string.tool_number)).performClick()
        numberAt(Offset.Zero, "sobra")
        rule.onNodeWithContentDescription(label(R.string.number_delete)).performClick()
        rule.onAllNodesWithTag(MARKER_NOTE_TAG).assertCountEquals(0)
        rule.onNodeWithContentDescription(label(R.string.editor_undo)).performClick()
        assertEquals("sobra", (saved { it.layers.isNotEmpty() }.layers.single() as MarkerLayer).note)
    }

    @Test
    fun captionWrittenInTheEditorIsSavedWithTheCapture() {
        rule.onNodeWithTag(CAPTION_FIELD_TAG).performTextInput("Abre Ajustes y pulsa Wi-Fi")
        assertEquals("Abre Ajustes y pulsa Wi-Fi", saved { it.caption.isNotEmpty() }.caption)
    }

    @Test
    fun captionOfTheProjectIsTheOneTheEditorShows() {
        scenario.close()
        app.repo.setCaption(projectId, captureId, "ya escrito")
        openEditor()
        assertEquals("ya escrito", written(CAPTION_FIELD_TAG))
        rule.onNodeWithTag(CAPTION_FIELD_TAG).performTextReplacement("otro pie")
        assertEquals("otro pie", saved { it.caption != "ya escrito" }.caption)
    }

    @Test
    fun emptyingTheCaptionInTheEditorRemovesIt() {
        scenario.close()
        app.repo.setCaption(projectId, captureId, "ya escrito")
        openEditor()
        rule.onNodeWithTag(CAPTION_FIELD_TAG).performTextClearance()
        assertEquals("", saved { it.caption != "ya escrito" }.caption)
    }

    private companion object {
        const val W = 720
        const val H = 1280
    }
}
