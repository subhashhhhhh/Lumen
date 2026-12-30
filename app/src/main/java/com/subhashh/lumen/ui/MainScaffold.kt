package com.subhashh.lumen.ui

import android.app.Activity
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import com.subhashh.lumen.ui.places.GlobeFlight
import com.subhashh.lumen.ui.components.PageBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.subhashh.lumen.R
import com.subhashh.lumen.data.AlbumSettings
import com.subhashh.lumen.data.CollectionKeys
import com.subhashh.lumen.data.LibraryFilter
import com.subhashh.lumen.data.LibrarySort
import com.subhashh.lumen.data.MediaCollections
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.isScreenshot
import com.subhashh.lumen.ui.collections.heroSubtitle
import com.subhashh.lumen.ui.components.GlassMenu
import com.subhashh.lumen.ui.components.GlassTabBar
import com.subhashh.lumen.ui.components.LumenTab
import com.subhashh.lumen.ui.hidden.HiddenFolder
import com.subhashh.lumen.ui.hidden.hiddenFolders
import com.subhashh.lumen.ui.library.GridSections
import com.subhashh.lumen.ui.library.LibraryViewModel
import com.subhashh.lumen.ui.library.SectionMode
import com.subhashh.lumen.ui.library.ZoomLevel
import com.subhashh.lumen.ui.library.periods
import com.subhashh.lumen.ui.settings.SettingsCategory
import com.subhashh.lumen.ui.settings.UpdateSession
import com.subhashh.lumen.ui.transition.CoverTransition
import com.subhashh.lumen.ui.transition.CoverTransitionOverlay
import com.subhashh.lumen.ui.transition.HeroCover
import com.subhashh.lumen.ui.transition.PhotoTransition
import com.subhashh.lumen.ui.transition.PhotoTransitionOverlay
import com.subhashh.lumen.ui.transition.viewerFaceKey
import com.subhashh.lumen.ui.viewer.fullScreenRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A photo another app opened in Lumen: it, and the folder to swipe through. */
internal data class OpenedPhoto(val id: Long, val bucketId: Long) {
    val key = CollectionKeys.roll(bucketId)
}

@Composable
internal fun MainScaffold(
    viewModel: LibraryViewModel,
    pick: PickRequest?,
    onPicked: (List<MediaItem>) -> Unit,
    onCancelPick: () -> Unit,
    /** Onboarding's last screen, to fly from into the grid; null otherwise. */
    entrance: com.subhashh.lumen.ui.onboarding.OnboardingExit? = null,
    onEntranceDone: () -> Unit = {},
    /** Another app (the camera) opened this photo: only its viewer shows, and closing it is [onLeave]. */
    opened: OpenedPhoto? = null,
    onLeave: () -> Unit = {},
) {
    rememberMainState(viewModel, pick).Scaffold(pick, onPicked, onCancelPick, entrance, onEntranceDone, opened, onLeave)
}

@Composable
private fun MainState.Scaffold(
    pick: PickRequest?,
    onPicked: (List<MediaItem>) -> Unit,
    onCancelPick: () -> Unit,
    /** Onboarding's last screen, to fly from into the grid; null otherwise. */
    entrance: com.subhashh.lumen.ui.onboarding.OnboardingExit? = null,
    onEntranceDone: () -> Unit = {},
    opened: OpenedPhoto? = null,
    onLeave: () -> Unit = {},
) {
    val loadedLibrary by viewModel.items.collectAsState()
    // A picker shows only the asked-for types, everywhere: grids, albums, search.
    val library = remember(loadedLibrary, pick) { pick?.let { p -> loadedLibrary?.filter(p::accepts) } ?: loadedLibrary }
    /** A grid's selection changed to [ids]: update the picks from that grid, keep the others. */
    val setPicked = { ids: Set<Long>?, gridItems: List<MediaItem> ->
        val chosen = ids.orEmpty()
        val gridIds = gridItems.mapTo(HashSet()) { it.id }
        picked = picked.filterKeys { it in chosen || it !in gridIds } + gridItems.filter { it.id in chosen }.associateBy { it.id }
    }
    val allItems by viewModel.allItems.collectAsState()
    val excluded by viewModel.excluded.collectAsState()
    val hidden by viewModel.hidden.collectAsState()
    val hiddenAll by viewModel.hiddenAll.collectAsState()
    // Folder grouping stats each folder for .nomedia, so it runs off the main thread.
    val hiddenFolderList by produceState<List<HiddenFolder>?>(null, hidden) {
        value = hidden?.let { withContext(Dispatchers.IO) { hiddenFolders(it) } }
    }
    val trash by viewModel.trash.collectAsState()
    // Out of onboarding: always the Library's root, whatever was open before it restarted (Show
    // Onboarding comes from Settings), so the photos have their cells to land in.
    LaunchedEffect(entrance) {
        if (entrance == null) return@LaunchedEffect
        settingsPage = null
        openCollection = null
        searching = false
        viewerSource = null
        tab = LumenTab.Library
    }

    val backdrop = rememberLayerBackdrop()
    // Hoisted so grids keep their position across tab switches and while the viewer is open.
    val libraryGrid = rememberLazyGridState()
    val collectionGrid = key(openCollection) { rememberLazyGridState() }
    // Collections and Hidden's folder list keep their place while a folder is open.
    val collectionsGrid = rememberLazyGridState()
    val hiddenGrid = rememberLazyGridState()
    val transition = remember { PhotoTransition() }
    val coverTransition = remember { CoverTransition() }
    val reduceMotion = com.subhashh.lumen.ui.theme.LocalMotion.current.reduce
    val viewerBackground = MaterialTheme.colorScheme.background

    // An update is waiting (found by Software Update, now or on an earlier day): a dot on Settings.
    val installedVersion = remember { com.subhashh.lumen.data.Updater.installedVersion(context) }
    val updateWaiting = (((UpdateSession.state as? UpdateSession.State.Result)?.check as? com.subhashh.lumen.data.Updater.Check.Available)?.release?.version
        ?: prefs.availableUpdate)?.let { com.subhashh.lumen.data.Updater.isNewer(it, installedVersion) } == true
    /** The fast-scroll label in the current sort: month, first letter, or size. */
    val scrollLabel: (MediaItem) -> String = remember(sort) {
        when (sort) {
            LibrarySort.Date -> { item -> ScrollMonth.format(java.util.Date(item.takenAt)) }
            LibrarySort.Name -> { item -> item.name.firstOrNull()?.uppercaseChar()?.toString() ?: "#" }
            LibrarySort.Size -> { item -> android.text.format.Formatter.formatShortFileSize(context, item.size) }
        }
    }
    /** Oldest first by date: the order Years / Months and "newest at the bottom" are built on. */
    val chronological = sort == LibrarySort.Date && !sortDescending
    val material = com.subhashh.lumen.ui.theme.Lumen.material
    // Until an order is chosen it follows the style (newest first in Material): take it up on a change.
    LaunchedEffect(material) { sortDescending = prefs.sortDescending }
    /** Years and Months: for Lumen's own style, oldest first by date. The Material style has neither. */
    val zoomable = chronological && !material
    // A wide window (tablet, desktop mode) and the phone keep their own column choices; the
    // grids switch to the right set when the window crosses the line.
    val wideWindow = com.subhashh.lumen.ui.components.isWideWindow()
    LaunchedEffect(wideWindow) {
        gridColumns = if (wideWindow) prefs.gridColumnsWide else prefs.gridColumns
        albumColumns = if (wideWindow) prefs.albumColumnsWide else prefs.albumColumns
        searchColumns = if (wideWindow) prefs.searchColumnsWide else prefs.searchColumns
    }
    val onGridColumns = { columns: Int ->
        gridColumns = columns
        if (wideWindow) prefs.gridColumnsWide = columns else prefs.gridColumns = columns
    }
    val onAlbumColumns = { columns: Int ->
        albumColumns = columns
        if (wideWindow) prefs.albumColumnsWide = columns else prefs.albumColumns = columns
    }
    val switchDistance = with(LocalDensity.current) { ZoomBarSwitchDistance.toPx() }
    val zoomBarScroll = remember(switchDistance) {
        object : NestedScrollConnection {
            // Distance dragged in the current direction; a nudge shouldn't flip the bar.
            var run = 0f

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || consumed.y == 0f) return Offset.Zero
                run = if (run == 0f || (run > 0f) == (consumed.y > 0f)) run + consumed.y else consumed.y
                if (run > switchDistance) zoomBar = true
                else if (run < -switchDistance) zoomBar = false
                return Offset.Zero
            }
        }
    }
    val monthsList = rememberLazyListState()
    val yearsList = rememberLazyListState()
    SideEffect { transition.fitCells = gridStyle == com.subhashh.lumen.ui.library.GridStyle.AspectRatio }

    val utilities = remember(library, trash, pick) {
        MediaCollections.utilities(context, library.orEmpty(), trash).filter {
            // Nothing to pick from the trash, and Hidden stays locked away.
            pick == null || (it.key != CollectionKeys.RecentlyDeleted && it.key != CollectionKeys.Hidden)
        }
    }
    val updateAlbums = { change: (AlbumSettings) -> AlbumSettings ->
        albumSettings = change(albumSettings)
        prefs.albumSettings = albumSettings
    }
    val folders = remember(library, albumSettings) { MediaCollections.folders(library.orEmpty(), albumSettings) }
    // People (Settings → Smart Search → Faces), reloaded as the face pass finds them: at most
    // every couple of seconds, since it saves after every photo. Also when the library changes:
    // covers come only from photos it shows, so a deleted cover is replaced at once.
    val peopleRows by produceState(emptyList<com.subhashh.lumen.ai.Person>(), library) {
        val shown = library?.mapTo(HashSet()) { it.id }
        val load = suspend {
            withContext(Dispatchers.IO) {
                if (!com.subhashh.lumen.ai.FaceModel.installed(context)) emptyList()
                else com.subhashh.lumen.ai.FaceStore.of(context).people { shown == null || it in shown }
            }
        }
        // Right away at launch, so Collections has People from its first frame; after that only
        // once the face pass pauses its saving (it saves after every photo).
        value = load()
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        com.subhashh.lumen.ai.FaceStore.changes.drop(1).debounce(1_500).collect { value = load() }
    }
    // Only photos the library shows (no excluded folders, Hidden or trash); named people first.
    val allPeople = remember(peopleRows, library) {
        val byId = library.orEmpty().associateBy { it.id }
        peopleRows.asSequence()
            .mapNotNull { p -> byId[p.coverMediaId]?.let { p.copy(mediaIds = p.mediaIds.filterTo(HashSet()) { it in byId }) to it } }
            .filter { it.first.mediaIds.isNotEmpty() }
            .sortedWith(compareBy<Pair<com.subhashh.lumen.ai.Person, MediaItem>> { it.first.name == null }.thenByDescending { it.first.mediaIds.size })
            .toList()
    }
    val people = remember(allPeople) { allPeople.filterNot { it.first.hidden } }
    // Where photos were taken, in the photos this visit shows; the items as they are now.
    val allPlaces by viewModel.places.collectAsState()
    val places = remember(allPlaces, library, documentItems) {
        val byId = library.orEmpty().associateBy { it.id }
        val papers = documentItems.values.flatMapTo(HashSet()) { kind -> kind.map { it.id } }
        allPlaces.mapNotNull { place ->
            val there = place.mediaIds.filterTo(HashSet()) { it in byId }
            if (there.isEmpty()) return@mapNotNull null
            // The cover says what the place looked like: the newest favourite, else the newest
            // photo that isn't of a document, else whatever there is.
            val photos = there.map(byId::getValue).filterNot { it.isVideo }
            val cover = photos.filter { it.isFavorite }.maxByOrNull { it.takenAt }
                ?: photos.filterNot { it.id in papers || it.isScreenshot }.maxByOrNull { it.takenAt }
                ?: byId[place.cover.id] ?: byId.getValue(there.max())
            place.copy(cover = cover, mediaIds = there)
        }.sortedByDescending { it.count }
    }
    val placesGrid = rememberLazyGridState()
    val personOf = { key: String? -> CollectionKeys.personId(key)?.let { id -> allPeople.firstOrNull { it.first.id == id }?.first } }
    /** The photo across the top of an album's or person's page; null for pages without one. */
    val heroOf = { key: String? ->
        when {
            key == null -> null
            CollectionKeys.isFolder(key) -> folders.firstOrNull { it.key == key }?.cover?.let { HeroCover(key, it) }
            CollectionKeys.isPlace(key) -> places.firstOrNull { it.key == key }?.let { HeroCover(key, it.cover) }
            else -> CollectionKeys.personId(key)?.let { id -> allPeople.firstOrNull { it.first.id == id } }?.let { (person, cover) ->
                if (person.coverInVideo) HeroCover(key, cover, crop = com.subhashh.lumen.ai.FaceStore.cropFile(context, person.coverFaceId))
                else HeroCover(key, cover, face = person.coverBox)
            }
        }
    }
    /** After naming a face, grouping gathers that person's other faces that match (in the background). */
    val regroup = { scope.launch(Dispatchers.IO) { runCatching { com.subhashh.lumen.ai.FaceGrouping.run(com.subhashh.lumen.ai.FaceStore.of(context), com.subhashh.lumen.ai.FaceModel.recognizer(context)) } } }
    LaunchedEffect(CollectionKeys.personId(openCollection)) { personFilter = LibraryFilter.All }
    val peopleGrid = rememberLazyGridState()
    // A person who's gone (merged away, last photo taken out) can't stay open.
    LaunchedEffect(openCollection, peopleRows) {
        val id = CollectionKeys.personId(openCollection) ?: return@LaunchedEffect
        if (peopleRows.isNotEmpty() && peopleRows.none { it.id == id }) {
            openCollection = if (personFromPeople) CollectionKeys.People else null
        }
    }
    // Nor can a place whose last photo is gone.
    LaunchedEffect(openCollection, places) {
        if (CollectionKeys.isPlace(openCollection) && places.isNotEmpty() && places.none { it.key == openCollection }) {
            openCollection = CollectionKeys.overview(openCollection, personFromPeople, placeOverview)
        }
    }
    // A new album stops being "created" once something is in it: it's a real folder then.
    LaunchedEffect(folders) {
        val real = folders.filter { it.count > 0 }.mapTo(HashSet()) { it.relativePath }
        if (albumSettings.created.any { it in real }) updateAlbums { it.copy(created = it.created.filterNot(real::contains)) }
    }
    // The Library tab is filtered by the ≡ menu; the viewer and selection page through the same list.
    val libraryItems = remember(library, filter, sort, sortDescending) {
        library.orEmpty()
            .let { all -> if (filter == LibraryFilter.All) all else all.filter(filter::matches) }
            .let { sort.apply(it, sortDescending) }
    }
    // The Library by date shows takes of the same shot as one photo. Picking for another app, every photo counts.
    val stackGroups by viewModel.stacks.collectAsState()
    val stacking = stackPhotos && pick == null
    LaunchedEffect(stacking) { if (stacking) viewModel.watchStacks() }
    val stacked = remember(libraryItems, stackGroups, stacking, sort, stackTops, stackApart) {
        if (stacking && sort == LibrarySort.Date) com.subhashh.lumen.data.StackedItems.of(libraryItems, stackGroups, stackTops, stackApart)
        else com.subhashh.lumen.data.StackedItems.none(libraryItems)
    }
    val search = searchResults(library, folders, people, allPeople, places)
    val searchSections = search.searchSections
    val smartPending = search.smartPending
    val personMatches = search.personMatches
    val unnamedSubject = search.unnamedSubject
    val searchAlbums = search.searchAlbums
    val searchPlaces = search.searchPlaces
    val searchSuggestions = search.searchSuggestions
    val rememberSearch = search.rememberSearch
    val smartSuggestions = search.smartSuggestions
    val searchGrid = rememberLazyGridState()
    LaunchedEffect(searchQuery) { searchGrid.scrollToItem(0) }
    // Pages that open with a cover across the top start at the top, so by date the newest
    // photos come first, right under it.
    /** Another app's photo with the rest of its folder ([opened]). */
    val openedItems = remember(allItems, opened) { opened?.let { com.subhashh.lumen.data.ExternalMedia.folder(allItems.orEmpty(), it.bucketId) }.orEmpty() }
    val coverPageDescending = sort == LibrarySort.Date || sortDescending
    val itemsOf = { key: String ->
        when (key) {
            CollectionKeys.Library -> libraryItems
            // Its list is from all photos: the camera's folder may be excluded from the library.
            opened?.key -> openedItems
            CollectionKeys.Search -> searchSections?.firstOrNull { it.id == searchSection }?.ordered()?.items.orEmpty()
            CollectionKeys.Hidden -> if (hiddenUnlocked) hidden.orEmpty() else emptyList()
            else -> personOf(key)?.let { person ->
                // A person's page has its own Show and Sort (its ⋯ menu).
                personSort.apply(
                    library.orEmpty().filter { it.id in person.mediaIds && (personFilter == LibraryFilter.All || personFilter.matches(it)) },
                    personSortDescending,
                )
            } ?: CollectionKeys.hiddenFolderId(key)?.let { id ->
                if (hiddenUnlocked) hidden.orEmpty().filter { it.bucketId == id } else emptyList()
            } ?: CollectionKeys.documentQuery(key)?.let { documentItems[it].orEmpty() }
            ?: places.takeIf { CollectionKeys.isPlace(key) }?.let { all ->
                val there = all.firstOrNull { it.key == key }?.mediaIds.orEmpty()
                sort.apply(library.orEmpty().filter { it.id in there }, coverPageDescending)
            }
            ?: CollectionKeys.items(key, library.orEmpty(), trash).let {
                // Recently Deleted stays in deletion order; albums follow the Library's sort,
                // except that by date they read newest first, under their cover.
                when {
                    key == CollectionKeys.RecentlyDeleted -> it
                    CollectionKeys.isFolder(key) -> sort.apply(it, coverPageDescending)
                    else -> sort.apply(it, sortDescending)
                }
            }
        }
    }
    LaunchedEffect(settingsPage) {
        sectionMode = prefs.sectionMode
        curvedEdge = prefs.curvedEdge
        stackPhotos = prefs.stackPhotos
    }
    val gridSectionMode = if (sort == LibrarySort.Date) sectionMode else SectionMode.None
    // A wide window's grids flow (days side by side, GridSections.flowed), at the columns its
    // grid shows: the album's or person's column beside it taken off when it has one.
    val libraryFlow = if (wideWindow) com.subhashh.lumen.ui.components.scaledColumns(gridColumns) else 0
    val librarySections = remember(stacked, gridSectionMode, libraryFlow) {
        GridSections.of(context, stacked.shown, gridSectionMode).let { if (libraryFlow > 0) it.flowed(libraryFlow) else it }
    }
    /** The open album's photos and their headers, shared by its grid and the viewer's close flight. */
    val openItems = remember(documentItems, places, openCollection, library, trash, hidden, hiddenUnlocked, sort, sortDescending, allPeople, personFilter, personSort, personSortDescending) {
        openCollection?.takeIf { it != CollectionKeys.Hidden }?.let(itemsOf)
    }
    val collectionBesides = if (com.subhashh.lumen.ui.components.splitPages() && heroOf(openCollection) != null) com.subhashh.lumen.ui.transition.SplitWidth else 0.dp
    val collectionFlow = if (wideWindow) com.subhashh.lumen.ui.components.scaledColumns(gridColumns, collectionBesides) else 0
    val collectionSections = remember(openItems, gridSectionMode, openCollection, collectionFlow) {
        openItems?.let { GridSections.of(context, it, if (openCollection == CollectionKeys.RecentlyDeleted) SectionMode.None else gridSectionMode) }
            ?.let { if (collectionFlow > 0) it.flowed(collectionFlow) else it }
    }
    /** [heroOf] with the name and count it shows. */
    val heroWithLabel = { key: String? ->
        heroOf(key)?.let { cover ->
            val name = personOf(key)?.let { it.name ?: context.getString(R.string.main_add_name) } ?: places.firstOrNull { it.key == key }?.city?.name ?: folders.firstOrNull { it.key == key }?.title.orEmpty()
            cover.copy(title = name, subtitle = heroSubtitle(context, if (key == openCollection) openItems.orEmpty() else itemsOf(key!!)))
        }
    }
    // An album's or person's cover: the top 46% of the screen; a third in a wide window
    // (landscape, desktop mode), where 46% of the height is a wall of photo.
    val heroShare = if (screenSize.width > screenSize.height * 1.3f) HeroShareWide else HeroShare
    val heroHeight = with(LocalDensity.current) { (screenSize.height * heroShare).toDp() }
    val railPx = with(LocalDensity.current) { if (wideWindow) com.subhashh.lumen.ui.components.SideRail.toPx() else 0f }
    val density = LocalDensity.current
    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // A wide window's pages keep their cover in a column beside the grid: it flies there.
    val splitPages = com.subhashh.lumen.ui.components.splitPages()
    androidx.compose.runtime.SideEffect { coverTransition.split = splitPages }
    val heroRect = {
        if (splitPages) com.subhashh.lumen.ui.transition.splitCoverRect(density, statusInset)
        else androidx.compose.ui.geometry.Rect(0f, 0f, screenSize.width - railPx, screenSize.height * heroShare)
    }
    /** Opens [key], growing its cover out of its card when it has one on screen. */
    val openCollectionFromCard: (key: String) -> Unit = open@{ key ->
        if (coverTransition.flying || coverOpening) return@open
        if (key == CollectionKeys.Globe && !reduceMotion) {
            // The small globe itself grows into the full screen.
            scope.launch {
                globe.flight.prepare(if (globeFromPlaces) GlobeFlight.InPlaces else GlobeFlight.InCollections)
                openCollection = key
                globe.flight.openPrepared()
            }
            return@open
        }
        val cover = heroWithLabel(key) ?: run {
            openCollection = key
            return@open
        }
        coverOpening = true
        scope.launch {
            try {
                if (coverTransition.prepare(context, cover, heroRect())) {
                    openCollection = key
                    coverTransition.open()
                } else {
                    openCollection = key
                }
            } finally {
                coverOpening = false
                coverTransition.finish()
            }
        }
    }
    /** Leaves the open album or person for [target], shrinking its cover back into its card. */
    val closeCollection: (target: String?) -> Unit = close@{ target ->
        if (coverTransition.flying || coverOpening) return@close
        if (openCollection == CollectionKeys.Globe && !reduceMotion) {
            scope.launch {
                globe.hold()
                globe.flight.close(if (target == CollectionKeys.Places) GlobeFlight.InPlaces else GlobeFlight.InCollections)
                if (openCollection == CollectionKeys.Globe) openCollection = target
                globe.whole()
                globe.flight.finish()
            }
            return@close
        }
        if (openCollection == CollectionKeys.Globe) globe.whole()
        val back = viewerReturn
        if (back != null && openCollection == back.person) {
            // Opened from the viewer's details sheet: back into its face there, the viewer as it was.
            val cover = heroWithLabel(openCollection)?.let { it.copy(cellKey = viewerFaceKey(it.key)) }
            coverOpening = true
            coverTransition.overViewer = true
            scope.launch {
                try {
                    if (cover != null) coverTransition.close(cover, heroRect())
                } finally {
                    tab = back.tab
                    openCollection = back.openCollection
                    searching = back.searching
                    personFromPeople = back.personFromPeople
                    viewerReturn = null
                    coverTransition.finish()
                    coverOpening = false
                }
            }
            return@close
        }
        val cover = heroWithLabel(openCollection) ?: run {
            openCollection = target
            return@close
        }
        coverOpening = true
        scope.launch {
            try {
                coverTransition.close(cover, heroRect())
            } finally {
                openCollection = target
                coverTransition.finish()
                coverOpening = false
            }
        }
    }
    val months = remember(stacked) { periods(context, stacked.shown, byYear = false) }
    val years = remember(stacked) { periods(context, stacked.shown, byYear = true) }
    // A new filter starts at its newest item, like opening the Library.
    // Also out of onboarding: the newest photos are the ones it showed, so they're on screen.
    LaunchedEffect(filter, sort, sortDescending, entrance) {
        if (libraryItems.isNotEmpty()) libraryGrid.scrollToItem(if (chronological) librarySections.entries.lastIndex else 0)
    }
    // Years / Months only make sense oldest-first by date; any other order goes back to All.
    LaunchedEffect(zoomable) {
        if (!zoomable) {
            zoomLevel = ZoomLevel.All
            zoomBar = false
        }
    }
    // Years and Months start at the newest card too: once when first loaded, and on a new filter.
    LaunchedEffect(months.isNotEmpty(), filter, chronological) {
        if (months.isNotEmpty()) monthsList.scrollToItem(if (chronological) months.lastIndex else 0)
    }
    LaunchedEffect(years.isNotEmpty(), filter, chronological) {
        if (years.isNotEmpty()) yearsList.scrollToItem(if (chronological) years.lastIndex else 0)
    }

    val viewerOpen = viewerSource != null && viewerReturn == null
    // Opened by another app: the viewer goes straight up, with none of Lumen's pages behind it until
    // something in the viewer leads there (a person's page, Search).
    var openedShown by rememberSaveable { mutableStateOf(false) }
    val alone = opened != null && viewerReturn == null && (!openedShown || viewerSource == opened.key)
    LaunchedEffect(opened) {
        if (opened == null || openedShown) return@LaunchedEffect
        viewerStart = itemsOf(opened.key).indexOfFirst { it.id == opened.id }.coerceAtLeast(0)
        viewerSession++
        viewerSource = opened.key
        openedShown = true
    }
    // Gone somewhere else from the person opened in the viewer: the parked viewer isn't coming back.
    LaunchedEffect(tab, openCollection, searching) {
        val back = viewerReturn ?: return@LaunchedEffect
        if (!coverOpening && (tab != LumenTab.Collections || openCollection != back.person || searching)) {
            viewerReturn = null
            viewerSource = null
        }
    }
    val inCollection = tab == LumenTab.Collections && openCollection != null && !searching
    // Settings opens from either tab and covers it; Back returns to where it was opened.
    val inSettings = settingsPage != null && !searching
    /** The globe has the whole screen: no tab bar, no side column. */
    val globeOpen = inCollection && settingsPage == null && openCollection == CollectionKeys.Globe
    // Back goes up one level: a sub-page to its category, a category to Settings, Settings out.
    /** The Settings page one level up from [page]; null out of Settings. */
    val settingsParent = { page: String? ->
        when {
            page == SettingsLicenses -> settingsCategoryPage(SettingsCategory.About)
            page == SettingsExcluded -> settingsCategoryPage(SettingsCategory.Library)
            page?.startsWith(SettingsCategoryPrefix) == true -> SettingsMain
            else -> null
        }
    }
    val popSettings = {
        settingsHighlight = null
        settingsPage = settingsParent(settingsPage)
    }
    LaunchedEffect(settingsPage == null) { if (settingsPage == null) forgetSettingsScroll() }
    // Material: back is Android's gesture, with the page it leads to drawn under the one on top
    // (no Back button). What that page is follows the same rules Back itself does.
    val backGesture = remember { com.subhashh.lumen.ui.components.BackGesture() }
    val pageBack = backGesture.takeIf { material }
    val coverOpen = CollectionKeys.hasCover(openCollection)
    /** Where Back leads from an open collection: a folder inside Hidden steps back to Hidden's list, not out of it. */
    val collectionParent = { key: String? ->
        when {
            CollectionKeys.hiddenFolderId(key.orEmpty()) != null -> CollectionKeys.Hidden
            CollectionKeys.overview(key, personFromPeople, placeOverview) != null -> CollectionKeys.overview(key, personFromPeople, placeOverview)
            key == CollectionKeys.Globe && globeFromPlaces -> CollectionKeys.Places
            // Lumen style: a kind of document was opened from the Documents page.
            CollectionKeys.documentQuery(key) != null && !material -> CollectionKeys.Documents
            else -> null
        }
    }
    val merging = openCollection == CollectionKeys.People && mergeFrom != null
    val parentOf = { nav: PageNav ->
        when {
            nav.searching -> nav.copy(searching = false)
            nav.settingsPage != null -> nav.copy(settingsPage = settingsParent(nav.settingsPage))
            nav.tab == LumenTab.Collections && nav.openCollection != null -> nav.copy(openCollection = collectionParent(nav.openCollection))
            else -> null
        }
    }
    val currentNav = PageNav(searching, settingsPage, tab, openCollection)
    // Choosing who to merge with goes back to the person it started from: no page preview for that.
    // A person opened from a photo's details goes back into that photo (the viewer, as it was):
    // its own flight, not a page preview.
    val fromViewer = viewerReturn?.let { it.person == openCollection } == true
    val previousNav = if (material && !viewerOpen && !merging && !fromViewer) parentOf(currentNav) else null
    val navTrail = remember(previousNav) { generateSequence(previousNav) { parentOf(it) }.drop(1).toList() }
    PageBack(enabled = searching && !viewerOpen, gesture = pageBack) { searching = false }
    PageBack(
        enabled = inCollection && !viewerOpen,
        // Nor while a cover is still flying: Back then waits for it, as it always did.
        gesture = pageBack.takeIf { !merging && !fromViewer && !globeOpen && !coverOpening && !coverTransition.flying },
        // A plain back press sends an album's or person's cover flying home, as tapping Back did.
        animatePress = !coverOpen,
    ) { animated ->
        val target = if (merging) CollectionKeys.person(mergeFrom!!).also { mergeFrom = null } else collectionParent(openCollection)
        // Already animated away under the thumb: just be on the page beneath.
        if (animated) openCollection = target else closeCollection(target)
    }
    // Material: the globe follows the thumb back towards the small one, instead of the page sliding off.
    androidx.activity.compose.PredictiveBackHandler(enabled = material && globeOpen && !viewerOpen && !reduceMotion) { events ->
        val home = collectionParent(openCollection)
        try {
            events.collect { globe.flight.pull(if (home == CollectionKeys.Places) GlobeFlight.InPlaces else GlobeFlight.InCollections, it.progress) }
            closeCollection(home)
        } catch (given: kotlin.coroutines.cancellation.CancellationException) {
            scope.launch { globe.flight.open() }
            throw given
        }
    }
    PageBack(enabled = inSettings && !viewerOpen, gesture = pageBack) { popSettings() }

    val endSelection = {
        selection = null
        albumSelection = null
        peopleSelection = null
    }
    val selectableKey = when {
        // Search's results, once something is typed (not while picking for another app).
        searching -> if (searchQuery.isNotBlank() && pick == null) CollectionKeys.Search else null
        tab == LumenTab.Library && zoomLevel == ZoomLevel.All -> CollectionKeys.Library
        tab == LumenTab.Library -> null
        // Hidden's top level is a list of folders, not photos.
        openCollection == CollectionKeys.Hidden -> null
        else -> openCollection
    }
    val selectableItems = selectableKey?.let(itemsOf).orEmpty()
    // Which album list is on screen, if any: Collections' albums or Hidden's folders.
    val albumScope = when {
        searching || settingsPage != null -> null
        tab == LumenTab.Collections && openCollection == null -> AlbumsScope
        openCollection == CollectionKeys.Hidden && hiddenUnlocked -> CollectionKeys.Hidden
        else -> null
    }
    val albumKeys = when (albumScope) {
        AlbumsScope -> folders.map { it.key }
        CollectionKeys.Hidden -> hiddenFolderList.orEmpty().map { it.collection.key }
        else -> emptyList()
    }
    LaunchedEffect(albumScope) { albumSelection = null }
    LaunchedEffect(albumKeys) {
        val keys = albumKeys.toHashSet()
        albumSelection = albumSelection?.filterTo(HashSet()) { it in keys }
    }
    val selecting = selection != null || albumSelection != null || peopleSelection != null
    LaunchedEffect(openCollection, tab) { if (openCollection != CollectionKeys.People || tab != LumenTab.Collections) peopleSelection = null }
    /** Where the selection is: a grid's key, or the album list's scope. */
    val selectionScope = if (albumSelection != null) albumScope else selectableKey
    // Leaving the screen ends selection; refreshes drop ids that no longer exist.
    LaunchedEffect(selectableKey) { selection = null }
    LaunchedEffect(selectableItems) {
        val ids = selectableItems.mapTo(HashSet()) { it.id }
        selection = selection?.filterTo(HashSet()) { it in ids }
    }
    BackHandler(enabled = selecting && !viewerOpen) { endSelection() }
    // A keyboard's shortcuts that work anywhere (the viewer and grids add their own).
    com.subhashh.lumen.ui.components.KeyShortcuts(com.subhashh.lumen.ui.components.LumenKeys.Layer.Anywhere, enabled = !viewerOpen && pick == null) { event ->
        val ctrl = event.isCtrlPressed || event.isMetaPressed
        val goTab = { target: LumenTab ->
            // As a tap on the tab: again on the current one goes back to its top.
            if (target == tab && !searching) openCollection = null
            settingsPage = null
            tab = target
            searching = false
        }
        when {
            (ctrl && event.keyCode == android.view.KeyEvent.KEYCODE_F) || (!ctrl && event.keyCode == android.view.KeyEvent.KEYCODE_SLASH) -> {
                settingsPage = null
                if (!searching) focusSearch = true
                searching = true
                true
            }
            ctrl && event.keyCode == android.view.KeyEvent.KEYCODE_1 -> { goTab(LumenTab.Library); true }
            ctrl && event.keyCode == android.view.KeyEvent.KEYCODE_2 -> { goTab(LumenTab.Collections); true }
            ctrl && event.keyCode == android.view.KeyEvent.KEYCODE_COMMA -> {
                if (settingsPage == null) settingsPage = SettingsMain
                true
            }
            else -> false
        }
    }
    val selectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.refresh()
            endSelection()
        }
    }
    val selectedItems = remember(selection, selectableItems, albumSelection, library, hidden) {
        val albums = albumSelection
        when {
            albums == null -> selection?.let { ids -> selectableItems.filter { it.id in ids } }.orEmpty()
            albumScope == CollectionKeys.Hidden -> hidden.orEmpty().filter { CollectionKeys.hiddenFolder(it.bucketId) in albums }
            else -> library.orEmpty().filter { CollectionKeys.folder(it.bucketId) in albums }
        }
    }
    BackHandler(enabled = menuOpen) { menuOpen = false }
    BackHandler(enabled = selectionMenuOpen) { selectionMenuOpen = false }
    val toast = { message: String -> Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
    val activity = LocalActivity.current
    val backup = backupLaunchers(library, activity, toast, selectionLauncher)
    val favoritesLauncher = backup.favoritesLauncher
    val exportLauncher = backup.exportLauncher
    val importLauncher = backup.importLauncher
    val hiddenActions = hiddenActions(library, hidden, excluded, activity, toast, endSelection)
    val needsAllFiles = hiddenActions.needsAllFiles
    val openHidden = hiddenActions.openHidden
    val showHidden = hiddenActions.showHidden
    val resetLock = hiddenActions.resetLock
    val unhide = hiddenActions.unhide
    val hide = hiddenActions.hide
    val hideFolders = hiddenActions.hideFolders
    val runEncryption = hiddenActions.runEncryption
    val shareHidden = hiddenActions.shareHidden
    val deleteHidden = hiddenActions.deleteHidden
    val confirmDelete = hiddenActions.confirmDelete
    val fileActions = fileActions(toast, endSelection)
    val excludeFolders = fileActions.excludeFolders
    val excludeFromHidden = fileActions.excludeFromHidden
    val withWriteAccess = fileActions.withWriteAccess
    val finish = fileActions.finish
    val toAlbum = fileActions.toAlbum
    val rotate = fileActions.rotate
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Material's Photos page has no title over it: the grid starts right under the top buttons.
    val gridPadding = PaddingValues(top = statusTop + (if (material) 64.dp else 96.dp), bottom = navBottom + 96.dp)

    // Grow the tapped photo out of its cell, then build the viewer behind it before revealing,
    // so the viewer's setup cost never stutters the animation.
    val openViewer: (key: String, index: Int) -> Unit = open@{ key, index ->
        // Picking: a tap chooses instead of opening.
        if (pick != null) {
            val item = itemsOf(key).getOrNull(index) ?: return@open
            if (!pick.multiple) onPicked(listOf(item))
            else picked = if (item.id in picked) picked - item.id else picked + (item.id to item)
            return@open
        }
        if (transition.item != null) return@open
        // A slideshow of chosen photos goes through all of them; else a stack is one page, as it's one cell.
        val item = (if (key == CollectionKeys.Library && slideshowOf == null) stacked.shown else itemsOf(key)).getOrNull(index) ?: return@open
        stackShown = emptyMap()
        if (viewerReturn != null) {
            viewerReturn = null
            viewerSource = null
        }
        viewerSession++
        // Reduce Motion: the viewer just appears, no flight out of the cell.
        if (reduceMotion) {
            viewerStart = index
            viewerSource = key
            return@open
        }
        transition.flight = scope.launch {
            val target = fullScreenRect(item, screenSize.width.toFloat(), screenSize.height.toFloat())
            transition.open(item, target, viewerBackground)
            viewerStart = index
            viewerSource = key
            withFrameNanos { }
            withFrameNanos { }
            transition.finish()
        }
    }

    // A photo reminder's notification was tapped: open its photo once the library is in.
    OpenFromReminder(ready = library != null) { id ->
        val top = stacked.top(id)
        val index = stacked.shown.indexOfFirst { it.id == top }
        if (index >= 0) {
            openViewer(CollectionKeys.Library, index)
            if (top != id) stackShown = mapOf(top to id)
        }
        index >= 0
    }

    val collectionPages = collectionPages(pick, library, utilities, folders, people, allPeople, statusTop, navBottom, collectionsGrid, peopleGrid, coverTransition, personOf, onAlbumColumns, openHidden, openCollectionFromCard, places, placesGrid)
    val peoplePage = collectionPages.peoplePage
    val collectionsPage = collectionPages.collectionsPage
    val documentsPage = collectionPages.documentsPage
    // A right-click on a photo or album opens the selection's menu where it was clicked.
    val openSelectionMenuAt = remember { { at: androidx.compose.ui.geometry.Offset -> selectionMenuAt = at; selectionMenuOpen = true } }
    androidx.compose.runtime.CompositionLocalProvider(com.subhashh.lumen.ui.components.LocalSelectionMenuAt provides openSelectionMenuAt) {
    Box(Modifier.fillMaxSize().onSizeChanged { screenSize = it }) {
        // Everything the glass controls refract lives inside this layer.
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .background(MaterialTheme.colorScheme.background),
        ) {
            // Material: a page that's newly on screen springs up into place. Albums and people
            // arrive on their covers instead, so they (and the page under them) are left alone.
            val coverKey = openCollection?.takeIf { CollectionKeys.hasCover(it) }
            val pageKey = when {
                searching -> "search"
                settingsPage != null -> settingsPage
                tab == LumenTab.Library -> "library"
                // The globe arrives, and goes, by growing out of the small one.
                coverKey != null || openCollection == CollectionKeys.Globe -> null
                else -> openCollection ?: "collections"
            }
            val arrival = remember { androidx.compose.animation.core.Animatable(1f) }
            val lastPage = remember { arrayOfNulls<String>(1) }
            val sideways = remember { FloatArray(1) }
            val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
            LaunchedEffect(pageKey) {
                if (pageKey == null) return@LaunchedEffect
                val first = lastPage[0] == null
                val changed = lastPage[0] != pageKey
                // Between the tabs: sideways, the way the tab lies. (A page deeper has its own way in, in MainPages.)
                val tabs = listOf("library", "collections")
                sideways[0] = if (lastPage[0] in tabs && pageKey in tabs) (if (pageKey == "library") -1f else 1f) else 0f
                lastPage[0] = pageKey
                // Not after a back: that page was already there, under the one that left.
                val cameBack = backGesture.arrived
                backGesture.arrived = false
                if (material && changed && !first && !reduceMotion && !cameBack && previousNav == null) {
                    arrival.snapTo(0f)
                    arrival.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 380f))
                }
            }
            Box(
                // Wide windows: the right edge is a column of its own (page buttons, side bar),
                // so nothing on the page sits under them.
                Modifier.fillMaxSize().padding(end = if (wideWindow && !globeOpen) com.subhashh.lumen.ui.components.SideRail else 0.dp).graphicsLayer {
                    val a = arrival.value
                    if (a != 1f) {
                        alpha = (a * 1.8f).coerceIn(0f, 1f)
                        if (sideways[0] != 0f) translationX = sideways[0] * (if (rtl) -1f else 1f) * size.width * 0.22f * (1f - a)
                        else translationY = 20.dp.toPx() * (1f - a)
                    }
                },
            ) {
            if (!alone) MainPages(this@Scaffold, pick, library, allItems, excluded, hidden, hiddenAll, hiddenFolderList, utilities, folders, stacked, librarySections, openItems, collectionSections, months, years, selectedItems, searchSections, searchAlbums, searchPlaces, personMatches, unnamedSubject, smartPending, smartSuggestions, searchSuggestions, chronological, scrollLabel, statusTop, navBottom, gridPadding, heroHeight, libraryGrid, collectionGrid, hiddenGrid, searchGrid, monthsList, yearsList, zoomBarScroll, transition, coverTransition, activity, exportLauncher, favoritesLauncher, importLauncher, itemsOf, personOf, heroWithLabel, setPicked, onGridColumns, onAlbumColumns, rememberSearch, toast, needsAllFiles, openHidden, openViewer, collectionsPage, peoplePage, people, previousNav, navTrail, coverOpen && !searching && settingsPage == null, backGesture, documentsPage, collectionPages.placesPage, collectionPages.globePage)
            }
            if (!coverTransition.overViewer) CoverTransitionOverlay(coverTransition)
        }


        // The buttons over a page go with it: they fade as a back gesture pulls it away.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - maxOf(backGesture.eased * 1.5f, backGesture.commit)).coerceIn(0f, 1f) }) {
        if (!alone) MainTopControls(this@Scaffold, pick, onPicked, onCancelPick, backdrop, navBottom, trash, allPeople, people, albumKeys, selectableItems, selectedItems, selecting, viewerOpen, inCollection, inSettings, updateWaiting, coverTransition, selectionLauncher, personOf, rememberSearch, endSelection, updateAlbums, popSettings, closeCollection)
        }

        // Always composed, even under the viewer: recreating it means recompiling its glass
        // shaders right as a photo flies home.
        // Hidden (alpha 0, so the GPU skips its blur entirely) from the instant a photo starts
        // opening until one flies back home, where it fades in again.
        // Settings is a pushed page, like iOS: no tab bar under it.
        // Material's search is a screen of its own, the field at the bottom where the bar was.
        val tabBarHidden = alone || viewerOpen || transition.opening || selecting || inSettings || (material && searching) || (globeOpen && !globe.flight.closing)
        val tabBarAlpha by animateFloatAsState(
            targetValue = if (tabBarHidden) 0f else 1f,
            animationSpec = if (globeOpen) tween(durationMillis = 180) else if (tabBarHidden) snap() else tween(durationMillis = 220),
            label = "tabBarAlpha",
        )
        // Wide windows: the bar stands on the right edge, low, where a thumb rests.
        if (com.subhashh.lumen.ui.components.isWideWindow()) {
            com.subhashh.lumen.ui.components.GlassSideBar(
                backdrop = backdrop,
                enabled = !tabBarHidden,
                selected = tab.takeUnless { searching },
                onSelect = { selected ->
                    if (selected == tab && !searching) openCollection = null
                    settingsPage = null
                    tab = selected
                    searching = false
                },
                searchSelected = searching,
                onSearch = {
                    if (!searching) focusSearch = true
                    searching = true
                },
                zoomLevel = zoomLevel.takeIf { tab == LumenTab.Library && !searching },
                onZoomLevel = { zoomLevel = it },
                showZoom = zoomable && (zoomBar || zoomLevel != ZoomLevel.All),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .graphicsLayer { alpha = tabBarAlpha }
                    .padding(end = 16.dp, bottom = navBottom + 16.dp),
            )
        } else run {
            GlassTabBar(
                backdrop = backdrop,
                enabled = !tabBarHidden,
                selected = tab.takeUnless { searching },
                onSelect = { selected ->
                    // Tapping the current tab again pops back to its root, like iOS.
                    if (selected == tab && !searching) openCollection = null
                    // Settings covers whichever tab opened it; any tab tap leaves it.
                    settingsPage = null
                    tab = selected
                    searching = false
                },
                searchSelected = searching,
                onSearch = {
                    if (!searching) focusSearch = true
                    searching = true
                },
                zoomLevel = zoomLevel.takeIf { tab == LumenTab.Library && !searching },
                onZoomLevel = { zoomLevel = it },
                showZoom = zoomable && (zoomBar || zoomLevel != ZoomLevel.All),
                onShowTabs = {
                    zoomBar = false
                    zoomLevel = ZoomLevel.All
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer { alpha = tabBarAlpha }
                    .padding(start = 16.dp, end = 16.dp, bottom = navBottom + 12.dp),
            )
        }

        GlassMenu(
            backdrop = backdrop,
            open = menuOpen && tab == LumenTab.Library && !viewerOpen && settingsPage == null,
            onDismiss = { menuOpen = false },
            sections = listOf(
                com.subhashh.lumen.ui.library.viewMenuItems(
                    filter = filter,
                    onFilter = {
                        filter = it
                        prefs.libraryFilter = it
                    },
                    sort = sort,
                    descending = sortDescending,
                    onSort = { newSort, descending ->
                        sort = newSort
                        sortDescending = descending
                        prefs.librarySort = newSort
                        prefs.sortDescending = descending
                    },
                    gridStyle = gridStyle,
                    onGridStyle = {
                        gridStyle = it
                        prefs.gridStyle = it
                    },
                ),
            ),
            origin = TransformOrigin(1f, 0f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 64.dp, end = 16.dp),
        )

        MainSelectionBars(this@Scaffold, backdrop, navBottom, viewerOpen, selecting, selectionScope, selectableKey, selectableItems, selectedItems, folders, hidden, selectionLauncher, personOf, toast, endSelection, updateAlbums, openViewer, rotate, excludeFolders, excludeFromHidden, hide, hideFolders, unhide, shareHidden, deleteHidden, confirmDelete)

        MainViewer(this@Scaffold, library, libraryItems, stacked, trash, allPeople, searchSections, searchAlbums, searchPlaces, personMatches, unnamedSubject, smartPending, librarySections, collectionSections, libraryGrid, searchGrid, collectionGrid, transition, coverTransition, reduceMotion, itemsOf, personOf, heroWithLabel, heroRect, toast, updateAlbums, rotate, excludeFolders, hide, hideFolders, unhide, shareHidden, deleteHidden, confirmDelete, onLeave.takeIf { opened != null })

        MainDialogs(this@Scaffold, pick, library, folders, allPeople, coverTransition, viewerOpen, selecting, activity, toast, endSelection, finish, withWriteAccess, toAlbum, updateAlbums, regroup, resetLock, runEncryption, showHidden)

        PhotoTransitionOverlay(transition)
        entrance?.let { exit ->
            com.subhashh.lumen.ui.onboarding.Entrance(exit, cellOf = { transition.cellRect(it) }, onDone = onEntranceDone)
        }
    }
    }
}
