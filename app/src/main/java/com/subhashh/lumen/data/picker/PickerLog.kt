package com.subhashh.lumen.data.picker

/**
 * What changed in the library since Android's photo picker last asked. The picker keeps its own list
 * and only asks for changes, each numbered; MediaStore doesn't say what was deleted, and what Lumen
 * shows depends on its own settings too (excluded folders). So each item's last known state is kept
 * and compared. Pure, so it can be tested: [PickerStore] saves it.
 */
class PickerLog(
    /** Item id → what the picker knows of it, and the number of the change that last touched it. */
    val items: MutableMap<Long, Entry> = HashMap(),
    /** Item id → the number of the change that removed it. */
    val gone: MutableMap<Long, Long> = HashMap(),
    generation: Long = 0,
) {
    data class Entry(val state: Int, val generation: Long)

    /** The latest change's number. */
    var generation = generation
        private set

    class Changes(val put: Map<Long, Entry>, val removed: Set<Long>)

    /** Takes in the library as it is now ([states]: item id → its state). Null when nothing changed. */
    fun update(states: Map<Long, Int>): Changes? {
        val changed = states.filter { (id, state) -> items[id]?.state != state }
        val removed = items.keys.filterTo(HashSet()) { it !in states }
        if (changed.isEmpty() && removed.isEmpty()) return null
        generation++
        val put = changed.mapValues { (_, state) -> Entry(state, generation) }
        items += put
        gone -= put.keys
        for (id in removed) {
            items -= id
            gone[id] = generation
        }
        return Changes(put, removed)
    }

    fun changedSince(since: Long): Set<Long> = items.filterValues { it.generation > since }.keys

    fun goneSince(since: Long): List<Long> = gone.filterValues { it > since }.keys.sorted()
}
