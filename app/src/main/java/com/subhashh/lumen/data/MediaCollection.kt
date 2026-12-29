package com.subhashh.lumen.data

import android.content.Context
import android.provider.MediaStore
import com.subhashh.lumen.R
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

/** Saveable string keys for every grid the app can show. */
object CollectionKeys {
    const val Library = "library"
    const val Favorites = "favorites"
    const val Videos = "videos"
    const val Screenshots = "screenshots"
    const val RecentlyDeleted = "trash"
    /** Hidden files come from a storage scan, not MediaStore; the caller supplies them. */
    const val Hidden = "hidden"
    /** The current search results; the caller supplies them. */
    const val Search = "search"
    private const val RollPrefix = "roll:"

    /** The folder of a photo another app opened (the camera's review button), newest first. */
    fun roll(bucketId: Long) = "$RollPrefix$bucketId"
    fun rollId(key: String?): Long? = key?.takeIf { it.startsWith(RollPrefix) }?.removePrefix(RollPrefix)?.toLongOrNull()

    private const val HiddenFolderPrefix = "hidden:"

    /** One folder inside Hidden: its hidden files only. */
    fun hiddenFolder(bucketId: Long) = "$HiddenFolderPrefix$bucketId"

    fun hiddenFolderId(key: String): Long? = key.removePrefix(HiddenFolderPrefix).toLongOrNull()
        .takeIf { key.startsWith(HiddenFolderPrefix) }

    /** Every person found in photos (Collections → People → Open). */
    const val People = "people"

    /** Lumen style: the kinds of paper Smart Search found (Utilities → Documents), each a card. */
    const val Documents = "documents"

    /** A kind of document Smart Search finds ("receipt", "ticket"): its own page in the Material style. */
    private const val DocumentPrefix = "docs:"
    fun documents(query: String) = "$DocumentPrefix$query"
    fun documentQuery(key: String?) = key?.takeIf { it.startsWith(DocumentPrefix) }?.removePrefix(DocumentPrefix)
    /** Every place photos were taken (Collections → Places → Open). */
    const val Places = "places"

    /** Those places on a globe, full screen. */
    const val Globe = "globe"
    private const val PlacePrefix = "place:"

    /** One city's photos (Collections → Places), by [PlaceLookup.City.key]. */
    fun place(city: String) = "$PlacePrefix$city"
    fun isPlace(key: String?) = key?.startsWith(PlacePrefix) == true

    /** Pages with a cover photo across the top, which flies out of their card: albums, people and places. */
    fun hasCover(key: String?) = isFolder(key) || personId(key) != null || isPlace(key)

    /** The page showing every person or place that [key] is one of, when it was opened from there; for a place that's [places]. */
    fun overview(key: String?, openedFromIt: Boolean, places: String = Places): String? = when {
        !openedFromIt -> null
        personId(key) != null -> People
        isPlace(key) -> places
        else -> null
    }
    private const val PersonPrefix = "person:"

    /** One person's photos (Collections → People). */
    fun person(id: Long) = "$PersonPrefix$id"

    fun personId(key: String?): Long? = key?.takeIf { it.startsWith(PersonPrefix) }?.removePrefix(PersonPrefix)?.toLongOrNull()

    private const val EmptyAlbumPrefix = "empty:"

    /** An album made with New Album that has nothing in it yet (so no MediaStore folder). */
    fun emptyAlbum(relativePath: String) = "$EmptyAlbumPrefix$relativePath"

    /** A device folder album, as opposed to a utility or something in Hidden. */
    fun isFolder(key: String?) = key?.startsWith(FolderPrefix) == true

    /** Hidden itself or a folder inside it: everything that must stay behind the lock. */
    fun isHidden(key: String?) = key == Hidden || key?.startsWith(HiddenFolderPrefix) == true
    private const val FolderPrefix = "folder:"

    fun folder(bucketId: Long) = "$FolderPrefix$bucketId"

    fun items(key: String, library: List<MediaItem>, trash: List<MediaItem>): List<MediaItem> = when {
        key == Library -> library
        key == Favorites -> library.filter { it.isFavorite }
        key == Videos -> library.filter { it.isVideo }
        key == Screenshots -> library.filter { it.isScreenshot }
        key == RecentlyDeleted -> trash
        key.startsWith(FolderPrefix) -> {
            val id = key.removePrefix(FolderPrefix).toLongOrNull()
            library.filter { it.bucketId == id }
        }
        else -> emptyList()
    }
}

/** Camera RAW file extensions Android can show (DNG fully, the others by their embedded preview). */
internal val RawExtensions = setOf(
    "dng", "cr2", "cr3", "crw", "nef", "nrw", "arw", "sr2", "srf", "raf", "orf", "rw2", "pef", "srw", "x3f", "erf", "kdc", "mrw", "dcr",
)

/** A camera RAW file, by type or, when the type is generic, by extension. */
val MediaItem.isRaw: Boolean
    get() = mimeType == "image/x-adobe-dng" || mimeType.startsWith("image/x-") &&
        name.substringAfterLast('.', "").lowercase() in RawExtensions

/** HEIC/HEIF: Android decodes the whole photo whatever size is asked for. */
val MediaItem.isHeic: Boolean get() = mimeType == "image/heic" || mimeType == "image/heif"

internal val MediaItem.isScreenshot: Boolean
    get() = relativePath.contains("screenshot", ignoreCase = true)

/**
 * A photo taken with a camera: camera apps save under DCIM (DCIM/Camera, DCIM/OpenCamera…), where
 * some phones also keep screenshots. By folder, as EXIF isn't read for the whole library.
 */
internal val MediaItem.isCameraPhoto: Boolean
    get() = !isVideo && relativePath.startsWith("DCIM/", ignoreCase = true) && !isScreenshot

@Immutable
data class MediaCollection(
    val key: String,
    val title: String,
    /** Newest item (or the one chosen as cover), or null for an empty collection. */
    val cover: MediaItem?,
    val count: Int,
    /** Folder albums: the folder, e.g. "DCIM/Camera/". Empty for utilities. */
    val relativePath: String = "",
    /** When its newest item was taken; sorts albums by recency. */
    val latestAt: Long = 0,
    val pinned: Boolean = false,
    /** The cover was chosen with Make Album Cover rather than being the newest item. */
    val customCover: Boolean = false,
    /** Folder albums: the storage [relativePath] is on ([MediaItem.volume]). */
    val volume: String = MediaStore.VOLUME_EXTERNAL_PRIMARY,
)

/** How the Albums section is ordered; pinned albums always come first. */
enum class AlbumSort(@StringRes val label: Int, @StringRes val forwardLabel: Int, @StringRes val reversedLabel: Int) {
    Recent(R.string.data_album_sort_recent, R.string.data_sort_newest, R.string.data_sort_oldest),
    Name(R.string.data_sort_name, R.string.data_sort_a_z, R.string.data_sort_z_a),
    Count(R.string.data_album_sort_count, R.string.data_sort_most, R.string.data_sort_fewest),
}

/**
 * The user's album arrangement, keyed by folder path so it survives MediaStore id changes:
 * sort order, pinned albums (in pin order), chosen covers (folder → item id), and albums made
 * with New Album that are still empty.
 */
@Immutable
data class AlbumSettings(
    val sort: AlbumSort = AlbumSort.Recent,
    /** [sort] the other way round: oldest, Z to A or fewest first. */
    val reversed: Boolean = false,
    val pinned: List<String> = emptyList(),
    val covers: Map<String, Long> = emptyMap(),
    val created: List<String> = emptyList(),
) {
    /** The same arrangement after a folder moved from [old] to [new]. */
    fun renamed(old: String, new: String): AlbumSettings {
        // Paths end with a slash, so a prefix is the folder itself or something inside it (its
        // subfolders move with it on disk), never a neighbour with a longer name.
        fun moved(path: String) = if (path.startsWith(old)) new + path.substring(old.length) else path
        return copy(
            pinned = pinned.map(::moved),
            covers = covers.mapKeys { (path, _) -> moved(path) },
            created = created.map(::moved),
        )
    }
}

object MediaCollections {

    fun utilities(context: Context, library: List<MediaItem>, trash: List<MediaItem>): List<MediaCollection> =
        listOf(
            CollectionKeys.Favorites to R.string.data_filter_favorites,
            CollectionKeys.Videos to R.string.data_filter_videos,
            CollectionKeys.Screenshots to R.string.data_filter_screenshots,
            CollectionKeys.RecentlyDeleted to R.string.data_recently_deleted,
        ).map { (key, title) ->
            val items = CollectionKeys.items(key, library, trash)
            MediaCollection(key, context.getString(title), items.lastOrNull(), items.size)
        } + MediaCollection(CollectionKeys.Hidden, context.getString(R.string.data_hidden), cover = null, count = LockedCount)

    /** Count shown for Hidden, which stays unknown (and unshown) until unlocked. */
    const val LockedCount = -1

    /**
     * One album per device folder, plus albums made with New Album that are still empty,
     * arranged by [settings]: chosen covers, pinned first (in pin order), then by the sort.
     */
    fun folders(library: List<MediaItem>, settings: AlbumSettings = AlbumSettings()): List<MediaCollection> {
        val real = library.groupBy { it.bucketId }.map { (bucketId, items) ->
            val newest = items.last()
            val path = newest.relativePath
            val chosen = settings.covers[path]?.let { id -> items.firstOrNull { it.id == id } }
            MediaCollection(
                key = CollectionKeys.folder(bucketId),
                title = newest.bucketName,
                cover = chosen ?: newest,
                count = items.size,
                relativePath = path,
                latestAt = newest.takenAt,
                pinned = path in settings.pinned,
                customCover = chosen != null,
                volume = newest.volume,
            )
        }
        val paths = real.mapTo(HashSet()) { it.relativePath }
        val empty = settings.created.filter { it !in paths }.map { path ->
            MediaCollection(
                key = CollectionKeys.emptyAlbum(path),
                title = path.trimEnd('/').substringAfterLast('/'),
                cover = null,
                count = 0,
                relativePath = path,
                // New albums sort to the top of Recent, where the user expects to find them.
                latestAt = Long.MAX_VALUE,
                pinned = path in settings.pinned,
            )
        }
        val sorted = when (settings.sort) {
            AlbumSort.Recent -> (real + empty).sortedByDescending { it.latestAt }
            AlbumSort.Name -> (real + empty).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            AlbumSort.Count -> (real + empty).sortedByDescending { it.count }
        }.let { if (settings.reversed) it.reversed() else it }
        val (pinned, rest) = sorted.partition { it.pinned }
        return pinned.sortedBy { settings.pinned.indexOf(it.relativePath) } + rest
    }
}
