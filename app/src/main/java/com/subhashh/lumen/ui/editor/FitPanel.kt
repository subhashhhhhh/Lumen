package com.subhashh.lumen.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.subhashh.lumen.R
import com.subhashh.lumen.data.edit.Padding
import com.subhashh.lumen.data.edit.PaddingFill
import com.subhashh.lumen.data.edit.PhotoEdit

/**
 * Fit: the shape of the canvas (None takes it off), then, with one chosen, what fills it and the
 * margin and corner sliders. [onEdit]'s flag: a slider moving (many small changes in a row).
 */
@Composable
internal fun FitPanel(edit: PhotoEdit, onEdit: (PhotoEdit, Boolean) -> Unit) {
    val padding = edit.padding
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ChipRow {
            EditorChip(stringResource(R.string.editor_fit_none), selected = padding == null, onClick = { onEdit(edit.copy(padding = null), false) }, icon = EditorIcons.None)
            for (ratio in Padding.Ratios) {
                EditorChip(
                    ratioLabel(ratio),
                    selected = padding?.ratio == ratio,
                    icon = EditorIcons.ratio(ratio),
                    onClick = { onEdit(edit.copy(padding = (padding ?: Padding(ratio)).copy(ratio = ratio)), false) },
                )
            }
        }
        if (padding != null) {
            ChipRow {
                for (fill in PaddingFill.entries) {
                    EditorChip(
                        stringResource(fillLabel(fill)), selected = padding.fill == fill, onClick = { onEdit(edit.copy(padding = padding.copy(fill = fill)), false) },
                        icon = when (fill) {
                            PaddingFill.Blur -> EditorIcons.Blur
                            PaddingFill.Edge -> EditorIcons.EdgeColour
                            else -> null
                        },
                        swatch = when (fill) {
                            PaddingFill.White -> androidx.compose.ui.graphics.Color.White
                            PaddingFill.Black -> androidx.compose.ui.graphics.Color.Black
                            else -> null
                        },
                    )
                }
            }
            LabeledSlider(
                stringResource(R.string.editor_fit_margin), padding.margin, 0f,
                onChange = { onEdit(edit.copy(padding = padding.copy(margin = it)), true) },
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            LabeledSlider(
                stringResource(R.string.editor_fit_corners), padding.corners, 0f,
                onChange = { onEdit(edit.copy(padding = padding.copy(corners = it)), true) },
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
}

/** "4:5" for 0.8: the ratio in the smallest whole numbers that give it. */
private fun ratioLabel(ratio: Float): String {
    for (h in 1..20) {
        val w = ratio * h
        if (kotlin.math.abs(w - kotlin.math.round(w)) < 0.01f) return "${kotlin.math.round(w).toInt()}:$h"
    }
    return "%.2f".format(ratio)
}

private fun fillLabel(fill: PaddingFill): Int = when (fill) {
    PaddingFill.Blur -> R.string.editor_fit_blur
    PaddingFill.Edge -> R.string.editor_fit_edge
    PaddingFill.White -> R.string.editor_fit_white
    PaddingFill.Black -> R.string.editor_fit_black
}
