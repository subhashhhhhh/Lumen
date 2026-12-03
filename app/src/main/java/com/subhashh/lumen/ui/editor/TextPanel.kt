package com.subhashh.lumen.ui.editor

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign as ComposeAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subhashh.lumen.R
import com.subhashh.lumen.ui.components.pressable
import com.subhashh.lumen.data.edit.TextAlign
import com.subhashh.lumen.data.edit.TextFont
import com.subhashh.lumen.data.edit.TextOverlay
import com.subhashh.lumen.data.edit.TextOverlays
import com.subhashh.lumen.data.edit.TextStyle
import kotlin.math.cos
import kotlin.math.sin

/** Text being typed: a new one ([index] null) or the edit's text at [index]. */
internal data class TextTyping(val index: Int?, val overlay: TextOverlay)

/** The colours text can take, as Instagram's first row offers them. */
internal val TextColors = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00, 0xFF34C759, 0xFF0A84FF, 0xFFAF52DE, 0xFFFF2D92,
).map { it.toInt() }

@StringRes
internal fun fontLabel(font: TextFont): Int = when (font) {
    TextFont.Classic -> R.string.editor_font_classic
    TextFont.Strong -> R.string.editor_font_strong
    TextFont.Typewriter -> R.string.editor_font_typewriter
    TextFont.Neon -> R.string.editor_font_neon
    TextFont.Handwriting -> R.string.editor_font_handwriting
    TextFont.Serif -> R.string.editor_font_serif
    TextFont.Bubbly -> R.string.editor_font_bubbly
    TextFont.Marker -> R.string.editor_font_marker
}

/**
 * Text on a wide panel: the fonts as a grid (a new text in one, or the chosen text changed to it),
 * and for the chosen text its colour, style and alignment, then Add Text, Edit and Delete.
 */
@Composable
internal fun WideTextPanel(ui: EditorUi) {
    val context = LocalContext.current
    val selected = ui.selectedText?.takeIf { it in ui.edit.texts.indices }
    val chosen = selected?.let { ui.edit.texts[it] }
    fun restyle(next: TextOverlay) {
        val i = selected ?: return
        ui.change(ui.edit.copy(texts = ui.edit.texts.toMutableList().also { it[i] = next }), false)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        WideSection(stringResource(R.string.editor_text_font)) {
            val fonts = TextFont.entries
            WideGrid(4, fonts.size) { i, modifier ->
                val font = fonts[i]
                val family = remember(font) { FontFamily(TextOverlays.typeface(context, font)) }
                WideTile(stringResource(fontLabel(font)), chosen?.font == font, {
                    if (chosen != null) restyle(chosen.copy(font = font)) else ui.onAddText(font)
                }, modifier, height = 72.dp, smallLabel = true) { ink -> Text("Aa", color = ink, fontFamily = family, fontSize = 24.sp, maxLines = 1) }
            }
        }
        if (chosen != null) {
            WideSection(stringResource(R.string.editor_text_colour)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (color in TextColors) {
                        val on = color == chosen.color
                        Box(
                            Modifier
                                .size(30.dp)
                                .border(if (on) 3.dp else 1.dp, if (on) EditorAccent else Color.White.copy(alpha = 0.35f), CircleShape)
                                .padding(if (on) 4.dp else 1.dp)
                                .background(Color(color), CircleShape)
                                .pressable({ restyle(chosen.copy(color = color)) }, pressedScale = 0.9f, shape = CircleShape),
                        )
                    }
                }
            }
            WideSection(stringResource(R.string.editor_text_style)) {
                WideSegments(TextStyle.entries, chosen.style, { stringResource(styleLabel(it)) }, { restyle(chosen.copy(style = it)) })
            }
            WideSection(stringResource(R.string.editor_text_align)) {
                WideSegments(
                    com.subhashh.lumen.data.edit.TextAlign.entries, chosen.align,
                    { stringResource(when (it) { TextAlign.Left -> R.string.editor_text_align_left; TextAlign.Center -> R.string.editor_text_align_centre; TextAlign.Right -> R.string.editor_text_align_right }) },
                    { restyle(chosen.copy(align = it)) },
                    icon = { when (it) { TextAlign.Left -> EditorIcons.AlignLeft; TextAlign.Center -> EditorIcons.AlignCenter; TextAlign.Right -> EditorIcons.AlignRight } },
                    iconOnly = true,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton(stringResource(R.string.editor_text_add), EditorIcons.Add, { ui.onAddText(null) }, Modifier.weight(1f), primary = true)
            if (selected != null) {
                WideButton(stringResource(R.string.editor_text_edit), EditorIcons.Pencil, { ui.onEditText(selected) }, Modifier.weight(1f))
                WideButton(null, EditorIcons.Delete, {
                    ui.onSelectText(null)
                    ui.change(ui.edit.copy(texts = ui.edit.texts.filterIndexed { i, _ -> i != selected }), false)
                }, danger = true, description = stringResource(R.string.common_delete))
            }
        }
    }
}

@StringRes
private fun styleLabel(style: TextStyle): Int = when (style) {
    TextStyle.Plain -> R.string.editor_text_plain
    TextStyle.Shadow -> R.string.editor_text_shadow
    TextStyle.Box -> R.string.editor_text_box
    TextStyle.SoftBox -> R.string.editor_text_soft
}

/** Text's controls: add one, and edit or delete the one chosen on the photo. */
@Composable
internal fun TextPanel(ui: EditorUi) {
    val context = LocalContext.current
    val selected = ui.selectedText?.takeIf { it in ui.edit.texts.indices }
    val chosen = selected?.let { ui.edit.texts[it] }
    fun restyle(next: TextOverlay) {
        val i = selected ?: return
        ui.change(ui.edit.copy(texts = ui.edit.texts.toMutableList().also { it[i] = next }), false)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    // The fonts, each in its own letters: a new text in it, or the chosen text changed to it.
    ChipRow {
        for (font in TextFont.entries) {
            val family = remember(font) { FontFamily(TextOverlays.typeface(context, font)) }
            EditorTile(stringResource(fontLabel(font)), selected = chosen?.font == font, onClick = {
                if (chosen != null) restyle(chosen.copy(font = font)) else ui.onAddText(font)
            }, content = { ink -> Text("Aa", color = ink, fontFamily = family, fontSize = 22.sp, maxLines = 1) })
        }
    }
    if (chosen != null) {
        ChipRow {
            for (color in TextColors) {
                val on = color == chosen.color
                Box(
                    Modifier
                        .size(30.dp)
                        .border(if (on) 3.dp else 2.dp, Color.White, CircleShape)
                        .padding(if (on) 5.dp else 2.dp)
                        .background(Color(color), CircleShape)
                        .pressable({ restyle(chosen.copy(color = color)) }, pressedScale = 0.9f, shape = CircleShape),
                )
            }
        }
    }
    ChipRow {
        EditorChip(stringResource(R.string.editor_text_add), selected = false, onClick = { ui.onAddText(null) }, icon = EditorIcons.Add)
        if (selected != null) {
            EditorChip(stringResource(R.string.editor_text_edit), selected = false, onClick = { ui.onEditText(selected) }, icon = EditorIcons.Pencil)
            EditorChip(stringResource(R.string.common_delete), selected = false, icon = EditorIcons.Delete, onClick = {
                ui.onSelectText(null)
                ui.change(ui.edit.copy(texts = ui.edit.texts.filterIndexed { i, _ -> i != selected }), false)
            })
        }
    }
    }
}

/**
 * The typing screen, over the whole editor: the text in the middle as it will look, a row of
 * fonts (each in its own letters) and one of colours above the keyboard, and style and alignment
 * at the top. Done, Back or a tap outside the text finishes ([onDone] with the text as typed).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun TextEntry(typing: TextTyping, onDone: (TextOverlay) -> Unit) {
    val context = LocalContext.current
    var overlay by remember(typing) { mutableStateOf(typing.overlay) }
    var field by remember(typing) { mutableStateOf(TextFieldValue(typing.overlay.text, TextRange(typing.overlay.text.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(typing) { runCatching { focus.requestFocus() } }
    val finish = { onDone(overlay.copy(text = field.text)) }
    BackHandler(onBack = finish)
    // Closing the keyboard (Back) finishes, as on Instagram: the screen never stays up without it.
    val imeVisible = androidx.compose.foundation.layout.WindowInsets.isImeVisible
    var imeShown by remember { mutableStateOf(false) }
    val currentFinish by androidx.compose.runtime.rememberUpdatedState(finish)
    LaunchedEffect(imeVisible) {
        if (imeVisible) imeShown = true else if (imeShown) currentFinish()
    }
    Box(
        Modifier
            .fillMaxSize()
            // Dark enough that the editor's own buttons underneath don't show through.
            .background(Color.Black.copy(alpha = 0.88f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = finish)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val alignLabel = stringResource(R.string.editor_text_align)
                RoundButton(alignLabel, onClick = {
                    overlay = overlay.copy(align = TextAlign.entries[(overlay.align.ordinal + 1) % TextAlign.entries.size])
                }) {
                    Icon(
                        when (overlay.align) {
                            TextAlign.Left -> EditorIcons.AlignLeft
                            TextAlign.Center -> EditorIcons.AlignCenter
                            TextAlign.Right -> EditorIcons.AlignRight
                        },
                        null, tint = Color.White, modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                RoundButton(stringResource(R.string.editor_text_style), onClick = {
                    overlay = overlay.copy(style = TextStyle.entries[(overlay.style.ordinal + 1) % TextStyle.entries.size])
                }) { StyleGlyph(overlay.style) }
                Spacer(Modifier.weight(1f))
                if (com.subhashh.lumen.ui.theme.Lumen.material) {
                    androidx.compose.material3.Button(onClick = finish) { Text(stringResource(R.string.common_done)) }
                } else {
                    EditorTextButton(stringResource(R.string.common_done), Color.White, finish)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                val family = remember(overlay.font) { FontFamily(TextOverlays.typeface(context, overlay.font)) }
                val ink = when (overlay.style) {
                    TextStyle.Box -> Color(TextOverlay.onColor(overlay.color))
                    else -> Color(overlay.color or 0xFF000000.toInt())
                }
                val back = when (overlay.style) {
                    TextStyle.Box -> Color(overlay.color or 0xFF000000.toInt())
                    TextStyle.SoftBox -> Color(0x8C000000)
                    else -> Color.Transparent
                }
                BasicTextField(
                    value = field,
                    onValueChange = { field = if (it.text.length > TextOverlay.MaxLength) it.copy(text = TextOverlay.clip(it.text)) else it },
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = ink,
                        fontFamily = family,
                        fontSize = 34.sp,
                        lineHeight = 42.sp,
                        textAlign = when (overlay.align) {
                            TextAlign.Left -> ComposeAlign.Left
                            TextAlign.Center -> ComposeAlign.Center
                            TextAlign.Right -> ComposeAlign.Right
                        },
                        shadow = if (overlay.style == TextStyle.Shadow) Shadow(Color(0x99000000), Offset(0f, 3f), 10f) else null,
                    ),
                    cursorBrush = SolidColor(if (overlay.style == TextStyle.Box) ink else Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus)
                        // Taps on the text stay in the text.
                        .clickable(remember { MutableInteractionSource() }, indication = null, onClick = {}),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Box(Modifier.background(back, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 4.dp)) { inner() }
                        }
                    },
                )
            }
            ChipRow {
                for (font in TextFont.entries) {
                    val family = remember(font) { FontFamily(TextOverlays.typeface(context, font)) }
                    val chosen = font == overlay.font
                    val material = com.subhashh.lumen.ui.theme.Lumen.material
                    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
                    val onFill = when {
                        material && chosen -> scheme.onPrimary
                        material -> scheme.onSurface
                        chosen -> Color.Black
                        else -> Color.White
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                when {
                                    material && chosen -> scheme.primary
                                    material -> scheme.surfaceContainerHigh
                                    chosen -> Color.White
                                    else -> Color.White.copy(alpha = 0.14f)
                                },
                            )
                            .pressable({ overlay = overlay.copy(font = font) }, pressedScale = 0.94f, shape = RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(stringResource(fontLabel(font)), color = onFill, fontFamily = family, fontSize = 16.sp, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.size(10.dp))
            ChipRow {
                for (color in TextColors) {
                    val chosen = color == overlay.color
                    Box(
                        Modifier
                            .size(30.dp)
                            .border(if (chosen) 3.dp else 2.dp, Color.White, CircleShape)
                            .padding(if (chosen) 5.dp else 2.dp)
                            .background(Color(color), CircleShape)
                            .pressable({ overlay = overlay.copy(color = color) }, pressedScale = 0.9f, shape = CircleShape),
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
        }
    }
}

@Composable
private fun RoundButton(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .background(
                if (com.subhashh.lumen.ui.theme.Lumen.material) androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh else Color.White.copy(alpha = 0.14f),
                CircleShape,
            )
            .pressable(onClick, shape = CircleShape)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** An "A" drawn the way [style] draws text. */
@Composable
private fun StyleGlyph(style: TextStyle) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        Modifier
            .size(24.dp)
            .then(
                when (style) {
                    TextStyle.Plain, TextStyle.Shadow -> Modifier.border(1.5.dp, Color.White, shape)
                    TextStyle.Box -> Modifier.background(Color.White, shape)
                    TextStyle.SoftBox -> Modifier.background(Color.White.copy(alpha = 0.35f), shape)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "A",
            color = if (style == TextStyle.Box) Color.Black else Color.White,
            fontSize = 15.sp,
            style = androidx.compose.ui.text.TextStyle(shadow = if (style == TextStyle.Shadow) Shadow(Color.Black, Offset(0f, 2f), 4f) else null),
        )
    }
}

/** Where a text sits on the screen over an [out] box (the saved picture's place): centre, size, turn. */
internal class PlacedText(val centre: Offset, val size: Size, val rotation: Float) {
    /** Whether [at] falls on it, [slack] pixels around included. */
    fun contains(at: Offset, slack: Float): Boolean {
        val d = at - centre
        val r = Math.toRadians(-rotation.toDouble())
        val x = d.x * cos(r) - d.y * sin(r)
        val y = d.x * sin(r) + d.y * cos(r)
        return kotlin.math.abs(x) <= size.width / 2f + slack && kotlin.math.abs(y) <= size.height / 2f + slack
    }

    companion object {
        fun of(context: Context, overlay: TextOverlay, out: Rect): PlacedText {
            val (w, h) = TextOverlays.bounds(context, overlay, out.width.toInt().coerceAtLeast(1), out.height.toInt().coerceAtLeast(1))
            return PlacedText(Offset(out.left + overlay.x * out.width, out.top + overlay.y * out.height), Size(w, h), overlay.rotation)
        }
    }
}

/** The topmost of [texts] under [at] on an [out] box, or null. */
internal fun textAt(context: Context, texts: List<TextOverlay>, at: Offset, out: Rect, slack: Float): Int? =
    texts.indices.reversed().firstOrNull { i -> texts[i].text.isNotBlank() && PlacedText.of(context, texts[i], out).contains(at, slack) }

/**
 * Draws [texts] over the saved picture's place, [out], as the save draws them; [hidden] (being
 * typed) is left out, and [selected] gets a dashed outline.
 */
internal fun DrawScope.drawTexts(context: Context, texts: List<TextOverlay>, out: Rect, hidden: Int?, selected: Int?, guides: Pair<Boolean, Boolean>) {
    if (texts.isEmpty() || out.width < 1f || out.height < 1f) return
    val shown = if (hidden == null) texts else texts.filterIndexed { i, _ -> i != hidden }
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        native.save()
        native.clipRect(out.left, out.top, out.right, out.bottom)
        native.translate(out.left, out.top)
        TextOverlays.draw(context, native, shown, out.width.toInt(), out.height.toInt())
        native.restore()
    }
    val guide = Color(0xFFFFCC00)
    if (guides.first) drawLine(guide, Offset(out.center.x, out.top), Offset(out.center.x, out.bottom), strokeWidth = 1.dp.toPx())
    if (guides.second) drawLine(guide, Offset(out.left, out.center.y), Offset(out.right, out.center.y), strokeWidth = 1.dp.toPx())
    val chosen = selected?.takeIf { it != hidden }?.let(texts::getOrNull) ?: return
    if (chosen.text.isBlank()) return
    val placed = PlacedText.of(context, chosen, out)
    rotate(placed.rotation, pivot = placed.centre) {
        val pad = 6.dp.toPx()
        translate(placed.centre.x - placed.size.width / 2f - pad, placed.centre.y - placed.size.height / 2f - pad) {
            val box = Size(placed.size.width + 2 * pad, placed.size.height + 2 * pad)
            drawRoundRect(Color.Black.copy(alpha = 0.35f), size = box, cornerRadius = CornerRadius(8.dp.toPx()), style = Stroke(3.dp.toPx()))
            drawRoundRect(
                Color.White, size = box, cornerRadius = CornerRadius(8.dp.toPx()),
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
            )
        }
    }
}
