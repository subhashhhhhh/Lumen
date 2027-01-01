package com.subhashh.lumen.data.picker

import android.content.ContentResolver
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.CloudMediaProvider
import android.provider.CloudMediaProviderContract
import android.provider.CloudMediaProviderContract.AlbumColumns
import android.provider.CloudMediaProviderContract.MediaCategoryColumns
import android.provider.CloudMediaProviderContract.MediaCollectionInfo
import android.provider.CloudMediaProviderContract.MediaColumns
import android.provider.CloudMediaProviderContract.MediaSetColumns
import android.provider.CloudMediaProviderContract.SearchSuggestionColumns
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import com.subhashh.lumen.GalleryActivity
import com.subhashh.lumen.R
import com.subhashh.lumen.data.CollectionKeys
import com.subhashh.lumen.data.MediaItem
import java.io.FileNotFoundException

/**
 * Lumen inside Android's own photo picker, as its "cloud media app" (what Google Photos does): Lumen's
 * albums, people and search there, for every app that asks for a photo. Nothing is in a cloud: each item
 * names its MediaStore row, so the picker shows it once.
 *
 * Only the system can call it (the permission in the manifest). Off below Android 13, which has no such
 * class (res/values-v33/bools.xml): the system makes every provider as the app starts.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class LumenMediaProvider : CloudMediaProvider() {
    private val library by lazy { PickerLibrary(requireContext().applicationContext) }

    override fun onCreate() = true

    // ---------- The library and its changes ----------

    override fun onGetMediaCollectionInfo(extras: Bundle): Bundle {
        val context = requireContext()
        val now = library.snapshot()
        return Bundle().apply {
            putString(MediaCollectionInfo.MEDIA_COLLECTION_ID, now.collectionId)
            putLong(MediaCollectionInfo.LAST_MEDIA_SYNC_GENERATION, now.generation)
            // Without an account the picker asks the user to go and choose one.
            putString(MediaCollectionInfo.ACCOUNT_NAME, context.getString(R.string.picker_account))
            putParcelable(MediaCollectionInfo.ACCOUNT_CONFIGURATION_INTENT, Intent(context, GalleryActivity::class.java))
        }
    }

    override fun onQueryMedia(extras: Bundle): Cursor {
        val now = library.snapshot()
        val album = extras.getString(CloudMediaProviderContract.EXTRA_ALBUM_ID)
        val since = extras.getLong(CloudMediaProviderContract.EXTRA_SYNC_GENERATION, -1)
        val honored = ArrayList<String>()
        val items = when {
            album != null -> library.inAlbum(now, album).also { honored += CloudMediaProviderContract.EXTRA_ALBUM_ID }
            since >= 0 -> library.changedSince(now, since)
            else -> now.items
        }
        if (since >= 0) honored += CloudMediaProviderContract.EXTRA_SYNC_GENERATION
        return media(now, items, extras, honored)
    }

    override fun onQueryDeletedMedia(extras: Bundle): Cursor {
        val now = library.snapshot()
        val gone = library.goneSince(extras.getLong(CloudMediaProviderContract.EXTRA_SYNC_GENERATION, 0))
        return page(now, gone, extras, arrayOf(MediaColumns.ID), arrayListOf(CloudMediaProviderContract.EXTRA_SYNC_GENERATION)) {
            arrayOf(it.toString())
        }
    }

    // ---------- Albums and people ----------

    override fun onQueryAlbums(extras: Bundle): Cursor {
        val now = library.snapshot()
        val wanted = now.items.ofTypes(extras)
        val rows = ArrayList<Array<Any?>>()
        // Android's older picker has no place for people: there they are albums, first.
        if (!PickerUi.hasCategories(requireContext())) {
            for ((person, items) in library.people(wanted)) {
                rows += albumRow(CollectionKeys.person(person.id), person.name.orEmpty(), cover(person.coverMediaId, items), items)
            }
        }
        val byBucket = wanted.groupBy { it.bucketId }
        for (album in library.albums(wanted)) {
            val cover = album.cover ?: continue
            rows += albumRow(album.key, album.title, cover.id, byBucket[cover.bucketId].orEmpty())
        }
        return page(now, rows, extras, AlbumProjection) { it }
    }

    private fun albumRow(id: String, name: String, cover: Long, items: List<MediaItem>): Array<Any?> =
        arrayOf(id, name, items.first().takenAt, items.size.toLong(), cover.toString())

    /** The face's own photo, or the newest one when that isn't among [items] (a photo, and only videos are asked for). */
    private fun cover(chosen: Long, items: List<MediaItem>): Long = if (items.any { it.id == chosen }) chosen else items.first().id

    @RequiresApi(36)
    override fun onQueryMediaCategories(parentCategoryId: String?, extras: Bundle, cancellationSignal: CancellationSignal?): Cursor {
        val now = library.snapshot()
        val people = if (parentCategoryId == null) library.people(now.items.ofTypes(extras)) else emptyList()
        val covers = people.take(4).map { (person, items) -> cover(person.coverMediaId, items).toString() }
        val rows = if (people.isEmpty()) emptyList() else listOf(
            arrayOf<Any?>(
                CollectionKeys.People,
                requireContext().getString(R.string.main_people),
                CloudMediaProviderContract.MEDIA_CATEGORY_TYPE_PEOPLE_AND_PETS,
                covers.getOrNull(0), covers.getOrNull(1), covers.getOrNull(2), covers.getOrNull(3),
            ),
        )
        return page(now, rows, extras, CategoryProjection) { it }
    }

    @RequiresApi(36)
    override fun onQueryMediaSets(mediaCategoryId: String, extras: Bundle, cancellationSignal: CancellationSignal?): Cursor {
        val now = library.snapshot()
        val people = if (mediaCategoryId == CollectionKeys.People) library.people(now.items.ofTypes(extras)) else emptyList()
        return page(now, people, extras, SetProjection) { (person, items) ->
            arrayOf(CollectionKeys.person(person.id), person.name, items.size, cover(person.coverMediaId, items).toString())
        }
    }

    @RequiresApi(36)
    override fun onQueryMediaInMediaSet(mediaSetId: String, extras: Bundle, cancellationSignal: CancellationSignal?): Cursor {
        val now = library.snapshot()
        return media(now, library.inAlbum(now, mediaSetId), extras)
    }

    // ---------- Search ----------

    @RequiresApi(36)
    override fun onGetCapabilities(): CloudMediaProviderContract.Capabilities =
        CloudMediaProviderContract.Capabilities.Builder()
            .setSearchEnabled(true)
            .setMediaCategoriesEnabled(true)
            .build()

    @RequiresApi(36)
    override fun onSearchMedia(searchText: String, extras: Bundle, cancellationSignal: CancellationSignal?): Cursor {
        val now = library.snapshot()
        val found = library.search(now, searchText)
        val byDate = extras.getInt(CloudMediaProviderContract.EXTRA_SORT_ORDER) == CloudMediaProviderContract.SORT_ORDER_DESC_DATE_TAKEN
        return media(now, if (byDate) found.sortedByDescending { it.takenAt } else found, extras)
    }

    /** A tapped suggestion: a person, or the words it stood for. */
    @RequiresApi(36)
    override fun onSearchMedia(
        suggestedMediaSetId: String, fallbackSearchText: String?, extras: Bundle, cancellationSignal: CancellationSignal?,
    ): Cursor {
        if (!suggestedMediaSetId.startsWith(WordsPrefix)) return onQueryMediaInMediaSet(suggestedMediaSetId, extras, cancellationSignal)
        return onSearchMedia(suggestedMediaSetId.removePrefix(WordsPrefix), extras, cancellationSignal)
    }

    @RequiresApi(36)
    override fun onQuerySearchSuggestions(prefixText: String, extras: Bundle, cancellationSignal: CancellationSignal?): Cursor {
        val now = library.snapshot()
        val typed = prefixText.trim()
        fun fits(name: String) = typed.isEmpty() || name.split(' ').any { it.startsWith(typed, ignoreCase = true) }
        val rows = ArrayList<Array<Any?>>()
        for ((person, items) in library.people(now.items)) {
            val name = person.name.orEmpty()
            if (fits(name)) {
                rows += arrayOf(
                    CollectionKeys.person(person.id), name, CloudMediaProviderContract.SEARCH_SUGGESTION_FACE,
                    cover(person.coverMediaId, items).toString(),
                )
            }
        }
        for (album in library.albums(now.items)) {
            if (typed.isEmpty() || !fits(album.title)) continue
            rows += arrayOf(album.key, album.title, CloudMediaProviderContract.SEARCH_SUGGESTION_ALBUM, album.cover?.id?.toString())
        }
        for (word in library.suggestions()) {
            if (!fits(word.term) || word.coverId !in now.byId) continue
            rows += arrayOf(WordsPrefix + word.term, word.term, CloudMediaProviderContract.SEARCH_SUGGESTION_TEXT, word.coverId.toString())
        }
        return page(now, rows, extras, SuggestionProjection) { it }
    }

    // ---------- Files ----------

    override fun onOpenPreview(mediaId: String, size: Point, extras: Bundle?, signal: CancellationSignal?): AssetFileDescriptor {
        val item = find(mediaId)
        val still = item.isVideo || extras?.getBoolean(CloudMediaProviderContract.EXTRA_PREVIEW_THUMBNAIL) == true
        // MediaStore's own thumbnails are small; a photo filling the screen is the photo itself.
        if (!still && maxOf(size.x, size.y) > ThumbnailMaxPx) {
            return AssetFileDescriptor(open(item, signal), 0, AssetFileDescriptor.UNKNOWN_LENGTH)
        }
        val options = Bundle().apply { putParcelable(ContentResolver.EXTRA_SIZE, size) }
        return try {
            requireContext().contentResolver.openTypedAssetFileDescriptor(item.uri, "image/*", options, signal)
                ?: throw FileNotFoundException(mediaId)
        } catch (e: FileNotFoundException) {
            Log.w("LumenPicker", "no thumbnail for ${item.mimeType} $mediaId (${item.width}x${item.height}, ${item.size} bytes): ${e.message}")
            throw e
        }
    }

    override fun onOpenMedia(mediaId: String, extras: Bundle?, signal: CancellationSignal?): ParcelFileDescriptor = open(find(mediaId), signal)

    /**
     * Without where it was taken, as the picker hands out every other photo: Lumen may read the location,
     * the app that asked for the photo wasn't given that.
     */
    private fun open(item: MediaItem, signal: CancellationSignal?): ParcelFileDescriptor {
        val resolver = requireContext().contentResolver
        val redacted = MediaStore.getRedactedUri(resolver, item.uri) ?: throw FileNotFoundException(item.id.toString())
        return resolver.openFileDescriptor(redacted, "r", signal) ?: throw FileNotFoundException(item.id.toString())
    }

    /** Only what the picker was shown: never an excluded folder's item by its number. */
    private fun find(mediaId: String): MediaItem =
        mediaId.toLongOrNull()?.let { library.snapshot().byId[it] } ?: throw FileNotFoundException(mediaId)

    // ---------- Cursors ----------

    private fun media(now: PickerLibrary.Snapshot, items: List<MediaItem>, extras: Bundle, honored: ArrayList<String> = ArrayList()): Cursor =
        page(now, items.ofTypes(extras), extras, MediaProjection, honored) { item ->
            arrayOf(
                item.id.toString(),
                item.uri.toString(),
                item.mimeType,
                if (item.mimeType == "image/gif") MediaColumns.STANDARD_MIME_TYPE_EXTENSION_GIF else MediaColumns.STANDARD_MIME_TYPE_EXTENSION_NONE,
                item.takenAt,
                now.generation,
                item.size,
                item.durationMs.coerceAtLeast(0),
                if (item.isFavorite) 1 else 0,
                item.width,
                item.height,
                // Width and height are already the way it's shown.
                0,
            )
        }

    /** One page of [rows]: the page token is how many came before it. */
    private fun <T> page(
        now: PickerLibrary.Snapshot, rows: List<T>, extras: Bundle, columns: Array<String>,
        honored: ArrayList<String> = ArrayList(), row: (T) -> Array<Any?>,
    ): Cursor {
        val from = (extras.getString(CloudMediaProviderContract.EXTRA_PAGE_TOKEN)?.toIntOrNull() ?: 0).coerceIn(0, rows.size)
        val size = extras.getInt(CloudMediaProviderContract.EXTRA_PAGE_SIZE, 0)
        val to = if (size > 0) minOf(from + size, rows.size) else rows.size
        if (size > 0) honored += CloudMediaProviderContract.EXTRA_PAGE_SIZE
        return MatrixCursor(columns, to - from).apply {
            for (i in from until to) addRow(row(rows[i]))
            this.extras = Bundle().apply {
                putString(CloudMediaProviderContract.EXTRA_MEDIA_COLLECTION_ID, now.collectionId)
                putStringArrayList(ContentResolver.EXTRA_HONORED_ARGS, honored)
                if (to < rows.size) putString(CloudMediaProviderContract.EXTRA_PAGE_TOKEN, to.toString())
            }
        }
    }

    /** Only the types asked for (all images, or one kind of video), when some were. */
    private fun List<MediaItem>.ofTypes(extras: Bundle): List<MediaItem> {
        val types = extras.getStringArray(Intent.EXTRA_MIME_TYPES)?.takeIf { it.isNotEmpty() } ?: return this
        return filter { item -> types.any { type -> type == "*/*" || type == item.mimeType || type.endsWith("/*") && item.mimeType.startsWith(type.dropLast(1)) } }
    }

    private companion object {
        const val WordsPrefix = "words:"
        const val ThumbnailMaxPx = 1024

        val MediaProjection = arrayOf(
            MediaColumns.ID, MediaColumns.MEDIA_STORE_URI, MediaColumns.MIME_TYPE, MediaColumns.STANDARD_MIME_TYPE_EXTENSION,
            MediaColumns.DATE_TAKEN_MILLIS, MediaColumns.SYNC_GENERATION, MediaColumns.SIZE_BYTES, MediaColumns.DURATION_MILLIS,
            MediaColumns.IS_FAVORITE, MediaColumns.WIDTH, MediaColumns.HEIGHT, MediaColumns.ORIENTATION,
        )
        val AlbumProjection = arrayOf(
            AlbumColumns.ID, AlbumColumns.DISPLAY_NAME, AlbumColumns.DATE_TAKEN_MILLIS, AlbumColumns.MEDIA_COUNT, AlbumColumns.MEDIA_COVER_ID,
        )
        // Compile-time names, so reading them is fine before Android 16 too.
        val CategoryProjection = arrayOf(
            MediaCategoryColumns.ID, MediaCategoryColumns.DISPLAY_NAME, MediaCategoryColumns.MEDIA_CATEGORY_TYPE,
            MediaCategoryColumns.MEDIA_COVER_ID1, MediaCategoryColumns.MEDIA_COVER_ID2,
            MediaCategoryColumns.MEDIA_COVER_ID3, MediaCategoryColumns.MEDIA_COVER_ID4,
        )
        val SetProjection = arrayOf(MediaSetColumns.ID, MediaSetColumns.DISPLAY_NAME, MediaSetColumns.MEDIA_COUNT, MediaSetColumns.MEDIA_COVER_ID)
        val SuggestionProjection = arrayOf(
            SearchSuggestionColumns.MEDIA_SET_ID, SearchSuggestionColumns.DISPLAY_TEXT, SearchSuggestionColumns.TYPE, SearchSuggestionColumns.MEDIA_COVER_ID,
        )
    }
}
