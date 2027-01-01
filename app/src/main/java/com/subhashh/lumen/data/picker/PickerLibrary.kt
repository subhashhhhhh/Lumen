package com.subhashh.lumen.data.picker

import android.content.Context
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import com.subhashh.lumen.ai.LumenAi
import com.subhashh.lumen.ai.OcrModel
import com.subhashh.lumen.ai.People
import com.subhashh.lumen.ai.Person
import com.subhashh.lumen.ai.QueryParts
import com.subhashh.lumen.ai.SmartSearch
import com.subhashh.lumen.ai.TextStore
import com.subhashh.lumen.data.CaptionStore
import com.subhashh.lumen.data.CollectionKeys
import com.subhashh.lumen.data.Exclusions
import com.subhashh.lumen.data.LumenPrefs
import com.subhashh.lumen.data.MediaCollection
import com.subhashh.lumen.data.MediaCollections
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.MediaRepository
import com.subhashh.lumen.data.SearchIndex
import com.subhashh.lumen.ui.AppLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The library as Lumen shows it (no Hidden, no excluded folders), for [LumenMediaProvider]. */
internal class PickerLibrary(private val context: Context) {
    private val prefs = LumenPrefs(context)
    private val store = PickerStore(context)
    private val log by lazy { store.load() }

    /** One reading of the library, newest first. */
    class Snapshot(val items: List<MediaItem>, val generation: Long, val collectionId: String) {
        val byId: Map<Long, MediaItem> by lazy { items.associateBy { it.id } }
        val searchIndex: SearchIndex by lazy { SearchIndex.build(items) }
    }

    private data class Stamp(val version: String, val generations: List<Long>, val exclusions: Exclusions)

    private var stamp: Stamp? = null
    private var current: Snapshot? = null
    private var lastSearch: Triple<Snapshot, String, List<Long>>? = null

    /** Reads the library again only when MediaStore or the excluded folders changed. */
    @Synchronized
    fun snapshot(): Snapshot {
        val exclusions = prefs.exclusions
        val now = Stamp(
            MediaStore.getVersion(context),
            MediaStore.getExternalVolumeNames(context).sorted().map { MediaStore.getGeneration(context, it) },
            exclusions,
        )
        current?.let { if (stamp == now) return it }
        val start = SystemClock.elapsedRealtime()
        val items = kotlinx.coroutines.runBlocking { MediaRepository(context).loadLibrary() }
            // The picker refuses a whole page over one item without a size.
            .filter { it.size > 0 && !exclusions.covers(it) }
            .asReversed()
        log.update(items.associate { it.id to it.hashCode() })?.let { store.save(it, log.generation) }
        return Snapshot(items, log.generation, store.collectionId).also {
            Log.d(Tag, "library: ${items.size} items read in ${SystemClock.elapsedRealtime() - start} ms, change ${log.generation}")
            stamp = now
            current = it
        }
    }

    @Synchronized
    fun changedSince(snapshot: Snapshot, since: Long): List<MediaItem> {
        val ids = log.changedSince(since)
        return snapshot.items.filter { it.id in ids }
    }

    @Synchronized
    fun goneSince(since: Long): List<Long> = log.goneSince(since)

    /**
     * Folder albums in Lumen's own order, pinned ones first. Without the ones the picker makes itself:
     * Camera, Screenshots and Downloads would be there twice.
     */
    fun albums(items: List<MediaItem>): List<MediaCollection> =
        MediaCollections.folders(items.asReversed(), prefs.albumSettings).filter { it.count > 0 && !isPickersOwn(it.relativePath) }

    private fun isPickersOwn(path: String) =
        path.equals("DCIM/Camera/", ignoreCase = true) || path.equals("Download/", ignoreCase = true) ||
            path.endsWith("/Screenshots/", ignoreCase = true)

    /** People with a name, most photos first. Hidden ones stay out, and so do those nobody named. */
    fun people(items: List<MediaItem>): List<Pair<Person, List<MediaItem>>> =
        kotlinx.coroutines.runBlocking { People.all(context) }
            .filter { !it.name.isNullOrBlank() }
            .mapNotNull { person -> items.filter { it.id in person.mediaIds }.takeIf { it.isNotEmpty() }?.let { person to it } }

    /** The items of an album or person, by the id [albums] and [people] gave it. */
    fun inAlbum(snapshot: Snapshot, id: String): List<MediaItem> {
        CollectionKeys.personId(id)?.let { person ->
            return people(snapshot.items).firstOrNull { it.first.id == person }?.second.orEmpty()
        }
        return CollectionKeys.items(id, snapshot.items, emptyList())
    }

    /**
     * Everything Lumen finds for [query], best first: names, dates, captions, text in photos, people, and
     * what they show. Whole words only, unlike Lumen's own search: that one runs while a word is being
     * typed and puts the best matches first, the picker sends finished words and sorts by date, which
     * would mix "category" in with the cats. Looser matches only when there's nothing else.
     */
    fun search(snapshot: Snapshot, query: String): List<MediaItem> {
        val text = query.trim()
        if (text.isEmpty()) return emptyList()
        synchronized(this) { lastSearch }?.let { (of, asked, ids) ->
            // The picker asks for one page after another: the same search each time.
            if (of === snapshot && asked == text) return ids.mapNotNull { snapshot.byId[it] }
        }
        val start = SystemClock.elapsedRealtime()
        val terms = SearchIndex.terms(text)
        val quoted = QueryParts.phrases(text)
        val whole = quoted ?: QueryParts.Phrases(terms.map { listOf(it) }, open = false)
        val found = kotlinx.coroutines.runBlocking { LumenAi.search(context, text) }
        val ids = LinkedHashSet<Long>()
        if (quoted == null) {
            snapshot.searchIndex.search(text, atLeast = 4).mapTo(ids) { it.id }
            for (person in found.people) {
                val name = SearchIndex.terms(person.name.orEmpty())
                if (terms.isNotEmpty() && terms.all { it in name }) ids += person.mediaIds
            }
        }
        if (terms.isNotEmpty()) {
            ids += CaptionStore.of(context).searchPhrases(whole)
            if (OcrModel.installed(context)) ids += TextStore.of(context).searchPhrases(whole)
        }
        ids += found.smartMatches.map { it.mediaId }
        // Two names: the photos with both of them, which come as items alone.
        if (found.people.size > 1 && found.smartMatches.isEmpty()) ids += found.items
        // A word nothing has whole may be half of one.
        if (ids.none { it in snapshot.byId }) {
            ids += found.items
            if (quoted == null) snapshot.searchIndex.search(text).mapTo(ids) { it.id }
        }
        val shown = ids.filter { it in snapshot.byId }
        synchronized(this) { lastSearch = Triple(snapshot, text, shown) }
        Log.d(Tag, "search: ${shown.size} found in ${SystemClock.elapsedRealtime() - start} ms")
        releaseLater()
        return shown.mapNotNull { snapshot.byId[it] }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var releasing: Job? = null

    /** The search models take hundreds of MB, and the picker never says it closed: let go of them after a while. */
    @Synchronized
    private fun releaseLater() {
        releasing?.cancel()
        releasing = scope.launch {
            delay(ReleaseAfterMs)
            if (!AppLock.onScreen) {
                SmartSearch.release()
                Log.d(Tag, "search models released")
            }
        }
    }

    fun suggestions(): List<com.subhashh.lumen.ai.Suggestion> = kotlinx.coroutines.runBlocking { LumenAi.suggestions(context) }

    private companion object {
        const val Tag = "LumenPicker"
        const val ReleaseAfterMs = 60_000L
    }
}
