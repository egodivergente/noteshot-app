package dev.noteshot.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureOrderTest {
    private fun cap(id: String, createdAt: Long, order: Long? = null) =
        CaptureData(id, "p", createdAt, 10, 10, order = order)

    private fun apply(all: List<CaptureData>, changed: List<CaptureData>): List<String> {
        val byId = changed.associateBy { it.id }
        return CaptureOrder.sorted(all.map { byId[it.id] ?: it }).map { it.id }
    }

    private val t = 1_795_000_000_000L
    private val three = listOf(cap("a", t), cap("b", t + 1), cap("c", t + 2))

    @Test
    fun creationOrderByDefault() {
        assertEquals(listOf("a", "b", "c"), CaptureOrder.sorted(three.reversed()).map { it.id })
    }

    @Test
    fun moveTowardsTheStart() {
        assertEquals(listOf("a", "c", "b"), apply(three, CaptureOrder.move(three, "c", -1)))
    }

    @Test
    fun moveTowardsTheEnd() {
        assertEquals(listOf("b", "a", "c"), apply(three, CaptureOrder.move(three, "a", 1)))
    }

    @Test
    fun movingPastTheEdgesChangesNothing() {
        assertTrue(CaptureOrder.move(three, "a", -1).isEmpty())
        assertTrue(CaptureOrder.move(three, "c", 1).isEmpty())
        assertTrue(CaptureOrder.move(three, "missing", 1).isEmpty())
    }

    @Test
    fun newCapturesLandAfterReorderedOnes() {
        val moved = CaptureOrder.move(three, "c", -1)
        val byId = moved.associateBy { it.id }
        val all = three.map { byId[it.id] ?: it } + cap("d", t + 3)
        assertEquals(listOf("a", "c", "b", "d"), CaptureOrder.sorted(all).map { it.id })
    }

    @Test
    fun repeatedMovesKeepWorking() {
        var all = three
        repeat(2) {
            val byId = CaptureOrder.move(all, "c", -1).associateBy { it.id }
            all = all.map { byId[it.id] ?: it }
        }
        assertEquals(listOf("c", "a", "b"), CaptureOrder.sorted(all).map { it.id })
        // Only the captures that really changed position are rewritten.
        assertEquals(2, CaptureOrder.move(all, "b", -1).size)
    }
}
