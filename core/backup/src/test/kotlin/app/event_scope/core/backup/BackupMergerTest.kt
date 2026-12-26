package app.event_scope.core.backup

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Tables as maps, with the unique indexes the real schema has. */
private class MapTarget(val tables: MutableMap<String, MutableMap<String, JsonObject>> = HashMap()) : MergeTarget {
    private val unique = mapOf("event_record" to listOf("source", "externalId"), "tag" to listOf("name"))
    private fun t(name: String) = tables.getOrPut(name) { LinkedHashMap() }

    override fun find(table: String, id: String) = t(table)[id]?.let {
        RowStamp((it["updatedAt"] as JsonPrimitive).content.toLong(), it["deletedAt"] != null && it["deletedAt"] !is JsonNull)
    }
    override fun uniqueConflict(table: String, row: JsonObject): Boolean {
        val cols = unique[table] ?: return false
        if (cols.any { row[it] == null || row[it] is JsonNull }) return false
        return t(table).values.any { o -> o["id"] != row["id"] && cols.all { o[it] == row[it] } }
    }
    override fun upsert(table: String, row: JsonObject) { t(table)[(row["id"] as JsonPrimitive).content] = row }
    override fun deleteWhere(table: String, column: String, value: String) { t(table).values.removeAll { (it[column] as JsonPrimitive).content == value } }
    override fun idWhere(table: String, column: String, value: String) = t(table).values.firstOrNull { (it[column] as? JsonPrimitive)?.content == value }?.get("id")?.let { (it as JsonPrimitive).content }

    fun put(table: String, row: JsonObject) = upsert(table, row)
    fun ids(table: String) = t(table).keys.toSet()
    fun get(table: String, id: String) = t(table).getValue(id)
}

class BackupMergerTest {
    private fun rec(id: String, updated: Long, deleted: Long? = null, notes: String = "", source: String = "FORM", ext: String? = null) = buildJsonObject {
        put("id", id); put("updatedAt", updated); put("deletedAt", deleted?.let { JsonPrimitive(it) } ?: JsonNull)
        put("notes", notes); put("source", source); put("externalId", ext?.let { JsonPrimitive(it) } ?: JsonNull)
    }
    private fun value(id: String, recordId: String, num: Double) = buildJsonObject { put("id", id); put("updatedAt", 1L); put("recordId", recordId); put("valueNum", num) }
    private fun tag(id: String, name: String, updated: Long = 1) = buildJsonObject { put("id", id); put("updatedAt", updated); put("deletedAt", JsonNull); put("name", name) }
    private fun recordTag(id: String, recordId: String, tagId: String) = buildJsonObject { put("id", id); put("updatedAt", 1L); put("recordId", recordId); put("tagId", tagId) }

    private fun merge(target: MapTarget, backup: Map<String, List<JsonObject>>): MergeResult =
        BackupMerger(target).merge { sink -> backup.forEach { (table, rows) -> rows.forEach { sink.insert(table, it) } } }

    @Test fun rowsOnlyOnOneSideAreAddedOrKept() {
        val t = MapTarget().apply { put("event_record", rec("local", 10)) }
        val r = merge(t, mapOf("event_record" to listOf(rec("remote", 5))))
        assertEquals(setOf("local", "remote"), t.ids("event_record"))
        assertEquals(MergeResult(added = 1, updated = 0, kept = 0, skipped = 0), r)
    }

    @Test fun theNewerEditWinsOnEitherSide() {
        val t = MapTarget().apply { put("event_record", rec("a", 10, notes = "local newer")); put("event_record", rec("b", 10, notes = "local older")) }
        val r = merge(t, mapOf("event_record" to listOf(rec("a", 5, notes = "backup older"), rec("b", 20, notes = "backup newer"))))
        assertEquals("local newer", (t.get("event_record", "a")["notes"] as JsonPrimitive).content)
        assertEquals("backup newer", (t.get("event_record", "b")["notes"] as JsonPrimitive).content)
        assertEquals(MergeResult(added = 0, updated = 1, kept = 1, skipped = 0), r)
    }

    @Test fun aDeletionBeatsAnOlderEditAndAnOlderCopyNeverUndoesIt() {
        val t = MapTarget().apply { put("event_record", rec("edited", 10)); put("event_record", rec("deleted", 30, deleted = 30)) }
        merge(t, mapOf("event_record" to listOf(rec("edited", 20, deleted = 20), rec("deleted", 10))))
        assertTrue(t.find("event_record", "edited")!!.deleted)   // deleted at 20 beats the edit at 10
        assertTrue(t.find("event_record", "deleted")!!.deleted)  // the backup's older live copy does not resurrect it
    }

    @Test fun onATieTheDeletionWins() {
        val t = MapTarget().apply { put("event_record", rec("a", 10)) }
        merge(t, mapOf("event_record" to listOf(rec("a", 10, deleted = 10))))
        assertTrue(t.find("event_record", "a")!!.deleted)
        val u = MapTarget().apply { put("event_record", rec("a", 10, deleted = 10)) }
        merge(u, mapOf("event_record" to listOf(rec("a", 10))))
        assertTrue(u.find("event_record", "a")!!.deleted)
    }

    @Test fun valuesAndTagsFollowTheirRecord() {
        val t = MapTarget().apply {
            put("event_record", rec("win", 10)); put("field_value", value("old1", "win", 1.0)); put("record_tag", recordTag("ot", "win", "t1"))
            put("event_record", rec("keep", 50)); put("field_value", value("keep1", "keep", 7.0))
        }
        merge(
            t,
            mapOf(
                "event_record" to listOf(rec("win", 20), rec("keep", 40), rec("new", 1)),
                "field_value" to listOf(value("n1", "win", 2.0), value("n2", "keep", 9.0), value("n3", "new", 3.0)),
            ),
        )
        // the backup's record won: its values replace ours (and the old tag link goes with the old version)
        assertEquals(setOf("keep1", "n1", "n3"), t.ids("field_value"))
        assertTrue(t.ids("record_tag").isEmpty())
    }

    @Test fun theSameExternalIdIsNotAddedTwice() {
        val t = MapTarget().apply { put("event_record", rec("a", 10, source = "INTENT_API", ext = "x1")) }
        val r = merge(t, mapOf("event_record" to listOf(rec("b", 99, source = "INTENT_API", ext = "x1")), "field_value" to listOf(value("v", "b", 1.0))))
        assertEquals(setOf("a"), t.ids("event_record"))
        assertTrue(t.ids("field_value").isEmpty()) // the skipped record's values are not orphaned in
        assertEquals(1, r.skipped)
    }

    @Test fun aTagWithTheSameNameIsTheSameTag() {
        val t = MapTarget().apply { put("tag", tag("local-t", "morning")) }
        val r = merge(
            t,
            mapOf(
                "tag" to listOf(tag("remote-t", "morning"), tag("other", "evening")),
                "event_record" to listOf(rec("r", 1)),
                "record_tag" to listOf(recordTag("rt", "r", "remote-t")),
            ),
        )
        assertEquals(setOf("local-t", "other"), t.ids("tag"))
        assertEquals("local-t", (t.get("record_tag", "rt")["tagId"] as JsonPrimitive).content)
        assertEquals(0, r.skipped)
    }

    @Test fun mergingTheSameBackupTwiceChangesNothing() {
        val t = MapTarget()
        val backup = mapOf("event_record" to listOf(rec("a", 5), rec("b", 6, deleted = 6)), "field_value" to listOf(value("v", "a", 1.0)), "tag" to listOf(tag("t", "x")))
        merge(t, backup)
        val first = t.tables.mapValues { it.value.toMap() }
        val again = merge(t, backup)
        assertEquals(first, t.tables.mapValues { it.value.toMap() })
        assertEquals(0, again.added)
    }
}
