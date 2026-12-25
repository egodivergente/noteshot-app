package dev.noteshot.app.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.model.CaptureData
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** The note box offered after a quick capture: the capture is kept whatever is done with the box. Runs on a device. */
@RunWith(AndroidJUnit4::class)
class QuickNoteTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoteShotApp
    private lateinit var projectId: String
    private lateinit var captureId: String
    private lateinit var scenario: ActivityScenario<QuickNoteActivity>

    @Before
    fun openBox() {
        projectId = app.repo.createProject("quick-note-test").id
        captureId = UUID.randomUUID().toString()
        val bitmap = Bitmap.createBitmap(72, 128, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
        app.repo.writeBase(projectId, captureId, bitmap)
        app.repo.saveCapture(CaptureData(captureId, projectId, System.currentTimeMillis(), 72, 128))
        scenario = ActivityScenario.launch(QuickNoteActivity.intent(app, projectId, captureId, "quick-note-test"))
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(QUICK_NOTE_FIELD_TAG).fetchSemanticsNodes().isNotEmpty() }
    }

    @After
    fun cleanUp() {
        scenario.close()
        app.repo.deleteProject(projectId)
    }

    private fun label(id: Int) = app.getString(id)
    private fun closed() = scenario.state == Lifecycle.State.DESTROYED
    private fun caption() = app.repo.loadCapture(projectId, captureId)?.caption

    @Test
    fun boxSaysWhereTheCaptureWentAndSavesTheNote() {
        rule.onNodeWithText(app.getString(R.string.quick_note_saved, "quick-note-test")).assertExists()
        rule.onNodeWithText(label(R.string.quick_note_save)).assertIsNotEnabled() // nothing to save yet
        rule.onNodeWithTag(QUICK_NOTE_FIELD_TAG).performTextInput("  falta el icono  ")
        rule.onNodeWithText(label(R.string.quick_note_save)).performClick()
        rule.waitUntil(10_000) { caption() == "falta el icono" }
        rule.waitUntil(10_000) { closed() }
    }

    @Test
    fun skippingKeepsTheCaptureWithoutANote() {
        rule.onNodeWithTag(QUICK_NOTE_FIELD_TAG).performTextInput("me arrepiento")
        rule.onNodeWithText(label(R.string.quick_note_skip)).performClick()
        rule.waitUntil(10_000) { closed() }
        assertEquals("", caption())
        assertTrue(app.repo.imageFile(projectId, captureId).exists())
    }

    @Test
    fun leavingForAnotherAppKeepsWhatWasWritten() {
        rule.onNodeWithTag(QUICK_NOTE_FIELD_TAG).performTextInput("a medias")
        rule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        rule.waitUntil(10_000) { caption() == "a medias" }
        rule.waitUntil(10_000) { closed() } // it does not wait in the background
    }
}
