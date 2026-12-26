package app.event_scope.core.analytics

import app.event_scope.core.model.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Twenty-plus reference queries over [Seed]; every expected value was worked out by hand (see the comments). */
class GoldenTest {
    private val days = (9..15).map { "2026-03-%02d".format(it) }
    private fun byDay(vararg v: Double?) = days.zip(v.toList()).toMap()

    @Test fun g01_countExercise() = assertTable(mapOf("" to 5.0), run(query(EX, count())))

    @Test fun g02_sumDurationExcludesInProgress() {
        // 3600 + 5400 + 2700 + 3600 = 15300 s; E5 is running
        val t = run(query(EX, dur(Aggregation.SUM)))
        assertTable(mapOf("" to 15300.0), t)
        assertEquals(1, t.meta.excludedInProgress)
    }

    @Test fun g03_sumDurationIncludingInProgress() {
        // E5 runs 11:00 -> now 12:00 = 3600 more
        val t = run(query(EX, dur(Aggregation.SUM), options = QueryOptions(includeInProgress = true)))
        assertTable(mapOf("" to 18900.0), t)
        assertEquals(0, t.meta.excludedInProgress)
    }

    @Test fun g04_averageDuration() = assertTable(mapOf("" to 3825.0), run(query(EX, dur(Aggregation.AVERAGE))))

    @Test fun g05_minAndMaxDuration() {
        val t = run(query(EX, dur(Aggregation.MIN), dur(Aggregation.MAX)))
        assertEquals(listOf<Double?>(2700.0, 5400.0), t.rows.single().values)
    }

    @Test fun g06_medianDuration() = assertTable(mapOf("" to 3600.0), run(query(EX, dur(Aggregation.MEDIAN)))) // 2700,3600,3600,5400

    @Test fun g07_sumDistanceReportsMissing() {
        val t = run(query(EX, field(DIST, Aggregation.SUM)))
        assertTable(mapOf("" to 15.0), t) // 5 + 7 + 3
        assertEquals(2, t.meta.excludedMissingValues) // E2, E5 have no distance
    }

    @Test fun g08_averageRating() {
        val t = run(query(EX, field(RATE, Aggregation.AVERAGE)))
        assertTable(mapOf("" to 4.0), t) // (4+3+5)/3
        assertEquals(2, t.meta.excludedMissingValues) // E4, E5
    }

    @Test fun g09_countByDayFillsEmptyDays() =
        assertTable(byDay(1.0, 1.0, 0.0, 1.0, 0.0, 0.0, 2.0), run(query(EX, count(), groupBy = listOf(Dimension.Time(TimeBucket.DAY)))))

    @Test fun g10_countByWeekday() = assertTable(
        mapOf("1" to 1.0, "2" to 1.0, "3" to 0.0, "4" to 1.0, "5" to 0.0, "6" to 0.0, "7" to 2.0),
        run(query(EX, count(), groupBy = listOf(Dimension.Weekday))),
    )

    @Test fun g11_sleepSplitAcrossMidnight() = assertTable(
        // S1 1h|7h, S2 1.5h|6.5h, S3 0.5h|5.5h
        byDay(3600.0, 30600.0, 23400.0, 1800.0, 19800.0, 0.0, 0.0),
        run(query(SL, dur(Aggregation.SUM), groupBy = listOf(Dimension.Time(TimeBucket.DAY)))),
    )

    @Test fun g12_sleepBoundaryStartMode() = assertTable(
        byDay(28800.0, 28800.0, 0.0, 21600.0, 0.0, 0.0, 0.0),
        run(query(SL, dur(Aggregation.SUM), groupBy = listOf(Dimension.Time(TimeBucket.DAY)), options = QueryOptions(boundaryMode = BoundaryMode.START))),
    )

    @Test fun g13_averageDurationAlwaysStartBucket() = assertTable(
        byDay(28800.0, 28800.0, null, 21600.0, null, null, null),
        run(query(SL, dur(Aggregation.AVERAGE), groupBy = listOf(Dimension.Time(TimeBucket.DAY)))),
    )

    @Test fun g14_durationByOption() = assertTable(
        mapOf(CARDIO to 9900.0, STRENGTH to 5400.0), // cardio 3600+2700+3600; strength E2 only (E5 running)
        run(query(EX, dur(Aggregation.SUM), groupBy = listOf(Dimension.SelectOption(KIND)))),
    )

    @Test fun g15_countByIsoWeek() =
        assertTable(mapOf("2026-W11" to 5.0), run(query(EX, count(), groupBy = listOf(Dimension.Time(TimeBucket.WEEK)))))

    @Test fun g16_andFilter() {
        val f = FilterNode.And(listOf(
            FilterNode.Condition(FilterTarget.Field(KIND), FilterOp.EQ, listOf(CARDIO)),
            FilterNode.Condition(FilterTarget.Field(DIST), FilterOp.GTE, listOf("5")),
        ))
        assertTable(mapOf("" to 2.0), run(query(EX, count(), filter = f))) // E1, E3
    }

    @Test fun g17_orFilter() {
        val f = FilterNode.Or(listOf(
            FilterNode.Condition(FilterTarget.Tag, FilterOp.EQ, listOf("t2")),
            FilterNode.Condition(FilterTarget.Field(KIND), FilterOp.EQ, listOf(STRENGTH)),
        ))
        assertTable(mapOf("" to 3.0), run(query(EX, count(), filter = f))) // E3, E2, E5
    }

    @Test fun g18_cumulativeSum() = assertTable(
        // cups per day 3,1,0,4,0,0,0
        byDay(3.0, 4.0, 4.0, 8.0, 8.0, 8.0, 8.0),
        run(query(CF, field(CUPS, Aggregation.SUM), groupBy = listOf(Dimension.Time(TimeBucket.DAY)), transforms = listOf(Transform.CumulativeSum))),
    )

    @Test fun g19_movingAverage() = assertTable(
        // counts 2,1,0,2,0,0,0 with a trailing window of 2
        byDay(2.0, 1.5, 0.5, 1.0, 1.0, 0.0, 0.0),
        run(query(CF, count(), groupBy = listOf(Dimension.Time(TimeBucket.DAY)), transforms = listOf(Transform.MovingAverage(2)))),
    )

    @Test fun g20_eventsPerDay() =
        assertTable(mapOf("" to 5.0 / 7), run(query(CF, Measure(ValueRef.Records, Aggregation.EVENTS_PER_DAY))))

    @Test fun g21_averageInterval() {
        // gaps 21000 + 65100 + 176100 + 21600 = 283800 s over 4
        assertTable(mapOf("" to 70950.0), run(query(CF, Measure(ValueRef.Records, Aggregation.AVG_INTERVAL))))
    }

    @Test fun g22_timeSinceLast() = // last coffee 03-12 15:00, now 03-15 12:00 = 2 d 21 h
        assertTable(mapOf("" to 248400.0), run(query(CF, Measure(ValueRef.Records, Aggregation.TIME_SINCE_LAST))))

    @Test fun g23_countByTag() = assertTable(
        mapOf("t1" to 2.0, "t2" to 1.0, "(none)" to 3.0),
        run(query(EX, count(), groupBy = listOf(Dimension.Tag))),
    )

    @Test fun g24_periodOverPeriodChange() = assertTable(
        // cups 3,1,0,4,0,0,0 -> percent change; a previous value of 0 or none gives no value
        byDay(null, -200.0 / 3, -100.0, null, -100.0, null, null),
        run(query(CF, field(CUPS, Aggregation.SUM), groupBy = listOf(Dimension.Time(TimeBucket.DAY)), transforms = listOf(Transform.PeriodOverPeriodChange))),
    )

    @Test fun g25_twoDimensions() {
        val t = run(query(EX, count(), groupBy = listOf(Dimension.Time(TimeBucket.WEEK), Dimension.SelectOption(KIND))))
        assertTable(mapOf("2026-W11|$CARDIO" to 3.0, "2026-W11|$STRENGTH" to 2.0), t)
    }

    @Test fun g26_description() {
        val q = query(EX, dur(Aggregation.SUM), range = DateRange.RelativeDays(30), groupBy = listOf(Dimension.Time(TimeBucket.WEEK)),
            filter = FilterNode.Condition(FilterTarget.Field(KIND), FilterOp.EQ, listOf(CARDIO)))
        val text = QueryDescriber.describe(q, Names({ "Exercise" }, { "Type" }, { "Cardio" }))
        assertEquals("Sum of duration, Exercise, Type = Cardio, by week, last 30 days", text)
    }

    @Test fun g27_relativeRangeCountsLocalDays() {
        val t = run(query(CF, count(), range = DateRange.RelativeDays(3), groupBy = listOf(Dimension.Time(TimeBucket.DAY))))
        // 13th-15th: every coffee was on the 9th-12th, so nothing is in range and the table is empty
        assertTrue(t.rows.isEmpty())
    }
}
