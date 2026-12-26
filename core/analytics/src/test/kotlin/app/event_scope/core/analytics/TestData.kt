package app.event_scope.core.analytics

import app.event_scope.core.model.*
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

fun utc(s: String): Long = LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli()
fun local(s: String, zone: String): Long = LocalDateTime.parse(s).atZone(ZoneId.of(zone)).toInstant().toEpochMilli()

class FakeSource(private val records: List<EngineRecord>) : RecordSource {
    override suspend fun records(definitionIds: List<String>, fromMillis: Long?, toMillis: Long?, needs: Needs) =
        records.filter { it.definitionId in definitionIds }
}

const val EX = "ex"; const val SL = "sl"; const val CF = "cf"
const val KIND = "kind"; const val DIST = "dist"; const val RATE = "rate"; const val CUPS = "cups"
const val CARDIO = "opt-cardio"; const val STRENGTH = "opt-strength"

fun rec(
    id: String, def: String, start: String, end: String? = null, zone: String = "UTC",
    mode: EventMode = if (def == CF) EventMode.POINT else EventMode.DURATION, tags: Set<String> = emptySet(),
    cat: String? = null, vararg values: FieldValue,
) = EngineRecord(id, def, cat, mode, utc(start), end?.let { utc(it) }, zone, tags, values.toList())

/** Fixed seed dataset used by the golden tests; "now" is Sunday 2026-03-15 12:00 UTC (ISO week 2026-W11). */
object Seed {
    val now = utc("2026-03-15T12:00:00")
    val weekFrom = utc("2026-03-09T00:00:00")
    val weekTo = utc("2026-03-16T00:00:00")

    val records = listOf(
        rec("E1", EX, "2026-03-09T07:00:00", "2026-03-09T08:00:00", tags = setOf("t1"), cat = "health",
            values = arrayOf(FieldValue(KIND, optionId = CARDIO), FieldValue(DIST, num = 5.0), FieldValue(RATE, num = 4.0))),
        rec("E2", EX, "2026-03-10T18:00:00", "2026-03-10T19:30:00", cat = "health",
            values = arrayOf(FieldValue(KIND, optionId = STRENGTH), FieldValue(RATE, num = 3.0))),
        rec("E3", EX, "2026-03-12T07:00:00", "2026-03-12T07:45:00", tags = setOf("t1", "t2"), cat = "health",
            values = arrayOf(FieldValue(KIND, optionId = CARDIO), FieldValue(DIST, num = 7.0), FieldValue(RATE, num = 5.0))),
        rec("E4", EX, "2026-03-15T06:00:00", "2026-03-15T07:00:00", cat = "health",
            values = arrayOf(FieldValue(KIND, optionId = CARDIO), FieldValue(DIST, num = 3.0))),
        rec("E5", EX, "2026-03-15T11:00:00", null, cat = "health", values = arrayOf(FieldValue(KIND, optionId = STRENGTH))),
        rec("S1", SL, "2026-03-09T23:00:00", "2026-03-10T07:00:00", cat = "health"),
        rec("S2", SL, "2026-03-10T22:30:00", "2026-03-11T06:30:00", cat = "health"),
        rec("S3", SL, "2026-03-12T23:30:00", "2026-03-13T05:30:00", cat = "health"),
        rec("C1", CF, "2026-03-09T08:10:00", cat = "home", values = arrayOf(FieldValue(CUPS, num = 1.0))),
        rec("C2", CF, "2026-03-09T14:00:00", cat = "home", values = arrayOf(FieldValue(CUPS, num = 2.0))),
        rec("C3", CF, "2026-03-10T08:05:00", cat = "home", values = arrayOf(FieldValue(CUPS, num = 1.0))),
        rec("C4", CF, "2026-03-12T09:00:00", cat = "home", values = arrayOf(FieldValue(CUPS, num = 1.0))),
        rec("C5", CF, "2026-03-12T15:00:00", cat = "home", values = arrayOf(FieldValue(CUPS, num = 3.0))),
    )
}

fun engine(records: List<EngineRecord> = Seed.records, now: Long = Seed.now, zone: String = "UTC") =
    AnalyticsEngineImpl(FakeSource(records), { now }, ZoneId.of(zone))

fun week() = DateRange.Absolute(Seed.weekFrom, Seed.weekTo)

fun query(
    source: String, vararg measures: Measure, range: DateRange = week(), filter: FilterNode? = null,
    groupBy: List<Dimension> = emptyList(), transforms: List<Transform> = emptyList(), options: QueryOptions = QueryOptions(),
) = AnalyticsQuery(sources = listOf(source), range = range, filter = filter, measures = measures.toList(),
    groupBy = groupBy, transforms = transforms, options = options)

fun count() = Measure(ValueRef.Records, Aggregation.COUNT, "n")
fun dur(a: Aggregation) = Measure(ValueRef.RecordDuration, a, "d")
fun field(id: String, a: Aggregation) = Measure(ValueRef.FieldValueRef(id), a, "v")

fun run(q: AnalyticsQuery, e: AnalyticsEngineImpl = engine()): ResultTable = runBlocking { e.run(q) }

/** First measure of every row, keyed by the joined dimension keys. */
fun ResultTable.map(i: Int = 0): Map<String, Double?> = rows.associate { it.keys.joinToString("|") to it.values[i] }

fun assertTable(expected: Map<String, Double?>, t: ResultTable, i: Int = 0) {
    val actual = t.map(i)
    assertEquals(expected.keys.toList(), actual.keys.toList(), "row keys")
    for ((k, v) in expected) {
        val a = actual[k]
        if (v == null) assertEquals(null, a, "row $k") else { assertNotNull(a, "row $k"); assertEquals(v, a, 1e-9, "row $k") }
    }
}

fun assertEquals(expected: Double, actual: Double, delta: Double, message: String) =
    kotlin.test.assertTrue(kotlin.math.abs(expected - actual) <= delta, "$message: expected $expected but was $actual")
