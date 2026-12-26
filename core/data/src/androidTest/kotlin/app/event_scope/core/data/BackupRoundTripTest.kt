package app.event_scope.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.event_scope.core.backup.BackupCodec
import app.event_scope.core.backup.BackupInfo
import app.event_scope.core.model.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class BackupRoundTripTest {
    private lateinit var db: AppDatabase
    private lateinit var store: RoomBackupStore
    private lateinit var defs: RoomDefinitionRepository
    private lateinit var recs: RoomRecordRepository
    private var now = 1_000L

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        store = RoomBackupStore(db)
        val clock = Clock { now++ }
        val ids = UuidV7Generator(clock, Random(3))
        defs = RoomDefinitionRepository(db, ids, clock)
        recs = RoomRecordRepository(db, ids, clock, DeviceId("dev"))
    }

    @After fun tearDown() = db.close()

    private fun meta(id: String) = SyncMeta(id, 0, 0, null, "dev")

    /** Dump of every table, sorted, to compare before and after. */
    private fun dump(): Map<String, List<String>> = runBlocking {
        store.tables().associateWith { t ->
            val rows = mutableListOf<String>()
            store.readTable(t) { rows += it.toString() }
            rows.sorted()
        }
    }

    private suspend fun seed() {
        val d = EventDefinition(meta("d"), null, "coffee", "Coffee", mode = EventMode.POINT)
        val amount = FieldDefinition(meta("f"), "d", "amount", "Amount", FieldType.NUMBER)
        val option = FieldDefinition(meta("s"), "d", "kind", "Kind", FieldType.SINGLE_SELECT)
        defs.saveDefinition(d, listOf(amount, option), listOf(FieldOption(meta("o"), "s", "Espresso")))
        for (i in 1..20) {
            recs.save(
                EventRecord(
                    meta("r$i"), "d", 5_000L + i, null, "Europe/Madrid", notes = "note \"$i\" ñ",
                    values = listOf(FieldValue("f", num = i / 4.0), FieldValue("s", optionId = "o")),
                ),
            )
        }
        recs.delete("r3") // a soft-deleted row must survive the round trip
        RoomSavedFilterRepository(db, UuidV7Generator(Clock { now++ }, Random(4)), Clock { now++ }, DeviceId("dev")).save("Saved", "{}")
    }

    @Test fun backupWipeRestoreGivesIdenticalData() = runBlocking {
        seed()
        val before = dump()
        assertTrue(before.getValue("event_record").size == 20)
        assertEquals(1, before.getValue("saved_filter").size)
        val out = ByteArrayOutputStream()
        val codec = BackupCodec()
        codec.write(out, store, BackupInfo("test", "dev", 1L))
        val file = java.io.File.createTempFile("round-trip", ".zip").also { it.writeBytes(out.toByteArray()) }

        db.clearAllTables()
        assertTrue(dump().values.all { it.isEmpty() })

        val version = store.schemaVersion() // not inside the lambda: it runs in the restore transaction
        store.restore { sink -> codec.load(file, version, sink) }
        assertEquals(before, dump())
        assertEquals(null, recs.getRecord("r3")) // still soft-deleted
        assertEquals(2.5, recs.getRecord("r10")!!.values.first { it.num != null }.num!!, 0.0)
    }

    @Test fun failedRestoreRollsBackEverything() = runBlocking {
        seed()
        val before = dump()
        try {
            store.restore { sink ->
                // a row without its NOT NULL columns: the insert fails half way through
                sink.insert("event_record", kotlinx.serialization.json.buildJsonObject { put("id", kotlinx.serialization.json.JsonPrimitive("x")) })
            }
            org.junit.Assert.fail("expected the insert to fail")
        } catch (_: Exception) {
        }
        assertEquals(before, dump())
    }

    @Test fun unknownTablesAndColumnsAreDropped() = runBlocking {
        seed()
        store.restore { sink -> sink.insert("no_such_table", kotlinx.serialization.json.buildJsonObject { }) } // skipped, everything else emptied
        assertTrue(dump().values.all { it.isEmpty() })
    }
}
