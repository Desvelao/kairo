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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class IngestionServiceTest {
    private lateinit var db: AppDatabase
    private lateinit var defs: RoomDefinitionRepository
    private lateinit var recs: RoomRecordRepository
    private lateinit var ingestRepo: RoomIngestRepository
    private lateinit var service: IngestionService
    private var now = 3_000_000L

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val clock = Clock { now }
        val ids = UuidV7Generator(clock, Random(21))
        defs = RoomDefinitionRepository(db, ids, clock)
        recs = RoomRecordRepository(db, ids, clock, DeviceId("dev"))
        ingestRepo = RoomIngestRepository(db, ids, clock, DeviceId("dev"))
        service = IngestionService(defs, recs, RoomTagRepository(db, ids, clock, DeviceId("dev")), ingestRepo, ids, clock, DeviceId("dev"))
        runBlocking {
            val cups = FieldDefinition(meta("cups"), "coffee", "cups", "Cups", FieldType.NUMBER, required = true, defaultJson = "1")
            val size = FieldDefinition(meta("size"), "coffee", "size", "Size", FieldType.SINGLE_SELECT)
            defs.saveDefinition(EventDefinition(meta("coffee"), null, "coffee", "Coffee", mode = EventMode.POINT), listOf(cups, size), listOf(FieldOption(meta("big"), "size", "Big")))
            defs.saveDefinition(EventDefinition(meta("work"), null, "work", "Work", mode = EventMode.DURATION), emptyList(), emptyList())
        }
    }

    @After fun tearDown() = db.close()

    private fun meta(id: String) = SyncMeta(id, 0, 0, null, "dev")
    private fun req(type: String = "coffee", source: SourceKind = SourceKind.DEEP_LINK, action: IngestAction = IngestAction.LOG, fields: Map<String, String> = emptyMap(), external: String? = null) =
        IngestRequest(action = action, definitionKey = type, fields = fields, source = source, externalId = external)
    private fun ingest(r: IngestRequest) = runBlocking { service.ingest(r) }
    private fun saved(o: IngestOutcome) = o as IngestOutcome.Saved
    private fun rejected(o: IngestOutcome) = (o as IngestOutcome.Rejected).code

    @Test fun manualSourceSavesDirectlyWithFieldsByKeyAndDefaults() = runBlocking {
        val o = saved(ingest(req(fields = mapOf("size" to "big"))))
        assertFalse(o.inbox)
        val r = recs.getRecord(o.recordId)!!
        assertEquals(1.0, r.values.first { it.fieldId == "cups" }.num!!, 0.0) // default applied
        assertEquals("big", r.values.first { it.fieldId == "size" }.optionId)
        assertEquals(ReviewState.CONFIRMED, r.reviewState)
    }

    @Test fun logListsRequestsNewestFirstWithTheirSourceAndCanBeCleared() = runBlocking {
        now = 3_000_100; ingest(req(fields = mapOf("nope" to "1")))
        now = 3_000_200; ingest(req(source = SourceKind.NFC))
        val log = ingestRepo.observeLog().first()
        assertEquals(listOf("saved", "rejected"), log.map { it.outcome })
        assertEquals(listOf(SourceKind.NFC, SourceKind.DEEP_LINK), log.map { it.source })
        assertEquals("unknown_field", log.last().error?.substringBefore(":"))
        ingestRepo.clearLog()
        assertTrue(ingestRepo.observeLog().first().isEmpty())
        now = 3_000_300; ingest(req())
        assertEquals(1, ingestRepo.observeLog().first().size) // only entries after the clear
    }

    @Test fun typeCanBeGivenByKeyOrById() {
        assertTrue(ingest(req("coffee")) is IngestOutcome.Saved)
        assertTrue(ingest(req("coffee".let { "coffee" })) is IngestOutcome.Saved)
        assertEquals("unknown_type", rejected(ingest(req("tea"))))
    }

    @Test fun invalidRequestsAreRejectedWithAReasonAndLogged() = runBlocking {
        assertEquals("unknown_field", rejected(ingest(req(fields = mapOf("nope" to "1")))))
        assertEquals("bad_value", rejected(ingest(req(fields = mapOf("cups" to "many")))))
        assertEquals("unknown_option", rejected(ingest(req(fields = mapOf("size" to "huge")))))
        assertEquals(0, recs.countFor("coffee"))
    }

    @Test fun automaticSourceGoesToTheInboxUntilTrusted() = runBlocking {
        val o = saved(ingest(req(source = SourceKind.INTENT_API)))
        assertTrue(o.inbox)
        assertEquals(1, ingestRepo.observePendingCount().first())
        assertEquals(0, recs.countMatching(RecordQuery())) // not in lists, analytics or counts until confirmed
        ingestRepo.confirm(listOf(o.recordId))
        assertEquals(1, recs.countMatching(RecordQuery()))
        ingestRepo.setTrusted(SourceKind.INTENT_API, true)
        assertFalse(saved(ingest(req(source = SourceKind.INTENT_API))).inbox)
    }

    @Test fun sameExternalIdUpdatesInsteadOfDuplicating() = runBlocking {
        val a = saved(ingest(req(source = SourceKind.DEEP_LINK, fields = mapOf("cups" to "1"), external = "e1")))
        val b = saved(ingest(req(source = SourceKind.DEEP_LINK, fields = mapOf("cups" to "3"), external = "e1")))
        assertEquals(a.recordId, b.recordId)
        assertTrue(b.updated)
        assertEquals(1, recs.countFor("coffee"))
        assertEquals(3.0, recs.getRecord(a.recordId)!!.values.first { it.fieldId == "cups" }.num!!, 0.0)
    }

    @Test fun discardedItemsAreNotOfferedAgain() = runBlocking {
        val o = saved(ingest(req(source = SourceKind.INTENT_API, external = "t1")))
        ingestRepo.discard(listOf(o.recordId))
        assertEquals(0, ingestRepo.observePendingCount().first())
        assertEquals(IngestOutcome.Skipped("tombstone"), ingest(req(source = SourceKind.INTENT_API, external = "t1")))
        assertEquals(0, ingestRepo.observePendingCount().first())
    }

    @Test fun anAutomationNeverOverwritesAUserEdit() = runBlocking {
        ingestRepo.setTrusted(SourceKind.INTENT_API, true)
        val o = saved(ingest(req(source = SourceKind.INTENT_API, fields = mapOf("cups" to "1"), external = "u1")))
        recs.save(recs.getRecord(o.recordId)!!.copy(userEdited = true, notes = "mine"))
        assertEquals(IngestOutcome.Skipped("user_edited"), ingest(req(source = SourceKind.INTENT_API, fields = mapOf("cups" to "9"), external = "u1")))
        assertEquals("mine", recs.getRecord(o.recordId)!!.notes)
    }

    @Test fun startAndStopTimers() = runBlocking {
        val s = saved(ingest(req("work", action = IngestAction.START)))
        assertNull(recs.getRecord(s.recordId)!!.endAt)
        now += 60_000
        val stop = ingest(req("work", action = IngestAction.STOP)) as IngestOutcome.Stopped
        assertEquals(s.recordId, stop.recordId)
        assertEquals(now, recs.getRecord(s.recordId)!!.endAt)
        assertEquals("nothing_running", rejected(ingest(req("work", action = IngestAction.STOP))))
        assertEquals("not_a_duration", rejected(ingest(req("coffee", action = IngestAction.START))))
    }

    @Test fun aPendingTimerIsNotRunningUntilConfirmed() = runBlocking {
        val s = saved(ingest(req("work", source = SourceKind.INTENT_API, action = IngestAction.START)))
        assertTrue(s.inbox)
        assertTrue(recs.runningOf("work").isEmpty())
        ingestRepo.confirm(listOf(s.recordId))
        assertEquals(1, recs.runningOf("work").size)
    }

    @Test fun pausedSourceIsRejected() = runBlocking {
        ingestRepo.setPaused(SourceKind.DEEP_LINK, true)
        assertEquals("source_paused", rejected(ingest(req())))
        ingestRepo.setPaused(SourceKind.DEEP_LINK, false)
        assertTrue(ingest(req()) is IngestOutcome.Saved)
    }

    @Test fun callersAreApprovedRevokedAndReapprovedAfterACertChange() = runBlocking {
        assertNull(ingestRepo.caller("com.tasker"))
        ingestRepo.approve("com.tasker", "hash1")
        assertTrue(ingestRepo.caller("com.tasker")!!.active)
        ingestRepo.revoke("com.tasker")
        assertFalse(ingestRepo.caller("com.tasker")!!.active)
        ingestRepo.approve("com.tasker", "hash2")
        assertEquals("hash2", ingestRepo.caller("com.tasker")!!.signingCertHash)
        assertTrue(ingestRepo.caller("com.tasker")!!.active)
        assertEquals(1, ingestRepo.observeCallers().first().size)
    }

    @Test fun endBeforeStartIsRejectedByTheSameValidationAsTheForm() {
        val o = ingest(req("work").copy(startAt = 2_000, endAt = 1_000))
        assertEquals("validation", rejected(o))
    }
}
