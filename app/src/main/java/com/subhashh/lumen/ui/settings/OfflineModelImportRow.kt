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
import com.subhashh.lumen.ai.ModelImports
import com.subhashh.lumen.ai.ModelDownloads
import com.subhashh.lumen.ai.ModelPack
import com.subhashh.lumen.ui.components.Confirmation
import com.subhashh.lumen.ui.icons.LumenIcons

private object OpenModelDocuments : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).addCategory(Intent.CATEGORY_OPENABLE)
}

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
    (state as? ModelImportSession.State.Finished)?.let { finished ->
        val message = when (val outcome = finished.outcome) {
            is ModelImportSession.Outcome.Imported -> importMessage(context, outcome.result)
            else -> stringResource(R.string.smart_import_failed)
        }
        val ok = stringResource(android.R.string.ok)
        LaunchedEffect(finished) {
            onConfirm(Confirmation(title = message.substringBefore('\n'),
                message = message.substringAfter('\n', ""), confirm = ok))
            session.dismiss(finished)
        }
    }
}

@Composable
internal fun CopyModelFileListRow() {
    val context = LocalContext.current
    val title = stringResource(R.string.smart_import_copy)
    ActionRow(title = title, action = LumenIcons.Import, actionLabel = title, icon = LumenIcons.Import,
        iconColor = Blue, onAction = {
            val list = ModelPack.entries.joinToString("\n\n") { pack ->
                context.getString(packLabel(pack)) + "\n" + ModelDownloads.fileList(context, pack)
                    .joinToString("\n") { (path, url) -> "$path\n$url" }
            }
            context.getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText(title, list))
        })
}

private fun importMessage(context: Context, imported: ModelImports.Result): String = with(context) {
    imported.rejection?.let { rejection ->
        android.util.Log.w("ModelImport", "Import rejected: ${rejection.error}")
        val reason = when (rejection.error) {
            ModelImports.Error.UnknownFile -> getString(R.string.smart_import_unknown)
            ModelImports.Error.SizeMismatch -> getString(R.string.smart_import_size)
            ModelImports.Error.ChecksumMismatch -> getString(R.string.smart_import_checksum)
            ModelImports.Error.InsufficientSpace -> getString(R.string.smart_import_space)
            else -> getString(R.string.smart_import_failed)
        }
        return "${rejection.name}\n$reason"
    }
    buildString {
        append(resources.getQuantityString(R.plurals.smart_import_count, imported.verified, imported.verified))
        val ready = imported.ready.sortedBy { it.ordinal }.joinToString { getString(packLabel(it)) }
        if (ready.isNotEmpty()) append("\n" + getString(R.string.smart_import_ready, ready))
        if (imported.activationFailed) append("\n" + getString(R.string.smart_import_failed))
    }
}
