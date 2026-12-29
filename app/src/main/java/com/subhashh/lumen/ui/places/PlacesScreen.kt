package com.subhashh.lumen.ui.places

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subhashh.lumen.R
import com.subhashh.lumen.data.CollectionKeys
import com.subhashh.lumen.data.Place
import com.subhashh.lumen.ui.collections.Carousel
import com.subhashh.lumen.ui.collections.Cover
import com.subhashh.lumen.ui.collections.CoverCard
import com.subhashh.lumen.ui.collections.ScreenTitle
import com.subhashh.lumen.ui.components.isWideWindow
import com.subhashh.lumen.ui.components.pressable
import com.subhashh.lumen.ui.components.scaledColumns
import com.subhashh.lumen.ui.components.splitPages
import com.subhashh.lumen.ui.settings.groupColors
import com.subhashh.lumen.ui.theme.Lumen
import com.subhashh.lumen.ui.transition.CoverTransition
import com.subhashh.lumen.ui.transition.coverCell

/** Collections' Places: the globe, then the places with the most photos, scrolling sideways. */
@Composable
internal fun PlacesRow(places: List<Place>, coverTransition: CoverTransition, onOpen: (key: String) -> Unit, modifier: Modifier = Modifier) {
    val wide = isWideWindow()
    val material = Lumen.material
    val content: LazyListScope.() -> Unit = {
        item(key = "globe") {
            if (material) {
                Box {
                    GlobeCard(
                        places, radius = if (wide) 150.dp else 76.dp, centerY = if (wide) 130.dp else 88.dp, pin = 30.dp, counts = false,
                        onClick = { onOpen(CollectionKeys.Places) },
                        modifier = Modifier.width(if (wide) 300.dp else 176.dp).height(176.dp),
                    )
                    Text(
                        stringResource(R.string.places_globe),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 12.dp, vertical = 3.dp),
                    )
                }
            } else {
                // The name under it opens it too, as an album's does.
                Column(Modifier.width(if (wide) 300.dp else 150.dp).pressable({ onOpen(CollectionKeys.Places) }, pressedScale = 0.96f, shape = CardTouchShape)) {
                    GlobeCard(
                        places, radius = if (wide) 140.dp else 66.dp, centerY = if (wide) 120.dp else 75.dp, pin = if (wide) 32.dp else 28.dp, counts = false,
                        onClick = null,
                        modifier = Modifier.fillMaxWidth().height(150.dp),
                        corner = 12.dp,
                    )
                    CardLabel(stringResource(R.string.places_globe), null)
                }
            }
        }
        items(places.take(PlacesInRow), key = { it.key }) { place ->
            if (material) {
                CoverCard(
                    place.city.name, place.cover, Modifier.width(132.dp).height(176.dp),
                    coverModifier = Modifier.coverCell(coverTransition, place.key),
                ) { onOpen(place.key) }
            } else {
                PlaceCard(place, place.count.formatted(), coverTransition, onOpen, Modifier.width(150.dp))
            }
        }
    }
    Carousel(modifier, spacing = if (material) 8.dp else 12.dp, content = content)
}

/** Every place photos were taken, the globe above them (beside them with room for both). */
@Composable
internal fun PlacesScreen(
    places: List<Place>,
    gridState: LazyGridState,
    /** Where the page's buttons end, and what the bar at the bottom covers. */
    contentPadding: PaddingValues,
    coverTransition: CoverTransition,
    onOpen: (key: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val material = Lumen.material
    val split = splitPages()
    val top = contentPadding.calculateTopPadding()
    val bottom = contentPadding.calculateBottomPadding()
    val grid: @Composable (Modifier, PaddingValues, Int) -> Unit = { gridModifier, padding, columns ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(if (material) 8.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (material) 8.dp else 14.dp),
            modifier = gridModifier,
        ) {
            if (!split) {
                item(key = "title", span = { GridItemSpan(maxLineSpan) }) { ScreenTitle(stringResource(R.string.collections_places)) }
                item(key = "globe", span = { GridItemSpan(maxLineSpan) }) {
                    GlobeCard(
                        places, radius = 165.dp, centerY = 140.dp, pin = 42.dp, counts = true, onClick = null,
                        modifier = Modifier.fillMaxWidth().height(210.dp).padding(bottom = if (material) 6.dp else 0.dp),
                    )
                }
            }
            items(places, key = { it.key }) { place ->
                val detail = stringResource(R.string.places_country_count, place.city.country, place.count.formatted())
                if (material) {
                    CoverCard(
                        place.city.name, place.cover, Modifier.fillMaxWidth().aspectRatio(if (split) 0.8f else 186f / 212f),
                        coverModifier = Modifier.coverCell(coverTransition, place.key),
                        subtitle = detail,
                    ) { onOpen(place.key) }
                } else {
                    PlaceCard(place, detail, coverTransition, onOpen, Modifier.fillMaxWidth())
                }
            }
        }
    }
    if (split) {
        // The title stands beside the Back button; the globe keeps its place while the grid scrolls.
        Box(modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp)) {
                GlobeCard(
                    places, radius = 196.dp, centerY = null, pin = 52.dp, counts = true, onClick = null,
                    modifier = Modifier.width(420.dp).fillMaxHeight().padding(top = top, bottom = 28.dp),
                )
                Spacer(Modifier.width(20.dp))
                grid(Modifier.weight(1f).fillMaxHeight(), PaddingValues(top = top, bottom = bottom), scaledColumns(2, besides = 440.dp).coerceIn(3, 6))
            }
            Box(Modifier.padding(start = 76.dp, top = top - 66.dp)) { ScreenTitle(stringResource(R.string.collections_places)) }
        }
    } else {
        grid(modifier.fillMaxSize().padding(horizontal = 16.dp), PaddingValues(top = top, bottom = bottom), scaledColumns(2))
    }
}

/** A card with the globe in it. [centerY] null: in the middle. */
@Composable
private fun GlobeCard(
    places: List<Place>,
    radius: Dp,
    centerY: Dp?,
    pin: Dp,
    counts: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier,
    corner: Dp = if (Lumen.material) 28.dp else 16.dp,
) {
    val shape = RoundedCornerShape(corner)
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier
            .then(if (onClick != null) Modifier.pressable(onClick, pressedScale = 0.96f, shape = shape) else Modifier)
            .clip(shape)
            .background(groupColors().card),
    ) {
        Globe(places, radius, centerY ?: (maxHeight / 2), pin, counts)
    }
}

/** Lumen style: a square cover with the name and [detail] under it, like an album. */
@Composable
private fun PlaceCard(place: Place, detail: String, coverTransition: CoverTransition, onOpen: (String) -> Unit, modifier: Modifier) {
    Column(modifier.pressable({ onOpen(place.key) }, pressedScale = 0.96f, shape = CardTouchShape)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).coverCell(coverTransition, place.key).clip(Lumen.shapes.cover).background(groupColors().card)) {
            Cover(place.cover)
        }
        CardLabel(place.city.name, detail)
    }
}

@Composable
private fun CardLabel(name: String, detail: String?) {
    Text(
        name,
        color = MaterialTheme.colorScheme.onBackground,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 6.dp),
    )
    if (detail != null) {
        Text(
            detail,
            color = Lumen.colors.secondary,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

private fun Int.formatted(): String = java.text.NumberFormat.getIntegerInstance().format(this)

/** The ripple follows the cover's corners at the top; square-ish below, where the name sits. */
private val CardTouchShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 4.dp, bottomEnd = 4.dp)

private const val PlacesInRow = 12
