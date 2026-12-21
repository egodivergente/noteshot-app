package dev.noteshot.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class GestureRecognizerTest {

    private val minSize = 60f

    private fun arcPoints(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        startDeg: Double,
        sweepDeg: Double,
        steps: Int = 36,
    ): List<StrokePoint> = (0..steps).map { i ->
        val angle = Math.toRadians(startDeg + sweepDeg * i / steps)
        StrokePoint(
            cx + rx * cos(angle).toFloat(),
            cy + ry * sin(angle).toFloat(),
        )
    }

    private fun linePoints(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int = 12): List<StrokePoint> =
        (0..steps).map { i ->
            val t = i / steps.toFloat()
            StrokePoint(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t)
        }

    @Test
    fun clockwiseCircleIsRecognized() {
        val pts = arcPoints(200f, 200f, 80f, 80f, 0.0, 360.0)
        assertEquals(RecognizedGesture.Circle, GestureRecognizer.recognizeSingleStroke(pts, minSize))
    }

    @Test
    fun counterClockwiseCircleIsRecognized() {
        val pts = arcPoints(200f, 200f, 75f, 75f, 0.0, -360.0)
        assertEquals(RecognizedGesture.Circle, GestureRecognizer.recognizeSingleStroke(pts, minSize))
    }

    @Test
    fun slightlyOpenOvalIsRecognized() {
        val pts = arcPoints(200f, 200f, 95f, 65f, 20.0, 325.0)
        assertEquals(RecognizedGesture.Circle, GestureRecognizer.recognizeSingleStroke(pts, minSize))
    }

    @Test
    fun noisyHandDrawnCircleIsRecognized() {
        val pts = (0..36).map { i ->
            val angle = Math.toRadians(10.0 * i)
            val wobble = if (i % 2 == 0) 6f else -6f
            StrokePoint(
                200f + (78f + wobble) * cos(angle).toFloat(),
                200f + (72f - wobble) * sin(angle).toFloat(),
            )
        }
        assertEquals(RecognizedGesture.Circle, GestureRecognizer.recognizeSingleStroke(pts, minSize))
    }

    @Test
    fun overClosedCircle420DegIsRecognized() {
        val pts = arcPoints(200f, 200f, 80f, 80f, 0.0, 420.0, steps = 48)
        assertEquals(RecognizedGesture.Circle, GestureRecognizer.recognizeSingleStroke(pts, minSize))
    }

    @Test
    fun straightLineAndTinyCircleAreRejected() {
        val line = linePoints(50f, 50f, 250f, 250f)
        assertEquals(RecognizedGesture.Unknown, GestureRecognizer.recognizeSingleStroke(line, minSize))

        val tiny = arcPoints(100f, 100f, 15f, 15f, 0.0, 360.0)
        assertEquals(RecognizedGesture.Unknown, GestureRecognizer.recognizeSingleStroke(tiny, minSize))
    }

    @Test
    fun zigzagCurveIsRejected() {
        val zigzag = listOf(
            StrokePoint(100f, 100f),
            StrokePoint(200f, 120f),
            StrokePoint(110f, 160f),
            StrokePoint(210f, 190f),
            StrokePoint(120f, 230f),
            StrokePoint(220f, 250f),
            StrokePoint(150f, 180f),
            StrokePoint(105f, 110f),
        )
        assertEquals(RecognizedGesture.Unknown, GestureRecognizer.recognizeSingleStroke(zigzag, minSize))
    }

    @Test
    fun twoStrokeCrossBothOrdersAndDirections() {
        val downRight = linePoints(100f, 100f, 220f, 220f)
        val downLeft = linePoints(220f, 100f, 100f, 220f)
        val upRight = linePoints(100f, 220f, 220f, 100f)

        assertEquals(RecognizedGesture.Cross, GestureRecognizer.recognizeTwoStrokes(downRight, downLeft, minSize))
        assertEquals(RecognizedGesture.Cross, GestureRecognizer.recognizeTwoStrokes(downLeft, downRight, minSize))
        assertEquals(RecognizedGesture.Cross, GestureRecognizer.recognizeTwoStrokes(downRight, upRight, minSize))
    }

    @Test
    fun parallelSlashesCornersAndPlusAreRejected() {
        val slash1 = linePoints(100f, 100f, 220f, 220f)
        val slash2 = linePoints(130f, 100f, 250f, 220f)
        assertEquals(RecognizedGesture.Unknown, GestureRecognizer.recognizeTwoStrokes(slash1, slash2, minSize))

        // V shape touching only at bottom vertex (t ~ 1.0, u ~ 1.0)
        val vLeft = linePoints(100f, 100f, 160f, 220f)
        val vRight = linePoints(220f, 100f, 160f, 220f)
        assertEquals(RecognizedGesture.Unknown, GestureRecognizer.recognizeTwoStrokes(vLeft, vRight, minSize))

        // L shape
        val lDown = linePoints(100f, 100f, 100f, 220f)
        val lRight = linePoints(100f, 220f, 220f, 220f)
        assertEquals(RecognizedGesture.Unknown, GestureRecognizer.recognizeTwoStrokes(lDown, lRight, minSize))

        // Horizontal + vertical '+'
        val horiz = linePoints(80f, 160f, 240f, 160f)
        val vert = linePoints(160f, 80f, 160f, 240f)
        assertEquals(RecognizedGesture.Unknown, GestureRecognizer.recognizeTwoStrokes(horiz, vert, minSize))
    }

    @Test
    fun potentialCrossFirstStrokeChecks() {
        assertTrue(GestureRecognizer.isPotentialCrossFirstStroke(linePoints(100f, 100f, 200f, 200f), minSize))
        assertTrue(GestureRecognizer.isPotentialCrossFirstStroke(linePoints(200f, 100f, 100f, 200f), minSize))
        assertFalse(GestureRecognizer.isPotentialCrossFirstStroke(linePoints(100f, 100f, 250f, 102f), minSize)) // horizontal
        assertFalse(GestureRecognizer.isPotentialCrossFirstStroke(linePoints(100f, 100f, 102f, 250f), minSize)) // vertical
        assertFalse(GestureRecognizer.isPotentialCrossFirstStroke(linePoints(100f, 100f, 120f, 120f), minSize)) // too short
        val curvy = arcPoints(150f, 150f, 60f, 60f, 0.0, 180.0 * PI / PI)
        assertFalse(GestureRecognizer.isPotentialCrossFirstStroke(curvy, minSize)) // half-circle is curved
    }
}
