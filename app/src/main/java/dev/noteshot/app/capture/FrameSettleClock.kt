package dev.noteshot.app.capture

/**
 * Decide cuándo una captura puede darse por buena: cuando llevan [quietMs] sin llegar fotogramas
 * nuevos (la pantalla se ha asentado) o, como tope, [maxMs] desde el primero (pantallas que no
 * paran de animarse, como un vídeo).
 */
class FrameSettleClock(private val quietMs: Long, private val maxMs: Long) {
    private var firstFrameAt = -1L
    private var lastFrameAt = -1L

    fun onFrame(now: Long) {
        if (firstFrameAt < 0) firstFrameAt = now
        lastFrameAt = now
    }

    /** Milisegundos que faltan, contados desde [now], para entregar el último fotograma recibido. */
    fun delayUntilDeliver(now: Long): Long {
        check(lastFrameAt >= 0) { "no frame received yet" }
        val deadline = minOf(lastFrameAt + quietMs, firstFrameAt + maxMs)
        return (deadline - now).coerceAtLeast(0L)
    }
}
