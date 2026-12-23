package com.subhashh.lumen.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.subhashh.lumen.ui.theme.LocalMotion
import com.subhashh.lumen.ui.theme.LocalStyle
import kotlinx.coroutines.delay

/*
 * How the Material 3 Expressive style moves: shapes that turn into one another, and pages whose
 * contents arrive one after the other. Nothing here does anything in Lumen's own style, and
 * Reduce Motion keeps the shapes but not the movement.
 */

/** [progress] of the way from one of Material's shapes to another, filling whatever it's given. */
private class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        morph.asCubics(progress).forEachIndexed { i, c ->
            if (i == 0) path.moveTo(c.anchor0X * size.width, c.anchor0Y * size.height)
            path.cubicTo(
                c.control0X * size.width, c.control0Y * size.height,
                c.control1X * size.width, c.control1Y * size.height,
                c.anchor1X * size.width, c.anchor1Y * size.height,
            )
        }
        path.close()
        return Outline.Generic(path)
    }

    override fun equals(other: Any?) = other is MorphShape && other.morph === morph && other.progress == progress
    override fun hashCode() = 31 * morph.hashCode() + progress.hashCode()
}

/** [rest], turning into [active] with a bounce while [on] (pressed, selected). */
@Composable
fun rememberMorphShape(rest: RoundedPolygon, active: RoundedPolygon, on: Boolean): Shape {
    val morph = remember(rest, active) { Morph(rest, active) }
    val progress by animateFloatAsState(if (on) 1f else 0f, expressiveSpatial(), label = "shapeMorph")
    return remember(morph, progress) { MorphShape(morph, progress) }
}

/** The shapes behind Settings' and Collections' icons: each icon always gets the same one. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val BadgeShapes by lazy {
    with(MaterialShapes) { listOf(Cookie9Sided, Clover4Leaf, Sunny, Cookie6Sided, Pentagon, Cookie7Sided, Gem, Cookie4Sided) }
}

/** An icon badge's shape, by the icon's [name]; round while [pressed]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun badgeShape(name: String, pressed: Boolean): Shape =
    rememberMorphShape(BadgeShapes[Math.floorMod(name.hashCode(), BadgeShapes.size)], MaterialShapes.Circle, pressed)

/** Counts a page's sections as they're first drawn, so each knows its turn to [arrive]. */
@Stable
class ArrivalOrder {
    private var next = 0
    fun take() = next++
}

val LocalArrivalOrder = staticCompositionLocalOf<ArrivalOrder?> { null }

/**
 * Rises into place when its page opens, a moment after the one before it ([index]). Once only:
 * scrolled away and back, or returned to, it's simply there. Things further down than the first
 * screenful don't wait at all.
 */
fun Modifier.arrive(index: Int): Modifier = composed {
    if (!LocalStyle.current.material || LocalMotion.current.reduce || index >= ArrivalCount) return@composed Modifier
    var arrived by rememberSaveable { mutableStateOf(false) }
    if (arrived) return@composed Modifier
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * ArrivalStep)
        rise.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 320f))
        arrived = true
    }
    Modifier.graphicsLayer {
        val p = rise.value
        alpha = (p * 1.6f).coerceIn(0f, 1f)
        translationY = 44.dp.toPx() * (1f - p)
        val scale = 0.92f + 0.08f * p
        scaleX = scale
        scaleY = scale
    }
}

private const val ArrivalCount = 10
private const val ArrivalStep = 38L

/** A jump and a wobble each time [on] turns true (a heart just given). */
@Composable
fun Modifier.popWhen(on: Boolean): Modifier {
    val still = LocalMotion.current.reduce
    val size = remember { Animatable(1f) }
    val last = remember { booleanArrayOf(on) }
    LaunchedEffect(on) {
        val given = on && !last[0]
        last[0] = on
        if (given && !still) {
            size.snapTo(0.5f)
            size.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 420f))
        } else {
            size.animateTo(1f, snap())
        }
    }
    return graphicsLayer {
        scaleX = size.value
        scaleY = size.value
    }
}
