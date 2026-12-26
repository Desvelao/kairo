package app.event_scope.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import app.event_scope.BuildConfig
import app.event_scope.R
import app.event_scope.core.backup.Manifest
import app.event_scope.core.backup.BackupCodec
import app.event_scope.core.backup.BackupInfo
import app.event_scope.core.backup.BackupStore
import app.event_scope.core.backup.MergeResult
import app.event_scope.core.data.DeviceId
import app.event_scope.core.model.Clock
import app.event_scope.core.model.CsvExporter
import app.event_scope.core.model.DefinitionRepository
import app.event_scope.core.model.RecordQuery
import app.event_scope.core.model.RecordRepository
import app.event_scope.core.model.RecordSort
import app.event_scope.core.model.TagRepository
import kotlinx.coroutines.flow.first
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manual and scheduled backup, and restore (replace). Files go through the Storage Access Framework, so no storage
 * permission is needed. One operation at a time.
 */
@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: BackupStore,
    private val settings: BackupSettings,
    private val device: DeviceId,
    private val clock: Clock,
    private val definitions: DefinitionRepository,
    private val records: RecordRepository,
    private val tags: TagRepository,
) {
    private val codec = BackupCodec()
    private val lock = Mutex()

    private val prefix: String
        get() = context.getString(R.string.app_name).lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-') + "-backup-"

    private fun stamp() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(clock.nowMillis()))

    fun suggestedFileName() = prefix + stamp() + ".zip"

    fun suggestedCsvFileName() = prefix.removeSuffix("backup-") + "csv-" + stamp() + ".zip"

    private fun info() = BackupInfo(BuildConfig.VERSION_NAME, device.value, clock.nowMillis())

    /** Writes a backup to a file the user picked. */
    suspend fun backupTo(uri: Uri) = lock.withLock {
        write(uri)
        success()
    }

    private suspend fun write(uri: Uri) = withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("cannot open $uri")
        out.buffered().use { codec.write(it, store, info()) }
    }

    private fun success() = settings.update { it.copy(lastSuccess = clock.nowMillis(), lastError = null) }

    /** Remembers the chosen folder across restarts. */
    fun setFolder(uri: Uri) {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        settings.update { it.copy(folderUri = uri.toString()) }
    }

    /** Scheduled backup: new file in the chosen folder, then the oldest ones beyond the keep limit are deleted. */
    suspend fun runAutomatic() = lock.withLock {
        try {
            withContext(Dispatchers.IO) {
                val prefs = settings.state.value
                val dir = prefs.folderUri?.let { DocumentFile.fromTreeUri(context, Uri.parse(it)) }
                if (dir == null || !dir.canWrite()) throw IOException("backup folder is not available")
                val name = prefix + stamp()
                val file = dir.createFile("application/zip", name) ?: throw IOException("cannot create $name")
                try {
                    write(file.uri)
                } catch (e: Exception) {
                    file.delete() // never leave a half-written backup that looks valid
                    throw e
                }
                val mine = dir.listFiles().filter { f -> f.name?.let { it.startsWith(prefix) && it.endsWith(".zip") } == true }
                    .sortedBy { it.name }
                mine.dropLast(prefs.keep.coerceAtLeast(1)).forEach { it.delete() }
            }
            success()
        } catch (e: Exception) {
            settings.update { it.copy(lastError = e.message ?: e.javaClass.simpleName) }
            throw e
        }
    }

    /** Copies the picked file to private storage: loading needs random access, and a content URI is a one-way stream. */
    private fun <T> withLocalCopy(uri: Uri, block: (File) -> T): T {
        val copy = File.createTempFile("restore", ".zip", context.cacheDir)
        try {
            (context.contentResolver.openInputStream(uri) ?: throw IOException("cannot open $uri")).use { input -> copy.outputStream().use { input.copyTo(it) } }
            return block(copy)
        } finally {
            copy.delete()
        }
    }

    /** Validates a backup file (version and every checksum) and returns what it holds, without changing anything. */
    suspend fun inspect(uri: Uri): Manifest = withContext(Dispatchers.IO) {
        withLocalCopy(uri) { codec.inspect(it, runBlocking { store.schemaVersion() }) }
    }

    /**
     * Replaces all data with the backup. The current data is first saved to the app's private storage, so a bad restore
     * can be undone; the replacement itself streams into one transaction and is all or nothing.
     */
    suspend fun restore(uri: Uri): Manifest = lock.withLock {
        val manifest = inspect(uri)
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "pre-restore").apply { mkdirs() }
            File(dir, "pre-restore-${stamp()}.zip").outputStream().buffered().use { codec.write(it, store, info()) }
            dir.listFiles()?.sortedBy { it.name }?.dropLast(KEEP_PRE_RESTORE)?.forEach { it.delete() }
            // read before the transaction starts: asking the database from another thread inside it waits for the connection the transaction holds
            val version = store.schemaVersion()
            withLocalCopy(uri) { copy -> runBlocking { store.restore { sink -> codec.load(copy, version, sink) } } }
        }
        manifest
    }

    /**
     * Adds a backup's data to the current data instead of replacing it (newer edit wins, a deletion beats an older edit).
     * Takes the same safety copy as [restore] first.
     */
    suspend fun merge(uri: Uri): MergeResult = lock.withLock {
        inspect(uri)
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "pre-restore").apply { mkdirs() }
            File(dir, "pre-merge-${stamp()}.zip").outputStream().buffered().use { codec.write(it, store, info()) }
            dir.listFiles()?.sortedBy { it.name }?.dropLast(KEEP_PRE_RESTORE)?.forEach { it.delete() }
            val version = store.schemaVersion() // read before the merge transaction starts
            withLocalCopy(uri) { copy -> runBlocking { store.merge { sink -> codec.load(copy, version, sink) } } }
        }
    }

    /**
     * Exports every event type to its own CSV inside one ZIP (confirmed, non-deleted records only, oldest first).
     * Records are read a page at a time, so a large history is never all in memory. Returns the number of records written.
     */
    suspend fun exportCsv(uri: Uri): Int = lock.withLock {
        withContext(Dispatchers.IO) {
            val tagNames = tags.observeTags().first().associate { it.meta.id to it.name }
            var total = 0
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("cannot open $uri")
            ZipOutputStream(out.buffered()).use { zip ->
                val used = HashSet<String>()
                for (d in definitions.observeDefinitions(includeArchived = true).first()) {
                    val fields = definitions.getFields(d.meta.id, includeArchived = true)
                    val options = fields.flatMap { definitions.getOptions(it.meta.id) }.associateBy { it.meta.id }
                    val csv = CsvExporter(d, fields, options, tagNames)
                    var name = "${d.key}.csv"
                    while (!used.add(name)) name = "${d.key}-${used.size}.csv"
                    zip.putNextEntry(ZipEntry(name))
                    val writer = zip.writer(Charsets.UTF_8)
                    csv.header(writer)
                    val query = RecordQuery(definitionIds = setOf(d.meta.id), sort = RecordSort.OLDEST)
                    var offset = 0
                    while (true) {
                        val page = records.page(query, CSV_PAGE, offset)
                        page.forEach { csv.record(writer, it) }
                        total += page.size
                        if (page.size < CSV_PAGE) break
                        offset += CSV_PAGE
                    }
                    writer.flush() // not close: that would close the ZIP
                    zip.closeEntry()
                }
            }
            total
        }
    }

    private companion object { const val KEEP_PRE_RESTORE = 3; const val CSV_PAGE = 500 }
}
