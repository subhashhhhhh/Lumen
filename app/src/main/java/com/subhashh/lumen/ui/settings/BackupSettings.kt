package com.subhashh.lumen.ui.settings

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import com.subhashh.lumen.R
import com.subhashh.lumen.data.backup.BackupLocation
import com.subhashh.lumen.data.backup.BackupRunner
import com.subhashh.lumen.data.backup.BackupSchedule
import com.subhashh.lumen.data.backup.BackupServer
import com.subhashh.lumen.data.backup.LumenBackup
import com.subhashh.lumen.data.backup.Rclone
import com.subhashh.lumen.data.backup.ServerFolder
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.subhashh.lumen.ui.components.Confirmation
import com.subhashh.lumen.ui.components.DialogButtons
import com.subhashh.lumen.ui.components.DialogMessage
import com.subhashh.lumen.ui.components.DialogTitle
import com.subhashh.lumen.ui.components.dialogAlignment
import com.subhashh.lumen.ui.components.dialogCard
import com.subhashh.lumen.ui.icons.LumenIcons
import com.subhashh.lumen.ui.images.version
import com.subhashh.lumen.ui.theme.Lumen
import kotlinx.coroutines.launch

/**
 * Settings → Backup → Lumen Backup: set up a folder (encrypted or not), choose what goes in,
 * back up now, restore. Stage 1 covers Lumen's own data; photos and videos come next.
 */
@Composable
internal fun BackupGroup(highlight: String?, onConfirm: (Confirmation) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    val folder = remember(version) { LumenBackup.location(context) }
    val encrypted = remember(version) { context.getSharedPreferences("lumen-backup", 0).getBoolean("encrypted", false) }
    val prefs = remember { context.getSharedPreferences("lumen-backup-choices", 0) }

    var picked by remember { mutableStateOf<BackupLocation?>(null) }
    var choosingWhere by remember { mutableStateOf(false) }
    var choosingFolders by remember { mutableStateOf(false) }
    var editingLocation by remember { mutableStateOf(false) }
    // Opening or setting up a backup: a server takes a few seconds.
    var settingUp by remember { mutableStateOf(false) }
    var askingServer by remember { mutableStateOf(false) }
    val running by BackupRunner.state.collectAsState()
    var setUpEncrypted by remember { mutableStateOf(true) }
    var asking by remember { mutableStateOf<Ask?>(null) }
    var recoveryShown by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf(LumenBackup.takeNote(context)) }
    var restoring by remember { mutableStateOf<List<LumenBackup.Snapshot>?>(null) }
    var unlockError by remember { mutableStateOf<String?>(null) }

    // A place was chosen: open the backup there, or set up a new one.
    fun chosen(location: BackupLocation) {
        scope.launch {
            settingUp = true
            val existing = runCatching { LumenBackup.existing(context, location) }
                .also { settingUp = false }
                .onFailure { message = context.getString(R.string.backup_failed, it.message ?: it.javaClass.simpleName) }
                .getOrElse { return@launch }
            picked = location
            asking = when {
                existing == null -> Ask.NewPassword
                existing.encrypted -> Ask.Unlock
                else -> {
                    settingUp = true
                    LumenBackup.connect(context, location, null, null)
                    settingUp = false
                    version++
                    null
                }
            }
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) chosen(BackupLocation.Folder(uri))
    }

    // A backup that finished while Settings was open: its result, and the new "Last backup".
    LaunchedEffect(running.result) {
        running.result?.let { message = it; version++ }
    }

    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

    Group(stringResource(R.string.backup_title), footer = stringResource(R.string.backup_footer), note = message) {
        if (folder == null) {
            Anchor("backup-set-up", highlight) {
                SettingsRow(
                    title = stringResource(R.string.backup_set_up),
                    subtitle = if (settingUp) stringResource(R.string.backup_setting_up) else null,
                    onClick = if (settingUp) null else ({ message = null; if (Rclone.available) choosingWhere = true else pick.launch(null) }),
                    icon = LumenIcons.Export,
                    iconColor = Green,
                )
            }
            return@Group
        }
        val name = remember(folder, version) { LumenBackup.locationName(context) }
        SettingsRow(
            title = name.ifEmpty { stringResource(R.string.backup_folder) },
            onClick = { editingLocation = true },
            icon = if (folder is BackupLocation.Server) LumenIcons.Globe else LumenIcons.Folder,
            iconColor = Blue,
            badge = { EncryptionLock(encrypted) },
        )
        for (item in LumenBackup.Item.entries) {
            Divider()
            var on by remember { mutableStateOf(prefs.getBoolean(item.key, item.defaultOn)) }
            ToggleRow(
                title = stringResource(item.label),
                checked = on,
                onCheckedChange = { on = it; prefs.edit { putBoolean(item.key, it) } },
                icon = when (item) {
                    LumenBackup.Item.Settings -> LumenIcons.Settings
                    LumenBackup.Item.Captions -> LumenIcons.Edit
                    LumenBackup.Item.People -> LumenIcons.Face
                    LumenBackup.Item.SearchIndex -> LumenIcons.Search
                    LumenBackup.Item.TextIndex -> LumenIcons.LiveText
                    LumenBackup.Item.Photos -> LumenIcons.Image
                    LumenBackup.Item.Hidden -> LumenIcons.Lock
                    LumenBackup.Item.Edits -> LumenIcons.Adjust
                },
                iconColor = when (item) {
                    LumenBackup.Item.Photos -> Orange
                    LumenBackup.Item.Hidden -> Blue
                    LumenBackup.Item.People -> Purple
                    else -> Indigo
                },
                // Photos and Videos, while on: which folders (the viewer's edit icon).
                accessory = if (item == LumenBackup.Item.Photos && on) {
                    {
                        // 36 dp, so the row keeps the others' height (a 48 dp button made it taller).
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .clickable { choosingFolders = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.material3.Icon(
                                LumenIcons.Adjust,
                                contentDescription = stringResource(R.string.backup_folders),
                                tint = Lumen.colors.accent,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                } else {
                    null
                },
            )
        }
        // When: automatic backups, their conditions, and how many to keep.
        Divider()
        var every by remember { mutableStateOf(BackupSchedule.every(context)) }
        PickerRow(
            title = stringResource(R.string.backup_auto),
            options = BackupSchedule.Every.entries.map { stringResource(it.label()) },
            selected = every.ordinal,
            onSelect = { every = BackupSchedule.Every.entries[it]; BackupSchedule.set(context, every = every) },
            icon = LumenIcons.Timer,
            iconColor = Blue,
        )
        if (every != BackupSchedule.Every.Off) {
            Divider()
            var charging by remember { mutableStateOf(BackupSchedule.charging(context)) }
            ToggleRow(
                title = stringResource(R.string.backup_auto_charging),
                checked = charging,
                onCheckedChange = { charging = it; BackupSchedule.set(context, charging = it) },
                icon = LumenIcons.Timer,
                iconColor = Green,
            )
            Divider()
            var wifi by remember { mutableStateOf(BackupSchedule.wifi(context)) }
            ToggleRow(
                title = stringResource(R.string.backup_auto_wifi),
                checked = wifi,
                onCheckedChange = { wifi = it; BackupSchedule.set(context, wifi = it) },
                icon = LumenIcons.Globe,
                iconColor = Blue,
            )
        }
        Divider()
        val keepOptions = listOf(7, 30, 90, 0)
        var keep by remember { mutableStateOf(BackupSchedule.keep(context)) }
        PickerRow(
            title = stringResource(R.string.backup_keep),
            options = keepOptions.map { if (it == 0) stringResource(R.string.backup_keep_all) else context.resources.getQuantityString(R.plurals.backup_keep_last, it, it) },
            selected = keepOptions.indexOf(keep).coerceAtLeast(0),
            onSelect = { keep = keepOptions[it]; BackupSchedule.set(context, keep = keep) },
            icon = LumenIcons.History,
            iconColor = Gray,
        )
        Divider()
        val p = running.progress?.takeIf { !running.restoring }
        val busy = running.running
        val last = remember(version) { LumenBackup.lastBackup(context) }
        SettingsRow(
            title = stringResource(R.string.backup_now),
            subtitle = when {
                running.paused && p != null && p.total > 0 -> context.getString(R.string.backup_paused_at, (p.done * 100 / p.total).toInt())
                p != null && p.total > 0 -> "${context.getString(p.step)} ${(p.done * 100 / p.total).toInt()}%"
                p != null -> context.getString(p.step)
                last > 0 -> context.getString(R.string.backup_last, DateUtils.getRelativeTimeSpanString(last).toString())
                else -> context.getString(R.string.backup_never)
            },
            onClick = if (busy) null else ({
                message = null
                BackupRunner.start(context)
            }),
            icon = LumenIcons.Import,
            iconColor = Green,
        )
        if (running.running) {
            Divider()
            SettingsRow(
                title = stringResource(if (running.paused) R.string.backup_resume else R.string.backup_pause),
                onClick = { if (running.paused) BackupRunner.resume() else BackupRunner.pause() },
                icon = if (running.paused) LumenIcons.Play else LumenIcons.Pause,
                iconColor = Orange,
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.backup_stop),
                onClick = { BackupRunner.stop(context) },
                icon = LumenIcons.Close,
                iconColor = Red,
            )
        }
        Divider()
        val r = running.progress?.takeIf { running.restoring }
        SettingsRow(
            title = stringResource(R.string.backup_restore),
            subtitle = when {
                r == null -> null
                running.paused && r.total > 0 -> context.getString(R.string.backup_paused_at, (r.done * 100 / r.total).toInt())
                r.total > 0 -> "${context.getString(r.step)} ${(r.done * 100 / r.total).toInt()}%"
                else -> context.getString(r.step)
            },
            onClick = if (busy) null else ({
                scope.launch { restoring = LumenBackup.snapshots(context) }
            }),
            icon = LumenIcons.Restore,
            iconColor = Orange,
        )
        if (encrypted) {
            Divider()
            SettingsRow(title = stringResource(R.string.backup_change_password), onClick = { asking = Ask.ChangePassword }, icon = LumenIcons.Lock, iconColor = Gray)
            Divider()
            SettingsRow(
                title = stringResource(R.string.backup_new_recovery_key),
                onClick = {
                    onConfirm(
                        Confirmation(
                            title = context.getString(R.string.backup_new_recovery_key),
                            message = context.getString(R.string.backup_new_recovery_key_message),
                            confirm = context.getString(R.string.backup_new_recovery_key_make),
                        ) { scope.launch { recoveryShown = LumenBackup.newRecoveryKey(context) } },
                    )
                },
                icon = LumenIcons.Shield,
                iconColor = Gray,
            )
        }
    }

    // ---- Dialogs ----

    when (val ask = asking) {
        Ask.NewPassword -> PasswordDialog(
            title = stringResource(R.string.backup_encrypt_title),
            message = stringResource(R.string.backup_encrypt_message),
            confirmField = true,
            allowSkip = true,
            onDismiss = { asking = null },
            onSkip = {
                asking = null
                scope.launch {
                    settingUp = true
                    runCatching { LumenBackup.setUp(context, picked ?: return@launch, null) }
                        .onFailure { message = context.getString(R.string.backup_failed, it.message ?: it.javaClass.simpleName) }
                    settingUp = false
                    version++
                }
            },
        ) { password, _ ->
            asking = null
            scope.launch {
                settingUp = true
                recoveryShown = runCatching { LumenBackup.setUp(context, picked ?: return@launch, password) }
                    .onFailure { message = context.getString(R.string.backup_failed, it.message ?: it.javaClass.simpleName) }
                    .getOrNull()
                settingUp = false
                version++
            }
        }
        Ask.Unlock -> PasswordDialog(
            title = stringResource(R.string.backup_unlock_title),
            message = stringResource(R.string.backup_unlock_message),
            confirmField = false,
            allowRecovery = true,
            error = unlockError,
            onDismiss = { asking = null; unlockError = null },
        ) { password, recovery ->
            unlockError = null
            scope.launch {
                val ok = LumenBackup.connect(context, picked ?: return@launch, password, recovery)
                if (ok) { asking = null; message = null; version++ } else unlockError = context.getString(R.string.backup_unlock_wrong)
            }
        }
        Ask.ChangePassword -> PasswordDialog(
            title = stringResource(R.string.backup_change_password),
            message = stringResource(R.string.backup_change_password_message),
            confirmField = true,
            onDismiss = { asking = null },
        ) { password, _ ->
            asking = null
            scope.launch {
                message = context.getString(if (LumenBackup.changePassword(context, password ?: return@launch)) R.string.backup_password_changed else R.string.backup_failed_short)
            }
        }
        null -> Unit
    }

    recoveryShown?.let { key -> RecoveryKeyDialog(key) { recoveryShown = null } }

    if (choosingWhere) {
        WhereDialog(
            onDismiss = { choosingWhere = false },
            onFolder = { choosingWhere = false; pick.launch(null) },
            onServer = { choosingWhere = false; askingServer = true },
        )
    }
    if (editingLocation) {
        LocationDialog(
            name = LumenBackup.locationName(context),
            onDismiss = { editingLocation = false },
            onRename = { LumenBackup.rename(context, it); editingLocation = false; version++ },
            onStop = {
                editingLocation = false
                onConfirm(
                    Confirmation(
                        title = context.getString(R.string.backup_disconnect_title),
                        message = context.getString(R.string.backup_disconnect_message),
                        confirm = context.getString(R.string.backup_disconnect),
                        destructive = true,
                    ) { LumenBackup.disconnect(context); version++ },
                )
            },
        )
    }
    if (choosingFolders) {
        FoldersPanel(onDismiss = { choosingFolders = false })
    }
    if (askingServer) {
        ServerDialog(onDismiss = { askingServer = false }) { server, name ->
            askingServer = false
            chosen(BackupLocation.Server(server, name))
        }
    }

    restoring?.let { snapshots ->
        RestoreDialog(snapshots, onDismiss = { restoring = null }) { snapshot ->
            restoring = null
            onConfirm(
                Confirmation(
                    title = context.getString(R.string.backup_restore_title),
                    message = run {
                        // Data is replaced; photos, videos and hidden files are only added.
                        val (files, data) = snapshot.items.partition { it == LumenBackup.Item.Photos || it == LumenBackup.Item.Hidden }
                        listOfNotNull(
                            data.takeIf { it.isNotEmpty() }?.let { d -> context.getString(R.string.backup_restore_message, d.joinToString(", ") { context.getString(it.label) }) },
                            files.takeIf { it.isNotEmpty() }?.let { context.getString(R.string.backup_restore_message_files) },
                        ).joinToString("\n\n")
                    },
                    confirm = context.getString(R.string.backup_restore_go),
                    destructive = true,
                ) {
                    message = null
                    // In BackupService: it carries on if Settings closes, then Lumen restarts.
                    BackupRunner.restore(context, snapshot, snapshot.items.toSet())
                },
            )
        }
    }
}

private enum class Ask { NewPassword, Unlock, ChangePassword }

/** A password, twice when it's new; or, to open a backup, a password or its recovery key. */
@Composable
private fun PasswordDialog(
    title: String,
    message: String,
    confirmField: Boolean,
    onDismiss: () -> Unit,
    allowSkip: Boolean = false,
    allowRecovery: Boolean = false,
    error: String? = null,
    onSkip: () -> Unit = {},
    onDone: (password: String?, recoveryKey: String?) -> Unit,
) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var recovery by remember { mutableStateOf(false) }
    val valid = if (recovery) first.isNotBlank() else first.length >= 8 && (!confirmField || first == second)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(com.subhashh.lumen.ui.components.dialogWidth(320.dp, typing = true)).dialogCard().padding(top = 22.dp), horizontalAlignment = dialogAlignment) {
            DialogTitle(title)
            Spacer(Modifier.height(8.dp))
            DialogMessage(if (recovery) stringResource(R.string.backup_recovery_enter) else message)
            Spacer(Modifier.height(14.dp))
            Field(first, { first = it }, if (recovery) stringResource(R.string.backup_recovery_key) else stringResource(R.string.backup_password), secret = !recovery)
            if (confirmField && !recovery) {
                Spacer(Modifier.height(8.dp))
                Field(second, { second = it }, stringResource(R.string.backup_password_again), secret = true)
            }
            if (error != null) {
                Text(error, color = Lumen.colors.destructive, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, start = 20.dp, end = 20.dp))
            }
            if (!recovery && confirmField && first.isNotEmpty() && first.length < 8) {
                Text(stringResource(R.string.backup_password_short), color = Lumen.colors.destructive, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, start = 20.dp, end = 20.dp))
            }
            val extra = when {
                allowRecovery -> stringResource(if (recovery) R.string.backup_use_password else R.string.backup_use_recovery)
                allowSkip -> stringResource(R.string.backup_no_encryption)
                else -> null
            }
            if (extra != null) {
                Text(
                    extra,
                    color = Lumen.colors.accent,
                    fontSize = 15.sp,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .clickable { if (allowRecovery) { recovery = !recovery; first = "" } else onSkip() }
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            DialogButtons(
                cancel = stringResource(R.string.common_cancel),
                onCancel = onDismiss,
                confirm = stringResource(R.string.common_done),
                onConfirm = { if (valid) onDone(first.takeIf { !recovery }, first.takeIf { recovery }) },
                enabled = valid,
            )
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, hint: String, secret: Boolean) {
    val colors = Lumen.colors
    Row(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .clip(Lumen.shapes.field)
            .background(colors.field)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            if (value.isEmpty()) Text(hint, color = colors.secondary, fontSize = 16.sp)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = colors.text, fontSize = 16.sp),
                cursorBrush = SolidColor(colors.accent),
                visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** The recovery key, shown once: copy it, then say it's kept. */
@Composable
private fun RecoveryKeyDialog(key: String, onDone: () -> Unit) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var saveProblem by remember { mutableStateOf<Int?>(null) }
    // A small text file, wherever the person chooses (a USB stick, a cloud folder, printed later),
    // but not in the backup folder: anyone with that folder could then open the backups.
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (insideBackupFolder(context, uri)) {
            runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) }
            saved = false
            saveProblem = R.string.backup_recovery_file_in_backup
            return@rememberLauncherForActivityResult
        }
        val text = context.getString(R.string.backup_recovery_file, key)
        saved = runCatching { context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null }.getOrDefault(false)
        saveProblem = if (saved) null else R.string.backup_recovery_file_failed
    }
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Column(Modifier.width(com.subhashh.lumen.ui.components.dialogWidth(320.dp)).dialogCard().padding(top = 22.dp), horizontalAlignment = dialogAlignment) {
            DialogTitle(stringResource(R.string.backup_recovery_title))
            Spacer(Modifier.height(8.dp))
            DialogMessage(stringResource(R.string.backup_recovery_message))
            Spacer(Modifier.height(14.dp))
            Text(
                key,
                color = Lumen.colors.text,
                fontSize = 17.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .fillMaxWidth()
                    .clip(Lumen.shapes.field)
                    .background(Lumen.colors.field)
                    .padding(12.dp),
            )
            Text(
                stringResource(R.string.backup_recovery_save_file),
                color = Lumen.colors.accent,
                fontSize = 15.sp,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .clickable { save.launch(context.getString(R.string.backup_recovery_file_name)) }
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            )
            when {
                saveProblem != null -> DialogMessage(stringResource(saveProblem!!), Modifier.padding(top = 4.dp), color = Lumen.colors.destructive)
                saved -> DialogMessage(stringResource(R.string.backup_recovery_file_saved), Modifier.padding(top = 4.dp))
                copied -> DialogMessage(stringResource(R.string.backup_recovery_copied), Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.height(12.dp))
            DialogButtons(
                cancel = stringResource(R.string.common_copy),
                onCancel = {
                    // Marked sensitive, so Android doesn't show it in the clipboard preview.
                    context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(
                        android.content.ClipData.newPlainText("Lumen recovery key", key).apply {
                            description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                        },
                    )
                    copied = true
                },
                confirm = stringResource(R.string.backup_recovery_saved),
                onConfirm = onDone,
                enabled = copied || saved,
            )
        }
    }
}

/** Whether a file the person picked is inside the backup folder (same provider, under its tree). */
private fun insideBackupFolder(context: android.content.Context, file: Uri): Boolean {
    val folder = (LumenBackup.location(context) as? BackupLocation.Folder)?.tree ?: return false
    if (folder.authority != file.authority) return false
    val root = runCatching { android.provider.DocumentsContract.getTreeDocumentId(folder) }.getOrNull() ?: return false
    val id = runCatching { android.provider.DocumentsContract.getDocumentId(file) }.getOrNull() ?: return false
    return id == root || id.startsWith("$root/")
}

/** The backups in the folder, newest first: pick one to restore. */
@Composable
private fun RestoreDialog(snapshots: List<LumenBackup.Snapshot>, onDismiss: () -> Unit, onPick: (LumenBackup.Snapshot) -> Unit) {
    val context = LocalContext.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(com.subhashh.lumen.ui.components.dialogWidth(320.dp)).dialogCard().padding(top = 22.dp), horizontalAlignment = dialogAlignment) {
            DialogTitle(stringResource(R.string.backup_restore))
            Spacer(Modifier.height(8.dp))
            if (snapshots.isEmpty()) DialogMessage(stringResource(R.string.backup_restore_none))
            Column(Modifier.padding(vertical = 6.dp)) {
                for (s in snapshots.take(20)) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onPick(s) }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        Text(
                            DateUtils.formatDateTime(context, s.created, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR),
                            color = Lumen.colors.text,
                            fontSize = 16.sp,
                        )
                        Text(s.device, color = Lumen.colors.secondary, fontSize = 13.sp)
                    }
                }
            }
            Text(
                stringResource(R.string.common_cancel),
                color = Lumen.colors.accent,
                fontSize = 16.sp,
                modifier = Modifier.clickable(onClick = onDismiss).padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }
    }
}

/** Where backups go: a folder (phone, SD card, USB drive, apps that offer folders) or a server. */
@Composable
private fun WhereDialog(onDismiss: () -> Unit, onFolder: () -> Unit, onServer: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(com.subhashh.lumen.ui.components.dialogWidth(320.dp)).dialogCard().padding(top = 22.dp), horizontalAlignment = dialogAlignment) {
            DialogTitle(stringResource(R.string.backup_where_title))
            Spacer(Modifier.height(10.dp))
            for ((title, detail, action) in listOf(
                Triple(R.string.backup_where_folder, R.string.backup_where_folder_detail, onFolder),
                Triple(R.string.backup_where_server, R.string.backup_where_server_detail, onServer),
            )) {
                Column(Modifier.fillMaxWidth().clickable(onClick = action).padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Text(stringResource(title), color = Lumen.colors.accent, fontSize = 16.sp)
                    Text(stringResource(detail), color = Lumen.colors.secondary, fontSize = 13.sp)
                }
            }
            Text(
                stringResource(R.string.common_cancel),
                color = Lumen.colors.accent,
                fontSize = 16.sp,
                modifier = Modifier.clickable(onClick = onDismiss).padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }
    }
}

/** A server's address and login; Connect checks it reaches the server (and makes the folder). */
@Composable
private fun ServerDialog(onDismiss: () -> Unit, onConnected: (BackupServer, name: String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(BackupServer.Kind.WebDav) }
    var name by remember { mutableStateOf("") }
    // SFTP: a private key picked from files, and its file name to show.
    var key by remember { mutableStateOf<Pair<String, String>?>(null) }
    var keyProblem by remember { mutableStateOf(false) }
    val pickKey = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(64 * 1024) }?.toString(Charsets.UTF_8)
        }.getOrNull()
        // A private key, not a public one or something else picked by mistake.
        if (text != null && text.contains("PRIVATE KEY-----")) {
            val fileName = runCatching {
                context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull() ?: "key"
            key = fileName to text
            keyProblem = false
        } else {
            keyProblem = true
        }
    }
    var address by remember { mutableStateOf("") }
    var region by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var path by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // SFTP: the server's key (known_hosts line, fingerprint), shown to trust before connecting.
    var hostKey by remember { mutableStateOf<Pair<String, String>?>(null) }
    val valid = when (kind) {
        BackupServer.Kind.WebDav -> address.startsWith("http://") || address.startsWith("https://")
        BackupServer.Kind.S3 -> user.isNotBlank() && password.isNotBlank() && path.isNotBlank()
        BackupServer.Kind.Sftp -> address.isNotBlank() && user.isNotBlank()
        BackupServer.Kind.Smb -> address.isNotBlank() && path.isNotBlank()
    } && !checking
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(com.subhashh.lumen.ui.components.dialogWidth(340.dp, typing = true)).heightIn(max = 640.dp).dialogCard().verticalScroll(rememberScrollState()).padding(top = 22.dp),
            horizontalAlignment = dialogAlignment,
        ) {
            DialogTitle(stringResource(R.string.backup_server_title))
            Spacer(Modifier.height(12.dp))
            Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (k in BackupServer.Kind.entries) {
                    val on = k == kind
                    Text(
                        when (k) {
                            BackupServer.Kind.WebDav -> "WebDAV"
                            BackupServer.Kind.S3 -> "S3"
                            BackupServer.Kind.Sftp -> "SFTP"
                            BackupServer.Kind.Smb -> "SMB"
                        },
                        color = if (on) Lumen.colors.onAccent else Lumen.colors.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(Lumen.shapes.field)
                            .background(if (on) Lumen.colors.accent else Lumen.colors.field)
                            .clickable { kind = k; error = null; hostKey = null }
                            .padding(vertical = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            DialogMessage(
                stringResource(
                    when (kind) {
                        BackupServer.Kind.WebDav -> R.string.backup_server_webdav_about
                        BackupServer.Kind.S3 -> R.string.backup_server_s3_about
                        BackupServer.Kind.Sftp -> R.string.backup_server_sftp_about
                        BackupServer.Kind.Smb -> R.string.backup_server_smb_about
                    },
                ),
            )
            Spacer(Modifier.height(10.dp))
            @Composable
            fun field(value: String, onChange: (String) -> Unit, hint: Int, secret: Boolean = false) {
                Field(value, { onChange(it); error = null; hostKey = null }, stringResource(hint), secret)
                Spacer(Modifier.height(8.dp))
            }
            // What Settings will call it; empty = the server's name.
            Field(name, { name = it }, stringResource(R.string.backup_location_name_hint), secret = false)
            Spacer(Modifier.height(8.dp))
            when (kind) {
                BackupServer.Kind.WebDav -> {
                    field(address, { address = it.trim() }, R.string.backup_server_url)
                    field(user, { user = it }, R.string.backup_server_user)
                    field(password, { password = it }, R.string.backup_password, secret = true)
                    field(path, { path = it }, R.string.backup_server_folder)
                }
                BackupServer.Kind.S3 -> {
                    field(address, { address = it.trim() }, R.string.backup_server_endpoint)
                    field(region, { region = it.trim() }, R.string.backup_server_region)
                    field(user, { user = it.trim() }, R.string.backup_server_access_key)
                    field(password, { password = it.trim() }, R.string.backup_server_secret_key, secret = true)
                    field(path, { path = it.trim() }, R.string.backup_server_bucket)
                }
                BackupServer.Kind.Sftp -> {
                    field(address, { address = it.trim() }, R.string.backup_server_host)
                    field(port, { port = it.filter(Char::isDigit) }, R.string.backup_server_port)
                    field(user, { user = it }, R.string.backup_server_user)
                    field(password, { password = it }, if (key != null) R.string.backup_server_key_passphrase else R.string.backup_password, secret = true)
                    field(path, { path = it }, R.string.backup_server_folder)
                    Text(
                        key?.let { stringResource(R.string.backup_server_key_chosen, it.first) } ?: stringResource(R.string.backup_server_use_key),
                        color = Lumen.colors.accent,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .clickable { if (key != null) key = null else pickKey.launch(arrayOf("*/*")) }
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                    if (keyProblem) Text(stringResource(R.string.backup_server_key_bad), color = Lumen.colors.destructive, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
                }
                BackupServer.Kind.Smb -> {
                    field(address, { address = it.trim() }, R.string.backup_server_host)
                    field(user, { user = it }, R.string.backup_server_user_guest)
                    field(password, { password = it }, R.string.backup_password, secret = true)
                    field(path, { path = it }, R.string.backup_server_share)
                }
            }
            // Plain http: the password, and an unencrypted backup, cross the network readable.
            if (kind == BackupServer.Kind.WebDav && address.startsWith("http://")) {
                Text(stringResource(R.string.backup_server_http_warning), color = Lumen.colors.destructive, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            hostKey?.let { (_, fingerprint) ->
                DialogMessage(stringResource(R.string.backup_server_key, fingerprint), Modifier.padding(bottom = 6.dp))
            }
            when {
                error != null -> Text(error!!, color = Lumen.colors.destructive, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
                checking -> Text(stringResource(R.string.backup_server_checking), color = Lumen.colors.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
            }
            Spacer(Modifier.height(12.dp))
            DialogButtons(
                cancel = stringResource(R.string.common_cancel),
                onCancel = onDismiss,
                confirm = stringResource(if (hostKey != null) R.string.backup_server_trust else R.string.backup_server_connect),
                enabled = valid,
                onConfirm = {
                    checking = true
                    error = null
                    scope.launch {
                        val server = BackupServer(
                            kind, address, user, password, path, port.toIntOrNull() ?: 0, region,
                            keyPem = if (kind == BackupServer.Kind.Sftp) key?.second.orEmpty() else "",
                        )
                        // SFTP, first tap: read the server's key and show it. Second tap trusts
                        // it; it's kept, and a different key later is refused.
                        if (kind == BackupServer.Kind.Sftp && hostKey == null) {
                            val read = withContext(Dispatchers.IO) { runCatching { ServerFolder.hostKey(address, server.port) } }
                            checking = false
                            read.onSuccess { hostKey = it }
                                .onFailure { error = context.getString(R.string.backup_server_failed, it.message ?: it.javaClass.simpleName) }
                            return@launch
                        }
                        val trusted = hostKey?.let { server.copy(hostKey = it.first) } ?: server
                        val problem = withContext(Dispatchers.IO) {
                            runCatching { ServerFolder(context, trusted).check() }.exceptionOrNull()
                        }
                        checking = false
                        if (problem == null) onConnected(trusted, name.trim().takeIf { it.isNotEmpty() })
                        else error = context.getString(R.string.backup_server_failed, problem.message ?: problem.javaClass.simpleName)
                    }
                },
            )
        }
    }
}

/** Settings → Backup → Folders: which folders' photos and videos are backed up. */
@Composable
private fun FoldersPanel(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val folders by produceState<List<LumenBackup.PhotoFolder>?>(null) { value = LumenBackup.photoFolders(context) }
    var off by remember { mutableStateOf(LumenBackup.foldersOff(context)) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalSettingsScroll provides null, LocalSettingsBadges provides false) {
            // The status bar's height stays outside the scrolling list, so rows don't slide under the clock.
            SettingsPage(
                androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues(),
                Modifier.fillMaxSize().background(Lumen.colors.groupedPage).statusBarsPadding(),
            ) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.backup_folders),
                        color = Lumen.colors.text,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        stringResource(R.string.common_done),
                        color = Lumen.colors.accent,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(onClick = onDismiss).padding(8.dp),
                    )
                }
                val list = folders
                if (list == null) {
                    Text(stringResource(R.string.backup_folders_loading), color = Lumen.colors.secondary, modifier = Modifier.padding(16.dp))
                    return@SettingsPage
                }
                Group(title = "") {
                    ToggleRow(
                        title = stringResource(R.string.backup_folders_all_toggle),
                        checked = off.isEmpty(),
                        onCheckedChange = { on ->
                            for (f in list) LumenBackup.setFolderOn(context, f.path, on)
                            off = LumenBackup.foldersOff(context)
                        },
                    )
                }
                Group(title = "", footer = stringResource(R.string.backup_folders_footer)) {
                    list.forEachIndexed { i, folder ->
                        if (i > 0) Divider()
                        ToggleRow(
                            title = folder.name,
                            subtitle = context.resources.getQuantityString(R.plurals.backup_folder_items, folder.count, folder.count) +
                                " · " + Formatter.formatShortFileSize(context, folder.bytes),
                            checked = folder.path !in off,
                            onCheckedChange = { on ->
                                LumenBackup.setFolderOn(context, folder.path, on)
                                off = LumenBackup.foldersOff(context)
                            },
                            leading = { FolderCover(folder.cover) },
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** A folder's newest photo, small and rounded, like the album picker's. */
@Composable
private fun FolderCover(cover: com.subhashh.lumen.data.MediaItem) {
    val context = LocalContext.current
    Box(
        Modifier
            .size(48.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .background(Lumen.colors.secondary.copy(alpha = 0.15f)),
    ) {
        coil3.compose.AsyncImage(
            model = remember(cover.version) {
                coil3.request.ImageRequest.Builder(context)
                    .data(com.subhashh.lumen.data.MediaThumbnail(cover.uri))
                    .size(com.subhashh.lumen.ui.images.ImageKeys.ThumbBuckets.first(), com.subhashh.lumen.ui.images.ImageKeys.ThumbBuckets.first())
                    .memoryCacheKey(com.subhashh.lumen.ui.images.ImageKeys.thumb(cover, com.subhashh.lumen.ui.images.ImageKeys.ThumbBuckets.first()))
                    .build()
            },
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private fun BackupSchedule.Every.label() = when (this) {
    BackupSchedule.Every.Off -> R.string.backup_auto_off
    BackupSchedule.Every.Daily -> R.string.backup_auto_daily
    BackupSchedule.Every.Weekly -> R.string.backup_auto_weekly
}

/** Encrypted: a locked padlock (green; the theme's colour in Material). Not: an open one, red. */
@Composable
private fun EncryptionLock(encrypted: Boolean) {
    androidx.compose.material3.Icon(
        if (encrypted) LumenIcons.Lock else LumenIcons.Unlock,
        contentDescription = stringResource(if (encrypted) R.string.backup_encrypted else R.string.backup_not_encrypted),
        tint = when {
            !encrypted -> Red
            Lumen.material -> androidx.compose.material3.MaterialTheme.colorScheme.primary
            else -> Green
        },
        modifier = Modifier.padding(start = 8.dp).size(20.dp),
    )
}

/** The backup place: rename it, or stop backing up there. */
@Composable
private fun LocationDialog(name: String, onDismiss: () -> Unit, onRename: (String) -> Unit, onStop: () -> Unit) {
    var text by remember { mutableStateOf(name) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(com.subhashh.lumen.ui.components.dialogWidth(320.dp, typing = true)).dialogCard().padding(top = 22.dp), horizontalAlignment = dialogAlignment) {
            DialogTitle(stringResource(R.string.backup_location_title))
            Spacer(Modifier.height(14.dp))
            Field(text, { text = it }, stringResource(R.string.backup_location_name_hint), secret = false)
            Text(
                stringResource(R.string.backup_stop_here),
                color = Lumen.colors.destructive,
                fontSize = 15.sp,
                modifier = Modifier
                    .padding(top = 12.dp)
                    .clickable(onClick = onStop)
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            )
            Spacer(Modifier.height(12.dp))
            DialogButtons(
                cancel = stringResource(R.string.common_cancel),
                onCancel = onDismiss,
                confirm = stringResource(R.string.common_done),
                onConfirm = { if (text.isNotBlank()) onRename(text) },
                enabled = text.isNotBlank(),
            )
        }
    }
}

/** Up to [max] bytes (InputStream.readNBytes is Android 13+). */
private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (out.size() < max) {
        val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
