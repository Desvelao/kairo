package app.event_scope.core.analytics

import app.event_scope.core.model.*
import java.time.Instant

/** Name lookups so a description reads "Exercise" rather than an ID. Defaults return the ID. */
class Names(
    val definition: (String) -> String = { it },
    val field: (String) -> String = { it },
    val option: (String) -> String = { it },
)

/** Every widget can show its query in plain words. */
object QueryDescriber {
    fun describe(q: AnalyticsQuery, names: Names = Names()): String {
        val parts = mutableListOf<String>()
        parts += q.measures.joinToString(" and ") { measure(it, names) }
        parts += q.sources.joinToString(" + ") { names.definition(it) }
        q.filter?.let { parts += filter(it, names) }
        if (q.groupBy.isNotEmpty()) parts += "by " + q.groupBy.joinToString(" and ") { dimension(it, names) }
        parts += range(q.range)
        val text = parts.joinToString(", ")
        val tx = q.transforms.joinToString("") { ", then " + transform(it) }
        return text + tx
    }

    private fun measure(m: Measure, n: Names): String {
        val agg = when (m.agg) {
            Aggregation.COUNT -> "Count"
            Aggregation.SUM -> "Sum"
            Aggregation.AVERAGE -> "Average"
            Aggregation.MIN -> "Minimum"
            Aggregation.MAX -> "Maximum"
            Aggregation.MEDIAN -> "Median"
            Aggregation.DISTINCT_COUNT -> "Distinct count"
            Aggregation.EVENTS_PER_DAY -> return "Events per day"
            Aggregation.AVG_INTERVAL -> return "Average interval between events"
            Aggregation.TIME_SINCE_LAST -> return "Time since last event"
            Aggregation.OVERLAP -> return "Overlap"
        }
        val value = when (val v = m.value) {
            ValueRef.Records -> "records"
            ValueRef.RecordDuration -> "duration"
            is ValueRef.FieldValueRef -> n.field(v.fieldId)
        }
        return "$agg of $value"
    }

    private fun filter(f: FilterNode, n: Names): String = when (f) {
        is FilterNode.And -> f.children.joinToString(" and ") { child -> wrap(child, n) }
        is FilterNode.Or -> f.children.joinToString(" or ") { child -> wrap(child, n) }
        is FilterNode.Condition -> {
            val target = when (val t = f.target) {
                is FilterTarget.Field -> n.field(t.fieldId)
                FilterTarget.Tag -> "Tag"
                FilterTarget.Category -> "Category"
                FilterTarget.Status -> "Status"
            }
            val op = when (f.op) {
                FilterOp.EQ -> "="; FilterOp.NEQ -> "≠"; FilterOp.GT -> ">"; FilterOp.GTE -> "≥"
                FilterOp.LT -> "<"; FilterOp.LTE -> "≤"; FilterOp.IN -> "in"; FilterOp.NOT_IN -> "not in"
                FilterOp.CONTAINS -> "contains"; FilterOp.IS_EMPTY -> "is empty"; FilterOp.IS_NOT_EMPTY -> "is not empty"
            }
            val values = f.values.joinToString(", ") { n.option(it) }
            listOf(target, op, values).filter { it.isNotEmpty() }.joinToString(" ")
        }
    }

    private fun wrap(f: FilterNode, n: Names) = if (f is FilterNode.Condition) filter(f, n) else "(" + filter(f, n) + ")"

    private fun dimension(d: Dimension, n: Names): String = when (d) {
        is Dimension.Time -> d.bucket.name.lowercase()
        Dimension.HourOfDay -> "hour of day"
        Dimension.Weekday -> "weekday"
        is Dimension.SelectOption -> n.field(d.fieldId)
        Dimension.Tag -> "tag"
        Dimension.EventType -> "event type"
        is Dimension.NumericRange -> "${n.field(d.fieldId)} range"
    }

    private fun range(r: DateRange) = when (r) {
        is DateRange.Absolute -> "from ${Instant.ofEpochMilli(r.fromMillis)} to ${Instant.ofEpochMilli(r.toMillis)}"
        is DateRange.RelativeDays -> "last ${r.days} days"
        is DateRange.RelativeSpan -> "last ${r.amount} ${r.unit.name.lowercase()}"
        DateRange.All -> "all time"
    }

    private fun transform(t: Transform) = when (t) {
        is Transform.MovingAverage -> "moving average (${t.window})"
        Transform.CumulativeSum -> "cumulative sum"
        Transform.PeriodOverPeriodChange -> "change from previous period"
        Transform.TimeSincePrevious -> "time since previous"
    }
}
