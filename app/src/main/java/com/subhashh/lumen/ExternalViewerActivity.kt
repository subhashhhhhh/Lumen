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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.subhashh.lumen.data.ExternalMedia
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.ui.MainScaffold
import com.subhashh.lumen.ui.OpenedPhoto
import com.subhashh.lumen.ui.hasMediaAccess
import com.subhashh.lumen.ui.library.LibraryViewModel
import com.subhashh.lumen.ui.setLumenContent
import com.subhashh.lumen.ui.viewer.ViewerScreen
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * Opens one photo or video another app handed us: "Open with Lumen" from a chat app, file
 * manager or browser, or the camera's review button. Runs in the sender's task, like other
 * gallery viewers, and closes back to it. A photo that is in the phone's library opens as it does
 * inside Lumen, with every button and menu, and with the rest of its folder either side of it, so
 * the camera's review button gives the whole camera roll to swipe through (#55). Anything else (an
 * attachment, or without photo access) opens alone, with only what works on someone else's file.
 */
class ExternalViewerActivity : ComponentActivity() {

    private sealed interface Load {
        data object Loading : Load
        data object Failed : Load
        data class Library(val opened: OpenedPhoto) : Load
        data class Alone(val item: MediaItem) : Load
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        val type = intent?.type
        setLumenContent {
            val viewModel: LibraryViewModel = viewModel()
            val load by produceState<Load>(Load.Loading, uri) {
                val id = uri?.takeIf { hasMediaAccess() }?.let { ExternalMedia.libraryId(this@ExternalViewerActivity, it) }
                val inLibrary = id?.let { viewModel.allItems.filterNotNull().first().firstOrNull { item -> item.id == it } }
                value = when {
                    inLibrary != null -> Load.Library(OpenedPhoto(inLibrary.id, inLibrary.bucketId))
                    else -> uri?.let { ExternalMedia.item(this@ExternalViewerActivity, it, type) }?.let { Load.Alone(it) } ?: Load.Failed
                }
            }
            // The library, as Lumen's own screen keeps it: read now, on coming back, and on changes.
            LifecycleResumeEffect(Unit) {
                if (hasMediaAccess()) viewModel.refresh()
                onPauseOrDispose { }
            }
            LifecycleStartEffect(Unit) {
                viewModel.watchMedia(hasMediaAccess())
                onStopOrDispose { viewModel.watchMedia(false) }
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
                    is Load.Library -> MainScaffold(
                        viewModel, pick = null, onPicked = {}, onCancelPick = {},
                        opened = state.opened,
                        onLeave = { finish() },
                    )
                    is Load.Alone -> ViewerScreen(
                        items = listOf(state.item),
                        initialIndex = 0,
                        onClose = { finish() },
                        onMediaChanged = {},
                        external = true,
                    )
                }
            }
        }
    }
}
