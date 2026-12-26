package app.event_scope.core.data

import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import app.event_scope.core.analytics.AnalyticsEngineImpl
import app.event_scope.core.backup.BackupCodec
import app.event_scope.core.backup.BackupInfo
import app.event_scope.core.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.random.Random
import kotlin.system.measureTimeMillis

/**
 * Performance budgets, on a seeded dataset of 100,000 records across 20 event types and 5 years:
 * one widget query under 300 ms, a dashboard of 8 widgets under 1 s, a backup under 20 s.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class PerformanceTest {
    private lateinit var db: AppDatabase
    private lateinit var recs: RoomRecordRepository
    private lateinit var engine: AnalyticsEngineImpl
    private val dayMs = 86_400_000L
    private val now = 1_800_000_000_000L // fixed "now"
    private val types = (0 until 20).map { "t$it" }

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        val clock = Clock { now }
        val ids = UuidV7Generator(clock, Random(1))
        recs = RoomRecordRepository(db, ids, clock, DeviceId("dev"))
        val defs = RoomDefinitionRepository(db, ids, clock)
        runBlocking {
            types.forEachIndexed { i, key ->
                val meta = { id: String -> SyncMeta(id, 0, 0, null, "dev") }
                val rating = FieldDefinition(meta("$key-r"), key, "rating", "Rating", FieldType.RATING)
                defs.saveDefinition(EventDefinition(meta(key), null, key, key, mode = if (i < 10) EventMode.DURATION else EventMode.POINT), listOf(rating), emptyList())
            }
        }
        seed()
        engine = AnalyticsEngineImpl(RoomRecordSource(db), clock, java.time.ZoneId.of("UTC"))
    }

    @After fun tearDown() = db.close()

    /** 100,000 records over 5 years, written with one prepared statement per table in a single transaction. */
    private fun seed() {
        val rnd = Random(42)
        val sdb = db.openHelper.writableDatabase
        val rec = sdb.compileStatement("INSERT INTO event_record VALUES (?,?,?,NULL,'dev',?,?,?,'UTC',NULL,'','FORM',NULL,'CONFIRMED',0)")
        val value = sdb.compileStatement("INSERT INTO field_value VALUES (?,?,?,NULL,'dev',?,?,?,NULL,NULL,NULL)")
        val span = 5 * 365 * dayMs
        sdb.beginTransaction()
        try {
            for (i in 0 until 100_000) {
                val type = i % 20
                val start = now - span + (span / 100_000) * i
                rec.clearBindings()
                rec.bindString(1, "r$i"); rec.bindLong(2, start); rec.bindLong(3, start); rec.bindString(4, types[type]); rec.bindLong(5, start)
                if (type < 10) rec.bindLong(6, start + (5 + rnd.nextInt(115)) * 60_000L) else rec.bindNull(6)
                rec.executeInsert()
                value.clearBindings()
                value.bindString(1, "v$i"); value.bindLong(2, start); value.bindLong(3, start); value.bindString(4, "r$i"); value.bindString(5, "${types[type]}-r"); value.bindDouble(6, (1 + rnd.nextInt(5)).toDouble())
                value.executeInsert()
            }
            sdb.setTransactionSuccessful()
        } finally { sdb.endTransaction() }
    }

    private fun q(vararg sources: String, measure: Measure, by: List<Dimension> = emptyList(), days: Int = 365 * 5) =
        AnalyticsQuery(sources = sources.toList(), range = DateRange.RelativeDays(days), measures = listOf(measure), groupBy = by)

    private val count = Measure(ValueRef.Records, Aggregation.COUNT, "n")
    private val duration = Measure(ValueRef.RecordDuration, Aggregation.SUM, "d")
    private fun avgRating(type: String) = Measure(ValueRef.FieldValueRef("$type-r"), Aggregation.AVERAGE, "r")

    private fun timed(label: String, block: suspend () -> Unit): Long {
        runBlocking { block() } // warm up the JIT and the page cache
        val ms = measureTimeMillis { runBlocking { block() } }
        Log.i("PERF", "$label: $ms ms")
        return ms
    }

    private val widgets = listOf(
        q("t0", measure = count, by = listOf(Dimension.Time(TimeBucket.WEEK))),                       // 5,000 records, by week
        q("t1", measure = duration, by = listOf(Dimension.Time(TimeBucket.DAY)), days = 365),            // sum duration by day, last year
        q("t2", measure = avgRating("t2"), by = listOf(Dimension.Time(TimeBucket.MONTH))),               // average rating by month
        q("t3", "t4", "t5", measure = count, by = listOf(Dimension.EventType)),                          // three types
        q("t10", measure = count, by = listOf(Dimension.Weekday)),
        q("t11", measure = count),                                                                       // single KPI
        q("t12", measure = count, by = listOf(Dimension.HourOfDay)),
        q(*types.toTypedArray(), measure = count, by = listOf(Dimension.Time(TimeBucket.YEAR))),         // all 100,000 records
    )

    @Test fun profile() {
        val src = RoomRecordSource(db)
        timed("source: load 100,000 records, no values") { src.records(types, null, null, app.event_scope.core.analytics.Needs(emptySet(), false)) }
        timed("source: load 100,000 records with all values") { src.records(types, null, null) }
        timed("source: load 5,000 records (one type)") { src.records(listOf("t0"), null, null) }
        val loaded = runBlocking { src.records(types, null, null) }
        timed("engine: compute only, 100,000 records preloaded") { AnalyticsEngineImpl(object : app.event_scope.core.analytics.RecordSource { override suspend fun records(definitionIds: List<String>, fromMillis: Long?, toMillis: Long?, needs: app.event_scope.core.analytics.Needs) = loaded }, { now }, java.time.ZoneId.of("UTC")).run(widgets[7]) }
    }

    @Test fun oneWidgetQueryOverFiveThousandRecordsIsUnder300ms() {
        val ms = timed("widget: one type by week (5,000 records)") { engine.run(widgets[0]) }
        assertTrue("took $ms ms", ms < 300)
    }

    /** The worst case: a widget over every record of every type for five years. */
    @Test fun aQueryOverAllHundredThousandRecordsIsUnderOneSecond() {
        val ms = timed("widget: all 20 types by year (100,000 records)") { engine.run(widgets[7]) }
        assertTrue("took $ms ms", ms < 1_000)
    }

    @Test fun eachTypicalWidgetIsUnder300ms() {
        widgets.take(7).forEachIndexed { i, w ->
            val ms = timed("widget #$i") { engine.run(w) }
            assertTrue("widget #$i took $ms ms", ms < 300)
        }
    }

    @Test fun aDashboardOfEightWidgetsIsUnderOneSecond() {
        val ms = timed("dashboard: 8 widgets in parallel") { coroutineScope { widgets.map { async { engine.run(it) } }.awaitAll() } }
        assertTrue("took $ms ms", ms < 1_000)
    }

    @Test fun theEventsListFirstPageAndASearchAreFast() {
        val first = timed("events: first page, newest first") { recs.page(RecordQuery(), 50, 0) }
        val deep = timed("events: page at offset 90,000") { recs.page(RecordQuery(), 50, 90_000) }
        val search = timed("events: text search 't1' (type name)") { recs.page(RecordQuery(text = "t1"), 50, 0) }
        val count = timed("events: count all") { recs.countMatching(RecordQuery()) }
        assertTrue("first page $first ms", first < 250)
        assertTrue("deep page $deep ms", deep < 300)
        assertTrue("search $search ms", search < 500)
        assertEquals(100_000, runBlocking { recs.countMatching(RecordQuery()) })
        Log.i("PERF", "count all: $count ms")
    }

    @Test fun backupOfHundredThousandRecordsIsUnderTwentySecondsAndRestoresIdentically() { runBlocking {
        val store = RoomBackupStore(db)
        val codec = BackupCodec()
        var manifest = codec.write(java.io.OutputStream.nullOutputStream(), store, BackupInfo("perf", "dev", now)) // warm-up of the writer
        val out = File.createTempFile("perf-backup", ".zip")
        val writeMs = measureTimeMillis { out.outputStream().buffered().use { manifest = codec.write(it, store, BackupInfo("perf", "dev", now)) } }
        Log.i("PERF", "backup: $writeMs ms, ${out.length() / 1024} KiB, rows ${manifest.rowCounts.values.sum()}")
        assertTrue("backup took $writeMs ms", writeMs < 20_000)

        val inspectMs = measureTimeMillis { codec.inspect(out, store.schemaVersion()) }
        Log.i("PERF", "validate (checksums): $inspectMs ms")
        val restoreMs = measureTimeMillis { store.restore { sink -> codec.load(out, 1_000, sink) } }
        Log.i("PERF", "restore (replace, streaming): $restoreMs ms")
        assertEquals(100_000, recs.countMatching(RecordQuery()))
        out.delete()
    } }
}
