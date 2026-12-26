package app.event_scope.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.event_scope.core.model.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var defs: RoomDefinitionRepository
    private lateinit var recs: RoomRecordRepository
    private var now = 1_000L

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val clock = Clock { now++ }
        val ids = UuidV7Generator(clock, Random(1))
        defs = RoomDefinitionRepository(db, ids, clock)
        recs = RoomRecordRepository(db, ids, clock, DeviceId("dev"))
    }

    @After fun tearDown() = db.close()

    private fun meta(id: String) = SyncMeta(id, 0, 0, null, "dev")
    private val definition = EventDefinition(meta("d"), null, "coffee", "Coffee", mode = EventMode.POINT)
    private val amount = FieldDefinition(meta("f"), "d", "amount", "Amount", FieldType.NUMBER)

    private fun record(id: String, ext: String? = null, n: Double = 1.0) = EventRecord(
        meta(id), "d", 5_000, null, "UTC", source = SourceKind.INTENT_API, externalId = ext,
        values = listOf(FieldValue("f", num = n)),
    )

    @Test fun roundTripKeepsTypedValue() = runBlocking {
        defs.saveDefinition(definition, listOf(amount), emptyList())
        recs.save(record("r1", n = 2.5))
        assertEquals(2.5, recs.getRecord("r1")!!.values.single().num!!, 0.0)
    }

    @Test fun sameExternalIdUpdatesInsteadOfDuplicating() = runBlocking {
        defs.saveDefinition(definition, listOf(amount), emptyList())
        recs.save(record("r1", "ext", 1.0))
        recs.save(record("r2", "ext", 3.0))
        assertEquals(1, recs.countFor("d"))
        assertEquals(3.0, recs.getRecord("r1")!!.values.single().num!!, 0.0)
    }

    @Test fun modeLockedOnceRecordsExist() = runBlocking {
        defs.saveDefinition(definition, listOf(amount), emptyList())
        recs.save(record("r1"))
        try {
            defs.saveDefinition(definition.copy(mode = EventMode.DURATION), listOf(amount), emptyList())
            fail("expected ValidationException")
        } catch (e: ValidationException) {
            assertTrue(e.errors.any { it.code == "mode_locked" })
        }
    }

    @Test fun invalidRecordRejected() = runBlocking {
        defs.saveDefinition(definition, listOf(amount.copy(required = true)), emptyList())
        try {
            recs.save(record("r1").copy(values = emptyList()))
            fail("expected ValidationException")
        } catch (e: ValidationException) {
            assertTrue(e.errors.any { it.code == "required" })
        }
    }

    @Test fun softDeleteAndUndelete() = runBlocking {
        defs.saveDefinition(definition, listOf(amount), emptyList())
        recs.save(record("r1"))
        recs.delete("r1")
        assertEquals(null, recs.getRecord("r1"))
        recs.undelete("r1")
        assertEquals("r1", recs.getRecord("r1")!!.meta.id)
    }

    @Test fun onlyOneValueColumnNonNullPerRow() = runBlocking {
        defs.saveDefinition(definition, listOf(amount), emptyList())
        recs.save(record("r1"))
        db.recordDao().values("r1").forEach {
            assertEquals(1, listOf(it.valueNum, it.valueText, it.valueBool, it.optionId).count { v -> v != null })
        }
    }
}
