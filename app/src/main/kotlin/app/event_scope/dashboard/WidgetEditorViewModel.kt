package app.event_scope.dashboard

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.analytics.AnalyticsEngine
import app.event_scope.core.analytics.GoalEvaluator
import app.event_scope.core.model.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class GroupKind { NONE, TIME, HOUR_OF_DAY, WEEKDAY, EVENT_TYPE, TAG, OPTION, NUMERIC_RANGE }

/** [width] is only used by NUMERIC_RANGE (a histogram: one bucket per [width] of the field). */
data class GroupChoice(val kind: GroupKind = GroupKind.NONE, val bucket: TimeBucket = TimeBucket.DAY, val fieldId: String? = null, val width: Double = 10.0) {
    /** The engine dimension, or null for NONE or an option/range choice that has no field yet. */
    fun toDimension(): Dimension? = when (kind) {
        GroupKind.NONE -> null
        GroupKind.TIME -> Dimension.Time(bucket)
        GroupKind.HOUR_OF_DAY -> Dimension.HourOfDay
        GroupKind.WEEKDAY -> Dimension.Weekday
        GroupKind.EVENT_TYPE -> Dimension.EventType
        GroupKind.TAG -> Dimension.Tag
        GroupKind.OPTION -> fieldId?.let { Dimension.SelectOption(it) }
        GroupKind.NUMERIC_RANGE -> fieldId?.let { Dimension.NumericRange(it, width.coerceAtLeast(0.000001)) }
    }
}

data class FilterChoice(val kind: Kind, val fieldId: String? = null, val values: Set<String> = emptySet()) {
    enum class Kind { OPTION, TAG }
}

data class WidgetEditorState(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    val step: Int = 0,
    val goalMode: Boolean = false,
    val types: List<EventDefinition> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val selected: List<String> = emptyList(),
    /** Active fields of the first selected type. */
    val fields: List<FieldDefinition> = emptyList(),
    val options: Map<String, List<FieldOption>> = emptyMap(),
    val measures: List<MeasureChoice> = listOf(MeasureChoice(MeasureChoice.Kind.RECORDS)),
    val group: GroupChoice = GroupChoice(),
    /** Optional second group-by (stacked bar, heatmap); ignored while [group] is NONE. */
    val group2: GroupChoice = GroupChoice(),
    val filters: List<FilterChoice> = emptyList(),
    /** Null means all time. */
    val rangeDays: Int? = 30,
    val keepRange: DateRange? = null,
    val viz: VizType? = null,
    val title: String = "",
    val appearance: Appearance = Appearance(),
    val size: WidgetSize = WidgetSize.M,
    val goalId: String? = null,
    val labels: Labels = Labels(),
    val query: AnalyticsQuery? = null,
    val preview: WidgetState = WidgetState.Loading,
    val saved: Boolean = false,
)

@HiltViewModel
class WidgetEditorViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val definitions: DefinitionRepository,
    private val tagRepo: TagRepository,
    private val goalRepo: GoalRepository,
    private val dashboards: DashboardRepository,
    private val engine: AnalyticsEngine,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val device: app.event_scope.core.data.DeviceId,
) : ViewModel() {
    private val widgetId: String? = savedState["widgetId"]
    /** The dashboard a new widget is added to; null falls back to the default one. */
    private val targetDashboardId: String? = savedState["dashboardId"]
    private val _state = MutableStateFlow(WidgetEditorState())
    val state: StateFlow<WidgetEditorState> = _state.asStateFlow()
    private var original: Widget? = null
    private var previewJob: Job? = null

    init { viewModelScope.launch { load() } }

    private suspend fun load() {
        val types = definitions.observeDefinitions(false).first()
        val tags = tagRepo.observeTags().first()
        val allDefs = definitions.observeDefinitions(true).first()
        val labels = loadLabels(definitions, allDefs, tags)
        val w = widgetId?.let { dashboards.getWidget(it) }
        original = w
        val allDashboards = dashboards.observeAll().first()
        val forDashboard = allDashboards.firstOrNull { it.meta.id == (w?.dashboardId ?: targetDashboardId) } ?: allDashboards.firstOrNull { it.isDefault }
        val goals = goalRepo.observeAll().first().filter { g -> forDashboard == null || g.belongsTo(forDashboard, allDashboards) }
        var st = WidgetEditorState(loading = false, isNew = w == null, types = types, tags = tags, goals = goals, labels = labels)
        if (w != null) {
            val a = Appearance.fromJson(w.appearanceJson)
            val q = w.query
            st = st.copy(
                goalMode = w.vizType == VizType.GOAL_RING, goalId = a.goalId, viz = w.vizType, title = w.title, appearance = a, size = w.size,
                selected = q.sources.filter { id -> types.any { it.meta.id == id } },
                measures = q.measures.map(MeasureChoice::of), group = q.groupBy.firstOrNull().toChoice(), group2 = q.groupBy.getOrNull(1).toChoice(),
                filters = parseFilters(q.filter),
                rangeDays = (q.range as? DateRange.RelativeDays)?.days,
                keepRange = q.range.takeIf { it is DateRange.Absolute || it is DateRange.RelativeSpan },
            )
        } else if (types.size == 1) st = st.copy(selected = listOf(types[0].meta.id))
        _state.value = withFields(st)
        refresh()
    }

    private suspend fun withFields(st: WidgetEditorState): WidgetEditorState {
        val first = st.selected.firstOrNull() ?: return st.copy(fields = emptyList(), options = emptyMap())
        val fields = definitions.getFields(first, includeArchived = false)
        return st.copy(fields = fields, options = fields.associate { it.meta.id to definitions.getOptions(it.meta.id) })
    }

    private fun Dimension?.toChoice(): GroupChoice = when (this) {
        null -> GroupChoice()
        is Dimension.Time -> GroupChoice(GroupKind.TIME, bucket)
        Dimension.HourOfDay -> GroupChoice(GroupKind.HOUR_OF_DAY)
        Dimension.Weekday -> GroupChoice(GroupKind.WEEKDAY)
        Dimension.EventType -> GroupChoice(GroupKind.EVENT_TYPE)
        Dimension.Tag -> GroupChoice(GroupKind.TAG)
        is Dimension.SelectOption -> GroupChoice(GroupKind.OPTION, fieldId = fieldId)
        is Dimension.NumericRange -> GroupChoice(GroupKind.NUMERIC_RANGE, fieldId = fieldId, width = width)
    }

    private fun parseFilters(f: FilterNode?): List<FilterChoice> {
        val nodes = when (f) { is FilterNode.And -> f.children; null -> emptyList(); else -> listOf(f) }
        return nodes.mapNotNull { n ->
            val c = n as? FilterNode.Condition ?: return@mapNotNull null
            when (val t = c.target) {
                is FilterTarget.Field -> FilterChoice(FilterChoice.Kind.OPTION, t.fieldId, c.values.toSet())
                FilterTarget.Tag -> FilterChoice(FilterChoice.Kind.TAG, null, c.values.toSet())
                else -> null
            }
        }
    }

    fun buildQuery(s: WidgetEditorState = _state.value): AnalyticsQuery? {
        if (s.selected.isEmpty() || s.measures.isEmpty()) return null
        val first = s.group.toDimension()
        if (s.group.kind != GroupKind.NONE && first == null) return null
        val second = if (first != null) s.group2.toDimension() else null
        if (first != null && s.group2.kind != GroupKind.NONE && second == null) return null
        val groupBy = listOfNotNull(first, second)
        val conditions = s.filters.filter { it.values.isNotEmpty() }.map { f ->
            FilterNode.Condition(if (f.kind == FilterChoice.Kind.TAG) FilterTarget.Tag else FilterTarget.Field(f.fieldId.orEmpty()), FilterOp.IN, f.values.toList())
        }
        return AnalyticsQuery(
            sources = s.selected, range = s.keepRange ?: s.rangeDays?.let { DateRange.RelativeDays(it) } ?: DateRange.All,
            filter = conditions.takeIf { it.isNotEmpty() }?.let { FilterNode.And(it) },
            measures = s.measures.mapIndexed { i, m -> m.toMeasure(labelOf(m, s.labels)) }, groupBy = groupBy,
        )
    }

    private fun labelOf(m: MeasureChoice, l: Labels) = m.fieldId?.let { l.fields[it]?.name } ?: m.agg.name.lowercase()

    /** Applies a change, keeps the chosen visualization valid for the new query shape, and recomputes the preview. */
    fun change(block: (WidgetEditorState) -> WidgetEditorState) {
        viewModelScope.launch {
            var s = block(_state.value)
            s = withFields(s)
            val q = buildQuery(s)
            val allowed = q?.let { VizRules.allowed(it) }.orEmpty()
            val viz = if (s.goalMode) VizType.GOAL_RING else if (s.viz in allowed) s.viz else allowed.firstOrNull { it != VizType.TABLE }?.let { pick(it, s, allowed) } ?: allowed.firstOrNull()
            _state.value = s.copy(query = q, viz = viz)
            refresh()
        }
    }

    /** Defaults: a single number for an ungrouped query, a line over time, bars otherwise. */
    private fun pick(first: VizType, s: WidgetEditorState, allowed: List<VizType>): VizType = when {
        s.group.kind == GroupKind.NONE -> VizType.KPI
        s.group.kind == GroupKind.TIME && VizType.LINE in allowed -> if (s.measures.size > 1) VizType.LINE else VizType.BAR
        else -> first
    }

    fun go(step: Int) = _state.update { it.copy(step = step.coerceIn(0, 4)) }

    private fun refresh() {
        previewJob?.cancel()
        val q = buildQuery() ?: run { _state.update { it.copy(preview = WidgetState.Loading) }; return }
        previewJob = viewModelScope.launch {
            delay(150)
            val result = try {
                val st = _state.value
                val previous = if (st.viz == VizType.LINE && st.appearance.compareLine) previousWindow(q, clock.nowMillis(), java.time.ZoneId.systemDefault())?.let { engine.run(q.copy(range = it)) } else null
                WidgetState.Ready(engine.run(q), null, previous)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { WidgetState.Failed }
            _state.update { it.copy(preview = result, query = q) }
        }
    }

    /** [autoTitle] is used when the user left the title blank. */
    fun save(autoTitle: String) {
        val s = _state.value
        viewModelScope.launch {
            val dashId = original?.dashboardId ?: targetDashboardId ?: dashboards.ensureDefault().meta.id
            val now = clock.nowMillis()
            val old = original
            val meta = old?.meta ?: SyncMeta(ids.newId(), now, now, null, device.value)
            val title = s.title.ifBlank { autoTitle }
            val widget = if (s.goalMode) {
                val goal = s.goals.firstOrNull { it.meta.id == s.goalId } ?: return@launch
                Widget(meta, dashId, title, VizType.GOAL_RING, goal.query, s.appearance.copy(goalId = goal.meta.id).toJson(), s.size)
            } else {
                val q = buildQuery(s) ?: return@launch
                Widget(meta, dashId, title, s.viz ?: return@launch, q, s.appearance.toJson(), s.size)
            }
            dashboards.saveWidget(widget)
            _state.update { it.copy(saved = true) }
        }
    }
}
