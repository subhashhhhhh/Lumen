package com.subhashh.lumen.ui.places

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import kotlin.math.pow

/** A globe on screen: its middle and radius, its photos' size, and how much of their counts shows (0 to 1). */
internal data class GlobeSpot(val center: Offset, val radius: Float, val pin: Float, val counts: Float)

/** Between two spots: [t] 0 is [from], 1 is [to]. The size grows by the same share each step, so it never seems to rush. */
internal fun between(from: GlobeSpot, to: GlobeSpot, t: Float) = GlobeSpot(
    center = from.center + (to.center - from.center) * t,
    radius = from.radius * (to.radius / from.radius).pow(t),
    pin = from.pin + (to.pin - from.pin) * t,
    counts = (from.counts + (to.counts - from.counts) * t).coerceIn(0f, 1f),
)

/**
 * The small globe growing into the full screen one, and back. Only the full screen's is drawn on the
 * way, starting exactly over the small one (hidden meanwhile), with its page fading in behind it.
 */
@Stable
class GlobeFlight {
    private class Home(val coordinates: LayoutCoordinates, val margin: Float, val pin: Float, val counts: Boolean)

    private val homes = HashMap<String, Home>()

    /** The page whose small globe it is: [InCollections] or [InPlaces]. */
    private var home = InCollections
    /** 0 at the small globe, 1 full screen. Read while drawing only. */
    private val progress = Animatable(1f, visibilityThreshold = 0.001f)

    /** On its way, or held part of the way by a back gesture: the page it came from is there to see. */
    var flying by mutableStateOf(false)
        private set
    /** On its way back. */
    var closing by mutableStateOf(false)
        private set

    internal fun register(home: String, coordinates: LayoutCoordinates, margin: Float, pin: Float, counts: Boolean) {
        homes[home] = Home(coordinates, margin, pin, counts)
    }

    internal fun hides(home: String) = flying && this.home == home && spot() != null

    /** Where the small globe is now, in the window; null when it's not on screen (scrolled away). */
    internal fun spot(): GlobeSpot? {
        val h = homes[home]?.takeIf { it.coordinates.isAttached } ?: return null
        val size = h.coordinates.size.toSize()
        val center = h.coordinates.positionInRoot() + Offset(size.width / 2f, size.height / 2f)
        return GlobeSpot(center, size.minDimension / 2f - h.margin, h.pin, if (h.counts) 1f else 0f)
    }

    internal val at: Float get() = progress.value

    /** The page behind the globe: there well before the globe lands, gone before it's home. */
    fun pageAlpha(): Float = if (flying) (progress.value / 0.75f).coerceIn(0f, 1f) else 1f

    /** The page's card and buttons: in as the globe lands, out as it leaves. */
    fun chrome(): Float = if (flying) ((progress.value - 0.4f) / 0.6f).coerceIn(0f, 1f) else 1f

    /** Right before the full screen opens, in the same frame. */
    suspend fun prepare(home: String) {
        this.home = home
        progress.snapTo(0f)
        closing = false
        flying = true
    }

    /**
     * After [prepare] and opening the page: grows once the page has been built and drawn (the globe
     * still over the small one). Started at once, that took the first tenth of a second out of it.
     */
    suspend fun openPrepared() {
        repeat(3) { withFrameNanos { } }
        open()
    }

    /** Grows to the full screen (from wherever it is). */
    suspend fun open() {
        closing = false
        progress.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 300f))
        flying = false
    }

    /** Held part of the way back by the back gesture. */
    suspend fun pull(home: String, by: Float) {
        this.home = home
        flying = true
        progress.snapTo(1f - 0.3f * (1f - (1f - by) * (1f - by)))
    }

    /** Shrinks back over the small globe in [home]; the page is then closed, and [finish] called in the same frame. */
    suspend fun close(home: String) {
        this.home = home
        closing = true
        flying = true
        // The page under it is composed meanwhile: its globe reports in a frame or two later.
        var frames = 0
        do withFrameNanos { } while (frames++ < 1 || (spot() == null && frames < 5))
        progress.animateTo(0f, spring(dampingRatio = 0.92f, stiffness = 320f))
    }

    suspend fun finish() {
        flying = false
        closing = false
        progress.snapTo(1f)
    }

    companion object {
        const val InCollections = "collections"
        const val InPlaces = "places"
    }
}
