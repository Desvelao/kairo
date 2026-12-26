package app.event_scope.core.analytics

import app.event_scope.core.model.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** One evaluated period of a goal. */
data class PeriodResult(val key: String, val startMillis: Long, val endMillis: Long, val value: Double?, val met: Boolean, val completed: Boolean)

data class GoalStatus(
    val goal: Goal,
    /** The period that contains now: shows progress ("2 of 3 this week"). Null when the goal has not started yet. */
    val current: PeriodResult?,
    /** Completed periods, oldest first. */
    val history: List<PeriodResult>,
    val currentStreak: Int,
    val bestStreak: Int,
)

/**
 * A goal is an analytics query with one measure, evaluated per period against a target. Everything is computed from
 * the query on demand, so editing a goal recomputes its history and the streaks are never stored (or editable).
 */
class GoalEvaluator(
    private val engine: AnalyticsEngine,
    private val clock: Clock,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    suspend fun evaluate(goal: Goal): GoalStatus {
        val now = clock.nowMillis()
        val bucket = when (goal.period) {
            Period.DAY -> TimeBucket.DAY
            Period.WEEK -> TimeBucket.WEEK
            Period.MONTH -> TimeBucket.MONTH
        }
        val start = runCatching { LocalDate.parse(goal.startDate) }.getOrElse { Instant.ofEpochMilli(now).atZone(zone).toLocalDate() }
        // Periods before the start date are not counted; the period that contains it is.
        val first = Buckets.truncate(start.atStartOfDay(zone), bucket)
        val currentStart = Buckets.truncate(Instant.ofEpochMilli(now).atZone(zone), bucket)
        if (first.isAfter(currentStart)) return GoalStatus(goal, null, emptyList(), 0, 0)

        val measure = goal.query.measures.first()
        val table = engine.run(
            goal.query.copy(
                range = DateRange.Absolute(first.toInstant().toEpochMilli(), Buckets.next(currentStart, bucket).toInstant().toEpochMilli()),
                measures = listOf(measure), groupBy = listOf(Dimension.Time(bucket)), transforms = emptyList(),
                options = goal.query.options.copy(emptyBuckets = true),
            ),
        )
        val byKey = table.rows.associate { it.keys.single() to it.values.first() }
        // A period with no records at all counts as 0 for counting measures, and as "no value" for the rest.
        val noData: Double? = if (measure.agg in COUNTING) 0.0 else null

        val periods = ArrayList<PeriodResult>()
        var cursor = first
        while (!cursor.isAfter(currentStart)) {
            val next = Buckets.next(cursor, bucket)
            val key = Buckets.key(cursor, bucket)
            val completed = next.toInstant().toEpochMilli() <= now
            val value = if (key in byKey) byKey[key] else noData
            periods += PeriodResult(key, cursor.toInstant().toEpochMilli(), next.toInstant().toEpochMilli(), value, isMet(goal, value, completed), completed)
            cursor = next
        }
        val current = periods.lastOrNull()?.takeIf { !it.completed }
        val history = periods.filter { it.completed }

        var run = 0
        var best = 0
        for (p in history) {
            run = if (p.met) run + 1 else 0
            best = maxOf(best, run)
        }
        // The current period extends the streak once it is met; a period can be "met" early only for >= goals.
        val streak = run + if (current?.met == true) 1 else 0
        return GoalStatus(goal, current, history, streak, maxOf(best, streak))
    }

    /** <= and = goals (such as "no smoking") count a period as met only after it ends. */
    private fun isMet(goal: Goal, value: Double?, completed: Boolean): Boolean {
        if (value == null) return false
        return when (goal.comparator) {
            Comparator.AT_LEAST -> value >= goal.target
            Comparator.AT_MOST -> completed && value <= goal.target
            Comparator.EQUALS -> completed && abs(value - goal.target) < 1e-9
        }
    }

    private companion object {
        val COUNTING = setOf(Aggregation.COUNT, Aggregation.SUM, Aggregation.DISTINCT_COUNT, Aggregation.EVENTS_PER_DAY, Aggregation.OVERLAP)
    }
}
