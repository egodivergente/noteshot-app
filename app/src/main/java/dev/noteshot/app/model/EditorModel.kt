package dev.noteshot.app.model

/**
 * Pure (Android-free) editor state: the layer list plus undo/redo history.
 *
 * Every committed change is one undoable action. Continuous gestures (e.g. dragging a text box)
 * use [previewReplace] while moving and [commitPreview] on release, so the whole drag is one action.
 */
class EditorModel(initial: List<Layer> = emptyList(), saved: List<Layer> = initial) {

    var layers: List<Layer> = initial
        private set

    private val undoStack = ArrayDeque<List<Layer>>()
    private val redoStack = ArrayDeque<List<Layer>>()
    private var savedLayers: List<Layer> = saved
    private var previewBase: List<Layer>? = null

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** True when the current layers differ from the last saved state. */
    val isDirty: Boolean get() = layers != savedLayers

    fun nextId(): Long = (layers.maxOfOrNull { it.id } ?: 0L) + 1L

    fun add(layer: Layer) = commit(layers + layer)

    /** Adds several layers as ONE undoable action. */
    fun addAll(newLayers: List<Layer>) = commit(layers + newLayers)

    fun remove(id: Long) = commit(layers.filterNot { it.id == id })

    /** Removes every layer matching [predicate] as ONE undoable action. */
    fun removeIf(predicate: (Layer) -> Boolean) = commit(layers.filterNot(predicate))

    fun replace(layer: Layer) = commit(replaced(layer))

    /** Changes the layer without creating an undo step; finish with [commitPreview] or [cancelPreview]. */
    fun previewReplace(layer: Layer) {
        if (previewBase == null) previewBase = layers
        layers = replaced(layer)
    }

    /** Removes the layer without creating an undo step; finish with [commitPreview] or [cancelPreview]. */
    fun previewRemove(id: Long) {
        if (previewBase == null) previewBase = layers
        layers = layers.filterNot { it.id == id }
    }

    fun commitPreview() {
        val base = previewBase ?: return
        previewBase = null
        if (layers != base) {
            undoStack.addLast(base)
            redoStack.clear()
        }
    }

    fun cancelPreview() {
        previewBase?.let { layers = it }
        previewBase = null
    }

    fun undo(): Boolean {
        commitPreview()
        val previous = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(layers)
        layers = previous
        return true
    }

    fun redo(): Boolean {
        commitPreview()
        val next = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(layers)
        layers = next
        return true
    }

    /** [saved] is what was written, which is not [layers] if something changed while writing it. */
    fun markSaved(saved: List<Layer> = layers) {
        commitPreview()
        savedLayers = saved
    }

    /** Number shown by the marker with [id], or null if there is no such marker. */
    fun markerNumber(id: Long): Int? = markerNumbers(layers)[id]

    fun nextMarkerNumber(): Int = layers.count { it is MarkerLayer } + 1

    private fun replaced(layer: Layer): List<Layer> =
        layers.map { if (it.id == layer.id) layer else it }

    private fun commit(newLayers: List<Layer>) {
        commitPreview()
        if (newLayers == layers) return
        undoStack.addLast(layers)
        redoStack.clear()
        layers = newLayers
    }

    companion object {
        /** Markers are numbered 1..N in layer order, so deleting one renumbers the rest. */
        fun markerNumbers(layers: List<Layer>): Map<Long, Int> {
            val result = LinkedHashMap<Long, Int>()
            var n = 0
            for (layer in layers) if (layer is MarkerLayer) result[layer.id] = ++n
            return result
        }
    }
}
