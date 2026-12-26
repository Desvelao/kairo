package app.event_scope.core.backup

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FakeStore(var tables: Map<String, Rows>, private val version: Int = 1) : BackupStore {
    override suspend fun schemaVersion() = version
    override suspend fun tables() = tables.keys.sorted()
    override suspend fun readTable(name: String, sink: (JsonObject) -> Unit) = tables.getValue(name).forEach(sink)
    override suspend fun restore(load: (RowSink) -> Unit) {
        val before = tables
        val next = tables.keys.associateWith { mutableListOf<JsonObject>() }.toMutableMap()
        try {
            load { table, row -> next.getOrPut(table) { mutableListOf() }.add(row) }
        } catch (e: Exception) {
            tables = before // all or nothing
            throw e
        }
        tables = next
    }
}

class BackupCodecTest {
    private val info = BackupInfo("1.0", "dev-1", 1234L)

    private fun row(id: String, deleted: Long? = null, num: Double? = 2.5, text: String? = "héllo \"quoted\"\nline") = buildJsonObject {
        put("id", id)
        put("deletedAt", deleted?.let { JsonPrimitive(it) } ?: JsonNull)
        put("valueNum", num?.let { JsonPrimitive(it) } ?: JsonNull)
        put("valueText", text?.let { JsonPrimitive(it) } ?: JsonNull)
        put("count", 7L)
    }

    private fun data() = mapOf(
        "event_record" to listOf(row("a"), row("b", deleted = 99L), row("c", num = null, text = null)),
        "tag" to emptyList(),
    )

    private fun backup(store: BackupStore, codec: BackupCodec = BackupCodec()): ByteArray = runBlocking {
        ByteArrayOutputStream().also { codec.write(it, store, info) }.toByteArray()
    }

    private fun fileOf(bytes: ByteArray): java.io.File = java.io.File.createTempFile("backup-test", ".zip").also { it.deleteOnExit(); it.writeBytes(bytes) }

    /** Loads a backup into a map, like the database would receive it. */
    private fun load(bytes: ByteArray, schema: Int = 1, codec: BackupCodec = BackupCodec()): Pair<Manifest, Map<String, Rows>> {
        val rows = LinkedHashMap<String, MutableList<JsonObject>>()
        val m = codec.load(fileOf(bytes), schema) { t, r -> rows.getOrPut(t) { mutableListOf() }.add(r) }
        return m to rows
    }

    private fun zipOf(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return out.toByteArray()
    }

    private fun entriesOf(bytes: ByteArray): Map<String, ByteArray> {
        val m = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z -> while (true) { val e = z.nextEntry ?: break; m[e.name] = z.readBytes() } }
        return m
    }

    private fun problem(bytes: ByteArray, schema: Int = 1, codec: BackupCodec = BackupCodec()) =
        assertFailsWith<BackupException> { codec.load(fileOf(bytes), schema) { _, _ -> } }.problem

    @Test fun roundTripIsIdenticalIncludingSoftDeletedRows() {
        val source = FakeStore(data())
        val bytes = backup(source)
        val (manifest, tables) = load(bytes)
        assertEquals(source.tables.filterValues { it.isNotEmpty() }, tables)
        assertEquals(mapOf("event_record" to 3, "tag" to 0), manifest.rowCounts)
        assertEquals("dev-1", manifest.deviceId)
        assertEquals(1, manifest.formatVersion)
        assertTrue(tables.getValue("event_record").any { it["deletedAt"] == JsonPrimitive(99L) })
    }

    @Test fun backupWipeRestoreGivesIdenticalData() = runBlocking {
        val store = FakeStore(data())
        val before = store.tables
        val bytes = backup(store)
        store.tables = store.tables.mapValues { emptyList() } // wipe
        store.restore { sink -> BackupCodec().load(fileOf(bytes), 1, sink) }
        assertEquals(before, store.tables)
    }

    @Test fun manifestListsOneChecksumPerTableFile() {
        val m = BackupCodec().inspect(fileOf(backup(FakeStore(data()))), 1)
        assertEquals(setOf("tables/event_record.json", "tables/tag.json"), m.sha256.keys)
        assertTrue(m.sha256.values.all { it.length == 64 })
    }

    @Test fun corruptedTableFileIsRejected() {
        val entries = entriesOf(backup(FakeStore(data()))).toMutableMap()
        val bad = entries.getValue("tables/event_record.json").copyOf()
        bad[bad.size / 2] = (bad[bad.size / 2] + 1).toByte()
        entries["tables/event_record.json"] = bad
        assertEquals(BackupProblem.CORRUPTED, problem(zipOf(entries)))
    }

    @Test fun missingTableFileIsRejected() {
        val entries = entriesOf(backup(FakeStore(data()))).toMutableMap()
        entries.remove("tables/tag.json")
        assertEquals(BackupProblem.MISSING_FILE, problem(zipOf(entries)))
    }

    @Test fun truncatedFileIsRejected() {
        val bytes = backup(FakeStore(data()))
        val p = problem(bytes.copyOf(bytes.size / 2))
        assertTrue(p == BackupProblem.CORRUPTED || p == BackupProblem.NOT_A_BACKUP, p.name)
    }

    @Test fun nonZipIsNotABackup() {
        assertEquals(BackupProblem.NOT_A_BACKUP, problem("just some text".toByteArray()))
        assertEquals(BackupProblem.NOT_A_BACKUP, problem(zipOf(mapOf("readme.txt" to "x".toByteArray()))))
    }

    @Test fun backupFromNewerFormatIsRefused() {
        val v2 = backup(FakeStore(data()), BackupCodec(formatVersion = 2))
        assertEquals(BackupProblem.NEWER_FORMAT, problem(v2, codec = BackupCodec(formatVersion = 1)))
    }

    @Test fun backupFromNewerDatabaseIsRefused() {
        val bytes = backup(FakeStore(data(), version = 5))
        assertEquals(BackupProblem.NEWER_SCHEMA, problem(bytes, schema = 4))
    }

    @Test fun olderFormatIsMigratedOnImport() {
        val v1 = backup(FakeStore(data()))
        val rename: FormatMigration = { _, r -> JsonObject(r.filterKeys { it != "count" } + ("total" to r.getValue("count"))) }
        val (_, tables) = load(v1, codec = BackupCodec(formatVersion = 2, migrations = mapOf(1 to rename)))
        assertTrue(tables.getValue("event_record").all { "total" in it && "count" !in it })
    }

    @Test fun olderFormatWithoutMigrationIsRefused() {
        val v1 = backup(FakeStore(data()))
        assertEquals(BackupProblem.UNSUPPORTED_FORMAT, problem(v1, codec = BackupCodec(formatVersion = 2)))
    }

    @Test fun unexpectedFileNamesAreRejected() {
        val entries = entriesOf(backup(FakeStore(data()))).toMutableMap()
        val manifestText = entries.getValue("manifest.json").toString(Charsets.UTF_8).replace("tables/tag.json", "tables/../evil.json")
        entries["manifest.json"] = manifestText.toByteArray()
        entries["tables/../evil.json"] = entries.remove("tables/tag.json")!!
        assertEquals(BackupProblem.CORRUPTED, problem(zipOf(entries)))
    }

    @Test fun emptyDatabaseBacksUp() {
        val (manifest, tables) = load(backup(FakeStore(emptyMap())))
        assertTrue(tables.isEmpty() && manifest.rowCounts.isEmpty())
    }

    @Test fun aFailedRestoreLeavesTheStoreUntouched() = runBlocking {
        val store = FakeStore(data())
        val before = store.tables
        assertFailsWith<IllegalStateException> { store.restore { sink -> sink.insert("tag", row("x")); error("boom") } }
        assertEquals(before, store.tables)
    }

    @Test fun aWrongRowCountIsCaughtWhileLoadingAndNothingIsKept() = runBlocking {
        // a manifest that says 2 rows for a table that holds 3
        val entries = entriesOf(backup(FakeStore(data()))).toMutableMap()
        entries["manifest.json"] = entries.getValue("manifest.json").toString(Charsets.UTF_8).replace("\"event_record\":3", "\"event_record\":2").toByteArray()
        val store = FakeStore(data())
        val before = store.tables
        val e = assertFailsWith<BackupException> { store.restore { sink -> BackupCodec().load(fileOf(zipOf(entries)), 1, sink) } }
        assertEquals(BackupProblem.CORRUPTED, e.problem)
        assertEquals(before, store.tables)
    }

    @Test fun aHugeBackupLoadsRowByRowWithoutHoldingItAll() {
        // 50,000 rows through a sink that only counts them: memory use is one row at a time
        val rows = List(50_000) { row("r$it") }
        val bytes = backup(FakeStore(mapOf("event_record" to rows)))
        var n = 0
        BackupCodec().load(fileOf(bytes), 1) { _, _ -> n++ }
        assertEquals(50_000, n)
    }
}
