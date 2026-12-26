package app.event_scope.ui

import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.event_scope.R
import app.event_scope.backup.BackupMessage
import app.event_scope.backup.BackupPrefs
import app.event_scope.backup.BackupSchedule
import app.event_scope.backup.BackupViewModel
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops

@Composable
private fun when_(ms: Long?, never: String): String {
    val context = LocalContext.current
    return if (ms == null) never else DateUtils.formatDateTime(
        context, ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )
}

@Composable
fun BackupSection(vm: BackupViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val c = Ops.colors

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? -> uri?.let(vm::backupTo) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> uri?.let { vm.previewRestore(it) } }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? -> uri?.let(vm::exportCsv) }
    val mergeOpen = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> uri?.let { vm.previewRestore(it, merge = true) } }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? -> uri?.let(vm::chooseFolder) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.backup_title)) {
            Text(
                stringResource(R.string.backup_last, when_(s.prefs.lastSuccess, stringResource(R.string.backup_never))),
                color = c.text, fontSize = 13.sp,
            )
            s.prefs.lastError?.let {
                Text(stringResource(R.string.backup_last_error, it), color = c.red, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OpsButton(stringResource(R.string.backup_now), { if (s.prefs.folderUri != null) vm.backupToFolder() else create.launch(vm.suggestedFileName()) }, enabled = !s.busy)
                if (s.prefs.folderUri != null) OpsButton(stringResource(R.string.backup_to_file), { create.launch(vm.suggestedFileName()) }, enabled = !s.busy)
                OpsButton(stringResource(R.string.restore_from_file), { open.launch(arrayOf("application/zip", "application/octet-stream")) }, enabled = !s.busy)
                OpsButton(stringResource(R.string.export_csv), { csv.launch(vm.suggestedCsvFileName()) }, enabled = !s.busy)
                OpsButton(stringResource(R.string.merge_from_file), { mergeOpen.launch(arrayOf("application/zip", "application/octet-stream")) }, enabled = !s.busy)
            }
            s.message?.let { m ->
                val ok = m == BackupMessage.BACKUP_DONE || m == BackupMessage.RESTORE_DONE || m == BackupMessage.MERGE_DONE || m == BackupMessage.CSV_DONE || m == BackupMessage.FOLDER_SET
                Row(Modifier.padding(top = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(if (m == BackupMessage.MERGE_DONE && s.merged != null) stringResource(R.string.msg_merge_done, s.merged!!.added, s.merged!!.updated) else stringResource(messageRes(m)), color = if (ok) c.green else c.red, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = vm::dismissMessage) { Text(stringResource(R.string.dismiss)) }
                }
            }
        }

        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.auto_backup_title)) {
            Text(stringResource(R.string.auto_backup_folder, s.folderName ?: stringResource(R.string.auto_backup_no_folder)), color = c.text, fontSize = 13.sp)
            OpsButton(stringResource(R.string.auto_backup_choose_folder), { folder.launch(null) }, Modifier.padding(top = 8.dp))
            Text(stringResource(R.string.auto_backup_schedule), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val labels = mapOf(
                    BackupSchedule.OFF to R.string.schedule_off, BackupSchedule.DAILY to R.string.schedule_daily,
                    BackupSchedule.WEEKLY to R.string.schedule_weekly,
                )
                BackupSchedule.entries.forEachIndexed { i, sch ->
                    SegmentedButton(
                        selected = s.prefs.schedule == sch, onClick = { vm.setSchedule(sch) },
                        shape = SegmentedButtonDefaults.itemShape(i, BackupSchedule.entries.size),
                    ) { Text(stringResource(labels.getValue(sch))) }
                }
            }
            Text(stringResource(R.string.auto_backup_keep), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val options = listOf(3, BackupPrefs.DEFAULT_KEEP, 14)
                options.forEachIndexed { i, n ->
                    SegmentedButton(
                        selected = s.prefs.keep == n, onClick = { vm.setKeep(n) },
                        shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    ) { Text(n.toString()) }
                }
            }
            Text(stringResource(R.string.auto_backup_conditions), color = c.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }

    s.pending?.takeIf { it.merge }?.let { p ->
        // a merge only adds and updates, and a safety copy is taken first, so one tap confirms it
        AlertDialog(
            onDismissRequest = vm::cancelRestore,
            title = { Text(stringResource(R.string.merge_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.restore_summary, p.events, p.eventTypes, when_(p.createdAt, "")))
                    Text(stringResource(R.string.merge_warning))
                }
            },
            confirmButton = { TextButton(onClick = vm::confirmRestore) { Text(stringResource(R.string.merge_confirm)) } },
            dismissButton = { TextButton(onClick = vm::cancelRestore) { Text(stringResource(R.string.cancel)) } },
        )
    }

    s.pending?.takeIf { !it.merge }?.let { p ->
        var typed by remember(p) { mutableStateOf("") }
        val word = stringResource(R.string.restore_confirm_word)
        AlertDialog(
            onDismissRequest = vm::cancelRestore,
            title = { Text(stringResource(R.string.restore_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.restore_summary, p.events, p.eventTypes, when_(p.createdAt, "")))
                    Text(stringResource(R.string.restore_warning))
                    OutlinedTextField(
                        value = typed, onValueChange = { typed = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.restore_type_to_confirm, word)) },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = vm::confirmRestore, enabled = typed.trim().equals(word, ignoreCase = true)) {
                    Text(stringResource(R.string.restore_confirm))
                }
            },
            dismissButton = { TextButton(onClick = vm::cancelRestore) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun messageRes(m: BackupMessage) = when (m) {
    BackupMessage.BACKUP_DONE -> R.string.msg_backup_done
    BackupMessage.RESTORE_DONE -> R.string.msg_restore_done
    BackupMessage.MERGE_DONE -> R.string.msg_merge_done_plain
    BackupMessage.CSV_DONE -> R.string.msg_csv_done
    BackupMessage.FOLDER_SET -> R.string.msg_folder_set
    BackupMessage.NOT_A_BACKUP -> R.string.msg_not_a_backup
    BackupMessage.CORRUPTED -> R.string.msg_corrupted
    BackupMessage.MISSING_FILE -> R.string.msg_missing_file
    BackupMessage.NEWER_FORMAT -> R.string.msg_newer_format
    BackupMessage.NEWER_SCHEMA -> R.string.msg_newer_schema
    BackupMessage.UNSUPPORTED -> R.string.msg_unsupported
    BackupMessage.FAILED -> R.string.msg_failed
}

/** Dashboard warning when the last backup is older than 14 days (or none was ever made since install). */
@Composable
fun BackupWarning(onOpenSettings: () -> Unit, vm: BackupViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val days = s.staleDays ?: return
    val c = Ops.colors
    OpsPanel(Modifier.fillMaxWidth(), accentEdge = c.orange) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(
                if (s.prefs.lastSuccess == null) stringResource(R.string.backup_warning_never, days) else stringResource(R.string.backup_warning, days),
                color = c.text, fontSize = 13.sp, modifier = Modifier.weight(1f),
            )
            OpsButton(stringResource(R.string.backup_warning_action), onOpenSettings)
        }
    }
}
