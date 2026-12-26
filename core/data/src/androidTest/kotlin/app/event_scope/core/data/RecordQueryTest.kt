package app.event_scope.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.event_scope.core.model.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class RecordQueryTest {
    private lateinit var db: AppDatabase
    private lateinit var defs: RoomDefinitionRepository
    private lateinit var recs: RoomRecordRepository
    private lateinit var tags: RoomTagRepository
    private var now = 2_000_000L

    @Before fun setUp() { runBlocking { seed() } }

    private suspend fun seed() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val clock = Clock { now++ }
        val ids = UuidV7Generator(clock, Random(11))
        defs = RoomDefinitionRepository(db, ids, clock)
        recs = RoomRecordRepository(db, ids, clock, DeviceId("dev"))
        tags = RoomTagRepository(db, ids, clock, DeviceId("dev"))
        val kind = FieldDefinition(meta("kind"), "run", "kind", "Kind", FieldType.SINGLE_SELECT)
        defs.saveDefinition(EventDefinition(meta("run"), null, "run", "Running", mode = EventMode.DURATION), listOf(kind), listOf(FieldOption(meta("o1"), "kind", "Intervals")))
        val note = FieldDefinition(meta("what"), "coffee", "what", "What", FieldType.TEXT)
        defs.saveDefinition(EventDefinition(meta("coffee"), null, "coffee", "Coffee", mode = EventMode.POINT), listOf(note), emptyList())
        val t1 = tags.idsForNames(listOf("morning"))
        // r1 10:00-11:00 (1 h) with the "Intervals" option and tag; r2 12:00-12:30; r3 running; c1 coffee "flat white"; c2 coffee with a % in its note
        recs.save(rec("r1", "run", 1_000, 1_000 + 3_600_000, values = listOf(FieldValue("kind", optionId = "o1")), tagIds = t1))
        recs.save(rec("r2", "run", 5_000_000, 5_000_000 + 1_800_000, notes = "easy jog"))
        recs.save(rec("r3", "run", 9_000_000, null))
        recs.save(rec("c1", "coffee", 2_000_000, null, values = listOf(FieldValue("what", text = "Flat White"))))
        recs.save(rec("c2", "coffee", 3_000_000, null, notes = "100% done"))
        recs.save(rec("gone", "coffee", 4_000_000, null)); recs.delete("gone")
        recs.save(rec("inbox", "coffee", 4_500_000, null).copy(reviewState = ReviewState.PENDING))
    }

    @After fun tearDown() = db.close()

    private fun meta(id: String) = SyncMeta(id, 0, 0, null, "dev")
    private fun rec(id: String, def: String, start: Long, end: Long?, notes: String = "", values: List<FieldValue> = emptyList(), tagIds: Set<String> = emptySet()) =
        EventRecord(meta(id), def, start, end, "UTC", notes = notes, values = values, tagIds = tagIds)

    private fun ids(q: RecordQuery, limit: Int = 50, offset: Int = 0) = runBlocking { recs.page(q, limit, offset).map { it.meta.id } }

    @Test fun deletedAndPendingRecordsAreNeverListed() {
        assertEquals(listOf("r3", "r2", "c2", "c1", "r1"), ids(RecordQuery()))
        assertEquals(5, runBlocking { recs.countMatching(RecordQuery()) })
    }

    @Test fun textSearchCoversNotesTypeNamesValuesOptionsAndTags() {
        assertEquals(listOf("r2"), ids(RecordQuery(text = "JOG")))
        assertEquals(listOf("c2", "c1"), ids(RecordQuery(text = "coff")))
        assertEquals(listOf("c1"), ids(RecordQuery(text = "flat white")))
        assertEquals(listOf("r1"), ids(RecordQuery(text = "interv")))
        assertEquals(listOf("r1"), ids(RecordQuery(text = "morn")))
    }

    @Test fun percentAndUnderscoreAreLiteral() {
        assertEquals(listOf("c2"), ids(RecordQuery(text = "100%")))
        assertEquals(emptyList<String>(), ids(RecordQuery(text = "_")))
    }

    @Test fun typeTagRangeAndStatusFilters() {
        assertEquals(listOf("c2", "c1"), ids(RecordQuery(definitionIds = setOf("coffee"))))
        // category: only event types inside the category match; the same filter combines with the type filter
        runBlocking {
            defs.saveCategory(Category(meta("cat"), "Health", 0, "", 0))
            val run = defs.getDefinition("run")!!
            defs.saveDefinition(run.copy(categoryId = "cat"), defs.getFields("run", true), emptyList())
        }
        assertEquals(listOf("r3", "r2", "r1"), ids(RecordQuery(categoryIds = setOf("cat"))))
        assertEquals(emptyList<String>(), ids(RecordQuery(categoryIds = setOf("cat"), definitionIds = setOf("coffee"))))
        assertEquals(listOf("r1"), ids(RecordQuery(tagIds = runBlocking { tags.idsForNames(listOf("morning")) })))
        assertEquals(listOf("c2", "c1"), ids(RecordQuery(fromMillis = 2_000_000, toMillis = 3_500_000)))
        assertEquals(listOf("r3"), ids(RecordQuery(status = RecordStatus.RUNNING))) // coffee points are never running
        assertEquals(listOf("r2", "c2", "c1", "r1"), ids(RecordQuery(status = RecordStatus.COMPLETED)))
    }

    @Test fun sortingAndPaging() {
        assertEquals(listOf("r1", "c1", "c2", "r2", "r3"), ids(RecordQuery(sort = RecordSort.OLDEST)))
        assertEquals("r1", ids(RecordQuery(sort = RecordSort.LONGEST)).first())
        assertEquals("r2", ids(RecordQuery(sort = RecordSort.LONGEST, definitionIds = setOf("run"))).get(1))
        assertEquals(listOf("r3", "r2"), ids(RecordQuery(), limit = 2, offset = 0))
        assertEquals(listOf("c2", "c1"), ids(RecordQuery(), limit = 2, offset = 2))
        assertEquals(listOf("r1"), ids(RecordQuery(), limit = 2, offset = 4))
    }

    @Test fun findByExternalSeesTombstones() = runBlocking {
        recs.save(rec("e1", "coffee", 6_000_000, null).copy(source = SourceKind.INTENT_API, externalId = "x-1"))
        recs.delete("e1")
        val found = recs.findByExternal(SourceKind.INTENT_API, "x-1")!!
        assertEquals(true, found.meta.deletedAt != null)
        assertEquals(null, recs.findByExternal(SourceKind.INTENT_API, "nope"))
    }
}
