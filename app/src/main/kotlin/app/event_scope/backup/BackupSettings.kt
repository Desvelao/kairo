package app.event_scope.backup

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class BackupSchedule(val days: Long) { OFF(0), DAILY(1), WEEKLY(7) }

/** Device-specific backup preferences. They live outside the database on purpose: a restore must not change them. */
data class BackupPrefs(
    val folderUri: String? = null,
    val schedule: BackupSchedule = BackupSchedule.OFF,
    val keep: Int = DEFAULT_KEEP,
    /** UTC millis of the last successful backup, manual or automatic. */
    val lastSuccess: Long? = null,
    val lastError: String? = null,
) {
    companion object { const val DEFAULT_KEEP = 7 }
}

@Singleton
class BackupSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("backup", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<BackupPrefs> = _state

    private fun load() = BackupPrefs(
        folderUri = prefs.getString("folder", null),
        schedule = runCatching { BackupSchedule.valueOf(prefs.getString("schedule", null) ?: "") }.getOrDefault(BackupSchedule.OFF),
        keep = prefs.getInt("keep", BackupPrefs.DEFAULT_KEEP),
        lastSuccess = prefs.getLong("last_success", 0L).takeIf { it > 0 },
        lastError = prefs.getString("last_error", null),
    )

    fun update(change: (BackupPrefs) -> BackupPrefs) {
        val next = change(_state.value)
        prefs.edit()
            .putString("folder", next.folderUri)
            .putString("schedule", next.schedule.name)
            .putInt("keep", next.keep)
            .putLong("last_success", next.lastSuccess ?: 0L)
            .putString("last_error", next.lastError)
            .apply()
        _state.value = next
    }
}
