package com.subhashh.lumen.ui.editor

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subhashh.lumen.R
import com.subhashh.lumen.ai.FaceStore
import com.subhashh.lumen.ai.LiveText
import com.subhashh.lumen.ai.TextStore
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.edit.PhotoEdit
import com.subhashh.lumen.data.edit.Redaction
import com.subhashh.lumen.data.toRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * What Redact can cover with a tap: the photo's faces (from the face index) and its lines of text
 * (Live Text's, stored or read now), each as the [Redaction] a tap adds, plus the parts of lines
 * that look like phone, card or account numbers and email addresses.
 */
internal class RedactFound(val faces: List<Redaction>, val lines: List<Redaction>, val numbers: List<Redaction>) {
    val isEmpty: Boolean get() = faces.isEmpty() && lines.isEmpty()

    companion object {
        val None = RedactFound(emptyList(), emptyList(), emptyList())

        /**
         * [item]'s faces and text. [source] is the picture being edited: when it's a kept original
         * (an earlier Replace), the indexes describe the edited file instead, so only text read
         * from [source] itself is offered.
         */
        suspend fun of(context: Context, item: MediaItem, source: MediaItem, fromOriginal: Boolean): RedactFound = withContext(Dispatchers.IO) {
            val faces = if (fromOriginal) emptyList() else runCatching {
                val store = FaceStore.of(context)
                // Only faces found in the file as it is now: if it changed since (edited in another
                // app), the boxes could sit beside the faces and leave them showing.
                if (store.indexed()[item.id] != item.toRef().modified) return@runCatching emptyList()
                store.facesIn(item.id).filter { it.atMs == null }.map { face ->
                    val (l, t, r, b) = face.box
                    // A little bigger than the detector's box: hair, ears and the chin's edge.
                    val gx = (r - l) * FaceGrow
                    val gy = (b - t) * FaceGrow
                    Redaction.box(Redaction.Target.Face, l - gx, t - gy * 1.5f, r + gx, b + gy, oval = true, fill = Redaction.Fill.Pixelate)
                }
            }.getOrDefault(emptyList())
            val text = runCatching {
                val ref = (if (fromOriginal) source else item).toRef()
                val (stored, known) = if (fromOriginal) null to TextStore.Known.NotRead else LiveText.stored(context, ref)
                stored ?: if (known == TextStore.Known.NoText) null else LiveText.read(context, ref, persist = false)
            }.getOrNull()
            val lines = ArrayList<Redaction>()
            val numbers = ArrayList<Redaction>()
            if (text != null && text.width > 0 && text.height > 0) {
                for (line in text.lines) {
                    lines += Redaction.textLine(line.corners, text.width, text.height)
                    for (span in sensitiveSpans(line.text)) {
                        val from = line.starts.getOrNull(span.first) ?: continue
                        val to = line.ends.getOrNull(span.last) ?: continue
                        numbers += Redaction.textLine(along(line.corners, from, to), text.width, text.height)
                    }
                }
            }
            RedactFound(faces, lines, numbers)
        }

        /** How much bigger than the face detector's box a covered face is, each side. */
        private const val FaceGrow = 0.12f

        /** Email addresses, and UPI IDs (name@okaxis, 98xxxxxx@ybl), which have no dot after the @. */
        private val Email = Regex("""[\w.+-]+@[A-Za-z][\w-]*(\.[\w-]+)*""")
        /** A run of digits with the separators numbers are written with: phones, cards, accounts. */
        private val Digits = Regex("""\+?\d[\d \-.()/]*\d""")

        /**
         * Character ranges in [text] that look private: email addresses, and runs of six digits or
         * more (phone, card, account and ID numbers; shorter ones are mostly dates and prices).
         */
        fun sensitiveSpans(text: String): List<IntRange> {
            val spans = ArrayList<IntRange>()
            for (m in Email.findAll(text)) spans += m.range
            for (m in Digits.findAll(text)) {
                if (m.value.count(Char::isDigit) >= 6 && spans.none { it.first <= m.range.last && m.range.first <= it.last }) spans += m.range
            }
            return spans.sortedBy { it.first }
        }

        /** A line's corners cut down to the part from [from] to [to] along it (0–1). */
        fun along(corners: FloatArray, from: Float, to: Float): FloatArray {
            fun lerp(a: Int, b: Int, t: Float) = corners[a] + (corners[b] - corners[a]) * t
            return floatArrayOf(
                lerp(0, 2, from), lerp(1, 3, from), // top, from
                lerp(0, 2, to), lerp(1, 3, to), // top, to
                lerp(6, 4, to), lerp(7, 5, to), // bottom, to
                lerp(6, 4, from), lerp(7, 5, from), // bottom, from
            )
        }
    }
}

/** Whether [a] and [b] cover the same place (a face's fill may differ). */
internal fun samePlace(a: Redaction, b: Redaction): Boolean =
    a.target == b.target && abs(a.x0 - b.x0) < 1e-5f && abs(a.y0 - b.y0) < 1e-5f &&
        abs(a.x1 - b.x1) < 1e-5f && abs(a.y1 - b.y1) < 1e-5f && abs(a.x2 - b.x2) < 1e-5f && abs(a.y2 - b.y2) < 1e-5f

/** Whether every one of [these] is covered in [edit]. */
internal fun allCovered(edit: PhotoEdit, these: List<Redaction>): Boolean =
    these.isNotEmpty() && these.all { r -> edit.redactions.any { samePlace(it, r) } }

/** [edit] with all of [these] covered, or, if they all already are, none of them. */
internal fun toggledAll(edit: PhotoEdit, these: List<Redaction>, faceFill: Redaction.Fill, strength: Float = Redaction.DefaultStrength): PhotoEdit =
    if (allCovered(edit, these)) {
        edit.copy(redactions = edit.redactions.filterNot { r -> these.any { samePlace(it, r) } })
    } else {
        val missing = these.filter { r -> edit.redactions.none { samePlace(it, r) } }.map { styled(it, faceFill, strength) }
        edit.copy(redactions = (edit.redactions + missing).take(Redaction.Max))
    }

/** [edit] with [r] covered, or uncovered if it already is. */
internal fun toggled(edit: PhotoEdit, r: Redaction, faceFill: Redaction.Fill, strength: Float = Redaction.DefaultStrength): PhotoEdit =
    if (edit.redactions.any { samePlace(it, r) }) edit.copy(redactions = edit.redactions.filterNot { samePlace(it, r) })
    else edit.copy(redactions = (edit.redactions + styled(r, faceFill, strength)).take(Redaction.Max))

private fun styled(r: Redaction, faceFill: Redaction.Fill, strength: Float) = if (r.target != Redaction.Target.Text) r.copy(fill = faceFill, strength = strength) else r

/** Whether the upright photo point ([x], [y], fractions) is inside [r]'s place. */
internal fun Redaction.contains(x: Float, y: Float): Boolean {
    val ux = x1 - x0; val uy = y1 - y0
    val vx = x2 - x0; val vy = y2 - y0
    val det = ux * vy - uy * vx
    if (abs(det) < 1e-12f) return false
    val px = x - x0; val py = y - y0
    val u = (px * vy - py * vx) / det
    val v = (ux * py - uy * px) / det
    return if (oval) (2 * u - 1) * (2 * u - 1) + (2 * v - 1) * (2 * v - 1) <= 1f else u in 0f..1f && v in 0f..1f
}

/**
 * The covered place or the found face or line under a tap, smallest first (a face inside a
 * hand-drawn box gets the face), or null.
 */
internal fun redactionAt(edit: PhotoEdit, found: RedactFound, x: Float, y: Float): Redaction? {
    val candidates = edit.redactions + found.faces + found.lines + found.numbers
    return candidates.filter { it.contains(x, y) }.minByOrNull { abs((it.x1 - it.x0) * (it.y2 - it.y0) - (it.y1 - it.y0) * (it.x2 - it.x0)) }
}

/**
 * Redact: All Faces, All Text, Numbers and Emails (or what isn't on this photo, left out), and how
 * faces are covered. Faces and lines are also tapped on the photo; a drag draws a box.
 */
@Composable
internal fun RedactPanel(ui: EditorUi) {
    val found = ui.redactFound
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // What was found, to cover all at once; a box drawn on the photo covers anything else.
        ChipRow {
            if (found == null) {
                EditorTile(stringResource(R.string.editor_redact_finding_short), selected = false, onClick = {}, icon = EditorIcons.Face)
            } else {
                if (found.faces.isNotEmpty()) {
                    EditorTile(stringResource(R.string.editor_redact_all_faces), selected = allCovered(ui.edit, found.faces), icon = EditorIcons.Face, onClick = {
                        ui.change(toggledAll(ui.edit, found.faces, ui.faceFill, ui.redactStrength), false)
                    })
                }
                if (found.lines.isNotEmpty()) {
                    EditorTile(stringResource(R.string.editor_redact_all_text), selected = allCovered(ui.edit, found.lines), icon = EditorIcons.Lines, onClick = {
                        ui.change(toggledAll(ui.edit, found.lines, ui.faceFill, ui.redactStrength), false)
                    })
                }
                if (found.numbers.isNotEmpty()) {
                    EditorTile(stringResource(R.string.editor_redact_numbers_short), selected = allCovered(ui.edit, found.numbers), icon = EditorIcons.Number, onClick = {
                        ui.change(toggledAll(ui.edit, found.numbers, ui.faceFill, ui.redactStrength), false)
                    })
                }
            }
            if (ui.edit.isRedacted) {
                EditorTile(stringResource(R.string.editor_redact_clear), selected = false, icon = EditorIcons.Close, onClick = {
                    ui.change(ui.edit.copy(redactions = emptyList()), false)
                })
            }
        }
        if (found != null && found.faces.isEmpty() && found.lines.isEmpty()) {
            androidx.compose.material3.Text(
                stringResource(R.string.editor_redact_draw),
                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f),
                fontSize = 14.sp,
            )
        }
        // How faces and drawn boxes are covered (text is always a solid box).
        ChipRow {
            for ((fill, label) in FaceFills) {
                EditorChip(stringResource(label), selected = ui.faceFill == fill, icon = fillIcon(fill), onClick = {
                    ui.onFaceFill(fill)
                    val restyled = ui.edit.redactions.map { if (it.target != Redaction.Target.Text) it.copy(fill = fill) else it }
                    if (restyled != ui.edit.redactions) ui.change(ui.edit.copy(redactions = restyled), false)
                })
            }
        }
        // How strongly pixelation or blur hides (never below a safe minimum); a box is a box.
        if (ui.faceFill != Redaction.Fill.Solid) {
            LabeledSlider(
                stringResource(R.string.editor_redact_strength), ui.redactStrength, 0f,
                onChange = { strength ->
                    ui.onRedactStrength(strength)
                    val restyled = ui.edit.redactions.map { if (it.target != Redaction.Target.Text) it.copy(strength = strength) else it }
                    if (restyled != ui.edit.redactions) ui.change(ui.edit.copy(redactions = restyled), true)
                },
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
}

/**
 * Redact on a wide panel: what was found as tiles (each covers all of its kind), how to cover,
 * the strength, how to cover anything else, and Clear.
 */
@Composable
internal fun WideRedactPanel(ui: EditorUi) {
    val found = ui.redactFound
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        val kinds = found?.let {
            buildList {
                if (it.faces.isNotEmpty()) add(Triple(R.string.editor_redact_all_faces, EditorIcons.Face, it.faces))
                if (it.lines.isNotEmpty()) add(Triple(R.string.editor_redact_all_text, EditorIcons.Lines, it.lines))
                if (it.numbers.isNotEmpty()) add(Triple(R.string.editor_redact_numbers_short, EditorIcons.Number, it.numbers))
            }
        }
        // Nothing found: no FIND section at all, rather than a name over nothing.
        if (kinds == null || kinds.isNotEmpty()) WideSection(stringResource(R.string.editor_redact_find)) {
            if (kinds == null) {
                WideGrid(3, 1) { _, modifier -> WideTile(stringResource(R.string.editor_redact_finding_short), false, {}, modifier, icon = EditorIcons.Face, height = 72.dp, enabled = false) }
            } else {
                WideGrid(3, kinds.size) { i, modifier ->
                    val (label, icon, these) = kinds[i]
                    WideTile(stringResource(label), allCovered(ui.edit, these), { ui.change(toggledAll(ui.edit, these, ui.faceFill, ui.redactStrength), false) }, modifier, icon = icon, height = 72.dp)
                }
            }
        }
        WideSection(stringResource(R.string.editor_redact_cover), gap = 14.dp) {
            WideSegments(FaceFills.map { it.first }, ui.faceFill, { fill -> stringResource(FaceFills.first { it.first == fill }.second) }, { fill ->
                ui.onFaceFill(fill)
                val restyled = ui.edit.redactions.map { if (it.target != Redaction.Target.Text) it.copy(fill = fill) else it }
                if (restyled != ui.edit.redactions) ui.change(ui.edit.copy(redactions = restyled), false)
            }, icon = { fillIcon(it) })
            if (ui.faceFill != Redaction.Fill.Solid) {
                LabeledSlider(
                    stringResource(R.string.editor_redact_strength), ui.redactStrength, 0f,
                    onChange = { strength ->
                        ui.onRedactStrength(strength)
                        val restyled = ui.edit.redactions.map { if (it.target != Redaction.Target.Text) it.copy(strength = strength) else it }
                        if (restyled != ui.edit.redactions) ui.change(ui.edit.copy(redactions = restyled), true)
                    },
                )
            }
        }
        androidx.compose.material3.Text(stringResource(R.string.editor_redact_draw), color = wideQuiet(), fontSize = 14.sp)
        if (ui.edit.isRedacted) {
            WideButton(stringResource(R.string.editor_redact_clear), EditorIcons.Delete, { ui.change(ui.edit.copy(redactions = emptyList()), false) }, Modifier.fillMaxWidth(), danger = true)
        }
    }
}

private fun fillIcon(fill: Redaction.Fill) = when (fill) {
    Redaction.Fill.Pixelate -> EditorIcons.Pixelate
    Redaction.Fill.Blur -> EditorIcons.Blur
    Redaction.Fill.Solid -> EditorIcons.Block
}

private val FaceFills = listOf(
    Redaction.Fill.Pixelate to R.string.editor_redact_pixelate,
    Redaction.Fill.Blur to R.string.editor_redact_blur,
    Redaction.Fill.Solid to R.string.editor_redact_box,
)

/**
 * Redact's outlines over the photo: each found face and line not covered yet (so they can be
 * found and tapped), and the box being drawn. [toScreen] maps the upright photo's fractions.
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRedactOutlines(
    found: RedactFound,
    edit: PhotoEdit,
    toScreen: com.subhashh.lumen.data.edit.gl.Affine,
    drawing: Pair<androidx.compose.ui.geometry.Offset, androidx.compose.ui.geometry.Offset>?,
) {
    val line = 1.5.dp.toPx()
    val shadow = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f)
    val white = androidx.compose.ui.graphics.Color.White
    fun at(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(
        toScreen.mapX(x.toDouble(), y.toDouble()).toFloat(), toScreen.mapY(x.toDouble(), y.toDouble()).toFloat(),
    )
    fun outline(path: androidx.compose.ui.graphics.Path, dashed: Boolean = false) {
        val effect = if (dashed) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null
        drawPath(path, shadow, style = androidx.compose.ui.graphics.drawscope.Stroke(line * 2.5f, pathEffect = effect))
        drawPath(path, white, style = androidx.compose.ui.graphics.drawscope.Stroke(line, pathEffect = effect))
    }
    for (r in found.faces + found.lines) {
        if (edit.redactions.any { samePlace(it, r) }) continue
        val path = androidx.compose.ui.graphics.Path()
        if (r.oval) {
            for (k in 0..48) {
                val t = 2 * Math.PI * k / 48
                val u = (0.5 + 0.5 * kotlin.math.cos(t)).toFloat()
                val v = (0.5 + 0.5 * kotlin.math.sin(t)).toFloat()
                val o = at(r.x0 + u * (r.x1 - r.x0) + v * (r.x2 - r.x0), r.y0 + u * (r.y1 - r.y0) + v * (r.y2 - r.y0))
                if (k == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
            }
        } else {
            val a = at(r.x0, r.y0)
            val b = at(r.x1, r.y1)
            val d = at(r.x2, r.y2)
            val c = b + d - a
            path.moveTo(a.x, a.y); path.lineTo(b.x, b.y); path.lineTo(c.x, c.y); path.lineTo(d.x, d.y); path.close()
        }
        outline(path)
    }
    drawing?.let { (from, to) ->
        val path = androidx.compose.ui.graphics.Path().apply {
            addRect(androidx.compose.ui.geometry.Rect(minOf(from.x, to.x), minOf(from.y, to.y), maxOf(from.x, to.x), maxOf(from.y, to.y)))
        }
        drawPath(path, androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f))
        outline(path, dashed = true)
    }
}
