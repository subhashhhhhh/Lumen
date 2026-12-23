package com.subhashh.lumen.data

import com.subhashh.lumen.R
import androidx.annotation.StringRes
import com.subhashh.lumen.ui.library.SectionMode
import android.content.Context
import androidx.core.content.edit
import com.subhashh.lumen.ui.theme.Appearance
import com.subhashh.lumen.ui.theme.DesignStyle
import com.subhashh.lumen.ui.theme.MaterialPalette

/**
 * Settings → Photos → Ultra HDR. Match Brightness lets highlights glow within what the screen
 * allows at your brightness; Full HDR turns the screen all the way up while an HDR photo or
 * video is shown, like Chrome.
 */
enum class HdrMode(@StringRes val label: Int) { Off(R.string.common_off), MatchBrightness(R.string.data_hdr_match), Full(R.string.data_hdr_full) }

/** The viewer's film strip: its height, in dp; Off hides it. */
enum class FilmStripSize(@StringRes val label: Int, val heightDp: Int) { Off(R.string.common_off, 0), Small(R.string.data_size_small, 32), Medium(R.string.data_size_medium, 42), Large(R.string.data_size_large, 56) }

/** Small persisted view preferences. */
class LumenPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("lumen", Context.MODE_PRIVATE)

    var libraryFilter: LibraryFilter
        get() = prefs.getString(KeyFilter, null)
            ?.let { name -> LibraryFilter.entries.firstOrNull { it.name == name } }
            ?: LibraryFilter.All
        set(value) = prefs.edit { putString(KeyFilter, value.name) }

    /** The Library's grid: square crops, whole photos letterboxed, or a mosaic. Was a yes/no for letterboxing. */
    var gridStyle: com.subhashh.lumen.ui.library.GridStyle
        get() = prefs.getString(KeyGridStyle, null)
            ?.let { name -> com.subhashh.lumen.ui.library.GridStyle.entries.firstOrNull { it.name == name } }
            ?: if (prefs.getBoolean(KeyAspect, false)) com.subhashh.lumen.ui.library.GridStyle.AspectRatio else com.subhashh.lumen.ui.library.GridStyle.Square
        set(value) = prefs.edit { putString(KeyGridStyle, value.name) }

    /** Grid columns, shared by the Library and albums. */
    var gridColumns: Int
        get() = prefs.getInt(KeyColumns, 5)
        set(value) = prefs.edit { putInt(KeyColumns, value) }

    /** Recent searches, newest first (at most [MaxRecentSearches]). */
    var recentSearches: List<String>
        get() = prefs.getString(KeyRecentSearches, null)?.lines()?.filter { it.isNotBlank() }.orEmpty()
        set(value) = prefs.edit { putString(KeyRecentSearches, value.take(MaxRecentSearches).joinToString("\n")) }

    fun addRecentSearch(query: String) {
        val q = query.trim().replace('\n', ' ')
        if (q.isEmpty()) return
        recentSearches = listOf(q) + recentSearches.filterNot { it.equals(q, ignoreCase = true) }
    }

    /** Search results' columns, separate from the Library's. */
    // Wide windows (tablet, desktop mode) keep their own column choices: zooming the grid there
    // mustn't change the phone's. Phone-equivalent values (see scaledColumns); a little larger
    // photos by default, as a big screen is seen from further away.
    var gridColumnsWide: Int
        get() = prefs.getInt(KeyColumnsWide, 3)
        set(value) = prefs.edit { putInt(KeyColumnsWide, value) }
    var searchColumnsWide: Int
        get() = prefs.getInt(KeySearchColumnsWide, 3)
        set(value) = prefs.edit { putInt(KeySearchColumnsWide, value) }
    var albumColumnsWide: Int
        get() = prefs.getInt(KeyAlbumColumnsWide, 2)
        set(value) = prefs.edit { putInt(KeyAlbumColumnsWide, value) }

    var searchColumns: Int
        get() = prefs.getInt(KeySearchColumns, 4)
        set(value) = prefs.edit { putInt(KeySearchColumns, value) }

    /** Album columns, shared by Collections and Hidden's folder list. */
    var albumColumns: Int
        get() = prefs.getInt(KeyAlbumColumns, 2)
        set(value) = prefs.edit { putInt(KeyAlbumColumns, value) }

    /** Folders Lumen ignores (relative paths, subfolders included). */
    var excludedFolders: Set<String>
        get() = prefs.getStringSet(KeyExcluded, emptySet()).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(KeyExcluded, value) }

    /** Favorites from a restored backup, to mark once the person agrees (Android asks). Paths. */
    var pendingFavorites: Set<String>
        get() = prefs.getStringSet(KeyPendingFavorites, emptySet()).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(KeyPendingFavorites, value) }

    /** Settings → Smart Features → Download From: hf-mirror.com instead of Hugging Face (blocked in China). */
    var modelMirror: Boolean
        get() = prefs.getBoolean(KeyModelMirror, false)
        set(value) = prefs.edit { putBoolean(KeyModelMirror, value) }

    /** When Smart Auto's download was last turned down (Not Now), in ms; 0 = never. Asked again a week later. */
    var smartAutoDeclinedAt: Long
        get() = prefs.getLong(KeySmartAutoDeclined, 0L)
        set(value) = prefs.edit { putLong(KeySmartAutoDeclined, value) }

    /** Subfolders of excluded folders that Lumen shows anyway (#45). */
    var shownFolders: Set<String>
        get() = prefs.getStringSet(KeyShownFolders, emptySet()).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(KeyShownFolders, value) }

    val exclusions: Exclusions get() = Exclusions(excludedFolders, shownFolders)

    var appearance: Appearance
        get() = prefs.getString(KeyAppearance, null)
            ?.let { name -> Appearance.entries.firstOrNull { it.name == name } }
            ?: Appearance.System
        set(value) = prefs.edit { putString(KeyAppearance, value.name) }

    /** Settings → Appearance → Layout: phone or tablet layout, or Lumen's own choice by window size. */
    var deviceLayout: com.subhashh.lumen.ui.components.DeviceLayout
        get() = prefs.getString(KeyDeviceLayout, null)
            ?.let { name -> com.subhashh.lumen.ui.components.DeviceLayout.entries.firstOrNull { it.name == name } }
            ?: com.subhashh.lumen.ui.components.DeviceLayout.Auto
        set(value) = prefs.edit { putString(KeyDeviceLayout, value.name) }

    /** Album sort, pins, covers and still-empty new albums. Lines of tab-separated fields. */
    var albumSettings: AlbumSettings
        get() = AlbumSettings(
            sort = prefs.getString(KeyAlbumSort, null)?.let { name -> AlbumSort.entries.firstOrNull { it.name == name } }
                ?: AlbumSort.Recent,
            reversed = prefs.getBoolean(KeyAlbumSortReversed, false),
            pinned = prefs.getString(KeyPinned, null)?.lines()?.filter { it.isNotEmpty() }.orEmpty(),
            covers = prefs.getString(KeyCovers, null)?.lines()?.mapNotNull { line ->
                val path = line.substringBefore('\t')
                line.substringAfter('\t', "").toLongOrNull()?.let { path to it }
            }?.toMap().orEmpty(),
            created = prefs.getString(KeyCreated, null)?.lines()?.filter { it.isNotEmpty() }.orEmpty(),
        )
        set(value) = prefs.edit {
            putString(KeyAlbumSort, value.sort.name)
            putBoolean(KeyAlbumSortReversed, value.reversed)
            putString(KeyPinned, value.pinned.joinToString("\n"))
            putString(KeyCovers, value.covers.entries.joinToString("\n") { "${it.key}\t${it.value}" })
            putString(KeyCreated, value.created.joinToString("\n"))
        }

    var librarySort: LibrarySort
        get() = prefs.getString(KeySort, null)?.let { name -> LibrarySort.entries.firstOrNull { it.name == name } }
            ?: LibrarySort.Date
        set(value) = prefs.edit { putString(KeySort, value.name) }

    /**
     * Each style keeps its own order: Lumen's reads oldest first with the newest at the bottom
     * until changed, Material 3 Expressive newest first from the top, as Android galleries do.
     * Switching style switches to that style's order.
     */
    var sortDescending: Boolean
        get() = if (designStyle == DesignStyle.Material) prefs.getBoolean(KeySortDescendingMaterial, true) else prefs.getBoolean(KeySortDescending, false)
        set(value) = prefs.edit { putBoolean(if (designStyle == DesignStyle.Material) KeySortDescendingMaterial else KeySortDescending, value) }

    /** Videos start playing as soon as they're on screen. */
    var videoAutoplay: Boolean
        get() = prefs.getBoolean(KeyAutoplay, true)
        set(value) = prefs.edit { putBoolean(KeyAutoplay, value) }

    /** Videos start over when they end, instead of stopping. */
    var videoLoop: Boolean
        get() = prefs.getBoolean(KeyLoop, true)
        set(value) = prefs.edit { putBoolean(KeyLoop, value) }

    /** The mute button's last state, kept from video to video and across launches. */
    var videoMuted: Boolean
        get() = prefs.getBoolean(KeyMuted, false)
        set(value) = prefs.edit { putBoolean(KeyMuted, value) }

    /** How Ultra HDR photos are shown (Android 14+). */
    var hdrMode: HdrMode
        get() = prefs.getString(KeyHdrMode, null)?.let { name -> HdrMode.entries.firstOrNull { it.name == name } }
            ?: if (prefs.getBoolean(KeyHdr, true)) HdrMode.MatchBrightness else HdrMode.Off
        set(value) = prefs.edit { putString(KeyHdrMode, value.name) }

    var filmStrip: FilmStripSize
        get() = prefs.getString(KeyFilmStrip, null)?.let { name -> FilmStripSize.entries.firstOrNull { it.name == name } } ?: FilmStripSize.Medium
        set(value) = prefs.edit { putString(KeyFilmStrip, value.name) }

    /** Seconds each slideshow photo stays up. */
    var slideshowSeconds: Int
        get() = prefs.getInt(KeySlideSeconds, 3)
        set(value) = prefs.edit { putInt(KeySlideSeconds, value) }

    /** Slideshow crossfades instead of sliding. */
    var slideshowFade: Boolean
        get() = prefs.getBoolean(KeySlideFade, false)
        set(value) = prefs.edit { putBoolean(KeySlideFade, value) }

    var slideshowShuffle: Boolean
        get() = prefs.getBoolean(KeySlideShuffle, false)
        set(value) = prefs.edit { putBoolean(KeySlideShuffle, value) }

    /** Slideshow starts over at the end instead of stopping. */
    var slideshowRepeat: Boolean
        get() = prefs.getBoolean(KeySlideRepeat, false)
        set(value) = prefs.edit { putBoolean(KeySlideRepeat, value) }

    /** Settings → Appearance → Style: Lumen's own look, or Material 3 Expressive. */
    var designStyle: DesignStyle
        get() = prefs.getString(KeyDesignStyle, null)
            ?.let { name -> DesignStyle.entries.firstOrNull { it.name == name } }
            ?: DesignStyle.Lumen
        set(value) = prefs.edit { putString(KeyDesignStyle, value.name) }

    /** Material's accent colour as ARGB; null takes the wallpaper's (Android 12+) or Lumen's blue. */
    var materialAccent: Int?
        get() = if (prefs.contains(KeyMaterialAccent)) prefs.getInt(KeyMaterialAccent, 0) else null
        set(value) = prefs.edit { if (value == null) remove(KeyMaterialAccent) else putInt(KeyMaterialAccent, value) }

    /** How Material builds its scheme from that colour. */
    var materialPalette: MaterialPalette
        get() = prefs.getString(KeyMaterialPalette, null)
            ?.let { name -> MaterialPalette.entries.firstOrNull { it.name == name } }
            ?: MaterialPalette.Tonal
        set(value) = prefs.edit { putString(KeyMaterialPalette, value.name) }

    /** Material's dark theme on black, for OLED screens. */
    var pureBlack: Boolean
        get() = prefs.getBoolean(KeyPureBlack, false)
        set(value) = prefs.edit { putBoolean(KeyPureBlack, value) }

    /** Settings → Appearance → Liquid Glass: glass that bends what's behind it. */
    var liquidGlass: Boolean
        get() = prefs.getBoolean(KeyLiquidGlass, false)
        set(value) = prefs.edit { putBoolean(KeyLiquidGlass, value) }

    /** Settings → Appearance → Reduce Blur: solid fills instead of frosted glass. */
    var reduceBlur: Boolean
        get() = prefs.getBoolean(KeyReduceBlur, false)
        set(value) = prefs.edit { putBoolean(KeyReduceBlur, value) }

    /** Reduce Motion as chosen in Settings; null until the user picks (then Android's setting decides). */
    var reduceMotion: Boolean?
        get() = if (prefs.contains(KeyReduceMotion)) prefs.getBoolean(KeyReduceMotion, false) else null
        set(value) = prefs.edit { if (value == null) remove(KeyReduceMotion) else putBoolean(KeyReduceMotion, value) }

    /** Date headers in photo grids (Settings → Library). */
    var sectionMode: SectionMode
        get() = prefs.getString(KeySections, null)?.let { name -> SectionMode.entries.firstOrNull { it.name == name } }
            ?: SectionMode.Months
        set(value) = prefs.edit { putString(KeySections, value.name) }

    /** The phone's screen curves over its sides: keep edge controls off the curve. */
    /** Smart Search's tier (an AiModel id); null means the default, Accurate. */
    var searchModel: String?
        get() = prefs.getString(KeySearchModel, null)
        set(value) = prefs.edit { putString(KeySearchModel, value) }

    /** A person's page order (Sort, by its filter button); newest first by default. */
    var personSort: LibrarySort
        get() = prefs.getString(KeyPersonSort, null)?.let { name -> LibrarySort.entries.firstOrNull { it.name == name } } ?: LibrarySort.Date
        set(value) = prefs.edit { putString(KeyPersonSort, value.name) }
    var personSortDescending: Boolean
        get() = prefs.getBoolean(KeyPersonSortDescending, true)
        set(value) = prefs.edit { putBoolean(KeyPersonSortDescending, value) }

    /** The face recognizer chosen (a FaceRecognizer id); null means the default, Accurate where the NPU runs it. */
    var faceModel: String?
        get() = prefs.getString(KeyFaceModel, null)
        set(value) = prefs.edit { putString(KeyFaceModel, value) }

    /** Smart Search model download waits for an unmetered network. */
    var modelWifiOnly: Boolean
        get() = prefs.getBoolean(KeyModelWifiOnly, true)
        set(value) = prefs.edit { putBoolean(KeyModelWifiOnly, value) }

    /** Details → Location shows a map (tiles from OpenFreeMap); off: place name and coordinates only. */
    /** Viewer: swiping up on a photo opens its details. Off for phones whose own gestures swipe up. */
    var swipeUpForDetails: Boolean
        get() = prefs.getBoolean(KeySwipeUpDetails, true)
        set(value) = prefs.edit { putBoolean(KeySwipeUpDetails, value) }

    var showMaps: Boolean
        // Off until turned on: map images come from OpenFreeMap, which then sees roughly where
        // each photo opened was taken.
        get() = prefs.getBoolean(KeyShowMaps, false)
        set(value) = prefs.edit { putBoolean(KeyShowMaps, value) }

    /** Maps light or dark whatever the app's theme (#46: the dark map was hard to read for some). */
    var mapStyle: MapStyle
        get() = prefs.getString(KeyMapStyle, null)?.let { name -> MapStyle.entries.firstOrNull { it.name == name } } ?: MapStyle.MatchApp
        set(value) = prefs.edit { putString(KeyMapStyle, value.name) }

    /**
     * Settings → Smart Features → Scheduled Indexing: the backlog runs only between
     * [indexScheduleStart] and [indexScheduleEnd] (minutes after midnight; may cross it), on
     * the charger or not.
     */
    var indexScheduleOn: Boolean
        get() = prefs.getBoolean(KeyIndexScheduleOn, false)
        set(value) = prefs.edit { putBoolean(KeyIndexScheduleOn, value) }
    var indexScheduleStart: Int
        get() = prefs.getInt(KeyIndexScheduleStart, 60)
        set(value) = prefs.edit { putInt(KeyIndexScheduleStart, value) }
    var indexScheduleEnd: Int
        get() = prefs.getInt(KeyIndexScheduleEnd, 7 * 60)
        set(value) = prefs.edit { putInt(KeyIndexScheduleEnd, value) }

    /** Onboarding finished; null before this version recorded it (existing users decide by access). */
    var onboardingDone: Boolean?
        get() = if (prefs.contains(KeyOnboardingDone)) prefs.getBoolean(KeyOnboardingDone, false) else null
        set(value) = prefs.edit { if (value == null) remove(KeyOnboardingDone) else putBoolean(KeyOnboardingDone, value) }

    /**
     * Before Lumen AI kept it: which way videos' text was read; null if never recorded (a fresh
     * install). Only read once, to hand over.
     */
    val legacyTextVideoVersion: Int?
        get() = if (prefs.contains(KeyTextVideoVersion)) prefs.getInt(KeyTextVideoVersion, 1) else null

    /** About → Software Update → Check Automatically: once a day, on launch. */
    var autoUpdateCheck: Boolean
        get() = prefs.getBoolean(KeyAutoUpdate, true)
        set(value) = prefs.edit { putBoolean(KeyAutoUpdate, value) }

    /**
     * About → Software Update → Update Channel: true for betas (pre-releases) too. Unset, a beta
     * build follows betas and a release build releases.
     */
    var betaUpdates: Boolean?
        get() = if (prefs.contains(KeyBetaUpdates)) prefs.getBoolean(KeyBetaUpdates, false) else null
        set(value) = prefs.edit { if (value == null) remove(KeyBetaUpdates) else putBoolean(KeyBetaUpdates, value) }

    var lastUpdateCheck: Long
        get() = prefs.getLong(KeyLastUpdateCheck, 0L)
        set(value) = prefs.edit { putLong(KeyLastUpdateCheck, value) }

    /** A newer version found by the last check, shown at the top of Settings; null when none. */
    var availableUpdate: String?
        get() = prefs.getString(KeyAvailableUpdate, null)
        set(value) = prefs.edit { putString(KeyAvailableUpdate, value) }

    /** The newest version the update popup has shown, so each version is announced once. */
    var announcedUpdate: String?
        get() = prefs.getString(KeyAnnouncedUpdate, null)
        set(value) = prefs.edit { putString(KeyAnnouncedUpdate, value) }

    /** Days Lumen was opened on, each counted once, and when the first was: for the GitHub star request. */
    val daysUsed: Int get() = prefs.getInt(KeyDaysUsed, 0)
    val firstDayUsed: Long get() = prefs.getLong(KeyFirstDayUsed, 0L)

    /** Counts today as a day Lumen was used, once. Days are epoch days in the phone's time zone. */
    fun countDayUsed(today: Long = java.time.LocalDate.now().toEpochDay()) {
        if (prefs.getLong(KeyLastDayUsed, -1L) == today) return
        prefs.edit {
            putLong(KeyLastDayUsed, today)
            putInt(KeyDaysUsed, daysUsed + 1)
            if (!prefs.contains(KeyFirstDayUsed)) putLong(KeyFirstDayUsed, today)
        }
    }

    /** The Lumen Discord invitation has been shown (once, on the first launch with it: 0.5.1). */
    var discordAsked: Boolean
        get() = prefs.getBoolean(KeyDiscordAsked, false)
        set(value) = prefs.edit { putBoolean(KeyDiscordAsked, value) }

    /** The GitHub star request has been shown (it's shown once). */
    var starAsked: Boolean
        get() = prefs.getBoolean(KeyStarAsked, false)
        set(value) = prefs.edit { putBoolean(KeyStarAsked, value) }

    /** Settings → Developer Options is shown (tapping Version seven times in About). */
    var developerOptions: Boolean
        get() = prefs.getBoolean(KeyDeveloperOptions, false)
        set(value) = prefs.edit { putBoolean(KeyDeveloperOptions, value) }

    /** Developer Options → Photo Reminders: ⋯ and selection menus offer "Remind Me of This…". */
    var photoReminders: Boolean
        get() = prefs.getBoolean(KeyPhotoReminders, false)
        set(value) = prefs.edit { putBoolean(KeyPhotoReminders, value) }

    /** Developer Options → Search Details: results split by how they matched, with scores. */
    var searchDetails: Boolean
        get() = prefs.getBoolean(KeySearchDetails, false)
        set(value) = prefs.edit { putBoolean(KeySearchDetails, value) }

    /** Developer Options → Pretend This Phone Is Slow: [DeviceClass] reads Slow, to see what such a phone shows. */
    var pretendSlowPhone: Boolean
        get() = prefs.getBoolean(KeyPretendSlowPhone, false)
        set(value) = prefs.edit { putBoolean(KeyPretendSlowPhone, value) }

    /** Before Lumen AI kept it: packs waiting to download. Only read once, to hand over. */
    val legacyModelQueue: List<String>
        get() = prefs.getString(KeyModelQueue, null)?.split(',')?.filter { it.isNotEmpty() } ?: emptyList()

    /** Lumen AI moved out of the app (25 Oct 2026): background work queued before then is redone once. */
    var aiMoved: Boolean
        get() = prefs.getBoolean(KeyAiMoved, false)
        set(value) = prefs.edit { putBoolean(KeyAiMoved, value) }

    /** Settings → Library → Stack Similar Photos ([PhotoStacks]). */
    var stackPhotos: Boolean
        get() = prefs.getBoolean(KeyStackPhotos, true)
        set(value) = prefs.edit { putBoolean(KeyStackPhotos, value) }

    var curvedEdge: Boolean
        get() = prefs.getBoolean(KeyCurvedEdge, false)
        set(value) = prefs.edit { putBoolean(KeyCurvedEdge, value) }

    /** Settings → Smart Search → Video Detail: frame size for faces (and text) in videos. */
    var videoDetail: VideoDetail
        get() = VideoDetail.entries.firstOrNull { it.name == prefs.getString(KeyVideoDetail, null) } ?: VideoDetail.High
        set(value) = prefs.edit { putString(KeyVideoDetail, value.name) }

    /** Settings → Smart Search → Text in Videos: frames a second read in short, medium and long videos. */
    var videoTextRates: com.subhashh.lumen.ai.VideoTextRates
        get() = com.subhashh.lumen.ai.VideoTextRates(
            prefs.getInt(KeyTextRateShort, 2),
            prefs.getInt(KeyTextRateMedium, 1),
            prefs.getInt(KeyTextRateLong, 1),
            prefs.getInt(KeyTextLongMaxFrames, 0),
        )
        set(value) = prefs.edit {
            putInt(KeyTextRateShort, value.short)
            putInt(KeyTextRateMedium, value.medium)
            putInt(KeyTextRateLong, value.long)
            putInt(KeyTextLongMaxFrames, value.longMaxFrames)
        }

    /** Settings → Smart Search → Index on Battery: the backlog runs without the charger too. */
    var indexOnBattery: Boolean
        get() = prefs.getBoolean(KeyIndexOnBattery, false)
        set(value) = prefs.edit { putBoolean(KeyIndexOnBattery, value) }

    /**
     * Settings → Smart Features: which indexing steps run. Off keeps what a step has done; on
     * again carries on. (Pausing everything for a while is Lumen AI's own: SmartIndex.pause.)
     */
    var indexSearch: Boolean
        get() = prefs.getBoolean(KeyIndexSearch, true)
        set(value) = prefs.edit { putBoolean(KeyIndexSearch, value) }
    var indexText: Boolean
        get() = prefs.getBoolean(KeyIndexText, true)
        set(value) = prefs.edit { putBoolean(KeyIndexText, value) }
    var indexVideoText: Boolean
        get() = prefs.getBoolean(KeyIndexVideoText, true)
        set(value) = prefs.edit { putBoolean(KeyIndexVideoText, value) }
    var indexFaces: Boolean
        get() = prefs.getBoolean(KeyIndexFaces, true)
        set(value) = prefs.edit { putBoolean(KeyIndexFaces, value) }

    /** Collections → People: faces in circles (default) or rounded squares. */
    var peopleSquare: Boolean
        get() = prefs.getBoolean(KeyPeopleSquare, false)
        set(value) = prefs.edit { putBoolean(KeyPeopleSquare, value) }

    /** Settings → Privacy → Hidden → Allow Screenshots: off blocks screenshots and recordings of Hidden. */
    var hiddenScreenshots: Boolean
        get() = prefs.getBoolean(KeyHiddenScreenshots, false)
        set(value) = prefs.edit { putBoolean(KeyHiddenScreenshots, value) }

    /** Settings → Privacy → App Lock: Lumen asks for its lock when opened. */
    var appLock: Boolean
        get() = prefs.getBoolean(KeyAppLock, false)
        set(value) = prefs.edit { putBoolean(KeyAppLock, value) }

    /** Minutes in the background before App Lock asks again; 0 = every time. */
    var appLockMinutes: Int
        get() = prefs.getInt(KeyAppLockMinutes, 1)
        set(value) = prefs.edit { putInt(KeyAppLockMinutes, value) }

    /** Settings → Privacy → Encrypt Hidden: hidden items live in the encrypted vault. */
    var encryptHidden: Boolean
        get() = prefs.getBoolean(KeyEncryptHidden, false)
        set(value) = prefs.edit { putBoolean(KeyEncryptHidden, value) }

    private companion object {
        const val KeyEncryptHidden = "encrypt_hidden"
        const val KeyAppLock = "app_lock"
        const val KeyAppLockMinutes = "app_lock_minutes"
        const val KeyCurvedEdge = "curved_edge"
        const val KeyStackPhotos = "stack_photos"
        const val KeyPeopleSquare = "people_square"
        const val KeyVideoDetail = "video_detail"
        const val KeyTextRateShort = "text_rate_short"
        const val KeyTextRateMedium = "text_rate_medium"
        const val KeyTextRateLong = "text_rate_long"
        const val KeyTextLongMaxFrames = "text_long_max_frames"
        const val KeyIndexOnBattery = "index_on_battery"
        const val KeyShownFolders = "shown_folders"
        const val KeyModelMirror = "model_mirror"
        const val KeySmartAutoDeclined = "smart_auto_declined"
        const val KeyDiscordAsked = "discord_asked"
        const val KeyPendingFavorites = "pending_favorites"
        const val KeyIndexSearch = "index_search"
        const val KeyIndexText = "index_text"
        const val KeyIndexVideoText = "index_video_text"
        const val KeyIndexFaces = "index_faces"
        const val KeyModelWifiOnly = "model_wifi_only"
        const val KeyModelQueue = "model_queue"
        const val KeyAiMoved = "ai_moved"
        const val KeyDeveloperOptions = "developer_options"
        const val KeyAutoUpdate = "auto_update_check"
        const val KeyBetaUpdates = "beta_updates"
        const val KeyLastUpdateCheck = "last_update_check"
        const val KeyAvailableUpdate = "available_update"
        const val KeyShowMaps = "show_maps"
        const val KeyMapStyle = "map_style"
        const val KeySwipeUpDetails = "swipe_up_details"
        const val KeyTextVideoVersion = "text_video_version"
        const val KeyOnboardingDone = "onboarding_done"
        const val KeyAnnouncedUpdate = "announced_update"
        const val KeyDaysUsed = "days_used"
        const val KeyFirstDayUsed = "first_day_used"
        const val KeyLastDayUsed = "last_day_used"
        const val KeyStarAsked = "star_asked"
        const val KeyHiddenScreenshots = "hidden_screenshots"
        const val KeyIndexScheduleOn = "index_schedule_on"
        const val KeyIndexScheduleStart = "index_schedule_start"
        const val KeyIndexScheduleEnd = "index_schedule_end"
        const val KeySearchDetails = "search_details"
        const val KeyPretendSlowPhone = "pretend_slow_phone"
        const val KeyPhotoReminders = "photo_reminders"
        const val KeySearchModel = "search_model"
        const val KeyFaceModel = "face_model"
        const val KeyPersonSort = "person_sort"
        const val KeyPersonSortDescending = "person_sort_descending"
        const val KeySections = "section_mode"
        const val KeyReduceMotion = "reduce_motion"
        const val KeyHdr = "hdr_photos"
        const val KeyHdrMode = "hdr_mode"
        const val KeyFilmStrip = "film_strip"
        const val KeySlideSeconds = "slideshow_seconds"
        const val KeySlideFade = "slideshow_fade"
        const val KeySlideShuffle = "slideshow_shuffle"
        const val KeySlideRepeat = "slideshow_repeat"
        const val KeyAutoplay = "video_autoplay"
        const val KeyLoop = "video_loop"
        const val KeyMuted = "video_muted"
        const val KeySort = "library_sort"
        const val KeySortDescending = "library_sort_descending"
        const val KeySortDescendingMaterial = "library_sort_descending_material"
        const val KeyAlbumSort = "album_sort"
        const val KeyAlbumSortReversed = "album_sort_reversed"
        const val KeyPinned = "pinned_albums"
        const val KeyCovers = "album_covers"
        const val KeyCreated = "created_albums"
        const val KeyAppearance = "appearance"
        const val KeyDeviceLayout = "device_layout"
        const val KeyDesignStyle = "design_style"
        const val KeyMaterialAccent = "material_accent"
        const val KeyMaterialPalette = "material_palette"
        const val KeyPureBlack = "pure_black"
        const val KeyLiquidGlass = "liquid_glass"
        const val KeyReduceBlur = "reduce_blur"
        const val KeyExcluded = "excluded_folders"
        const val KeyColumns = "grid_columns"
        const val KeyAlbumColumns = "album_columns"
        const val KeySearchColumns = "search_columns"
        const val KeyColumnsWide = "grid_columns_wide"
        const val KeyAlbumColumnsWide = "album_columns_wide"
        const val KeySearchColumnsWide = "search_columns_wide"
        const val KeyRecentSearches = "recent_searches"
        const val MaxRecentSearches = 8
        const val KeyFilter = "library_filter"
        const val KeyAspect = "aspect_ratio_grid"
        const val KeyGridStyle = "grid_style"
    }
}

/**
 * How big video frames are when looking for faces and text: small faces in group shots and small
 * captions need pixels. Smart Search itself looks at 224 px either way. Applies to videos
 * scanned after a change.
 */
enum class VideoDetail(@StringRes val label: Int, val px: Int) { High(R.string.data_detail_high, 1280), Medium(R.string.data_size_medium, 960), Low(R.string.data_detail_low, 640) }

/** Settings → Photos & Videos → Map Style. */
enum class MapStyle(@StringRes val label: Int) {
    MatchApp(R.string.settings_map_style_match),
    Light(R.string.settings_map_style_light),
    Dark(R.string.settings_map_style_dark);

    fun dark(appDark: Boolean): Boolean = when (this) {
        MatchApp -> appDark
        Light -> false
        Dark -> true
    }
}
