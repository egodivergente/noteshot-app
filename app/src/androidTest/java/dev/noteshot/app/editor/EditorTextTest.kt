package dev.noteshot.app.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.model.CaptureData
import dev.noteshot.app.model.StrokeLayer
import dev.noteshot.app.model.TextLayer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Texts of several lines, their size, and deleting texts and strokes. Runs on a device. */
@RunWith(AndroidJUnit4::class)
class EditorTextTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoteShotApp
    private lateinit var projectId: String
    private lateinit var captureId: String
    private lateinit var scenario: ActivityScenario<EditorActivity>

    @Before
    fun openEditor() {
        projectId = app.repo.createProject("text-test").id
        captureId = UUID.randomUUID().toString()
        val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
        app.repo.writeBase(projectId, captureId, bitmap)
        app.repo.saveCapture(CaptureData(captureId, projectId, System.currentTimeMillis(), W, H))
        scenario = ActivityScenario.launch(EditorActivity.intent(app, projectId, captureId, isNew = false))
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(CANVAS_TAG).fetchSemanticsNodes().isNotEmpty() }
    }

    @After
    fun cleanUp() {
        scenario.close()
        app.repo.deleteProject(projectId)
    }

    private fun label(id: Int) = app.getString(id)
    private fun tool(id: Int) = rule.onNodeWithText(label(id)).performClick()
    private fun button(id: Int) = rule.onNodeWithContentDescription(label(id))
    private fun canvas() = rule.onNodeWithTag(CANVAS_TAG)
    private fun field() = rule.onNodeWithTag(TEXT_FIELD_TAG)

    private fun write(text: String, at: Offset = Offset(0f, 0f)) {
        canvas().performTouchInput { click(center + at) }
        field().performTextInput(text)
    }

    private fun savedLayers(): CaptureData {
        rule.onNodeWithText(label(R.string.editor_save)).performClick()
        rule.waitUntil(10_000) { app.repo.imageFile(projectId, captureId).exists() && !app.repo.loadCapture(projectId, captureId)?.layers.isNullOrEmpty() }
        return app.repo.loadCapture(projectId, captureId)!!
    }

    @Test
    fun longTextWithLineBreaksIsSavedWhole() {
        tool(R.string.tool_text)
        write("Cuando pulso una tarjeta aparece esto siempre, y no deja variar el tamaño\nSegunda línea", Offset(200f, 0f))
        button(R.string.text_done).performClick()
        val text = savedLayers().layers.single() as TextLayer
        assertTrue(text.text.contains('\n'))
        val b = LayerRenderer.textBounds(text)
        assertTrue("bounds $b", b.left >= 0f && b.top >= 0f && b.right <= W && b.bottom <= H)
        // Nothing of the text touches the sides of the saved image.
        val flat = BitmapFactory.decodeFile(app.repo.imageFile(projectId, captureId).path)
        for (y in 0 until H) for (x in listOf(0, W - 1)) assertEquals(Color.DKGRAY, flat.getPixel(x, y))
    }

    @Test
    fun sizeControlResizesTheSelectedText() {
        tool(R.string.tool_text)
        write("hola")
        button(R.string.text_done).performClick()
        button(R.string.text_size).performSemanticsAction(SemanticsActions.SetProgress) { it(48f) }
        rule.waitForIdle()
        assertEquals(48f * W / 360f, (savedLayers().layers.single() as TextLayer).size, 3f)
    }

    @Test
    fun tapOutsideConfirmsWithoutOpeningAnotherText() {
        tool(R.string.tool_text)
        write("uno\ndos")
        canvas().performTouchInput { click(center - Offset(0f, 400f)) }
        rule.onAllNodesWithTag(TEXT_FIELD_TAG).assertCountEquals(0)
        assertEquals("uno\ndos", (savedLayers().layers.single() as TextLayer).text)
    }

    @Test
    fun editingAgainKeepsWhatWasWritten() {
        tool(R.string.tool_text)
        write("hola")
        button(R.string.text_done).performClick()
        canvas().performTouchInput { click(center + Offset(20f, 20f)) }
        field().performTextInput(" mundo")
        canvas().performTouchInput { click(center - Offset(0f, 400f)) }
        assertEquals("hola mundo", (savedLayers().layers.single() as TextLayer).text)
    }

    @Test
    fun deleteButtonRemovesTheText() {
        tool(R.string.tool_text)
        button(R.string.text_delete).assertIsNotEnabled()
        write("hola")
        button(R.string.text_done).performClick()
        button(R.string.text_delete).performClick()
        button(R.string.text_delete).assertIsNotEnabled()
        rule.onNodeWithText(label(R.string.tool_erase)).assertIsNotEnabled()
        button(R.string.editor_undo).performClick()
        rule.onNodeWithText(label(R.string.tool_erase)).assertIsEnabled()
    }

    @Test
    fun eraserRemovesOnlyTheStrokeItTouches() {
        canvas().performTouchInput { swipe(center - Offset(200f, 100f), center + Offset(200f, -100f), 300) }
        canvas().performTouchInput { swipe(center - Offset(200f, -100f), center + Offset(200f, 100f), 300) }
        tool(R.string.tool_erase)
        canvas().performTouchInput { click(center - Offset(0f, 100f)) }
        rule.waitForIdle()
        val left = savedLayers().layers.single() as StrokeLayer
        assertTrue(left.points.first().y > H / 2f)
    }

    private companion object {
        const val W = 720
        const val H = 1280
    }
}
