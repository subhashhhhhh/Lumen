package com.subhashh.lumen.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.ui.theme.Lumen
import com.subhashh.lumen.ui.transition.CoverSplitImage
import com.subhashh.lumen.ui.transition.CoverTransition
import com.subhashh.lumen.ui.transition.HeroCover
import com.subhashh.lumen.ui.transition.splitCoverTop
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A wide window's album or person page, beside the grid: the cover (what it flies into), the
 * name, how many photos and videos, and the months they span.
 */
@Composable
fun CoverSide(
    cover: HeroCover,
    items: List<MediaItem>,
    person: Boolean,
    transition: CoverTransition,
    statusTop: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val span = remember(items) { monthSpan(items) }
    Column(modifier.verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(splitCoverTop(statusTop)))
        CoverSplitImage(cover, transition, circle = person)
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 120.dp)) {
            Text(
                cover.title,
                color = colors.onBackground,
                fontSize = if (Lumen.material) 32.sp else 28.sp,
                lineHeight = if (Lumen.material) 40.sp else 34.sp,
                fontWeight = if (Lumen.material) FontWeight.Medium else FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (cover.subtitle.isNotEmpty()) {
                Text(cover.subtitle, color = colors.onBackground.copy(alpha = 0.62f), fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))
            }
            if (span != null) {
                Text(span, color = colors.onBackground.copy(alpha = 0.62f), fontSize = 15.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** "Jun 2023 – Nov 2026", or one month when they're all from it; null when empty. */
private fun monthSpan(items: List<MediaItem>): String? {
    val dated = items.filter { it.takenAt > 0 }
    if (dated.isEmpty()) return null
    val format = SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMyyyy"), Locale.getDefault())
    val first = format.format(Date(dated.minOf { it.takenAt }))
    val last = format.format(Date(dated.maxOf { it.takenAt }))
    return if (first == last) first else "$first – $last"
}
