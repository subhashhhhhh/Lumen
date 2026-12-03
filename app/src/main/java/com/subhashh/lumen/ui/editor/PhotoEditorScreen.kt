package com.subhashh.lumen.ui.editor

import com.subhashh.lumen.ui.components.glass
import androidx.compose.material3.MaterialTheme
import com.subhashh.lumen.ui.theme.Lumen
import com.subhashh.lumen.ui.components.isWideWindow
import android.graphics.Bitmap
import com.subhashh.lumen.ui.components.Spinner
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import com.subhashh.lumen.data.edit.EditOriginals
import com.subhashh.lumen.data.edit.EditHistory
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import android.view.ViewConfiguration
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.subhashh.lumen.data.edit.picks
import com.subhashh.lumen.data.edit.picksSubjects
import com.subhashh.lumen.data.edit.withPicks
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.viewinterop.AndroidView
import com.subhashh.lumen.data.edit.gl.Affine
import com.subhashh.lumen.data.edit.gl.EditProgram
import com.subhashh.lumen.data.edit.gl.GlPreview
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subhashh.lumen.R
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.edit.Adjustment
import com.subhashh.lumen.data.edit.MixerChannel
import com.subhashh.lumen.data.edit.EditColor
import com.subhashh.lumen.data.edit.CurveChannel
import com.subhashh.lumen.data.edit.ColorBand
import com.subhashh.lumen.data.edit.AutoLight
import com.subhashh.lumen.data.edit.SmartAuto
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.combinedClickable
import com.subhashh.lumen.data.edit.EditRecipes
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import com.subhashh.lumen.data.edit.EditHistogram
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.conflate
import com.subhashh.lumen.data.LumenPrefs
import com.subhashh.lumen.data.edit.AdjustGroup
import com.subhashh.lumen.data.edit.CropHandle
import com.subhashh.lumen.data.edit.CropRect
import com.subhashh.lumen.data.edit.CropShape
import com.subhashh.lumen.data.edit.PhotoEdit
import com.subhashh.lumen.data.edit.PhotoEditRenderer
import com.subhashh.lumen.data.edit.PhotoEditSaver
import com.subhashh.lumen.data.edit.PhotoFilter
import com.subhashh.lumen.ui.components.pressable
import com.subhashh.lumen.ui.icons.LumenIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt


/**
 * The photo editor: crop, turn, flip and straighten; exposure, colour and vignette sliders; and
 * one-tap filters. Nothing is written until Save, which makes a new photo beside the original or,
 * for JPEG, PNG and WebP, replaces it. A photo saved over before opens from its kept original
 * with the edit as it was left, and can go back to the original (Revert). Undo and redo step
 * through the changes; holding the photo shows the original.
 */
@Composable
fun PhotoEditorScreen(
    item: MediaItem,
    /** Runs the action once Android has let Lumen change this file. */
    withWriteAccess: (List<MediaItem>, () -> Unit) -> Unit,
    onDone: (message: String) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Kept when Android recreates the screen (dark mode switched, font size or language changed).
    var edit by rememberSaveable(stateSaver = PhotoEditStateSaver) { mutableStateOf(PhotoEdit()) }
    // Set once the photo's saved edit (if any) was taken up; a recreated screen keeps its own.
    var started by rememberSaveable { mutableStateOf(false) }
    var history by remember { mutableStateOf(EditHistory.start(edit)) }
    var tool by rememberSaveable { mutableStateOf(EditorTool.Crop) }
    var shape by rememberSaveable { mutableStateOf(CropShape.Free) }
    // Portrait or landscape for the shapes that have a ratio; null: the photo's own way round.
    var orientation by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var adjusting by rememberSaveable { mutableStateOf(Adjustment.Exposure) }
    var mixing by rememberSaveable { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }
    var band by rememberSaveable { mutableStateOf(ColorBand.Red) }
    var mixerChannel by rememberSaveable { mutableStateOf(MixerChannel.Hue) }
    var curveChannel by rememberSaveable { mutableStateOf(CurveChannel.Rgb) }
    /** The mask open under Masks, and whether its feather (not a slider) is pointed at. */
    var mask by rememberSaveable { mutableStateOf<Int?>(null) }
    var feathering by rememberSaveable { mutableStateOf(false) }
    /** Bumped to show the open mask in red for a moment (just added or opened). */
    var maskFlash by remember { mutableStateOf(0) }
    var choices by remember { mutableStateOf<List<EditorChoice>?>(null) }
    var saving by remember { mutableStateOf(false) }
    /** Smart Auto's download, 0 to 1, while it runs. */
    var autoDownload by remember { mutableStateOf<Float?>(null) }

    /** Where editing starts: the kept original and its saved edit, or the photo as it is. */
    val opening by produceState<EditOriginals.Opening?>(null, item) {
        value = withContext(Dispatchers.IO) {
            runCatching { EditOriginals.opening(context, item) }.getOrNull()
                ?: EditOriginals.Opening(item, PhotoEdit(), hasOriginal = false)
        }
    }
    LaunchedEffect(opening) {
        val start = opening ?: return@LaunchedEffect
        if (!started) {
            edit = start.edit
            started = true
        }
        history = EditHistory.start(edit)
    }
    /** The edit as opened: nothing to save until it changes. */
    val baseline = opening?.edit ?: PhotoEdit()
    val changed = edit != baseline
    /** Every change goes through here, for undo; [continuous]: part of a drag. */
    val change = { next: PhotoEdit, continuous: Boolean ->
        history = history.record(next, android.os.SystemClock.uptimeMillis(), continuous)
        edit = next
    }

    /** Null while loading; a failed load closes the editor. */
    val preview by produceState<Bitmap?>(null, opening?.source) {
        val source = opening?.source ?: return@produceState
        value = runCatching { PhotoEditSaver.decode(context, source, PreviewSide) }.getOrNull()
        if (value == null) onDone(context.getString(R.string.editor_open_failed))
    }

    /**
     * The photo's model masks (Cutout's subjects, the sky), made from the preview once a mask needs
     * them (a model added later is made then, the others kept); the saved file uses the same ones,
     * so it matches what was shown.
     */
    var aiMasks by remember { mutableStateOf<com.subhashh.lumen.data.edit.AiMasks?>(null) }
    val needsSubjects = edit.masks.any { it.usesSubjects }
    val needsSky = edit.masks.any { it.usesSky }
    var skyDownload by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(preview, needsSubjects, needsSky, skyDownload) {
        val bitmap = preview ?: return@LaunchedEffect
        if (skyDownload != null || com.subhashh.lumen.data.edit.EditAiMasks.complete(aiMasks, edit)) return@LaunchedEffect
        com.subhashh.lumen.data.edit.EditAiMasks.of(context, bitmap, edit, aiMasks)?.let { aiMasks = it }
    }
    DisposableEffect(Unit) {
        onDispose { kotlinx.coroutines.CoroutineScope(Dispatchers.Default).launch { com.subhashh.lumen.data.edit.SkyModel.release() } }
    }
    /** Text: the one chosen on the photo, the one being typed, and the look new ones start with. */
    var selectedText by remember { mutableStateOf<Int?>(null) }
    var typing by remember { mutableStateOf<TextTyping?>(null) }
    var lastTextLook by remember { mutableStateOf(com.subhashh.lumen.data.edit.TextOverlay("")) }
    /** Redact's faces and text, found the first time Redact opens. */
    var redactFound by remember { mutableStateOf<RedactFound?>(null) }
    var faceFill by remember { mutableStateOf(com.subhashh.lumen.data.edit.Redaction.Fill.Pixelate) }
    var redactStrength by remember { mutableStateOf(com.subhashh.lumen.data.edit.Redaction.DefaultStrength) }
    LaunchedEffect(tool == EditorTool.Redact, opening) {
        val start = opening ?: return@LaunchedEffect
        if (tool != EditorTool.Redact || redactFound != null) return@LaunchedEffect
        redactFound = runCatching { RedactFound.of(context, item, start.source, start.hasOriginal) }.getOrDefault(RedactFound.None)
    }

    /** The photo's brightness, for Auto and behind the curves. */
    val histogram by produceState<IntArray?>(null, preview) {
        val bitmap = preview ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            AutoLight.histogram(pixels)
        }
    }

    /** A small copy of the photo, for the histogram of the edit as it stands. */
    val histogramSample by produceState<EditHistogram.Sample?>(null, preview) {
        val bitmap = preview ?: return@produceState
        value = withContext(Dispatchers.Default) { EditHistogram.sample(bitmap) }
    }
    /** The histogram of the photo with the edit: follows a drag, the newest edit each time. */
    var editedHistogram by remember { mutableStateOf<IntArray?>(null) }
    val currentEditForHistogram by rememberUpdatedState(edit)
    LaunchedEffect(histogramSample) {
        val sample = histogramSample ?: return@LaunchedEffect
        snapshotFlow { currentEditForHistogram }.conflate().collect { now ->
            editedHistogram = withContext(Dispatchers.Default) { EditHistogram.of(sample, now) }
        }
    }

    /** Saved presets, and whether an edit has been copied (Paste Edit). */
    var presets by remember { mutableStateOf<List<EditRecipes.Preset>>(emptyList()) }
    var copied by remember { mutableStateOf<PhotoEdit?>(null) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            presets = EditRecipes.presets(context)
            copied = EditRecipes.copied(context)
        }
    }
    /** Save Preset's name dialog: the suggested name while open. */
    var namingPreset by remember { mutableStateOf<String?>(null) }

    /** Smart Auto's slider values for this photo: worked out on the first tap, then kept. */
    var autoSliders by remember { mutableStateOf<Map<Adjustment, Float>?>(null) }
    var autoWorking by remember { mutableStateOf(false) }

    val leave = {
        if (!changed) {
            onCancel()
        } else {
            choices = listOf(
                EditorChoice(context.getString(R.string.editor_discard), Color(0xFFFF453A)) { onCancel() },
                EditorChoice(context.getString(R.string.editor_keep_editing)) { choices = null },
            )
        }
    }
    BackHandler {
        when {
            saving -> Unit
            choices != null -> choices = null
            else -> leave()
        }
    }

    val save = { replace: Boolean ->
        choices = null
        saving = true
        scope.launch {
            val start = opening ?: EditOriginals.Opening(item, PhotoEdit(), hasOriginal = false)
            val ok = if (replace) PhotoEditSaver.replace(context, item, edit, start, aiMasks) else PhotoEditSaver.saveCopy(context, item, edit, start.source, aiMasks)
            saving = false
            if (ok) {
                onDone(context.getString(if (replace) R.string.editor_saved else R.string.editor_saved_copy))
            } else {
                // Still open, with the edit intact, to try the other way or again.
                android.widget.Toast.makeText(context, R.string.editor_save_failed, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        Unit
    }
    val revert = {
        choices = listOf(
            EditorChoice(context.getString(R.string.editor_revert_to_original), Color(0xFFFF453A)) {
                choices = null
                withWriteAccess(listOf(item)) {
                    saving = true
                    scope.launch {
                        val ok = PhotoEditSaver.revert(context, item)
                        saving = false
                        if (ok) onDone(context.getString(R.string.editor_reverted))
                        else android.widget.Toast.makeText(context, R.string.editor_revert_failed, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            },
            EditorChoice(context.getString(R.string.common_cancel), Color.White.copy(alpha = 0.7f)) { choices = null },
        )
    }
    val askSave = {
        // Redacted photos are saved as copies only (Replace would keep the original for Revert).
        if (PhotoEditSaver.canReplace(item) && !edit.isRedacted) {
            choices = listOf(
                EditorChoice(context.getString(R.string.editor_save_copy)) { save(false) },
                EditorChoice(context.getString(R.string.editor_replace_original)) {
                    choices = null
                    withWriteAccess(listOf(item)) { save(true) }
                },
                EditorChoice(context.getString(R.string.common_cancel), Color.White.copy(alpha = 0.7f)) { choices = null },
            )
        } else {
            save(false)
        }
    }

    Box(Modifier.fillMaxSize().background(if (Lumen.material) MaterialTheme.colorScheme.surface else Color.Black)) {
        val bitmap = preview
        val start = opening
        if (bitmap == null || start == null) {
            Spinner(Modifier.align(Alignment.Center), color = Color.White)
            return@Box
        }
        val frame = edit.frameSize(bitmap.width.toFloat(), bitmap.height.toFloat())
        val hasOriginal = start.hasOriginal
        val ui = EditorUi(
            bitmap = bitmap,
            edit = edit,
            tool = tool,
            adjusting = adjusting,
            mixing = mixing && tool == EditorTool.Colour,
            band = band,
            mixerChannel = mixerChannel,
            curveChannel = curveChannel,
            shape = shape,
            aspect = shape.aspect(frame.first, frame.second, orientation ?: (frame.second > frame.first)),
            tall = orientation ?: (frame.second > frame.first),
            histogram = editedHistogram ?: histogram,
            changed = changed,
            canUndo = history.canUndo,
            canRedo = history.canRedo,
            // A photo with a kept original offers Revert (saved at once, after asking); others
            // Reset, which only clears the sliders.
            resetLabel = when {
                hasOriginal -> stringResource(R.string.editor_revert)
                !edit.isUnchanged -> stringResource(R.string.editor_reset)
                else -> null
            },
            comparing = comparing,
            mask = mask?.takeIf { it < edit.masks.size },
            feathering = feathering,
            onMask = {
                mask = it
                feathering = false
                if (it != null) maskFlash++
            },
            onFeathering = {
                feathering = true
                mixing = false
            },
            onAddMask = add@{ area ->
                val subjects = area is com.subhashh.lumen.data.edit.MaskArea.Subject || area is com.subhashh.lumen.data.edit.MaskArea.Background
                if (subjects && !com.subhashh.lumen.ai.Cutout.available(context)) {
                    android.widget.Toast.makeText(context, R.string.editor_mask_needs_cutout, android.widget.Toast.LENGTH_LONG).show()
                    return@add
                }
                if (edit.masks.size >= com.subhashh.lumen.data.edit.EditMask.Max) return@add
                if (area == com.subhashh.lumen.data.edit.MaskArea.Sky && !com.subhashh.lumen.data.edit.SkyModel.installed(context)) {
                    if (skyDownload != null) return@add
                    choices = listOf(
                        EditorChoice(context.getString(R.string.editor_sky_download)) {
                            choices = null
                            skyDownload = 0f
                            scope.launch {
                                val mirror = if (LumenPrefs(context).modelMirror) "https://hf-mirror.com" else null
                                val got = runCatching { com.subhashh.lumen.data.edit.SkyModel.download(context, mirror) { skyDownload = it } }
                                got.exceptionOrNull()?.let { android.util.Log.w("LumenSky", "Download failed", it) }
                                skyDownload = null
                                if (got.isSuccess) {
                                    // Added now; the mask is made by the effect above.
                                    val index = edit.masks.size
                                    if (index < com.subhashh.lumen.data.edit.EditMask.Max) {
                                        change(edit.copy(masks = edit.masks + com.subhashh.lumen.data.edit.EditMask(area)), false)
                                        mask = index
                                        feathering = false
                                        if (adjusting !in com.subhashh.lumen.data.edit.MaskAdjustments) adjusting = Adjustment.Exposure
                                        maskFlash++
                                    }
                                } else {
                                    android.widget.Toast.makeText(context, R.string.editor_sky_failed, android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        EditorChoice(context.getString(R.string.common_not_now), Color.White.copy(alpha = 0.7f)) { choices = null },
                    )
                    return@add
                }
                val index = edit.masks.size
                change(edit.copy(masks = edit.masks + com.subhashh.lumen.data.edit.EditMask(area)), false)
                mask = index
                feathering = false
                if (adjusting !in com.subhashh.lumen.data.edit.MaskAdjustments) adjusting = Adjustment.Exposure
                maskFlash++
            },
            redactFound = redactFound,
            faceFill = faceFill,
            onFaceFill = { faceFill = it },
            redactStrength = redactStrength,
            onRedactStrength = { redactStrength = it },
            selectedText = selectedText,
            onSelectText = { selectedText = it },
            onAddText = { font: com.subhashh.lumen.data.edit.TextFont? ->
                // In the middle, or a step lower for each text already there.
                val taken = edit.texts.count { kotlin.math.abs(it.x - 0.5f) < 0.05f }
                val y = (0.5f + 0.12f * taken).let { if (it > 0.9f) 0.5f else it }
                typing = TextTyping(null, lastTextLook.copy(text = "", font = font ?: lastTextLook.font, x = 0.5f, y = y, size = com.subhashh.lumen.data.edit.TextOverlay.DefaultSize, rotation = 0f))
            },
            onEditText = { index -> edit.texts.getOrNull(index)?.let { typing = TextTyping(index, it) } },
            change = change,
            onTool = { picked ->
                tool = picked
                mixing = false
                feathering = false
                picked.adjustments.firstOrNull()?.let { if (adjusting !in picked.adjustments) adjusting = it }
            },
            onAdjusting = {
                adjusting = it
                mixing = false
                feathering = false
            },
            onMixing = { mixing = true },
            onBand = { band = it },
            onMixerChannel = { mixerChannel = it },
            onCurveChannel = { curveChannel = it },
            onShape = { picked ->
                shape = picked
                picked.aspect(frame.first, frame.second, orientation ?: (frame.second > frame.first))?.let { change(edit.copy(crop = CropRect.centered(it)), false) }
            },
            onTall = { tall ->
                orientation = tall
                shape.aspect(frame.first, frame.second, tall)?.let { change(edit.copy(crop = CropRect.centered(it)), false) }
            },
            onCrop = { change(edit.copy(crop = it), true) },
            onAuto = histogram?.let { h ->
                {
                    // Without the model: the rules (AutoLight) set the Light sliders.
                    val byRules = {
                        val auto = AutoLight.of(h)
                        var next = edit
                        for (adjustment in AdjustGroup.Light.adjustments) next = next.with(adjustment, auto[adjustment] ?: 0f)
                        change(next, false)
                    }
                    // With it: HDRNet retouches the photo, and the Light and Colour sliders are
                    // set to come as close to that as they can, for the person to adjust.
                    val smart: () -> Unit = smart@{
                        if (autoWorking) return@smart
                        val bitmap = preview ?: return@smart
                        autoWorking = true
                        scope.launch {
                            val sliders = autoSliders ?: withContext(Dispatchers.Default) {
                                val weights = SmartAuto.weights(context)
                                weights?.let { w -> runCatching { SmartAuto.sliders(w, bitmap) }.onFailure { android.util.Log.w("SmartAuto", "No sliders", it) }.getOrNull() }
                            }
                            autoWorking = false
                            if (sliders == null) {
                                byRules()
                            } else {
                                autoSliders = sliders
                                var next = edit
                                for (adjustment in SmartAuto.Sliders) next = next.with(adjustment, sliders[adjustment] ?: 0f)
                                change(next, false)
                            }
                        }
                    }
                    val prefs = LumenPrefs(context)
                    when {
                        SmartAuto.installed(context) -> smart()
                        System.currentTimeMillis() - prefs.smartAutoDeclinedAt < AskAgainMs -> byRules()
                        else -> choices = listOf(
                            EditorChoice(context.getString(R.string.editor_smart_auto_download)) {
                                choices = null
                                autoDownload = 0f
                                scope.launch {
                                    val mirror = if (prefs.modelMirror) "https://hf-mirror.com" else null
                                    val got = runCatching { SmartAuto.download(context, mirror) { autoDownload = it } }
                                    got.exceptionOrNull()?.let { android.util.Log.w("SmartAuto", "Download failed", it) }
                                    autoDownload = null
                                    if (got.isSuccess) {
                                        smart()
                                    } else {
                                        android.widget.Toast.makeText(context, R.string.editor_smart_auto_failed, android.widget.Toast.LENGTH_SHORT).show()
                                        byRules()
                                    }
                                }
                            },
                            EditorChoice(context.getString(R.string.common_not_now), Color.White.copy(alpha = 0.7f)) {
                                choices = null
                                prefs.smartAutoDeclinedAt = System.currentTimeMillis()
                                byRules()
                            },
                        )
                    }
                }
            },
            onUndo = {
                history = history.undo()
                edit = history.current
            },
            onRedo = {
                history = history.redo()
                edit = history.current
            },
            onCancel = leave,
            onSave = askSave,
            onReset = if (hasOriginal) revert else {
                {
                    change(PhotoEdit(), false)
                    shape = CropShape.Free
                }
            },
            onCompare = { comparing = it },
        )
        val looks = EditorLooks(
            presets = presets,
            onSavePreset = { namingPreset = EditRecipes.freeName(presets, context.getString(R.string.editor_preset)) },
            onPresetMenu = { preset ->
                choices = listOf(
                    EditorChoice(context.getString(R.string.editor_delete_preset), Color(0xFFFF453A)) {
                        choices = null
                        presets = presets - preset
                        val kept = presets
                        scope.launch(Dispatchers.IO) { EditRecipes.savePresets(context, kept) }
                    },
                    EditorChoice(context.getString(R.string.common_cancel), Color.White.copy(alpha = 0.7f)) { choices = null },
                )
            },
            onCopy = {
                EditRecipes.copy(context, edit)
                copied = edit.colorsOnly()
                android.widget.Toast.makeText(context, R.string.editor_edit_copied, android.widget.Toast.LENGTH_SHORT).show()
            },
            onPaste = copied?.let { colors -> { change(edit.withColorsOf(colors), false) } },
        )
        val photo: @Composable (Modifier) -> Unit = { modifier ->
            EditPreview(
                bitmap = bitmap,
                edit = edit,
                cropping = tool == EditorTool.Crop,
                aspect = ui.aspect,
                onCrop = ui.onCrop,
                forceOriginal = comparing,
                modifier = modifier,
                openMask = if (tool == EditorTool.Masks) ui.mask else null,
                maskFlash = maskFlash,
                aiMasks = aiMasks,
                onMaskArea = { index, area ->
                    edit.masks.getOrNull(index)?.let { m ->
                        change(edit.copy(masks = edit.masks.toMutableList().also { it[index] = m.copy(area = area) }), true)
                    }
                },
                // A tap with a Subject or Background mask open: adds the subject there, or takes it
                // out if it's already in; the mask shows in red for a moment either way.
                onMaskPick = pick@{ index, x, y ->
                    val m = edit.masks.getOrNull(index) ?: return@pick
                    val ai = aiMasks ?: return@pick
                    val subject = ai.subjectAt(x, y)
                    if (subject == 0) return@pick
                    val picked = m.area.picks.chunked(2).filter { it.size == 2 }
                    val others = picked.filter { ai.subjectAt(it[0], it[1]) != subject }
                    val next = if (others.size < picked.size) others else (picked + listOf(listOf(x, y))).take(com.subhashh.lumen.data.edit.EditMask.MaxPicks)
                    change(edit.copy(masks = edit.masks.toMutableList().also { it[index] = m.copy(area = m.area.withPicks(next.flatten())) }), false)
                    maskFlash++
                },
                redactFound = if (tool == EditorTool.Redact) redactFound ?: RedactFound.None else null,
                onRedactTap = { x, y ->
                    val found = redactFound ?: RedactFound.None
                    redactionAt(edit, found, x, y)?.let { change(toggled(edit, it, faceFill, redactStrength), false) }
                },
                onRedactBox = { box -> change(edit.copy(redactions = (edit.redactions + box.copy(fill = faceFill, strength = redactStrength)).take(com.subhashh.lumen.data.edit.Redaction.Max)), false) },
                textTool = tool == EditorTool.Text,
                selectedText = if (tool == EditorTool.Text) selectedText else null,
                hiddenText = typing?.index,
                onSelectText = { selectedText = it },
                onEditText = { index -> edit.texts.getOrNull(index)?.let { typing = TextTyping(index, it) } },
                onTextMoved = { index, moved ->
                    if (index in edit.texts.indices) change(edit.copy(texts = edit.texts.toMutableList().also { it[index] = moved }), true)
                },
            )
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalEditorLooks provides looks) {
            when {
                isWideWindow() && Lumen.material -> WideMaterialEditor(ui, photo)
                isWideWindow() -> WideGlassEditor(ui, photo)
                Lumen.material -> PhoneMaterialEditor(ui, photo)
                else -> PhoneGlassEditor(ui, photo)
            }
        }
        com.subhashh.lumen.ui.components.RenameDialog(
            currentName = namingPreset,
            onRename = { name ->
                namingPreset = null
                presets = presets + EditRecipes.Preset(name.trim(), edit.colorsOnly())
                val kept = presets
                scope.launch(Dispatchers.IO) { EditRecipes.savePresets(context, kept) }
            },
            onDismiss = { namingPreset = null },
            title = stringResource(R.string.editor_save_preset),
            confirm = stringResource(R.string.common_save),
            keepExtension = false,
            acceptUnchanged = true,
        )
        typing?.let { now ->
            TextEntry(now) { typed ->
                typing = null
                val index = now.index
                if (typed.text.isNotBlank()) lastTextLook = typed
                when {
                    typed.text.isBlank() -> if (index != null && index in edit.texts.indices) {
                        change(edit.copy(texts = edit.texts.filterIndexed { i, _ -> i != index }), false)
                        selectedText = null
                    }
                    index == null -> if (edit.texts.size < com.subhashh.lumen.data.edit.TextOverlay.Max) {
                        selectedText = edit.texts.size
                        change(edit.copy(texts = edit.texts + typed), false)
                    }
                    index in edit.texts.indices -> if (typed != edit.texts[index]) {
                        change(edit.copy(texts = edit.texts.toMutableList().also { it[index] = typed }), false)
                    }
                }
            }
        }
        EditorChoices(choices, onDismiss = { choices = null })
        if (saving) EditorBusy(stringResource(R.string.editor_saving))
        autoDownload?.let { EditorBusy(stringResource(R.string.editor_smart_auto_downloading), progress = it) }
        skyDownload?.let { EditorBusy(stringResource(R.string.editor_sky_downloading), progress = it) }
    }
}

/**
 * The photo as it will be saved. While [cropping] it shows the whole frame instead, with the crop
 * box over it: drag a corner or a side to resize the box, or its middle to move it.
 */
@Composable
private fun EditPreview(
    bitmap: Bitmap,
    edit: PhotoEdit,
    cropping: Boolean,
    aspect: Float?,
    onCrop: (CropRect) -> Unit,
    /** A compare button is held: show the original. */
    forceOriginal: Boolean = false,
    modifier: Modifier = Modifier,
    /** The mask being edited under Masks (an index into the edit's masks): its handles are shown. */
    openMask: Int? = null,
    /** Changes to show the open mask in red for a moment. */
    maskFlash: Int = 0,
    aiMasks: com.subhashh.lumen.data.edit.AiMasks? = null,
    /** A radial or linear mask's handles were dragged: its new area. */
    onMaskArea: (Int, com.subhashh.lumen.data.edit.MaskArea) -> Unit = { _, _ -> },
    /** A tap on the photo with a Subject or Background mask open (that mask, upright photo fractions). */
    onMaskPick: (Int, Float, Float) -> Unit = { _, _, _ -> },
    /** Redact is open: what it found (outlined, tappable); a drag draws a box. Null otherwise. */
    redactFound: RedactFound? = null,
    /** A tap under Redact, at the upright photo's fractions. */
    onRedactTap: (Float, Float) -> Unit = { _, _ -> },
    onRedactBox: (com.subhashh.lumen.data.edit.Redaction) -> Unit = {},
    /** Text is open: a tap chooses a text (or edits the chosen one); a drag moves it, two fingers size and turn it. */
    textTool: Boolean = false,
    selectedText: Int? = null,
    /** Being typed: left out of the preview. */
    hiddenText: Int? = null,
    onSelectText: (Int?) -> Unit = {},
    onEditText: (Int) -> Unit = {},
    onTextMoved: (Int, com.subhashh.lumen.data.edit.TextOverlay) -> Unit = { _, _ -> },
) {
    // Holding the photo (outside Crop) shows the original until the finger lifts.
    var comparing by remember { mutableStateOf(false) }
    if (cropping && comparing) comparing = false
    val showOriginal = comparing || (forceOriginal && !cropping)
    val shown = if (showOriginal) PhotoEdit() else edit
    val paint = remember(shown.adjustments, shown.filter) { PhotoEditRenderer.paint(shown) }
    val colors = remember(shown) { EditColor.params(shown) }
    // The photo is drawn on the GPU behind the crop box; on the CPU if that can't start.
    val gpu = remember(bitmap) { GlPreview(bitmap) }
    DisposableEffect(gpu) { onDispose { gpu.release() } }
    val gpuFailed by gpu.failed.collectAsState()
    LaunchedEffect(gpu, aiMasks) { gpu.setAiMasks(aiMasks) }
    // Redactions are covered in the picture itself, as the save does; the original shows when comparing.
    val redactions = if (showOriginal) emptyList() else edit.redactions
    var covered by remember(bitmap) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(gpu, redactions) {
        val next = if (redactions.isEmpty()) null else withContext(Dispatchers.Default) {
            runCatching { PhotoEditRenderer.redacted(bitmap, redactions) }.getOrNull()
        }
        covered = next
        gpu.setPicture(next)
    }
    val currentRedactFound by rememberUpdatedState(redactFound)
    val currentTextTool by rememberUpdatedState(textTool)
    val currentSelectedText by rememberUpdatedState(selectedText)
    val currentOnSelectText by rememberUpdatedState(onSelectText)
    val currentOnEditText by rememberUpdatedState(onEditText)
    val currentOnTextMoved by rememberUpdatedState(onTextMoved)
    val context = LocalContext.current
    /** The saved picture's place on the screen, as last drawn (Text's gestures read it). */
    val outOnScreen = remember { arrayOfNulls<Rect>(1) }
    /** The centre lines a dragged text has snapped to: across, down. */
    var textGuides by remember { mutableStateOf(false to false) }
    val currentOnRedactTap by rememberUpdatedState(onRedactTap)
    val currentOnRedactBox by rememberUpdatedState(onRedactBox)
    /** A box being drawn under Redact: its corners on the screen. */
    var drawing by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    // The open mask in red: while its handles are dragged, and for a moment after it's opened.
    var placing by remember { mutableStateOf(false) }
    var flashing by remember { mutableStateOf(false) }
    LaunchedEffect(maskFlash) {
        if (maskFlash == 0) return@LaunchedEffect
        flashing = true
        kotlinx.coroutines.delay(MaskFlashMs)
        flashing = false
    }
    val currentOpenMask by rememberUpdatedState(openMask)
    val currentOnMaskArea by rememberUpdatedState(onMaskArea)
    val currentOnMaskPick by rememberUpdatedState(onMaskPick)
    // Upright photo fractions to the screen, as last drawn (the handles' gestures read it).
    val photoToScreen = remember { arrayOfNulls<Affine>(1) }
    val currentEdit by rememberUpdatedState(edit)
    val currentAspect by rememberUpdatedState(aspect)
    val currentOnCrop by rememberUpdatedState(onCrop)
    var dragging by remember { mutableStateOf(false) }
    // Pinched or double-tapped in (outside Crop): how much, and where the photo's centre has moved.
    var zoom by remember(bitmap) { mutableStateOf(EditorZoom()) }
    LaunchedEffect(cropping) { if (cropping) zoom = EditorZoom() }
    var lastTap by remember { mutableStateOf(0L) }
    // Fit's fill, made from a small copy of the edited photo (as the saved file's is); the last one
    // stays up while the next is made.
    val fit = if (cropping) null else shown.padding
    var backdrop by remember(bitmap) { mutableStateOf<com.subhashh.lumen.data.edit.PaddingBackdrop?>(null) }
    LaunchedEffect(bitmap, if (fit != null) shown else null) {
        if (fit == null) return@LaunchedEffect
        backdrop = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { com.subhashh.lumen.data.edit.PaddingBackdrop.of(bitmap, shown) }.getOrNull()
        }
    }

    // A corner or side of the crop box often sits at the screen's edge, where a drag is Android's
    // Back gesture: the editor would close instead of cropping. Those spots are taken out of it.
    val view = LocalView.current
    var placed by remember { mutableStateOf(Rect.Zero) }
    val reach = with(LocalDensity.current) { HandleReach.toPx() }
    val padding = with(LocalDensity.current) { PreviewPadding.toPx() }
    DisposableEffect(cropping, edit.crop, edit.straighten, edit.quarterTurns, placed) {
        if (cropping && !placed.isEmpty) {
            val box = cropBox(frameBox(placed.size, bitmap, edit, CropRect.Full, padding), edit.crop).translate(placed.topLeft)
            view.systemGestureExclusionRects = listOf(box.left, box.right).flatMap { x ->
                listOf(box.top, box.center.y, box.bottom).map { y ->
                    android.graphics.Rect((x - reach).toInt(), (y - reach).toInt(), (x + reach).toInt(), (y + reach).toInt())
                }
            }
        }
        onDispose { view.systemGestureExclusionRects = emptyList() }
    }

    Box(modifier) {
        if (!gpuFailed) {
            AndroidView(
                factory = { context ->
                    android.view.TextureView(context).apply {
                        isOpaque = false
                        surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(texture: android.graphics.SurfaceTexture, width: Int, height: Int) = gpu.attach(texture, width, height)
                            override fun onSurfaceTextureSizeChanged(texture: android.graphics.SurfaceTexture, width: Int, height: Int) = gpu.resize(width, height)
                            override fun onSurfaceTextureDestroyed(texture: android.graphics.SurfaceTexture): Boolean {
                                // Released by the preview once its GL surface is gone.
                                gpu.detach(texture)
                                return false
                            }
                            override fun onSurfaceTextureUpdated(texture: android.graphics.SurfaceTexture) = Unit
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Canvas(
            Modifier.fillMaxSize().onGloballyPositioned { placed = it.boundsInRoot() }
                .pointerInput(cropping) {
                    if (cropping) return@pointerInput
                    // A mouse: Ctrl + wheel zooms around the pointer; the wheel moves a zoomed photo.
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type != androidx.compose.ui.input.pointer.PointerEventType.Scroll) continue
                            val change = event.changes.firstOrNull() ?: continue
                            val keys = event.keyboardModifiers
                            val ctrl = keys.isCtrlPressed || keys.isMetaPressed
                            if (!ctrl && zoom.isFitted) continue
                            val canvas = Size(size.width.toFloat(), size.height.toFloat())
                            val fitted = fittedBoxes(canvas, bitmap, currentEdit, currentEdit.crop, PreviewPadding.toPx(), currentEdit.padding).second.size
                            val delta = change.scrollDelta
                            zoom = if (ctrl) {
                                zoom.step(change.position, kotlin.math.exp(-delta.y * 0.15f), Offset.Zero, fitted, canvas)
                            } else {
                                val step = 64.dp.toPx()
                                zoom.step(change.position, 1f, Offset(-delta.x * step, -delta.y * step), fitted, canvas)
                            }
                            change.consume()
                        }
                    }
                }
                .pointerInput(cropping) {
                    if (cropping) return@pointerInput
                    // Holding shows the original; two fingers zoom and move it, one finger moves it
                    // once zoomed in, and a double tap zooms in or back out.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // Text: a tap chooses a text, or edits the one already chosen; one finger
                        // moves it, two size and turn it (anywhere, once one is chosen).
                        val out = outOnScreen[0]
                        if (currentTextTool && out != null) {
                            down.consume()
                            val texts = currentEdit.texts
                            val hit = textAt(context, texts, down.position, out, 12.dp.toPx())
                            val wasChosen = hit != null && hit == currentSelectedText
                            if (hit != null) currentOnSelectText(hit)
                            val index = hit ?: currentSelectedText?.takeIf { it in texts.indices }
                            var moved = false
                            var travel = Offset.Zero
                            val snap = 8.dp.toPx()
                            // Where the text would be without snapping, so it can leave a centre line.
                            var free = index?.let { texts[it] }
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.none { it.pressed }) break
                                val fingers = event.changes.count { it.pressed }
                                val pan = event.calculatePan()
                                if (!moved) {
                                    travel += pan
                                    if (fingers > 1 || travel.getDistance() > viewConfiguration.touchSlop) moved = true
                                }
                                val start = free
                                // One finger moves only the text it went down on; two work anywhere.
                                if (moved && index != null && start != null && (hit != null || fingers > 1)) {
                                    val next = start.copy(
                                        x = (start.x + pan.x / out.width).coerceIn(-0.2f, 1.2f),
                                        y = (start.y + pan.y / out.height).coerceIn(-0.2f, 1.2f),
                                        size = (start.size * event.calculateZoom()).coerceIn(com.subhashh.lumen.data.edit.TextOverlay.MinSize, com.subhashh.lumen.data.edit.TextOverlay.MaxSize),
                                        rotation = (start.rotation + event.calculateRotation()) % 360f,
                                    )
                                    free = next
                                    val acrossX = kotlin.math.abs(next.x - 0.5f) * out.width < snap
                                    val acrossY = kotlin.math.abs(next.y - 0.5f) * out.height < snap
                                    val r = ((next.rotation % 90f) + 90f) % 90f
                                    val straight = r < 3f || r > 87f
                                    textGuides = acrossX to acrossY
                                    currentOnTextMoved(index, next.copy(
                                        x = if (acrossX) 0.5f else next.x,
                                        y = if (acrossY) 0.5f else next.y,
                                        rotation = if (straight) Math.round(next.rotation / 90f) * 90f else next.rotation,
                                    ))
                                    if (currentSelectedText != index) currentOnSelectText(index)
                                }
                                if (moved) event.changes.forEach { it.consume() }
                            }
                            textGuides = false to false
                            if (!moved) {
                                when {
                                    hit == null -> currentOnSelectText(null)
                                    wasChosen -> currentOnEditText(hit)
                                }
                            }
                            return@awaitEachGesture
                        }
                        // Redact: a tap covers or uncovers what's under it; a drag draws a box.
                        val redactToScreen = photoToScreen[0]
                        if (currentRedactFound != null && redactToScreen != null) {
                            down.consume()
                            val toPhoto = redactToScreen.inverted()
                            var end = down.position
                            var dragged = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                end = change.position
                                if (!dragged && (end - down.position).getDistance() > viewConfiguration.touchSlop) dragged = true
                                if (dragged) drawing = down.position to end
                                change.consume()
                            }
                            drawing = null
                            fun photo(o: Offset) = floatArrayOf(toPhoto.mapX(o.x.toDouble(), o.y.toDouble()).toFloat(), toPhoto.mapY(o.x.toDouble(), o.y.toDouble()).toFloat())
                            if (dragged) {
                                val a = photo(Offset(minOf(down.position.x, end.x), minOf(down.position.y, end.y)))
                                val b = photo(Offset(maxOf(down.position.x, end.x), minOf(down.position.y, end.y)))
                                val d = photo(Offset(minOf(down.position.x, end.x), maxOf(down.position.y, end.y)))
                                val big = kotlin.math.abs(end.x - down.position.x) > 8.dp.toPx() && kotlin.math.abs(end.y - down.position.y) > 8.dp.toPx()
                                if (big) currentOnRedactBox(com.subhashh.lumen.data.edit.Redaction(com.subhashh.lumen.data.edit.Redaction.Target.Area, a[0], a[1], b[0], b[1], d[0], d[1]))
                            } else {
                                val p = photo(down.position)
                                currentOnRedactTap(p[0], p[1])
                            }
                            return@awaitEachGesture
                        }
                        // On a mask's handle: drag it (and show the mask) instead.
                        val index = currentOpenMask
                        val toScreen = photoToScreen[0]
                        val grabbed = if (index != null && toScreen != null) {
                            currentEdit.masks.getOrNull(index)?.let { m ->
                                MaskHandles.grab(m.area, down.position, toScreen, bitmap.width, bitmap.height, HandleReach.toPx())
                            }
                        } else null
                        if (grabbed != null && index != null && toScreen != null) {
                            placing = true
                            down.consume()
                            val toPhoto = toScreen.inverted()
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                val area = currentEdit.masks.getOrNull(index)?.area ?: break
                                val moved = MaskHandles.drag(area, grabbed, change.position, change.previousPosition, toPhoto, bitmap.width, bitmap.height)
                                if (moved != area) currentOnMaskArea(index, moved)
                                change.consume()
                            }
                            placing = false
                            return@awaitEachGesture
                        }
                        // With a Subject or Background mask open, a tap picks subjects: no glimpse of the original.
                        val picking = currentOpenMask?.let { currentEdit.masks.getOrNull(it) }?.area?.picksSubjects == true
                        comparing = !picking
                        var moved = false
                        var travel = Offset.Zero
                        val canvas = Size(size.width.toFloat(), size.height.toFloat())
                        val fitted = fittedBoxes(canvas, bitmap, currentEdit, currentEdit.crop, PreviewPadding.toPx(), currentEdit.padding).second.size
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.none { it.pressed }) break
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (!moved) {
                                travel += panChange
                                if (event.changes.count { it.pressed } > 1 || (zoom.zoom > 1f && travel.getDistance() > viewConfiguration.touchSlop)) {
                                    moved = true
                                    comparing = false
                                }
                            }
                            if (moved) {
                                zoom = zoom.step(event.calculateCentroid(useCurrent = true), zoomChange, panChange, fitted, canvas)
                                event.changes.forEach { it.consume() }
                            }
                        }
                        comparing = false
                        val up = android.os.SystemClock.uptimeMillis()
                        val pickAt = photoToScreen[0]
                        if (!moved && picking && pickAt != null && up - down.uptimeMillis < ViewConfiguration.getTapTimeout() * 2) {
                            val toPhoto = pickAt.inverted()
                            val x = toPhoto.mapX(down.position.x.toDouble(), down.position.y.toDouble()).toFloat()
                            val y = toPhoto.mapY(down.position.x.toDouble(), down.position.y.toDouble()).toFloat()
                            currentOpenMask?.let { if (x in 0f..1f && y in 0f..1f) currentOnMaskPick(it, x, y) }
                        } else if (!moved && up - down.uptimeMillis < ViewConfiguration.getTapTimeout() * 2) {
                            if (up - lastTap < ViewConfiguration.getDoubleTapTimeout()) {
                                lastTap = 0L
                                zoom = zoom.doubleTap(down.position, fitted, canvas)
                            } else {
                                lastTap = up
                            }
                        }
                    }
                }
                .pointerInput(bitmap, cropping) {
                if (!cropping) return@pointerInput
                var handle: CropHandle? = null
                detectDragGestures(
                    onDragStart = { at ->
                        val box = frameBox(Size(size.width.toFloat(), size.height.toFloat()), bitmap, currentEdit, CropRect.Full, PreviewPadding.toPx())
                        handle = handleAt(at, cropBox(box, currentEdit.crop), HandleReach.toPx())
                        dragging = handle != null
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { change, drag ->
                    val grabbed = handle ?: return@detectDragGestures
                    change.consume()
                    val box = frameBox(Size(size.width.toFloat(), size.height.toFloat()), bitmap, currentEdit, CropRect.Full, PreviewPadding.toPx())
                    currentOnCrop(currentEdit.crop.dragged(grabbed, drag.x / box.width, drag.y / box.height, currentAspect))
                }
            },
        ) {
            val region = if (cropping) CropRect.Full else shown.crop
            val (fittedCanvas, fitted) = fittedBoxes(size, bitmap, shown, region, PreviewPadding.toPx(), fit)
            // Zoomed about the view's middle, where both boxes are centred.
            fun zoomed(rect: Rect): Rect = if (zoom.isFitted) rect else {
                val centre = Offset(size.width / 2f, size.height / 2f) + zoom.pan
                val half = Size(rect.width * zoom.zoom / 2f, rect.height * zoom.zoom / 2f)
                Rect(centre.x - half.width, centre.y - half.height, centre.x + half.width, centre.y + half.height)
            }
            val box = zoomed(fitted)
            val fill = backdrop
            if (fit != null && fill != null) {
                val canvasBox = zoomed(fittedCanvas)
                val radius = fit.cornerRadius(box.width, box.height)
                // Around the photo only: the GPU draws the photo itself, under this.
                val around = androidx.compose.ui.graphics.Path().apply {
                    fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                    addRect(canvasBox)
                    addRoundRect(androidx.compose.ui.geometry.RoundRect(box, androidx.compose.ui.geometry.CornerRadius(radius)))
                }
                clipPath(around) {
                    drawIntoCanvas { canvas ->
                        val native = canvas.nativeCanvas
                        native.save()
                        native.translate(canvasBox.left, canvasBox.top)
                        fill.paint(native, canvasBox.width, canvasBox.height, behind = false)
                        native.restore()
                    }
                }
            }
            if (gpuFailed) {
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    native.save()
                    native.translate(box.left, box.top)
                    PhotoEditRenderer.draw(native, covered ?: bitmap, shown, region, box.width, box.height, paint, finished = !cropping)
                    native.restore()
                }
            } else {
                gpu.show(
                    EditProgram.Frame.of(
                        shown, colors,
                        targetToSource = Affine.of(shown, bitmap.width.toDouble(), bitmap.height.toDouble(), region, box.width.toDouble(), box.height.toDouble())
                            .translated(box.left.toDouble(), box.top.toDouble())
                            .inverted(),
                        box = floatArrayOf(box.left, box.top, box.width, box.height),
                        imageDiag = kotlin.math.hypot(bitmap.width.toFloat(), bitmap.height.toFloat()),
                        finished = !cropping,
                        sourceToPhoto = Affine.Identity.scaled(1.0 / bitmap.width, 1.0 / bitmap.height),
                        photoShape = MaskHandles.shape(bitmap.width, bitmap.height),
                        showMask = if (!cropping && !showOriginal && (placing || flashing)) openMask ?: -1 else -1,
                    ),
                )
            }
            // The open mask's handles, over the photo.
            val toScreen = Affine.of(shown, bitmap.width.toDouble(), bitmap.height.toDouble(), region, box.width.toDouble(), box.height.toDouble())
                .translated(box.left.toDouble(), box.top.toDouble())
                .let { Affine.Identity.scaled(bitmap.width.toDouble(), bitmap.height.toDouble()).then(it) }
            photoToScreen[0] = toScreen
            val open = openMask?.takeIf { !cropping && !showOriginal }?.let { edit.masks.getOrNull(it) }
            if (open != null) clipRect(box.left, box.top, box.right, box.bottom) {
                with(MaskHandles) { drawHandles(open.area, toScreen, bitmap.width, bitmap.height) }
            }
            redactFound?.takeIf { !cropping && !showOriginal }?.let { found ->
                clipRect(box.left, box.top, box.right, box.bottom) {
                    drawRedactOutlines(found, edit, toScreen, drawing)
                }
            }
            // Text over the saved picture's place (Fit's canvas, or the photo).
            val out = if (fit != null) zoomed(fittedCanvas) else box
            outOnScreen[0] = if (cropping) null else out
            if (!cropping) drawTexts(context, shown.texts, out, hiddenText, if (showOriginal) null else selectedText, textGuides)
            if (cropping) drawCropBox(box, cropBox(box, edit.crop), grid = dragging)
        }
        if (showOriginal) {
            Text(
                stringResource(R.string.editor_compare_original),
                color = Color.White,
                fontSize = 13.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

/**
 * Fit's canvas and the photo in it, as big as fits in [size] inside [padding]; without a [fit],
 * the photo's box twice (see [frameBox]).
 */
private fun fittedBoxes(size: Size, bitmap: Bitmap, edit: PhotoEdit, region: CropRect, padding: Float, fit: com.subhashh.lumen.data.edit.Padding?): Pair<Rect, Rect> {
    if (fit == null) return frameBox(size, bitmap, edit, region, padding).let { it to it }
    val (frameWidth, frameHeight) = edit.frameSize(bitmap.width.toFloat(), bitmap.height.toFloat())
    val width = region.width * frameWidth
    val height = region.height * frameHeight
    // Laid out in whole units at a fixed size, so the margins match the saved file's shares.
    val k = 4096f / maxOf(width, height)
    val photoWidth = (width * k).roundToInt().coerceAtLeast(1)
    val photoHeight = (height * k).roundToInt().coerceAtLeast(1)
    val layout = fit.layout(photoWidth, photoHeight)
    val scale = min((size.width - 2 * padding) / layout.width, (size.height - 2 * padding) / layout.height)
    val left = (size.width - layout.width * scale) / 2f
    val top = (size.height - layout.height * scale) / 2f
    val canvas = Rect(left, top, left + layout.width * scale, top + layout.height * scale)
    val photoLeft = left + layout.left * scale
    val photoTop = top + layout.top * scale
    return canvas to Rect(photoLeft, photoTop, photoLeft + photoWidth * scale, photoTop + photoHeight * scale)
}

/** Where the [region] of the frame sits in a canvas of [size]: as big as fits inside [padding]. */
private fun frameBox(size: Size, bitmap: Bitmap, edit: PhotoEdit, region: CropRect, padding: Float): Rect {
    val (frameWidth, frameHeight) = edit.frameSize(bitmap.width.toFloat(), bitmap.height.toFloat())
    val width = region.width * frameWidth
    val height = region.height * frameHeight
    val scale = min((size.width - 2 * padding) / width, (size.height - 2 * padding) / height)
    val left = (size.width - width * scale) / 2f
    val top = (size.height - height * scale) / 2f
    return Rect(left, top, left + width * scale, top + height * scale)
}

private fun cropBox(frame: Rect, crop: CropRect) = Rect(
    frame.left + crop.left * frame.width,
    frame.top + crop.top * frame.height,
    frame.left + crop.right * frame.width,
    frame.top + crop.bottom * frame.height,
)

/** The part of the crop box under a touch at [at]: a corner first, then a side, then its inside. */
private fun handleAt(at: Offset, box: Rect, reach: Float): CropHandle? {
    val nearLeft = abs(at.x - box.left) <= reach
    val nearRight = abs(at.x - box.right) <= reach
    val nearTop = abs(at.y - box.top) <= reach
    val nearBottom = abs(at.y - box.bottom) <= reach
    val withinX = at.x in (box.left - reach)..(box.right + reach)
    val withinY = at.y in (box.top - reach)..(box.bottom + reach)
    return when {
        nearLeft && nearTop -> CropHandle.TopLeft
        nearRight && nearTop -> CropHandle.TopRight
        nearLeft && nearBottom -> CropHandle.BottomLeft
        nearRight && nearBottom -> CropHandle.BottomRight
        nearLeft && withinY -> CropHandle.Left
        nearRight && withinY -> CropHandle.Right
        nearTop && withinX -> CropHandle.Top
        nearBottom && withinX -> CropHandle.Bottom
        box.contains(at) -> CropHandle.Move
        else -> null
    }
}

/** Everything outside the box dimmed, a thin border, thick corners, and thirds lines while it moves. */
private fun DrawScope.drawCropBox(frame: Rect, box: Rect, grid: Boolean) {
    val dim = Color.Black.copy(alpha = 0.6f)
    drawRect(dim, Offset(frame.left, frame.top), Size(frame.width, box.top - frame.top))
    drawRect(dim, Offset(frame.left, box.bottom), Size(frame.width, frame.bottom - box.bottom))
    drawRect(dim, Offset(frame.left, box.top), Size(box.left - frame.left, box.height))
    drawRect(dim, Offset(box.right, box.top), Size(frame.right - box.right, box.height))
    if (grid) {
        val line = Color.White.copy(alpha = 0.5f)
        for (i in 1..2) {
            val x = box.left + box.width * i / 3f
            val y = box.top + box.height * i / 3f
            drawLine(line, Offset(x, box.top), Offset(x, box.bottom), 1.dp.toPx())
            drawLine(line, Offset(box.left, y), Offset(box.right, y), 1.dp.toPx())
        }
    }
    drawRect(Color.White, box.topLeft, box.size, style = Stroke(1.5.dp.toPx()))
    val arm = min(22.dp.toPx(), min(box.width, box.height) / 3f)
    val thick = 4.dp.toPx()
    for ((corner, dx, dy) in listOf(
        Triple(box.topLeft, 1f, 1f), Triple(box.topRight, -1f, 1f),
        Triple(box.bottomLeft, 1f, -1f), Triple(box.bottomRight, -1f, -1f),
    )) {
        drawLine(Color.White, corner, corner + Offset(arm * dx, 0f), thick, StrokeCap.Square)
        drawLine(Color.White, corner, corner + Offset(0f, arm * dy), thick, StrokeCap.Square)
    }
}

/** Turn and flip, the shapes, and the straighten slider. */
@Composable
internal fun CropPanel(
    edit: PhotoEdit,
    shape: CropShape,
    tall: Boolean,
    onEdit: (PhotoEdit) -> Unit,
    /** The straighten slider: many small changes in a row. */
    onSlide: (PhotoEdit) -> Unit,
    onShape: (CropShape) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditorIconButton(LumenIcons.RotateLeft, stringResource(R.string.editor_rotate), onClick = { onEdit(edit.rotatedLeft()) })
            EditorIconButton(LumenIcons.Flip, stringResource(R.string.editor_flip), onClick = { onEdit(edit.flippedHorizontally()) })
            Spacer(Modifier.width(4.dp))
            for (option in CropShape.entries) {
                EditorChip(shapeLabel(option, tall), selected = option == shape, onClick = { onShape(option) }, icon = EditorIcons.shape(option, tall))
            }
        }
        if (LocalEditorBackdrop.current != null && !Lumen.material) {
            // Liquid Glass: Straighten on the same ruler as the other sliders, its angle above it.
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.editor_degrees, edit.straighten.roundToInt()),
                    color = if (edit.straighten == 0f) Color.White.copy(alpha = 0.6f) else EditorAccent,
                    fontSize = 15.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                )
                Ruler(
                    value = edit.straighten,
                    min = -PhotoEdit.MaxStraighten,
                    max = PhotoEdit.MaxStraighten,
                    onChange = { onSlide(edit.copy(straighten = it)) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            EditorSlider(
                value = edit.straighten,
                onValueChange = { onSlide(edit.copy(straighten = it)) },
                min = -PhotoEdit.MaxStraighten,
                max = PhotoEdit.MaxStraighten,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.editor_degrees, edit.straighten.roundToInt()),
                color = if (edit.straighten == 0f) Color.White.copy(alpha = 0.6f) else EditorAccent,
                fontSize = 14.sp,
                modifier = Modifier.width(48.dp).padding(start = 10.dp),
            )
        }
    }
}

@Composable
internal fun shapeLabel(shape: CropShape, tall: Boolean): String = when (shape) {
    CropShape.Free -> stringResource(R.string.editor_shape_free)
    CropShape.Original -> stringResource(R.string.editor_shape_original)
    CropShape.Square -> stringResource(R.string.editor_shape_square)
    CropShape.FourThree -> if (tall) "3:4" else "4:3"
    CropShape.ThreeTwo -> if (tall) "2:3" else "3:2"
    CropShape.SixteenNine -> if (tall) "9:16" else "16:9"
}

@StringRes
private fun filterLabel(filter: PhotoFilter): Int = when (filter) {
    PhotoFilter.None -> R.string.editor_filter_none
    PhotoFilter.Vivid -> R.string.editor_filter_vivid
    PhotoFilter.VividWarm -> R.string.editor_filter_vivid_warm
    PhotoFilter.VividCool -> R.string.editor_filter_vivid_cool
    PhotoFilter.Dramatic -> R.string.editor_filter_dramatic
    PhotoFilter.Film -> R.string.editor_filter_film
    PhotoFilter.Portrait -> R.string.editor_filter_portrait
    PhotoFilter.Cinema -> R.string.editor_filter_cinema
    PhotoFilter.Fade -> R.string.editor_filter_fade
    PhotoFilter.Golden -> R.string.editor_filter_golden
    PhotoFilter.Mono -> R.string.editor_filter_mono
    PhotoFilter.Noir -> R.string.editor_filter_noir
    PhotoFilter.Sepia -> R.string.editor_filter_sepia
}

/**
 * Every filter as a small copy of the photo itself, crop and adjustments included, and the chosen
 * one's Strength. [onEdit]'s second value: part of a drag.
 */
@Composable
internal fun FilterPanel(bitmap: Bitmap, edit: PhotoEdit, onEdit: (PhotoEdit, Boolean) -> Unit, wide: Boolean = false) {
    val looks = LocalEditorLooks.current
    // The photo's own geometry with no colours: the thumbnails are remade only when that changes.
    val base = remember(edit) { PhotoEdit(quarterTurns = edit.quarterTurns, flipped = edit.flipped, straighten = edit.straighten, crop = edit.crop) }
    val colours = remember(edit) { edit.copy(filter = PhotoFilter.None, filterStrength = 1f) }
    val thumbnails by produceState<Map<PhotoFilter, ImageBitmap>?>(null, bitmap, colours) {
        value = withContext(Dispatchers.Default) { filterThumbnails(bitmap, colours) }
    }
    val presetThumbnails by produceState<List<ImageBitmap>?>(null, bitmap, base, looks.presets) {
        value = withContext(Dispatchers.Default) { presetThumbnails(bitmap, base, looks.presets.map { it.edit }) }
    }
    if (wide) {
        // A wide panel: the actions in one row, every look in a grid of four, Strength below.
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WideButton(stringResource(R.string.editor_save_preset), EditorIcons.Bookmark, looks.onSavePreset, Modifier.weight(1f), compact = true)
                WideButton(stringResource(R.string.editor_copy_edit), EditorIcons.Copy, looks.onCopy, Modifier.weight(1f), compact = true)
                // Paste as a round button, so the two named ones keep their whole names.
                looks.onPaste?.let { WideButton(null, EditorIcons.Paste, it, description = stringResource(R.string.editor_paste_edit)) }
            }
            val presets = looks.presets
            val filters = PhotoFilter.entries
            WideGrid(4, presets.size + filters.size, gap = 10.dp) { i, modifier ->
                if (i < presets.size) {
                    val preset = presets[i]
                    WideLookTile(preset.name, presetThumbnails?.getOrNull(i), edit.colorsOnly() == preset.edit.colorsOnly(), modifier, onLongPress = { looks.onPresetMenu(preset) }) {
                        onEdit(edit.withColorsOf(preset.edit), false)
                    }
                } else {
                    val filter = filters[i - presets.size]
                    val selected = filter == edit.filter
                    WideLookTile(stringResource(filterLabel(filter)), thumbnails?.get(filter), selected, modifier) {
                        onEdit(edit.copy(filter = filter, filterStrength = if (selected) edit.filterStrength else 1f), false)
                    }
                }
            }
            if (edit.filter != PhotoFilter.None) {
                LabeledSlider(
                    stringResource(R.string.editor_filter_strength), edit.filterStrength, 0f,
                    onChange = { onEdit(edit.copy(filterStrength = it), true) },
                )
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EditorChip(stringResource(R.string.editor_save_preset), selected = false, onClick = looks.onSavePreset, icon = EditorIcons.Bookmark)
            EditorChip(stringResource(R.string.editor_copy_edit), selected = false, onClick = looks.onCopy, icon = EditorIcons.Copy)
            looks.onPaste?.let { EditorChip(stringResource(R.string.editor_paste_edit), selected = false, onClick = it, icon = EditorIcons.Paste) }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            looks.presets.forEachIndexed { index, preset ->
                val selected = edit.colorsOnly() == preset.edit.colorsOnly()
                LookTile(preset.name, presetThumbnails?.getOrNull(index), selected, onLongPress = { looks.onPresetMenu(preset) }) {
                    onEdit(edit.withColorsOf(preset.edit), false)
                }
            }
            for (filter in PhotoFilter.entries) {
                val selected = filter == edit.filter
                LookTile(stringResource(filterLabel(filter)), thumbnails?.get(filter), selected) {
                    onEdit(edit.copy(filter = filter, filterStrength = if (selected) edit.filterStrength else 1f), false)
                }
            }
        }
        if (edit.filter != PhotoFilter.None) {
            LabeledSlider(
                stringResource(R.string.editor_filter_strength), edit.filterStrength, 0f,
                onChange = { onEdit(edit.copy(filterStrength = it), true) },
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
}

/** What the Filters panel needs beyond the edit: presets and Copy / Paste Edit. */
internal class EditorLooks(
    val presets: List<EditRecipes.Preset> = emptyList(),
    val onSavePreset: () -> Unit = {},
    val onPresetMenu: (EditRecipes.Preset) -> Unit = {},
    val onCopy: () -> Unit = {},
    /** Null when nothing has been copied. */
    val onPaste: (() -> Unit)? = null,
)

internal val LocalEditorLooks = androidx.compose.runtime.staticCompositionLocalOf { EditorLooks() }

/** One look: its thumbnail, framed in glass on Liquid Glass, and its name under it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LookTile(label: String, thumbnail: ImageBitmap?, selected: Boolean, onLongPress: (() -> Unit)? = null, onClick: () -> Unit) {
    val accent = EditorAccent
    val glassFrame = LocalEditorBackdrop.current?.takeIf { !Lumen.material }
    Column(
        Modifier
            .then(if (onLongPress != null) Modifier.combinedClickable(interactionSource = null, indication = null, onLongClick = onLongPress, onClick = onClick) else Modifier.pressable(onClick, pressedScale = 0.94f)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(
            Modifier
                .then(if (glassFrame != null) Modifier.glass(glassFrame, RoundedCornerShape(14.dp)).padding(4.dp) else Modifier)
                .size(68.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (Lumen.material) MaterialTheme.colorScheme.surfaceContainerHigh else Color(0xFF1C1C1E)),
        ) {
            thumbnail?.let { drawImage(it, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())) }
            if (selected) drawRoundRect(accent, style = Stroke(3.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()))
        }
        Text(
            label,
            color = if (selected) accent else if (Lumen.material) MaterialTheme.colorScheme.onSurfaceVariant else Color.White.copy(alpha = 0.75f),
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 96.dp),
        )
    }
}

/** A look in the wide panel's grid: its thumbnail filling the cell, square, its name under it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun WideLookTile(label: String, thumbnail: ImageBitmap?, selected: Boolean, modifier: Modifier, onLongPress: (() -> Unit)? = null, onClick: () -> Unit) {
    val edge = if (Lumen.material) MaterialTheme.colorScheme.primary else Color.White
    Column(
        modifier.then(
            if (onLongPress != null) Modifier.combinedClickable(interactionSource = null, indication = null, onLongClick = onLongPress, onClick = onClick)
            else Modifier.pressable(onClick, pressedScale = 0.94f),
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(if (Lumen.material) MaterialTheme.colorScheme.surfaceContainerHigh else Color(0xFF1C1C1E)),
        ) {
            thumbnail?.let { drawImage(it, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())) }
            if (selected) drawRoundRect(edge, style = Stroke(2.5.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()))
        }
        androidx.compose.foundation.text.BasicText(
            label,
            style = androidx.compose.ui.text.TextStyle(
                color = if (selected) wideInk() else wideQuiet(),
                fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
            ),
            maxLines = 1,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
        )
    }
}

/** [base]'s picture (geometry only) through each preset's colours. */
private fun presetThumbnails(bitmap: Bitmap, base: PhotoEdit, presets: List<PhotoEdit>): List<ImageBitmap> {
    if (presets.isEmpty()) return emptyList()
    val (pixels, side) = thumbnailPixels(bitmap, base)
    val linear = EditHistogram.linear(pixels)
    return presets.map { colorThumbnail(pixels, linear, side, EditColor.params(base.withColorsOf(it))) }
}

/** The middle square of [edit]'s picture, small, through every filter. */
private fun filterThumbnails(bitmap: Bitmap, edit: PhotoEdit): Map<PhotoFilter, ImageBitmap> {
    val (pixels, side) = thumbnailPixels(bitmap, edit)
    val linear = EditHistogram.linear(pixels)
    return PhotoFilter.entries.associateWith { filter -> colorThumbnail(pixels, linear, side, EditColor.params(edit.copy(filter = filter, filterStrength = 1f))) }
}

/** The middle square of [edit]'s cropped, turned picture, [ThumbnailSide] pixels, before colours. */
private fun thumbnailPixels(bitmap: Bitmap, edit: PhotoEdit): Pair<IntArray, Int> {
    val scale = FilterSide.toFloat() / maxOf(bitmap.width, bitmap.height)
    val small = if (scale >= 1f) bitmap
    else Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).roundToInt().coerceAtLeast(1), (bitmap.height * scale).roundToInt().coerceAtLeast(1), true)
    val (width, height) = edit.outputSize(small.width, small.height)
    val side = min(width, height).toFloat()
    val crop = edit.crop
    val square = CropRect(
        crop.left + crop.width * (1f - side / width) / 2f,
        crop.top + crop.height * (1f - side / height) / 2f,
        crop.right - crop.width * (1f - side / width) / 2f,
        crop.bottom - crop.height * (1f - side / height) / 2f,
    )
    val thumbSide = ThumbnailSide
    val drawn = Bitmap.createBitmap(thumbSide, thumbSide, Bitmap.Config.ARGB_8888)
    PhotoEditRenderer.draw(android.graphics.Canvas(drawn), small, edit, square, thumbSide.toFloat(), thumbSide.toFloat(), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG), finished = false)
    if (small !== bitmap) small.recycle()
    val pixels = IntArray(thumbSide * thumbSide)
    drawn.getPixels(pixels, 0, thumbSide, 0, 0, thumbSide, thumbSide)
    drawn.recycle()
    return pixels to thumbSide
}

private fun colorThumbnail(pixels: IntArray, linear: FloatArray, side: Int, params: EditColor.Params): ImageBitmap {
    val out = IntArray(pixels.size)
    for (k in pixels.indices) {
        val c = EditColor.pixel(params, linear[k * 3], linear[k * 3 + 1], linear[k * 3 + 2])
        out[k] = (pixels[k] and 0xFF000000.toInt()) or ((c[0] * 255f + 0.5f).toInt() shl 16) or ((c[1] * 255f + 0.5f).toInt() shl 8) or (c[2] * 255f + 0.5f).toInt()
    }
    return Bitmap.createBitmap(out, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private val PhotoEditStateSaver = Saver<PhotoEdit, String>(save = { it.encode() }, restore = { PhotoEdit.decode(it) })

/** The preview's longest side: sharp on any phone screen, small enough to redraw on every drag. */
private const val PreviewSide = 2048
/** Turning Smart Auto's download down holds for a week; then Auto asks again. */
private const val AskAgainMs = 7L * 24 * 60 * 60 * 1000
private const val FilterSide = 256
/** Filter thumbnails' side, in pixels. */
private const val ThumbnailSide = 168

private val PreviewPadding = 20.dp

/** How far from a corner or side of the crop box a touch still grabs it. */
private val HandleReach = 26.dp

/** How long a just-opened mask shows in red. */
private const val MaskFlashMs = 1200L
