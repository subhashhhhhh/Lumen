package com.subhashh.lumen.ui.viewer

import com.subhashh.lumen.ui.components.popWhen
import com.subhashh.lumen.ui.components.onSecondaryClick
import com.subhashh.lumen.ui.components.placedAt
import com.subhashh.lumen.R
import androidx.compose.foundation.shape.CircleShape
import com.subhashh.lumen.ui.theme.Lumen
import com.subhashh.lumen.data.toRef
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset

import androidx.compose.foundation.layout.offset

import androidx.compose.ui.layout.onSizeChanged

import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.subhashh.lumen.data.vault.VaultDataSource
import com.subhashh.lumen.ui.theme.LocalMotion
import android.view.WindowManager
import com.subhashh.lumen.data.HdrMode
import com.subhashh.lumen.data.FilmStripSize
import android.os.Build
import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import com.subhashh.lumen.data.UltraHdr
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.mutableFloatStateOf
import com.subhashh.lumen.data.LumenPrefs
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.subhashh.lumen.ui.icons.LumenIcons
import com.subhashh.lumen.ui.components.pressable
import android.app.Activity
import android.content.Context
import com.subhashh.lumen.ui.components.GlassMenu
import com.subhashh.lumen.ui.components.MenuItem
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import com.subhashh.lumen.ui.images.ImageKeys
import com.subhashh.lumen.ui.images.screenImage
import com.subhashh.lumen.ui.images.slowToDecode
import kotlin.math.roundToInt
import android.os.Handler
import android.os.Looper
import android.Manifest
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.CompositionLocalProvider
import com.subhashh.lumen.data.MediaFiles
import androidx.compose.animation.core.tween
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.subhashh.lumen.data.MediaActions
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.edit.PhotoEditSaver
import com.subhashh.lumen.data.edit.VideoEditSaver
import com.subhashh.lumen.ui.components.GlassIconButton
import com.subhashh.lumen.ui.components.glass
import com.subhashh.lumen.ui.theme.LocalGlassColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import androidx.compose.ui.draw.clip
import androidx.media3.common.MediaItem as PlayerMediaItem

/** Fraction of the screen height a downward drag must cover to dismiss on release. */
private const val DismissThreshold = 0.15f

private const val SlideshowFadeMs = 350
private const val SlideshowTransitionMs = 700

/** Release speed that counts as a flick. */
private val FlingVelocity = 400.dp // per second

/** Height of the details sheet as a fraction of the screen. */
private const val SheetFraction = 0.55f

@Composable
fun ViewerScreen(
    items: List<MediaItem>,
    initialIndex: Int,
    onClose: (ViewerExit) -> Unit,
    onMediaChanged: () -> Unit,
    /** Viewing Recently Deleted: offer restore and delete forever instead of share/favorite/trash. */
    inTrash: Boolean = false,
    /** Hidden section: Share, Info, Unhide and permanent Delete; no favorite or ⋯ menu. */
    inHidden: Boolean = false,
    onUnhide: (MediaItem) -> Unit = {},
    onDeleteHidden: (MediaItem) -> Unit = {},
    /** Trash ([forever] false) or delete forever: asks first when Android won't, then [proceed]. */
    onConfirmDelete: (item: MediaItem, forever: Boolean, proceed: () -> Unit) -> Unit = { _, _, proceed -> proceed() },
    onCopyToAlbum: (MediaItem) -> Unit = {},
    onMoveToAlbum: (MediaItem) -> Unit = {},
    onRename: (MediaItem) -> Unit = {},
    onEditMetadata: (MediaItem, String, String) -> Unit = { _, _, _ -> },
    onRotate: (MediaItem, degrees: Int) -> Unit = { _, _ -> },
    onExcludeFolder: (MediaItem) -> Unit = {},
    onHide: (MediaItem) -> Unit = {},
    onHideFolder: (MediaItem) -> Unit = {},
    /** Start a slideshow right away, limited to these ids (from a selection); null = don't. */
    slideshowOf: Set<Long>? = null,
    /** Opened by another app: Share and Info, and ⋯ with only what works on someone else's file. */
    external: Boolean = false,
    /** Viewing a folder album: ⋯ offers Make Album Cover (a person's photos: [coverLabel]). */
    onMakeCover: ((MediaItem) -> Unit)? = null,
    coverLabel: String = stringResource(R.string.viewer_make_album_cover),
    /** Viewing a person's photos: ⋯ offers this ("Not Chiara") to take them out of this one. */
    notPerson: Pair<String, (MediaItem) -> Unit>? = null,
    onAdjustDate: (MediaItem) -> Unit = {},
    onSetWallpaper: (MediaItem) -> Unit = {},
    /** Opens the editor. Null where there is none (photos opened from another app). */
    onEdit: ((MediaItem) -> Unit)? = null,
    onResize: (MediaItem) -> Unit = {},
    /** Developer Options → Photo Reminders: ⋯ offers Remind Me of This…; null hides it. */
    onRemind: ((MediaItem) -> Unit)? = null,
    /** Copy Edit / Paste Edit in ⋯; null leaves them out. */
    onCopyEdit: ((MediaItem) -> Unit)? = null,
    onPasteEdit: ((MediaItem) -> Unit)? = null,
    /** Hidden's Share: encrypted items need a decrypted copy first. */
    onShareHidden: (MediaItem) -> Unit = {},
    /** Everyone Faces found, with cover photos: the details sheet shows who's in this one. */
    people: List<Pair<com.subhashh.lumen.ai.Person, MediaItem>> = emptyList(),
    onOpenPerson: (com.subhashh.lumen.ai.Person) -> Unit = {},
    onNameFace: (MediaItem, com.subhashh.lumen.ai.FaceIn) -> Unit = { _, _ -> },
    /** Live Text's Search: look for the selected words in Lumen. */
    onSearchText: (String) -> Unit = {},
    /** Faces in the details sheet grow into their person's page. */
    coverTransition: com.subhashh.lumen.ui.transition.CoverTransition? = null,
    /**
     * Kept, out of sight, under a person's page opened from the details sheet, to come back to
     * just as it was: video paused, HDR, brightness and system bars back to normal, Back left
     * to the page.
     */
    parked: Boolean = false,
    /** The stack a photo is in, oldest first; null when it's in none. [onStackPick] shows another of it. */
    stackOf: (MediaItem) -> List<MediaItem>? = { null },
    onStackPick: (MediaItem) -> Unit = {},
    onStackTop: (MediaItem) -> Unit = {},
    onStackRemove: (MediaItem) -> Unit = {},
    /** Like [onConfirmDelete], to Recently Deleted, for several. */
    onConfirmDeleteAll: (items: List<MediaItem>, proceed: () -> Unit) -> Unit = { _, proceed -> proceed() },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // The list can change while the viewer is open (a screenshot, a delete). The pager reads its
    // page count and its keys at different moments, so both read this one state: with the list
    // captured separately, a list that grew gave a page count one past the keys' list (a crash).
    val pages = rememberUpdatedState(items)
    val pager = rememberPagerState(initialPage = initialIndex) { pages.value.size }
    val current = items.getOrNull(pager.currentPage)
    val backdrop = rememberLayerBackdrop()
    val scope = rememberCoroutineScope()

    var chromeVisible by rememberSaveable { mutableStateOf(true) }
    /** The bottom controls' height (px, inside the navigation bar), so subtitles clear them. */
    var bottomChromeHeight by remember { mutableIntStateOf(0) }
    /** CC: subtitles made on the phone for videos, on until turned off again. */
    var captions by rememberSaveable { mutableStateOf(false) }
    val speechReady = remember { com.subhashh.lumen.ai.SpeechModel.installed(context) }
    var zoomed by remember { mutableStateOf(false) }
    val flingVelocity = with(LocalDensity.current) { FlingVelocity.toPx() }
    val haptics = LocalHapticFeedback.current
    val motion = remember(scope, flingVelocity) {
        ViewerMotion(scope, flingVelocity, onSheetSnap = {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }).apply { swipeUpOpens = com.subhashh.lumen.data.LumenPrefs(context).swipeUpForDetails }
    }
    var preloadNeighbors by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        withFrameNanos { }
        preloadNeighbors = true
    }
    val sheetVisible by remember { derivedStateOf { motion.reveal > 0f } }
    // Settings → Photos & Videos → Maps, read each time the viewer opens.
    val showMaps = remember { com.subhashh.lumen.data.LumenPrefs(context).showMaps }
    // Settings → Photos & Videos → Film Strip.
    val filmStrip = remember { com.subhashh.lumen.data.LumenPrefs(context).filmStrip }
    // Live Text: the lines Text Reading kept for the photo, at once. A photo it hasn't read is
    // read here, once it settles (swiping past doesn't start reads); one it found no words in
    // isn't read at all.
    val liveText = remember { LiveTextState() }
    LaunchedEffect(current?.id, current?.modified) {
        val item = current?.takeIf { !it.isVideo }
        liveText.show(item, item?.let { com.subhashh.lumen.ai.LiveText.cached(it.toRef()) })
        if (item == null || liveText.result != null) return@LaunchedEffect
        val (stored, known) = com.subhashh.lumen.ai.LiveText.stored(context, item.toRef())
        if (stored != null || known == com.subhashh.lumen.ai.TextStore.Known.NoText) {
            liveText.show(item, stored)
            return@LaunchedEffect
        }
        if (known == com.subhashh.lumen.ai.TextStore.Known.NotRead) delay(300)
        // Text from Hidden (and encrypted files) stays in memory: the text index on disk is plain.
        val persist = !inHidden && !com.subhashh.lumen.data.vault.Vault.isVault(item)
        liveText.show(item, com.subhashh.lumen.ai.LiveText.read(context, item.toRef(), persist))
    }
    // The text models load as the viewer opens, not on its first photo, and stay a little after
    // it closes, so opening the next photo doesn't wait for them.
    DisposableEffect(Unit) {
        com.subhashh.lumen.ai.LiveText.warm(context)
        onDispose { com.subhashh.lumen.ai.LiveText.release() }
    }
    // Cutout: touch and hold a subject. Its model (~300 MB in memory on the GPU) loads on the first
    // hold, not with the viewer: preloading it kept phones short of memory, hot and laggy even when
    // no one cut anything out. Its GPU programs are kept on disk, so that first hold takes ~2 s.
    val cutout = remember { CutoutState() }
    DisposableEffect(Unit) {
        onDispose { com.subhashh.lumen.ai.Cutout.release() }
    }
    LaunchedEffect(current?.id) { cutout.clear() }
    val cutOut: (MediaItem, Offset, Offset, Rect) -> Unit = { item, fraction, at, bounds ->
        if (!com.subhashh.lumen.ai.Cutout.available(context)) {
            android.widget.Toast.makeText(context, R.string.cutout_download, android.widget.Toast.LENGTH_LONG).show()
        } else {
            cutout.start(item, at, bounds)
            scope.launch {
                val result = com.subhashh.lumen.ai.Cutout.cut(context, item.toRef(), fraction.x, fraction.y)
                when {
                    cutout.item?.id != item.id -> result?.bitmap?.recycle()
                    result == null -> {
                        cutout.clear()
                        android.widget.Toast.makeText(context, R.string.cutout_nothing, android.widget.Toast.LENGTH_SHORT).show()
                    }
                    else -> cutout.show(item, result)
                }
            }
        }
    }
    /** The caption being edited from the details sheet: the item and its caption so far. */
    var captionEdit by remember { mutableStateOf<Pair<MediaItem, String>?>(null) }
    var captionVersion by remember { mutableIntStateOf(0) }
    /** The spot shown on the full-screen map, from the details sheet; null when it's closed. */
    var mapOf by remember { mutableStateOf<com.subhashh.lumen.data.GeoPoint?>(null) }
    // Composition only cares whether the photo is displaced, not by how much.
    val atRest by remember { derivedStateOf { motion.dismissX == 0f && motion.dismissY == 0f } }
    // A finger on the wide window's details panel: swiping its people or scrolling it must not
    // turn the page or drag the photo underneath.
    var panelTouch by remember { mutableStateOf(false) }
    // A photo with people that stays on screen gets a light along their outline, once: they can be
    // lifted out. Swiping past runs nothing; which photos have people is already indexed.
    var outline by remember { mutableStateOf<Pair<Long, List<FloatArray>>?>(null) }
    LaunchedEffect(current?.id, current?.modified) {
        val item = current?.takeIf { !it.isVideo } ?: return@LaunchedEffect
        if (!com.subhashh.lumen.ai.Cutout.available(context)) return@LaunchedEffect
        delay(900)
        if (!atRest || zoomed || cutout.open) return@LaunchedEffect
        val ref = item.toRef()
        if (!com.subhashh.lumen.ai.Cutout.hasPeople(context, ref)) return@LaunchedEffect
        val line = com.subhashh.lumen.ai.Cutout.outline(context, ref) ?: return@LaunchedEffect
        if (current?.id == item.id && !cutout.open) outline = item.id to line
    }
    var locationRefresh by remember { mutableIntStateOf(0) }
    var moreOpen by remember { mutableStateOf(false) }
    // Slideshow: hides the chrome and advances on a timer (Settings → Slideshow: interval, slide
    // or fade, shuffle, repeat); any tap stops it.
    var slideshow by remember { mutableStateOf(slideshowOf != null) }
    val reduceMotion = LocalMotion.current.reduce
    /** The pages' opacity, for the fade transition (always used with Reduce Motion). */
    val slideshowAlpha = remember { Animatable(1f) }
    LaunchedEffect(slideshow) {
        if (!slideshow) return@LaunchedEffect
        val prefs = LumenPrefs(context)
        chromeVisible = false
        val eligible = items.indices.filter { slideshowOf.isNullOrEmpty() || items[it].id in slideshowOf }
        // What's still to show: the rest in order, or the rest shuffled.
        fun queueAfter(page: Int): ArrayDeque<Int> = ArrayDeque(
            if (prefs.slideshowShuffle) eligible.filter { it != page }.shuffled() else eligible.filter { it > page },
        )
        var queue = queueAfter(pager.currentPage)
        try {
            while (true) {
                delay(prefs.slideshowSeconds * 1000L)
                if (queue.isEmpty()) {
                    if (!prefs.slideshowRepeat) break
                    queue = if (prefs.slideshowShuffle) queueAfter(pager.currentPage) else ArrayDeque(eligible)
                    if (queue.isEmpty()) break
                }
                val next = queue.removeFirst()
                if (prefs.slideshowFade || reduceMotion) {
                    slideshowAlpha.animateTo(0f, tween(SlideshowFadeMs))
                    pager.scrollToPage(next)
                    slideshowAlpha.animateTo(1f, tween(SlideshowFadeMs))
                } else {
                    pager.animateScrollToPage(next, animationSpec = tween(SlideshowTransitionMs))
                }
            }
        } finally {
            slideshowAlpha.snapTo(1f)
        }
        slideshow = false
        chromeVisible = true
    }

    // Ultra HDR photos get the window's HDR mode while they're on screen; nothing else does.
    val activity = LocalActivity.current
    /** The current photo's full-HDR ratio while it's shown in HDR; null for everything else. */
    var hdrRatio by remember { mutableStateOf<Float?>(null) }
    var hdrMode by remember { mutableStateOf(HdrMode.Off) }
    LaunchedEffect(current?.id) {
        hdrMode = LumenPrefs(context).hdrMode
        hdrRatio = if (current != null && hdrMode != HdrMode.Off) UltraHdr.fullHdrRatio(context, current) else null
    }
    // The details sheet's contents, read while the photo is being looked at, so a swipe up shows
    // them at once. Not for photos swiped past.
    LaunchedEffect(current?.id, current?.modified, current?.name, current?.relativePath) {
        val item = current ?: return@LaunchedEffect
        delay(250)
        runCatching { com.subhashh.lumen.data.MediaDetailsLoader.prepare(context, item) }
    }
    // Full HDR turns the screen all the way up while an HDR photo or video is shown, like
    // Chrome: HDR needs brightness to work with. (desiredHdrHeadroom can only lower Android's
    // default, never raise the panel.) Your own brightness comes back as soon as it's gone.
    val fullBrightness = !parked && hdrMode == HdrMode.Full && (hdrRatio != null || current?.hdrVideo == true)
    val hdrShown = hdrRatio != null && !parked
    DisposableEffect(hdrShown, fullBrightness, activity) {
        val window = activity?.window
        if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            window.colorMode = if (hdrShown) ActivityInfo.COLOR_MODE_HDR else ActivityInfo.COLOR_MODE_DEFAULT
        }
        window?.attributes = window?.attributes?.apply {
            screenBrightness = if (fullBrightness) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        onDispose {
            if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT
            }
            window?.attributes = window?.attributes?.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) locationRefresh++ }

    // Everything was deleted out from under us.

    SystemBarsVisibility(visible = chromeVisible || parked)

    val player = rememberViewerPlayer(current)
    LaunchedEffect(parked) {
        if (parked) {
            player?.pause()
            slideshow = false
        }
    }

    // The screen stays on while a video plays or a slideshow runs, then times out as usual.
    var playing by remember(player) { mutableStateOf(player?.isPlaying == true) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    // Live Text on a paused video: the frame on screen is read once the pause settles, and again
    // if a scrub lands somewhere else while paused; playing clears it.
    LaunchedEffect(current?.id, playing, player) {
        val item = current?.takeIf { it.isVideo } ?: return@LaunchedEffect
        val p = player ?: return@LaunchedEffect
        liveText.clear()
        liveText.show(item, null)
        if (playing) return@LaunchedEffect
        var readAt = -1L
        while (true) {
            delay(350)
            if (p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_BUFFERING) continue
            val at = p.currentPosition
            if (at == readAt) continue
            readAt = at
            liveText.clear()
            liveText.show(item, null)
            val persist = !inHidden && !com.subhashh.lumen.data.vault.Vault.isVault(item)
            val result = com.subhashh.lumen.ai.LiveText.readVideoFrame(context, item.toRef(), at, persist)
            if (p.currentPosition == at && !p.isPlaying) liveText.show(item, result)
        }
    }
    val view = LocalView.current
    DisposableEffect(playing, slideshow) {
        view.keepScreenOn = playing || slideshow
        onDispose { view.keepScreenOn = false }
    }

    // Favorite and delete go through Android's request screen, which pauses Lumen for a moment
    // (and so the video) even when it doesn't need to ask: a video that was playing carries on.
    var playingBeforeRequest by remember { mutableStateOf(false) }
    val requestLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (playingBeforeRequest) player?.play()
        playingBeforeRequest = false
        if (result.resultCode == Activity.RESULT_OK) onMediaChanged()
    }

    // A keyboard (a tablet's, desktop mode): the photo on screen's zoom, for + / - / 0.
    var currentZoom by remember { mutableStateOf<me.saket.telephoto.zoomable.ZoomableState?>(null) }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    com.subhashh.lumen.ui.components.KeyShortcuts(com.subhashh.lumen.ui.components.LumenKeys.Layer.Viewer, enabled = !parked) { event ->
        val item = current ?: return@KeyShortcuts false
        val ctrl = event.isCtrlPressed || event.isMetaPressed
        val request = { sender: android.content.IntentSender ->
            playingBeforeRequest = player?.isPlaying == true
            requestLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
        fun page(step: Int) {
            val target = (pager.currentPage + step).coerceIn(0, (pager.pageCount - 1).coerceAtLeast(0))
            if (target != pager.currentPage) scope.launch { pager.animateScrollToPage(target) }
        }
        when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { page(if (rtl) 1 else -1); true }
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { page(if (rtl) -1 else 1); true }
            android.view.KeyEvent.KEYCODE_PAGE_UP -> { page(-1); true }
            android.view.KeyEvent.KEYCODE_PAGE_DOWN -> { page(1); true }
            android.view.KeyEvent.KEYCODE_SPACE, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                val p = player?.takeIf { item.isVideo } ?: return@KeyShortcuts false
                if (p.isPlaying) p.pause() else p.play()
                true
            }
            android.view.KeyEvent.KEYCODE_I -> {
                if (ctrl) return@KeyShortcuts false
                if (motion.infoOpen) motion.closeInfo() else motion.openInfo()
                true
            }
            android.view.KeyEvent.KEYCODE_F -> {
                if (ctrl || inTrash || inHidden || external) return@KeyShortcuts false
                haptics.performHapticFeedback(if (item.isFavorite) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                if (MediaActions.setFavoriteDirectly(context, listOf(item), !item.isFavorite)) onMediaChanged()
                else request(MediaActions.favoriteRequest(context, item))
                true
            }
            android.view.KeyEvent.KEYCODE_FORWARD_DEL, android.view.KeyEvent.KEYCODE_DEL -> {
                when {
                    external -> return@KeyShortcuts false
                    inHidden -> onDeleteHidden(item)
                    inTrash -> onConfirmDelete(item, true) { request(MediaActions.deleteForeverRequest(context, item)) }
                    else -> onConfirmDelete(item, false) { request(MediaActions.trashRequest(context, item)) }
                }
                true
            }
            android.view.KeyEvent.KEYCODE_E -> {
                if (ctrl || onEdit == null || inTrash || inHidden || external) return@KeyShortcuts false
                if (!PhotoEditSaver.canEdit(item) && !VideoEditSaver.canEdit(item)) return@KeyShortcuts false
                player?.pause()
                onEdit(item)
                true
            }
            android.view.KeyEvent.KEYCODE_C -> {
                // The photo itself, for pasting into another app (not Hidden's: it stays in Lumen).
                if (!ctrl || inHidden) return@KeyShortcuts false
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                clipboard?.setPrimaryClip(android.content.ClipData.newUri(context.contentResolver, item.name, item.uri))
                true
            }
            android.view.KeyEvent.KEYCODE_EQUALS, android.view.KeyEvent.KEYCODE_PLUS, android.view.KeyEvent.KEYCODE_NUMPAD_ADD -> {
                if (ctrl) return@KeyShortcuts false
                val zoom = currentZoom ?: return@KeyShortcuts false
                scope.launch { zoom.zoomBy(1.6f) }
                true
            }
            android.view.KeyEvent.KEYCODE_MINUS, android.view.KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> {
                if (ctrl) return@KeyShortcuts false
                val zoom = currentZoom ?: return@KeyShortcuts false
                scope.launch { zoom.zoomBy(1f / 1.6f) }
                true
            }
            android.view.KeyEvent.KEYCODE_0, android.view.KeyEvent.KEYCODE_NUMPAD_0 -> {
                if (ctrl) return@KeyShortcuts false
                val zoom = currentZoom ?: return@KeyShortcuts false
                scope.launch { zoom.resetZoom() }
                true
            }
            else -> false
        }
    }

    val background by animateColorAsState(
        if (chromeVisible) MaterialTheme.colorScheme.background else Color.Black,
        label = "viewerBackground",
    )

    // A right-click opens the ⋯ menu where it was clicked (and shows the controls).
    var moreAt by remember { mutableStateOf<Offset?>(null) }
    // A mouse moving shows the controls; they go again once it rests away from them.
    var mouseMoved by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var mouseY by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var viewerHeight by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val edgeKeep = with(androidx.compose.ui.platform.LocalDensity.current) { 140.dp.toPx() }
    LaunchedEffect(mouseMoved) {
        if (mouseMoved == 0L) return@LaunchedEffect
        kotlinx.coroutines.delay(MouseIdleMs)
        val overControls = mouseY < edgeKeep || mouseY > viewerHeight - edgeKeep * 1.4f
        if (!overControls && !moreOpen && !sheetVisible) chromeVisible = false
    }
    // The mouse wheel and a trackpad's two-finger swipe: Ctrl zooms around the pointer, a zoomed
    // photo moves, otherwise one swipe or wheel turn is one photo (however hard it's flicked).
    val wheelVideo by rememberUpdatedState(current?.isVideo == true)
    var wheelLast by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var wheelSum by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var wheelPaged by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxSize()
        .onSizeChanged { viewerHeight = it.height.toFloat() }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Scroll && !sheetVisible && !moreOpen) {
                        val change = event.changes.firstOrNull() ?: continue
                        val delta = change.scrollDelta
                        val keys = event.keyboardModifiers
                        // Alt + wheel is Telephoto's own zoom: leave it to it.
                        if (keys.isAltPressed) continue
                        val now = android.os.SystemClock.uptimeMillis()
                        val zoom = currentZoom
                        if (keys.isCtrlPressed || keys.isMetaPressed) {
                            if (zoom != null && !wheelVideo) {
                                val factor = kotlin.math.exp(-delta.y * WheelZoomStep)
                                scope.launch { zoom.zoomBy(factor, change.position, androidx.compose.animation.core.snap()) }
                            }
                        } else if (zoomed && zoom != null) {
                            val step = WheelPanStep.dp.toPx()
                            scope.launch { zoom.panBy(Offset(-delta.x * step, -delta.y * step), androidx.compose.animation.core.snap()) }
                        } else if (atRest && !motion.dragging && !panelTouch) {
                            // A pause ends the gesture; until then, one page at most.
                            if (now - wheelLast > WheelGestureGapMs) { wheelSum = 0f; wheelPaged = false }
                            val along = if (abs(delta.x) > abs(delta.y)) delta.x else delta.y
                            wheelSum += along
                            if (!wheelPaged && abs(wheelSum) >= 1f) {
                                wheelPaged = true
                                val target = (pager.currentPage + if (wheelSum > 0f) 1 else -1).coerceIn(0, (pager.pageCount - 1).coerceAtLeast(0))
                                if (target != pager.currentPage) scope.launch { pager.animateScrollToPage(target) }
                            }
                        }
                        wheelLast = now
                        change.consume()
                        continue
                    }
                    val mouse = event.changes.firstOrNull { it.type == androidx.compose.ui.input.pointer.PointerType.Mouse } ?: continue
                    if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Move) {
                        mouseY = mouse.position.y
                        chromeVisible = true
                        mouseMoved = android.os.SystemClock.uptimeMillis()
                    }
                }
            }
        }
        .onSecondaryClick { local, _ ->
            moreAt = local
            chromeVisible = true
            moreOpen = true
        }) {
        val height = constraints.maxHeight.toFloat()
        // Lambdas, read only inside draw/layer blocks: a drag then redraws the photo without
        // recomposing the viewer (pager, image, chrome) on every frame.
        val progress = { (abs(motion.dismissY) / height).coerceIn(0f, 1f) }
        val sheetHeight = height * SheetFraction
        motion.sheetHeight = sheetHeight
        // Read inside graphicsLayer blocks so dragging redraws without recomposing.
        val infoFraction = { (motion.reveal / sheetHeight).coerceIn(0f, 1f) }
        val width = constraints.maxWidth.toFloat()
        // Wide windows (tablet, desktop mode): the details are a panel sliding in from the right,
        // and the photo moves over (and shrinks if it must) to stay whole beside it. Same pull and
        // button; only where it shows changes.
        val wideInfo = com.subhashh.lumen.ui.components.isWideWindow()
        val panelPx = minOf(with(LocalDensity.current) { 440.dp.toPx() }, width * 0.42f)

        // Keep screen-size decodes of the settled photo and its neighbors in memory: the close
        // flight then starts sharp even after swiping away from the photo that was tapped, and
        // swipes land on an already-sharp placeholder.
        LaunchedEffect(pager.settledPage, items) {
            val loader = SingletonImageLoader.get(context)
            // In a stack, the photos either side of this one too: the next taps on its strip.
            val shown = items.getOrNull(pager.settledPage)
            val stack = shown?.let(stackOf).orEmpty()
            val inStack = stack.indexOfFirst { it.id == shown?.id }
            val near = (pager.settledPage - 1..pager.settledPage + 1).mapNotNull(items::getOrNull) +
                listOfNotNull(stack.getOrNull(inStack - 1), stack.getOrNull(inStack + 1))
            for (item in near) {
                // Their pages decode these under the same key; asking here too would decode them twice.
                if (item.slowToDecode) continue
                val key = ImageKeys.screen(item)
                if (loader.memoryCache?.get(MemoryCache.Key(key)) != null) continue
                val target = fullScreenRect(item, width, height)
                val w = target.width.roundToInt().coerceAtLeast(1)
                val h = target.height.roundToInt().coerceAtLeast(1)
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(screenImage(item, w, h))
                        .size(w, h)
                        .memoryCacheKey(key)
                        .build(),
                )
            }
        }
        // Scale about the touch point while dismissing (photo stays under the thumb), else the center.
        val pageOrigin = {
            if (motion.dismissX != 0f || motion.dismissY != 0f) motion.pivot else TransformOrigin.Center
        }

        // Where the current photo is on screen right now — fitted, then moved by any dismiss drag
        // (the details sheet slides over it without moving it) — so the close transition can fly
        // from exactly there.
        val close: (velocity: Velocity) -> Unit = { velocity ->
            val index = pager.currentPage
            val item = items.getOrNull(index)
            val rect = item?.let {
                val fitted = fullScreenRect(it, width, height)
                val scale = 1f - progress() * 0.4f
                // Same transform the page's graphicsLayer applies: scale about the pivot, then move.
                val origin = pageOrigin()
                val px = origin.pivotFractionX * width
                val py = origin.pivotFractionY * height
                val tx = motion.dismissX
                val ty = motion.dismissY
                Rect(
                    left = px + (fitted.left - px) * scale + tx,
                    top = py + (fitted.top - py) * scale + ty,
                    right = px + (fitted.right - px) * scale + tx,
                    bottom = py + (fitted.bottom - py) * scale + ty,
                )
            }
            onClose(
                ViewerExit(
                    index = index,
                    photoRect = rect,
                    velocity = velocity,
                    background = background,
                    backgroundAlpha = 1f - (progress() * 3f).coerceAtMost(1f),
                ),
            )
        }

        // Everything was deleted out from under us.
        LaunchedEffect(items.isEmpty()) { if (items.isEmpty()) close(Velocity.Zero) }
        if (Lumen.material) {
            // Material: the back gesture previews leaving, the photo already on its way down.
            androidx.activity.compose.PredictiveBackHandler(enabled = !parked) { events ->
                try {
                    events.collect { motion.onBackProgress(1f - (1f - it.progress) * (1f - it.progress), height.toFloat()) }
                    close(Velocity.Zero)
                } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
                    motion.onBackCancelled()
                    throw cancelled
                }
            }
        } else {
            BackHandler(enabled = !parked) { close(Velocity.Zero) }
        }
        BackHandler(enabled = !parked && motion.infoOpen) { motion.closeInfo() }
        BackHandler(enabled = !parked && moreOpen) { moreOpen = false }
        BackHandler(enabled = !parked && cutout.open) { cutout.clear() }
        BackHandler(enabled = !parked && (liveText.showAll || liveText.selection != null)) {
            if (liveText.selection != null) liveText.clear() else liveText.showAll = false
        }

        val systemGestures = WindowInsets.mandatorySystemGestures
        val gestureDensity = LocalDensity.current
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .drawBehind { drawRect(background, alpha = 1f - (progress() * 3f).coerceAtMost(1f)) }
                .viewerDrag(
                    motion = motion,
                    enabled = { !zoomed && !panelTouch },
                    dismissDistance = { height * DismissThreshold },
                    systemGestureBottom = { systemGestures.getBottom(gestureDensity) },
                    onDismiss = close,
                ),
        ) {
            HorizontalPager(
                state = pager,
                key = { pages.value.getOrNull(it)?.id ?: -1L - it },
                // Neighbors come a couple of frames after the first page, so the viewer's first
                // frame builds one page instead of three.
                beyondViewportPageCount = if (preloadNeighbors) 1 else 0,
                userScrollEnabled = !zoomed && !motion.dragging && atRest && !panelTouch,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = slideshowAlpha.value
                        if (wideInfo) {
                            // Centred in what's left beside the panel, as big as fits there.
                            val f = infoFraction()
                            val shown = pages.value.getOrNull(pager.currentPage)?.let { fullScreenRect(it, width, height).width } ?: width
                            val fit = ((width - panelPx) / shown).coerceAtMost(1f)
                            val scale = 1f - (1f - fit) * f
                            translationX = -panelPx / 2f * f
                            scaleX = scale
                            scaleY = scale
                        }
                    },
            ) { page ->
                val item = pages.value.getOrNull(page) ?: return@HorizontalPager
                val isCurrent = page == pager.currentPage
                val pageModifier = if (isCurrent) {
                    Modifier.graphicsLayer {
                        // The details sheet slides up over the photo; the photo stays where it is.
                        transformOrigin = pageOrigin()
                        translationX = motion.dismissX
                        translationY = motion.dismissY
                        val scale = 1f - progress() * 0.4f
                        scaleX = scale
                        scaleY = scale
                    }
                } else {
                    Modifier
                }
                val toggleChrome = {
                    when {
                        slideshow -> slideshow = false
                        motion.infoOpen -> motion.closeInfo()
                        else -> chromeVisible = !chromeVisible
                    }
                }
                if (item.isVideo) {
                    VideoPage(
                        item = item,
                        player = player?.takeIf { isCurrent },
                        onTap = toggleChrome,
                        onZoomedChange = { zoomed = it },
                        liveText = if (isCurrent) liveText else null,
                        modifier = pageModifier,
                    )
                } else {
                    PhotoPage(
                        item = item,
                        isCurrent = isCurrent,
                        onZoomState = { if (isCurrent) currentZoom = it },
                        onZoomedChange = { zoomed = it },
                        onTap = toggleChrome,
                        liveText = if (isCurrent) liveText else null,
                        onLongPress = { fraction, at, bounds -> cutOut(item, fraction, at, bounds) },
                        outline = outline?.takeIf { isCurrent && it.first == item.id }?.second,
                        modifier = pageModifier,
                    )
                }
            }
        }

        if (captions && current?.isVideo == true && player != null && atRest) {
            SubtitleOverlay(
                item = current,
                player = player,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    // Above the controls (their real height) when they're up, near the bottom when not.
                    .padding(
                        bottom = if (chromeVisible) with(LocalDensity.current) { bottomChromeHeight.toDp() } + 8.dp else 40.dp,
                        start = 24.dp,
                        end = 24.dp,
                    ),
            )
        }

        AnimatedVisibility(
            visible = chromeVisible && atRest && current != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            if (current == null) return@AnimatedVisibility
            CompositionLocalProvider(LocalGlassColors provides com.subhashh.lumen.ui.theme.overMediaGlass()) {
                Box(Modifier.fillMaxSize()) {
                    val launch = { sender: android.content.IntentSender ->
                        playingBeforeRequest = player?.isPlaying == true
                        requestLauncher.launch(IntentSenderRequest.Builder(sender).build())
                    }
                    val toggleFavorite = { item: MediaItem ->
                        haptics.performHapticFeedback(if (item.isFavorite) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                        if (MediaActions.setFavoriteDirectly(context, listOf(item), !item.isFavorite)) onMediaChanged()
                        else launch(MediaActions.favoriteRequest(context, item))
                    }
                    TopBar(
                        backdrop = backdrop,
                        item = current,
                        onBack = { close(Velocity.Zero) },
                        // Material's top row: Favourite (not for Hidden, the trash or another app's file), and the date opens Details.
                        onFavorite = if (Lumen.material && !inTrash && !inHidden && !external) ({ toggleFavorite(current) }) else null,
                        onDetails = motion::openInfo,
                        // Recently Deleted items only get restore / delete forever.
                        onMore = if (inTrash || inHidden) null else ({ moreAt = null; moreOpen = !moreOpen }),
                        // Live Text's button: only when the photo has text.
                        liveTextOn = if (liveText.hasText && liveText.item?.id == current.id) liveText.showAll else null,
                        onLiveText = {
                            liveText.showAll = !liveText.showAll
                            liveText.clear()
                        },
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                    // "AI generated" under the date when the file says AI made or changed it; opens Details.
                    AiPill(current, backdrop, onClick = motion::openInfo, modifier = Modifier.align(Alignment.TopCenter))
                    // Wide windows: the actions stand in a column on the right edge, not across the bottom.
                    val wideViewer = com.subhashh.lumen.ui.components.isWideWindow()
                    // Material 3 Expressive: one floating toolbar of plain icon buttons, not a row of circles.
                    val material = Lumen.material
                    @Composable
                    fun GlassIconButton(
                        backdrop: Backdrop,
                        icon: androidx.compose.ui.graphics.vector.ImageVector,
                        contentDescription: String,
                        onClick: () -> Unit,
                        tint: Color = LocalGlassColors.current.content,
                    ) {
                        // Material: the icon with its name under it, straight on the page.
                        if (material) {
                            Column(
                                // Four across, on a narrow phone too.
                                Modifier.width(minOf(84.dp, (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - 32.dp) / 4)).pressable(onClick, shape = RoundedCornerShape(16.dp)).padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(icon, contentDescription = null, tint = tint)
                                Spacer(Modifier.height(6.dp))
                                Text(contentDescription, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        } else {
                            com.subhashh.lumen.ui.components.GlassIconButton(backdrop, icon, contentDescription, onClick, tint = tint)
                        }
                    }
                    val actionButtons: @Composable () -> Unit = {

                            if (external) {
                                GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.Share,
                                    contentDescription = stringResource(R.string.common_share),
                                    onClick = { MediaActions.share(context, current) },
                                )
                                GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.Info,
                                    contentDescription = stringResource(R.string.common_details),
                                    onClick = motion::openInfo,
                                )
                            } else if (inHidden) {
                                GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.Share,
                                    contentDescription = stringResource(R.string.common_share),
                                    onClick = { onShareHidden(current) },
                                )
                                GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.Info,
                                    contentDescription = stringResource(R.string.common_details),
                                    onClick = motion::openInfo,
                                )
                                GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.Unhide,
                                    contentDescription = stringResource(R.string.common_unhide),
                                    onClick = { onUnhide(current) },
                                )
                                GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.DeleteForever,
                                    contentDescription = stringResource(R.string.viewer_delete_permanently),
                                    tint = Lumen.colors.destructive,
                                    onClick = { onDeleteHidden(current) },
                                )
                            } else if (inTrash) {
                                GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.Restore,
                                    contentDescription = stringResource(R.string.common_restore),
                                    onClick = { launch(MediaActions.restoreRequest(context, current)) },
                                )
                                GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.DeleteForever,
                                    contentDescription = stringResource(R.string.viewer_delete_forever),
                                    tint = Lumen.colors.destructive,
                                    onClick = { onConfirmDelete(current, true) { launch(MediaActions.deleteForeverRequest(context, current)) } },
                                )
                            } else {
                                GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.Share,
                                    contentDescription = stringResource(R.string.common_share),
                                    onClick = { MediaActions.share(context, current) },
                                )
                                // Material keeps Favourite at the top and opens Details from the date (or a swipe up).
                                if (!material) GlassIconButton(
                                    backdrop = backdrop,
                                    icon = if (current.isFavorite) LumenIcons.HeartFilled else LumenIcons.Heart,
                                    contentDescription = stringResource(R.string.common_favorite),
                                    tint = if (current.isFavorite) Lumen.colors.favorite else LocalGlassColors.current.content,
                                    onClick = { toggleFavorite(current) },
                                )
                                if (!material) GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.Info,
                                    contentDescription = stringResource(R.string.common_details),
                                    onClick = motion::openInfo,
                                )
                                if (onEdit != null && (PhotoEditSaver.canEdit(current) || VideoEditSaver.canEdit(current))) {
                                    GlassIconButton(
                                        backdrop = backdrop,
                                        icon = LumenIcons.Adjust,
                                        contentDescription = stringResource(R.string.editor_edit),
                                        onClick = {
                                            // The editor has its own player; two would talk over each other.
                                            player?.pause()
                                            onEdit(current)
                                        },
                                    )
                                }
                                if (material) GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.Add,
                                    contentDescription = stringResource(R.string.viewer_add_to),
                                    onClick = { onCopyToAlbum(current) },
                                )
                                GlassIconButton(
                                    backdrop = backdrop,
                                    icon = LumenIcons.Delete,
                                    contentDescription = stringResource(R.string.common_delete),
                                    onClick = { onConfirmDelete(current, false) { launch(MediaActions.trashRequest(context, current)) } },
                                )
                            }
                    }
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .graphicsLayer { alpha = 1f - infoFraction() }
                            .navigationBarsPadding()
                            .onSizeChanged { bottomChromeHeight = it.height }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        if (current.isVideo) {
                            if (speechReady) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    CaptionsButton(backdrop, on = captions, onClick = { captions = !captions })
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            if (player != null) VideoControls(backdrop, player)
                            Spacer(Modifier.height(12.dp))
                        }
                        val stack = stackOf(current)
                        if (stack != null) {
                            StackStrip(stack, current, onPick = onStackPick)
                            Spacer(Modifier.height(12.dp))
                        }
                        if (items.size > 1 && !external && filmStrip != FilmStripSize.Off) {
                            FilmStrip(items, pager, filmStrip.heightDp.dp)
                            Spacer(Modifier.height(12.dp))
                        }
                        if (!wideViewer) Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = if (material) Arrangement.SpaceEvenly else Arrangement.SpaceBetween,
                        ) { actionButtons() }
                    }
                    if (wideViewer) Column(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .graphicsLayer { alpha = 1f - infoFraction() }
                            .navigationBarsPadding()
                            .padding(end = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) { actionButtons() }
                }
            }
        }

        if (current != null) {
            GlassMenu(
                backdrop = backdrop,
                open = moreOpen && chromeVisible,
                onDismiss = { moreOpen = false },
                sections = if (external) externalMenu(context, current) else viewerMenu(
                    context = context,
                    item = current,
                    onCopyToAlbum = onCopyToAlbum,
                    onMoveToAlbum = onMoveToAlbum,
                    onRename = onRename,
                    onRotate = onRotate,
                    onExcludeFolder = onExcludeFolder,
                    onHide = onHide,
                    onHideFolder = onHideFolder,
                    onSlideshow = { slideshow = true },
                    onMakeCover = onMakeCover,
                    coverLabel = coverLabel,
                    notPerson = notPerson,
                    onAdjustDate = onAdjustDate,
                    onSetWallpaper = onSetWallpaper,
                    onResize = onResize,
                    onRemind = onRemind,
                    onCopyEdit = onCopyEdit,
                    onPasteEdit = onPasteEdit,
                    stack = stackOf(current)?.let { stack ->
                        listOf(
                            MenuItem(stringResource(R.string.viewer_stack_make_top)) { onStackTop(current) },
                            MenuItem(stringResource(R.string.viewer_stack_remove)) { onStackRemove(current) },
                            MenuItem(stringResource(R.string.viewer_stack_keep_only)) {
                                val others = stack.filter { it.id != current.id }
                                onConfirmDeleteAll(others) {
                                    requestLauncher.launch(IntentSenderRequest.Builder(MediaActions.trashRequest(context, others)).build())
                                }
                            },
                        )
                    },
                ),
                origin = if (moreAt != null) TransformOrigin(0f, 0f) else TransformOrigin(1f, 0f),
                modifier = moreAt?.let { at -> Modifier.placedAt(at, margin = 24) } ?: Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 64.dp, end = 16.dp),
            )
        }

        if (current != null && sheetVisible) {
            DetailsSheet(
                item = current,
                backdrop = backdrop,
                showMaps = showMaps,
                locationRefresh = locationRefresh,
                people = people,
                onOpenPerson = onOpenPerson,
                onNameFace = onNameFace,
                coverTransition = coverTransition,
                onRename = onRename,
                onEditMetadata = onEditMetadata,
                onAdjustDate = onAdjustDate,
                onEditCaption = { item, caption -> captionEdit = item to caption.orEmpty() },
                captionVersion = captionVersion,
                onSearch = { word ->
                    motion.closeInfo()
                    onSearchText(word)
                },
                player = player?.takeIf { current.isVideo },
                onOpenMap = { if (showMaps) mapOf = it else MediaActions.openInMaps(context, it) },
                onAllowLocation = { locationPermission.launch(Manifest.permission.ACCESS_MEDIA_LOCATION) },
                modifier = if (wideInfo) {
                    // A floating card below the top bar (its ⋯ stays reachable), clear of the edges.
                    Modifier
                        .align(Alignment.CenterEnd)
                        .graphicsLayer { translationX = (panelPx + 16.dp.toPx()) * (1f - infoFraction()) }
                        .pointerInput(Unit) {
                            // Moves with the panel (after its slide), so a closing panel doesn't hold the photo.
                            // Closed with a finger still on it (Back mid-swipe): no lift ever comes, so let go here.
                            try {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                        panelTouch = event.changes.any { it.pressed }
                                    }
                                }
                            } finally {
                                panelTouch = false
                            }
                        }
                        .statusBarsPadding()
                        .padding(top = 64.dp, bottom = 16.dp, end = 16.dp)
                        .fillMaxHeight()
                        .width(with(LocalDensity.current) { panelPx.toDp() - 16.dp })
                        .clip(RoundedCornerShape(24.dp))
                } else {
                    Modifier
                        .align(Alignment.BottomCenter)
                        .height(with(LocalDensity.current) { sheetHeight.toDp() })
                        .graphicsLayer { translationY = sheetHeight - motion.reveal }
                        .nestedScroll(motion.sheetScroll)
                },
            )
        }
        CutoutLayer(cutout)
        CutoutToolbar(cutout)
        // Live Text's toolbar: Android's own, above the selection (or near the bottom with all text
        // shown and nothing selected).
        LiveTextToolbar(
            liveText,
            sensitive = inHidden,
            visible = current != null && liveText.item?.id == current.id && atRest && !sheetVisible,
            onSearch = { query ->
                liveText.clear()
                onSearchText(query)
            },
        )
        com.subhashh.lumen.ui.components.RenameDialog(
            currentName = captionEdit?.second,
            title = stringResource(R.string.viewer_caption),
            confirm = stringResource(R.string.common_save),
            keepExtension = false,
            freeText = true,
            onRename = { text ->
                val item = captionEdit?.first
                captionEdit = null
                if (item != null) {
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                        com.subhashh.lumen.data.CaptionStore.of(context).set(item.id, text)
                        captionVersion++
                    }
                }
            },
            onDismiss = { captionEdit = null },
        )
        mapOf?.let { point ->
            com.subhashh.lumen.ui.map.PhotoMapScreen(
                point = point,
                title = null,
                onBack = { mapOf = null },
                onOpenInMaps = { MediaActions.openInMaps(context, point) },
            )
        }
    }
}

/** The viewer's ⋯ menu for [item]. Photo-only actions are left out for videos. */
private fun viewerMenu(
    context: Context,
    item: MediaItem,
    onCopyToAlbum: (MediaItem) -> Unit,
    onMoveToAlbum: (MediaItem) -> Unit,
    onRename: (MediaItem) -> Unit,
    onRotate: (MediaItem, degrees: Int) -> Unit,
    onExcludeFolder: (MediaItem) -> Unit,
    onHide: (MediaItem) -> Unit,
    onHideFolder: (MediaItem) -> Unit,
    onSlideshow: () -> Unit,
    onMakeCover: ((MediaItem) -> Unit)?,
    coverLabel: String,
    notPerson: Pair<String, (MediaItem) -> Unit>?,
    onAdjustDate: (MediaItem) -> Unit,
    onSetWallpaper: (MediaItem) -> Unit,
    onResize: (MediaItem) -> Unit,
    onRemind: ((MediaItem) -> Unit)?,
    onCopyEdit: ((MediaItem) -> Unit)?,
    onPasteEdit: ((MediaItem) -> Unit)?,
    /** What can be done with the photo's stack; null when it's in none. */
    stack: List<MenuItem>?,
): List<List<MenuItem>> {
    val photo = !item.isVideo
    val editable = photo && com.subhashh.lumen.data.edit.PhotoEditSaver.canEdit(item)
    return listOfNotNull(
        // A person's photos: their own options first.
        notPerson?.let { (label, action) ->
            listOfNotNull(
                onMakeCover?.let { MenuItem(coverLabel) { it(item) } },
                MenuItem(label) { action(item) },
            )
        },
        stack,
        listOf(
            MenuItem(context.getString(R.string.viewer_move_to_album)) { onMoveToAlbum(item) },
            MenuItem(context.getString(R.string.viewer_copy_to_album)) { onCopyToAlbum(item) },
        ),
        listOfNotNull(
            MenuItem(context.getString(R.string.viewer_rename_ellipsis)) { onRename(item) },
            MenuItem(context.getString(R.string.viewer_adjust_date)) { onAdjustDate(item) },
            if (photo) MenuItem(context.getString(R.string.viewer_resize_convert)) { onResize(item) } else null,
            if (MediaFiles.canRotate(item)) rotateMenu(context) { degrees -> onRotate(item, degrees) } else null,
        ),
        listOfNotNull(
            if (editable && com.subhashh.lumen.data.edit.EditRecipes.has(context, item)) onCopyEdit?.let { MenuItem(context.getString(R.string.editor_copy_edit)) { it(item) } } else null,
            if (editable && com.subhashh.lumen.data.edit.EditRecipes.copied(context) != null) onPasteEdit?.let { MenuItem(context.getString(R.string.editor_paste_edit_ellipsis)) { it(item) } } else null,
        ).ifEmpty { null },
        listOfNotNull(
            MenuItem(context.getString(R.string.viewer_slideshow)) { onSlideshow() },
            onRemind?.let { MenuItem(context.getString(R.string.reminder_menu)) { it(item) } },
            if (notPerson == null) onMakeCover?.let { MenuItem(coverLabel) { it(item) } } else null,
        ),
        // Folder actions live on albums (Collections → long-press), not on a single photo.
        listOf(MenuItem(context.getString(R.string.common_hide)) { onHide(item) }),
        listOfNotNull(
            MenuItem(context.getString(R.string.viewer_open_with)) { MediaActions.openWith(context, item) },
            if (photo) MenuItem(context.getString(R.string.viewer_set_wallpaper)) { onSetWallpaper(item) } else null,
            if (photo) MenuItem(context.getString(R.string.viewer_set_as)) { MediaActions.setAs(context, item) } else null,
            MenuItem(context.getString(R.string.viewer_copy_to_clipboard)) { MediaActions.copyToClipboard(context, item) },
        ),
        listOfNotNull(
            if (photo) MenuItem(context.getString(R.string.viewer_print)) { MediaActions.print(context, item) } else null,
        ),
    )
}

/** ⋯ for a file another app opened in Lumen: hand-offs only, nothing that changes it. */
private fun externalMenu(context: Context, item: MediaItem): List<List<MenuItem>> = listOf(
    listOfNotNull(
        MenuItem(context.getString(R.string.viewer_open_with)) { MediaActions.openWith(context, item) },
        if (!item.isVideo) MenuItem(context.getString(R.string.viewer_set_as)) { MediaActions.setAs(context, item) } else null,
        MenuItem(context.getString(R.string.viewer_copy_to_clipboard)) { MediaActions.copyToClipboard(context, item) },
    ),
    listOfNotNull(if (!item.isVideo) MenuItem(context.getString(R.string.viewer_print)) { MediaActions.print(context, item) } else null),
)

/** "Rotate ›" with Left / Right / 180° inside, shared by the viewer and selection menus. */
@Composable
fun rotateMenu(onRotate: (degrees: Int) -> Unit) = rotateMenu(LocalContext.current, onRotate)

fun rotateMenu(context: Context, onRotate: (degrees: Int) -> Unit) = MenuItem(
    label = context.getString(R.string.viewer_rotate),
    submenu = listOf(
        MenuItem(context.getString(R.string.viewer_rotate_left)) { onRotate(270) },
        MenuItem(context.getString(R.string.viewer_rotate_right)) { onRotate(90) },
        MenuItem(context.getString(R.string.viewer_rotate_180)) { onRotate(180) },
    ),
)

/** How the viewer was left, so the grid can fly the photo back into place. */
data class ViewerExit(
    val index: Int,
    /** The photo's on-screen rect at the moment of closing; null if there's no item. */
    val photoRect: Rect?,
    /** Finger speed at release (px/s); zero for buttons and back. */
    val velocity: Velocity,
    val background: Color,
    val backgroundAlpha: Float,
)

/** Where [item] sits when shown full screen in a width × height box (fitted, centered). */
fun fullScreenRect(item: MediaItem, width: Float, height: Float): Rect {
    // Fit inside the window both ways, centred. Only a photo wider than the window's shape spans
    // its full width: in a wide window (tablet, desktop mode) a tall photo is narrower, and a
    // full-width target made the open flight fill the window, then snap to the photo's real size.
    if (item.width <= 0 || item.height <= 0) return Rect(0f, 0f, width, height)
    val scale = minOf(width / item.width, height / item.height)
    val w = item.width * scale
    val h = item.height * scale
    val left = (width - w) / 2f
    val top = (height - h) / 2f
    return Rect(left, top, left + w, top + h)
}


@Composable
private fun TopBar(
    backdrop: Backdrop,
    item: MediaItem,
    onBack: () -> Unit,
    onMore: (() -> Unit)?,
    /** Live Text's state when the photo has text (on: all text shown); null hides the button. */
    liveTextOn: Boolean? = null,
    onLiveText: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** Material only: Favourite sits here rather than under the photo. */
    onFavorite: (() -> Unit)? = null,
    onDetails: () -> Unit = {},
) {
    val colors = LocalGlassColors.current
    if (Lumen.material) {
        // Material: plain icons on the page, and the date in the middle of the screen whatever
        // is either side of it (tap it for Details). Live Text sits on the left so the two
        // sides stay even and the date has room.
        Box(modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp)) {
            val context = LocalContext.current
            val (day, time) = remember(item.takenAt) { formatTakenAt(context, item.takenAt) }
            val glow = Shadow(color = MaterialTheme.colorScheme.background.copy(alpha = 0.95f), blurRadius = 14f)
            if (liveTextOn != null) {
                com.subhashh.lumen.ui.components.BareIconButton(
                    if (liveTextOn) LumenIcons.LiveTextFilled else LumenIcons.LiveText,
                    stringResource(R.string.viewer_live_text),
                    onLiveText,
                    modifier = Modifier.align(Alignment.CenterStart),
                    tint = if (liveTextOn) MaterialTheme.colorScheme.primary else colors.content,
                )
            }
            Column(
                Modifier
                    .align(Alignment.Center)
                    // Clear of two buttons' width on each side, so it can't run under them.
                    .padding(horizontal = 100.dp)
                    .pressable(onDetails, shape = RoundedCornerShape(16.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(day, color = colors.content, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, shadow = glow))
                Text(time, color = colors.contentSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = TextStyle(fontSize = 13.sp, shadow = glow))
            }
            Row(Modifier.align(Alignment.CenterEnd)) {
                if (onFavorite != null) {
                    com.subhashh.lumen.ui.components.BareIconButton(
                        if (item.isFavorite) LumenIcons.HeartFilled else LumenIcons.Heart,
                        stringResource(R.string.common_favorite),
                        onFavorite,
                        modifier = Modifier.popWhen(item.isFavorite),
                        tint = if (item.isFavorite) Lumen.colors.favorite else colors.content,
                    )
                }
                if (onMore != null) com.subhashh.lumen.ui.components.BareIconButton(LumenIcons.More, stringResource(R.string.viewer_more), onMore)
            }
        }
        return
    }
    Box(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        GlassIconButton(
            backdrop = backdrop,
            icon = LumenIcons.Back,
            contentDescription = stringResource(R.string.common_back),
            onClick = onBack,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        if (onMore != null) {
            GlassIconButton(
                backdrop = backdrop,
                icon = LumenIcons.More,
                contentDescription = stringResource(R.string.viewer_more),
                onClick = onMore,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
        if (liveTextOn != null) {
            GlassIconButton(
                backdrop = backdrop,
                icon = if (liveTextOn) LumenIcons.LiveTextFilled else LumenIcons.LiveText,
                contentDescription = stringResource(R.string.viewer_live_text),
                onClick = onLiveText,
                tint = if (liveTextOn) MaterialTheme.colorScheme.primary else colors.content,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = if (onMore != null) 56.dp else 0.dp),
            )
        }
        // Plain text like iOS, not a glass capsule. A soft glow in the background color keeps it
        // readable where a tall photo runs up behind it.
        val glow = Shadow(color = MaterialTheme.colorScheme.background.copy(alpha = 0.95f), blurRadius = 14f)
        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val context = LocalContext.current
            val (day, time) = remember(item.takenAt) { formatTakenAt(context, item.takenAt) }
            Text(
                day,
                color = colors.content,
                style = TextStyle(fontSize = 15.sp, fontWeight = Lumen.type.emphasis, shadow = glow),
            )
            Text(time, color = colors.contentSecondary, style = TextStyle(fontSize = 12.sp, shadow = glow))
        }
    }
}

@Composable
private fun VideoControls(backdrop: Backdrop, player: Player) {
    val colors = LocalGlassColors.current
    val playPause = rememberPlayPauseButtonState(player)
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var scrubbing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var muted by remember(player) { mutableStateOf(player.volume == 0f) }
    var speed by remember(player) { mutableFloatStateOf(player.playbackParameters.speed) }

    LaunchedEffect(player) {
        while (true) {
            if (!scrubbing) position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            delay(100)
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .glass(backdrop, shape = RoundedCornerShape(50))
            .padding(start = 4.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (playPause.showPlay) LumenIcons.Play else LumenIcons.Pause,
            contentDescription = stringResource(if (playPause.showPlay) R.string.viewer_play else R.string.viewer_pause),
            tint = colors.content,
            modifier = Modifier
                .size(44.dp)
                .pressable(playPause::onClick, pressedScale = 0.8f, shape = CircleShape)
                .padding(10.dp),
        )
        Text(formatClock(position), color = colors.content, fontSize = 12.sp)
        Scrubber(
            progress = if (duration > 0) position.toFloat() / duration else 0f,
            onScrub = { fraction ->
                if (!scrubbing) {
                    scrubbing = true
                    // Snap to keyframes while dragging so the preview keeps up.
                    (player as? ExoPlayer)?.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                }
                position = (fraction * duration).toLong()
                player.seekTo(position)
            },
            onScrubEnd = {
                (player as? ExoPlayer)?.setSeekParameters(SeekParameters.EXACT)
                player.seekTo(position)
                scrubbing = false
            },
            color = if (Lumen.material) MaterialTheme.colorScheme.primary else colors.content,
            trackColor = colors.contentSecondary.copy(alpha = 0.3f),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
        )
        Text("-" + formatClock(duration - position), color = colors.content, fontSize = 12.sp)
        // Speed cycles 1× → 1.25× → 1.5× → 2× → 0.5× and stays for the rest of the viewer.
        Text(
            formatSpeed(speed),
            color = colors.content,
            fontSize = 13.sp,
            fontWeight = Lumen.type.emphasis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(start = 10.dp)
                .width(42.dp)
                .pressable({
                    val next = Speeds[(Speeds.indexOf(speed) + 1).mod(Speeds.size)]
                    player.setPlaybackSpeed(next)
                    speed = next
                }, pressedScale = 0.85f)
                .padding(vertical = 10.dp),
        )
        Icon(
            imageVector = if (muted) LumenIcons.Muted else LumenIcons.Sound,
            contentDescription = stringResource(if (muted) R.string.viewer_unmute else R.string.viewer_mute),
            tint = colors.content,
            modifier = Modifier
                .size(36.dp)
                .pressable({
                    muted = !muted
                    player.volume = if (muted) 0f else 1f
                    LumenPrefs(context).videoMuted = muted
                }, pressedScale = 0.8f)
                .padding(7.dp),
        )
    }
}

/** CC above the video controls, at the right: lit while subtitles are on. */
@Composable
private fun CaptionsButton(backdrop: Backdrop, on: Boolean, onClick: () -> Unit) {
    val colors = LocalGlassColors.current
    Box(
        Modifier
            .size(44.dp)
            .pressable(onClick, pressedScale = 0.85f, shape = CircleShape)
            .glass(backdrop, shape = RoundedCornerShape(50)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.viewer_captions_cc),
            color = if (on) MaterialTheme.colorScheme.primary else colors.content,
            fontSize = 14.sp,
            fontWeight = Lumen.type.strong,
        )
    }
}

/**
 * The line being spoken now, made on the phone ([com.subhashh.lumen.ai.Subtitles]): the
 * part being watched first. "Making subtitles…" until the first lines arrive; "No speech" if
 * the video turns out to have none.
 */
@Composable
private fun SubtitleOverlay(item: MediaItem, player: Player, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var cues by remember(item.id) { mutableStateOf<List<com.subhashh.lumen.ai.Cue>>(emptyList()) }
    var finished by remember(item.id) { mutableStateOf(false) }
    var failed by remember(item.id) { mutableStateOf(false) }
    var position by remember(item.id) { mutableLongStateOf(0L) }
    LaunchedEffect(item.id) {
        try {
            com.subhashh.lumen.ai.Subtitles.generate(context, item.toRef(), player.currentPosition).collect { cues = it }
            finished = true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("LumenSubtitles", "Couldn't make subtitles for ${item.name}", e)
            failed = true
        }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            delay(100)
        }
    }
    val line = cues.lastOrNull { position >= it.startMs && position <= it.endMs }?.text
    val status = when {
        line != null -> null
        failed -> stringResource(R.string.viewer_subtitles_unavailable)
        finished && cues.isEmpty() -> stringResource(R.string.viewer_no_speech)
        !finished && cues.none { it.startMs >= position - 30_000 && it.startMs <= position + 30_000 } -> stringResource(R.string.viewer_making_subtitles)
        else -> null
    }
    val text = line ?: status ?: return
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text,
            color = if (line != null) Color.White else Color.White.copy(alpha = 0.75f),
            fontSize = if (line != null) 17.sp else 13.sp,
            fontWeight = if (line != null) FontWeight.Medium else FontWeight.Normal,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

/**
 * Android can take a hardware decoder back while a video plays ("Released by resource manager"),
 * for example when the background indexer is decoding videos too: the player stops with an
 * error and the video looks paused. Prepare again, which picks up at the same position.
 *
 * Spaced out ([RetryDelaysMs]): whatever took the decoder is often still holding it a moment
 * later, and three tries in a row used to be spent within a second and give up. Playing again
 * resets the count; a file that really can't play never does, so it doesn't loop.
 */
private fun recoverFromDecoderLoss(player: ExoPlayer) = object : Player.Listener {
    private var tries = 0
    private val handler = Handler(Looper.getMainLooper())
    private val retry = Runnable { player.prepare() }

    override fun onMediaItemTransition(mediaItem: PlayerMediaItem?, reason: Int) {
        tries = 0
        handler.removeCallbacks(retry)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) tries = 0
    }

    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
        val delay = RetryDelaysMs.getOrNull(tries++) ?: return
        android.util.Log.w("LumenVideo", "Playback error, preparing again in $delay ms", error)
        handler.removeCallbacks(retry)
        handler.postDelayed(retry, delay)
    }
}

private val RetryDelaysMs = longArrayOf(0, 300, 1_000, 2_000)

private val Speeds = listOf(1f, 1.25f, 1.5f, 2f, 0.5f)

private fun formatSpeed(speed: Float): String =
    (if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString().trimEnd('0')) + "×"

/**
 * One player for the whole viewer, re-pointed at whichever page is current. Created only once a
 * video is actually shown (most opens are photos), and released a beat after the viewer closes:
 * ExoPlayer.release() blocks the main thread while its playback thread shuts down, which would
 * otherwise land on the first frames of the close animation.
 */
@Composable
private fun rememberViewerPlayer(current: MediaItem?): Player? {
    val context = LocalContext.current
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            val p = player ?: return@onDispose
            p.pause()
            Handler(Looper.getMainLooper()).postDelayed({ p.release() }, PlayerReleaseDelayMs)
        }
    }
    LaunchedEffect(current?.id) {
        val p = player
        if (current?.isVideo == true) {
            // Read per video, so a change in Settings applies to the next one.
            val prefs = LumenPrefs(context)
            val active = p ?: ExoPlayer.Builder(context)
                // Vault videos decrypt as they play; everything else reads as usual.
                .setMediaSourceFactory(DefaultMediaSourceFactory(VaultDataSource.Factory(context), SeekableFragmentsFactory(context)))
                .build()
                .also {
                    player = it
                    it.addListener(recoverFromDecoderLoss(it))
                }
            active.repeatMode = if (prefs.videoLoop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            active.volume = if (prefs.videoMuted) 0f else 1f
            active.setMediaItem(PlayerMediaItem.fromUri(current.uri))
            active.prepare()
            active.playWhenReady = prefs.videoAutoplay
        } else if (p != null) {
            p.stop()
            p.clearMediaItems()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { player?.pause() }
    return player
}

/** Long enough for the close animation to finish before the player's blocking teardown. */
private const val PlayerReleaseDelayMs = 700L

/** Immersive mode while the chrome is hidden, like iOS Photos. */
@Composable
private fun SystemBarsVisibility(visible: Boolean) {
    val view = LocalView.current
    DisposableEffect(visible) {
        val window = (view.context as Activity).window
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (visible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

private fun formatTakenAt(context: Context, millis: Long): Pair<String, String> {
    val dateTime = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    val day = when (dateTime.toLocalDate()) {
        today -> context.getString(R.string.viewer_today)
        today.minusDays(1) -> context.getString(R.string.viewer_yesterday)
        else -> dateTime.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    }
    val time = dateTime.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    return day to time
}

private fun formatClock(ms: Long): String {
    val total = ms.coerceAtLeast(0) / 1000
    return "%d:%02d".format(total / 60, total % 60)
}

/** The AI info of [item]'s file, read once per file while the app runs (a few MB at most). */
private object AiInfoCache {
    private val cache = android.util.LruCache<String, Any>(256)
    private val None = Any()

    suspend fun get(context: android.content.Context, item: MediaItem): com.subhashh.lumen.data.AiInfo? {
        val key = "${item.uri}|${item.modified}|${item.size}"
        cache.get(key)?.let { return it as? com.subhashh.lumen.data.AiInfo }
        val info = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.subhashh.lumen.data.AiInfo.read(context, item.uri) }
        cache.put(key, info ?: None)
        return info
    }
}

/** A small capsule under the top bar: "AI generated" or "Edited with AI", like Google Photos' AI info. */
@Composable
private fun AiPill(item: MediaItem, backdrop: Backdrop, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val info by androidx.compose.runtime.produceState<com.subhashh.lumen.data.AiInfo?>(null, item.id, item.modified) {
        value = AiInfoCache.get(context, item)
    }
    val ai = info ?: return
    val label = stringResource(if (ai.made != null) R.string.viewer_ai_generated else R.string.viewer_ai_edited_short)
    val colors = LocalGlassColors.current
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .statusBarsPadding()
            .padding(top = 72.dp)
            .then(
                if (Lumen.material) Modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                else Modifier.glass(backdrop, shape),
            )
            .pressable(onClick, shape = shape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(com.subhashh.lumen.ui.editor.EditorIcons.Auto, null, tint = colors.content, modifier = Modifier.size(18.dp))
        Text(label, color = colors.content, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** How long a resting mouse leaves the viewer's controls up. */
private const val MouseIdleMs = 2500L
/** Ctrl + one wheel notch zooms by e^0.15 (about 16%). */
private const val WheelZoomStep = 0.15f
/** One wheel notch moves a zoomed photo this far. */
private const val WheelPanStep = 64
/** Wheel or trackpad events further apart than this are separate gestures. */
private const val WheelGestureGapMs = 220L
