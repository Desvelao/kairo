package app.event_scope.core.backup

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeToSequence
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Upgrades one row written with format N to format N + 1; return the row unchanged if nothing applies to its table. */
typealias FormatMigration = (table: String, row: JsonObject) -> JsonObject

/**
 * Reads and writes the portable backup: a ZIP with `manifest.json` and one JSON array per table under `tables/`.
 * It is the single format behind manual backup, scheduled backup, restore and, later, merge and sync.
 *
 * Writing and loading both stream: a backup of 100,000 records is never held in memory. Loading validates the whole file
 * first (version, every checksum), so a damaged backup is refused before any row is touched.
 */
class BackupCodec(
    private val formatVersion: Int = FORMAT_VERSION,
    /** Key N upgrades format N to N + 1. */
    private val migrations: Map<Int, FormatMigration> = emptyMap(),
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun write(out: OutputStream, store: BackupStore, info: BackupInfo): Manifest {
        val hashes = LinkedHashMap<String, String>()
        val counts = LinkedHashMap<String, Int>()
        val zip = ZipOutputStream(out)
        for (table in store.tables()) {
            val path = "$TABLE_DIR$table.json"
            zip.putNextEntry(ZipEntry(path))
            val digest = MessageDigest.getInstance("SHA-256")
            val writer = DigestOutputStream(KeepOpen(zip), digest).bufferedWriter(Charsets.UTF_8)
            var n = 0
            writer.write("[")
            store.readTable(table) { row ->
                if (n++ > 0) writer.write(",")
                writer.write(json.encodeToString(JsonObject.serializer(), row))
            }
            writer.write("]")
            writer.flush()
            zip.closeEntry()
            hashes[path] = digest.digest().toHex()
            counts[table] = n
        }
        val manifest = Manifest(formatVersion, info.appVersion, store.schemaVersion(), info.nowMillis, info.deviceId, counts, hashes)
        zip.putNextEntry(ZipEntry(MANIFEST))
        zip.write(json.encodeToString(Manifest.serializer(), manifest).toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        zip.finish()
        zip.flush()
        return manifest
    }

    /**
     * Validates a backup file: a ZIP with a manifest, not newer than this app, every table file present with its recorded
     * checksum. Throws [BackupException] otherwise. Returns the manifest (the row counts are checked while loading).
     */
    fun inspect(file: File, currentSchemaVersion: Int): Manifest = open(file) { zip -> validate(zip, currentSchemaVersion) }

    /** Validates, then streams every row through [sink], upgrading older formats row by row. Returns the manifest. */
    @OptIn(ExperimentalSerializationApi::class)
    fun load(file: File, currentSchemaVersion: Int, sink: RowSink): Manifest = open(file) { zip ->
        val manifest = validate(zip, currentSchemaVersion)
        for ((path, expected) in manifest.rowCounts.mapKeys { "$TABLE_DIR${it.key}.json" }) {
            val table = path.removePrefix(TABLE_DIR).removeSuffix(".json")
            var n = 0
            try {
                zip.getInputStream(zip.getEntry(path)).buffered().use { input ->
                    for (row in json.decodeToSequence(input, JsonObject.serializer())) {
                        sink.insert(table, upgrade(table, row, manifest.formatVersion))
                        n++
                    }
                }
            } catch (e: BackupException) {
                throw e
            } catch (e: IOException) {
                throw BackupException(BackupProblem.CORRUPTED, "$path could not be read", e)
            } catch (e: IllegalArgumentException) {
                throw BackupException(BackupProblem.CORRUPTED, "$path is not a list of rows", e)
            }
            if (n != expected) throw BackupException(BackupProblem.CORRUPTED, "$path has the wrong row count")
        }
        manifest
    }

    private fun upgrade(table: String, row: JsonObject, from: Int): JsonObject {
        var r = row
        for (v in from until formatVersion) r = (migrations[v] ?: throw BackupException(BackupProblem.UNSUPPORTED_FORMAT, "no migration from format $v"))(table, r)
        return r
    }

    private fun validate(zip: ZipFile, currentSchemaVersion: Int): Manifest {
        val entry = zip.getEntry(MANIFEST) ?: throw BackupException(BackupProblem.NOT_A_BACKUP, "manifest.json is missing")
        val manifest = try {
            json.decodeFromString(Manifest.serializer(), zip.getInputStream(entry).use { it.readBytes() }.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            throw BackupException(BackupProblem.CORRUPTED, "manifest.json is unreadable", e)
        }
        if (manifest.formatVersion > formatVersion) throw BackupException(BackupProblem.NEWER_FORMAT, "backup format ${manifest.formatVersion} is newer than $formatVersion")
        if (manifest.formatVersion < 1) throw BackupException(BackupProblem.UNSUPPORTED_FORMAT, "unknown format ${manifest.formatVersion}")
        if (manifest.schemaVersion > currentSchemaVersion) throw BackupException(BackupProblem.NEWER_SCHEMA, "database version ${manifest.schemaVersion} is newer than $currentSchemaVersion")
        for (v in manifest.formatVersion until formatVersion) {
            if (migrations[v] == null) throw BackupException(BackupProblem.UNSUPPORTED_FORMAT, "no migration from format $v")
        }
        for ((path, expected) in manifest.sha256) {
            val name = path.removePrefix(TABLE_DIR).removeSuffix(".json")
            if (!path.startsWith(TABLE_DIR) || !path.endsWith(".json") || !TABLE_NAME.matches(name)) throw BackupException(BackupProblem.CORRUPTED, "unexpected file $path")
            val file = zip.getEntry(path) ?: throw BackupException(BackupProblem.MISSING_FILE, "$path is missing")
            val digest = MessageDigest.getInstance("SHA-256")
            try {
                zip.getInputStream(file).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
                }
            } catch (e: IOException) {
                throw BackupException(BackupProblem.CORRUPTED, "$path could not be read", e)
            }
            if (digest.digest().toHex() != expected) throw BackupException(BackupProblem.CORRUPTED, "$path does not match its checksum")
        }
        if (manifest.rowCounts.keys.any { "$TABLE_DIR$it.json" !in manifest.sha256 }) throw BackupException(BackupProblem.CORRUPTED, "a table has no checksum")
        return manifest
    }

    private fun <T> open(file: File, block: (ZipFile) -> T): T {
        val zip = try {
            ZipFile(file)
        } catch (e: ZipException) {
            throw BackupException(BackupProblem.NOT_A_BACKUP, "not a ZIP file", e)
        } catch (e: IOException) {
            throw BackupException(BackupProblem.CORRUPTED, "the file could not be read", e)
        }
        return zip.use(block)
    }

    /** Lets a writer finish an entry without closing the whole ZIP underneath it. */
    private class KeepOpen(out: OutputStream) : FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun close() = flush()
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    companion object {
        const val FORMAT_VERSION = 1
        const val MANIFEST = "manifest.json"
        const val TABLE_DIR = "tables/"
        private val TABLE_NAME = Regex("[A-Za-z0-9_]+")
    }
}
