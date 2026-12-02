package com.subhashh.lumen.ui.editor

import androidx.compose.foundation.background
import com.subhashh.lumen.ui.components.rememberLiquidPillState
import com.subhashh.lumen.ui.components.LiquidPillLens
import com.subhashh.lumen.ui.components.LiquidPillGeometry
import com.subhashh.lumen.ui.components.LiquidPillFill
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.subhashh.lumen.R
import com.subhashh.lumen.data.edit.CurveChannel
import com.subhashh.lumen.data.edit.MixerChannel
import com.subhashh.lumen.data.edit.MixerKey
import com.subhashh.lumen.ui.components.glass
import com.subhashh.lumen.ui.components.pressable
import com.subhashh.lumen.ui.theme.DarkGlass
import com.subhashh.lumen.ui.theme.LocalGlassColors

/*
 * The photo editor's four layouts, as in the approved mockups (2026-12-02): phone or wide window,
 * Liquid Glass or Material 3 Expressive. All draw from [EditorUi]; [photo] is the preview with
 * its crop box, placed where each layout puts the picture.
 */

// --- Liquid Glass, phone ---------------------------------------------------------------------

@Composable
internal fun PhoneGlassEditor(ui: EditorUi, photo: @Composable (Modifier) -> Unit) {
    // The editor is always black: its glass is the dark kind whatever the app's theme.
    CompositionLocalProvider(LocalGlassColors provides DarkGlass) {
        val backdrop = rememberLayerBackdrop()
        CompositionLocalProvider(LocalEditorBackdrop provides backdrop) { Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Black))
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassRound(backdrop, EditorIcons.Close, stringResource(R.string.common_cancel), ui.onCancel)
                    Spacer(Modifier.weight(1f))
                    GlassHistory(ui, backdrop, compare = false)
                    Spacer(Modifier.weight(1f))
                    SaveRound(ui)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    photo(Modifier.fillMaxSize())
                    if (ui.tool != EditorTool.Crop) {
                        val label = stringResource(R.string.editor_compare_original)
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(16.dp)
                                .size(40.dp)
                                .glass(backdrop, CircleShape)
                                .holdToCompare(ui.onCompare)
                                .semantics { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) { Icon(EditorIcons.Compare, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
                    }
                }
                PhoneGlassTool(ui, backdrop)
                GlassToolBar(ui, backdrop)
            }
        } }
    }
}

/** The tool's controls on a glass phone: dials over a ruler, or the curve, crop or looks. */
@Composable
private fun PhoneGlassTool(ui: EditorUi, backdrop: Backdrop) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        when (ui.tool) {
            EditorTool.Crop, EditorTool.Fit -> Box(Modifier.heightIn(min = 132.dp), contentAlignment = Alignment.Center) { FrameTool(ui) }
            EditorTool.Redact -> Box(Modifier.heightIn(min = 132.dp), contentAlignment = Alignment.Center) { RedactPanel(ui) }
            EditorTool.Text -> Box(Modifier.heightIn(min = 132.dp), contentAlignment = Alignment.Center) { TextPanel(ui) }
            EditorTool.Filters -> Box(Modifier.heightIn(min = 132.dp), contentAlignment = Alignment.Center) { FilterPanel(ui.bitmap, ui.edit, ui.change) }
            EditorTool.Curves -> {
                ChipRow {
                    for (channel in CurveChannel.entries) {
                        EditorChip(stringResource(curveLabel(channel)), selected = channel == ui.curveChannel, onClick = { ui.onCurveChannel(channel) }, swatch = curveSwatch(channel))
                    }
                }
                CurveBox(ui, Modifier.padding(top = 12.dp))
            }
            else -> {
                if (ui.tool == EditorTool.Masks) MaskBar(ui)
                if (ui.tool != EditorTool.Masks || ui.openMask() != null) {
                val value = ui.currentValue()
                Text(
                    ui.currentName().uppercase(), color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
                )
                Text(shownValue(value), color = if (value != 0f) EditorAccent else Color.White.copy(alpha = 0.6f), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                if (ui.mixing) {
                    SwatchRow(ui.band, ui.onBand, Modifier.padding(horizontal = 24.dp).padding(top = 10.dp))
                    Box(Modifier.padding(top = 8.dp)) { MixerChips(ui) }
                }
                DialRow(ui.dials(), backdrop, Modifier.padding(top = 10.dp))
                Ruler(value, ui.currentMin(), 1f, { ui.setCurrent(it) }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
            }
        }
    }
}

/**
 * The glass capsule of tools along the bottom, made like the home screen's tab bar (GlassTabBar)
 * so the two look and move alike: tools as wide as the home tabs, white icons on the same soft
 * fill, and the same Liquid Glass pill, which lifts into a lens as it travels to the chosen tool.
 * Seven home-sized tools don't fit a phone, so the bar scrolls, keeping the chosen one in the
 * middle; a sideways drag scrolls it (taps choose).
 */
@Composable
private fun GlassToolBar(ui: EditorUi, backdrop: Backdrop) {
    val tools = EditorTool.Bar
    val colors = LocalGlassColors.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val onTool by rememberUpdatedState(ui.onTool)
    val current by rememberUpdatedState(ui.tool)
    val pill = rememberLiquidPillState(ui.tool.barIndex)
    LaunchedEffect(ui.tool) { pill.moveTo(ui.tool.barIndex) }
    val barGlass = rememberLayerBackdrop()
    val row = rememberLayerBackdrop()
    val shape = RoundedCornerShape(50)
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().height(ToolBarHeight)) {
        val itemWidth = ToolItemWidth
        val viewport = with(density) { maxWidth.toPx() }
        // The chosen tool scrolled to the middle of the bar.
        LaunchedEffect(ui.tool, viewport) {
            val step = with(density) { (itemWidth + ToolSpacing).toPx() }
            val item = with(density) { itemWidth.toPx() }
            val inset = with(density) { ToolPillInset.toPx() }
            val target = (inset + ui.tool.barIndex * step + item / 2f - viewport / 2f).toInt()
            scroll.animateScrollTo(target.coerceIn(0, scroll.maxValue))
        }
        val geometry = remember(itemWidth, density) {
            with(density) {
                val rest = androidx.compose.ui.geometry.Size(itemWidth.toPx(), (ToolBarHeight - ToolPillInset * 2).toPx())
                val lifted = (ToolBarHeight + ToolPillLift).toPx()
                val step = (itemWidth + ToolSpacing).toPx()
                LiquidPillGeometry(
                    restSize = rest,
                    liftedSize = androidx.compose.ui.geometry.Size(rest.width * lifted / rest.height, lifted),
                    center = { position -> androidx.compose.ui.geometry.Offset(position * step + rest.width / 2f, rest.height / 2f) },
                    stepPx = step,
                )
            }
        }
        Box(Modifier.fillMaxSize().glass(backdrop, shape, exportedBackdrop = barGlass).clip(shape).horizontalScroll(scroll)) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .padding(ToolPillInset),
                contentAlignment = Alignment.CenterStart,
            ) {
                LiquidPillFill(pill, geometry, colors.selection, visible = { 1f }, Modifier.matchParentSize())
                Row(horizontalArrangement = Arrangement.spacedBy(ToolSpacing), modifier = Modifier.layerBackdrop(row)) {
                    for (tool in tools) {
                        Column(
                            Modifier
                                .width(itemWidth)
                                .fillMaxHeight()
                                .pressable({
                                    if (tool != current.barTool) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    onTool(tool)
                                }, pressedScale = 0.9f)
                                .semantics { role = Role.Tab },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(tool.icon, null, tint = colors.content, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.height(2.dp))
                            Text(stringResource(tool.label), color = colors.content, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        }
                    }
                }
            }
        }
        // The lifted lens, above the bar and outside its clip, as on the home screen.
        LiquidPillLens(
            pill, geometry, page = backdrop, bar = barGlass, items = row, fillColor = colors.selection,
            // Where the item row is now: scrolled along with the bar.
            offset = with(density) { androidx.compose.ui.geometry.Offset(ToolPillInset.toPx() - scroll.value, ToolPillInset.toPx()) },
            modifier = Modifier.matchParentSize(),
        )
    }
}

// The home screen's tab bar measures (GlassTabBar): height, pill inset, lift and item spacing.
private val ToolBarHeight = 66.dp
private val ToolPillInset = 4.dp
private val ToolPillLift = 12.dp
private val ToolSpacing = 2.dp
private val ToolItemWidth = 88.dp

// --- Liquid Glass, wide ----------------------------------------------------------------------

@Composable
internal fun WideGlassEditor(ui: EditorUi, photo: @Composable (Modifier) -> Unit) {
    CompositionLocalProvider(LocalGlassColors provides DarkGlass) {
        val backdrop = rememberLayerBackdrop()
        CompositionLocalProvider(LocalEditorBackdrop provides backdrop) { Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(Color.Black))
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    photo(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 72.dp))
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassRound(backdrop, EditorIcons.Close, stringResource(R.string.common_cancel), ui.onCancel)
                        Spacer(Modifier.weight(1f))
                        GlassHistory(ui, backdrop, compare = true)
                        Spacer(Modifier.weight(1f))
                        SaveRound(ui)
                    }
                }
                Column(
                    Modifier
                        .width(380.dp)
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(16.dp)
                        .glass(backdrop, RoundedCornerShape(32.dp))
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // Ten tools are wider than the panel: the row scrolls.
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (tool in EditorTool.Bar) {
                            val chosen = tool == ui.tool.barTool
                            val label = stringResource(tool.label)
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(if (chosen) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                                    .pressable({ ui.onTool(tool) }, shape = CircleShape)
                                    .semantics { contentDescription = label; role = Role.Tab },
                                contentAlignment = Alignment.Center,
                            ) { Icon(tool.icon, null, tint = if (chosen) EditorAccent else Color.White.copy(alpha = 0.8f), modifier = Modifier.size(22.dp)) }
                        }
                    }
                    if (ui.tool != EditorTool.Crop && ui.tool != EditorTool.Fit && ui.tool != EditorTool.Filters && ui.tool != EditorTool.Redact && ui.tool != EditorTool.Text) {
                        Histogram(ui.histogram, Modifier.fillMaxWidth().height(92.dp))
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(ui.tool.barTool.label), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        val auto = ui.onAuto
                        if (ui.tool == EditorTool.Light && auto != null) {
                            Row(
                                Modifier
                                    .height(36.dp)
                                    .glass(backdrop, RoundedCornerShape(18.dp))
                                    .pressable(auto, shape = RoundedCornerShape(18.dp))
                                    .padding(start = 10.dp, end = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(EditorIcons.Auto, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.editor_auto), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    WideToolContent(ui, Modifier.weight(1f))
                }
            }
        } }
    }
}

// --- Material 3 Expressive, phone ------------------------------------------------------------

@Composable
internal fun PhoneMaterialEditor(ui: EditorUi, photo: @Composable (Modifier) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(scheme.surface).navigationBarsPadding()) {
        MaterialTopBar(ui, compare = false)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            photo(Modifier.fillMaxSize())
            if (ui.tool != EditorTool.Crop) {
                val label = stringResource(R.string.editor_compare_original)
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(20.dp)
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(scheme.secondaryContainer)
                        .holdToCompare(ui.onCompare)
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center,
                ) { Icon(EditorIcons.Compare, null, tint = scheme.onSecondaryContainer) }
            }
        }
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(scheme.surfaceContainer)
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { MaterialPhoneTool(ui) }
        FloatingToolBar(ui, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 16.dp))
    }
}

@Composable
private fun MaterialPhoneTool(ui: EditorUi) {
    when (ui.tool) {
        EditorTool.Crop, EditorTool.Fit -> FrameTool(ui)
        EditorTool.Redact -> RedactPanel(ui)
        EditorTool.Text -> TextPanel(ui)
        EditorTool.Filters -> FilterPanel(ui.bitmap, ui.edit, ui.change)
        EditorTool.Curves -> {
            SegmentedRow(CurveChannel.entries, ui.curveChannel, { stringResource(curveLabel(it)) }, ui.onCurveChannel, Modifier.padding(horizontal = 16.dp))
            CurveBox(ui)
        }
        else -> {
            if (ui.tool == EditorTool.Masks) MaskBar(ui)
            if (ui.tool != EditorTool.Masks || ui.openMask() != null) {
            ChipRow {
                val auto = ui.onAuto
                if (ui.tool == EditorTool.Light && auto != null) EditorChip(stringResource(R.string.editor_auto), selected = false, onClick = auto, icon = EditorIcons.Auto)
                for (adjustment in ui.tool.adjustments) {
                    EditorChip(
                        stringResource(adjustmentLabel(adjustment)),
                        selected = !ui.mixing && !ui.feathering && adjustment == ui.adjusting,
                        onClick = { ui.onAdjusting(adjustment) },
                        detail = amountText((ui.level(adjustment) * 100).toInt()),
                        icon = EditorIcons.of(adjustment),
                    )
                }
                if (ui.tool == EditorTool.Colour) EditorChip(stringResource(R.string.editor_group_mixer), selected = ui.mixing, onClick = ui.onMixing, icon = EditorIcons.Mixer)
                (ui.openMask()?.area as? com.subhashh.lumen.data.edit.MaskArea.Radial)?.let { radial ->
                    EditorChip(
                        stringResource(R.string.editor_mask_feather), selected = ui.feathering, onClick = ui.onFeathering, icon = EditorIcons.Feather,
                        detail = (radial.feather * 100).toInt().toString(),
                    )
                }
            }
            if (ui.mixing) {
                SwatchRow(ui.band, ui.onBand, Modifier.padding(horizontal = 20.dp))
                SegmentedRow(MixerChannel.entries, ui.mixerChannel, { stringResource(mixerLabel(it)) }, ui.onMixerChannel, Modifier.padding(horizontal = 16.dp))
            }
            EditorSlider(value = ui.currentValue(), onValueChange = { ui.setCurrent(it) }, min = ui.currentMin(), modifier = Modifier.padding(horizontal = 20.dp))
            }
        }
    }
}

/** Material's floating toolbar: icon buttons, the chosen tool widened into a pill with its name. */
@Composable
private fun FloatingToolBar(ui: EditorUi, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .height(64.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(scheme.surfaceContainerHigh)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (tool in EditorTool.Bar) {
            val chosen = tool == ui.tool.barTool
            val label = stringResource(tool.label)
            if (chosen) {
                Row(
                    Modifier
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(scheme.primaryContainer)
                        .padding(start = 12.dp, end = 16.dp)
                        .semantics { role = Role.Tab },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(tool.icon, null, tint = scheme.onPrimaryContainer)
                    Text(label, color = scheme.onPrimaryContainer, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            } else {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressable({ ui.onTool(tool) }, shape = CircleShape)
                        .semantics { contentDescription = label; role = Role.Tab },
                    contentAlignment = Alignment.Center,
                ) { Icon(tool.icon, null, tint = scheme.onSurfaceVariant) }
            }
        }
    }
}

// --- Material 3 Expressive, wide -------------------------------------------------------------

@Composable
internal fun WideMaterialEditor(ui: EditorUi, photo: @Composable (Modifier) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(scheme.surface).navigationBarsPadding()) {
        MaterialTopBar(ui, compare = true)
        Row(Modifier.weight(1f).fillMaxWidth().padding(start = 24.dp, bottom = 16.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight()) { photo(Modifier.fillMaxSize()) }
            Column(
                Modifier
                    .padding(start = 16.dp)
                    .width(368.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(28.dp))
                    .background(scheme.surfaceContainer)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(ui.tool.barTool.label), color = scheme.onSurface, fontSize = 24.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    val auto = ui.onAuto
                    if (ui.tool == EditorTool.Light && auto != null) {
                        Row(
                            Modifier
                                .height(40.dp)
                                .clip(CircleShape)
                                .background(scheme.secondaryContainer)
                                .pressable(auto, shape = CircleShape)
                                .padding(start = 12.dp, end = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(EditorIcons.Auto, null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.editor_auto), color = scheme.onSecondaryContainer, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                WideToolContent(ui, Modifier.weight(1f))
            }
            Column(
                Modifier.width(88.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                for (tool in EditorTool.Bar) {
                    val chosen = tool == ui.tool.barTool
                    Column(
                        Modifier.pressable({ ui.onTool(tool) }).semantics { role = Role.Tab },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            Modifier.size(width = 56.dp, height = 32.dp).clip(CircleShape)
                                .background(if (chosen) scheme.secondaryContainer else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) { Icon(tool.icon, null, tint = if (chosen) scheme.onSecondaryContainer else scheme.onSurfaceVariant) }
                        Text(stringResource(tool.label), color = if (chosen) scheme.onSurface else scheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** Material's top app bar: close, the title, then Reset or Revert, undo, redo, (compare), Save. */
@Composable
private fun MaterialTopBar(ui: EditorUi, compare: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MaterialIconButton(EditorIcons.Close, stringResource(R.string.common_cancel), true, ui.onCancel)
        Text(stringResource(R.string.editor_edit), color = scheme.onSurface, fontSize = 22.sp, modifier = Modifier.weight(1f).padding(start = 4.dp))
        ui.resetLabel?.let { label ->
            Text(
                label, color = scheme.primary, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(CircleShape).pressable(ui.onReset, shape = CircleShape).padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
        MaterialIconButton(EditorIcons.Undo, stringResource(R.string.editor_undo), ui.canUndo, ui.onUndo)
        MaterialIconButton(EditorIcons.Redo, stringResource(R.string.editor_redo), ui.canRedo, ui.onRedo)
        if (compare) {
            val label = stringResource(R.string.editor_compare_original)
            Box(
                Modifier.size(48.dp).holdToCompare(ui.onCompare).semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { Icon(EditorIcons.Compare, null, tint = scheme.onSurfaceVariant) }
        }
        Text(
            stringResource(R.string.common_save),
            color = if (ui.changed) scheme.onPrimary else scheme.onSurface.copy(alpha = 0.38f),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .padding(start = 8.dp)
                .height(40.dp)
                .clip(CircleShape)
                .background(if (ui.changed) scheme.primary else scheme.onSurface.copy(alpha = 0.12f))
                .pressable(ui.onSave, enabled = ui.changed, shape = CircleShape)
                .semantics { role = Role.Button }
                .padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}

@Composable
internal fun MaterialIconButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.size(48.dp).clip(CircleShape).pressable(onClick, enabled = enabled, shape = CircleShape)
            .semantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (enabled) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = 0.38f)) }
}

// --- Shared by the layouts -------------------------------------------------------------------

/** A wide panel's tool: every slider listed (Colour with its mixer below), or the curve, crop or looks. */
@Composable
private fun WideToolContent(ui: EditorUi, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        when (ui.tool) {
            EditorTool.Crop, EditorTool.Fit -> FrameTool(ui)
            EditorTool.Redact -> RedactPanel(ui)
            EditorTool.Text -> TextPanel(ui)
            EditorTool.Filters -> FilterPanel(ui.bitmap, ui.edit, ui.change)
            EditorTool.Curves -> {
                if (com.subhashh.lumen.ui.theme.Lumen.material) {
                    SegmentedRow(CurveChannel.entries, ui.curveChannel, { stringResource(curveLabel(it)) }, ui.onCurveChannel)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (channel in CurveChannel.entries) {
                            EditorChip(stringResource(curveLabel(channel)), selected = channel == ui.curveChannel, onClick = { ui.onCurveChannel(channel) }, swatch = curveSwatch(channel))
                        }
                    }
                }
                CurveBox(ui, height = 300.dp, side = 0.dp)
            }
            else -> {
                if (ui.tool == EditorTool.Masks) MaskBar(ui)
                val masking = ui.tool == EditorTool.Masks
                if (!masking || ui.openMask() != null) for (adjustment in ui.tool.adjustments) {
                    LabeledSlider(
                        stringResource(adjustmentLabel(adjustment)), ui.level(adjustment), adjustment.min,
                        onChange = { ui.setLevel(adjustment, it) },
                    )
                }
                val index = ui.mask
                (ui.openMask()?.area as? com.subhashh.lumen.data.edit.MaskArea.Radial)?.let { radial ->
                    LabeledSlider(
                        stringResource(R.string.editor_mask_feather), radial.feather, 0f,
                        onChange = { value ->
                            if (index != null) ui.change(ui.edit.copy(masks = ui.edit.masks.toMutableList().also { it[index] = it[index].copy(area = radial.copy(feather = value)) }), true)
                        },
                    )
                }
                if (ui.tool == EditorTool.Colour) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                    Text(stringResource(R.string.editor_group_mixer), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    SwatchRow(ui.band, ui.onBand, size = 36.dp)
                    for (channel in MixerChannel.entries) {
                        val key = MixerKey(ui.band, channel)
                        LabeledSlider(
                            stringResource(mixerLabel(channel)), ui.edit.level(key), -1f,
                            onChange = { ui.change(ui.edit.with(key, it), true) },
                        )
                    }
                }
            }
        }
    }
}

/** Hue, Saturation and Luminance for the open Colour Mixer band. */
@Composable
private fun MixerChips(ui: EditorUi) {
    ChipRow {
        for (channel in MixerChannel.entries) {
            EditorChip(
                stringResource(mixerLabel(channel)), selected = channel == ui.mixerChannel, onClick = { ui.onMixerChannel(channel) },
                detail = amountText((ui.edit.level(MixerKey(ui.band, channel)) * 100).toInt()),
            )
        }
    }
}

/** The curve editor for the open channel, at the phone's size. */
@Composable
private fun CurveBox(ui: EditorUi, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = CurveHeight, side: androidx.compose.ui.unit.Dp = 20.dp) {
    // Liquid Glass: the curve on a glass panel instead of its own dark box.
    val backdrop = LocalEditorBackdrop.current?.takeIf { !com.subhashh.lumen.ui.theme.Lumen.material }
    CurveEditor(
        points = ui.edit.curve(ui.curveChannel),
        color = curveColor(ui.curveChannel),
        histogram = ui.histogram,
        onChange = { points, continuous -> ui.change(ui.edit.with(ui.curveChannel, points), continuous) },
        framed = backdrop == null,
        modifier = modifier.fillMaxWidth().height(height).padding(horizontal = side)
            .then(if (backdrop != null) Modifier.glass(backdrop, RoundedCornerShape(16.dp)) else Modifier),
    )
}

/** A dot in the channel's colour: white for all of them together. */
private fun curveSwatch(channel: CurveChannel): Color = when (channel) {
    CurveChannel.Rgb -> Color.White
    CurveChannel.Red -> Color(0xFFFF453A)
    CurveChannel.Green -> Color(0xFF30D158)
    CurveChannel.Blue -> Color(0xFF0A84FF)
}

/** Crop and Fit share a tab: a switch between them over the chosen one's controls. */
@Composable
private fun FrameTool(ui: EditorUi) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val modes = listOf(EditorTool.Crop, EditorTool.Fit)
        if (com.subhashh.lumen.ui.theme.Lumen.material) {
            SegmentedRow(modes, ui.tool, { stringResource(it.label) }, ui.onTool, Modifier.padding(horizontal = 16.dp))
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (mode in modes) EditorChip(stringResource(mode.label), selected = mode == ui.tool, onClick = { ui.onTool(mode) }, icon = mode.icon)
            }
        }
        if (ui.tool == EditorTool.Fit) FitPanel(ui.edit, ui.change) else CropControls(ui)
    }
}

@Composable
private fun CropControls(ui: EditorUi) = CropPanel(
    edit = ui.edit,
    shape = ui.shape,
    tall = ui.tall,
    onEdit = { ui.change(it, false) },
    onSlide = { ui.change(it, true) },
    onShape = ui.onShape,
)

@Composable
private fun GlassRound(backdrop: Backdrop, icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).pressable(onClick, shape = CircleShape).glass(backdrop, CircleShape)
            .semantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White) }
}

/** The glass capsule with undo and redo (and compare, wide), and Reset or Revert when there is one. */
@Composable
private fun GlassHistory(ui: EditorUi, backdrop: Backdrop, compare: Boolean) {
    Row(
        Modifier.height(48.dp).glass(backdrop, RoundedCornerShape(24.dp)).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassCapsuleIcon(EditorIcons.Undo, stringResource(R.string.editor_undo), ui.canUndo, ui.onUndo)
        GlassCapsuleIcon(EditorIcons.Redo, stringResource(R.string.editor_redo), ui.canRedo, ui.onRedo)
        if (compare) {
            val label = stringResource(R.string.editor_compare_original)
            Box(
                Modifier.size(44.dp).holdToCompare(ui.onCompare).semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { Icon(EditorIcons.Compare, null, tint = Color.White) }
        }
        ui.resetLabel?.let { label ->
            Text(
                label, color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp,
                modifier = Modifier.clip(CircleShape).pressable(ui.onReset, shape = CircleShape).padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun GlassCapsuleIcon(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).pressable(onClick, enabled = enabled, shape = CircleShape)
            .semantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (enabled) Color.White else Color.White.copy(alpha = 0.35f)) }
}

/** Save: a round button in the accent with a check, dim until there's something to save. */
@Composable
private fun SaveRound(ui: EditorUi) {
    val label = stringResource(R.string.common_save)
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (ui.changed) Color(0xFF0A84FF) else Color.White.copy(alpha = 0.14f))
            .pressable(ui.onSave, enabled = ui.changed, shape = CircleShape)
            .semantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Icon(EditorIcons.Check, null, tint = if (ui.changed) Color.White else Color.White.copy(alpha = 0.4f)) }
}
