package com.subhashh.lumen

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.subhashh.lumen.data.ExternalMedia
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.MediaRepository
import com.subhashh.lumen.ui.setLumenContent
import com.subhashh.lumen.ui.viewer.ViewerScreen

/**
 * Opens one photo or video another app handed us: "Open with Lumen" from a chat app, file
 * manager or browser, or the camera's review button. Runs in the sender's task, like other
 * gallery viewers, and closes back to it. A photo that is in the phone's library opens with the
 * rest of its folder either side of it, so the camera's review button gives the whole camera
 * roll to swipe through (#55); anything else opens alone.
 */
class ExternalViewerActivity : ComponentActivity() {

    private sealed interface Load {
        data object Loading : Load
        data object Failed : Load
        data class Ready(val items: List<MediaItem>, val index: Int) : Load
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        val type = intent?.type
        setLumenContent {
            val load by produceState<Load>(Load.Loading, uri) {
                val item = uri?.let { ExternalMedia.item(this@ExternalViewerActivity, it, type) }
                val roll = item?.takeIf { ExternalMedia.isMediaStore(it.uri) }?.let { opened ->
                    // Empty without photo access: the photo then opens alone, as before.
                    val library = runCatching { MediaRepository(this@ExternalViewerActivity).loadLibrary() }.getOrDefault(emptyList())
                    ExternalMedia.roll(library, opened.id)
                }
                value = when {
                    roll != null -> Load.Ready(roll.first, roll.second)
                    item != null -> Load.Ready(listOf(item), 0)
                    else -> Load.Failed
                }
            }
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                when (val state = load) {
                    Load.Loading -> Unit
                    Load.Failed -> Text(
                        stringResource(R.string.app_cant_open_file),
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                    )
                    is Load.Ready -> ViewerScreen(
                        items = state.items,
                        initialIndex = state.index,
                        onClose = { finish() },
                        onMediaChanged = {},
                        external = true,
                    )
                }
            }
        }
    }
}
