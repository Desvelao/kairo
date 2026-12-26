package app.event_scope.core.model

import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** Declarative query: source -> filter tree -> measures -> group-by -> transforms -> [ResultTable]. */
@Serializable
data class AnalyticsQuery(
    val schemaVersion: Int = 1,
    val sources: List<String>,
    val range: DateRange,
    val filter: FilterNode? = null,
    val measures: List<Measure>,
    val groupBy: List<Dimension> = emptyList(),
    val transforms: List<Transform> = emptyList(),
    val options: QueryOptions = QueryOptions(),
) {
    init {
        require(groupBy.size <= 2) { "At most 2 group-by dimensions" }
        require(measures.isNotEmpty()) { "At least one measure" }
    }
}

@Serializable
sealed interface DateRange {
    @Serializable data class Absolute(val fromMillis: Long, val toMillis: Long) : DateRange
    @Serializable data class RelativeDays(val days: Int) : DateRange
    /** "Last [amount] [unit]": rolling for seconds, minutes and hours; whole local days or months otherwise. */
    @Serializable data class RelativeSpan(val amount: Int, val unit: SpanUnit) : DateRange
    @Serializable data object All : DateRange
}

@Serializable
enum class SpanUnit(val token: String) { SECONDS("s"), MINUTES("min"), HOURS("h"), DAYS("d"), MONTHS("mo") }

/** The [from, to) window in epoch millis, or nulls for all time. Shared by the engine and the app so both agree. */
fun DateRange.resolve(now: Long, zone: ZoneId): Pair<Long?, Long?> = when (this) {
    is DateRange.Absolute -> fromMillis to toMillis
    DateRange.All -> null to null
    is DateRange.RelativeDays -> DateRange.RelativeSpan(days, SpanUnit.DAYS).resolve(now, zone)
    is DateRange.RelativeSpan -> {
        val n = amount.toLong().coerceAtLeast(1)
        when (unit) {
            SpanUnit.SECONDS -> now - n * 1_000 to now
            SpanUnit.MINUTES -> now - n * 60_000 to now
            SpanUnit.HOURS -> now - n * 3_600_000 to now
            SpanUnit.DAYS, SpanUnit.MONTHS -> {
                // Whole local days including today.
                val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                val first = if (unit == SpanUnit.DAYS) today.minusDays(n - 1) else today.minusMonths(n).plusDays(1)
                first.atStartOfDay(zone).toInstant().toEpochMilli() to today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            }
        }
    }
}

/** Presets are stored as comma-separated tokens such as `6h,7d,3mo`. */
fun DateRange.RelativeSpan.token(): String = "$amount${unit.token}"

fun parseSpan(token: String): DateRange.RelativeSpan? {
    val t = token.trim()
    val unit = SpanUnit.entries.sortedByDescending { it.token.length }.firstOrNull { t.endsWith(it.token) } ?: return null
    val n = t.removeSuffix(unit.token).toIntOrNull() ?: return null
    return if (n in 1..999) DateRange.RelativeSpan(n, unit) else null
}

fun parseSpans(csv: String): List<DateRange.RelativeSpan> = csv.split(',').mapNotNull(::parseSpan).distinct()

@Serializable
sealed interface FilterNode {
    @Serializable data class And(val children: List<FilterNode>) : FilterNode
    @Serializable data class Or(val children: List<FilterNode>) : FilterNode
    @Serializable data class Condition(val target: FilterTarget, val op: FilterOp, val values: List<String> = emptyList()) : FilterNode
}

@Serializable
sealed interface FilterTarget {
    @Serializable data class Field(val fieldId: String) : FilterTarget
    @Serializable data object Tag : FilterTarget
    @Serializable data object Category : FilterTarget
    @Serializable data object Status : FilterTarget
}

enum class FilterOp { EQ, NEQ, GT, GTE, LT, LTE, IN, NOT_IN, CONTAINS, IS_EMPTY, IS_NOT_EMPTY }

@Serializable
sealed interface ValueRef {
    @Serializable data object Records : ValueRef
    @Serializable data object RecordDuration : ValueRef
    @Serializable data class FieldValueRef(val fieldId: String) : ValueRef
}

enum class Aggregation { COUNT, SUM, AVERAGE, MIN, MAX, MEDIAN, DISTINCT_COUNT, EVENTS_PER_DAY, AVG_INTERVAL, TIME_SINCE_LAST, OVERLAP }

@Serializable
data class Measure(val value: ValueRef, val agg: Aggregation, val label: String = "")

enum class TimeBucket { HOUR, DAY, WEEK, MONTH, YEAR }

@Serializable
sealed interface Dimension {
    @Serializable data class Time(val bucket: TimeBucket) : Dimension
    @Serializable data object HourOfDay : Dimension
    @Serializable data object Weekday : Dimension
    @Serializable data class SelectOption(val fieldId: String) : Dimension
    @Serializable data object Tag : Dimension
    @Serializable data object EventType : Dimension
    @Serializable data class NumericRange(val fieldId: String, val width: Double) : Dimension
}

@Serializable
sealed interface Transform {
    @Serializable data class MovingAverage(val window: Int) : Transform
    @Serializable data object CumulativeSum : Transform
    @Serializable data object PeriodOverPeriodChange : Transform
    @Serializable data object TimeSincePrevious : Transform
}

enum class BoundaryMode { SPLIT, START }

@Serializable
data class QueryOptions(
    val includeInProgress: Boolean = false,
    val boundaryMode: BoundaryMode = BoundaryMode.SPLIT,
    val emptyBuckets: Boolean = true,
)

/** Normalized output every widget, goal and drill-down reads. A null cell is "no value" (a gap), never 0. */
data class ResultTable(
    val dimensions: List<String>,
    val measures: List<String>,
    val rows: List<ResultRow>,
    val meta: ResultMeta = ResultMeta(),
)

data class ResultRow(val keys: List<String>, val values: List<Double?>)

data class ResultMeta(val excludedInProgress: Int = 0, val excludedMissingValues: Int = 0)
