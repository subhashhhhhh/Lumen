package com.subhashh.lumen.ui.viewer

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.subhashh.lumen.R
import com.subhashh.lumen.ui.theme.Lumen
import com.subhashh.lumen.data.toRef
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.media3.common.Player
import androidx.compose.foundation.layout.heightIn
import com.subhashh.lumen.ai.Subtitles
import com.subhashh.lumen.ai.SearchSuggestions
import com.subhashh.lumen.ai.ModelDownloads
import com.subhashh.lumen.ai.Cue
import com.subhashh.lumen.data.CaptionStore
import androidx.compose.foundation.clickable
import com.subhashh.lumen.data.AllMetadata
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import android.widget.Toast
import android.content.Intent
import android.content.Context
import android.content.ClipboardManager
import android.content.ClipData
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.subhashh.lumen.data.CameraInfo
import com.subhashh.lumen.data.GeoPoint
import com.subhashh.lumen.data.MediaDetails
import com.subhashh.lumen.data.MediaDetailsLoader
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.MediaSource
import com.subhashh.lumen.data.PlaceLookup
import com.subhashh.lumen.data.RawExtensions
import com.subhashh.lumen.data.VideoInfo
import com.subhashh.lumen.ai.FaceStore
import androidx.compose.runtime.collectAsState
import com.subhashh.lumen.ai.Person
import com.subhashh.lumen.data.isRaw
import com.subhashh.lumen.ui.components.glass
import com.subhashh.lumen.ui.components.pressable
import com.subhashh.lumen.ui.icons.LumenIcons
import com.subhashh.lumen.ui.map.MapPreview
import com.subhashh.lumen.ui.people.FaceAvatar
import com.subhashh.lumen.ui.transition.coverCell
import com.subhashh.lumen.ui.theme.LocalGlassColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Text and fill colours on the glass sheet. */
private data class SheetColors(val text: Color, val secondary: Color, val group: Color, val accent: Color)

@Composable
private fun sheetColors(): SheetColors {
    val glass = LocalGlassColors.current
    // Material: the scheme's own roles, the groups a step up the tonal ladder from the sheet.
    val scheme = MaterialTheme.colorScheme
    if (Lumen.material) return SheetColors(scheme.onSurface, scheme.onSurfaceVariant, scheme.surfaceContainerHigh, scheme.primary)
    return SheetColors(glass.content, glass.contentSecondary, glass.selection, scheme.primary)
}

/**
 * Swipe-up details for one item, on a floating glass sheet that refracts the viewer behind it
 * ([backdrop]): when, who, the camera, the image or video inside, where, and the file.
 * [locationRefresh] bumps when location access is granted, so the details reload with
 * unredacted GPS. [people] is every person found, each with their cover photo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailsSheet(
    item: MediaItem,
    backdrop: Backdrop,
    locationRefresh: Int,
    people: List<Pair<Person, MediaItem>>,
    onOpenPerson: (Person) -> Unit,
    /** A face that has no person yet was tapped: name them. */
    onNameFace: (MediaItem, com.subhashh.lumen.ai.FaceIn) -> Unit,
    /** Lets a face grow into its person's page (and land back here on the way back). */
    coverTransition: com.subhashh.lumen.ui.transition.CoverTransition? = null,
    /** Settings → Photos & Videos → Maps: a map of the spot; off, its name and coordinates only. */
    showMaps: Boolean,
    /** Opens the full map of the spot (Maps on) or another app's (off). */
    onOpenMap: (GeoPoint) -> Unit,
    onAllowLocation: () -> Unit,
    onRename: (MediaItem) -> Unit,
    /** A field in All Metadata was tapped: change or remove it (tag, current value). */
    onEditMetadata: (MediaItem, String, String) -> Unit = { _, _, _ -> },
    onAdjustDate: (MediaItem) -> Unit,
    /** Opens the caption editor with the current caption (null: none yet). */
    onEditCaption: (MediaItem, String?) -> Unit,
    /** Bumped after a caption is saved, to show it. */
    captionVersion: Int,
    /** A "Looks like" word was tapped: search the library for it. */
    onSearch: (String) -> Unit,
    /** The video's player, for live subtitles; null for photos. */
    player: Player? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = sheetColors()
    val glass = LocalGlassColors.current
    // Read again when the file is renamed, moved or changed while the sheet is open (#58): its id stays.
    // Usually there already: the viewer reads them as the photo settles.
    val details by produceState(remember { MediaDetailsLoader.cached(context, item) }, item.id, locationRefresh, item.name, item.relativePath, item.modified) {
        val details = MediaDetailsLoader.load(context, item)
        value = details
        MediaDetailsLoader.hdr(context, item)?.let { value = details.copy(hdr = it) }
    }
    // Every face here, read again when faces change (one was just named).
    val faceVersion by FaceStore.changes.collectAsState()
    val inPhoto by produceState(emptyList<com.subhashh.lumen.ai.FaceIn>(), item.id, faceVersion) {
        value = withContext(Dispatchers.IO) { runCatching { FaceStore.of(context).facesIn(item.id) }.getOrDefault(emptyList()) }
    }
    val shown = remember(inPhoto, people) {
        val byId = people.associateBy { it.first.id }
        inPhoto.mapNotNull { it.person }.distinct().mapNotNull { byId[it] }.filterNot { it.first.hidden }
    }
    /** Faces grouping couldn't place yet: shown so they can be named. */
    val waiting = remember(inPhoto) { inPhoto.filter { it.person == null } }
    // Their pages' header photos, ready before a tap, so the face flies the moment it's touched.
    LaunchedEffect(shown) {
        if (coverTransition == null) return@LaunchedEffect
        val loader = coil3.SingletonImageLoader.get(context)
        for ((person, cover) in shown) {
            val crop = if (person.coverInVideo) FaceStore.cropFile(context, person.coverFaceId) else null
            loader.enqueue(com.subhashh.lumen.ui.transition.heroRequest(context, com.subhashh.lumen.ui.transition.HeroCover("", cover, crop = crop)))
        }
    }

    val material = Lumen.material
    Column(
        // Material: a bottom sheet proper, edge to edge and down to the bottom of the screen,
        // only its top corners rounded. Lumen's floats, inset, as a panel of glass.
        if (material) {
            val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            modifier
                .fillMaxWidth()
                .clip(sheet)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        } else {
            modifier
                .padding(horizontal = 8.dp)
                .navigationBarsPadding()
                .padding(bottom = 8.dp)
                .fillMaxWidth()
                .glass(
                    backdrop,
                    RoundedCornerShape(32.dp),
                    blurRadius = 24.dp,
                    refractionHeight = 20.dp,
                    refractionAmount = 40.dp,
                    tint = glass.fallbackTint.copy(alpha = 0.55f),
                )
                .clip(RoundedCornerShape(32.dp))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
        },
    ) {
        Box(
            Modifier
                .padding(vertical = if (material) 14.dp else 10.dp)
                .align(Alignment.CenterHorizontally)
                .size(width = if (material) 32.dp else 36.dp, height = if (material) 4.dp else 5.dp)
                .clip(CircleShape)
                .background(colors.secondary.copy(alpha = 0.4f)),
        )

        val d = details
        WhenHeader(item, d, colors, onAdjustDate)
        val caption by produceState<String?>(null, item.id, captionVersion) {
            value = withContext(Dispatchers.IO) { CaptionStore.of(context).get(item.id) }
        }
        CaptionRow(caption, colors) { onEditCaption(item, caption) }
        Spacer(Modifier.height(14.dp))

        if (shown.isNotEmpty() || waiting.isNotEmpty()) {
            if (material) SectionLabel(stringResource(R.string.main_people), colors)
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
            ) {
                for ((person, cover) in shown) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(98.dp)
                            .pressable({ onOpenPerson(person) }, pressedScale = 0.94f),
                    ) {
                        FaceAvatar(
                            person, cover,
                            Modifier
                                .size(90.dp)
                                .then(
                                    if (coverTransition == null) Modifier
                                    else Modifier.coverCell(coverTransition, com.subhashh.lumen.ui.transition.viewerFaceKey(com.subhashh.lumen.data.CollectionKeys.person(person.id)), circle = true),
                                ),
                        )
                        Text(
                            person.name ?: stringResource(R.string.viewer_unnamed),
                            color = if (person.name == null) colors.secondary else colors.text,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                for (face in waiting) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(98.dp)
                            .pressable({ onNameFace(item, face) }, pressedScale = 0.94f),
                    ) {
                        if (face.atMs != null) {
                            // A video's face: the crop saved while indexing (its thumbnail may not show them).
                            coil3.compose.AsyncImage(
                                model = remember(face.id) { FaceStore.cropFile(context, face.id) },
                                contentDescription = null,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.size(90.dp).clip(CircleShape),
                            )
                        } else {
                            FaceAvatar(item, face.box, Modifier.size(90.dp))
                        }
                        Text(
                            stringResource(R.string.main_add_name),
                            color = colors.secondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        if (d == null) return@Column
        if (material) {
            // Material lays the rest out its own way: what Lumen sees first, then one list of details.
            WhatLumenSees(item, colors, onSearch, player)
            MaterialDetails(item, d, colors, showMaps, onOpenMap, onAllowLocation, onRename, onEditMetadata)
            return@Column
        }
        d.camera?.let { camera ->
            Group(colors) { CameraGroup(item, camera, colors) }
            Spacer(Modifier.height(10.dp))
        }
        Group(colors) { if (item.isVideo) VideoGroup(item, d, colors) else ImageGroup(item, d, colors) }
        d.ai?.let { ai ->
            Spacer(Modifier.height(10.dp))
            Group(colors) { AiGroup(ai, colors) }
        }

        when {
            d.location != null -> {
                Spacer(Modifier.height(10.dp))
                Group(colors) { LocationGroup(d, d.location, showMaps, colors, onOpenMap) }
            }
            !d.locationReadable -> {
                Spacer(Modifier.height(10.dp))
                Group(colors) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(LumenIcons.Location, null, tint = colors.secondary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(R.string.viewer_allow_location),
                            color = colors.secondary,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Action(stringResource(R.string.common_allow), colors, onAllowLocation)
                    }
                }
            }
        }

        WhatLumenSees(item, colors, onSearch, player)

        Spacer(Modifier.height(10.dp))
        Group(colors) { FileGroup(item, d, colors, onRename) }

        Spacer(Modifier.height(10.dp))
        Group(colors) { AllMetadataGroup(item, d.locationReadable, colors, onEditMetadata) }
    }
}

/** The caption, or a prompt to add one; tap to edit. */
@Composable
private fun CaptionRow(caption: String?, colors: SheetColors, onEdit: () -> Unit) {
    val editLabel = caption?.let { stringResource(R.string.viewer_caption_edit, it) } ?: stringResource(R.string.viewer_add_caption)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .pressable(onEdit, pressedScale = 0.98f)
            .semantics(mergeDescendants = true) {
                role = androidx.compose.ui.semantics.Role.Button
                contentDescription = editLabel
            }
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        // Web addresses in it open in the browser; a tap anywhere else edits the caption.
        val accent = colors.accent
        val shown = remember(caption, accent) {
            androidx.compose.ui.text.buildAnnotatedString {
                append(caption.orEmpty())
                for ((range, url) in com.subhashh.lumen.data.CaptionLinks.find(caption.orEmpty())) {
                    addLink(
                        androidx.compose.ui.text.LinkAnnotation.Url(
                            url,
                            androidx.compose.ui.text.TextLinkStyles(androidx.compose.ui.text.SpanStyle(color = accent, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)),
                        ),
                        range.first, range.last + 1,
                    )
                }
            }
        }
        Text(
            if (caption == null) androidx.compose.ui.text.AnnotatedString(stringResource(R.string.viewer_add_caption)) else shown,
            color = if (caption == null) colors.secondary else colors.text,
            fontSize = if (Lumen.material) 16.sp else 15.sp,
            modifier = Modifier.weight(1f).padding(vertical = if (Lumen.material) 8.dp else 0.dp),
        )
        // Material: the line itself is the way in, as a text field would be.
        if (!Lumen.material) Icon(LumenIcons.Edit, contentDescription = stringResource(R.string.viewer_edit_caption), tint = colors.accent, modifier = Modifier.size(18.dp))
    }
}

/**
 * What Lumen's models found: the everyday words the item stands out for (tap one to search it),
 * and a video's subtitles once they've been made with CC. Hidden when there's neither.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhatLumenSees(item: MediaItem, colors: SheetColors, onSearch: (String) -> Unit, player: Player?) {
    val context = LocalContext.current
    val looks by produceState(emptyList<String>(), item.id) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                ModelDownloads.installed(context)?.let { SearchSuggestions.looksLike(context, it, item.id) }
            }.getOrNull().orEmpty()
        }
    }
    val cues by produceState(emptyList<Cue>(), item.id) {
        if (item.isVideo) value = withContext(Dispatchers.IO) { Subtitles.saved(context, item.toRef())?.first.orEmpty() }
    }
    val material = Lumen.material
    if (material && looks.isNotEmpty()) {
        // Material: the words as outlined chips straight on the sheet, under their own heading.
        SectionLabel(stringResource(R.string.viewer_looks_like), colors)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            for (word in looks) OutlinedChip(word.replaceFirstChar { it.uppercase() }, colors, LumenIcons.Search) { onSearch(word) }
        }
    }
    if (material && cues.isNotEmpty()) {
        SectionLabel(stringResource(R.string.viewer_subtitles), colors)
        Group(colors) { SubtitlesPart(item, cues, colors, player) }
    }
    if (material) return
    if (looks.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Group(colors) {
            Line(stringResource(R.string.viewer_looks_like), colors, secondary = true)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (word in looks) {
                    Text(
                        word.replaceFirstChar { it.uppercase() },
                        color = colors.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.secondary.copy(alpha = 0.15f))
                            .pressable({ onSearch(word) }, pressedScale = 0.94f)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
    if (cues.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Group(colors) { SubtitlesPart(item, cues, colors, player) }
    }
}

/**
 * A video's subtitles, made with CC, following the video: the line being spoken is lit and kept
 * in view (unless the list is being scrolled), and tapping a line plays from there. Copy or
 * export below.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitlesPart(item: MediaItem, cues: List<Cue>, colors: SheetColors, player: Player?) {
    val context = LocalContext.current
    var position by remember(item.id) { mutableLongStateOf(-1L) }
    LaunchedEffect(player, item.id) {
        while (player != null) {
            position = player.currentPosition
            delay(200)
        }
    }
    // The line being spoken, or in a pause the last one spoken, until the next starts: the
    // highlight never drops out between lines.
    val active = cues.indexOfLast { it.startMs <= position }.takeIf { it >= 0 }
    val list = rememberLazyListState()
    LaunchedEffect(active) {
        if (active != null && !list.isScrollInProgress) list.animateScrollToItem((active - 1).coerceAtLeast(0))
    }
    val material = Lumen.material
    val scheme = MaterialTheme.colorScheme
    // Material names the section above the card instead.
    if (!material) {
        Title(LumenIcons.Video, stringResource(R.string.viewer_subtitles), colors)
        Spacer(Modifier.height(8.dp))
    }
    LazyColumn(state = list, modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
        itemsIndexed(cues) { i, cue ->
            val on = i == active
            // Fades between lines; the same weight throughout, so a long line never re-wraps.
            val lit by animateFloatAsState(if (on) 1f else 0f, tween(220), label = "line")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(if (material) 12.dp else 8.dp))
                    // Material lights the line being spoken with a tonal fill.
                    .background(if (material) scheme.secondaryContainer.copy(alpha = lit) else colors.secondary.copy(alpha = 0.15f * lit))
                    .pressable({
                        player?.seekTo(cue.startMs)
                        player?.play()
                    }, pressedScale = 0.98f)
                    .padding(horizontal = if (material) 10.dp else 6.dp, vertical = if (material) 8.dp else 4.dp),
            ) {
                val s = cue.startMs / 1000
                Text(
                    "%d:%02d".format(s / 60, s % 60),
                    color = colors.secondary,
                    fontSize = 13.sp,
                    modifier = Modifier.width(44.dp),
                )
                Text(
                    cue.text,
                    color = colors.text.copy(alpha = if (active == null) 1f else 0.55f + 0.45f * lit),
                    fontSize = 14.sp,
                )
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((label, action) in listOf<Pair<String, () -> Unit>>(
            stringResource(R.string.common_copy) to { copyText(context, cues.joinToString("\n") { it.text }) },
            stringResource(R.string.viewer_copy_with_times) to { copyText(context, Subtitles.timestamped(cues)) },
            stringResource(R.string.viewer_export_srt) to { exportSubtitles(context, item, Subtitles.srt(cues), "srt", "application/x-subrip") },
            stringResource(R.string.viewer_export_vtt) to { exportSubtitles(context, item, Subtitles.vtt(cues), "vtt", "text/vtt") },
        )) {
            if (material) OutlinedChip(label, colors, onClick = action)
            else Text(
                label,
                color = colors.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.secondary.copy(alpha = 0.15f))
                    .pressable(action, pressedScale = 0.94f)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

private fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Text", text))
    // Android 13+ confirms copies itself.
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, context.getString(R.string.common_copied), Toast.LENGTH_SHORT).show()
    }
}

/** Writes the subtitles next to nothing else (Lumen's cache) and offers them to the share sheet. */
private fun exportSubtitles(context: Context, item: MediaItem, body: String, extension: String, mime: String) {
    val dir = java.io.File(context.cacheDir, "exports").apply { mkdirs() }
    val file = java.io.File(dir, item.name.substringBeforeLast('.').ifEmpty { "subtitles" } + ".$extension")
    file.writeText(body)
    val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(send, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Every tag in the file, folded away until asked for. */
@Composable
private fun AllMetadataGroup(item: MediaItem, canReadLocation: Boolean, colors: SheetColors, onEditTag: (MediaItem, String, String) -> Unit) {
    val context = LocalContext.current
    var open by remember(item.id) { mutableStateOf(false) }
    // Fields can be changed or removed in the types Android can write (#9).
    val editable = remember(item.mimeType) { AllMetadata.editable(item) }
    // Read again after a change (the file's modified time moves).
    val tags by produceState(emptyList<Pair<String, String>>(), item.id, item.modified, open) {
        if (open) value = AllMetadata.read(context, item, canReadLocation)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().pressable({ open = !open }, pressedScale = 0.98f),
    ) {
        // Material: a row like the others in its list, an icon and a plain headline.
        if (Lumen.material) {
            Icon(LumenIcons.Info, null, tint = colors.secondary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
        }
        Text(
            stringResource(R.string.viewer_all_metadata),
            color = colors.text,
            fontSize = if (Lumen.material) 16.sp else 15.sp,
            fontWeight = if (Lumen.material) FontWeight.Normal else Lumen.type.emphasis,
            modifier = Modifier.weight(1f),
        )
        if (open && tags.isNotEmpty()) {
            Action(stringResource(R.string.common_copy), colors) { copyText(context, tags.joinToString("\n") { (k, v) -> "$k: $v" }) }
        } else {
            Text(if (open) "" else stringResource(R.string.viewer_show), color = colors.accent, fontSize = 15.sp, fontWeight = Lumen.type.emphasis)
        }
    }
    if (open) {
        Spacer(Modifier.height(8.dp))
        if (tags.isEmpty()) Line(stringResource(R.string.viewer_nothing_readable), colors, secondary = true)
        else if (editable) Line(stringResource(R.string.viewer_metadata_edit_hint), colors, secondary = true)
        for ((key, value) in tags) {
            val size = if (Lumen.material) 13.sp else 12.sp
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(if (editable) Modifier.clickable { onEditTag(item, key, value) } else Modifier)
                    .padding(vertical = if (Lumen.material) 5.dp else 3.dp),
            ) {
                Text(key, color = colors.secondary, fontSize = size, modifier = Modifier.weight(0.42f))
                Text(value, color = colors.text, fontSize = size, modifier = Modifier.weight(0.58f))
            }
        }
    }
}

/** Date, time, and the time zone it was taken in when EXIF says so. */
@Composable
private fun WhenHeader(item: MediaItem, d: MediaDetails?, colors: SheetColors, onAdjustDate: (MediaItem) -> Unit) {
    val here = Instant.ofEpochMilli(item.takenAt).atZone(ZoneId.systemDefault())
    // EXIF's offset: show the clock as it was where the photo was taken, and ours if it differs.
    val there = d?.offset?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }
        ?.let { Instant.ofEpochMilli(item.takenAt).atOffset(it) }
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    val zone = DateTimeFormatter.ofPattern("OOOO", Locale.getDefault())
    val yourTime = stringResource(R.string.viewer_your_time)
    if (Lumen.material) {
        // Material: the day and the time on one line, and a pencil to change them.
        // Android's pattern can hold letters Java's formatter doesn't know: then the locale's own date.
        val day = runCatching { DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMMy"), Locale.getDefault()) }
            .getOrElse { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    day.format(there ?: here) + "  •  " + time.format(there ?: here),
                    color = colors.text,
                    fontSize = 18.sp,
                    lineHeight = 24.sp,
                )
                if (there != null) {
                    val line = buildString {
                        append(zone.format(there))
                        if (there.offset != here.offset) append("  ·  ").append(yourTime.format(here.format(time)))
                    }
                    Text(line, color = colors.secondary, fontSize = 14.sp)
                }
            }
            com.subhashh.lumen.ui.components.BareIconButton(LumenIcons.Edit, stringResource(R.string.viewer_adjust), { onAdjustDate(item) }, tint = colors.secondary)
        }
        return
    }
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(horizontal = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).format(there ?: here),
                color = colors.text,
                fontSize = 20.sp,
                fontWeight = Lumen.type.emphasis,
            )
            val line = buildString {
                append(time.format(there ?: here))
                if (there != null) {
                    append("  ·  ").append(zone.format(there))
                    if (there.offset != here.offset) append("  ·  ").append(yourTime.format(here.format(time)))
                }
            }
            Text(line, color = colors.secondary, fontSize = 15.sp)
        }
        Action(stringResource(R.string.viewer_adjust), colors) { onAdjustDate(item) }
    }
}

/** A rounded block on the sheet. */
@Composable
private fun Group(colors: SheetColors, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (Lumen.material) 24.dp else 20.dp))
            .background(colors.group)
            .padding(if (Lumen.material) 16.dp else 14.dp),
        content = content,
    )
}

/** Material: a name over a part of the sheet ("People", "Details"). */
@Composable
private fun SectionLabel(text: String, colors: SheetColors) {
    Text(text, color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 12.dp))
}

@Composable
private fun Title(icon: ImageVector?, text: String, colors: SheetColors, trailing: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = colors.secondary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text, color = colors.text, fontSize = 15.sp, fontWeight = Lumen.type.emphasis, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
private fun Action(text: String, colors: SheetColors, onClick: () -> Unit) {
    Text(
        text,
        color = colors.accent,
        fontSize = 15.sp,
        fontWeight = Lumen.type.emphasis,
        modifier = Modifier.pressable(onClick, pressedScale = 0.94f).padding(4.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(facts: List<String>, colors: SheetColors) {
    if (facts.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (fact in facts) {
            Text(
                fact,
                color = colors.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (Lumen.material) MaterialTheme.colorScheme.surfaceContainerHighest else colors.secondary.copy(alpha = 0.15f))
                    .padding(horizontal = if (Lumen.material) 10.dp else 8.dp, vertical = if (Lumen.material) 5.dp else 4.dp),
            )
        }
    }
}

@Composable
private fun Line(text: String, colors: SheetColors, secondary: Boolean = false) {
    Text(text, color = if (secondary) colors.secondary else colors.text, fontSize = if (secondary) 13.sp else 14.sp)
}

@Composable
private fun CameraGroup(item: MediaItem, camera: CameraInfo, colors: SheetColors) {
    val title = camera.device?.let { if (item.isRaw) "$it · RAW" else it } ?: stringResource(R.string.viewer_camera)
    Title(LumenIcons.Camera, title, colors)
    val kind = cameraKind(camera)?.let { stringResource(it) }
    val lens = listOfNotNull(kind, camera.lens).joinToString("  ·  ")
    if (lens.isNotEmpty()) {
        Spacer(Modifier.height(2.dp))
        Text(lens, color = colors.secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 30.dp))
    }
    val chips = exposureFacts(LocalContext.current, camera)
    if (chips.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Chips(chips, colors)
    }
}

/** Which of the phone's cameras, from its lens name or 35 mm-equivalent focal length. */
private fun cameraKind(c: CameraInfo): Int? = when {
    c.lens?.contains("front", ignoreCase = true) == true -> R.string.viewer_camera_front
    c.focal35mm == null -> null
    c.focal35mm < 20 -> R.string.viewer_camera_ultra_wide
    c.focal35mm <= 35 -> R.string.viewer_camera_wide
    else -> R.string.viewer_camera_telephoto
}

@Composable
private fun ImageGroup(item: MediaItem, d: MediaDetails, colors: SheetColors) {
    val context = LocalContext.current
    Title(LumenIcons.Image, formatName(context, d.mimeType, false), colors)
    Spacer(Modifier.height(8.dp))
    val size = buildList {
        if (d.width > 0) {
            val mp = d.width.toLong() * d.height / 1_000_000.0
            if (mp >= 1) add(context.getString(R.string.viewer_megapixels, mp.roundToInt()))
            add("${d.width} × ${d.height}")
        }
        if (d.sizeBytes > 0) add(Formatter.formatShortFileSize(context, d.sizeBytes))
    }
    if (size.isNotEmpty()) Line(size.joinToString("  ·  "), colors)
    val chips = listOfNotNull(
        d.hdr,
        d.colorSpace,
        d.bitDepth?.let { stringResource(R.string.viewer_bit_depth, it) },
        stringResource(R.string.viewer_motion_photo).takeIf { d.motionPhoto },
        "RAW".takeIf { item.isRaw },
    )
    if (chips.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Chips(chips, colors)
    }
}

@Composable
private fun VideoGroup(item: MediaItem, d: MediaDetails, colors: SheetColors) {
    val context = LocalContext.current
    val v = d.video
    Title(LumenIcons.Video, listOfNotNull(v?.codec, formatName(context, d.mimeType, true)).joinToString(" · "), colors)
    Spacer(Modifier.height(8.dp))
    val main = buildList {
        if (item.durationMs > 0) add(formatDuration(item.durationMs))
        if (d.width > 0) add("${d.width} × ${d.height}")
        d.frameRate?.let { add("${it.roundToInt()} fps") }
        if (d.sizeBytes > 0) add(Formatter.formatShortFileSize(context, d.sizeBytes))
    }
    if (main.isNotEmpty()) Line(main.joinToString("  ·  "), colors)
    if (v != null) {
        audioLine(context, v)?.let {
            Spacer(Modifier.height(2.dp))
            Line(it, colors, secondary = true)
        }
        val chips = listOfNotNull(
            v.hdr,
            v.bitrate?.let { "%.1f Mbps".format(Locale.US, it / 1_000_000.0) },
            v.captureFps?.let { context.getString(R.string.viewer_slow_motion, it.roundToInt()) },
        )
        if (chips.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Chips(chips, colors)
        }
    }
}

private fun audioLine(context: Context, v: VideoInfo): String? {
    val codec = v.audioCodec ?: return null
    val channels = when (val count = v.audioChannels) {
        null -> null
        1 -> context.getString(R.string.viewer_audio_mono)
        2 -> context.getString(R.string.viewer_audio_stereo)
        6 -> "5.1"
        8 -> "7.1"
        else -> context.resources.getQuantityString(R.plurals.viewer_audio_channels, count, count)
    }
    val rate = v.sampleRate?.let { if (it % 1000 == 0) "${it / 1000} kHz" else "%.1f kHz".format(Locale.US, it / 1000.0) }
    return listOfNotNull(context.getString(R.string.viewer_audio, codec), channels, rate).joinToString("  ·  ")
}

@Composable
private fun LocationGroup(d: MediaDetails, location: GeoPoint, showMaps: Boolean, colors: SheetColors, onOpenMap: (GeoPoint) -> Unit) {
    val context = LocalContext.current
    val place by produceState<String?>(null, location) { value = PlaceLookup.describe(context, location) }
    if (showMaps) {
        MapPreview(
            location,
            onOpen = { onOpenMap(location) },
            modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(14.dp)),
        )
        Spacer(Modifier.height(12.dp))
        Title(LumenIcons.Location, place ?: stringResource(R.string.viewer_location), colors)
    } else {
        Title(LumenIcons.Location, place ?: stringResource(R.string.viewer_location), colors) { Action(stringResource(R.string.viewer_open_in_maps), colors) { onOpenMap(location) } }
    }
    Spacer(Modifier.height(2.dp))
    val extra = listOfNotNull(
        formatCoordinates(context, location),
        d.altitude?.let { "${it.roundToInt()} m" },
        d.direction?.let { context.getString(R.string.viewer_facing, compass(context, it)) },
    )
    Text(extra.joinToString("  ·  "), color = colors.secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 30.dp))
}

private fun compass(context: Context, degrees: Double): String {
    val points = listOf(
        R.string.viewer_compass_n, R.string.viewer_compass_ne, R.string.viewer_compass_e, R.string.viewer_compass_se,
        R.string.viewer_compass_s, R.string.viewer_compass_sw, R.string.viewer_compass_w, R.string.viewer_compass_nw,
    )
    return context.getString(points[((degrees % 360 + 360) % 360 / 45).roundToInt() % 8])
}

@Composable
private fun FileGroup(item: MediaItem, d: MediaDetails, colors: SheetColors, onRename: (MediaItem) -> Unit) {
    Title(null, d.fileName, colors) {
        Icon(
            LumenIcons.Edit,
            contentDescription = stringResource(R.string.common_rename),
            tint = colors.accent,
            modifier = Modifier.pressable({ onRename(item) }, pressedScale = 0.9f).padding(4.dp).size(20.dp),
        )
    }
    Spacer(Modifier.height(2.dp))
    val where = listOfNotNull(d.volume, d.folder.trimEnd('/').ifEmpty { null }).joinToString("  ·  ").ifEmpty { stringResource(R.string.viewer_internal_storage) }
    Text(where, color = colors.secondary, fontSize = 13.sp)
    val from = stringResource(R.string.viewer_from)
    val added = stringResource(R.string.viewer_added)
    val modified = stringResource(R.string.viewer_modified)
    val chips = listOfNotNull(MediaSource.describe(LocalContext.current, item.relativePath, d.fileName)?.let { from.format(it) })
    val dates = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    val lines = listOfNotNull(
        d.dateAdded?.let { added.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(dates)) },
        d.dateModified?.let { modified.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(dates)) },
    )
    if (chips.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Chips(chips, colors)
    }
    if (lines.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        lines.forEach { Line(it, colors, secondary = true) }
    }
}

private fun exposureFacts(context: Context, c: CameraInfo) = buildList {
    c.iso?.let { add("ISO $it") }
    // The 35 mm equivalent says how wide the shot is; the real focal length means little on phones.
    (c.focal35mm?.let { "$it mm" } ?: c.focalLengthMm?.let { "${formatNumber(it)} mm" })?.let(::add)
    c.aperture?.let { add("ƒ${formatNumber(it)}") }
    c.exposure?.let { add(if (it < 1) "1/${(1 / it).roundToInt()} s" else "${formatNumber(it)} s") }
    c.exposureBias?.takeIf { abs(it) >= 0.05 }?.let { add("%+.1f EV".format(Locale.US, it)) }
    if (c.flashFired == true) add(context.getString(R.string.viewer_flash))
    if (c.whiteBalanceManual == true) add(context.getString(R.string.viewer_manual_wb))
}

private fun formatNumber(v: Double): String =
    if (abs(v - v.roundToInt()) < 0.05) v.roundToInt().toString() else "%.1f".format(Locale.US, v)

private fun formatName(context: Context, mime: String, isVideo: Boolean): String {
    // RAW types look like image/x-adobe-dng or image/x-canon-cr2: show "DNG RAW", "CR2 RAW".
    if (!isVideo && mime.startsWith("image/x-") && mime.substringAfterLast('-') in RawExtensions) {
        return mime.substringAfterLast('-').uppercase() + " RAW"
    }
    val subtype = mime.substringAfter('/').uppercase()
    return when {
        subtype == "*" || subtype.isEmpty() -> context.getString(if (isVideo) R.string.viewer_video else R.string.viewer_photo)
        isVideo -> context.getString(R.string.viewer_format_video, subtype)
        else -> subtype
    }
}

private fun formatCoordinates(context: Context, p: GeoPoint): String {
    val lat = "%.4f° %s".format(Locale.US, abs(p.latitude), context.getString(if (p.latitude >= 0) R.string.viewer_compass_n else R.string.viewer_compass_s))
    val lon = "%.4f° %s".format(Locale.US, abs(p.longitude), context.getString(if (p.longitude >= 0) R.string.viewer_compass_e else R.string.viewer_compass_w))
    return "$lat, $lon"
}

private fun formatDuration(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}


/*
 * The Material 3 Expressive sheet's details: one list, each kind of fact a row with an icon, a
 * headline, lines of supporting text and chips, the rows a tonal block with hairline gaps.
 */

/** An outlined chip that does something: searches a word, copies or exports subtitles. */
@Composable
private fun OutlinedChip(text: String, colors: SheetColors, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .height(36.dp)
            .pressable(onClick, pressedScale = 0.96f, shape = RoundedCornerShape(10.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .padding(start = if (icon != null) 10.dp else 14.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = colors.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/**
 * One row of the list: [icon], [headline], [supporting] lines and [chips] under it, [trailing] at
 * its end, and anything more ([below]) across its full width.
 */
@Composable
private fun DetailRow(
    icon: ImageVector,
    headline: String,
    colors: SheetColors,
    supporting: List<String> = emptyList(),
    chips: List<String> = emptyList(),
    trailing: (@Composable () -> Unit)? = null,
    below: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(colors.group)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = colors.secondary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(headline, color = colors.text, fontSize = 16.sp, lineHeight = 22.sp)
                for (line in supporting) Text(line, color = colors.secondary, fontSize = 14.sp, lineHeight = 20.sp)
            }
            trailing?.invoke()
        }
        if (chips.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            // In line with the text, past the icon.
            Box(Modifier.padding(start = 40.dp)) { Chips(chips, colors) }
        }
        below?.invoke(this)
    }
}

@Composable
private fun MaterialDetails(
    item: MediaItem,
    d: MediaDetails,
    colors: SheetColors,
    showMaps: Boolean,
    onOpenMap: (GeoPoint) -> Unit,
    onAllowLocation: () -> Unit,
    onRename: (MediaItem) -> Unit,
    onEditMetadata: (MediaItem, String, String) -> Unit,
) {
    val context = LocalContext.current
    SectionLabel(stringResource(R.string.common_details), colors)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // The file: its name (rename with the pencil), where it is, where it came from and when.
        val where = listOfNotNull(d.volume, d.folder.trimEnd('/').ifEmpty { null }).joinToString("  ·  ").ifEmpty { stringResource(R.string.viewer_internal_storage) }
        val dates = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        val added = stringResource(R.string.viewer_added)
        val modified = stringResource(R.string.viewer_modified)
        val from = stringResource(R.string.viewer_from)
        DetailRow(
            LumenIcons.Document,
            d.fileName,
            colors,
            supporting = listOfNotNull(
                where,
                d.dateAdded?.let { added.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(dates)) },
                d.dateModified?.let { modified.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(dates)) },
            ),
            chips = listOfNotNull(MediaSource.describe(context, item.relativePath, d.fileName)?.let { from.format(it) }),
            trailing = { com.subhashh.lumen.ui.components.BareIconButton(LumenIcons.Edit, stringResource(R.string.common_rename), { onRename(item) }, tint = colors.secondary) },
        )

        // What kind of picture or video it is, how big, and what's special about it.
        if (item.isVideo) {
            val v = d.video
            val main = buildList {
                if (item.durationMs > 0) add(formatDuration(item.durationMs))
                if (d.width > 0) add("${d.width} × ${d.height}")
                d.frameRate?.let { add("${it.roundToInt()} fps") }
                if (d.sizeBytes > 0) add(Formatter.formatShortFileSize(context, d.sizeBytes))
            }
            DetailRow(
                LumenIcons.Video,
                listOfNotNull(v?.codec, formatName(context, d.mimeType, true)).joinToString(" · "),
                colors,
                supporting = listOfNotNull(main.joinToString("  ·  ").ifEmpty { null }, v?.let { audioLine(context, it) }),
                chips = listOfNotNull(
                    v?.hdr,
                    v?.bitrate?.let { "%.1f Mbps".format(Locale.US, it / 1_000_000.0) },
                    v?.captureFps?.let { context.getString(R.string.viewer_slow_motion, it.roundToInt()) },
                ),
            )
        } else {
            val size = buildList {
                if (d.width > 0) {
                    val mp = d.width.toLong() * d.height / 1_000_000.0
                    if (mp >= 1) add(context.getString(R.string.viewer_megapixels, mp.roundToInt()))
                    add("${d.width} × ${d.height}")
                }
                if (d.sizeBytes > 0) add(Formatter.formatShortFileSize(context, d.sizeBytes))
            }
            DetailRow(
                LumenIcons.Image,
                formatName(context, d.mimeType, false),
                colors,
                supporting = listOfNotNull(size.joinToString("  ·  ").ifEmpty { null }),
                chips = listOfNotNull(
                    d.hdr,
                    d.colorSpace,
                    d.bitDepth?.let { stringResource(R.string.viewer_bit_depth, it) },
                    stringResource(R.string.viewer_motion_photo).takeIf { d.motionPhoto },
                    "RAW".takeIf { item.isRaw },
                ),
            )
        }

        // How it was made (AI), right under the file's kind, as Google Photos shows it.
        d.ai?.let { ai ->
            DetailRow(
                com.subhashh.lumen.ui.editor.EditorIcons.Auto, stringResource(R.string.viewer_how_made), colors,
                supporting = listOfNotNull(stringResource(R.string.viewer_content_credentials).takeIf { ai.credentials }),
            )
            for (row in aiRows(ai)) {
                DetailRow(row.icon, stringResource(row.title), colors, supporting = listOfNotNull(row.signer?.let { stringResource(R.string.viewer_info_by, it) }))
            }
        }

        // The camera, which of the phone's lenses, and how the shot was exposed.
        d.camera?.let { camera ->
            val kind = cameraKind(camera)?.let { stringResource(it) }
            DetailRow(
                LumenIcons.Camera,
                camera.device?.let { if (item.isRaw) "$it · RAW" else it } ?: stringResource(R.string.viewer_camera),
                colors,
                supporting = listOfNotNull(listOfNotNull(kind, camera.lens).joinToString("  ·  ").ifEmpty { null }),
                chips = exposureFacts(context, camera),
            )
        }

        // Where: the place's name, the spot, and a map of it when maps are on.
        val location = d.location
        if (location != null) {
            val place by produceState<String?>(null, location) { value = PlaceLookup.describe(context, location) }
            val extra = listOfNotNull(
                formatCoordinates(context, location),
                d.altitude?.let { "${it.roundToInt()} m" },
                d.direction?.let { context.getString(R.string.viewer_facing, compass(context, it)) },
            )
            DetailRow(
                LumenIcons.Location,
                place ?: stringResource(R.string.viewer_location),
                colors,
                supporting = listOf(extra.joinToString("  ·  ")),
                trailing = if (showMaps) null else ({ Action(stringResource(R.string.viewer_open_in_maps), colors) { onOpenMap(location) } }),
                below = if (showMaps) {
                    {
                        Spacer(Modifier.height(12.dp))
                        MapPreview(location, onOpen = { onOpenMap(location) }, modifier = Modifier.fillMaxWidth().height(168.dp).clip(RoundedCornerShape(18.dp)))
                    }
                } else {
                    null
                },
            )
        } else if (!d.locationReadable) {
            DetailRow(
                LumenIcons.Location,
                stringResource(R.string.viewer_allow_location),
                colors,
                trailing = { Action(stringResource(R.string.common_allow), colors, onAllowLocation) },
            )
        }

        // Every tag in the file, folded away until asked for.
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(colors.group).padding(horizontal = 16.dp, vertical = 16.dp)) {
            AllMetadataGroup(item, d.locationReadable, colors, onEditMetadata)
        }
    }
}

/** One line of "How this was made". */
private class AiRow(val icon: ImageVector, @androidx.annotation.StringRes val title: Int, val signer: String?)

private fun aiRows(ai: com.subhashh.lumen.data.AiInfo): List<AiRow> = listOfNotNull(
    ai.made?.let { AiRow(com.subhashh.lumen.ui.editor.EditorIcons.Auto, R.string.viewer_ai_made, it.signer) },
    ai.editedWithAi?.let { AiRow(com.subhashh.lumen.ui.editor.EditorIcons.Auto, R.string.viewer_ai_edited, it.signer) },
    ai.editedOther?.let { AiRow(LumenIcons.Edit, R.string.viewer_ai_other_edits, it.signer) },
)

/** Lumen style: "How this was made", then a line for each kind of change and who said so. */
@Composable
private fun AiGroup(ai: com.subhashh.lumen.data.AiInfo, colors: SheetColors) {
    Title(com.subhashh.lumen.ui.editor.EditorIcons.Auto, stringResource(R.string.viewer_how_made), colors)
    if (ai.credentials) {
        Spacer(Modifier.height(2.dp))
        Line(stringResource(R.string.viewer_content_credentials), colors, secondary = true)
    }
    for (row in aiRows(ai)) {
        Spacer(Modifier.height(10.dp))
        Line(stringResource(row.title), colors)
        row.signer?.let { Line(stringResource(R.string.viewer_info_by, it), colors, secondary = true) }
    }
}
