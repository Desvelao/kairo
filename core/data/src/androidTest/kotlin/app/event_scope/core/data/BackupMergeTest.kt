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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import kotlin.random.Random

/** Merging a backup from another device into this one, on a real database. */
@RunWith(AndroidJUnit4::class)
class BackupMergeTest {
    private class Device(ctx: Context, val clock: MutableClock, name: String) {
        val db: AppDatabase = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val store = RoomBackupStore(db)
        private val ids = UuidV7Generator(clock, Random(name.hashCode()))
        val defs = RoomDefinitionRepository(db, ids, clock)
        val recs = RoomRecordRepository(db, ids, clock, DeviceId(name))
        val tags = RoomTagRepository(db, ids, clock, DeviceId(name))
    }

    private class MutableClock(var t: Long) : Clock { override fun nowMillis() = t }

    private lateinit var here: Device
    private lateinit var there: Device
    private val codec = BackupCodec()

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        here = Device(ctx, MutableClock(1_000), "here")
        there = Device(ctx, MutableClock(1_000), "there")
    }

    @After fun tearDown() { here.db.close(); there.db.close() }

    private fun meta(id: String) = SyncMeta(id, 0, 0, null, "dev")
    private val definition = EventDefinition(meta("d"), null, "coffee", "Coffee", mode = EventMode.POINT)
    private val amount = FieldDefinition(meta("f"), "d", "amount", "Amount", FieldType.NUMBER)
    private fun record(id: String, n: Double, tags: Set<String> = emptySet()) =
        EventRecord(meta(id), "d", 5_000, null, "UTC", values = listOf(FieldValue("f", num = n)), tagIds = tags)

    /** Both devices start from the same definition, as if one backup had been restored on the other. */
    private fun shareDefinition() = runBlocking {
        listOf(here, there).forEach { it.defs.saveDefinition(definition, listOf(amount), emptyList()) }
    }

    private fun mergeThereIntoHere() = runBlocking {
        val out = ByteArrayOutputStream()
        codec.write(out, there.store, BackupInfo("test", "there", 1L))
        val file = java.io.File.createTempFile("merge", ".zip").also { it.writeBytes(out.toByteArray()) }
        val version = here.store.schemaVersion() // not inside the lambda: it runs in the merge transaction
        here.store.merge { sink -> codec.load(file, version, sink) }.also { file.delete() }
    }

    @Test fun newerEditsWinAndNewRecordsAreAdded() {
        shareDefinition()
        runBlocking {
            here.recs.save(record("same-old", 1.0)); here.recs.save(record("only-here", 5.0))
            there.recs.save(record("same-old", 1.0))
            here.clock.t = 2_000; there.clock.t = 3_000
            here.recs.save(record("edited-here", 2.0)); there.recs.save(record("edited-here", 99.0)) // there is newer
            here.clock.t = 5_000; there.clock.t = 4_000
            here.recs.save(record("edited-here-late", 7.0)); there.recs.save(record("edited-here-late", 8.0)) // here is newer
            there.recs.save(record("only-there", 4.0))
        }
        val r = mergeThereIntoHere()
        runBlocking {
            assertEquals(99.0, here.recs.getRecord("edited-here")!!.values.single().num!!, 0.0)
            assertEquals(7.0, here.recs.getRecord("edited-here-late")!!.values.single().num!!, 0.0)
            assertEquals(5.0, here.recs.getRecord("only-here")!!.values.single().num!!, 0.0)
            assertEquals(4.0, here.recs.getRecord("only-there")!!.values.single().num!!, 0.0)
            assertEquals(5, here.recs.countFor("d"))
        }
        assertTrue(r.added >= 1 && r.updated >= 1 && r.kept >= 1)
    }

    @Test fun aDeletionOnTheOtherDeviceWinsOverAnOlderEditHere() {
        shareDefinition()
        runBlocking {
            here.recs.save(record("gone", 1.0)); there.recs.save(record("gone", 1.0))
            here.clock.t = 2_000; here.recs.save(record("gone", 2.0))      // edited here at 2000
            there.clock.t = 3_000; there.recs.delete("gone")                // deleted there at 3000
        }
        mergeThereIntoHere()
        runBlocking { assertNull(here.recs.getRecord("gone")) }
    }

    @Test fun tagsWithTheSameNameAreMergedAndKeepTheirRecords() {
        shareDefinition()
        runBlocking {
            val localTag = here.tags.idsForNames(listOf("morning")).single()
            val remoteTag = there.tags.idsForNames(listOf("morning")).single()
            assertTrue(localTag != remoteTag) // two devices created "morning" independently
            there.recs.save(record("tagged", 1.0, tags = setOf(remoteTag)))
            mergeThereIntoHere()
            assertEquals(setOf(localTag), here.recs.getRecord("tagged")!!.tagIds)
        }
    }

    @Test fun mergingTwiceIsIdempotent() {
        shareDefinition()
        runBlocking { there.recs.save(record("a", 1.0)); there.recs.save(record("b", 2.0)) }
        mergeThereIntoHere()
        val dump = { runBlocking { here.store.tables().associateWith { t -> mutableListOf<String>().also { l -> runBlocking { here.store.readTable(t) { l += it.toString() } } }.sorted() } } }
        val first = dump()
        val again = mergeThereIntoHere()
        assertEquals(first, dump())
        assertEquals(0, again.added)
        assertNotNull(first)
    }
}
