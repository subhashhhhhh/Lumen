package com.subhashh.lumen.ui.editor

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.subhashh.lumen.R
import com.subhashh.lumen.data.edit.AdjustGroup
import com.subhashh.lumen.data.edit.Adjustment
import com.subhashh.lumen.data.edit.ColorBand
import com.subhashh.lumen.data.edit.CropRect
import com.subhashh.lumen.data.edit.CropShape
import com.subhashh.lumen.data.edit.CurveChannel
import com.subhashh.lumen.data.edit.MixerChannel
import com.subhashh.lumen.data.edit.PhotoEdit

/** The photo editor's tools, in the order the tool bars show them. */
internal enum class EditorTool(@StringRes val label: Int, val adjustments: List<Adjustment>) {
    Crop(R.string.editor_crop, emptyList()),
    Fit(R.string.editor_fit, emptyList()),
    Light(R.string.editor_group_light, AdjustGroup.Light.adjustments),
    Colour(R.string.editor_group_colour, AdjustGroup.Colour.adjustments),
    Curves(R.string.editor_group_curves, emptyList()),
    Detail(R.string.editor_group_detail, AdjustGroup.Detail.adjustments),
    Effects(R.string.editor_group_effects, AdjustGroup.Effects.adjustments),
    Masks(R.string.editor_masks, com.subhashh.lumen.data.edit.MaskAdjustments),
    Redact(R.string.editor_redact, emptyList()),
    Text(R.string.editor_text, emptyList()),
    Filters(R.string.editor_filters, emptyList());

    val icon: ImageVector
        get() = when (this) {
            Crop -> EditorIcons.Crop
            Fit -> EditorIcons.Fit
            Light -> EditorIcons.Light
            Colour -> EditorIcons.Colour
            Curves -> EditorIcons.Curves
            Detail -> EditorIcons.Detail
            Effects -> EditorIcons.Effects
            Masks -> EditorIcons.Masks
            Redact -> EditorIcons.Redact
            Text -> EditorIcons.Text
            Filters -> EditorIcons.Filters
        }

    /** Where this tool sits on the tool bars: Fit is inside Crop's tab. */
    val barTool: EditorTool get() = if (this == Fit) Crop else this
    val barIndex: Int get() = Bar.indexOf(barTool)

    /** Sliders tools: a row of dials (phone) or a list of sliders (wide). */
    val sliders: Boolean get() = adjustments.isNotEmpty()

    companion object {
        /** The tools the tool bars show. */
        val Bar: List<EditorTool> = entries.filter { it != Fit }
    }
}

/**
 * Everything the editor's layouts show and do, made once per composition by PhotoEditorScreen.
 * The four layouts (phone or wide, Liquid Glass or Material) draw from this and call its actions;
 * none of them holds editing state of its own.
 */
internal class EditorUi(
    val bitmap: Bitmap,
    val edit: PhotoEdit,
    val tool: EditorTool,
    /** The slider the dials or chips point at, within [tool]. */
    val adjusting: Adjustment,
    /** Colour's mixer is open (instead of one of its sliders). */
    val mixing: Boolean,
    val band: ColorBand,
    val mixerChannel: MixerChannel,
    val curveChannel: CurveChannel,
    val shape: CropShape,
    /** The crop box's shape, width over height in frame fractions; null for any shape. */
    val aspect: Float?,
    /** Whether the frame is taller than wide (for 3:4 against 4:3). */
    val tall: Boolean,
    val histogram: IntArray?,
    val changed: Boolean,
    val canUndo: Boolean,
    val canRedo: Boolean,
    /** Reset or Revert's word, or null when there's nothing to reset. */
    val resetLabel: String?,
    /** The original is shown (a compare button is held). */
    val comparing: Boolean,
    /** The mask open under Masks (an index into the edit's masks), or null. */
    val mask: Int?,
    /** The open radial mask's feather is pointed at (instead of a slider). */
    val feathering: Boolean,
    val onMask: (Int?) -> Unit,
    val onFeathering: () -> Unit,
    /** Adds a mask over [area] and opens it. */
    val onAddMask: (com.subhashh.lumen.data.edit.MaskArea) -> Unit,
    /** Redact's faces and text; null while they're being found. */
    val redactFound: RedactFound?,
    /** How faces are covered (new ones, and the chips' choice). */
    val faceFill: com.subhashh.lumen.data.edit.Redaction.Fill,
    val onFaceFill: (com.subhashh.lumen.data.edit.Redaction.Fill) -> Unit,
    /** How strongly pixelation and blur hide (0 to 1; the weakest is still safe). */
    val redactStrength: Float,
    val onRedactStrength: (Float) -> Unit,
    /** The text chosen under Text (an index into the edit's texts), or null. */
    val selectedText: Int?,
    val onSelectText: (Int?) -> Unit,
    /** Opens the typing screen for a new text (in this font, or the last one used). */
    val onAddText: (com.subhashh.lumen.data.edit.TextFont?) -> Unit,
    /** Opens the typing screen for the edit's text at this index. */
    val onEditText: (Int) -> Unit,
    val change: (PhotoEdit, Boolean) -> Unit,
    val onTool: (EditorTool) -> Unit,
    val onAdjusting: (Adjustment) -> Unit,
    val onMixing: () -> Unit,
    val onBand: (ColorBand) -> Unit,
    val onMixerChannel: (MixerChannel) -> Unit,
    val onCurveChannel: (CurveChannel) -> Unit,
    val onShape: (CropShape) -> Unit,
    /** Shapes with a ratio taller than wide (true) or wider than tall. */
    val onTall: (Boolean) -> Unit,
    val onCrop: (CropRect) -> Unit,
    /** Light's Auto; null until the photo's histogram is ready. */
    val onAuto: (() -> Unit)?,
    val onUndo: () -> Unit,
    val onRedo: () -> Unit,
    val onCancel: () -> Unit,
    val onSave: () -> Unit,
    val onReset: () -> Unit,
    val onCompare: (Boolean) -> Unit,
)
