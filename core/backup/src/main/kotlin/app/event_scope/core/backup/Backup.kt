package app.event_scope.core.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** One table's rows keyed by column name; the same shape for every table, so a schema change never touches the format. */
typealias Rows = List<JsonObject>

/** `manifest.json` inside the ZIP. */
@Serializable
data class Manifest(
    val formatVersion: Int,
    val appVersion: String,
    val schemaVersion: Int,
    val createdAt: Long,
    val deviceId: String,
    val rowCounts: Map<String, Int>,
    /** SHA-256 (hex) of every table file, keyed by its path in the ZIP. */
    val sha256: Map<String, String>,
)

/** Receives the rows of a backup one at a time while it is loaded. */
fun interface RowSink {
    fun insert(table: String, row: JsonObject)
}

/** What the codec needs from the database. Implemented over Room in `:core:data`, over a map in tests. */
interface BackupStore {
    suspend fun schemaVersion(): Int
    suspend fun tables(): List<String>
    /** Streams every row, soft-deleted ones included. */
    suspend fun readTable(name: String, sink: (JsonObject) -> Unit)
    /**
     * Replaces the content of every table, atomically: clears them all, then runs [load], which feeds the new rows to the
     * sink. A table the load does not mention stays empty. If [load] throws, nothing changes. Rows are never all in
     * memory at once, so a backup of any size can be restored.
     */
    suspend fun restore(load: (RowSink) -> Unit)

    /**
     * Merges instead of replacing, atomically, by the rules of [BackupMerger]. [load] is called twice and must feed the
     * whole backup each time. Stores that cannot merge say so.
     */
    suspend fun merge(load: (RowSink) -> Unit): MergeResult = throw UnsupportedOperationException("merge")
}

data class BackupInfo(val appVersion: String, val deviceId: String, val nowMillis: Long)

enum class BackupProblem { NOT_A_BACKUP, CORRUPTED, MISSING_FILE, NEWER_FORMAT, NEWER_SCHEMA, UNSUPPORTED_FORMAT }

class BackupException(val problem: BackupProblem, message: String, cause: Throwable? = null) : Exception(message, cause)
