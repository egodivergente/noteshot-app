package dev.noteshot.app.capture

import kotlin.math.abs

/**
 * Tells when the mirrored screen has stopped changing. The notification shade and the consent
 * dialog fade out over the app: a frame taken meanwhile shows them mixed with it, washed out.
 *
 * It compares two looks at the screen taken some time apart, each reduced to a grid of pixels.
 * Small changes (clock, scrolling status bar text, a spinner) are ignored, and [maxMs] bounds the
 * wait on screens that never rest, such as a video.
 *
 * Waiting for the system to stop sending frames is not enough: it can drop the last ones of an
 * animation and leave a half-faded frame as the newest.
 */
class ScreenSettle(private val maxMs: Long) {
    private var previous: IntArray? = null
    private var firstAt = 0L

    /** True when the look taken at [now] can be used as the capture. */
    fun accepts(now: Long, pixels: IntArray): Boolean {
        val before = previous
        previous = pixels
        if (before == null) {
            firstAt = now
            return false
        }
        return !differs(before, pixels) || now - firstAt >= maxMs
    }

    private fun differs(a: IntArray, b: IntArray): Boolean {
        if (a.size != b.size) return true
        val changed = a.indices.count { i -> channelGap(a[i], b[i]) > TOLERANCE }
        return changed > a.size * CHANGED_SHARE
    }

    private fun channelGap(a: Int, b: Int): Int =
        (0..24 step 8).maxOf { abs((a ushr it and 0xFF) - (b ushr it and 0xFF)) }

    companion object {
        const val COLUMNS = 36
        const val ROWS = 72
        private const val TOLERANCE = 3
        private const val CHANGED_SHARE = 0.1f
    }
}
