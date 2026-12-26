package app.event_scope.core.backup

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** What a merge did, in rows of the "main" tables (a record's values and tags are counted with the record). */
data class MergeResult(val added: Int, val updated: Int, val kept: Int, val skipped: Int)

/** When a row was last changed and whether it is a soft-deleted tombstone. */
data class RowStamp(val updatedAt: Long, val deleted: Boolean)

/** What [BackupMerger] needs from the database. Implemented over SQLite in `:core:data`, over maps in tests. */
interface MergeTarget {
    fun find(table: String, id: String): RowStamp?

    /** True if writing [row] would break a unique index (other than the id) because a different row already holds the value. */
    fun uniqueConflict(table: String, row: JsonObject): Boolean

    /** Inserts the row, or replaces the row with the same id. Columns the table no longer has are dropped. */
    fun upsert(table: String, row: JsonObject)

    /** Hard-deletes every row of [table] whose [column] equals [value] (the children of a record that is being replaced). */
    fun deleteWhere(table: String, column: String, value: String)

    /** The id of the row of [table] whose [column] equals [value], if any. */
    fun idWhere(table: String, column: String, value: String): String?
}

/**
 * Merges a backup into the current data instead of replacing it. These are the rules a future sync will use:
 *
 * - Rows are matched by id. A row only in the backup is added; one only here is kept.
 * - On both sides, the newer `updatedAt` wins. On a tie a deletion wins, so a delete is never undone by an older copy.
 * - A record's values and tags (`field_value`, `record_tag`) are rewritten as a whole on every save, so they follow
 *   their record: if the backup's record wins, its children replace ours; otherwise ours stay and the backup's are ignored.
 * - A row that would break a unique index (the same `source` + `externalId`, or a second tag with the same name) is never
 *   added twice. A tag with the same name is the same tag: the backup's records are pointed at ours.
 *
 * [load] is called twice (tags and records first, then everything else) and must feed the whole backup each time.
 */
class BackupMerger(private val target: MergeTarget) {
    private var added = 0
    private var updated = 0
    private var kept = 0
    private var skipped = 0

    private val tagRemap = HashMap<String, String>()
    private val replacedRecords = HashSet<String>()

    fun merge(load: (RowSink) -> Unit): MergeResult {
        load { table, row ->
            when (table) {
                TAG -> mergeTag(row)
                RECORD -> if (mergeRow(table, row)) replacedRecords += id(row)
            }
        }
        replacedRecords.forEach { id -> CHILDREN.forEach { (table, column) -> target.deleteWhere(table, column, id) } }
        load { table, row ->
            when (table) {
                TAG, RECORD -> Unit
                in CHILDREN -> {
                    val parent = text(row, CHILDREN.getValue(table))
                    if (parent != null && parent in replacedRecords) target.upsert(table, if (table == RECORD_TAG) remapTag(row) else row)
                }
                else -> mergeRow(table, row)
            }
        }
        return MergeResult(added, updated, kept, skipped)
    }

    private fun mergeTag(row: JsonObject) {
        val name = text(row, "name")
        if (name != null && target.find(TAG, id(row)) == null) {
            val same = target.idWhere(TAG, "name", name)
            if (same != null) { tagRemap[id(row)] = same; return } // the same tag by name: not an extra row
        }
        mergeRow(TAG, row)
    }

    private fun remapTag(row: JsonObject): JsonObject {
        val to = text(row, "tagId")?.let { tagRemap[it] } ?: return row
        return JsonObject(row + ("tagId" to JsonPrimitive(to)))
    }

    /** Applies the rules to one row; true if the backup's version was written. */
    private fun mergeRow(table: String, row: JsonObject): Boolean {
        val id = id(row)
        val local = target.find(table, id)
        val wins = local == null || run {
            val theirs = row["updatedAt"].let { (it as? JsonPrimitive)?.longOrNull } ?: 0L
            val deleted = row["deletedAt"].let { it != null && it !is JsonNull }
            theirs > local.updatedAt || (theirs == local.updatedAt && deleted && !local.deleted)
        }
        if (!wins) { kept++; return false }
        if (target.uniqueConflict(table, row)) { skipped++; return false }
        target.upsert(table, row)
        if (local == null) added++ else updated++
        return true
    }

    private fun id(row: JsonObject) = text(row, "id") ?: throw IllegalArgumentException("a row without an id")
    private fun text(row: JsonObject, key: String) = (row[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private companion object {
        const val TAG = "tag"
        const val RECORD = "event_record"
        const val RECORD_TAG = "record_tag"
        val CHILDREN = mapOf("field_value" to "recordId", RECORD_TAG to "recordId")
    }
}
