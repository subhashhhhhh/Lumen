package com.subhashh.lumen.data.edit

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where a mask applies, in the upright photo's own coordinates (before the edit's flip, turns,
 * straightening and crop), so it stays on the same part of the photo whatever the geometry.
 * Positions are fractions of the photo's width and height (0 to 1, from the top left); sizes are
 * fractions of its longer side.
 */
sealed interface MaskArea {
    /**
     * The subjects Cutout finds (people, pets, things in front): those under [picks] (x, y pairs,
     * tapped on the photo), or every one when there are none.
     */
    data class Subject(val picks: List<Float> = emptyList()) : MaskArea

    /** Everything but the subjects: those under [picks], or every one when there are none. */
    data class Background(val picks: List<Float> = emptyList()) : MaskArea

    /** The sky (a model of its own; not offered yet). */
    data object Sky : MaskArea

    /**
     * An ellipse centred at [x], [y], [width] and [height] across (half-axes, as fractions of the
     * longer side), turned [angle] degrees clockwise. Full inside, fading to nothing over the
     * outer [feather] of it.
     */
    data class Radial(val x: Float, val y: Float, val width: Float, val height: Float, val angle: Float = 0f, val feather: Float = 0.5f) : MaskArea

    /** Full at ([x0], [y0]), fading to nothing at ([x1], [y1]), across the photo. */
    data class Linear(val x0: Float, val y0: Float, val x1: Float, val y1: Float) : MaskArea
}

/** A Subject or Background mask's picked points (x, y pairs); empty for the rest. */
val MaskArea.picks: List<Float> get() = when (this) {
    is MaskArea.Subject -> picks
    is MaskArea.Background -> picks
    else -> emptyList()
}

/** The same Subject or Background mask with [picks] instead; others unchanged. */
fun MaskArea.withPicks(picks: List<Float>): MaskArea = when (this) {
    is MaskArea.Subject -> copy(picks = picks)
    is MaskArea.Background -> copy(picks = picks)
    else -> this
}

/** Subject and Background masks pick their subjects (others don't). */
val MaskArea.picksSubjects: Boolean get() = this is MaskArea.Subject || this is MaskArea.Background

/** A part of the photo with sliders of its own, added to the whole photo's. */
data class EditMask(
    val area: MaskArea,
    /** The opposite part: everything the area doesn't cover. */
    val inverted: Boolean = false,
    /** Only the moved ones; from [MaskAdjustments]. */
    val adjustments: Map<Adjustment, Float> = emptyMap(),
) {
    fun level(adjustment: Adjustment): Float = adjustments[adjustment] ?: 0f

    fun with(adjustment: Adjustment, value: Float): EditMask {
        val clamped = value.coerceIn(adjustment.min, 1f)
        return copy(adjustments = if (clamped == 0f) adjustments - adjustment else adjustments + (adjustment to clamped))
    }

    /** Needs Cutout's subject mask. */
    val usesSubjects: Boolean get() = area.picksSubjects
    val usesSky: Boolean get() = area == MaskArea.Sky

    fun encode(): String {
        val area = when (val a = area) {
            // Picks after the name ("Subject,x,y,x,y"); older versions read the name alone.
            is MaskArea.Subject -> (listOf("Subject") + a.picks.map { it.toString() }).joinToString(",")
            is MaskArea.Background -> (listOf("Background") + a.picks.map { it.toString() }).joinToString(",")
            MaskArea.Sky -> "Sky"
            is MaskArea.Radial -> "Radial," + listOf(a.x, a.y, a.width, a.height, a.angle, a.feather).joinToString(",")
            is MaskArea.Linear -> "Linear," + listOf(a.x0, a.y0, a.x1, a.y1).joinToString(",")
        }
        val sliders = adjustments.entries.joinToString("+") { (adjustment, value) -> "${adjustment.name}=$value" }
        return "$area:${if (inverted) "1" else "0"}:$sliders"
    }

    companion object {
        /** Masks in one recipe: the GPU pass has room for this many. */
        const val Max = 8

        fun decode(text: String): EditMask? = runCatching {
            val (area, inverted, sliders) = text.split(":")
            val parts = area.split(",")
            // A number that isn't finite drops the mask (coerceIn lets NaN through).
            val n = parts.drop(1).map { it.toFloat().takeIf(Float::isFinite) ?: return null }
            EditMask(
                area = when (parts[0]) {
                    "Subject" -> MaskArea.Subject(picks(n))
                    "Background" -> MaskArea.Background(picks(n))
                    "Sky" -> MaskArea.Sky
                    "Radial" -> MaskArea.Radial(n[0], n[1], n[2].coerceIn(MinSize, 4f), n[3].coerceIn(MinSize, 4f), n[4], n[5].coerceIn(0f, 1f))
                    "Linear" -> MaskArea.Linear(n[0], n[1], n[2], n[3])
                    else -> return null
                },
                inverted = inverted == "1",
                adjustments = if (sliders.isEmpty()) emptyMap() else sliders.split("+").mapNotNull { entry ->
                    val (name, value) = entry.split("=")
                    val adjustment = Adjustment.entries.firstOrNull { it.name == name }?.takeIf { it in MaskAdjustments } ?: return@mapNotNull null
                    adjustment to (value.toFloat().takeIf(Float::isFinite) ?: return@mapNotNull null).coerceIn(adjustment.min, 1f)
                }.toMap(),
            )
        }.getOrNull()

        /** A radial or linear mask's smallest size, as a fraction of the longer side. */
        const val MinSize = 0.01f

        /** Picks a Subject or Background mask keeps (one per subject at most). */
        const val MaxPicks = AiMasks.MaxSubjects

        private fun picks(n: List<Float>): List<Float> =
            n.chunked(2).filter { it.size == 2 }.take(MaxPicks).flatMap { (x, y) -> listOf(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f)) }
    }
}

/** The sliders a mask has: Light, Colour and Detail. */
val MaskAdjustments: List<Adjustment> = AdjustGroup.Light.adjustments + AdjustGroup.Colour.adjustments + AdjustGroup.Detail.adjustments

/**
 * The masks as the GPU pass reads them, and the same maths on the CPU ([weight], [local]) for the
 * fallback save and tests. Each mask's sliders are added to the whole photo's, weighted by how much
 * of the mask covers the pixel; exposure and white balance as stops.
 */
class MaskUniforms(
    val count: Int,
    /** Per mask: kind (1 radial, 2 linear, 3 subjects, 4 sky), inverted (0 or 1), feather, angle (radians). */
    val kind: FloatArray,
    /** Per mask: radial centre x, y and half-axes; linear from x, y and to x, y. */
    val geometry: FloatArray,
    /** Per mask: red, green and blue gain, in stops. */
    val stops: FloatArray,
    /** Per mask: highlights, shadows, whites, blacks. */
    val tone1: FloatArray,
    /** Per mask: contrast, brilliance, vibrance, saturation. */
    val tone2: FloatArray,
    /** Per mask: clarity, texture, sharpen, noise reduction. */
    val detail: FloatArray,
    /** Some mask needs Cutout's subject mask. */
    val usesSubjects: Boolean,
    val usesSky: Boolean,
    /** Per mask: a Subject or Background mask's picks (empty: every subject); empty for others. */
    val picks: List<List<Float>> = emptyList(),
) {
    companion object {
        val None = of(emptyList())

        fun of(masks: List<EditMask>): MaskUniforms {
            val used = masks.take(EditMask.Max)
            val n = EditMask.Max
            val kind = FloatArray(4 * n)
            val geometry = FloatArray(4 * n)
            val stops = FloatArray(3 * n)
            val tone1 = FloatArray(4 * n)
            val tone2 = FloatArray(4 * n)
            val detail = FloatArray(4 * n)
            for ((i, mask) in used.withIndex()) {
                val inverted = mask.inverted != (mask.area is MaskArea.Background)
                kind[4 * i + 1] = if (inverted) 1f else 0f
                when (val a = mask.area) {
                    is MaskArea.Radial -> {
                        kind[4 * i] = 1f
                        kind[4 * i + 2] = a.feather
                        kind[4 * i + 3] = Math.toRadians(a.angle.toDouble()).toFloat()
                        geometry[4 * i] = a.x; geometry[4 * i + 1] = a.y; geometry[4 * i + 2] = a.width; geometry[4 * i + 3] = a.height
                    }
                    is MaskArea.Linear -> {
                        kind[4 * i] = 2f
                        geometry[4 * i] = a.x0; geometry[4 * i + 1] = a.y0; geometry[4 * i + 2] = a.x1; geometry[4 * i + 3] = a.y1
                    }
                    // Which subjects (geometry x: their bits) is filled in with the model mask ([AiMasks.bits]).
                    is MaskArea.Subject, is MaskArea.Background -> kind[4 * i] = 3f
                    MaskArea.Sky -> kind[4 * i] = 4f
                }
                val exposure = 2f * mask.level(Adjustment.Exposure)
                val warmth = mask.level(Adjustment.Warmth)
                val tint = mask.level(Adjustment.Tint)
                stops[3 * i] = exposure + EditColor.WarmthStops * warmth + EditColor.TintStops / 2 * tint
                stops[3 * i + 1] = exposure - EditColor.TintStops * tint
                stops[3 * i + 2] = exposure - EditColor.WarmthStops * warmth + EditColor.TintStops / 2 * tint
                tone1[4 * i] = mask.level(Adjustment.Highlights)
                tone1[4 * i + 1] = mask.level(Adjustment.Shadows)
                tone1[4 * i + 2] = mask.level(Adjustment.Whites)
                tone1[4 * i + 3] = mask.level(Adjustment.Blacks)
                tone2[4 * i] = mask.level(Adjustment.Contrast)
                tone2[4 * i + 1] = mask.level(Adjustment.Brilliance)
                tone2[4 * i + 2] = mask.level(Adjustment.Vibrance)
                tone2[4 * i + 3] = mask.level(Adjustment.Saturation)
                detail[4 * i] = mask.level(Adjustment.Clarity)
                detail[4 * i + 1] = mask.level(Adjustment.Texture)
                detail[4 * i + 2] = mask.level(Adjustment.Sharpen)
                detail[4 * i + 3] = mask.level(Adjustment.NoiseReduction)
            }
            return MaskUniforms(
                used.size, kind, geometry, stops, tone1, tone2, detail,
                usesSubjects = used.any { it.usesSubjects },
                usesSky = used.any { it.area == MaskArea.Sky },
                picks = used.map { it.area.picks },
            )
        }

        /**
         * How much of [mask] covers the point ([x], [y]) (fractions of the upright photo), for a
         * photo [shapeX]×[shapeY] (its sides over its longer side). [ai] holds the model masks.
         * The shader's maskWeight, line for line.
         */
        fun weight(mask: EditMask, x: Float, y: Float, shapeX: Float, shapeY: Float, ai: AiMasks?): Float {
            var w = when (val a = mask.area) {
                is MaskArea.Radial -> {
                    val dx = (x - a.x) * shapeX
                    val dy = (y - a.y) * shapeY
                    val angle = Math.toRadians(a.angle.toDouble())
                    val s = sin(angle).toFloat()
                    val c = cos(angle).toFloat()
                    val u = (c * dx + s * dy) / max(a.width, 1e-4f)
                    val v = (-s * dx + c * dy) / max(a.height, 1e-4f)
                    1f - smoothstep(1f - a.feather, 1f + 1e-3f, sqrt(u * u + v * v))
                }
                is MaskArea.Linear -> {
                    val ax = a.x0 * shapeX; val ay = a.y0 * shapeY
                    val bx = a.x1 * shapeX - ax; val by = a.y1 * shapeY - ay
                    val t = ((x * shapeX - ax) * bx + (y * shapeY - ay) * by) / max(bx * bx + by * by, 1e-8f)
                    1f - smoothstep(0f, 1f, t)
                }
                // Without the model's mask, a model-based mask covers nothing, inverted or not:
                // a Background's sliders must never land on the people.
                is MaskArea.Subject, is MaskArea.Background -> {
                    val subjects = ai?.takeIf { it.subjects != null } ?: return 0f
                    val bits = subjects.bits(a.picks)
                    if (bits != 0 && !subjects.picked(bits, x, y)) 0f else subjects.subject(x, y)
                }
                MaskArea.Sky -> ai?.takeIf { it.skies != null }?.sky(x, y) ?: return 0f
            }
            if (mask.inverted != (mask.area is MaskArea.Background)) w = 1f - w
            return w
        }

        /** [base] with each of [masks] added at its [weights] (one per mask, 0 to 1). */
        fun local(base: EditColor.Params, masks: List<EditMask>, weights: FloatArray): EditColor.Params {
            val u = of(masks)
            val gain = base.gain.copyOf()
            var highlights = base.highlights; var shadows = base.shadows; var whites = base.whites; var blacks = base.blacks
            var contrast = base.contrast; var brilliance = base.brilliance; var vibrance = base.vibrance; var saturation = base.saturation
            for (i in 0 until u.count) {
                val w = weights[i]
                if (w <= 0f) continue
                for (c in 0..2) gain[c] *= 2f.pow(u.stops[3 * i + c] * w)
                highlights += u.tone1[4 * i] * w; shadows += u.tone1[4 * i + 1] * w
                whites += u.tone1[4 * i + 2] * w; blacks += u.tone1[4 * i + 3] * w
                contrast += u.tone2[4 * i] * w; brilliance += u.tone2[4 * i + 1] * w
                vibrance += u.tone2[4 * i + 2] * w; saturation += u.tone2[4 * i + 3] * w
            }
            fun limit(x: Float) = x.coerceIn(-ToneLimit, ToneLimit)
            return EditColor.Params(
                gain, limit(highlights), limit(shadows), limit(whites), limit(blacks), limit(contrast), limit(brilliance),
                limit(vibrance), limit(saturation), base.mixer, base.curves, base.matrix, base.look, base.lookStrength,
            )
        }

        /** A slider plus its masks' never goes past this either way. */
        const val ToneLimit = 2f

        private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}

/**
 * The model-made masks of one photo, upright and stretched over it: [subjects] (Cutout, every
 * subject) and later the sky, each 0 to 1, [side] pixels square. Read with [subject] and [sky],
 * bilinearly, as the GPU samples them.
 */
class AiMasks(val side: Int, val subjects: FloatArray?, val skies: FloatArray? = null) {
    companion object {
        /** Subjects told apart, biggest first (bits of one float in the shader, exact to 24). */
        const val MaxSubjects = 24

        /** [AiMasks.labels] of a subjects mask. */
        private fun label(mask: FloatArray, side: Int): ByteArray {
            val n = side * side
            val part = IntArray(n)
            val sizes = ArrayList<Int>()
            val queue = IntArray(n)
            // The connected parts above 0.5.
            for (seed in 0 until n) {
                if (part[seed] != 0 || mask[seed] <= 0.5f) continue
                val id = sizes.size + 1
                var head = 0; var tail = 0
                queue[tail++] = seed; part[seed] = id
                while (head < tail) {
                    val i = queue[head++]
                    val ix = i % side
                    if (ix > 0 && part[i - 1] == 0 && mask[i - 1] > 0.5f) { part[i - 1] = id; queue[tail++] = i - 1 }
                    if (ix < side - 1 && part[i + 1] == 0 && mask[i + 1] > 0.5f) { part[i + 1] = id; queue[tail++] = i + 1 }
                    if (i >= side && part[i - side] == 0 && mask[i - side] > 0.5f) { part[i - side] = id; queue[tail++] = i - side }
                    if (i + side < n && part[i + side] == 0 && mask[i + side] > 0.5f) { part[i + side] = id; queue[tail++] = i + side }
                }
                sizes += tail
            }
            // Numbered by size; specks (under 0.05% of the photo) and those past MaxSubjects get none.
            val number = IntArray(sizes.size + 1)
            sizes.indices.filter { sizes[it] >= n / 2000 }.sortedByDescending { sizes[it] }.take(MaxSubjects)
                .forEachIndexed { rank, part -> number[part + 1] = rank + 1 }
            val out = ByteArray(n)
            var tail = 0
            for (i in 0 until n) {
                val l = number[part[i]]
                if (l != 0) { out[i] = l.toByte(); queue[tail++] = i }
            }
            // The soft edges (still a little covered) take the nearest subject's number, growing out from each.
            var head = 0
            while (head < tail) {
                val i = queue[head++]
                val l = out[i]
                val ix = i % side
                for (j in intArrayOf(if (ix > 0) i - 1 else -1, if (ix < side - 1) i + 1 else -1, i - side, i + side)) {
                    if (j < 0 || j >= n || out[j].toInt() != 0 || mask[j] <= 0.01f) continue
                    out[j] = l; queue[tail++] = j
                }
            }
            return out
        }

        /** Subjects and sky ((side, values) each, either may be missing) at one size: the larger. */
        fun of(subjects: Pair<Int, FloatArray>?, sky: Pair<Int, FloatArray>?): AiMasks? {
            val side = maxOf(subjects?.first ?: 0, sky?.first ?: 0)
            if (side == 0) return null
            return AiMasks(side, subjects?.let { resized(it, side) }, sky?.let { resized(it, side) })
        }

        private fun resized(mask: Pair<Int, FloatArray>, side: Int): FloatArray {
            val (from, values) = mask
            if (from == side) return values
            val source = AiMasks(from, values)
            return FloatArray(side * side) { i -> source.subject((i % side + 0.5f) / side, (i / side + 0.5f) / side) }
        }
    }

    fun subject(x: Float, y: Float): Float = subjects?.let { sample(it, x, y) } ?: 0f

    /**
     * Each separate subject's number per pixel: 1 for the biggest, up to [MaxSubjects]; 0 for none.
     * A subject is a connected part of the mask above 0.5; its soft edge (hair) takes its number too.
     */
    val labels: ByteArray? by lazy { subjects?.let { label(it, side) } }

    /** The subject at or near ([x], [y]) (photo fractions): its number, or 0 if there's none close. */
    fun subjectAt(x: Float, y: Float): Int {
        val labels = labels ?: return 0
        val px = (x * side).toInt().coerceIn(0, side - 1)
        val py = (y * side).toInt().coerceIn(0, side - 1)
        val reach = maxOf(2, side / 40)
        var found = 0
        var best = Int.MAX_VALUE
        for (dy in -reach..reach) for (dx in -reach..reach) {
            val sx = px + dx; val sy = py + dy
            if (sx !in 0 until side || sy !in 0 until side) continue
            val l = labels[sy * side + sx].toInt() and 0xFF
            val d = dx * dx + dy * dy
            if (l != 0 && d < best) { best = d; found = l }
        }
        return found
    }

    private val bitsCache = HashMap<List<Float>, Int>()

    /** The subjects under [picks] (x, y pairs) as bits (subject n is bit n − 1); 0 when none is on one. */
    fun bits(picks: List<Float>): Int {
        if (picks.size < 2) return 0
        return synchronized(bitsCache) {
            bitsCache.getOrPut(picks) {
                var bits = 0
                for (i in 0 until picks.size / 2) {
                    val l = subjectAt(picks[2 * i], picks[2 * i + 1])
                    if (l != 0) bits = bits or (1 shl (l - 1))
                }
                bits
            }
        }
    }

    /** Whether the pixel at ([x], [y]) belongs to one of the subjects in [bits]; read as the GPU does (nearest). */
    fun picked(bits: Int, x: Float, y: Float): Boolean {
        val labels = labels ?: return false
        val l = labels[(y * side).toInt().coerceIn(0, side - 1) * side + (x * side).toInt().coerceIn(0, side - 1)].toInt() and 0xFF
        return l != 0 && (bits shr (l - 1)) and 1 == 1
    }
    fun sky(x: Float, y: Float): Float = skies?.let { sample(it, x, y) } ?: 0f

    private fun sample(values: FloatArray, x: Float, y: Float): Float {
        val fx = (x * side - 0.5f).coerceIn(0f, side - 1f)
        val fy = (y * side - 0.5f).coerceIn(0f, side - 1f)
        val x0 = fx.toInt(); val y0 = fy.toInt()
        val x1 = minOf(x0 + 1, side - 1); val y1 = minOf(y0 + 1, side - 1)
        val tx = fx - x0; val ty = fy - y0
        val top = values[y0 * side + x0] * (1 - tx) + values[y0 * side + x1] * tx
        val bottom = values[y1 * side + x0] * (1 - tx) + values[y1 * side + x1] * tx
        return top * (1 - ty) + bottom * ty
    }

    /** As an RGBA texture's bytes: subjects in red, sky in green, each subject's number ([labels]) in blue. */
    fun rgba(): ByteArray {
        val out = ByteArray(side * side * 4)
        for (i in 0 until side * side) {
            out[4 * i] = ((subjects?.get(i) ?: 0f).coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
            out[4 * i + 1] = ((skies?.get(i) ?: 0f).coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
            out[4 * i + 2] = labels?.get(i) ?: 0
            out[4 * i + 3] = -1
        }
        return out
    }
}
