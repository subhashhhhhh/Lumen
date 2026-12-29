package com.subhashh.lumen.ui.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.subhashh.lumen.data.Exclusions
import com.subhashh.lumen.data.HiddenIndex
import com.subhashh.lumen.data.vault.Vault
import com.subhashh.lumen.data.HiddenMedia
import com.subhashh.lumen.data.LumenPrefs
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.MediaRepository
import com.subhashh.lumen.data.PhotoStacks
import com.subhashh.lumen.data.Place
import com.subhashh.lumen.data.Places
import com.subhashh.lumen.data.edit.EditOriginals
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MediaRepository(application)
    private val prefs = LumenPrefs(application)

    /** Everything MediaStore has, excluded folders included (Settings needs them). */
    private val _allItems = MutableStateFlow<List<MediaItem>?>(null)
    val allItems: StateFlow<List<MediaItem>?> = _allItems.asStateFlow()

    private val _excluded = MutableStateFlow(prefs.exclusions)
    /** Folders (relative paths) Lumen ignores, each with its subfolders, and the exceptions. */
    val excluded: StateFlow<Exclusions> = _excluded.asStateFlow()

    /** The library as every screen sees it: excluded folders removed. Null until first loaded. */
    val items: StateFlow<List<MediaItem>?> = combine(_allItems, _excluded) { all, excluded ->
        all?.let { list -> if (excluded.isEmpty) list else list.filterNot { excluded.covers(it) } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Counts up as photos' locations are read, so [places] is worked out again. */
    private val placesRead = MutableStateFlow(0)
    /** Where the library's photos were taken, by city; fills in as [readPlaces] goes through them. */
    val places: StateFlow<List<Place>> = combine(items.filterNotNull(), placesRead) { library, _ -> library }
        .conflate()
        .map { library -> runCatching { Places.of(getApplication(), library) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var placesReading: Job? = null

    /** Reads where new and changed photos were taken; only their files' headers, so not worth waiting for a charger. */
    private fun readPlaces(all: List<MediaItem>) {
        val before = placesReading
        placesReading = viewModelScope.launch {
            before?.cancelAndJoin()
            Places.read(getApplication(), all) { placesRead.value++ }
        }
    }

    private val photoStacks = PhotoStacks(application)
    private val _stacks = MutableStateFlow<List<List<Long>>>(emptyList())
    /** Photos that are takes of the same shot ([PhotoStacks]), by id; what was found last time until it's looked at again. */
    val stacks: StateFlow<List<List<Long>>> = _stacks.asStateFlow()
    private val savedStacks = viewModelScope.launch { _stacks.value = photoStacks.saved() }

    /**
     * Keeps [stacks] up to date while it's collected (the main screen, with stacks on): after the
     * library changes, and as Smart Search and Text Reading get through it, at most every few seconds.
     */
    @OptIn(com.subhashh.lumen.ai.LumenAiEngine::class)
    suspend fun watchStacks() {
        merge(items.filterNotNull(), com.subhashh.lumen.ai.SmartIndex.progress, com.subhashh.lumen.ai.SmartIndex.textProgress)
            .conflate()
            .collect {
                val library = items.value ?: return@collect
                savedStacks.join()
                runCatching { photoStacks.find(library) }
                    .onSuccess { _stacks.value = it }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                delay(5_000)
            }
    }

    private val _trash = MutableStateFlow<List<MediaItem>>(emptyList())
    val trash: StateFlow<List<MediaItem>> = _trash.asStateFlow()

    private var reload: Job? = null
    private var watching = false
    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            // A burst of changes (the camera's pending file, then the saved one) is one reload.
            reload?.cancel()
            reload = viewModelScope.launch {
                delay(500)
                refresh()
            }
        }
    }

    /**
     * Reloads when MediaStore changes, while [on]: new photos and screenshots appear while Lumen is
     * on screen (a screenshot doesn't pause it), and a camera that finishes saving after Lumen came
     * back (#7). Off while Lumen isn't shown; coming back reloads anyway.
     */
    fun watchMedia(on: Boolean) {
        if (on == watching) return
        watching = on
        val resolver = getApplication<Application>().contentResolver
        if (on) {
            resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, mediaObserver)
            resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, mediaObserver)
        } else {
            resolver.unregisterContentObserver(mediaObserver)
            reload?.cancel()
        }
    }

    override fun onCleared() = watchMedia(false)

    private var loading: Job? = null
    private var loadAgain = false

    /**
     * Reads the library again. One read at a time: asked for during one, another follows it.
     * Moving photos one after another asks twice per photo, and each read holds the whole library.
     */
    fun refresh() {
        if (loading?.isActive == true) {
            loadAgain = true
            return
        }
        loading = viewModelScope.launch {
            do {
                loadAgain = false
                load()
            } while (loadAgain)
        }
    }

    private suspend fun load() {
        coroutineScope {
            val library = async { repository.loadLibrary() }
            val trash = async { repository.loadTrash() }
            val loaded = library.await()
            // Stacks first, so the grid opens with them closed.
            savedStacks.join()
            _allItems.value = loaded
            _trash.value = trash.await()
            readPlaces(loaded)
            // Kept originals follow photos that got a new id (shown again after hiding, moved) and
            // let go of those that are gone (see EditOriginals.prune); only with the whole library
            // in view, never with "Select photos" access.
            val all = _allItems.value.orEmpty()
            if (all.isNotEmpty() && seesWholeLibrary()) {
                val trashed = _trash.value.mapTo(HashSet()) { it.id }
                withContext(Dispatchers.IO) {
                    runCatching { EditOriginals.prune(getApplication(), all, trashed) }
                    runCatching { Places.prune(getApplication(), all.mapTo(HashSet(trashed)) { it.id }) }
                    runCatching { com.subhashh.lumen.data.edit.EditRecipes.prune(getApplication(), all.mapTo(HashSet(trashed)) { it.id }) }
                }
            }
        }
    }

    /** Full photo access, not Android 14's "Select photos": only then is a missing photo really gone. */
    private fun seesWholeLibrary(): Boolean {
        val permission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            android.Manifest.permission.READ_MEDIA_IMAGES
        } else {
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return getApplication<Application>().checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private val _hiddenAll = MutableStateFlow<List<MediaItem>?>(null)
    /** Raw scan result, excluded folders included (Settings counts them); null until loaded. */
    val hiddenAll: StateFlow<List<MediaItem>?> = _hiddenAll.asStateFlow()

    /**
     * What's in the encrypted vault (Settings → Encrypt Hidden), while it's open. Null while it's
     * open but not listed yet: Hidden then says it's unlocking, never "nothing hidden".
     */
    private val _vault = MutableStateFlow<List<MediaItem>?>(emptyList())

    /**
     * Hidden photos and videos, Fossify-style and encrypted together, minus excluded folders.
     * Null until first loaded (only once Hidden opens).
     */
    val hidden: StateFlow<List<MediaItem>?> = combine(_hiddenAll, _vault, _excluded) { all, vault, excluded ->
        if (vault == null) return@combine null
        all?.let { list ->
            val both = if (vault.isEmpty()) list else (list + vault).sortedWith(compareBy<MediaItem> { it.takenAt }.thenBy { it.id })
            if (excluded.isEmpty) both else both.filterNot { excluded.covers(it) }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Re-reads the vault (after adding, restoring or deleting); empty while it's closed. */
    fun loadVault() {
        viewModelScope.launch { _vault.value = Vault.list(getApplication()) }
    }

    /** Hidden locked: drop the vault's items along with its key. */
    fun clearVault() {
        _vault.value = emptyList()
    }

    private var hiddenScan: kotlinx.coroutines.Job? = null

    /**
     * Shows the last scan straight away (from memory, else from the saved index), then rescans
     * storage behind it and swaps in what changed. Only the very first scan shows a spinner.
     */
    fun loadHidden() {
        hiddenScan?.cancel()
        val app = getApplication<Application>()
        // The vault, alongside the storage scan: its cached list at once (null meanwhile, so
        // Hidden shows "unlocking", not "nothing hidden"), then the folder checked for changes.
        if (Vault.isOpen) {
            viewModelScope.launch {
                if (_vault.value.isNullOrEmpty()) {
                    _vault.value = null
                    Vault.listCached(app)?.let { _vault.value = it }
                }
                var listed = Vault.list(app)
                // Earlier versions encrypted Android's own trash files; give them back.
                if (Vault.releaseSystemFiles(app, listed) > 0) {
                    listed = Vault.list(app)
                    refresh() // they're back in Recently Deleted
                }
                _vault.value = listed
            }
        }
        hiddenScan = viewModelScope.launch {
            if (_hiddenAll.value == null) _hiddenAll.value = HiddenIndex.load(app)
            // Unchanged files keep the sizes already read, so they compare equal and nothing redraws.
            val known = _hiddenAll.value.orEmpty().associateBy { it.uri.path }
            val found = HiddenMedia.scan().map { item ->
                known[item.uri.path]?.takeIf { it.takenAt == item.takenAt && it.width > 0 } ?: item
            }
            if (found != _hiddenAll.value) _hiddenAll.value = found
            val sized = HiddenMedia.withSizes(found)
            if (sized != _hiddenAll.value) _hiddenAll.value = sized
            HiddenIndex.save(app, sized)
        }
    }

    /** Hides [folders] and everything in them (a folder shown anyway inside stays shown). */
    fun exclude(folders: Collection<String>) = set(_excluded.value.let { it.copy(excluded = it.excluded + folders, shown = it.shown - folders.toSet()) })

    /** Drops [folder]'s exclusion, and the exceptions that only made sense inside it. */
    fun include(folder: String) = set(
        _excluded.value.let { now ->
            val excluded = now.excluded - folder
            now.copy(excluded = excluded, shown = now.shown.filterTo(HashSet()) { s -> excluded.any { s.startsWith(it) } })
        },
    )

    /** Shows [folder] although a folder it's in is excluded (#45). */
    fun showAnyway(folder: String) = set(_excluded.value.let { it.copy(shown = it.shown + folder) })

    /** Hides [folder] again with the excluded folder it's in. */
    fun stopShowing(folder: String) = set(_excluded.value.let { it.copy(shown = it.shown - folder) })

    private fun set(exclusions: Exclusions) {
        prefs.excludedFolders = exclusions.excluded
        prefs.shownFolders = exclusions.shown
        _excluded.value = exclusions
    }
}
