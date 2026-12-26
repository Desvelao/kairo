package app.event_scope.backup

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.backup.BackupException
import app.event_scope.core.backup.BackupProblem
import app.event_scope.core.backup.MergeResult
import app.event_scope.core.model.Clock
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class BackupMessage {
    BACKUP_DONE, RESTORE_DONE, MERGE_DONE, CSV_DONE, FOLDER_SET, NOT_A_BACKUP, CORRUPTED, MISSING_FILE, NEWER_FORMAT, NEWER_SCHEMA, UNSUPPORTED, FAILED
}

/** A validated backup waiting for the user's typed confirmation. */
data class PendingRestore(val uri: Uri, val createdAt: Long, val appVersion: String, val events: Int, val eventTypes: Int, val merge: Boolean = false)

data class BackupUiState(
    val prefs: BackupPrefs = BackupPrefs(),
    val folderName: String? = null,
    val busy: Boolean = false,
    val message: BackupMessage? = null,
    val pending: PendingRestore? = null,
    /** What the last merge did; shown with [BackupMessage.MERGE_DONE]. */
    val merged: MergeResult? = null,
    /** Days without a backup once past the warning threshold; null while the last backup is recent. */
    val staleDays: Int? = null,
)

@HiltViewModel
class BackupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val manager: BackupManager,
    private val settings: BackupSettings,
    private val clock: Clock,
) : ViewModel() {
    private val busy = MutableStateFlow(false)
    private val message = MutableStateFlow<BackupMessage?>(null)
    private val pending = MutableStateFlow<PendingRestore?>(null)
    private val merged = MutableStateFlow<MergeResult?>(null)

    private val installedAt: Long =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime }.getOrDefault(clock.nowMillis())

    val state: StateFlow<BackupUiState> = combine(settings.state, busy, message, pending, merged) { p, b, m, r, mr ->
        // Without any backup yet, the clock starts at install time, so a new install is not nagged on day one.
        val age = (clock.nowMillis() - (p.lastSuccess ?: installedAt)) / DAY_MS
        BackupUiState(
            prefs = p,
            folderName = p.folderUri?.let { runCatching { DocumentFile.fromTreeUri(context, Uri.parse(it))?.name }.getOrNull() },
            busy = b, message = m, pending = r, merged = mr,
            staleDays = age.toInt().takeIf { age > STALE_AFTER_DAYS },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BackupUiState())

    fun suggestedFileName() = manager.suggestedFileName()
    fun suggestedCsvFileName() = manager.suggestedCsvFileName()
    fun exportCsv(uri: Uri) = run(BackupMessage.CSV_DONE) { manager.exportCsv(uri) }

    fun backupTo(uri: Uri) = run(BackupMessage.BACKUP_DONE) { manager.backupTo(uri) }

    /** Back up into the chosen folder (a new file, then the oldest beyond the keep limit are removed), without a picker. */
    fun backupToFolder() = run(BackupMessage.BACKUP_DONE) { manager.runAutomatic() }

    fun chooseFolder(uri: Uri) {
        runCatching { manager.setFolder(uri) }.onFailure { message.value = BackupMessage.FAILED; return }
        BackupScheduler.apply(context, settings.state.value.schedule)
        message.value = BackupMessage.FOLDER_SET
    }

    fun setSchedule(schedule: BackupSchedule) {
        settings.update { it.copy(schedule = schedule) }
        // A schedule needs somewhere to write; until a folder is chosen it stays dormant.
        BackupScheduler.apply(context, if (settings.state.value.folderUri == null) BackupSchedule.OFF else schedule)
    }

    fun setKeep(keep: Int) = settings.update { it.copy(keep = keep) }

    /** Step 1 of a restore: validate the file and show what it holds. Nothing changes yet. */
    fun previewRestore(uri: Uri, merge: Boolean = false) {
        viewModelScope.launch {
            busy.value = true
            try {
                val m = manager.inspect(uri)
                pending.value = PendingRestore(
                    uri, m.createdAt, m.appVersion,
                    events = m.rowCounts["event_record"] ?: 0, eventTypes = m.rowCounts["event_definition"] ?: 0, merge = merge,
                )
            } catch (e: Exception) {
                message.value = describe(e)
            } finally {
                busy.value = false
            }
        }
    }

    /** Step 2, after the typed confirmation. */
    fun confirmRestore() {
        val p = pending.value ?: return
        pending.value = null
        if (p.merge) run(BackupMessage.MERGE_DONE) { merged.value = manager.merge(p.uri) }
        else run(BackupMessage.RESTORE_DONE) { manager.restore(p.uri) }
    }

    fun cancelRestore() { pending.value = null }
    fun dismissMessage() { message.value = null }

    private fun run(done: BackupMessage, block: suspend () -> Unit) {
        viewModelScope.launch {
            busy.value = true
            message.value = try {
                block(); done
            } catch (e: Exception) {
                describe(e)
            } finally {
                busy.value = false
            }
        }
    }

    private fun describe(e: Exception) = when ((e as? BackupException)?.problem) {
        BackupProblem.NOT_A_BACKUP -> BackupMessage.NOT_A_BACKUP
        BackupProblem.CORRUPTED -> BackupMessage.CORRUPTED
        BackupProblem.MISSING_FILE -> BackupMessage.MISSING_FILE
        BackupProblem.NEWER_FORMAT -> BackupMessage.NEWER_FORMAT
        BackupProblem.NEWER_SCHEMA -> BackupMessage.NEWER_SCHEMA
        BackupProblem.UNSUPPORTED_FORMAT -> BackupMessage.UNSUPPORTED
        null -> BackupMessage.FAILED
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        const val STALE_AFTER_DAYS = 14
    }
}
