package com.subhashh.lumen.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subhashh.lumen.R
import com.subhashh.lumen.ai.Person
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.ui.components.pressable
import com.subhashh.lumen.ui.people.FaceAvatar
import com.subhashh.lumen.ui.theme.Lumen
import com.subhashh.lumen.ui.transition.CoverSplitImage
import com.subhashh.lumen.ui.transition.CoverTransition
import com.subhashh.lumen.ui.transition.HeroCover
import com.subhashh.lumen.ui.transition.splitCoverTop
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * A wide window's album or person page, beside the grid. A person: their face in a circle,
 * centred, the name, how many and since when, Rename and Merge, photos and videos counted, and
 * who they're often with. An album: its cover across the column, the name, how many, photos and
 * videos counted, its folder and the months it spans, and the people in it.
 */
@Composable
fun CoverSide(
    cover: HeroCover,
    items: List<MediaItem>,
    /** The person whose page this is; null for an album. */
    person: Person?,
    /** An album's folder, e.g. "DCIM/TikTok/". */
    folder: String,
    /** Other people in these photos, the most shared first. */
    together: List<Pair<Person, MediaItem>>,
    onRename: () -> Unit,
    onMerge: () -> Unit,
    onOpenPerson: (Person) -> Unit,
    transition: CoverTransition,
    statusTop: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val material = Lumen.material
    val dim = colors.onBackground.copy(alpha = 0.62f)
    val tile = if (material) colors.surfaceContainerHigh else colors.onBackground.copy(alpha = 0.09f)
    val videos = remember(items) { items.count { it.isVideo } }
    val photos = items.size - videos
    val dates = remember(items) { items.mapNotNull { it.takenAt.takeIf { t -> t > 0 } } }
    val centred = person != null
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = splitCoverTop(statusTop), bottom = 120.dp),
        horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        CoverSplitImage(cover, transition, circle = centred)
        Spacer(Modifier.height(20.dp))
        Text(
            cover.title,
            color = colors.onBackground,
            fontSize = if (material) 32.sp else 30.sp,
            lineHeight = if (material) 40.sp else 36.sp,
            fontWeight = if (material) FontWeight.Medium else FontWeight.Bold,
            textAlign = if (centred) TextAlign.Center else TextAlign.Start,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        val count = pluralStringResource(R.plurals.cover_side_items, items.size, items.size)
        val since = dates.minOrNull()?.takeIf { centred }?.let { stringResource(R.string.cover_side_since, monthYear(it)) }
        Text(
            listOfNotNull(count, since).joinToString(stringResource(R.string.main_list_separator)),
            color = dim,
            fontSize = 15.sp,
            textAlign = if (centred) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (person != null) {
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SideButton(stringResource(if (person.name == null) R.string.cover_side_add_name else R.string.cover_side_rename), tile, onRename)
                SideButton(stringResource(R.string.cover_side_merge), tile, onMerge)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Counter(photos, stringResource(R.string.data_filter_photos), tile, Modifier.weight(1f))
            Counter(videos, stringResource(R.string.data_filter_videos), tile, Modifier.weight(1f))
        }
        if (person == null) {
            Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                if (folder.isNotEmpty()) Text(folder.trimEnd('/'), color = dim, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                monthSpan(dates, stringResource(R.string.main_today))?.let { Text(it, color = dim, fontSize = 15.sp, modifier = Modifier.padding(top = 2.dp)) }
            }
        }
        if (together.isNotEmpty()) {
            Text(
                stringResource(if (person != null) R.string.cover_side_often_with else R.string.cover_side_people_in_it).uppercase(),
                color = dim,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
                modifier = Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp),
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for ((other, face) in together) {
                    Column(
                        Modifier.width(56.dp).pressable({ onOpenPerson(other) }, pressedScale = 0.94f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        FaceAvatar(other, face, Modifier.size(52.dp))
                        Text(
                            other.name.orEmpty().substringBefore(' '),
                            color = colors.onBackground,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Who else is in [items]: named people (not [person] themself) sharing at least one of them, the
 * most shared first, at most [limit]. [people] should already leave out hidden people.
 */
internal fun together(items: List<MediaItem>, people: List<Pair<Person, MediaItem>>, person: Person?, limit: Int = 8): List<Pair<Person, MediaItem>> {
    val ids = items.mapTo(HashSet()) { it.id }
    return people.asSequence()
        .filter { (p, _) -> p.name != null && p.id != person?.id }
        .map { it to it.first.mediaIds.count { id -> id in ids } }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .take(limit)
        .map { it.first }
        .toList()
}

@Composable
private fun SideButton(label: String, background: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Text(
        label,
        color = MaterialTheme.colorScheme.onBackground,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .pressable(onClick, pressedScale = 0.95f, shape = CircleShape)
            .clip(CircleShape)
            .background(background)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun Counter(value: Int, label: String, background: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(background).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(NumberFormat.getIntegerInstance().format(value), color = MaterialTheme.colorScheme.onBackground, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f), fontSize = 14.sp)
    }
}

private fun monthFormat() = SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMyyyy"), Locale.getDefault())

private fun monthYear(at: Long): String = monthFormat().format(Date(at))

/** "Mar 2024 – Nov 2026", "Mar 2024 – Today" when the newest is from this month; null when undated. */
private fun monthSpan(dates: List<Long>, today: String): String? {
    if (dates.isEmpty()) return null
    val format = monthFormat()
    val first = format.format(Date(dates.min()))
    val newest = dates.max()
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = newest }
    val thisMonth = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.MONTH) == then.get(Calendar.MONTH)
    val last = if (thisMonth) today else format.format(Date(newest))
    return if (first == last) first else "$first – $last"
}
