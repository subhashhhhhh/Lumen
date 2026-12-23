package com.subhashh.lumen.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import com.subhashh.lumen.ai.LumenAiEngine
import com.subhashh.lumen.ai.SimilarShots
import com.subhashh.lumen.data.edit.RawDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Takes of the same shot under one photo in the Library, as Google Photos stacks them. Which photos
 * go together comes from Smart Search's index ([SimilarShots]); the user's own say (the photo on
 * top, photos taken out) is kept here, by photo, and wins.
 */
@OptIn(LumenAiEngine::class)
class PhotoStacks(private val context: Context) {
    // Not in Lumen's settings file: photo ids mean nothing on another phone, and that one is backed up.
    private val prefs = context.getSharedPreferences("lumen_stacks", Context.MODE_PRIVATE)
    private val file = File(context.noBackupFilesDir, "stacks.txt")

    /** Photos chosen to be on top of their stack. */
    var tops: Set<Long>
        get() = read("tops")
        set(value) = write("tops", value)

    /** Photos taken out of their stack. */
    var apart: Set<Long>
        get() = read("apart")
        set(value) = write("apart", value)

    private fun read(key: String) = prefs.getStringSet(key, null).orEmpty().mapNotNullTo(HashSet()) { it.toLongOrNull() }
    private fun write(key: String, ids: Set<Long>) = prefs.edit { putStringSet(key, ids.mapTo(HashSet()) { it.toString() }) }

    /** The groups found last time: there from the first frame, so the grid doesn't close up after it opens. */
    suspend fun saved(): List<List<Long>> = withContext(Dispatchers.IO) {
        runCatching { file.readLines().map { line -> line.split(' ').map(String::toLong) } }.getOrDefault(emptyList())
    }

    /** Looks for groups among [library]'s camera photos, and saves them. Empty without Smart Search. */
    suspend fun find(library: List<MediaItem>): List<List<Long>> = withContext(Dispatchers.IO) {
        val folders = library.filter { it.isCameraPhoto }.groupBy { it.bucketId }.values.map { folder -> folder.map { it.toRef() } }
        val found = SimilarShots.find(context, folders).orEmpty()
        runCatching {
            val temp = File(file.path + ".new")
            temp.writeText(found.joinToString("\n") { it.joinToString(" ") })
            temp.renameTo(file)
        }
        found
    }
}

/** The Library with its stacks closed: [shown] has one photo of each. */
@Immutable
class StackedItems(val shown: List<MediaItem>, private val stacks: Map<Long, List<MediaItem>>) {
    private val topOf = HashMap<Long, Long>().apply { for ((top, all) in stacks) for (item in all) put(item.id, top) }

    /** How many photos are under [id], when it's the top of a stack; else 0. */
    fun size(id: Long): Int = stacks[id]?.size ?: 0

    /** Every photo of the stack [id] is in, oldest first; null when it's in none. */
    fun stackOf(id: Long): List<MediaItem>? = topOf[id]?.let(stacks::get)

    /** The photo shown for [id]: its stack's top, or itself. */
    fun top(id: Long): Long = topOf[id] ?: id

    /** A selection made in the grid, with everything under the chosen stacks. */
    fun expand(chosen: Set<Long>): Set<Long> {
        if (stacks.isEmpty()) return chosen
        val out = HashSet<Long>()
        for (id in chosen) {
            val stack = stackOf(id)
            when {
                stack == null -> out += id
                // Only the top has a cell: without it, the stack was just let go of.
                topOf[id] == id -> stack.forEach { out += it.id }
            }
        }
        return out
    }

    companion object {
        fun none(items: List<MediaItem>) = StackedItems(items, emptyMap())

        /**
         * Closes [groups] in [items], leaving out photos [apart] and those not in [items]. On top:
         * the user's choice among [tops], else a favourite, else the last one taken (people stop
         * when they have the shot), a RAW file only if there's nothing else.
         */
        fun of(items: List<MediaItem>, groups: List<List<Long>>, tops: Set<Long>, apart: Set<Long>): StackedItems {
            if (groups.isEmpty()) return none(items)
            val wanted = groups.flatMapTo(HashSet()) { it }
            val byId = HashMap<Long, MediaItem>()
            for (item in items) if (item.id in wanted && item.id !in apart) byId[item.id] = item
            val stacks = HashMap<Long, List<MediaItem>>()
            val under = HashSet<Long>()
            for (group in groups) {
                val here = group.mapNotNull(byId::get)
                if (here.size < 2) continue
                val top = here.lastOrNull { it.id in tops }
                    ?: here.lastOrNull { it.isFavorite }
                    ?: here.lastOrNull { !RawDecoder.isRaw(it) }
                    ?: here.last()
                stacks[top.id] = here
                for (item in here) if (item.id != top.id) under += item.id
            }
            if (stacks.isEmpty()) return none(items)
            return StackedItems(items.filter { it.id !in under }, stacks)
        }
    }
}
