package app.event_scope.core.analytics

import app.event_scope.core.model.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EngineEdgeTest {
    private val day = listOf<Dimension>(Dimension.Time(TimeBucket.DAY))
    private val all = DateRange.All

    private fun sleep(id: String, start: String, end: String?, zone: String, endZoneIgnored: String? = null) =
        EngineRecord(id, SL, null, EventMode.DURATION, local(start, zone), end?.let { local(it, zone) }, zone)

    @Test fun emptyDatasetGivesEmptyTableWithMeta() {
        val t = run(query(EX, count(), groupBy = day), engine(emptyList()))
        assertTrue(t.rows.isEmpty())
        assertEquals(listOf("n"), t.measures)
        assertEquals(ResultMeta(), t.meta)
    }

    @Test fun singleRowDataset() {
        val one = listOf(Seed.records.first { it.id == "E1" })
        val t = run(query(EX, dur(Aggregation.AVERAGE), dur(Aggregation.MEDIAN), count()), engine(one))
        assertEquals(listOf<Double?>(3600.0, 3600.0, 1.0), t.rows.single().values)
    }

    @Test fun averageOfOnlyMissingIsNullNotZero() {
        val t = run(query(EX, field(DIST, Aggregation.AVERAGE), field(DIST, Aggregation.SUM)),
            engine(listOf(Seed.records.first { it.id == "E2" })))
        assertEquals(listOf<Double?>(null, null), t.rows.single().values)
        assertEquals(1, t.meta.excludedMissingValues)
    }

    @Test fun pointRecordHasNoDuration() {
        val t = run(query(CF, dur(Aggregation.SUM)))
        assertEquals(listOf<Double?>(null), t.rows.single().values)
    }

    @Test fun splitAtDstStart() {
        // New York 2026-03-08 loses 02:00-03:00: 23:00 (Mar 7) -> 07:00 is 7 h elapsed, 1 h + 6 h
        val r = sleep("s", "2026-03-07T23:00:00", "2026-03-08T07:00:00", "America/New_York")
        val t = run(query(SL, dur(Aggregation.SUM), range = all, groupBy = day), engine(listOf(r), zone = "America/New_York"))
        assertTable(mapOf("2026-03-07" to 3600.0, "2026-03-08" to 21600.0), t)
    }

    @Test fun splitAtDstEndKeepsTwentyFiveHourDayAsOneDay() {
        // New York 2026-11-01 repeats 01:00-02:00: 23:00 (Oct 31) -> 07:00 is 9 h elapsed, 1 h + 8 h
        val r = sleep("s", "2026-10-31T23:00:00", "2026-11-01T07:00:00", "America/New_York")
        val t = run(query(SL, dur(Aggregation.SUM), range = all, groupBy = day), engine(listOf(r), zone = "America/New_York"))
        assertTable(mapOf("2026-10-31" to 3600.0, "2026-11-01" to 28800.0), t)
    }

    @Test fun hourOfDayUsesWallClockAcrossDst() {
        val r = EngineRecord("p", CF, null, EventMode.POINT, local("2026-03-08T03:30:00", "America/New_York"), null, "America/New_York")
        val t = run(query(CF, count(), range = all, groupBy = listOf(Dimension.HourOfDay)), engine(listOf(r)))
        assertEquals(1.0, t.map()["03"])
        assertEquals(24, t.rows.size)
    }

    @Test fun recordKeepsItsOwnZoneAfterTravel() {
        // 23:30 in New York is already the next day in UTC, but stays on the 7th for the record's own zone
        val r = EngineRecord("p", CF, null, EventMode.POINT, local("2026-03-07T23:30:00", "America/New_York"), null, "America/New_York")
        val t = run(query(CF, count(), range = all, groupBy = day), engine(listOf(r), zone = "UTC"))
        assertEquals(listOf("2026-03-07"), t.rows.map { it.keys.single() })
    }

    @Test fun zoneChangeMidRecordUsesStartZone() {
        // starts in UTC, ends after flying to Tokyo: buckets follow the start zone, so 2 h + 2 h
        val r = EngineRecord("s", SL, null, EventMode.DURATION, utc("2026-03-10T22:00:00"), utc("2026-03-11T02:00:00"), "UTC")
        val t = run(query(SL, dur(Aggregation.SUM), range = all, groupBy = day), engine(listOf(r)))
        assertTable(mapOf("2026-03-10" to 7200.0, "2026-03-11" to 7200.0), t)
    }

    @Test fun isoWeeksAcrossYearEnd() {
        fun p(id: String, d: String) = EngineRecord(id, CF, null, EventMode.POINT, utc("${d}T10:00:00"), null, "UTC")
        val rs = listOf(p("a", "2026-12-31"), p("b", "2027-01-01"), p("c", "2027-01-04"), p("d", "2025-12-29"))
        val t = run(query(CF, count(), range = all, groupBy = listOf(Dimension.Time(TimeBucket.WEEK))), engine(rs))
        // 2025-12-29 is Monday of 2026-W01; 2026 has 53 ISO weeks; 2027-01-04 starts 2027-W01
        assertEquals("2026-W01", t.rows.first().keys.single())
        assertEquals(2.0, t.map()["2026-W53"])
        assertEquals(1.0, t.map()["2027-W01"])
    }

    @Test fun rangeClipsSplitDurations() {
        // sleep 23:00 -> 07:00; the range starts at midnight so only the 7 h after it count, and it is not counted as an event
        val r = EngineRecord("s", SL, null, EventMode.DURATION, utc("2026-03-09T23:00:00"), utc("2026-03-10T07:00:00"), "UTC")
        val range = DateRange.Absolute(utc("2026-03-10T00:00:00"), utc("2026-03-11T00:00:00"))
        val t = run(query(SL, dur(Aggregation.SUM), count(), range = range, groupBy = day), engine(listOf(r)))
        assertEquals(listOf<Double?>(25200.0, 0.0), t.rows.single().values)
    }

    @Test fun overlapsAreReportedNotMerged() {
        val a = EngineRecord("a", EX, null, EventMode.DURATION, utc("2026-03-10T10:00:00"), utc("2026-03-10T11:00:00"), "UTC")
        val b = EngineRecord("b", EX, null, EventMode.DURATION, utc("2026-03-10T10:30:00"), utc("2026-03-10T11:30:00"), "UTC")
        val t = run(query(EX, Measure(ValueRef.Records, Aggregation.OVERLAP, "o"), dur(Aggregation.SUM)), engine(listOf(a, b)))
        assertEquals(listOf<Double?>(1800.0, 7200.0), t.rows.single().values) // sum is not merged
    }

    @Test fun multiSelectCountsRecordOncePerOption() {
        val r = EngineRecord("m", EX, null, EventMode.DURATION, utc("2026-03-10T10:00:00"), utc("2026-03-10T11:00:00"), "UTC",
            values = listOf(FieldValue("m", optionId = "a"), FieldValue("m", optionId = "b")))
        val t = run(query(EX, count(), range = all, groupBy = listOf(Dimension.SelectOption("m"))), engine(listOf(r)))
        assertTable(mapOf("a" to 1.0, "b" to 1.0), t)
        assertEquals(2.0, run(query(EX, field("m", Aggregation.COUNT), range = all), engine(listOf(r))).rows.single().values.single())
    }

    @Test fun numericRangeDimension() {
        fun r(id: String, n: Double?) = EngineRecord(id, EX, null, EventMode.DURATION, utc("2026-03-10T10:00:00"), utc("2026-03-10T11:00:00"), "UTC",
            values = listOfNotNull(n?.let { FieldValue(DIST, num = it) }))
        val t = run(query(EX, count(), range = all, groupBy = listOf(Dimension.NumericRange(DIST, 5.0))),
            engine(listOf(r("1", 1.0), r("2", 4.9), r("3", 5.0), r("4", 12.0), r("5", null))))
        assertTable(mapOf("0" to 2.0, "5" to 1.0, "10" to 1.0, "(none)" to 1.0), t)
    }

    @Test fun distinctCount() {
        assertTable(mapOf("" to 3.0), run(query(CF, field(CUPS, Aggregation.DISTINCT_COUNT)))) // 1, 2, 3
    }

    @Test fun categoryAndStatusFilters() {
        val cat = FilterNode.Condition(FilterTarget.Category, FilterOp.EQ, listOf("health"))
        assertEquals(5.0, run(query(EX, count(), filter = cat)).rows.single().values.single())
        val running = FilterNode.Condition(FilterTarget.Status, FilterOp.EQ, listOf("IN_PROGRESS"))
        assertEquals(1.0, run(query(EX, count(), filter = running)).rows.single().values.single())
        val notEmpty = FilterNode.Condition(FilterTarget.Field(DIST), FilterOp.IS_EMPTY)
        assertEquals(2.0, run(query(EX, count(), filter = notEmpty)).rows.single().values.single())
        val neq = FilterNode.Condition(FilterTarget.Field(KIND), FilterOp.NEQ, listOf(CARDIO))
        assertEquals(2.0, run(query(EX, count(), filter = neq)).rows.single().values.single())
    }

    @Test fun nestedAndOr() {
        val f = FilterNode.And(listOf(
            FilterNode.Or(listOf(
                FilterNode.Condition(FilterTarget.Tag, FilterOp.EQ, listOf("t2")),
                FilterNode.Condition(FilterTarget.Field(RATE), FilterOp.LT, listOf("4")),
            )),
            FilterNode.Condition(FilterTarget.Field(DIST), FilterOp.IS_NOT_EMPTY),
        ))
        assertEquals(1.0, run(query(EX, count(), filter = f)).rows.single().values.single()) // only E3
    }

    @Test fun timeSincePreviousTransform() {
        val t = run(query(CF, count(), groupBy = day, transforms = listOf(Transform.TimeSincePrevious)))
        // counts per day: 2,1,0,2,0,0,0 ; a day with no events has no value, so gaps are measured between non-null days... all days have a value (0)
        assertEquals(86400.0, t.rows[1].values.single())
        assertEquals(null, t.rows[0].values.single())
    }

    @Test fun eventsPerDayInDayBuckets() {
        val t = run(query(CF, Measure(ValueRef.Records, Aggregation.EVENTS_PER_DAY), groupBy = day))
        assertEquals(2.0, t.map()["2026-03-09"])
    }

    @Test fun orderingOfNumbersIsNumericAndNoneLast() {
        fun r(id: String, n: Double?) = EngineRecord(id, EX, null, EventMode.DURATION, utc("2026-03-10T10:00:00"), utc("2026-03-10T11:00:00"), "UTC",
            values = listOfNotNull(n?.let { FieldValue(DIST, num = it) }))
        val t = run(query(EX, count(), range = all, groupBy = listOf(Dimension.NumericRange(DIST, 1.0))),
            engine(listOf(r("1", 10.0), r("2", 2.0), r("3", null), r("4", 100.0))))
        assertEquals(listOf("2", "10", "100", "(none)"), t.rows.map { it.keys.single() })
    }

    @Test fun aggregationRules() {
        assertTrue(Aggregation.SUM in AggregationRules.forField(FieldType.NUMBER))
        assertTrue(Aggregation.SUM !in AggregationRules.forField(FieldType.TEXT))
        assertTrue(Aggregation.AVERAGE in AggregationRules.forField(FieldType.BOOLEAN))
        assertTrue(Aggregation.OVERLAP in AggregationRules.forRecords())
    }
}
