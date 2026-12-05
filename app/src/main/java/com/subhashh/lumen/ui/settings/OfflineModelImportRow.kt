package com.subhashh.lumen.ui.settings

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.subhashh.lumen.R
import com.subhashh.lumen.ai.ModelDownloads
import com.subhashh.lumen.ai.ModelImports
import com.subhashh.lumen.ai.ModelPack
import com.subhashh.lumen.ui.components.Confirmation
import com.subhashh.lumen.ui.icons.LumenIcons
import java.io.File

private object OpenModelDocuments : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).addCategory(Intent.CATEGORY_OPENABLE)
}

/**
 * Import Models: model files (or a ZIP of them) fetched on another device, picked with the system
 * file picker and checked against the catalog like downloads. The result stays with the session
 * until its dialog is closed, so it survives leaving the page and the activity being recreated.
 */
@Composable
internal fun OfflineModelImportRow(
    session: ModelImportSession = ModelImportSession.process,
    onConfirm: (Confirmation) -> Unit,
) {
    val context = LocalContext.current
    val state by session.state.collectAsState()
    val importing = state is ModelImportSession.State.Importing
    val picker = rememberLauncherForActivityResult(OpenModelDocuments) { uris ->
        session.start(context, uris)
    }
    val title = stringResource(R.string.smart_import_files)
    ActionRow(
        title = title,
        subtitle = if (importing) stringResource(R.string.smart_import_working) else null,
        action = LumenIcons.Import,
        actionLabel = title,
        onAction = if (importing) null else ({ picker.launch(arrayOf("*/*")) }),
        icon = LumenIcons.Import,
        iconColor = Blue,
    )
    val finished = state as? ModelImportSession.State.Finished ?: return
    val ok = stringResource(android.R.string.ok)
    LaunchedEffect(finished) {
        val (heading, message) = importResult(context, finished.outcome) ?: run {
            // Cancelled: nothing to tell.
            session.dismiss(finished)
            return@LaunchedEffect
        }
        onConfirm(Confirmation(heading, message, ok, confirmOnly = true, onClose = { session.dismiss(finished) }))
    }
}

/** Share File List: each pack's files for this phone (its chip's NPU files too), names and links. */
@Composable
internal fun ShareModelFileListRow() {
    val context = LocalContext.current
    val title = stringResource(R.string.smart_import_share)
    ActionRow(title = title, action = LumenIcons.Share, actionLabel = title, icon = LumenIcons.Share,
        iconColor = Blue, onAction = {
            val list = ModelPack.entries.joinToString("\n\n") { pack ->
                context.getString(packLabel(pack)) + "\n" + ModelDownloads.fileList(context, pack)
                    .joinToString("\n") { (path, url) -> File(path).name + "\n" + url }
            }
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, list)
            context.startActivity(Intent.createChooser(send, title))
        })
}

/** The result's title and message; null when there's nothing to say (cancelled). */
internal fun importResult(context: Context, outcome: ModelImportSession.Outcome): Pair<String, String>? = with(context) {
    val failed = getString(R.string.smart_import_failed)
    when (outcome) {
        ModelImportSession.Outcome.Cancelled -> null
        ModelImportSession.Outcome.Busy -> failed to getString(R.string.smart_import_busy)
        ModelImportSession.Outcome.AccessFailed -> failed to getString(R.string.smart_import_unreadable)
        ModelImportSession.Outcome.UnexpectedFailure -> failed to getString(R.string.smart_import_unexpected)
        is ModelImportSession.Outcome.Imported -> {
            val result = outcome.result
            result.rejection?.let { rejection ->
                val reason = getString(when (rejection.error) {
                    ModelImports.Error.UnknownFile -> R.string.smart_import_unknown
                    ModelImports.Error.SizeMismatch -> R.string.smart_import_size
                    ModelImports.Error.ChecksumMismatch -> R.string.smart_import_checksum
                    ModelImports.Error.InsufficientSpace -> R.string.smart_import_space
                    ModelImports.Error.Archive -> R.string.smart_import_archive
                    ModelImports.Error.DuplicateFile -> R.string.smart_import_duplicate
                    ModelImports.Error.ReadOrWrite -> R.string.smart_import_unreadable
                    // Some models may have been left half replaced.
                    ModelImports.Error.RollbackFailed -> R.string.smart_import_rollback
                })
                return failed to getString(R.string.smart_import_rejected, rejection.name, reason)
            }
            val lines = buildList {
                fun names(packs: Collection<ModelPack>) = packs.sortedBy { it.ordinal }.joinToString { getString(packLabel(it)) }
                if (result.ready.isNotEmpty()) add(getString(R.string.smart_import_ready, names(result.ready)))
                val missing = result.incomplete - result.ready
                if (missing.isNotEmpty()) add(getString(R.string.smart_import_missing, names(missing)))
                if (result.activationFailed) add(getString(R.string.smart_import_restart))
            }
            resources.getQuantityString(R.plurals.smart_import_count, result.verified, result.verified) to lines.joinToString("\n")
        }
    }
}
