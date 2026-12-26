package app.event_scope.dashboard

import app.event_scope.core.analytics.Names
import app.event_scope.core.analytics.referencedFields
import app.event_scope.core.model.*
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/** Names the UI needs to turn IDs into words. */
data class Labels(
    val definitions: Map<String, EventDefinition> = emptyMap(),
    /** Every field by ID, archived ones included: their values stay queryable. */
    val fields: Map<String, FieldDefinition> = emptyMap(),
    val options: Map<String, String> = emptyMap(),
    val tags: Map<String, String> = emptyMap(),
) {
    fun names() = Names(
        definition = { definitions[it]?.name ?: it },
        field = { fields[it]?.name ?: it },
        option = { options[it] ?: tags[it] ?: it },
    )
}

sealed interface WidgetState {
    data object Loading : WidgetState
    /** [kpi] is only set for KPI widgets. */
    data class Ready(val table: ResultTable, val kpi: KpiExtra? = null, val previous: ResultTable? = null) : WidgetState
    /** The source type or field is gone: show "source changed" with a fix button, never a crash or an empty chart. */
    data object Broken : WidgetState
    data object Failed : WidgetState
}

data class KpiExtra(val previous: Double?, val spark: List<Float>)

data class WidgetUi(val widget: Widget, val appearance: Appearance, val state: WidgetState, val query: AnalyticsQuery)

/** The dashboard range replaces a relative range unless the widget pins its own; the dashboard filters narrow it. */
fun effectiveQuery(w: Widget, a: Appearance, range: DateRange, filters: DashboardFilters = DashboardFilters()): AnalyticsQuery =
    filters.apply(if (!a.pinRange && (w.query.range is DateRange.RelativeDays || w.query.range is DateRange.RelativeSpan)) w.query.copy(range = range) else w.query)

/** The window right before [q]'s own, of the same length; null for an all-time range. */
fun previousWindow(q: AnalyticsQuery, now: Long, zone: java.time.ZoneId): DateRange.Absolute? {
    val (start, end) = q.range.resolve(now, zone)
    if (start == null || end == null) return null
    return DateRange.Absolute(start - (end - start), start)
}

/** Colour and a text mark for a threshold level; the mark means colour is never the only cue. */
fun Level.glyph() = when (this) { Level.OK -> "✓"; Level.WARN -> "!"; Level.BAD -> "✗" }

/** True when the query points at a deleted type or field. Archived fields are fine: their values stay queryable. */
fun isBroken(q: AnalyticsQuery, labels: Labels): Boolean =
    q.sources.isEmpty() || q.sources.any { it !in labels.definitions } || referencedFields(q).any { it !in labels.fields }

fun measureIsSeconds(m: Measure, labels: Labels) = isSeconds(m, labels)

private fun isSeconds(m: Measure, labels: Labels): Boolean = when (m.agg) {
    Aggregation.COUNT, Aggregation.DISTINCT_COUNT, Aggregation.EVENTS_PER_DAY -> false
    Aggregation.AVG_INTERVAL, Aggregation.TIME_SINCE_LAST, Aggregation.OVERLAP -> true
    else -> when (val v = m.value) {
        ValueRef.RecordDuration -> true
        is ValueRef.FieldValueRef -> labels.fields[v.fieldId]?.type == FieldType.DURATION
        ValueRef.Records -> false
    }
}

fun formatSecondsShort(s: Double): String = when {
    s >= 3600 -> String.format(Locale.ROOT, "%.1fh", s / 3600)
    s >= 60 -> String.format(Locale.ROOT, "%dm", Math.round(s / 60))
    else -> String.format(Locale.ROOT, "%ds", Math.round(s))
}

fun formatNumber(d: Double): String = if (d == Math.floor(d) && Math.abs(d) < 1e12) d.toLong().toString() else String.format(Locale.ROOT, "%.1f", d)

/** Formats a measure's value: durations as 7.2h / 45m, numbers with their unit. */
fun formatter(m: Measure, labels: Labels): (Double?) -> String {
    val seconds = isSeconds(m, labels)
    val unit = (m.value as? ValueRef.FieldValueRef)?.let { labels.fields[it.fieldId]?.config?.unit }?.takeIf { m.agg != Aggregation.COUNT && m.agg != Aggregation.DISTINCT_COUNT }
    return { v ->
        when {
            v == null -> "—"
            seconds -> formatSecondsShort(v)
            unit != null -> formatNumber(v) + " " + unit
            else -> formatNumber(v)
        }
    }
}

const val NONE_KEY = "(none)"

/** A row key as the user should read it. [dimension] is the name the engine puts in the table header. */
fun keyLabel(dimension: String, key: String, labels: Labels): String {
    if (key == NONE_KEY) return "—"
    return when {
        dimension.startsWith("time:") -> when (dimension.removePrefix("time:")) {
            "day" -> key.drop(5)
            "hour" -> key.drop(5).replace('T', ' ') + "h"
            "week" -> key.substringAfter('-')
            else -> key
        }
        dimension == "weekday" -> key.toIntOrNull()?.let { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Locale.getDefault()) } ?: key
        dimension == "hourOfDay" -> key + "h"
        dimension.startsWith("option:") -> labels.options[key] ?: key
        dimension == "tag" -> labels.tags[key] ?: key
        dimension == "eventType" -> labels.definitions[key]?.name ?: key
        else -> key
    }
}

/** First value of an ungrouped result; counting measures read an empty result as 0. */
fun firstValue(table: ResultTable, m: Measure): Double? =
    table.rows.firstOrNull()?.values?.firstOrNull()
        ?: if (table.rows.isEmpty() && m.agg in setOf(Aggregation.COUNT, Aggregation.SUM, Aggregation.DISTINCT_COUNT, Aggregation.EVENTS_PER_DAY, Aggregation.OVERLAP)) 0.0 else null

/** Fraction (0..1) shown by a goal ring: progress towards >=, or the budget left for <=. */
fun goalFraction(goal: Goal, value: Double?): Float {
    val v = value ?: return 0f
    return when (goal.comparator) {
        Comparator.AT_LEAST -> if (goal.target <= 0) 1f else (v / goal.target).toFloat().coerceIn(0f, 1f)
        Comparator.AT_MOST -> if (goal.target <= 0) (if (v <= 0) 1f else 0f) else (1 - v / goal.target).toFloat().coerceIn(0f, 1f)
        Comparator.EQUALS -> if (Math.abs(v - goal.target) < 1e-9) 1f else 0f
    }
}

/** What a measure can be taken over: records, the duration of records, or one field. */
data class ValueOption(val kind: MeasureChoice.Kind, val fieldId: String?, val name: String, val type: FieldType?)

/** A measure as the editors build it: what to take, and how to aggregate it. */
data class MeasureChoice(val kind: Kind, val fieldId: String? = null, val agg: Aggregation = Aggregation.COUNT) {
    enum class Kind { RECORDS, DURATION, FIELD }

    fun toMeasure(label: String = ""): Measure = Measure(
        when (kind) {
            Kind.RECORDS -> ValueRef.Records
            Kind.DURATION -> ValueRef.RecordDuration
            Kind.FIELD -> ValueRef.FieldValueRef(fieldId.orEmpty())
        },
        agg, label,
    )

    companion object {
        fun of(m: Measure) = when (val v = m.value) {
            ValueRef.Records -> MeasureChoice(Kind.RECORDS, null, m.agg)
            ValueRef.RecordDuration -> MeasureChoice(Kind.DURATION, null, m.agg)
            is ValueRef.FieldValueRef -> MeasureChoice(Kind.FIELD, v.fieldId, m.agg)
        }
    }
}

fun valueOptions(types: List<EventDefinition>, fields: List<FieldDefinition>): List<ValueOption> = buildList {
    add(ValueOption(MeasureChoice.Kind.RECORDS, null, "", null))
    if (types.any { it.mode == EventMode.DURATION }) add(ValueOption(MeasureChoice.Kind.DURATION, null, "", null))
    fields.filter { !it.archived }.forEach { add(ValueOption(MeasureChoice.Kind.FIELD, it.meta.id, it.name, it.type)) }
}

/** Only the aggregations valid for the chosen value are offered. */
fun allowedAggregations(kind: MeasureChoice.Kind, type: FieldType?): List<Aggregation> = when (kind) {
    MeasureChoice.Kind.RECORDS -> AggregationRules.forRecords()
    MeasureChoice.Kind.DURATION -> AggregationRules.forDuration()
    MeasureChoice.Kind.FIELD -> AggregationRules.forField(type ?: FieldType.NUMBER)
}.sortedBy { it.ordinal }

suspend fun loadLabels(repo: DefinitionRepository, defs: List<EventDefinition>, tags: List<Tag>): Labels {
    val fields = defs.flatMap { repo.getFields(it.meta.id, includeArchived = true) }
    return Labels(
        defs.associateBy { it.meta.id }, fields.associateBy { it.meta.id },
        fields.flatMap { repo.getOptions(it.meta.id) }.associate { it.meta.id to it.label }, tags.associate { it.meta.id to it.name },
    )
}
