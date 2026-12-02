package com.subhashh.lumen.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.subhashh.lumen.R
import com.subhashh.lumen.data.edit.EditMask
import com.subhashh.lumen.data.edit.MaskArea

/**
 * Masks: the photo's masks to open (each with its own sliders below), the kinds to add, and, for
 * the open one, Invert and Delete.
 */
@Composable
internal fun MaskBar(ui: EditorUi) {
    val masks = ui.edit.masks
    val index = ui.mask
    val open = index?.let { masks.getOrNull(it) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // The photo's masks; with one open, Add closes it to show the kinds again.
        if (masks.isNotEmpty()) {
            ChipRow {
                for ((i, mask) in masks.withIndex()) {
                    EditorChip(maskName(masks, i), selected = ui.mask == i, onClick = { ui.onMask(if (ui.mask == i) null else i) }, icon = EditorIcons.area(mask.area))
                }
                if (open != null && masks.size < EditMask.Max) {
                    EditorChip(stringResource(R.string.editor_mask_add), selected = false, onClick = { ui.onMask(null) }, icon = EditorIcons.Add)
                }
            }
        }
        if (open == null && masks.size < EditMask.Max) {
            ChipRow {
                for (area in AddableAreas) {
                    EditorTile(stringResource(areaLabel(area)), selected = false, onClick = { ui.onAddMask(area) }, icon = EditorIcons.area(area))
                }
            }
        }
        if (index != null && open != null) {
            ChipRow {
                EditorChip(stringResource(R.string.editor_mask_invert), selected = open.inverted, icon = EditorIcons.Invert, onClick = {
                    ui.change(ui.edit.copy(masks = masks.toMutableList().also { it[index] = open.copy(inverted = !open.inverted) }), false)
                })
                EditorChip(stringResource(R.string.editor_mask_delete), selected = false, icon = EditorIcons.Delete, onClick = {
                    ui.onMask(null)
                    ui.change(ui.edit.copy(masks = masks.filterIndexed { i, _ -> i != index }), false)
                })
            }
        }
    }
}

/** The kinds of mask offered, as they're first placed (Radial in the middle, Linear from the top). */
internal val AddableAreas: List<MaskArea> = listOf(
    MaskArea.Subject,
    MaskArea.Background,
    MaskArea.Sky,
    MaskArea.Radial(0.5f, 0.5f, 0.25f, 0.25f),
    MaskArea.Linear(0.5f, 0.05f, 0.5f, 0.45f),
)

/** "Radial", or "Radial 2" for the second one. */
@Composable
private fun maskName(masks: List<EditMask>, index: Int): String {
    val kind = masks[index].area::class
    val same = masks.count { it.area::class == kind }
    val name = stringResource(areaLabel(masks[index].area))
    return if (same > 1) "$name ${masks.take(index + 1).count { it.area::class == kind }}" else name
}

private fun areaLabel(area: MaskArea): Int = when (area) {
    MaskArea.Subject -> R.string.editor_mask_subject
    MaskArea.Background -> R.string.editor_mask_background
    MaskArea.Sky -> R.string.editor_mask_sky
    is MaskArea.Radial -> R.string.editor_mask_radial
    is MaskArea.Linear -> R.string.editor_mask_linear
}
