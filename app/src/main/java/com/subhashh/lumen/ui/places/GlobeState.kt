package com.subhashh.lumen.ui.places

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.subhashh.lumen.data.GeoPoint
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Which way the globe is turned and how close it is. Collections' small globe and the full screen
 * share one, so it opens turned the way it was left. Read while drawing only: turning it redraws,
 * and recomposes nothing.
 */
@Stable
class GlobeState {
    var latitude by mutableDoubleStateOf(20.0)
        private set
    var longitude by mutableDoubleStateOf(0.0)
        private set
    /** 1: the whole globe. The small globe is always shown whole. */
    var zoom by mutableFloatStateOf(1f)
        private set
    /** Turned by hand: it stays there, rather than following where the photos are. */
    var touched = false
        private set

    /** Between the small globe and the full screen. */
    val flight = GlobeFlight()
    /** The places' photos, small, by version: shared, so they're there from a flight's first frame. */
    internal val covers = androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.graphics.ImageBitmap>()

    private val motion = MutatorMutex()

    /** Faces [center] until it's been turned by hand. */
    fun face(center: GeoPoint) {
        if (touched) return
        latitude = center.latitude
        longitude = center.longitude
    }

    /** Stops any movement: a finger has landed on it. */
    suspend fun hold() = motion.mutate { }

    /** Whole again, as the small globe always shows it: the full screen has closed. */
    fun whole() {
        zoom = 1f
    }

    /** Moves what's under the finger by [by]; [radius] is the globe's as drawn, in the same pixels. */
    fun turn(by: Offset, radius: Float) {
        touched = true
        val degrees = 180.0 / Math.PI / radius
        // Near a pole a finger's width is most of the way round: held back there.
        longitude = wrap(longitude - by.x * degrees / cos(Math.toRadians(latitude)).coerceAtLeast(0.35))
        latitude = (latitude + by.y * degrees).coerceIn(-80.0, 80.0)
    }

    /** Closer by [by], keeping what's at [at] (from the globe's middle) under the fingers. */
    fun zoom(by: Float, at: Offset, radius: Float) {
        val before = zoom
        zoom = (zoom * by).coerceIn(1f, MaxZoom)
        val k = zoom / before
        // Only on the globe itself: a pinch beside it has nothing under it to keep.
        if (k != 1f && at.getDistance() < radius) turn(at * (1f - k), radius * k)
    }

    /** Spins on after a flick, slowing down. */
    suspend fun fling(velocity: Offset, radius: Float) {
        if (velocity.getDistance() < 60f) return
        motion.mutate {
            var last = Offset.Zero
            val speed = velocity.getDistance()
            val direction = velocity / speed
            AnimationState(0f, speed).animateDecay(exponentialDecay(frictionMultiplier = 0.9f)) {
                val now = direction * value
                turn(now - last, radius)
                last = now
            }
        }
    }

    /** Turns to [point] and closes in to [to]. */
    suspend fun fly(point: GeoPoint, to: Float, reduceMotion: Boolean) {
        touched = true
        val end = to.coerceIn(1f, MaxZoom)
        val fromLat = latitude
        val fromLon = longitude
        val fromZoom = zoom
        // The short way round.
        val turnLon = wrap(point.longitude - fromLon)
        val turnLat = point.latitude.coerceIn(-80.0, 80.0) - fromLat
        motion.mutate {
            val step = { t: Float ->
                latitude = fromLat + turnLat * t
                longitude = wrap(fromLon + turnLon * t)
                zoom = fromZoom * (end / fromZoom).pow(t)
            }
            if (reduceMotion) step(1f)
            else {
                val far = hypot(turnLon, turnLat).toFloat()
                Animatable(0f).animateTo(1f, tween((450 + far * 6).toInt().coerceAtMost(1_100), easing = FastOutSlowInEasing)) { step(value) }
            }
        }
    }

    /** What's at [at] (from the globe's middle, as drawn [radius] in size); null beside the globe. */
    fun pointAt(at: Offset, radius: Float): GeoPoint? {
        val x = (at.x / radius).toDouble()
        val y = (-at.y / radius).toDouble()
        val flat = x * x + y * y
        if (flat >= 0.98) return null
        val near = sqrt(1.0 - flat)
        val lat = Math.toRadians(latitude)
        val point = asin((near * sin(lat) + y * cos(lat)).coerceIn(-1.0, 1.0))
        return GeoPoint(Math.toDegrees(point), wrap(longitude + Math.toDegrees(atan2(x, near * cos(lat) - y * sin(lat)))))
    }

    private fun wrap(lon: Double): Double = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0

    companion object {
        /** About 1,100 km across a phone's screen: beyond this the bundled outlines look coarse. */
        const val MaxZoom = 14f
    }
}
