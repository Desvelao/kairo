package app.event_scope.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.event_scope.core.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class CaptureServiceTest {
    private lateinit var db: AppDatabase
    private lateinit var defs: RoomDefinitionRepository
    private lateinit var recs: RoomRecordRepository
    private lateinit var capture: CaptureService
    private var now = 10_000L

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val clock = Clock { now }
        val ids = UuidV7Generator(clock, Random(7))
        defs = RoomDefinitionRepository(db, ids, clock)
        recs = RoomRecordRepository(db, ids, clock, DeviceId("dev"))
        capture = CaptureService(defs, recs, ids, clock, DeviceId("dev"))
    }

    @After fun tearDown() = db.close()

    private fun meta(id: String) = SyncMeta(id, 0, 0, null, "dev")

    private suspend fun type(id: String, mode: EventMode, vararg fields: FieldDefinition, quick: Boolean = true) =
        defs.saveDefinition(EventDefinition(meta(id), null, id, id, mode = mode, quickLog = quick), fields.toList(), emptyList())

    private fun cups(required: Boolean, default: String?) =
        FieldDefinition(meta("cups"), "coffee", "cups", "Cups", FieldType.NUMBER, required = required, defaultJson = default)

    @Test fun quickLogPointSavesNowWithDefaults() = runBlocking {
        type("coffee", EventMode.POINT, cups(true, "1"))
        val r = capture.quickLog("coffee") as CaptureResult.Logged
        assertEquals(now, r.record.startAt)
        assertEquals(1.0, recs.getRecord(r.record.meta.id)!!.values.single().num!!, 0.0)
        assertEquals(SourceKind.QUICK_LOG, r.record.source)
    }

    @Test fun requiredFieldWithoutDefaultIsNotQuickLoggable() = runBlocking {
        type("coffee", EventMode.POINT, cups(true, null), quick = false)
        assertTrue(capture.quickLog("coffee") is CaptureResult.NotQuickLoggable)
        assertEquals(0, recs.countFor("coffee"))
    }

    @Test fun quickLogOnDurationStartsATimerThatStops() = runBlocking {
        type("work", EventMode.DURATION)
        val started = capture.quickLog("work") as CaptureResult.Started
        assertNull(started.record.endAt)
        assertEquals(1, recs.observeRunning().first().size)
        now += 90_000
        val stopped = capture.stop(started.record.meta.id)!!
        assertEquals(now, stopped.endAt)
        assertTrue(recs.observeRunning().first().isEmpty())
        assertNull(capture.stop(started.record.meta.id)) // stopping twice does nothing
    }

    @Test fun secondTapAsksUnlessAnotherIsAllowedAndTimersRunConcurrently() = runBlocking {
        type("work", EventMode.DURATION)
        type("study", EventMode.DURATION)
        capture.quickLog("work")
        val again = capture.quickLog("work")
        assertTrue(again is CaptureResult.AlreadyRunning)
        assertEquals(1, (again as CaptureResult.AlreadyRunning).running.size)
        assertTrue(capture.quickLog("work", allowSecond = true) is CaptureResult.Started) // two of the same type
        assertTrue(capture.quickLog("study") is CaptureResult.Started) // and another type
        assertEquals(3, recs.observeRunning().first().size)
    }

    @Test fun timerSurvivesRestartBecauseItIsJustARecord() = runBlocking {
        type("work", EventMode.DURATION)
        val id = (capture.quickLog("work") as CaptureResult.Started).record.meta.id
        // a "new process": fresh repositories over the same database
        val clock = Clock { now }
        val ids = UuidV7Generator(clock, Random(9))
        val fresh = CaptureService(RoomDefinitionRepository(db, ids, clock), RoomRecordRepository(db, ids, clock, DeviceId("dev")), ids, clock, DeviceId("dev"))
        now += 5_000
        assertNotNull(fresh.stop(id))
    }

    @Test fun undoRemovesTheRecordAndAnalyticsSeeNothing() = runBlocking {
        type("coffee", EventMode.POINT, cups(true, "1"))
        val r = capture.quickLog("coffee") as CaptureResult.Logged
        capture.undo(r.record.meta.id)
        assertNull(recs.getRecord(r.record.meta.id))
        assertEquals(0, recs.countFor("coffee"))
    }

    @Test fun archivedTypeIsNotQuickLoggable() = runBlocking {
        type("coffee", EventMode.POINT)
        defs.saveDefinition(defs.getDefinition("coffee")!!.copy(archived = true), emptyList(), emptyList())
        assertTrue(capture.quickLog("coffee") is CaptureResult.NotQuickLoggable)
    }

    @Test fun countInRangeAndRunningOf() = runBlocking {
        type("coffee", EventMode.POINT)
        capture.quickLog("coffee")
        assertEquals(1, recs.countInRange("coffee", 0, now + 1))
        assertEquals(0, recs.countInRange("coffee", now + 1, now + 100))
        assertTrue(recs.runningOf("coffee").isEmpty())
        assertTrue(recs.observeRunning().first().isEmpty()) // a point event is never "running"
    }
}
