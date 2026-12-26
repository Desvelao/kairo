package app.event_scope.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import app.event_scope.core.model.RecordQuery
import app.event_scope.core.model.RecordSort
import app.event_scope.core.model.RecordStatus

/** Builds the SQL for the Events list. Every user value is bound, never concatenated. */
internal object RecordSql {
    private fun like(text: String) = "%" + text.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

    private fun where(q: RecordQuery, args: MutableList<Any>): String {
        val w = StringBuilder("r.deletedAt IS NULL AND r.reviewState = 'CONFIRMED'")
        if (q.definitionIds.isNotEmpty()) {
            w.append(" AND r.definitionId IN (${q.definitionIds.joinToString(",") { "?" }})"); args.addAll(q.definitionIds)
        }
        if (q.categoryIds.isNotEmpty()) {
            w.append(" AND r.definitionId IN (SELECT id FROM event_definition WHERE categoryId IN (${q.categoryIds.joinToString(",") { "?" }}))"); args.addAll(q.categoryIds)
        }
        if (q.tagIds.isNotEmpty()) {
            w.append(" AND r.id IN (SELECT recordId FROM record_tag WHERE deletedAt IS NULL AND tagId IN (${q.tagIds.joinToString(",") { "?" }}))"); args.addAll(q.tagIds)
        }
        q.fromMillis?.let { w.append(" AND r.startAt >= ?"); args += it }
        q.toMillis?.let { w.append(" AND r.startAt < ?"); args += it }
        when (q.status) {
            RecordStatus.ALL -> Unit
            // a point event has no end, but it is never "running": only duration types are
            RecordStatus.RUNNING -> w.append(" AND r.endAt IS NULL AND r.definitionId IN (SELECT id FROM event_definition WHERE mode = 'DURATION')")
            RecordStatus.COMPLETED -> w.append(" AND (r.endAt IS NOT NULL OR r.definitionId IN (SELECT id FROM event_definition WHERE mode = 'POINT'))")
        }
        if (q.text.isNotBlank()) {
            val t = like(q.text)
            w.append(
                " AND (r.notes LIKE ? ESCAPE '\\'" +
                    " OR r.definitionId IN (SELECT id FROM event_definition WHERE name LIKE ? ESCAPE '\\')" +
                    " OR r.id IN (SELECT recordId FROM field_value WHERE deletedAt IS NULL AND valueText LIKE ? ESCAPE '\\')" +
                    " OR r.id IN (SELECT v.recordId FROM field_value v JOIN field_option o ON o.id = v.optionId WHERE v.deletedAt IS NULL AND o.label LIKE ? ESCAPE '\\')" +
                    " OR r.id IN (SELECT rt.recordId FROM record_tag rt JOIN tag t ON t.id = rt.tagId WHERE rt.deletedAt IS NULL AND t.name LIKE ? ESCAPE '\\'))",
            )
            repeat(5) { args += t }
        }
        return w.toString()
    }

    private fun order(sort: RecordSort) = when (sort) {
        RecordSort.NEWEST -> "r.startAt DESC, r.id DESC"
        RecordSort.OLDEST -> "r.startAt ASC, r.id ASC"
        // running timers have no length yet, so they sort as 0
        RecordSort.LONGEST -> "(COALESCE(r.endAt, r.startAt) - r.startAt) DESC, r.startAt DESC, r.id DESC"
        RecordSort.SHORTEST -> "(COALESCE(r.endAt, r.startAt) - r.startAt) ASC, r.startAt DESC, r.id DESC"
    }

    fun page(q: RecordQuery, limit: Int, offset: Int): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val sql = "SELECT r.* FROM event_record r WHERE ${where(q, args)} ORDER BY ${order(q.sort)} LIMIT ? OFFSET ?"
        args += limit; args += offset
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    fun count(q: RecordQuery): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        return SimpleSQLiteQuery("SELECT COUNT(*) FROM event_record r WHERE ${where(q, args)}", args.toTypedArray())
    }
}
