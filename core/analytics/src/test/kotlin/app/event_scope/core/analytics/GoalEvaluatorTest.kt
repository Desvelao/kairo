package app.event_scope.core.analytics

import app.event_scope.core.model.*
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GoalEvaluatorTest {
    private fun goal(
        source: String, measure: Measure, period: Period, comparator: Comparator, target: Double, start: String,
    ) = Goal(
        SyncMeta("g", 0, 0, null, "dev"), "goal", AnalyticsQuery(sources = listOf(source), range = DateRange.All, measures = listOf(measure)),
        period, comparator, target, start, "dash",
    )

    private fun eval(goal: Goal, records: List<EngineRecord> = Seed.records, now: Long = Seed.now): GoalStatus {
        val engine = engine(records, now)
        return runBlocking { GoalEvaluator(engine, { now }, java.time.ZoneId.of("UTC")).evaluate(goal) }
    }

    private fun exercise(id: String, day: String) = rec(id, EX, "${day}T07:00:00", "${day}T08:00:00")

    @Test fun weeklyCountShowsProgressAndStreak() {
        // week of Mar 2: three workouts (met); current week (Mar 9-15): two so far
        val records = listOf("2026-03-02", "2026-03-04", "2026-03-06", "2026-03-09", "2026-03-10").mapIndexed { i, d -> exercise("e$i", d) }
        val s = eval(goal(EX, count(), Period.WEEK, Comparator.AT_LEAST, 3.0, "2026-03-02"), records)
        assertEquals(listOf("2026-W10"), s.history.map { it.key })
        assertTrue(s.history.single().met)
        assertEquals(2.0, s.current!!.value)
        assertFalse(s.current!!.met)
        assertEquals(1, s.currentStreak)
    }

    @Test fun currentPeriodExtendsTheStreakOnceMet() {
        val records = listOf("2026-03-02", "2026-03-04", "2026-03-06", "2026-03-09", "2026-03-10", "2026-03-12").mapIndexed { i, d -> exercise("e$i", d) }
        val s = eval(goal(EX, count(), Period.WEEK, Comparator.AT_LEAST, 3.0, "2026-03-02"), records)
        assertTrue(s.current!!.met)
        assertEquals(2, s.currentStreak)
        assertEquals(2, s.bestStreak)
    }

    @Test fun missedPeriodBreaksTheStreakButBestIsKept() {
        // W8 met (3), W9 missed (1), W10 met (3), W11 met (3)
        val days = listOf("2026-02-16", "2026-02-17", "2026-02-18", "2026-02-24", "2026-03-02", "2026-03-03", "2026-03-04", "2026-03-09", "2026-03-10", "2026-03-11")
        val s = eval(goal(EX, count(), Period.WEEK, Comparator.AT_LEAST, 3.0, "2026-02-16"), days.mapIndexed { i, d -> exercise("e$i", d) })
        assertEquals(listOf(true, false, true), s.history.map { it.met })
        assertEquals(2, s.currentStreak) // W10 + the current week
        assertEquals(2, s.bestStreak)
    }

    @Test fun atMostGoalsAreMetOnlyAfterThePeriodEnds() {
        // coffees per day: 9th 2, 10th 1, 11th 0, 12th 2, 13th-14th 0; "at most 1 a day"
        val s = eval(goal(CF, count(), Period.DAY, Comparator.AT_MOST, 1.0, "2026-03-09"))
        assertEquals(listOf(false, true, true, false, true, true), s.history.map { it.met })
        assertEquals(0.0, s.current!!.value) // today: nothing yet, but a <= goal is not met until the day ends
        assertFalse(s.current!!.met)
        assertEquals(2, s.currentStreak)
        assertEquals(2, s.bestStreak)
    }

    @Test fun noSmokingStyleGoalCountsEmptyDaysAsZero() {
        val s = eval(goal("none", count(), Period.DAY, Comparator.AT_MOST, 0.0, "2026-03-12"), emptyList())
        assertEquals(3, s.history.size) // 12th, 13th, 14th
        assertTrue(s.history.all { it.met && it.value == 0.0 })
        assertEquals(3, s.currentStreak)
    }

    @Test fun averageGoalWithoutDataIsNotMet() {
        // sleep average per day >= 7 h: 9th 8 h, 10th 8 h, 11th none, 12th 6 h
        val s = eval(goal(SL, dur(Aggregation.AVERAGE), Period.DAY, Comparator.AT_LEAST, 7 * 3600.0, "2026-03-09"))
        assertEquals(listOf(true, true, false, false, false, false), s.history.map { it.met })
        assertNull(s.history[2].value)
        assertEquals(0, s.currentStreak)
        assertEquals(2, s.bestStreak)
    }

    @Test fun periodsBeforeTheStartDateAreNotCounted() {
        val s = eval(goal(CF, count(), Period.DAY, Comparator.AT_MOST, 1.0, "2026-03-12"))
        assertEquals(listOf("2026-03-12", "2026-03-13", "2026-03-14"), s.history.map { it.key })
        assertEquals(2, s.bestStreak)
    }

    @Test fun monthlySumReachesTargetInTheCurrentMonth() {
        // 1 + 2 + 1 + 1 + 3 = 8 cups in March
        val s = eval(goal(CF, field(CUPS, Aggregation.SUM), Period.MONTH, Comparator.AT_LEAST, 5.0, "2026-03-01"))
        assertTrue(s.history.isEmpty())
        assertEquals(8.0, s.current!!.value)
        assertTrue(s.current!!.met)
        assertEquals(1, s.currentStreak)
    }

    @Test fun editingTheRuleRecomputesHistory() {
        val base = goal(CF, count(), Period.DAY, Comparator.AT_MOST, 1.0, "2026-03-09")
        assertEquals(2, eval(base).bestStreak)
        // loosened to "at most 2": every completed day is now met
        val loose = eval(base.copy(target = 2.0))
        assertTrue(loose.history.all { it.met })
        assertEquals(6, loose.currentStreak)
    }

    @Test fun goalThatStartsInTheFutureHasNoPeriods() {
        val s = eval(goal(CF, count(), Period.DAY, Comparator.AT_LEAST, 1.0, "2026-04-01"))
        assertNull(s.current)
        assertTrue(s.history.isEmpty())
        assertEquals(0, s.bestStreak)
    }

    @Test fun drillDownReturnsTheRecordsBehindARow() = runBlocking {
        val e = engine()
        val byDay = query(SL, dur(Aggregation.SUM), groupBy = listOf(Dimension.Time(TimeBucket.DAY)))
        // the sleeps that touch 2026-03-10: S1 ends that morning, S2 starts that night
        assertEquals(setOf("S1", "S2"), e.recordsFor(byDay, listOf("2026-03-10")).toSet())
        assertEquals(setOf("S2"), e.recordsFor(byDay, listOf("2026-03-11")).toSet())
        assertEquals(emptyList(), e.recordsFor(byDay, listOf("2026-03-14")))
        assertEquals(5, e.recordsFor(query(EX, count()), emptyList()).size)
        val byTag = query(EX, count(), groupBy = listOf(Dimension.Tag))
        assertEquals(setOf("E1", "E3"), e.recordsFor(byTag, listOf("t1")).toSet())
    }

    @Test fun drillDownWithFewerKeysThanGroupBysCoversEveryRowThatStartsWithThem() = runBlocking {
        // a stacked-bar column is one day split by tag: tapping it means every record of that day
        val e = engine()
        val q = query(EX, count(), groupBy = listOf(Dimension.Time(TimeBucket.DAY), Dimension.Tag))
        val table = e.run(q)
        val day = table.rows.first().keys[0]
        val parts = table.rows.filter { it.keys[0] == day }.flatMap { e.recordsFor(q, it.keys) }.toSet()
        assertTrue(parts.isNotEmpty())
        assertEquals(parts, e.recordsFor(q, listOf(day)).toSet())
    }
}
