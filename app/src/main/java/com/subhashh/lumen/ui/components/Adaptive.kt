package com.subhashh.lumen.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.subhashh.lumen.R
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Wide windows (tablets, desktop mode, landscape): layouts were drawn for a phone about
 * [PhoneWidth] across. Grids keep a phone's cell size by showing more columns, and lists keep a
 * readable width instead of stretching edge to edge.
 */
val PhoneWidth: Dp = 400.dp

/** The widest a list (Settings, utilities) is drawn; centred in a wider window. */
val ReadableWidth: Dp = 680.dp

/** The window's width (a desktop-mode or split-screen window, not the display's). */
@Composable
fun windowWidth(): Dp = LocalConfiguration.current.screenWidthDp.dp

/**
 * [phoneColumns] (what the person chose, pinching on a phone) for this window: the same cell size
 * as on a phone, so a 1,100 dp window shows about 14 columns where a phone shows 5. Never fewer
 * than [phoneColumns]. Pinch-to-zoom keeps stepping through the phone values.
 */
@Composable
fun scaledColumns(phoneColumns: Int, besides: Dp = 0.dp): Int {
    val width = pageWidth(besides)
    if (width <= PhoneWidth * 1.2f) return phoneColumns
    return maxOf(phoneColumns, (phoneColumns * (width / PhoneWidth)).roundToInt())
}

/**
 * The page's own width: in a wide window the right edge is the side bar's column, and [besides]
 * is anything else standing beside the page's content (an album's details column).
 */
@Composable
fun pageWidth(besides: Dp = 0.dp): Dp = windowWidth() - (if (isWideWindow()) SideRail else 0.dp) - besides

/**
 * Album and person pages put their cover in a column beside the grid: only with room for both
 * (a narrow wide window, like split screen on an unfolded phone, would squeeze the grid).
 */
@Composable
fun splitPages(): Boolean = pageWidth() >= 800.dp

/**
 * Settings shows its list and a category side by side: only with room for both. A tablet held
 * upright (660 dp, less the side bar and the list) left the category a strip of a few letters.
 */
@Composable
fun splitSettings(): Boolean = isWideWindow() && settingsFitSplit(pageWidth())

/** Whether a page [width] wide has room for the list and a phone's width less a little beside it. */
fun settingsFitSplit(width: Dp): Boolean = width >= SettingsList + 360.dp

/** The list's width when Settings is split. */
val SettingsList: Dp = 380.dp

/** Centres the content at most [ReadableWidth] wide (fills the width on a phone). */
fun Modifier.readableWidth(): Modifier = fillMaxWidth().wrapContentWidth().widthIn(max = ReadableWidth).fillMaxWidth()

/**
 * A wide window (tablet, desktop mode, an unfolded phone): the tab bar stands on the right edge,
 * its page buttons stack down the top of that edge, and the viewer's actions sit there too.
 */
@Composable
fun isWideWindow(): Boolean =
    wideWindow(windowWidth(), LocalConfiguration.current.screenHeightDp.dp, LocalLayout.current.current)

/**
 * Whether a window [width] by [height] gets the wide layout. Left to Lumen, it needs height as
 * well as width: a phone turned on its side is wide but short, and stays a phone (its video
 * controls and the side column would share the same edge). [DeviceLayout.Tablet] takes any
 * window wide enough, a sideways phone included; [DeviceLayout.Phone] never does.
 */
fun wideWindow(width: Dp, height: Dp, layout: DeviceLayout): Boolean = when (layout) {
    DeviceLayout.Phone -> false
    DeviceLayout.Tablet -> width >= WideWidth
    DeviceLayout.Auto -> width >= WideWidth && height >= WideHeight
}

val WideWidth: Dp = 600.dp

/** Shorter than this, a wide window is a phone on its side. */
val WideHeight: Dp = 480.dp

/** Settings → Appearance → Layout. */
enum class DeviceLayout(@StringRes val labelRes: Int) {
    Auto(R.string.settings_layout_auto),
    Phone(R.string.settings_layout_phone),
    Tablet(R.string.settings_layout_tablet),
}

@Immutable
class LayoutSetting(val current: DeviceLayout, val onChange: (DeviceLayout) -> Unit)

val LocalLayout = staticCompositionLocalOf { LayoutSetting(DeviceLayout.Auto) {} }

/** A wide window's right-hand column (page buttons, side bar): pages stop short of it. */
val SideRail: Dp = 108.dp
