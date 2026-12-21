package dev.noteshot.app.editor

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.model.CaptureData
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Two-finger zoom must coexist with the one-finger tools of the editor. Runs on a device. */
@RunWith(AndroidJUnit4::class)
class EditorGesturesTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoteShotApp
    private lateinit var projectId: String
    private lateinit var captureId: String
    private lateinit var scenario: ActivityScenario<EditorActivity>

    @Before
    fun openEditor() {
        val project = app.repo.createProject("gestures-test")
        projectId = project.id
        captureId = UUID.randomUUID().toString()
        val bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
        app.repo.writeBase(projectId, captureId, bitmap)
        app.repo.saveCapture(CaptureData(captureId, projectId, System.currentTimeMillis(), 720, 1280))
        scenario = ActivityScenario.launch(EditorActivity.intent(app, projectId, captureId, isNew = false))
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(CANVAS_TAG).fetchSemanticsNodes().isNotEmpty() }
    }

    @After
    fun cleanUp() {
        scenario.close()
        app.repo.deleteProject(projectId)
    }

    private fun undo() = rule.onNodeWithContentDescription(app.getString(R.string.editor_undo))
    private fun resetShown() = rule.onAllNodesWithText(app.getString(R.string.zoom_reset)).fetchSemanticsNodes().size

    @Test
    fun oneFingerStillDraws() {
        rule.onNodeWithTag(CANVAS_TAG).performTouchInput {
            swipe(center - Offset(150f, 150f), center + Offset(150f, 150f), 300)
        }
        undo().assertIsEnabled()
    }

    @Test
    fun pinchZoomsWithoutDrawingAndResetRestores() {
        assertEquals(0, resetShown())
        rule.onNodeWithTag(CANVAS_TAG).performTouchInput {
            pinch(
                center - Offset(60f, 60f), center - Offset(300f, 300f),
                center + Offset(60f, 60f), center + Offset(300f, 300f),
                400,
            )
        }
        rule.waitForIdle()
        assertEquals(1, resetShown())
        undo().assertIsNotEnabled()
        rule.onNodeWithText(app.getString(R.string.zoom_reset)).performClick()
        rule.waitForIdle()
        assertEquals(0, resetShown())
    }

    @Test
    fun secondFingerDropsTheStrokeInProgress() {
        rule.onNodeWithTag(CANVAS_TAG).performTouchInput {
            down(0, center - Offset(200f, 200f))
            moveBy(0, Offset(40f, 40f))
            moveBy(0, Offset(40f, 40f))
            down(1, center + Offset(200f, 200f))
            moveBy(1, Offset(60f, 60f))
            moveBy(0, Offset(-60f, -60f))
            up(0)
            up(1)
        }
        rule.waitForIdle()
        undo().assertIsNotEnabled()
    }

    @Test
    fun drawingWorksWhileZoomed() {
        rule.onNodeWithTag(CANVAS_TAG).performTouchInput {
            pinch(
                center - Offset(60f, 60f), center - Offset(300f, 300f),
                center + Offset(60f, 60f), center + Offset(300f, 300f),
                400,
            )
        }
        rule.onNodeWithTag(CANVAS_TAG).performTouchInput {
            swipe(center - Offset(100f, 0f), center + Offset(100f, 0f), 300)
        }
        undo().assertIsEnabled()
    }
}
