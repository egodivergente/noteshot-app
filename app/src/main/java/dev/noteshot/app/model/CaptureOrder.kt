package dev.noteshot.app.model

/** Order of the captures inside a project (pure JVM, unit-tested). */
object CaptureOrder {

    private fun key(c: CaptureData): Long = c.order ?: c.createdAt

    /** Manually placed captures first, in their order; captures never moved follow by creation time. */
    fun sorted(captures: List<CaptureData>): List<CaptureData> =
        captures.sortedWith(compareBy<CaptureData> { key(it) }.thenBy { it.createdAt })

    /**
     * Moves the capture [id] one place towards the start ([delta] = -1) or the end (+1).
     * Returns only the captures whose stored order changed; empty when the move is not possible.
     * Positions are renumbered 0, 1, 2..., far below any creation time, so new captures land last.
     */
    fun move(captures: List<CaptureData>, id: String, delta: Int): List<CaptureData> {
        val list = sorted(captures).toMutableList()
        val from = list.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in list.indices || delta == 0) return emptyList()
        val moved = list.removeAt(from)
        list.add(to, moved)
        return list.mapIndexedNotNull { i, c -> if (c.order == i.toLong()) null else c.copy(order = i.toLong()) }
    }
}
