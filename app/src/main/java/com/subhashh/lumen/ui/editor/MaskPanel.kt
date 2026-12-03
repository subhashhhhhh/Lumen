package com.subhashh.lumen.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.subhashh.lumen.ui.components.pressable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.subhashh.lumen.R
import com.subhashh.lumen.data.edit.EditMask
import com.subhashh.lumen.data.edit.MaskArea
import com.subhashh.lumen.data.edit.picks
import com.subhashh.lumen.data.edit.picksSubjects
import com.subhashh.lumen.data.edit.withPicks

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
                if (open.area.picksSubjects) {
                    EditorChip(stringResource(R.string.editor_mask_all_subjects), selected = open.area.picks.isEmpty(), icon = EditorIcons.area(open.area), onClick = {
                        ui.change(ui.edit.copy(masks = masks.toMutableList().also { it[index] = open.copy(area = open.area.withPicks(emptyList())) }), false)
                    })
                }
            }
        }
    }
}

/** The kinds of mask offered, as they're first placed (Radial in the middle, Linear from the top). */
internal val AddableAreas: List<MaskArea> = listOf(
    MaskArea.Subject(),
    MaskArea.Background(),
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
    is MaskArea.Subject -> R.string.editor_mask_subject
    is MaskArea.Background -> R.string.editor_mask_background
    MaskArea.Sky -> R.string.editor_mask_sky
    is MaskArea.Radial -> R.string.editor_mask_radial
    is MaskArea.Linear -> R.string.editor_mask_linear
}

/**
 * Masks on a wide panel: the photo's masks as rows (tap to open, Invert, Delete), the kinds to add
 * as tiles while none is open, and the open one's sliders, a group at a time.
 */
@Composable
internal fun WideMaskPanel(ui: EditorUi) {
    val masks = ui.edit.masks
    val index = ui.mask
    val open = index?.let { masks.getOrNull(it) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(20.dp)) {
        if (masks.isNotEmpty()) {
            WideSection(stringResource(R.string.editor_masks), gap = 6.dp) {
                for ((i, mask) in masks.withIndex()) {
                    WideMaskRow(
                        name = maskName(masks, i),
                        area = mask.area,
                        open = i == index,
                        inverted = mask.inverted,
                        onOpen = { ui.onMask(if (index == i) null else i) },
                        onInvert = { ui.change(ui.edit.copy(masks = masks.toMutableList().also { it[i] = mask.copy(inverted = !mask.inverted) }), false) },
                        onDelete = {
                            ui.onMask(null)
                            ui.change(ui.edit.copy(masks = masks.filterIndexed { k, _ -> k != i }), false)
                        },
                    )
                }
                if (open != null && masks.size < EditMask.Max) {
                    androidx.compose.foundation.layout.Row {
                        WideButton(stringResource(R.string.editor_mask_add_long), EditorIcons.Add, { ui.onMask(null) })
                    }
                }
            }
        }
        if (open == null && masks.size < EditMask.Max) {
            WideSection(stringResource(R.string.editor_mask_add_title)) {
                WideGrid(3, AddableAreas.size) { i, modifier ->
                    val area = AddableAreas[i]
                    WideTile(stringResource(areaLabel(area)), false, { ui.onAddMask(area) }, modifier, icon = EditorIcons.area(area), height = 76.dp)
                }
            }
        }
        if (index != null && open != null) {
            val groups = listOf(
                com.subhashh.lumen.data.edit.AdjustGroup.Light to R.string.editor_group_light,
                com.subhashh.lumen.data.edit.AdjustGroup.Colour to R.string.editor_group_colour,
                com.subhashh.lumen.data.edit.AdjustGroup.Detail to R.string.editor_group_detail,
            )
            var group by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
            Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                if (open.area.picksSubjects) {
                    // Which subjects: tapped on the photo; All Subjects goes back to every one.
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        androidx.compose.material3.Text(
                            stringResource(R.string.editor_mask_pick_hint), color = wideQuiet(), fontSize = 14.sp,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        if (open.area.picks.isNotEmpty()) WideButton(stringResource(R.string.editor_mask_all_subjects), null, {
                            ui.change(ui.edit.copy(masks = masks.toMutableList().also { it[index] = open.copy(area = open.area.withPicks(emptyList())) }), false)
                        })
                    }
                }
                WideSegments(groups.indices.toList(), group, { stringResource(groups[it].second) }, { group = it })
                for (adjustment in groups[group].first.adjustments) {
                    LabeledSlider(stringResource(adjustmentLabel(adjustment)), ui.level(adjustment), adjustment.min, onChange = { ui.setLevel(adjustment, it) })
                }
                (open.area as? MaskArea.Radial)?.let { radial ->
                    LabeledSlider(
                        stringResource(R.string.editor_mask_feather), radial.feather, 0f,
                        onChange = { value -> ui.change(ui.edit.copy(masks = masks.toMutableList().also { it[index] = it[index].copy(area = radial.copy(feather = value)) }), true) },
                    )
                }
            }
        }
    }
}

/** One mask: its kind's icon and name (tap to open or close it), then Invert and Delete. */
@Composable
private fun WideMaskRow(name: String, area: MaskArea, open: Boolean, inverted: Boolean, onOpen: () -> Unit, onInvert: () -> Unit, onDelete: () -> Unit) {
    val material = com.subhashh.lumen.ui.theme.Lumen.material
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    val ink = wideInk()
    androidx.compose.foundation.layout.Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .background(if (!open) androidx.compose.ui.graphics.Color.Transparent else if (material) scheme.secondaryContainer else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f))
            .border(1.dp, if (open && !material) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent, shape)
            .pressable(onOpen, pressedScale = 0.98f, shape = shape)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.size(30.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                .background(if (material) scheme.surfaceContainerHighest else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f)),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) { androidx.compose.material3.Icon(EditorIcons.area(area), null, tint = ink, modifier = Modifier.size(18.dp)) }
        androidx.compose.material3.Text(
            name, color = ink, fontSize = 15.sp, maxLines = 1,
            fontWeight = if (open) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        WideRowIcon(EditorIcons.Invert, stringResource(R.string.editor_mask_invert), if (inverted) EditorAccent else ink.copy(alpha = 0.85f), onInvert)
        WideRowIcon(EditorIcons.Delete, stringResource(R.string.editor_mask_delete), if (material) scheme.error else androidx.compose.ui.graphics.Color(0xFFFF6961), onDelete)
    }
}

@Composable
private fun WideRowIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Box(
        Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .pressable(onClick, pressedScale = 0.9f, shape = androidx.compose.foundation.shape.CircleShape)
            .semantics { contentDescription = label },
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) { androidx.compose.material3.Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp)) }
}
