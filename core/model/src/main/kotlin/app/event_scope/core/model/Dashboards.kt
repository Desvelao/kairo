package app.event_scope.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Widget and goal queries are stored as versioned JSON; an unreadable or too-new one is reported, never crashed on. */
object QueryCodec {
    const val CURRENT_VERSION = 1
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(q: AnalyticsQuery): String = json.encodeToString(AnalyticsQuery.serializer(), q)

    /** Null when the JSON cannot be read (corrupt, or written by a newer app). Older versions are upgraded here. */
    fun decode(text: String): AnalyticsQuery? {
        val q = runCatching { json.decodeFromString(AnalyticsQuery.serializer(), text) }.getOrNull() ?: return null
        if (q.schemaVersion > CURRENT_VERSION) return null
        return q // no older versions exist yet: upgrades go here, one step per version
    }

    /** A query that points at nothing. A widget holding it shows the "source changed" state. */
    val broken = AnalyticsQuery(sources = emptyList(), range = DateRange.All, measures = listOf(Measure(ValueRef.Records, Aggregation.COUNT)))
}

/** Per-widget options kept in `appearanceJson`. */
@Serializable
data class Appearance(
    /** GOAL_RING widgets read this goal. */
    val goalId: String? = null,
    /** The widget keeps its own range instead of following the dashboard range. */
    val pinRange: Boolean = false,
    /** KPI: compare with the previous period of the same length. */
    val compare: Boolean = true,
    /** KPI: draw a sparkline. */
    val sparkline: Boolean = true,
    /** Line chart: draw a dashed target line at this value. */
    val target: Double? = null,
    /** Colour rule: a value at or past [warnAt] is a warning, at or past [badAt] is bad (see [higherIsWorse]). */
    val warnAt: Double? = null,
    val badAt: Double? = null,
    /** True: high values are bad (errors, caffeine). False: low values are bad (sleep, steps). */
    val higherIsWorse: Boolean = true,
    /** Pie: draw it as a donut. */
    val donut: Boolean = false,
    /** Gauge: the scale runs from [gaugeMin] to [gaugeMax]. */
    val gaugeMin: Double = 0.0,
    val gaugeMax: Double? = null,
    /** Line chart: also draw the previous period of the same length as a dashed line. */
    val compareLine: Boolean = false,
) {
    /** The colour level of [value] under this widget's thresholds; null when no threshold is set or there is no value. */
    fun levelOf(value: Double?): Level? = thresholdLevel(value, warnAt, badAt, higherIsWorse)

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun fromJson(text: String): Appearance = runCatching { json.decodeFromString(serializer(), text) }.getOrDefault(Appearance())
    }
}

enum class Level { OK, WARN, BAD }

/** [Level] of [value]: BAD past [badAt], WARN past [warnAt], else OK. Null when neither threshold is set or [value] is null. */
fun thresholdLevel(value: Double?, warnAt: Double?, badAt: Double?, higherIsWorse: Boolean): Level? {
    if (value == null || (warnAt == null && badAt == null)) return null
    fun past(limit: Double?) = limit != null && if (higherIsWorse) value >= limit else value <= limit
    return when {
        past(badAt) -> Level.BAD
        past(warnAt) -> Level.WARN
        else -> Level.OK
    }
}

/** Dashboard-wide filters kept in `Dashboard.filtersJson`; each non-empty set narrows every widget query. */
@Serializable
data class DashboardFilters(
    val categories: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
    val types: Set<String> = emptySet(),
) {
    val isEmpty get() = categories.isEmpty() && tags.isEmpty() && types.isEmpty()
    val count get() = categories.size + tags.size + types.size

    fun toJson(): String = json.encodeToString(serializer(), this)

    /** [q] narrowed by these filters; unchanged when there are none. Goals are not filtered. */
    fun apply(q: AnalyticsQuery): AnalyticsQuery {
        if (isEmpty) return q
        val extra = buildList<FilterNode> {
            if (categories.isNotEmpty()) add(FilterNode.Condition(FilterTarget.Category, FilterOp.IN, categories.toList()))
            if (tags.isNotEmpty()) add(FilterNode.Condition(FilterTarget.Tag, FilterOp.IN, tags.toList()))
            // Types the widget does not read cannot match: an empty OR matches nothing, so the widget shows no data.
            if (types.isNotEmpty() && q.sources.none { it in types }) add(FilterNode.Or(emptyList()))
        }
        val sources = if (types.isNotEmpty()) q.sources.filter { it in types }.ifEmpty { q.sources } else q.sources
        val merged = when (val f = q.filter) {
            null -> extra
            is FilterNode.And -> f.children + extra
            else -> listOf(f) + extra
        }
        return q.copy(sources = sources, filter = merged.takeIf { it.isNotEmpty() }?.let { FilterNode.And(it) })
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun fromJson(text: String): DashboardFilters = runCatching { json.decodeFromString(serializer(), text) }.getOrDefault(DashboardFilters())
    }
}

data class DashboardWithWidgets(val dashboard: Dashboard, val widgets: List<Widget>)

interface DashboardRepository {
    /** The default dashboard with its widgets in display order; null until [ensureDefault] has run. */
    fun observeDefault(): Flow<DashboardWithWidgets?>
    suspend fun ensureDefault(): Dashboard
    /** Every dashboard, the default first, then oldest first. */
    fun observeAll(): Flow<List<Dashboard>>
    /** One dashboard with its widgets; null when it does not exist (or was deleted). */
    fun observe(id: String): Flow<DashboardWithWidgets?>
    suspend fun create(name: String): Dashboard
    suspend fun rename(id: String, name: String)
    /** Soft-deletes the dashboard and its widgets. Returns false (and does nothing) for the last remaining dashboard. */
    suspend fun delete(id: String): Boolean
    /** Makes [id] the only default dashboard. */
    suspend fun setDefault(id: String)
    suspend fun getWidget(id: String): Widget?
    suspend fun saveWidget(widget: Widget)
    suspend fun deleteWidget(id: String)
    /** Stores the dashboard-wide [filters] of [id]. */
    suspend fun setFilters(id: String, filters: DashboardFilters)
    /** Rewrites positions to follow [orderedIds]. */
    suspend fun setOrder(orderedIds: List<String>)
}

interface GoalRepository {
    fun observeAll(): Flow<List<Goal>>
    suspend fun get(id: String): Goal?
    suspend fun save(goal: Goal)
    suspend fun delete(id: String)
}

/** Which visualizations can draw a query's result shape; the widget editor only offers these. */
object VizRules {
    fun accepts(viz: VizType, q: AnalyticsQuery): Boolean = when (viz) {
        VizType.KPI -> q.measures.size == 1 && q.groupBy.isEmpty()
        VizType.LINE -> q.measures.size in 1..3 && q.groupBy.size == 1 && q.groupBy[0].let { it is Dimension.Time || it == Dimension.HourOfDay || it == Dimension.Weekday }
        VizType.BAR -> q.measures.size == 1 && q.groupBy.size in 1..2 // two group-bys draw a stacked bar
        VizType.PIE -> q.measures.size == 1 && q.groupBy.size == 1 && q.groupBy[0].let { it is Dimension.SelectOption || it == Dimension.Tag || it == Dimension.EventType }
        VizType.TABLE -> true
        VizType.GOAL_RING -> false // driven by a goal, not by a query
        VizType.HEATMAP -> q.measures.size == 1 && q.groupBy.size == 2
        VizType.GAUGE -> q.measures.size == 1 && q.groupBy.isEmpty()
    }

    fun allowed(q: AnalyticsQuery): List<VizType> = VizType.entries.filter { accepts(it, q) }
}

/** Ready-made widgets offered when an event type is created. */
object SuggestedWidgets {
    enum class Kind { EVENTS_PER_DAY, TOTAL_THIS_MONTH, TOTAL_PER_WEEK, AVERAGE_DURATION, AVERAGE_BY_DAY, TOTAL_BY_WEEK }

    data class Suggestion(val kind: Kind, val fieldName: String?, val viz: VizType, val query: AnalyticsQuery)

    fun forDefinition(def: EventDefinition, fields: List<FieldDefinition>): List<Suggestion> {
        val id = def.meta.id
        val day = listOf<Dimension>(Dimension.Time(TimeBucket.DAY))
        val week = listOf<Dimension>(Dimension.Time(TimeBucket.WEEK))
        fun q(range: DateRange, m: Measure, by: List<Dimension> = emptyList()) = AnalyticsQuery(sources = listOf(id), range = range, measures = listOf(m), groupBy = by)
        val out = ArrayList<Suggestion>()
        if (def.mode == EventMode.POINT) {
            out += Suggestion(Kind.EVENTS_PER_DAY, null, VizType.BAR, q(DateRange.RelativeDays(30), Measure(ValueRef.Records, Aggregation.COUNT, "events"), day))
            out += Suggestion(Kind.TOTAL_THIS_MONTH, null, VizType.KPI, q(DateRange.RelativeDays(30), Measure(ValueRef.Records, Aggregation.COUNT, "events")))
        } else {
            out += Suggestion(Kind.TOTAL_PER_WEEK, null, VizType.BAR, q(DateRange.RelativeDays(84), Measure(ValueRef.RecordDuration, Aggregation.SUM, "total"), week))
            out += Suggestion(Kind.AVERAGE_DURATION, null, VizType.KPI, q(DateRange.RelativeDays(30), Measure(ValueRef.RecordDuration, Aggregation.AVERAGE, "average")))
        }
        val active = fields.filter { !it.archived }
        active.firstOrNull { it.type == FieldType.RATING }?.let {
            out += Suggestion(Kind.AVERAGE_BY_DAY, it.name, VizType.LINE, q(DateRange.RelativeDays(30), Measure(ValueRef.FieldValueRef(it.meta.id), Aggregation.AVERAGE, it.name), day))
        } ?: active.firstOrNull { it.type == FieldType.NUMBER }?.let {
            out += Suggestion(Kind.TOTAL_BY_WEEK, it.name, VizType.BAR, q(DateRange.RelativeDays(84), Measure(ValueRef.FieldValueRef(it.meta.id), Aggregation.SUM, it.name), week))
        }
        return out.take(3)
    }
}
