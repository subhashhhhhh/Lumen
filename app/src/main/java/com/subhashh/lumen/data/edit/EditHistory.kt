package com.subhashh.lumen.data.edit

/**
 * Undo and redo for an editor, as an immutable value (a new one per change). A drag (a slider, a
 * crop handle) is many small changes in a row: they count as one step while they keep coming,
 * so Undo takes back the whole drag, not its last pixel.
 */
data class EditHistory<T>(
    val past: List<T>,
    val current: T,
    val future: List<T>,
    /** When the last change came, and whether it was part of a drag. */
    private val lastAt: Long = Long.MIN_VALUE / 2,
    private val lastContinuous: Boolean = false,
) {
    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /**
     * [value] as the new current one, at [now] (milliseconds). [continuous]: part of a drag; it
     * joins the step before it if that was a drag too, less than [MergeWindowMs] ago.
     */
    fun record(value: T, now: Long, continuous: Boolean): EditHistory<T> {
        if (value == current) return this
        val joins = continuous && lastContinuous && now - lastAt < MergeWindowMs
        val newPast = if (joins) past else (past + listOf(current)).takeLast(MaxSteps)
        return EditHistory(newPast, value, emptyList(), now, continuous)
    }

    fun undo(): EditHistory<T> =
        if (!canUndo) this else EditHistory(past.dropLast(1), past.last(), listOf(current) + future)

    fun redo(): EditHistory<T> =
        if (!canRedo) this else EditHistory(past + listOf(current), future.first(), future.drop(1))

    companion object {
        const val MergeWindowMs = 600L
        const val MaxSteps = 100

        fun <T> start(value: T) = EditHistory(emptyList(), value, emptyList())
    }
}
