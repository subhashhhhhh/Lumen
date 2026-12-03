package com.subhashh.lumen.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.subhashh.lumen.ui.components.pressable
import com.subhashh.lumen.ui.theme.Lumen

/*
 * The wide editor panel's parts, as in the approved tablet mockups (2026-12-03): section names in
 * small capitals, choose-one bars across the panel, grids of tiles instead of rows that scroll,
 * and pill buttons. Liquid Glass draws them light on the dark panel; Material in its scheme.
 */

/** The panel's words, and the quieter words of section names and amounts. */
@Composable
internal fun wideInk(): Color = if (Lumen.material) MaterialTheme.colorScheme.onSurface else Color.White

@Composable
internal fun wideQuiet(): Color = if (Lumen.material) MaterialTheme.colorScheme.onSurfaceVariant else Color.White.copy(alpha = 0.62f)

/** A section's name, in small capitals, with an amount at the right when given. */
@Composable
internal fun WideLabel(text: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text.uppercase(), color = wideQuiet(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.06.em, modifier = Modifier.weight(1f),
        )
        if (trailing != null) Text(trailing, color = wideQuiet(), fontSize = 13.sp)
    }
}

/** One choice of several, across the panel: the chosen one filled. */
@Composable
internal fun <T> WideSegments(
    items: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    icon: (T) -> ImageVector? = { null },
    swatch: (T) -> Color? = { null },
    /** Only the icon shows; [label] is what's read out. */
    iconOnly: Boolean = false,
) {
    val material = Lumen.material
    val scheme = MaterialTheme.colorScheme
    val track = if (material) scheme.surfaceContainerHighest else Color.White.copy(alpha = 0.08f)
    val chosenFill = if (material) scheme.secondaryContainer else Color.White
    val chosenInk = if (material) scheme.onSecondaryContainer else Color.Black
    val ink = wideInk()
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(track).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (item in items) {
            val on = item == selected
            val text = label(item)
            val shape = RoundedCornerShape(9.dp)
            Row(
                Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(shape)
                    .background(if (on) chosenFill else Color.Transparent)
                    .pressable({ onSelect(item) }, pressedScale = 0.96f, shape = shape)
                    .semantics {
                        role = Role.Tab
                        this.selected = on
                        if (iconOnly) contentDescription = text
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val color = if (on) chosenInk else ink
                swatch(item)?.let { Box(Modifier.size(10.dp).clip(CircleShape).background(it)) ; Spacer(Modifier.size(6.dp)) }
                icon(item)?.let { Icon(it, null, tint = color, modifier = Modifier.size(18.dp)); if (!iconOnly) Spacer(Modifier.size(6.dp)) }
                if (!iconOnly) Text(text, color = color, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A square-cornered tile: an icon (or [content]) over its name; the chosen one outlined. */
@Composable
internal fun WideTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    height: Dp = 64.dp,
    enabled: Boolean = true,
    /** Its name smaller (11sp), quieter and edge to edge, as under the font samples. */
    smallLabel: Boolean = false,
    content: (@Composable (Color) -> Unit)? = null,
) {
    val material = Lumen.material
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(if (material) 18.dp else 14.dp)
    val fill = when {
        material && selected -> scheme.secondaryContainer
        material -> scheme.surfaceContainerHigh
        selected -> Color.White.copy(alpha = 0.10f)
        else -> Color.White.copy(alpha = 0.04f)
    }
    val edge = when {
        material && selected -> scheme.primary
        material -> Color.Transparent
        selected -> Color.White
        else -> Color.White.copy(alpha = 0.14f)
    }
    val ink = (if (material && selected) scheme.onSecondaryContainer else wideInk()).copy(alpha = if (enabled) 1f else 0.4f)
    Column(
        modifier
            .height(height)
            .clip(shape)
            .background(fill)
            .border(if (selected) 2.dp else 1.dp, edge, shape)
            .then(if (enabled) Modifier.pressable(onClick, pressedScale = 0.96f, shape = shape) else Modifier)
            .semantics { role = Role.Button; this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (smallLabel) 2.dp else 4.dp, Alignment.CenterVertically),
    ) {
        if (content != null) content(ink) else if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(22.dp))
        // Long names ("Flip Vertical") shrink to fit the tile rather than lose their end.
        BasicText(
            label, style = TextStyle(color = if (smallLabel && !selected) wideQuiet() else ink, fontWeight = FontWeight.Medium), maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = if (smallLabel) 11.sp else 13.sp, stepSize = 0.5.sp),
            modifier = Modifier.padding(horizontal = if (smallLabel) 1.dp else 4.dp),
        )
    }
}

/** A pill button; [primary] filled, [danger] red words. Without [label] it's a round icon button. */
@Composable
internal fun WideButton(
    label: String?,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    description: String? = null,
    /** Tighter, with 13sp words: for a row of three where the names must keep one size. */
    compact: Boolean = false,
) {
    val material = Lumen.material
    val scheme = MaterialTheme.colorScheme
    val fill = when {
        primary && material -> scheme.primary
        primary -> Color.White
        material -> scheme.surfaceContainerHighest
        else -> Color.White.copy(alpha = 0.08f)
    }
    val ink = when {
        primary && material -> scheme.onPrimary
        primary -> Color.Black
        danger && material -> scheme.error
        danger -> Color(0xFFFF6961)
        else -> wideInk()
    }
    Row(
        modifier
            .height(44.dp)
            .then(if (label == null) Modifier.size(44.dp) else Modifier)
            .clip(CircleShape)
            .background(fill)
            .pressable(onClick, pressedScale = 0.96f, shape = CircleShape)
            .semantics { role = Role.Button; if (description != null) contentDescription = description }
            .padding(horizontal = if (label == null) 0.dp else if (compact) 10.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
        if (label != null) BasicText(
            label, style = TextStyle(color = ink, fontWeight = FontWeight.SemiBold), maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = if (compact) 13.sp else 14.sp, stepSize = 0.5.sp),
        )
    }
}

/** [count] cells in rows of [columns], each cell an equal share of the width. */
@Composable
internal fun WideGrid(columns: Int, count: Int, gap: Dp = 8.dp, cell: @Composable (index: Int, modifier: Modifier) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in 0 until (count + columns - 1) / columns) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (column in 0 until columns) {
                    val index = row * columns + column
                    if (index < count) cell(index, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** A section: its name, then its controls. */
@Composable
internal fun WideSection(label: String, trailing: String? = null, gap: Dp = 10.dp, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        WideLabel(label, trailing)
        content()
    }
}

/** Liquid Glass's tools on a wide panel: all ten in two rows of five, the chosen one in the accent. */
@Composable
internal fun WideToolGrid(ui: EditorUi) {
    val tools = EditorTool.Bar
    WideGrid(5, tools.size, gap = 2.dp) { index, modifier ->
        val tool = tools[index]
        val chosen = tool == ui.tool.barTool
        val color = if (chosen) EditorAccent else Color.White
        Column(
            modifier
                .pressable({ ui.onTool(tool) }, pressedScale = 0.92f)
                .semantics { role = Role.Tab; selected = chosen }
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier
                    .size(width = 44.dp, height = 36.dp)
                    .clip(CircleShape)
                    .background(if (chosen) EditorAccent.copy(alpha = 0.2f) else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) { Icon(tool.icon, null, tint = color, modifier = Modifier.size(22.dp)) }
            Text(
                stringResource(tool.label), color = if (chosen) EditorAccent else Color.White.copy(alpha = 0.62f),
                fontSize = 12.sp, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, softWrap = false,
            )
        }
    }
}
