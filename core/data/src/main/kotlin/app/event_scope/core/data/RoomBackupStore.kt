package app.event_scope.core.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import app.event_scope.core.backup.BackupMerger
import app.event_scope.core.backup.BackupStore
import app.event_scope.core.backup.MergeResult
import app.event_scope.core.backup.MergeTarget
import app.event_scope.core.backup.RowStamp
import app.event_scope.core.backup.RowSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Backs up every table generically (column name -> value), so a schema change needs no change here and old backups
 * keep loading: columns the backup lacks stay NULL / default, columns it has but the table no longer has are dropped.
 */
@Singleton
class RoomBackupStore @Inject constructor(private val db: AppDatabase) : BackupStore {

    override suspend fun schemaVersion(): Int = withContext(Dispatchers.IO) { db.openHelper.readableDatabase.version }

    override suspend fun tables(): List<String> = withContext(Dispatchers.IO) { tableNames() }

    override suspend fun readTable(name: String, sink: (JsonObject) -> Unit) = withContext(Dispatchers.IO) {
        require(name in tableNames()) { "unknown table $name" }
        db.openHelper.readableDatabase.query("SELECT * FROM `$name`").use { c ->
            val names = c.columnNames
            while (c.moveToNext()) sink(row(c, names))
        }
    }

    override suspend fun restore(load: (RowSink) -> Unit) = withContext(Dispatchers.IO) {
        db.runInTransaction {
            val sdb = db.openHelper.writableDatabase
            val names = tableNames().toSet()
            val columns = HashMap<String, Set<String>>()
            // One prepared INSERT per table and set of columns, reused for every row: ten times faster than ContentValues.
            val statements = HashMap<String, androidx.sqlite.db.SupportSQLiteStatement>()
            names.forEach { sdb.delete(it, null, null) }
            try {
                load { table, row ->
                    // a table that no longer exists is skipped; a column that no longer exists is dropped
                    if (table in names) {
                        val known = columns.getOrPut(table) { columnsOf(table) }
                        val keys = row.keys.filter { it in known }
                        val statement = statements.getOrPut(table + "|" + keys.joinToString(",")) {
                            sdb.compileStatement("INSERT INTO `$table` (${keys.joinToString(",") { "`$it`" }}) VALUES (${keys.joinToString(",") { "?" }})")
                        }
                        statement.clearBindings()
                        keys.forEachIndexed { i, k -> bind(statement, i + 1, row.getValue(k) as? JsonPrimitive ?: JsonNull) }
                        statement.executeInsert()
                    }
                }
            } finally {
                statements.values.forEach { it.close() }
            }
        }
    }

    override suspend fun merge(load: (RowSink) -> Unit): MergeResult = withContext(Dispatchers.IO) {
        db.runInTransaction<MergeResult> {
            val target = SqliteMergeTarget()
            try {
                BackupMerger(target).merge(load)
            } finally {
                target.close()
            }
        }
    }

    /** [MergeTarget] over the open database; runs inside the merge transaction. */
    private inner class SqliteMergeTarget : MergeTarget {
        private val sdb = db.openHelper.writableDatabase
        private val names = tableNames().toSet()
        private val columns = HashMap<String, Set<String>>()
        private val uniques = HashMap<String, List<List<String>>>()
        private val statements = HashMap<String, androidx.sqlite.db.SupportSQLiteStatement>()

        private fun known(table: String) = columns.getOrPut(table) { columnsOf(table) }

        /** Columns of every unique index except the primary key. */
        private fun uniqueIndexes(table: String) = uniques.getOrPut(table) {
            val indexes = sdb.query("PRAGMA index_list(`$table`)").use { c ->
                val name = c.getColumnIndexOrThrow("name"); val unique = c.getColumnIndexOrThrow("unique"); val origin = c.getColumnIndexOrThrow("origin")
                buildList { while (c.moveToNext()) if (c.getInt(unique) == 1 && c.getString(origin) != "pk") add(c.getString(name)) }
            }
            indexes.map { idx -> sdb.query("PRAGMA index_info(`$idx`)").use { c -> val n = c.getColumnIndexOrThrow("name"); buildList { while (c.moveToNext()) add(c.getString(n)) } } }
        }

        override fun find(table: String, id: String): RowStamp? {
            if (table !in names) return null
            return sdb.query("SELECT updatedAt, deletedAt FROM `$table` WHERE id = ?", arrayOf(id)).use { c ->
                if (c.moveToFirst()) RowStamp(c.getLong(0), !c.isNull(1)) else null
            }
        }

        override fun uniqueConflict(table: String, row: JsonObject): Boolean {
            if (table !in names) return false
            val id = (row["id"] as? JsonPrimitive)?.content ?: return false
            return uniqueIndexes(table).any { cols ->
                val values = cols.map { (row[it] as? JsonPrimitive)?.takeIf { v -> v !is JsonNull } }
                if (values.any { it == null }) return@any false // NULLs never collide
                sdb.query(
                    "SELECT 1 FROM `$table` WHERE ${cols.joinToString(" AND ") { "`$it` = ?" }} AND id <> ? LIMIT 1",
                    (values.map { it!!.content } + id).toTypedArray(),
                ).use { it.moveToFirst() }
            }
        }

        override fun upsert(table: String, row: JsonObject) {
            // a table that no longer exists is skipped; a column that no longer exists is dropped
            if (table !in names) return
            val keys = row.keys.filter { it in known(table) }
            val st = statements.getOrPut(table + "|" + keys.joinToString(",")) {
                sdb.compileStatement("INSERT OR REPLACE INTO `$table` (${keys.joinToString(",") { "`$it`" }}) VALUES (${keys.joinToString(",") { "?" }})")
            }
            st.clearBindings()
            keys.forEachIndexed { i, k -> bind(st, i + 1, row.getValue(k) as? JsonPrimitive ?: JsonNull) }
            st.executeInsert()
        }

        override fun deleteWhere(table: String, column: String, value: String) {
            if (table in names) sdb.execSQL("DELETE FROM `$table` WHERE `$column` = ?", arrayOf(value))
        }

        override fun idWhere(table: String, column: String, value: String): String? {
            if (table !in names) return null
            return sdb.query("SELECT id FROM `$table` WHERE `$column` = ? LIMIT 1", arrayOf(value)).use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }

        fun close() = statements.values.forEach { it.close() }
    }

    private fun bind(st: androidx.sqlite.db.SupportSQLiteStatement, index: Int, v: JsonPrimitive) {
        when {
            v is JsonNull -> st.bindNull(index)
            v.isString -> st.bindString(index, v.content)
            else -> v.longOrNull?.let { st.bindLong(index, it) } ?: v.doubleOrNull?.let { st.bindDouble(index, it) } ?: st.bindString(index, v.content)
        }
    }

    private fun tableNames(): List<String> = db.openHelper.readableDatabase.query(
        "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%' " +
            "AND name <> 'room_master_table' ORDER BY name",
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun columnsOf(table: String): Set<String> =
        db.openHelper.readableDatabase.query("PRAGMA table_info(`$table`)").use { c ->
            val i = c.getColumnIndexOrThrow("name")
            buildSet { while (c.moveToNext()) add(c.getString(i)) }
        }

    private fun row(c: Cursor, names: Array<String>): JsonObject = JsonObject(
        names.indices.associate { i ->
            names[i] to when (c.getType(i)) {
                Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(c.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(c.getDouble(i))
                Cursor.FIELD_TYPE_STRING -> JsonPrimitive(c.getString(i))
                Cursor.FIELD_TYPE_BLOB -> JsonPrimitive(Base64.getEncoder().encodeToString(c.getBlob(i)))
                else -> JsonNull
            }
        },
    )

    private fun put(values: ContentValues, key: String, v: JsonPrimitive) {
        when {
            v is JsonNull -> values.putNull(key)
            v.isString -> values.put(key, v.content)
            else -> v.longOrNull?.let { values.put(key, it) } ?: v.doubleOrNull?.let { values.put(key, it) }
                ?: values.put(key, v.content)
        }
    }
}
