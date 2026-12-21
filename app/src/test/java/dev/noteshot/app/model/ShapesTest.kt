package dev.noteshot.app.model

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapesTest {

    @Test
    fun boxIsNormalizedAndClampedToTheImage() {
        assertEquals(Box(0f, 10f, 50f, 100f), Shapes.box(Pt(50f, 120f), Pt(-20f, 10f), 200, 100, 4f))
    }

    @Test
    fun boxTooSmallIsRejected() {
        assertNull(Shapes.box(Pt(10f, 10f), Pt(12f, 80f), 200, 100, 4f))
        assertNull(Shapes.box(Pt(300f, 10f), Pt(400f, 80f), 200, 100, 4f)) // entirely outside
    }

    @Test
    fun lastCropWins() {
        val layers = listOf(CropLayer(1, 0f, 0f, 10f, 10f), MarkerLayer(2, 1f, 1f, 1f), CropLayer(3, 5.4f, 6.6f, 90f, 80f))
        assertArrayEquals(intArrayOf(5, 7, 90, 80), Shapes.crop(layers, 100, 100))
    }

    @Test
    fun noCropWhenAbsentEmptyOrFullImage() {
        assertNull(Shapes.crop(listOf(MarkerLayer(1, 1f, 1f, 1f)), 100, 100))
        assertNull(Shapes.crop(listOf(CropLayer(1, 40f, 40f, 40.2f, 90f)), 100, 100))
        assertNull(Shapes.crop(listOf(CropLayer(1, -5f, 0f, 100f, 130f)), 100, 100))
    }

    @Test
    fun cropIsUndoneAndClearedAsOneStep() {
        val model = EditorModel()
        model.add(MarkerLayer(1, 1f, 1f, 1f))
        model.add(CropLayer(2, 0f, 0f, 10f, 10f))
        model.add(CropLayer(3, 0f, 0f, 20f, 20f))
        model.removeIf { it is CropLayer }
        assertEquals(listOf<Layer>(MarkerLayer(1, 1f, 1f, 1f)), model.layers)
        assertTrue(model.undo())
        assertEquals(3, model.layers.size)
        assertArrayEquals(intArrayOf(0, 0, 20, 20), Shapes.crop(model.layers, 100, 100))
    }

    @Test
    fun newLayersSurviveTheJsonRoundTrip() {
        val layers = listOf<Layer>(
            ArrowLayer(1, 1f, 2f, 3f, 4f, -65536, 5f),
            RectLayer(2, 1f, 2f, 3f, 4f, -65536, 5f),
            BlurLayer(3, 1f, 2f, 3f, 4f, 30f),
            CropLayer(4, 1f, 2f, 3f, 4f),
        )
        val serializer = ListSerializer(Layer.serializer())
        assertEquals(layers, Json.decodeFromString(serializer, Json.encodeToString(serializer, layers)))
    }
}
