package dev.noteshot.app.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameSettleClockTest {

    @Test
    fun staticScreenDeliversAfterQuietPeriod() {
        val clock = FrameSettleClock(quietMs = 220, maxMs = 1500)
        clock.onFrame(1000)
        assertEquals(220L, clock.delayUntilDeliver(1000))
    }

    @Test
    fun eachNewFrameRestartsTheQuietPeriod() {
        val clock = FrameSettleClock(quietMs = 220, maxMs = 1500)
        clock.onFrame(1000)
        clock.onFrame(1016)
        clock.onFrame(1032)
        assertEquals(220L, clock.delayUntilDeliver(1032))
    }

    @Test
    fun endlessAnimationIsCutAtTheMaximum() {
        val clock = FrameSettleClock(quietMs = 220, maxMs = 1500)
        var t = 1000L
        while (t <= 2400) {
            clock.onFrame(t)
            t += 16
        }
        // último fotograma en 2392; el tope vence en 2500
        assertEquals(108L, clock.delayUntilDeliver(2392))
        clock.onFrame(2492)
        assertEquals(8L, clock.delayUntilDeliver(2492))
    }

    @Test
    fun neverNegative() {
        val clock = FrameSettleClock(quietMs = 220, maxMs = 1500)
        clock.onFrame(1000)
        assertEquals(0L, clock.delayUntilDeliver(5000))
    }
}
